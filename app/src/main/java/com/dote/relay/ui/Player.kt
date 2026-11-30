package com.dote.relay.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.dote.relay.data.Follows
import com.dote.relay.data.Library
import com.dote.relay.data.Likes
import com.dote.relay.data.Lyrics
import com.dote.relay.data.Music
import com.dote.relay.data.Song
import com.dote.relay.data.SongLyrics
import com.dote.relay.player.AudioOutput
import com.dote.relay.player.OutputDevice
import com.dote.relay.player.OutputKind
import com.dote.relay.player.Playback
import com.dote.relay.player.ShuffleMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.dote.relay.data.value

private val DefaultTint = Color(0xFF2B3A55)

/**
 * Where the song is and how long it is, polled from the player. Kept as state objects and read
 * only where they are shown, so the seek bar moving doesn't redraw the whole Now Playing screen.
 */
private class Progress(val position: androidx.compose.runtime.State<Long>, val length: androidx.compose.runtime.State<Long>)

@Composable
private fun rememberProgress(intervalMs: Long = 500): Progress {
    val position = remember { mutableLongStateOf(0L) }
    val length = remember { mutableLongStateOf(0L) }
    LaunchedEffect(intervalMs) {
        while (true) {
            val (p, l) = Playback.progress()
            position.longValue = p
            length.longValue = l
            delay(intervalMs)
        }
    }
    return remember { Progress(position, length) }
}

/** The cover's colour, faded in when the song changes. */
@Composable
private fun rememberTint(song: Song?): Color {
    val picked by produceState(DefaultTint, song?.id) { value = song?.let { coverColor(it) } ?: DefaultTint }
    val animated by animateColorAsState(picked, tween(600), label = "tint")
    return animated
}

/**
 * A thin progress line with a small dot riding on it. Drag or tap to seek; the dot grows while
 * held so it is easy to see under a finger.
 */
@Composable
fun SeekBar(position: () -> Long, length: Long, modifier: Modifier = Modifier, light: Color = Color.White) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val fraction = drag ?: if (length > 0) (position().toFloat() / length).coerceIn(0f, 1f) else 0f
    val thumb by animateDpAsState(if (drag != null) 16.dp else 11.dp, label = "thumb")
    val track by animateDpAsState(if (drag != null) 5.dp else 3.dp, label = "track")
    Column(modifier.fillMaxWidth()) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .pointerInput(length) {
                    detectTapGestures { o -> if (length > 0) Playback.seekTo(((o.x / size.width).coerceIn(0f, 1f) * length).toLong()) }
                }
                .pointerInput(length) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = {
                            drag?.let { if (length > 0) Playback.seekTo((it * length).toLong()) }
                            drag = null
                        },
                        onDragCancel = { drag = null },
                    ) { change, _ -> drag = (change.position.x / size.width).coerceIn(0f, 1f) }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(track).clip(CircleShape).background(light.copy(alpha = 0.3f)))
            Box(Modifier.width(maxWidth * fraction).height(track).clip(CircleShape).background(light))
            Box(Modifier.offset(x = maxWidth * fraction - thumb / 2).size(thumb).clip(CircleShape).background(light))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(drag?.let { (it * length).toLong() } ?: position()), color = light.copy(alpha = 0.7f), fontSize = 12.sp)
            Text(formatTime(length), color = light.copy(alpha = 0.7f), fontSize = 12.sp)
        }
    }
}

private fun deviceIcon(kind: OutputKind): ImageVector = when (kind) {
    OutputKind.Bluetooth, OutputKind.Wired, OutputKind.Usb -> Icons.Headphones
    else -> Icons.Phone
}

/** Play and pause swap with a quick spin and scale rather than a jump cut. */
@Composable
private fun PlayPauseIcon(playing: Boolean, tint: Color, size: Int) {
    AnimatedContent(
        playing,
        transitionSpec = { (scaleIn(tween(180), 0.6f) + fadeIn(tween(180))) togetherWith (scaleOut(tween(140), 0.6f) + fadeOut(tween(140))) },
        label = "playPause",
    ) { p ->
        Glyph(if (p) Icons.Pause else Icons.Play, if (p) "Pause" else "Play", tint, Modifier.size(size.dp))
    }
}

/** ⊕ saves to Liked Songs; once saved it shows ✓, and tapping again picks playlists. */
@Composable
fun SaveButton(song: Song, size: Int = 26, modifier: Modifier = Modifier) {
    val nav = LocalNav.current
    val liked = Likes.ids.collectAsState()
    val on by remember(song.id) { derivedStateOf { Likes.isLiked(liked.value, song) } }
    // A small bounce when the song is saved.
    val pop = remember { Animatable(1f) }
    LaunchedEffect(on) {
        if (on) {
            pop.snapTo(0.6f)
            pop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = Spring.StiffnessMedium))
        }
    }
    IconButton(modifier = modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }, onClick = {
        if (on) nav.addToPlaylist(listOf(song))
        else {
            Likes.toggle(song)
            nav.notify("Added to Liked Songs")
        }
    }) {
        Glyph(if (on) Icons.Check else Icons.AddCircle, if (on) "Saved. Add to a playlist" else "Save to Liked Songs", if (on) Accent else Color.White, Modifier.size(size.dp))
    }
}

// ---- Mini player ----

@Composable
fun MiniPlayer(onOpen: () -> Unit, onDevice: () -> Unit) {
    val ui by Playback.ui.collectAsState()
    val device by AudioOutput.current.collectAsState()
    val song = ui.songId?.let(Library::song)
    val tint = rememberTint(song)
    val external = device.kind != OutputKind.Phone
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(tint)
            .clickable(onClick = onOpen),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 2.dp, top = 6.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (song != null) SongCover(song, Modifier.size(36.dp).clip(RoundedCornerShape(4.dp)))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (ui.songId != null && ui.songId in ui.smartPicks) Glyph(Icons.Sparkle, "Recommended by Smart Shuffle", Accent, Modifier.size(12.dp))
                    Text(
                        if (external) "${ui.title} • ${ui.artist}" else ui.title,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(),
                    )
                }
                if (external) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Glyph(if (device.kind == OutputKind.Bluetooth) Icons.Bluetooth else Icons.Headphones, null, Accent, Modifier.size(14.dp))
                        Text(device.name, color = Accent, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else Text(if (ui.heldByCall) "Paused for a call" else ui.artist, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // A linked Relay TV shows here, one tap from sending the music to it.
            val tvLinked = com.dote.relay.tv.TvLink.tvs.collectAsState().value.any { it.connected }
            IconButton(onClick = onDevice, modifier = Modifier.size(40.dp)) {
                Glyph(if (tvLinked && !external) Icons.Cast else deviceIcon(device.kind), "Connect to a device", if (external || tvLinked) Accent else Color.White, Modifier.size(22.dp))
            }
            if (song != null) SaveButton(song, 22, Modifier.size(40.dp))
            IconButton(onClick = Playback::toggle, modifier = Modifier.size(40.dp)) { PlayPauseIcon(ui.wantsPlay, Color.White, 24) }
        }
        MiniProgress()
    }
}

/**
 * The mini player's progress line. It polls the player on its own, so its twice-a-second update
 * redraws only this line rather than the whole mini player over the list you're scrolling.
 */
@Composable
private fun MiniProgress() {
    val fraction = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            val (p, l) = Playback.progress()
            fraction.floatValue = if (l > 0) (p.toFloat() / l).coerceIn(0f, 1f) else 0f
            delay(500)
        }
    }
    // Read inside the draw lambda only, so updates skip composition and layout.
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(2.dp)) {
        drawRect(Color.White.copy(alpha = 0.25f))
        drawRect(Color.White, size = Size(size.width * fraction.floatValue, size.height))
    }
}

// ---- Now playing ----

/** The sleep timer's choices in minutes, as Spotify offers them. */
private val SLEEP_MINUTES = listOf(5, 10, 15, 30, 45, 60)

/** The sleep timer: a set time, the end of this song, a time of your own, or off. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepSheet(ui: com.dote.relay.player.PlayerUi, onDismiss: () -> Unit) {
    val nav = LocalNav.current
    var custom by remember { mutableStateOf(false) }
    fun pick(block: () -> Unit, message: String) {
        block()
        nav.notify(message)
        onDismiss()
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Raised) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            val left = ui.sleepAt?.let { ((it - System.currentTimeMillis()) / 60_000L + 1).coerceAtLeast(1) }
            Text("Sleep timer", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp))
            Text(
                when {
                    ui.sleepEndOfSong -> "Music pauses at the end of this song"
                    left != null -> "Music pauses in $left min"
                    else -> "Music pauses after the time you pick"
                },
                color = Muted,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            SLEEP_MINUTES.forEach { m ->
                SleepLine(if (m == 60) "1 hour" else "$m minutes") { pick({ Playback.sleepIn(m) }, "Music will pause in ${if (m == 60) "1 hour" else "$m minutes"}") }
            }
            SleepLine("End of this song", selected = ui.sleepEndOfSong) { pick(Playback::sleepAtEndOfSong, "Music will pause at the end of this song") }
            SleepLine("Custom…") { custom = true }
            if (left != null || ui.sleepEndOfSong) SleepLine("Turn off timer", tint = Accent) { pick({ Playback.sleepIn(0) }, "Sleep timer off") }
        }
    }
    if (custom) {
        var text by remember { mutableStateOf("") }
        val minutes = text.toIntOrNull()?.takeIf { it in 1..720 }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { custom = false },
            containerColor = Raised,
            title = { Text("Pause music in…", color = Color.White) },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = text,
                    onValueChange = { v -> text = v.filter(Char::isDigit).take(3) },
                    singleLine = true,
                    label = { Text("Minutes (1 to 720)") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(enabled = minutes != null, onClick = {
                    val m = minutes ?: return@TextButton
                    custom = false
                    pick({ Playback.sleepIn(m) }, "Music will pause in $m minutes")
                }) { Text("Start", color = if (minutes != null) Accent else Muted) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { custom = false }) { Text("Cancel", color = Muted) } },
        )
    }
}

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

private fun speedLabel(speed: Float): String =
    (if (speed == speed.toInt().toFloat()) speed.toInt().toString() else "%.2f".format(java.util.Locale.US, speed).trimEnd('0').trimEnd('.')) + "×"

/** Playback speed from 0.5× to 2×. The choice sticks to the chat the song came from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeedSheet(ui: com.dote.relay.player.PlayerUi, onDismiss: () -> Unit) {
    val nav = LocalNav.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Raised) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Text("Playback speed", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp))
            Text(
                "Remembered for every song from this chat, so podcasts and audiobooks keep their speed while music stays normal.",
                color = Muted,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            SPEEDS.forEach { s ->
                SleepLine(if (s == 1f) "1× (normal)" else speedLabel(s), selected = ui.speed == s) {
                    Playback.setSpeed(s)
                    nav.notify(if (s == 1f) "Normal speed" else "Playing at ${speedLabel(s)}")
                    onDismiss()
                }
            }
        }
    }
}

@Composable
private fun SleepLine(label: String, selected: Boolean = false, tint: Color = Color.White, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = if (selected) Accent else tint, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (selected) Glyph(Icons.Check, "On", Accent, Modifier.size(20.dp))
    }
}

@Composable
fun NowPlaying(onClose: () -> Unit, onDevice: () -> Unit) {
    val nav = LocalNav.current
    val context = LocalContext.current
    val ui by Playback.ui.collectAsState()
    val device by AudioOutput.current.collectAsState()
    val follows by Follows.artists.collectAsState()
    val lyricsOn by Lyrics.enabled.collectAsState()
    val progress = rememberProgress(200)
    val length = progress.length.value
    var showLyrics by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    val song = ui.songId?.let(Library::song)
    val tint = rememberTint(song)
    val lyrics by produceState<SongLyrics?>(null, song?.id, length > 0, lyricsOn) {
        value = null
        if (song != null && length > 0) value = runCatching { Lyrics.forSong(song, length) }.getOrNull()
    }
    // Changes only when the sung line does, so the screen redraws once a line rather than five times a second.
    val currentLyrics = lyrics
    val line by remember(currentLyrics) { derivedStateOf { currentLyrics?.indexAt(progress.position.value) ?: -1 } }
    val lead = song?.let { Music.artistNames(it).firstOrNull() }
    val external = device.kind != OutputKind.Phone
    val window = LocalWindow.current
    // A tablet or a phone on its side: the cover on the left, the controls beside it.
    val wide = window.sideBySide
    val artScale by animateFloatAsState(if (ui.isPlaying) 1f else 0.92f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow), label = "art")
    // The art eases down a little while paused, and cross-fades when the song changes.
    val art: @Composable (Modifier) -> Unit = { m ->
        Box(
            m.graphicsLayer { scaleX = artScale; scaleY = artScale }.clip(RoundedCornerShape(8.dp)).background(Raised),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(song, animationSpec = tween(450), label = "cover") { s ->
                if (s != null) SongCover(s, Modifier.fillMaxSize())
            }
            if (ui.isBuffering) CircularProgressIndicator(color = Color.White)
        }
    }

    Row(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(0f to tint, 0.75f to Panel, 1f to Panel))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalArrangement = Arrangement.Center,
    ) {
    if (wide) {
        Box(Modifier.weight(0.45f).fillMaxHeight().padding(24.dp), contentAlignment = Alignment.Center) {
            art(Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true))
        }
    }
    Column(
        Modifier
            .then(if (wide) Modifier.weight(0.55f) else Modifier.widthIn(max = 640.dp).fillMaxWidth())
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Glyph(Icons.Down, "Close player", Color.White, Modifier.size(28.dp)) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val source = ui.source
                if (source != null) {
                    Text("Playing from ${source.kind}", color = Color.White, fontSize = 11.sp, maxLines = 1)
                    Text(source.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else Text("Now playing", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            if (song != null) IconButton(onClick = { nav.songMenu(song, null) }) { Glyph(Icons.More, "More options") } else Spacer(Modifier.size(48.dp))
        }
        if (!wide) {
            Spacer(Modifier.height(28.dp))
            // Square and as wide as the screen, but never so tall the controls fall off a short screen.
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                art(Modifier.size(minOf(maxWidth, window.height * 0.5f)))
            }
        }
        // The line being sung, shown over the title the way the full lyrics view would.
        Box(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(top = 20.dp), contentAlignment = Alignment.BottomStart) {
            val current = lyrics?.lines?.getOrNull(line)?.text
            if (!current.isNullOrBlank()) Text(current, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 24.sp)
        }
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(ui.title, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.basicMarquee())
                Text(
                    ui.artist,
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (lead != null) Modifier.clickable { onClose(); nav.open(Screen.Artist(Music.artistKey(lead), lead)) } else Modifier,
                )
            }
            if (song != null) SaveButton(song, 30)
        }
        if (song != null && song.id in ui.smartPicks) SmartPickBar(song)
        if (ui.heldByCall) {
            Text(
                "Paused for a call. Music comes back when it ends, or tap pause to keep it paused.",
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        SeekBar({ progress.position.value }, length, Modifier.padding(top = 10.dp))
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // Off, shuffle, then Smart Shuffle where the list allows it, then off.
                IconButton(onClick = {
                    Playback.toggleShuffle()
                    nav.notify(
                        when (Playback.ui.value.shuffleMode) {
                            ShuffleMode.Smart -> "Smart Shuffle on. Songs marked ✨ are recommendations"
                            ShuffleMode.Shuffle -> if (Playback.ui.value.smartAvailable) "Shuffle on. Tap again for Smart Shuffle" else "Shuffle on"
                            ShuffleMode.Off -> "Shuffle off"
                        },
                    )
                }) {
                    val description = when (ui.shuffleMode) {
                        ShuffleMode.Smart -> "Smart Shuffle on"
                        ShuffleMode.Shuffle -> "Shuffle on"
                        ShuffleMode.Off -> "Shuffle off"
                    }
                    ShuffleGlyph(ui.shuffleMode == ShuffleMode.Smart, if (ui.shuffle) Accent else Color.White, 26, description)
                }
                if (ui.shuffle) Box(Modifier.size(4.dp).clip(CircleShape).background(Accent))
            }
            IconButton(onClick = Playback::previous) { Glyph(Icons.Previous, "Previous", Color.White, Modifier.size(36.dp)) }
            Box(
                Modifier.size(68.dp).pressable(0.9f, Playback::toggle).clip(CircleShape).background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                PlayPauseIcon(ui.wantsPlay, Color.Black, 32)
            }
            IconButton(onClick = Playback::next) { Glyph(Icons.Next, "Next", Color.White, Modifier.size(36.dp)) }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.TopEnd) {
                    IconButton(onClick = Playback::cycleRepeat) {
                        val description = when (ui.repeatMode) {
                            Player.REPEAT_MODE_ALL -> "Repeat all"
                            Player.REPEAT_MODE_ONE -> "Repeat one"
                            else -> "Repeat off"
                        }
                        Glyph(Icons.Repeat, description, if (ui.repeatMode == Player.REPEAT_MODE_OFF) Color.White else Accent, Modifier.size(26.dp))
                    }
                    if (ui.repeatMode == Player.REPEAT_MODE_ONE) Text("1", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                if (ui.repeatMode != Player.REPEAT_MODE_OFF) Box(Modifier.size(4.dp).clip(CircleShape).background(Accent))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(6.dp)).clickable(onClick = onDevice).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Glyph(deviceIcon(device.kind), null, if (external) Accent else Color.White, Modifier.size(22.dp))
                Text(if (external) device.name else "This phone", color = if (external) Accent else Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Playback speed, shown as "1×"; highlighted when it isn't normal.
            val fast = ui.speed != 1f
            Text(
                speedLabel(ui.speed),
                color = if (fast) Accent else Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { showSpeed = true }.padding(horizontal = 10.dp, vertical = 12.dp),
            )
            val sleepLeft = ui.sleepAt?.let { ((it - System.currentTimeMillis()) / 60_000L + 1).coerceAtLeast(1) }
            val sleepOn = sleepLeft != null || ui.sleepEndOfSong
            IconButton(onClick = { showSleep = true }) {
                val description = when {
                    ui.sleepEndOfSong -> "Sleep timer, pauses at the end of this song"
                    sleepLeft != null -> "Sleep timer, $sleepLeft minutes left"
                    else -> "Sleep timer"
                }
                Glyph(Icons.Timer, description, if (sleepOn) Accent else Color.White, Modifier.size(22.dp))
            }
            IconButton(onClick = {
                if (song != null) {
                    val text = "${song.title} by ${song.artist} — listening on Relay"
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share song"))
                }
            }) { Glyph(Icons.Share, "Share", Color.White, Modifier.size(22.dp)) }
            IconButton(onClick = { showQueue = true }) { Glyph(Icons.Queue, "Queue", Color.White, Modifier.size(22.dp)) }
        }
        val words = lyrics
        if (words != null) {
            Spacer(Modifier.height(20.dp))
            LyricsCard(words, line, tint) { showLyrics = true }
        }
        if (song != null && lead != null) {
            Spacer(Modifier.height(16.dp))
            AboutArtist(song, lead, following = Music.artistKey(lead) in follows) { onClose(); nav.open(Screen.Artist(Music.artistKey(lead), lead)) }
        }
        if (song != null) {
            Spacer(Modifier.height(16.dp))
            SongDetailsCard(song, Raised)
        }
        Spacer(Modifier.height(24.dp))
    }
    }

    val words = lyrics
    if (showLyrics && words != null && song != null) {
        LyricsView(song, words, tint, onClose = { showLyrics = false })
    }
    if (showSleep) SleepSheet(ui, onDismiss = { showSleep = false })
    if (showSpeed) SpeedSheet(ui, onDismiss = { showSpeed = false })
    if (showQueue) QueueSheet(onDismiss = { showQueue = false })
}

/** The shuffle arrows, with Smart Shuffle's sparkle in the corner when [smart]. */
@Composable
fun ShuffleGlyph(smart: Boolean, tint: Color, size: Int, description: String?) {
    Box(contentAlignment = Alignment.TopEnd) {
        Glyph(Icons.Shuffle, description, tint, Modifier.size(size.dp))
        if (smart) Glyph(Icons.Sparkle, null, tint, Modifier.size((size * 0.45f).dp).offset(x = 4.dp, y = (-4).dp))
    }
}

/** Under the title of a song Smart Shuffle recommended: keep it in the playlist, or never suggest it here again. */
@Composable
private fun SmartPickBar(song: Song) {
    val nav = LocalNav.current
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.1f)).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Glyph(Icons.Sparkle, null, Accent, Modifier.size(16.dp))
        Text("Recommended by Smart Shuffle", color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        IconButton(onClick = { Playback.keepRecommendation(song)?.let { nav.notify("Added to $it") } }) {
            Glyph(Icons.AddCircle, "Add to this playlist", Color.White, Modifier.size(22.dp))
        }
        IconButton(onClick = {
            Playback.hideRecommendation(song)
            nav.notify("Won't recommend this song for this playlist")
        }) {
            Glyph(Icons.Remove, "Don't recommend in this playlist", Color.White, Modifier.size(22.dp))
        }
    }
}

/** A short window of the lyrics that follows the song, with a button to open them all. */
@Composable
private fun LyricsCard(lyrics: SongLyrics, line: Int, tint: Color, onOpen: () -> Unit) {
    val card = tint.copy(red = (tint.red * 1.25f).coerceAtMost(1f), green = (tint.green * 1.25f).coerceAtMost(1f), blue = (tint.blue * 1.25f).coerceAtMost(1f))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(card).clickable(onClick = onOpen).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(if (lyrics.synced) "Lyrics preview" else "Lyrics", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        val start = if (lyrics.synced) (line - 1).coerceAtLeast(0) else 0
        lyrics.lines.drop(start).filter { it.text.isNotBlank() }.take(5).forEach { l ->
            val index = lyrics.lines.indexOf(l)
            val sung = !lyrics.synced || index <= line
            Text(
                l.text,
                color = if (sung) Color.White else Color.Black.copy(alpha = 0.55f),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 28.sp,
            )
        }
        Text(
            "Show lyrics",
            color = Color.Black,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(20.dp)).background(Color.White).clickable(onClick = onOpen).padding(horizontal = 18.dp, vertical = 9.dp),
        )
    }
}

/** Full-screen lyrics. Synced lines scroll with the song and a tap jumps to that line. */
@Composable
private fun LyricsView(song: Song, lyrics: SongLyrics, tint: Color, onClose: () -> Unit) {
    val ui by Playback.ui.collectAsState()
    val progress = rememberProgress(200)
    val length = progress.length.value
    val line by remember(lyrics) { derivedStateOf { lyrics.indexAt(progress.position.value) } }
    val list = rememberLazyListState()
    LaunchedEffect(line) {
        if (line >= 0) list.animateScrollToItem((line - 2).coerceAtLeast(0))
    }
    androidx.activity.compose.BackHandler(onBack = onClose)
    Column(
        Modifier
            .fillMaxSize()
            .background(tint)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Glyph(Icons.Down, "Close lyrics", Color.White, Modifier.size(28.dp)) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(song.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.size(48.dp))
        }
        LazyColumn(Modifier.weight(1f).widthIn(max = 760.dp).fillMaxWidth(), state = list, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(lyrics.lines) { index, l ->
                val sung = !lyrics.synced || index <= line
                val ink by animateColorAsState(if (sung) Color.White else Color.Black.copy(alpha = 0.55f), tween(350), label = "line")
                Text(
                    l.text.ifBlank { "♪" },
                    color = ink,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 33.sp,
                    modifier = if (lyrics.synced) Modifier.clickable { Playback.seekTo(l.timeMs) } else Modifier,
                )
            }
            if (!lyrics.synced) item { Text("These lyrics aren't synced to the song.", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp) }
            item { Text("Lyrics from LRCLIB", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.padding(top = 16.dp)) }
        }
        SeekBar({ progress.position.value }, length, Modifier.widthIn(max = 760.dp).padding(horizontal = 24.dp, vertical = 4.dp))
        Box(Modifier.fillMaxWidth().padding(bottom = 16.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(60.dp).pressable(0.9f, Playback::toggle).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                PlayPauseIcon(ui.wantsPlay, Color.Black, 28)
            }
        }
    }
}

@Composable
private fun AboutArtist(song: Song, name: String, following: Boolean, onOpen: () -> Unit) {
    val all by Library.all.collectAsState()
    val count = remember(all, name) { Music.songsBy(Music.artistKey(name), all).size }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Raised).clickable(onClick = onOpen)) {
        Box(Modifier.fillMaxWidth().height(180.dp)) {
            SongCover(song, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f)))))
            Text("About the artist", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("${songCount(count)} in your chats", color = Muted, fontSize = 13.sp)
            }
            OutlinedButton(onClick = { Follows.toggle(Music.artistKey(name), name) }) { Text(if (following) "Following" else "Follow", color = Color.White) }
        }
    }
}

// ---- Connect ----

/** Equaliser bars that bounce to the beat while music plays and settle low when paused. */
@Composable
fun PlayingBars(playing: Boolean, color: Color = Accent, height: Int = 14) {
    val t = rememberInfiniteTransition(label = "bars")
    // Uneven speeds so the bars never move in step, like a real level meter.
    val levels = BAR_SPEEDS.map { ms ->
        t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(ms, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bar")
    }
    // The levels are read only while drawing, so each frame repaints the bars without recomposing
    // or re-measuring the row they sit in. That keeps scrolling smooth while music plays.
    Canvas(Modifier.size(width = (BAR_SPEEDS.size * 5 - 2).dp, height = height.dp)) {
        val bar = 3.dp.toPx()
        val gap = 2.dp.toPx()
        levels.forEachIndexed { i, level ->
            val h = size.height * (if (playing) level.value else 0.25f)
            drawRoundRect(color, Offset(i * (bar + gap), size.height - h), Size(bar, h), CornerRadius(1.dp.toPx()))
        }
    }
}

private val BAR_SPEEDS = listOf(380, 520, 450, 610)

/** Another device signed in to Relay on this Telegram account. */
private data class RelayDevice(val name: String, val platform: String, val current: Boolean, val lastActive: Int)

/** Relay's own sessions on the account (phones, the Windows app), newest first. */
private suspend fun relayDevices(): List<RelayDevice> = withContext(Dispatchers.IO) {
    val sessions = runCatching { com.dote.relay.data.Telegram.client.getActiveSessions().value().sessions.toList() }.getOrDefault(emptyList())
    sessions.filter { it.apiId == com.dote.relay.BuildConfig.TG_API_ID || it.applicationName.contains("Relay", true) }
        .map { RelayDevice(it.deviceModel.ifBlank { it.platform }, it.platform.ifBlank { it.systemVersion }, it.isCurrent, it.lastActiveDate) }
        .sortedWith(compareByDescending<RelayDevice> { it.current }.thenByDescending { it.lastActive })
}

/** One row of the Connect sheet: a place the music can play. */
@Composable
private fun ConnectRow(icon: ImageVector, name: String, detail: String, on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (on) Hover else Color.Transparent)
            .clickable(enabled = enabled && !on, onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Glyph(icon, null, if (on) Accent else if (enabled) Color.White else Muted, Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = if (on) Accent else if (enabled) Color.White else Muted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (on) Glyph(Icons.Check, null, Accent, Modifier.size(20.dp))
    }
}

/**
 * Where the music plays, kept short the way Spotify's Connect is: the device playing now, then
 * every other place one tap away (Relay on a TV, Bluetooth, the speaker), then a line of extras.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val nav = LocalNav.current
    val ui by Playback.ui.collectAsState()
    val current by AudioOutput.current.collectAsState()
    val available by AudioOutput.available.collectAsState()
    val tvs by com.dote.relay.tv.TvLink.tvs.collectAsState()
    val remote by com.dote.relay.tv.TvLink.remote.collectAsState()
    val song = ui.songId?.let(Library::song)
    var others by remember { mutableStateOf<List<RelayDevice>>(emptyList()) }
    LaunchedEffect(Unit) {
        AudioOutput.refresh()
        others = relayDevices().filter { !it.current }
    }
    val nowPlaying = if (song != null) "${ui.title} – ${ui.artist}" else "Nothing playing"
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Raised, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Connect", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(bottom = 8.dp))

            Text("Listening on", color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            val tvOn = remote
            if (tvOn != null) ConnectRow(Icons.Cast, tvOn.tvName, "${tvOn.title} – ${tvOn.artist}", on = true)
            else ConnectRow(deviceIcon(current.kind), current.name, nowPlaying, on = true)

            val elsewhere = available.filter { tvOn != null || it != current }
            val tvTargets = tvs.filter { tvOn == null || !it.connected }
            if (elsewhere.isNotEmpty() || tvTargets.isNotEmpty()) {
                Text("Play on", color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                tvTargets.forEach { t ->
                    ConnectRow(
                        Icons.Cast, t.name,
                        when { !t.connected -> "Linking…"; song == null -> "Relay TV · play a song first"; else -> "Relay TV · same song, same second" },
                        enabled = t.connected && song != null,
                    ) { com.dote.relay.tv.TvLink.playOnTv(); onDismiss() }
                }
                elsewhere.forEach { d ->
                    ConnectRow(deviceIcon(d.kind), d.name, when (d.kind) { OutputKind.Phone -> "This phone"; OutputKind.Bluetooth -> "Bluetooth"; OutputKind.Wired -> "Wired"; OutputKind.Usb -> "USB"; else -> "Connected" }) {
                        if (tvOn != null) com.dote.relay.tv.TvLink.moveBack()
                        AudioOutput.choose(d)
                        if (tvOn != null) onDismiss()
                    }
                }
            }

            // Less common ways out, as one line instead of a section each.
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pair Bluetooth", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Hover).clickable {
                    runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }.padding(horizontal = 12.dp, vertical = 8.dp))
                Text("Other TV (cast app)", color = if (song != null) Accent else Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Hover).clickable(enabled = song != null) {
                    val problem = com.dote.relay.player.MusicCast.queue(context, Playback.queueFromHere())
                    if (problem != null) nav.notify(problem) else onDismiss()
                }.padding(horizontal = 12.dp, vertical = 8.dp))
            }
            if (others.isNotEmpty()) Text(
                "Also on " + others.joinToString(", ") { it.name } + " · playlists and likes sync",
                color = Muted, fontSize = 12.sp, maxLines = 2, modifier = Modifier.padding(start = 4.dp, top = 10.dp),
            )
        }
    }
}
// ---- Queue ----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(onDismiss: () -> Unit) {
    val ui by Playback.ui.collectAsState()
    val song = ui.songId?.let(Library::song)
    // The queue changes when songs end or autoplay adds more, which the player state reflects.
    val upcoming = remember(ui.songId, ui.upNext, ui.shuffleMode, ui.smartPicks) { Playback.upcoming() }
    val nav = LocalNav.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Panel, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding(), contentPadding = PaddingValues(bottom = 16.dp)) {
            item { Text("Queue", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            if (song != null) {
                item { Text("Now playing", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SongCover(song, Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)))
                        Column(Modifier.weight(1f)) {
                            Text(song.title, color = Accent, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        PlayingBars(ui.isPlaying)
                    }
                }
            }
            if (upcoming.isNotEmpty()) {
                item {
                    Text("Next from: ${ui.source?.name ?: "your queue"}", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp))
                }
                if (ui.shuffleMode == ShuffleMode.Smart) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ShuffleGlyph(true, Accent, 18, null)
                            Text("Smart Shuffle is on. Songs marked ✨ are recommended for this playlist.", color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            androidx.compose.material3.TextButton(onClick = { Playback.refreshSmart(); nav.notify("New recommendations") }) { Text("Refresh", color = Color.White) }
                        }
                    }
                }
                itemsIndexed(upcoming, key = { _, (index, s) -> "$index:${s.id}" }) { _, (index, s) ->
                    val pick = s.id in ui.smartPicks
                    Row(
                        Modifier.fillMaxWidth().clickable { Playback.jumpToIndex(index) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SongCover(s, Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                if (pick) Glyph(Icons.Sparkle, "Recommended", Accent, Modifier.size(13.dp))
                                Text(s.title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(if (pick) "Recommended • ${s.artist}" else s.artist, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (pick) {
                            IconButton(onClick = { Playback.keepRecommendation(s)?.let { nav.notify("Added to $it") } }) { Glyph(Icons.AddCircle, "Add ${s.title} to this playlist", Muted, Modifier.size(22.dp)) }
                            IconButton(onClick = { Playback.hideRecommendation(s); nav.notify("Won't recommend this song for this playlist") }) { Glyph(Icons.Remove, "Don't recommend ${s.title} in this playlist", Muted, Modifier.size(22.dp)) }
                        } else {
                            IconButton(onClick = { Playback.removeFromQueue(index) }) { Glyph(Icons.Remove, "Remove from queue", Muted, Modifier.size(22.dp)) }
                        }
                    }
                }
            }
            item { SwitchRow("Autoplay", "Keep playing similar songs when your queue ends", ui.autoplay, Playback::toggleAutoplay) }
        }
    }
}
