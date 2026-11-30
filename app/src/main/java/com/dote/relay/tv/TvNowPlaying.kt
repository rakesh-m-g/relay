package com.dote.relay.tv

import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.blur
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.focusable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.dote.relay.data.Library
import com.dote.relay.data.Likes
import com.dote.relay.data.Lyrics
import com.dote.relay.data.SongLyrics
import com.dote.relay.player.Playback
import com.dote.relay.ui.Accent
import com.dote.relay.ui.Cover
import com.dote.relay.ui.Icons
import com.dote.relay.ui.formatTime
import kotlin.math.abs
import kotlinx.coroutines.delay

/**
 * The song filling the screen for listening from the sofa: the cover large, its colours blurred
 * behind everything, and the words beside it when the song has any. Without lyrics the panel goes
 * and the song takes the middle. After a few seconds without a key press the controls fade away,
 * leaving art and words; any key brings them back.
 */
@Composable
fun TvNowPlaying() {
    val nav = LocalTvNav.current
    val ui by Playback.ui.collectAsState()
    val likes by Likes.ids.collectAsState()
    val lyricsOn by Lyrics.enabled.collectAsState()
    val phones by TvLink.phones.collectAsState()
    val song = ui.songId?.let(Library::song)
    var position by remember { mutableLongStateOf(0L) }
    var length by remember { mutableLongStateOf(0L) }
    var showQueue by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            val (p, l) = Playback.progress()
            position = p
            length = l
            delay(400)
        }
    }
    var lyrics by remember(song?.id) { mutableStateOf<SongLyrics?>(null) }
    var looked by remember(song?.id) { mutableStateOf(false) }
    LaunchedEffect(song?.id, lyricsOn, length > 0) {
        if (song == null) return@LaunchedEffect
        lyrics = runCatching { Lyrics.forSong(song, length) }.getOrNull()
        looked = true
    }
    val playButton = remember { FocusRequester() }
    val catcher = remember { FocusRequester() }

    // Controls step aside after five quiet seconds while music plays.
    var shown by remember { mutableStateOf(true) }
    var poked by remember { mutableIntStateOf(0) }
    LaunchedEffect(poked, ui.wantsPlay) {
        if (!ui.wantsPlay) { shown = true; return@LaunchedEffect }
        delay(5_000)
        shown = false
    }
    // The buttons may not be laid out yet on the first frame, so keep asking briefly.
    LaunchedEffect(shown, song != null) {
        repeat(20) {
            if (runCatching { if (shown) playButton.requestFocus() else catcher.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(50)
        }
    }
    val barAlpha by animateFloatAsState(if (shown) 1f else 0f, tween(400), label = "controls")

    val hasWords = lyricsOn && lyrics != null
    val side = showQueue || hasWords

    Box(
        Modifier.fillMaxSize().background(TvGround).onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            poked++
            // The first press on a quiet screen only brings the controls back.
            if (!shown && e.key != Key.Back) { shown = true; true } else false
        },
    ) {
        if (song == null) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Text("Nothing is playing", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                TvButton("Back", focusRequester = playButton) { nav.back() }
            }
            return@Box
        }
        // The cover's colours, blurred, behind everything.
        androidx.compose.runtime.key(song.id) {
            Cover(song.id, song.miniThumbnail, song.thumbnailFileId, Modifier.fillMaxSize().blur(80.dp).graphicsLayer { alpha = 0.6f })
        }
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(TvGround.copy(alpha = 0.25f), TvGround.copy(alpha = 0.9f)), radius = 1400f)))
        Box(Modifier.size(1.dp).focusRequester(catcher).focusable())

        val controls: @Composable (Modifier, Boolean) -> Unit = { modifier, centred ->
            Column(modifier.graphicsLayer { alpha = barAlpha; translationY = (1f - barAlpha) * 30f }, horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start) {
                ProgressLine(if (length > 0) position.toFloat() / length else 0f, Color.White)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Text(formatTime(position), color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(formatTime(length), color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp)
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvIconButton(Icons.Shuffle, "Shuffle", size = 46.dp, on = ui.shuffle) { Playback.toggleShuffle() }
                    TvIconButton(Icons.Previous, "Previous", size = 46.dp) { Playback.previous() }
                    TvIconButton(Icons.Rewind, "Back 10 seconds", size = 46.dp) { Playback.seekTo((position - 10_000).coerceAtLeast(0)) }
                    TvIconButton(if (ui.wantsPlay) Icons.Pause else Icons.Play, if (ui.wantsPlay) "Pause" else "Play", size = 64.dp, big = true, focusRequester = playButton) { Playback.toggle() }
                    TvIconButton(Icons.Forward, "Forward 10 seconds", size = 46.dp) { if (length > 0) Playback.seekTo((position + 10_000).coerceAtMost(length - 1_000)) }
                    TvIconButton(Icons.Next, "Next", size = 46.dp) { Playback.next() }
                    TvIconButton(Icons.Repeat, if (ui.repeatMode == Player.REPEAT_MODE_ONE) "Repeat one" else "Repeat", size = 46.dp, on = ui.repeatMode != Player.REPEAT_MODE_OFF) { Playback.cycleRepeat() }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val liked = Likes.isLiked(likes, song)
                    TvButton(if (liked) "Liked" else "Like", if (liked) Icons.HeartFilled else Icons.Heart) { Likes.toggle(song) }
                    if (hasWords) TvButton(if (showQueue) "Lyrics" else "Up next", if (showQueue) Icons.Note else Icons.Queue) { showQueue = !showQueue }
                    else TvButton(if (showQueue) "Hide queue" else "Up next", Icons.Queue) { showQueue = !showQueue }
                    if (phones > 0) TvButton("To phone", Icons.Phone) { TvLink.sendToPhone(); nav.back() }
                    TvButton("More", Icons.More) { nav.songMenu(song) }
                }
            }
        }

        val from = ui.source?.let { "Playing from ${it.name}".uppercase() }
        if (side) {
            Row(Modifier.fillMaxSize().padding(horizontal = 52.dp, vertical = 30.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                Column(Modifier.weight(1.15f).fillMaxHeight()) {
                    if (from != null) Text(from, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Cover(song.id, song.miniThumbnail, song.thumbnailFileId, Modifier.size(170.dp).clip(RoundedCornerShape(14.dp)))
                        Column(Modifier.weight(1f)) {
                            Text(song.title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 32.sp)
                            Text(song.artist, color = Color.White.copy(alpha = 0.8f), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                            Status(ui.isBuffering, ui.heldByCall, ui.error)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    controls(Modifier.fillMaxWidth(), false)
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (showQueue || !hasWords) UpNext() else LyricsPane(lyrics, looked, lyricsOn, position)
                }
            }
        } else {
            // No lyrics: the song takes the middle of the screen.
            Column(Modifier.fillMaxSize().padding(top = 26.dp, bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (from != null) Text(from, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, maxLines = 1)
                Spacer(Modifier.height(16.dp))
                Cover(song.id, song.miniThumbnail, song.thumbnailFileId, Modifier.size(156.dp).clip(RoundedCornerShape(16.dp)))
                Spacer(Modifier.height(16.dp))
                Text(song.title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 120.dp))
                Text(song.artist, color = Color.White.copy(alpha = 0.8f), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                Status(ui.isBuffering, ui.heldByCall, ui.error)
                Spacer(Modifier.weight(1f))
                if (looked && lyricsOn) Text("No lyrics for this song", color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp).graphicsLayer { alpha = barAlpha })
                controls(Modifier.width(620.dp), true)
            }
        }
        if (!shown) Text("Any key brings the controls back", color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(28.dp))
    }
}

@Composable
private fun Status(buffering: Boolean, call: Boolean, error: String?) {
    when {
        call -> Text("Paused", color = Accent, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
        buffering -> Text("Loading from Telegram…", color = TvMuted, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
    }
    error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 14.sp, maxLines = 2, modifier = Modifier.padding(top = 6.dp)) }
}

@Composable
private fun LyricsPane(lyrics: SongLyrics?, looked: Boolean, on: Boolean, position: Long) {
    when {
        !on -> Hint("Lyrics are off. Turn them on in Settings.")
        lyrics == null -> Hint(if (looked) "No lyrics found for this song." else "Looking for lyrics…")
        else -> {
            val state = rememberLazyListState()
            val current = lyrics.indexAt(position)
            LaunchedEffect(current) { if (current > 2) state.animateScrollToItem(current - 2) }
            // Not focusable: the remote stays on the controls while the words scroll by themselves.
            LazyColumn(state = state, contentPadding = PaddingValues(vertical = 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                itemsIndexed(lyrics.lines) { i, line ->
                    Text(
                        line.text.ifBlank { "♪" },
                        color = when {
                            !lyrics.synced -> Color.White
                            i == current -> Color.White
                            i < current -> Color.White.copy(alpha = 0.45f)
                            else -> Color.White.copy(alpha = 0.25f)
                        },
                        fontSize = if (lyrics.synced && i == current) 30.sp else 26.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 34.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun UpNext() {
    val ui by Playback.ui.collectAsState()
    val upcoming = remember(ui.upNext, ui.songId) { Playback.upcoming(60) }
    Column {
        Text("Up next", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 24.dp, bottom = 12.dp))
        if (upcoming.isEmpty()) Text(if (ui.autoplay) "Similar songs will follow when this one ends." else "The queue ends after this song.", color = TvMuted, fontSize = 18.sp)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(upcoming, key = { "q" + it.first }) { (index, s) ->
                Row(
                    Modifier.fillMaxWidth().tvClick(RoundedCornerShape(10.dp), grow = 1.02f, onLongClick = { Playback.removeFromQueue(index) }) { Playback.jumpToIndex(index) }
                        .background(Color.White.copy(alpha = 0.06f)).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Cover(s.id, s.miniThumbnail, s.thumbnailFileId, Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, color = Color.White, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.artist, color = TvMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (upcoming.isNotEmpty()) Text("OK plays a song now · hold OK removes it", color = TvMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
    }
}
