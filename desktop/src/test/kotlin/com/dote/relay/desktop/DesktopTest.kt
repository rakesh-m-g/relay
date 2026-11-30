package com.dote.relay.desktop

import com.dote.relay.player.RangeServer
import com.dote.relay.player.RangeSource
import com.dote.relay.player.bytesInWindow
import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.AuthorizationStateWaitTdlibParameters
import java.io.File
import java.nio.ShortBuffer
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.bytedeco.ffmpeg.global.avcodec
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FFmpegFrameRecorder
import org.bytedeco.javacv.FrameGrabber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class DesktopTest {
    @Test
    fun storeKeepsValuesAcrossReopen() {
        val file = File.createTempFile("relay-store", ".json").apply { delete() }
        FileStore(file).edit().putString("a", "x").putStringSet("s", setOf("1", "2")).putLong("l", 5_000_000_000L).putBoolean("b", true).apply()
        val again = FileStore(file)
        assertEquals("x", again.getString("a", null))
        assertEquals(setOf("1", "2"), again.getStringSet("s", null))
        assertEquals(5_000_000_000L, again.getLong("l", 0))
        assertTrue(again.getBoolean("b", false))
        again.edit().clear().putString("k", "v").apply()
        assertEquals(mapOf("k" to "v"), FileStore(file).all)
        file.delete()
    }

    @Test
    fun windowArithmeticMatchesThePhone() {
        assertEquals(50L, bytesInWindow(position = 150, size = 1000, offset = 100, prefix = 100, completed = false))
        assertEquals(0L, bytesInWindow(position = 250, size = 1000, offset = 100, prefix = 100, completed = false))
        assertEquals(850L, bytesInWindow(position = 150, size = 1000, offset = 0, prefix = 0, completed = true))
    }

    /** TDLib's Windows DLL loads and answers, without any API keys. */
    @Test
    fun tdlibStarts() {
        assumeTrue(System.getProperty("relay.smoke") == "true")
        val td = TdlClient.create()
        val state = runBlocking { withTimeout(30_000) { td.getAuthorizationState() } }
        assertTrue("TDLib said $state", state is TdlResult.Success && state.result is AuthorizationStateWaitTdlibParameters)
    }

    /** FFmpeg decodes FLAC and AAC to the PCM the player uses, seeks, and Java Sound accepts it. */
    @Test
    fun ffmpegDecodesAndSeeks() {
        assumeTrue(System.getProperty("relay.smoke") == "true")
        for ((ext, codec) in listOf("flac" to avcodec.AV_CODEC_ID_FLAC, "m4a" to avcodec.AV_CODEC_ID_AAC, "ogg" to avcodec.AV_CODEC_ID_OPUS)) {
            val file = File.createTempFile("relay-tone", ".$ext")
            val rate = if (codec == avcodec.AV_CODEC_ID_OPUS) 48_000 else 44_100
            FFmpegFrameRecorder(file, 2).apply {
                audioCodec = codec
                sampleRate = rate
                audioBitrate = 128_000
                start()
                val seconds = 6
                val samples = ShortArray(rate * 2 * seconds) { i -> (sin(2 * PI * 440 * (i / 2) / rate) * 8000).toInt().toShort() }
                recordSamples(rate, 2, ShortBuffer.wrap(samples))
                stop()
                release()
            }
            val g = FFmpegFrameGrabber(file.path)
            g.sampleMode = FrameGrabber.SampleMode.SHORT
            g.audioChannels = 2
            g.start()
            assertTrue("$ext length ${g.lengthInTime}", g.lengthInTime in 5_000_000..7_000_000)
            val first = g.grabSamples()
            assertTrue("$ext gave PCM", first?.samples?.firstOrNull() is ShortBuffer)
            g.setTimestamp(4_000_000, false)
            assertTrue("$ext seek landed at ${g.timestamp}", g.timestamp in 3_800_000..4_300_000)
            val line = AudioSystem.getSourceDataLine(AudioFormat(g.sampleRate.toFloat(), 16, 2, true, false))
            line.open()
            line.close()
            g.release()
            file.delete()
        }
    }

    /** The streaming path: FFmpeg reads a slow, range-served file over local HTTP, then seeks far ahead. */
    @Test
    fun streamsAndSeeksOverRangeServer() {
        assumeTrue(System.getProperty("relay.smoke") == "true")
        for ((ext, codec) in listOf("flac" to avcodec.AV_CODEC_ID_FLAC, "m4a" to avcodec.AV_CODEC_ID_AAC)) {
            val file = File.createTempFile("relay-stream", ".$ext")
            val rate = 44_100
            FFmpegFrameRecorder(file, 2).apply {
                audioCodec = codec
                sampleRate = rate
                audioBitrate = 192_000
                start()
                val samples = ShortArray(rate * 2 * 30) { i -> (sin(2 * PI * 330 * (i / 2) / rate) * 8000).toInt().toShort() }
                recordSamples(rate, 2, ShortBuffer.wrap(samples))
                stop()
                release()
            }
            val bytes = file.readBytes()
            // Hands out small pieces with a pause, like a download that is still arriving.
            val server = RangeServer {
                object : RangeSource {
                    override val size = bytes.size.toLong()
                    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                        if (position >= size) return -1
                        Thread.sleep(2)
                        val n = minOf(length, 16 * 1024, (size - position).toInt())
                        System.arraycopy(bytes, position.toInt(), buffer, offset, n)
                        return n
                    }
                    override fun close() {}
                }
            }
            val g = FFmpegFrameGrabber(server.url(7))
            g.sampleMode = FrameGrabber.SampleMode.SHORT
            g.audioChannels = 2
            g.setOption("rw_timeout", "30000000")
            g.start()
            assertTrue("$ext streamed length ${g.lengthInTime}", g.lengthInTime in 29_000_000..31_000_000)
            assertTrue("$ext streamed PCM", g.grabSamples()?.samples?.firstOrNull() is ShortBuffer)
            g.setTimestamp(25_000_000, false)
            assertTrue("$ext streamed seek landed at ${g.timestamp}", g.timestamp in 24_800_000..25_300_000)
            var frames = 0
            while (g.grabSamples() != null) frames++
            assertTrue("$ext played to the end", frames > 10)
            g.release()
            server.stop()
            file.delete()
        }
    }
}
