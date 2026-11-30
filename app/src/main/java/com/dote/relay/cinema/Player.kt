package com.dote.relay.cinema

import android.app.Activity
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.dote.relay.data.Telegram
import com.dote.relay.data.value
import com.dote.relay.player.TelegramDataSource
import com.dote.relay.player.telegramUri
import com.dote.relay.ui.Cover
import com.dote.relay.ui.Glyph
import com.dote.relay.ui.Icons
import com.dote.relay.ui.UrlImage
import com.dote.relay.ui.formatTime
import com.dote.relay.ui.pressable
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.SearchMessagesFilterDocument
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val Accent = CinemaAccent

// ---- Opening in another app ----

/** Asks the movie side to open a film in another app or on a TV, through the start screen. */
internal object ExternalOpen {
    val request = MutableStateFlow<Pair<Movie, Boolean>?>(null)
    fun open(movie: Movie, network: Boolean) { request.value = movie to network }
}

/**
 * Shows the start screen while the first megabytes arrive, then hands the film to VLC, MX Player
 * or a cast app. Without the head start, those apps sat on 00:00 for several seconds.
 */
@Composable
internal fun HandOff(movie: Movie, network: Boolean, onDone: (String?) -> Unit) {
    val context = LocalContext.current
    var done by remember { mutableStateOf(false) }
    BackHandler { onDone(null) }
    LaunchedEffect(movie.key) {
        if (!MovieDownloads.isDownloaded(movie)) {
            val current = MovieLibrary.resolve(movie)
            withTimeoutOrNull(6_000) {
                runCatching { Telegram.client.downloadFile(fileId = current.fileId, priority = 32, offset = 0, limit = 6L * 1024 * 1024, synchronous = true) }
            }
        }
        done = true
        delay(220)
        onDone(launchExternal(context, MovieLibrary.resolve(movie), network))
    }
    StartCurtain(movie, if (network) "Getting it ready for your TV" else "Getting it ready for your player", done)
}

// ---- The start screen ----

/**
 * What shows while a film starts: its backdrop and title art, one line saying what's happening,
 * and a thin bar that moves the whole time, so the wait looks like progress rather than a frozen
 * 00:00. The bar eases most of the way on its own and completes when the first frame is drawn.
 */
@Composable
internal fun StartCurtain(movie: Movie, label: String, done: Boolean, error: String? = null, actions: @Composable () -> Unit = {}) {
    val info = rememberInfo(movie)
    val bar = remember(movie.key) { Animatable(0.04f) }
    LaunchedEffect(movie.key, done) {
        if (done) bar.animateTo(1f, tween(200))
        else bar.animateTo(0.92f, tween(8_000, easing = LinearOutSlowInEasing))
    }
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(enabled = false) {}) {
        Cover(movie.key, movie.mini, movie.posterFileId ?: movie.thumbFileId, Modifier.fillMaxSize())
        (info?.backdrop ?: info?.poster)?.let { UrlImage(Meta.img("w1280", it), Modifier.fillMaxSize(), maxPx = 1280, placeholder = Color.Transparent) }
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.88f)))))
        Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (info?.logo != null) {
                UrlImage(Meta.img("w500", info.logo), Modifier.width(minOf(300.dp, com.dote.relay.ui.LocalWindow.current.width * 0.8f)).height(96.dp), contentScale = ContentScale.Fit, maxPx = 500, placeholder = Color.Transparent)
            } else {
                Text(info?.title ?: movie.show ?: movie.title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (error == null) {
                Text(label, color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
                Box(Modifier.width(220.dp).height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f))) {
                    Box(Modifier.fillMaxWidth(bar.value).fillMaxHeight().clip(CircleShape).background(Accent))
                }
            } else {
                Text(error, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 420.dp))
                actions()
            }
        }
    }
}

// ---- Subtitles ----

internal data class SubCue(val start: Long, val end: Long, val text: String)

/** Reads SubRip, WebVTT and ASS/SSA subtitle files into timed lines. Pure, so it can be tested. */
internal object SubtitleParser {
    private val TIME = Regex("""(?:(\d+):)?(\d{1,2}):(\d{2})[,.](\d{1,3})\s*-->\s*(?:(\d+):)?(\d{1,2}):(\d{2})[,.](\d{1,3})""")
    private val TAGS = Regex("""<[^>]+>|\{[^\}]*\}""")

    private fun ms(h: String, m: String, s: String, f: String) =
        (h.toLongOrNull() ?: 0) * 3_600_000 + m.toLong() * 60_000 + s.toLong() * 1_000 + f.padEnd(3, '0').take(3).toLong()

    fun parse(text: String, fileName: String): List<SubCue> {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val cues = if (ext == "ass" || ext == "ssa") ass(text) else srt(text)
        return cues.filter { it.text.isNotBlank() && it.end > it.start }.sortedBy { it.start }
    }

    private fun srt(text: String): List<SubCue> {
        val out = ArrayList<SubCue>()
        val lines = text.replace("\r", "").removePrefix("﻿").lines()
        var i = 0
        while (i < lines.size) {
            val m = TIME.find(lines[i])
            if (m == null) { i++; continue }
            val g = m.groupValues
            val start = ms(g[1], g[2], g[3], g[4])
            val end = ms(g[5], g[6], g[7], g[8])
            val body = StringBuilder()
            i++
            while (i < lines.size && lines[i].isNotBlank()) {
                if (body.isNotEmpty()) body.append('\n')
                body.append(lines[i].replace(TAGS, "").trim())
                i++
            }
            out += SubCue(start, end, body.toString().trim())
        }
        return out
    }

    private fun assTime(t: String): Long? {
        val p = t.trim().split(':', '.')
        if (p.size < 4) return null
        return ms(p[0], p[1], p[2], (p[3].toLongOrNull()?.times(10) ?: return null).toString().padStart(3, '0'))
    }

    private fun ass(text: String): List<SubCue> = text.replace("\r", "").lines().filter { it.startsWith("Dialogue:") }.mapNotNull { line ->
        val f = line.removePrefix("Dialogue:").split(',', limit = 10)
        if (f.size < 10) return@mapNotNull null
        val start = assTime(f[1]) ?: return@mapNotNull null
        val end = assTime(f[2]) ?: return@mapNotNull null
        SubCue(start, end, f[9].replace("\\N", "\n").replace("\\n", "\n").replace(TAGS, "").trim())
    }

    /** A file's text: UTF-8 when it is valid UTF-8, otherwise the common Western code page. */
    fun decode(bytes: ByteArray): String = runCatching {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    }.getOrElse { String(bytes, charset("windows-1252")) }
}

/** A subtitle file posted in a chat. */
internal data class SubFile(val name: String, val fileId: Int, val messageId: Long)

/** Subtitle files near the film in its chat, or named like it, best match first. */
private suspend fun findSubtitleFiles(movie: Movie): List<SubFile> = withContext(Dispatchers.IO) {
    val td = Telegram.client
    val doc = SearchMessagesFilterDocument()
    val near = runCatching { td.searchChatMessages(movie.chatId, null, "", null, movie.messageId, -25, 50, doc).value().messages.toList() }.getOrDefault(emptyList())
    val named = runCatching { td.searchChatMessages(movie.chatId, null, movie.show ?: movie.title, null, 0, 0, 50, doc).value().messages.toList() }.getOrDefault(emptyList())
    val tag = if (movie.isEpisode) Regex("""(?i)S0?${movie.season ?: 1}\s*E0?${movie.episode}\b|\b${movie.season ?: 1}x0?${movie.episode}\b""") else null
    (near + named).distinctBy { it.id }.mapNotNull { m ->
        val d = (m.content as? MessageDocument)?.document ?: return@mapNotNull null
        val ext = d.fileName.substringAfterLast('.', "").lowercase()
        if (ext in setOf("srt", "vtt", "ass", "ssa")) SubFile(d.fileName, d.document.id, m.id) else null
    }.sortedWith(compareBy<SubFile>({ if (tag != null && tag.containsMatchIn(it.name)) 0 else 1 }, { abs(it.messageId - movie.messageId) }))
}

private suspend fun loadSubtitles(file: SubFile): List<SubCue> = withContext(Dispatchers.IO) {
    val f = Telegram.client.downloadFile(fileId = file.fileId, priority = 24, offset = 0, limit = 0, synchronous = true).value()
    SubtitleParser.parse(SubtitleParser.decode(File(f.local.path).readBytes()), file.name)
}

// ---- The player ----

private enum class Sheet { None, Audio, Subtitles, Playback }

/** Notices a skip past an intro (one long seek or several quick jumps) and remembers it for the show. */
private class IntroLearner(private val movie: Movie) {
    private var start = -1L
    private var end = 0L
    private var at = 0L

    fun jumped(from: Long, to: Long) {
        val show = movie.show ?: return
        val now = SystemClock.elapsedRealtime()
        if (to <= from) { start = -1; return }
        if (start >= 0 && now - at < 4_000 && abs(from - end) < 4_000) end = to else { start = from; end = to }
        at = now
        if (start < 10 * 60_000 && end - start in 20_000..180_000) Watching.setIntro(show, start, end)
    }
}

/**
 * Full-screen, landscape playback of a Telegram video as it downloads. The first moments show the
 * start screen instead of a black frame at 00:00. Gestures: tap for controls, double-tap either
 * side to skip 10 seconds, swipe up or down on the left for brightness and on the right for
 * volume, pinch to fill the screen. Subtitles come from the file itself or from a subtitle file
 * in the same chat, with adjustable timing and size. Series skip intros the viewer has skipped
 * before and count down into the next episode.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun MoviePlayer(movie: Movie, onClose: () -> Unit, onNext: (Movie) -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val player = remember {
        ExoPlayer.Builder(context)
            // Telegram files stream through TelegramDataSource; subtitle files on disk through the default one.
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, TelegramDataSource.Factory())))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            // Start after about a second of video and keep up to two minutes ahead.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 120_000, 1_000, 2_500).setPrioritizeTimeOverSizeThresholds(true).build())
            .build()
    }

    // Per-film state; a new episode starts fresh.
    var ready by remember(movie.key) { mutableStateOf(false) }
    var error by remember(movie.key) { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(1f) }
    var scrubbing by remember { mutableStateOf<Long?>(null) }
    var audioGroups by remember { mutableStateOf<List<Tracks.Group>>(emptyList()) }
    var controls by remember { mutableStateOf(false) }
    var poked by remember { mutableIntStateOf(0) }
    var fill by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(Sheet.None) }
    var autoplay by remember { mutableStateOf(Watching.autoplayNext) }
    var nextDismissed by remember(movie.key) { mutableStateOf(false) }
    var introSkipped by remember(movie.key) { mutableStateOf(false) }
    val learner = remember(movie.key) { IntroLearner(movie) }
    val next = remember(movie.key) { MovieLibrary.nextEpisode(movie) }
    val intro = remember(movie.key) { movie.show?.let(Watching::intro) }
    val resumeAt = remember(movie.key) { Watching.resumeAt(movie) }

    // Subtitles.
    var embeddedText by remember { mutableStateOf("") }
    var textGroups by remember { mutableStateOf<List<Tracks.Group>>(emptyList()) }
    var external by remember(movie.key) { mutableStateOf<List<SubCue>?>(null) }
    var externalName by remember(movie.key) { mutableStateOf<String?>(null) }
    var subOffset by remember(movie.key) { mutableLongStateOf(0L) }
    var subSize by remember { mutableIntStateOf(Watching.subtitleSize) }
    var subsOff by remember(movie.key) { mutableStateOf(false) }

    // Gestures.
    val window = activity?.window
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    val maxVolume = remember { audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 1 }
    var brightness by remember { mutableFloatStateOf(window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f) }
    var volume by remember { mutableFloatStateOf((audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0).toFloat() / maxVolume) }
    var level by remember { mutableStateOf<Pair<Boolean, Float>?>(null) } // brightness?, value
    var levelJob by remember { mutableStateOf<Job?>(null) }
    var skipFlash by remember { mutableStateOf<Pair<Boolean, Int>?>(null) } // forward?, seconds
    var flashJob by remember { mutableStateOf<Job?>(null) }
    var zoomNote by remember { mutableStateOf<String?>(null) }

    fun poke() { poked++ }
    fun seekTo(to: Long) {
        val from = player.currentPosition
        val target = if (duration > 0) to.coerceIn(0, duration - 500) else to.coerceAtLeast(0)
        player.seekTo(target)
        position = target
        learner.jumped(from, target)
    }
    fun seekBy(delta: Long) = seekTo(player.currentPosition + delta)
    fun setBrightness(v: Float) {
        brightness = v.coerceIn(0.02f, 1f)
        window?.attributes = window?.attributes?.apply { screenBrightness = brightness }
    }
    fun setVolume(v: Float) {
        volume = v.coerceIn(0f, 1f)
        audio?.setStreamVolume(AudioManager.STREAM_MUSIC, (volume * maxVolume).roundToInt(), 0)
    }
    fun showLevel(isBrightness: Boolean, v: Float) {
        level = isBrightness to v
        levelJob?.cancel()
        levelJob = scope.launch { delay(700); level = null }
    }
    fun flash(forward: Boolean) {
        val now = skipFlash
        skipFlash = forward to (if (now != null && now.first == forward) now.second + 10 else 10)
        flashJob?.cancel()
        flashJob = scope.launch { delay(650); skipFlash = null }
    }
    fun selectEmbedded(group: Tracks.Group?) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().apply {
            if (group == null) setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            else setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
        }.build()
    }
    fun goNext(target: Movie) {
        // Skipping the credits counts the episode as watched.
        Watching.save(movie, player.duration.coerceAtLeast(1), player.duration.coerceAtLeast(1), sync = true)
        MovieDownloads.episodeFinished(movie)
        onNext(target)
    }

    BackHandler { if (sheet != Sheet.None) sheet = Sheet.None else onClose() }

    DisposableEffect(Unit) {
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        val before = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { ready = true }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                // A file with no picture never draws a first frame; playing is enough then.
                if (isPlaying) scope.launch { delay(1_500); ready = true }
            }
            override fun onPlaybackStateChanged(state: Int) { buffering = state == Player.STATE_BUFFERING }
            override fun onPlayerError(e: PlaybackException) {
                error = "This file couldn't be played here (${e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')}). Another player may handle it."
            }
            override fun onCues(cueGroup: CueGroup) { embeddedText = cueGroup.cues.mapNotNull { it.text?.toString() }.joinToString("\n") }
            override fun onTracksChanged(tracks: Tracks) {
                textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
                audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
            }
        }
        player.addListener(listener)
        // Sound goes wherever Connect says: earbuds, the phone's speaker, or Android's own choice.
        val stopRouting = com.dote.relay.player.AudioOutput.listen { device -> player.setPreferredAudioDevice(device) }
        onDispose {
            stopRouting()
            player.removeListener(listener)
            player.release()
            bars?.show(WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
            activity?.requestedOrientation = before ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // The film's file is checked against its message first (the start screen covers this moment),
    // so the card that was tapped is always the film that plays.
    LaunchedEffect(movie.key) {
        player.stop()
        player.clearMediaItems()
        val current = MovieLibrary.resolve(movie)
        player.setMediaItem(MediaItem.Builder().setUri(com.dote.relay.player.movieUri(current.fileId, current.key)).setMediaId(current.key).build())
        player.prepare()
        if (resumeAt > 0) player.seekTo(resumeAt)
        player.playWhenReady = true
        MovieDownloads.episodeStarted(current)
    }
    DisposableEffect(movie.key) {
        val ended = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state != Player.STATE_ENDED) return
                Watching.save(movie, player.duration, player.duration, sync = true)
                MovieDownloads.episodeFinished(movie)
                when {
                    next != null && autoplay && !nextDismissed -> onNext(next)
                    next != null -> { controls = true; nextDismissed = false }
                    else -> onClose()
                }
            }
        }
        player.addListener(ended)
        onDispose {
            if (player.duration > 0) Watching.save(movie, player.currentPosition, player.duration)
            player.removeListener(ended)
        }
    }

    // The clock for the controls, subtitles, skip intro and next episode; progress is saved every few seconds.
    LaunchedEffect(movie.key) {
        var tick = 0
        while (true) {
            position = player.currentPosition
            buffered = player.bufferedPosition
            duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
            if (++tick % 25 == 0 && duration > 0) Watching.save(movie, position, duration)
            delay(200)
        }
    }
    // Controls step aside after a few seconds of playing untouched.
    LaunchedEffect(controls, playing, poked, sheet, scrubbing) {
        if (controls && playing && sheet == Sheet.None && scrubbing == null) { delay(3_500); controls = false }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    this.player = player
                    subtitleView?.visibility = View.GONE
                    keepScreenOn = true
                }
            },
            update = { it.resizeMode = if (fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT },
            modifier = Modifier.fillMaxSize(),
        )

        // Gestures cover the picture; the controls above take their own taps.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { controls = !controls; poke() },
                        onDoubleTap = { o ->
                            val forward = o.x > size.width / 2
                            seekBy(if (forward) 10_000 else -10_000)
                            flash(forward)
                        },
                    )
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val left = down.position.x < size.width / 2
                        var mode = 0 // 0 undecided, 1 swipe, 2 pinch
                        var drag = Offset.Zero
                        var zoom = 1f
                        while (true) {
                            val e = awaitPointerEvent()
                            if (e.changes.none { it.pressed }) break
                            if (e.changes.size > 1) {
                                mode = 2
                                zoom *= e.calculateZoom()
                                e.changes.forEach { it.consume() }
                            } else if (mode != 2) {
                                val c = e.changes.first()
                                val d = c.positionChange()
                                drag += d
                                if (mode == 0 && abs(drag.y) > viewConfiguration.touchSlop && abs(drag.y) > abs(drag.x) * 1.4f) mode = 1
                                if (mode == 1) {
                                    val f = -d.y / (size.height * 0.75f)
                                    if (left) { setBrightness(brightness + f); showLevel(true, brightness) }
                                    else { setVolume(volume + f); showLevel(false, volume) }
                                    c.consume()
                                }
                            }
                        }
                        if (mode == 2) {
                            val want = when { zoom > 1.08f -> true; zoom < 0.93f -> false; else -> fill }
                            if (want != fill) {
                                fill = want
                                zoomNote = if (want) "Filling the screen" else "Whole picture"
                                scope.launch { delay(900); zoomNote = null }
                            }
                        }
                    }
                },
        )

        // Subtitles: from a chosen file (with the viewer's timing), or the film's own track.
        val line = when {
            subsOff -> ""
            external != null -> {
                val t = position - subOffset
                external!!.lastOrNull { it.start <= t }?.takeIf { it.end >= t }?.text.orEmpty()
            }
            else -> embeddedText
        }
        if (line.isNotBlank() && ready) {
            Text(
                line,
                style = TextStyle(color = Color.White, fontSize = subSize.sp, lineHeight = (subSize * 1.25f).sp, textAlign = TextAlign.Center, shadow = Shadow(Color.Black, Offset(0f, 2f), 6f)),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (controls) 96.dp else 28.dp, start = 48.dp, end = 48.dp)
                    .clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        // Brightness and volume while swiping.
        level?.let { (isBrightness, v) ->
            Column(
                Modifier.align(if (isBrightness) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 40.dp)
                    .clip(RoundedCornerShape(22.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(vertical = 14.dp, horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Glyph(if (isBrightness) Icons.Sun else Icons.Volume, null, Color.White, Modifier.size(20.dp))
                Box(Modifier.width(5.dp).height(120.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f)), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(v.coerceIn(0f, 1f)).clip(CircleShape).background(Color.White))
                }
                Text("${(v * 100).roundToInt()}", color = Color.White, fontSize = 12.sp)
            }
        }
        // Double-tap skips.
        skipFlash?.let { (forward, seconds) ->
            Box(Modifier.align(if (forward) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 70.dp).size(92.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Glyph(if (forward) Icons.Forward else Icons.Rewind, null, Color.White, Modifier.size(28.dp))
                    Text("${seconds}s", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        zoomNote?.let { Text(it, color = Color.White, fontSize = 14.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 28.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 14.dp, vertical = 7.dp)) }
        if (buffering && ready && !controls) {
            androidx.compose.material3.CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.align(Alignment.Center).size(42.dp))
        }

        // Controls.
        AnimatedVisibility(controls && ready, enter = fadeIn(tween(180)), exit = fadeOut(tween(220)), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().height(110.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent))))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(170.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
                // Top: back, the title, and opening elsewhere.
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundIcon(Icons.Back, "Close player") { onClose() }
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(movie.show ?: movie.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (movie.isEpisode) Text("Season ${movie.season ?: 1} · Episode ${movie.episode}", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                    }
                    RoundIcon(Icons.Cast, "Cast to a TV") { ExternalOpen.open(movie, network = true); onClose() }
                    RoundIcon(Icons.Share, "Open in another app") { ExternalOpen.open(movie, network = false); onClose() }
                }
                // Middle: back 10, play or pause, forward 10.
                Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(46.dp)) {
                    RoundIcon(Icons.Rewind, "Back 10 seconds", big = true) { seekBy(-10_000); flash(false); poke() }
                    Box(Modifier.size(76.dp).pressable(0.9f) { if (player.isPlaying) player.pause() else player.play(); poke() }.clip(CircleShape).background(Color.White.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        if (buffering) androidx.compose.material3.CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(40.dp))
                        else Glyph(if (playing) Icons.Pause else Icons.Play, if (playing) "Pause" else "Play", Color.White, Modifier.size(38.dp))
                    }
                    RoundIcon(Icons.Forward, "Forward 10 seconds", big = true) { seekBy(10_000); flash(true); poke() }
                }
                // Bottom: times and the seek bar, then the quick settings.
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatTime(scrubbing ?: position), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("  /  " + formatTime(duration), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                        Spacer(Modifier.weight(1f))
                        Text("−" + formatTime((duration - (scrubbing ?: position)).coerceAtLeast(0)) + " left", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                    }
                    VideoSeekBar(
                        position = position, buffered = buffered, duration = duration, intro = intro,
                        onScrub = { scrubbing = it; poke() },
                        onSeek = { seekTo(it); poke() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ControlChip(Icons.Volume, if (audioGroups.size > 1) "Audio · ${audioGroups.size}" else "Audio") { sheet = Sheet.Audio }
                        ControlChip(Icons.Subtitles, when { subsOff -> "Subtitles off"; externalName != null -> "Subtitles · file"; else -> "Subtitles" }) { sheet = Sheet.Subtitles }
                        ControlChip(Icons.Timer, if (speed == 1f) "Speed" else "${speed.toString().removeSuffix(".0")}×") { sheet = Sheet.Playback }
                        ControlChip(Icons.Fill, if (fill) "Fill" else "Fit", on = fill) { fill = !fill; poke() }
                        Spacer(Modifier.weight(1f))
                        if (next != null) ControlChip(Icons.Next, "Next episode", strong = true) { goNext(next) }
                    }
                }
            }
        }
        // Skip intro, once the show's intro is known.
        val showSkip = ready && intro != null && !introSkipped && position in (intro.first - 20_000)..(intro.second - 3_000)
        AnimatedVisibility(showSkip, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = if (controls) 92.dp else 34.dp)) {
            Text(
                "Skip intro", color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.pressable(0.94f) { intro?.let { seekTo(it.second) }; introSkipped = true }.clip(RoundedCornerShape(8.dp)).background(Color.White).padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }

        // Next episode, in the last 40 seconds, counting down when autoplay is on.
        val remaining = duration - position
        val showNext = ready && next != null && !nextDismissed && duration > 60_000 && remaining <= 40_000
        AnimatedVisibility(
            showNext,
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = if (controls) 92.dp else 30.dp),
        ) {
            if (next != null) NextEpisodeCard(next, autoplay, onPlay = { goNext(next) }, onCancel = { nextDismissed = true })
        }

        // Audio, subtitles and playback settings slide in from the right, one panel with tabs.
        AnimatedVisibility(sheet != Sheet.None, enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut(), modifier = Modifier.align(Alignment.CenterEnd)) {
            var tab by remember { mutableStateOf(Sheet.Audio) }
            LaunchedEffect(sheet) { if (sheet != Sheet.None) tab = sheet }
            Column(
                Modifier.width(minOf(380.dp, com.dote.relay.ui.LocalWindow.current.width * 0.9f)).fillMaxHeight().background(Color(0xF5121212)).clickable(enabled = false) {}.padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.08f)).padding(3.dp)) {
                        listOf(Sheet.Audio to "Audio", Sheet.Subtitles to "Subtitles", Sheet.Playback to "Playback").forEach { (s, label) ->
                            val on = tab == s
                            Text(
                                label, color = if (on) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f).clip(RoundedCornerShape(17.dp)).background(if (on) Color.White else Color.Transparent).clickable { tab = s }.padding(vertical = 8.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    RoundIcon(Icons.Close, "Close") { sheet = Sheet.None }
                }
                Column(Modifier.fillMaxWidth().weight(1f).padding(top = 10.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (tab) {
                        Sheet.Audio -> AudioTab(audioGroups) { g ->
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, 0)).build()
                        }
                        Sheet.Subtitles -> SubtitlesTab(
                            movie = movie,
                            groups = textGroups,
                            selectedExternal = externalName,
                            off = subsOff,
                            offset = subOffset,
                            size = subSize,
                            onOff = { subsOff = true; external = null; externalName = null; selectEmbedded(null) },
                            onEmbedded = { g -> subsOff = false; external = null; externalName = null; selectEmbedded(g) },
                            onFile = { name, cues -> subsOff = false; external = cues; externalName = name; subOffset = 0; selectEmbedded(null) },
                            onOffset = { subOffset = it },
                            onSize = { subSize = it; Watching.subtitleSize = it },
                        )
                        else -> PlaybackTab(
                            speed = speed, onSpeed = { speed = it; player.setPlaybackSpeed(it) },
                            fill = fill, onFill = { fill = it },
                            episode = movie.isEpisode, autoplay = autoplay, onAutoplay = { autoplay = it; Watching.autoplayNext = it },
                        )
                    }
                }
            }
        }
        // The start screen stays until the first frame is drawn.
        AnimatedVisibility(!ready || error != null, enter = fadeIn(tween(0)), exit = fadeOut(tween(450))) {
            StartCurtain(
                movie,
                when {
                    resumeAt > 0 -> "Resuming at ${formatTime(resumeAt)}"
                    movie.isEpisode -> "Season ${movie.season ?: 1} · Episode ${movie.episode}"
                    else -> "Starting"
                },
                done = ready,
                error = error,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pill("Open in another app", true) { ExternalOpen.open(movie, network = false); onClose() }
                    Pill("Close", false) { onClose() }
                }
            }
        }
    }
}

@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, big: Boolean = false, on: Boolean = false, onClick: () -> Unit) {
    val s = if (big) 56 else 42
    Box(
        Modifier.size(s.dp).pressable(0.88f, onClick).clip(CircleShape).background(if (on) Accent.copy(alpha = 0.3f) else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, description, if (on) Accent else Color.White, Modifier.size((if (big) 32 else 22).dp)) }
}

@Composable
private fun Pill(label: String, strong: Boolean, onClick: () -> Unit) {
    Text(
        label, color = if (strong) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.pressable(0.94f, onClick).clip(RoundedCornerShape(18.dp)).background(if (strong) Color.White else Color.White.copy(alpha = 0.16f)).padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

@Composable
private fun NextEpisodeCard(next: Movie, autoplay: Boolean, onPlay: () -> Unit, onCancel: () -> Unit) {
    var left by remember(next.key) { mutableIntStateOf(10) }
    if (autoplay) {
        LaunchedEffect(next.key) {
            while (left > 0) { delay(1_000); left-- }
            onPlay()
        }
    }
    val info = rememberInfo(next)
    Row(
        Modifier.width(minOf(360.dp, com.dote.relay.ui.LocalWindow.current.width * 0.92f)).clip(RoundedCornerShape(14.dp)).background(Color(0xEE1C1C1E)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(112.dp).height(64.dp).clip(RoundedCornerShape(8.dp)).background(Color.DarkGray)) {
            Cover(next.key, next.mini, next.thumbFileId, Modifier.fillMaxSize())
            (info?.backdrop)?.let { UrlImage(Meta.img("w300", it), Modifier.fillMaxSize(), maxPx = 300, placeholder = Color.Transparent) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (autoplay) "Next episode in ${left}s" else "Next episode", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
            Text("S${next.season ?: 1} · E${next.episode}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Play now", true, onPlay)
                Pill(if (autoplay) "Cancel" else "Later", false, onCancel)
            }
        }
    }
}

/**
 * The seek bar: a thin line that thickens while dragged, with what's loaded shown in lighter grey,
 * a known intro marked, and the time floating above the finger while scrubbing.
 */
@Composable
private fun VideoSeekBar(position: Long, buffered: Long, duration: Long, intro: Pair<Long, Long>?, onScrub: (Long?) -> Unit, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val fraction = drag ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val thick by androidx.compose.animation.core.animateDpAsState(if (drag != null) 8.dp else 4.dp, label = "seekThickness")
    val knob by androidx.compose.animation.core.animateDpAsState(if (drag != null) 10.dp else 7.dp, label = "seekKnob")
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier
            .height(44.dp)
            .pointerInput(duration) {
                detectTapGestures { o -> if (duration > 0) onSeek(((o.x / size.width).coerceIn(0f, 1f) * duration).toLong()) }
            }
            .pointerInput(duration) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f); onScrub((drag!! * duration).toLong()) },
                    onDragEnd = { drag?.let { onSeek((it * duration).toLong()) }; drag = null; onScrub(null) },
                    onDragCancel = { drag = null; onScrub(null) },
                ) { change, _ ->
                    change.consume()
                    drag = (change.position.x / size.width).coerceIn(0f, 1f)
                    onScrub((drag!! * duration).toLong())
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val width = maxWidth
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(24.dp)) {
            val h = thick.toPx()
            val y = size.height / 2
            val r = androidx.compose.ui.geometry.CornerRadius(h / 2)
            fun bar(from: Float, to: Float, color: Color) {
                if (to > from) drawRoundRect(color, Offset(from * size.width, y - h / 2), androidx.compose.ui.geometry.Size((to - from) * size.width, h), r)
            }
            bar(0f, 1f, Color.White.copy(alpha = 0.22f))
            if (duration > 0) bar(0f, (buffered.toFloat() / duration).coerceIn(0f, 1f), Color.White.copy(alpha = 0.4f))
            if (intro != null && duration > 0) bar(intro.first.toFloat() / duration, intro.second.toFloat() / duration, Color(0x99FF6B4A))
            bar(0f, fraction, Accent)
            drawCircle(Color.White, knob.toPx(), Offset(fraction * size.width, y))
        }
        drag?.let { f ->
            Text(
                formatTime((f * duration).toLong()), color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart)
                    .offset(x = (width * f - 30.dp).coerceIn(0.dp, width - 60.dp), y = (-30).dp)
                    .width(60.dp).clip(RoundedCornerShape(8.dp)).background(Color.White).padding(vertical = 4.dp),
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** A quick setting under the seek bar: an icon and what it is set to. */
@Composable
private fun ControlChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean = false, strong: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.pressable(0.94f, onClick).clip(RoundedCornerShape(18.dp))
            .background(when { strong -> Color.White; on -> Accent.copy(alpha = 0.25f); else -> Color.White.copy(alpha = 0.12f) })
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val ink = if (strong) Color.Black else if (on) Accent else Color.White
        Glyph(icon, null, ink, Modifier.size(16.dp))
        Text(label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun AudioTab(groups: List<Tracks.Group>, onSelect: (Tracks.Group) -> Unit) {
    Heading("Audio track")
    if (groups.isEmpty()) Text("This file has one audio track.", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
    groups.forEachIndexed { i, g ->
        val f = g.getTrackFormat(0)
        val language = f.language?.takeIf { it != "und" }?.let { java.util.Locale(it).displayLanguage.takeIf { d -> d.isNotBlank() } }
        val channels = when (f.channelCount) { 1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> null }
        val name = listOfNotNull(f.label ?: language ?: "Track ${i + 1}", channels).joinToString(" · ")
        Choice(name, g.isSelected) { onSelect(g) }
    }
    Text("Films with two languages (dual audio) list both here.", color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun PlaybackTab(speed: Float, onSpeed: (Float) -> Unit, fill: Boolean, onFill: (Boolean) -> Unit, episode: Boolean, autoplay: Boolean, onAutoplay: (Boolean) -> Unit) {
    Heading("Speed")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
            val on = s == speed
            Text(
                if (s == 1f) "Normal" else "${s.toString().removeSuffix(".0")}×", color = if (on) Color.Black else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (on) Color.White else Color.White.copy(alpha = 0.1f)).clickable { onSpeed(s) }.padding(vertical = 8.dp),
            )
        }
    }
    Heading("Picture")
    Choice("Whole picture", !fill) { onFill(false) }
    Choice("Fill the screen (pinch also works)", fill) { onFill(true) }
    if (episode) {
        Heading("Series")
        Choice(if (autoplay) "Play the next episode automatically: on" else "Play the next episode automatically: off", autoplay) { onAutoplay(!autoplay) }
    }
    Heading("Gestures")
    Text("Double-tap a side to skip 10 seconds. Swipe up or down on the left for brightness, on the right for volume.", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
}

@OptIn(UnstableApi::class)
@Composable
private fun SubtitlesTab(
    movie: Movie,
    groups: List<Tracks.Group>,
    selectedExternal: String?,
    off: Boolean,
    offset: Long,
    size: Int,
    onOff: () -> Unit,
    onEmbedded: (Tracks.Group) -> Unit,
    onFile: (String, List<SubCue>) -> Unit,
    onOffset: (Long) -> Unit,
    onSize: (Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var files by remember(movie.key) { mutableStateOf<List<SubFile>?>(null) }
    var loading by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(movie.key) { files = runCatching { findSubtitleFiles(movie) }.getOrDefault(emptyList()) }
    Choice("Off", off, onOff)
    if (groups.isNotEmpty()) Heading("In the file")
    groups.forEachIndexed { i, g ->
        val f = g.getTrackFormat(0)
        val name = listOfNotNull(f.label, f.language?.takeIf { it != "und" }?.let { java.util.Locale(it).displayLanguage.takeIf { d -> d.isNotBlank() } }).distinct().joinToString(" · ").ifBlank { "Track ${i + 1}" }
        Choice(name, !off && selectedExternal == null && g.isSelected) { onEmbedded(g) }
    }
    Heading("From the chat")
    when {
        files == null -> Text("Looking for subtitle files…", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
        files!!.isEmpty() -> Text("No .srt, .vtt or .ass files near this video in its chat.", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
        else -> files!!.take(12).forEach { f ->
            Choice(if (loading == f.name) "${f.name} (loading…)" else f.name, selectedExternal == f.name) {
                loading = f.name
                problem = null
                scope.launch {
                    val cues = runCatching { loadSubtitles(f) }.getOrNull()
                    loading = null
                    if (cues.isNullOrEmpty()) problem = "That file had no readable subtitles." else onFile(f.name, cues)
                }
            }
        }
    }
    problem?.let { Text(it, color = CinemaRed, fontSize = 13.sp) }
    Heading("Timing")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Pill("−0.5s", false) { onOffset(offset - 500) }
        Text(
            when { offset == 0L -> "In sync"; offset > 0 -> "%.1fs later".format(offset / 1000f); else -> "%.1fs earlier".format(-offset / 1000f) },
            color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
        )
        Pill("+0.5s", false) { onOffset(offset + 500) }
    }
    Text(if (selectedExternal != null) "Later shows each line later; earlier shows it sooner." else "Timing applies to subtitle files from the chat.", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
    Heading("Size")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Pill("A−", false) { onSize((size - 2).coerceAtLeast(12)) }
        Text("$size", color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
        Pill("A+", false) { onSize((size + 2).coerceAtMost(40)) }
    }
}
@Composable
private fun Heading(text: String) = Text(text, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))

@Composable
private fun Choice(label: String, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).background(if (on) Accent.copy(alpha = 0.16f) else Color.Transparent).padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = if (on) Accent else Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (on) Glyph(Icons.Check, null, Accent, Modifier.size(18.dp))
    }
}
