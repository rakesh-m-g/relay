package com.dote.relay.player

import com.dote.relay.data.Song
import java.nio.ShortBuffer
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FrameGrabber

/**
 * Plays one song on its own thread: FFmpeg decodes it (from TDLib's finished file, or from
 * [TelegramStream] while it downloads) to 16-bit PCM, and Java Sound sends that to the default
 * output device. FFmpeg reads every format Telegram carries: MP3, M4A/AAC, FLAC, OGG, Opus, WAV, WMA.
 */
internal class AudioEngine(
    val song: Song,
    startMs: Long,
    @Volatile var volume: Float,
    private val events: Events,
) {
    interface Events {
        fun ready(engine: AudioEngine)
        fun ended(engine: AudioEngine)
        fun failed(engine: AudioEngine, message: String)
    }

    private val lock = Object()
    @Volatile private var stopped = false
    @Volatile private var paused = false
    @Volatile private var seekRequest = startMs.coerceAtLeast(0).takeIf { it > 0 } ?: -1L

    @Volatile var durationMs: Long = song.durationSeconds * 1000L
        private set
    @Volatile var buffering = true
        private set

    @Volatile private var line: SourceDataLine? = null
    @Volatile private var rate = 44_100f
    @Volatile private var baseMs = startMs.coerceAtLeast(0)
    @Volatile private var baseFrames = 0L

    val isPaused get() = paused

    /** Where playback is, from what the sound card has actually played. */
    val positionMs: Long
        get() {
            val l = line ?: return baseMs
            if (seekRequest >= 0) return seekRequest
            return baseMs + ((l.longFramePosition - baseFrames) * 1000 / rate).toLong()
        }

    private val thread = Thread(::run, "relay-audio").apply { isDaemon = true }

    fun start() = thread.start()

    // Stopping the line also frees a write() that is waiting for room, so the change is heard at once.
    fun pause(on: Boolean) = synchronized(lock) {
        paused = on
        if (on) runCatching { line?.stop() }
        lock.notifyAll()
    }

    fun seek(ms: Long) = synchronized(lock) {
        seekRequest = ms.coerceAtLeast(0)
        buffering = true
        runCatching { line?.stop(); line?.flush() }
        lock.notifyAll()
    }

    fun stop() = synchronized(lock) {
        stopped = true
        lock.notifyAll()
        runCatching { line?.stop(); line?.flush() }
    }

    private fun run() {
        avutil.av_log_set_level(avutil.AV_LOG_ERROR)
        val source = TelegramFile.completedPath(song.fileId) ?: TelegramStream.url(song.fileId)
        val grabber = FFmpegFrameGrabber(source)
        var out: SourceDataLine? = null
        try {
            grabber.sampleMode = FrameGrabber.SampleMode.SHORT
            grabber.audioChannels = 2
            // Waiting for Telegram can take a while on a slow connection; the server gives up after a minute.
            grabber.setOption("rw_timeout", "90000000")
            grabber.start()
            if (stopped) return
            if (grabber.lengthInTime > 0) durationMs = grabber.lengthInTime / 1000
            rate = grabber.sampleRate.toFloat()
            val channels = grabber.audioChannels.coerceIn(1, 2)
            val format = AudioFormat(rate, 16, channels, true, false)
            out = AudioSystem.getSourceDataLine(format).apply {
                open(format, (rate * channels * 2 / 4).toInt()) // a quarter second of sound
            }
            line = out
            baseFrames = out.longFramePosition
            events.ready(this)
            var bytes = ByteArray(0)
            var started = false
            while (!stopped) {
                val target = seekRequest
                if (target >= 0) {
                    out.stop()
                    out.flush()
                    grabber.setTimestamp(target * 1000, false)
                    baseMs = target
                    baseFrames = out.longFramePosition
                    seekRequest = -1
                    started = false
                }
                if (paused) {
                    out.stop()
                    started = false
                    synchronized(lock) { while (paused && !stopped && seekRequest < 0) lock.wait() }
                    continue
                }
                val frame = grabber.grabSamples() ?: break
                val samples = frame.samples?.firstOrNull() as? ShortBuffer ?: continue
                val count = samples.remaining()
                if (bytes.size < count * 2) bytes = ByteArray(count * 2)
                // Volume is applied here on a curve, since ears hear loudness roughly that way.
                val gain = volume * volume
                for (i in 0 until count) {
                    val s = (samples.get(samples.position() + i) * gain).toInt().coerceIn(-32768, 32767)
                    bytes[2 * i] = s.toByte()
                    bytes[2 * i + 1] = (s shr 8).toByte()
                }
                if (!started) {
                    out.start()
                    started = true
                }
                buffering = false
                var written = 0
                while (written < count * 2 && !stopped && seekRequest < 0 && !paused) {
                    written += out.write(bytes, written, count * 2 - written)
                }
            }
            if (!stopped) {
                out.drain()
                events.ended(this)
            }
        } catch (e: Throwable) {
            if (!stopped) events.failed(this, e.message ?: "This song could not be played.")
        } finally {
            runCatching { out?.close() }
            runCatching { grabber.release() }
        }
    }
}
