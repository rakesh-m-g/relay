package com.dote.relay.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.data.Library
import com.dote.relay.data.Likes
import com.dote.relay.data.Lyrics
import com.dote.relay.data.Music
import com.dote.relay.data.Playlists
import com.dote.relay.data.Song
import com.dote.relay.data.SongLyrics
import com.dote.relay.data.Sync
import com.dote.relay.player.Playback
import com.dote.relay.player.RepeatMode
import kotlinx.coroutines.delay

enum class SidePanel { None, Lyrics, Queue }

/** The signed-in window: sidebar, the page, an optional lyrics or queue panel, and the player bar. */
@Composable
fun DesktopApp(nav: Navigator, side: SidePanel, onSide: (SidePanel) -> Unit) {
    KeepMixesFresh()
    LaunchedEffect(Unit) {
        runCatching { Library.loadMe() }
        // Bring the library in line with the phone at start, then now and then while open.
        Sync.soon(2_000)
        while (true) {
            delay(15 * 60_000L)
            Sync.soon(0)
        }
    }
    Column(Modifier.fillMaxSize().background(Ground)) {
        Row(Modifier.weight(1f).fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Sidebar(nav)
            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(Panel)) {
                Column {
                    if (nav.canGoBack) {
                        Row(Modifier.padding(start = 12.dp, top = 8.dp)) {
                            Box(Modifier.size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).clickable { nav.back() }, contentAlignment = Alignment.Center) {
                                Glyph(Icons.Back, "Back", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Box(Modifier.weight(1f)) { PageContent(nav.page, nav) }
                }
            }
            when (side) {
                SidePanel.Lyrics -> LyricsPanel(onClose = { onSide(SidePanel.None) })
                SidePanel.Queue -> QueuePanel(nav, onClose = { onSide(SidePanel.None) })
                SidePanel.None -> Unit
            }
        }
        PlayerBar(nav, side, onSide)
    }
    ImportDialog(nav)
}

@Composable
private fun Sidebar(nav: Navigator) {
    val playlists by Playlists.all.collectAsState()
    val likes by Likes.ids.collectAsState()
    val syncStatus by Sync.status.collectAsState()
    Column(Modifier.width(240.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Panel).padding(12.dp)) {
            Text("Relay", color = Accent, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 8.dp, bottom = 8.dp))
            NavItem(Icons.Home, "Home", nav.stack.first() == Page.Home) { nav.root(Page.Home) }
            NavItem(Icons.Search, "Search", nav.stack.first() == Page.Search) { nav.root(Page.Search) }
            NavItem(Icons.Library, "Your Library", nav.stack.first() == Page.Library) { nav.root(Page.Library) }
        }
        Column(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(8.dp)).background(Panel).padding(vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Playlists", color = Muted, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = { nav.go(Page.Playlist(Playlists.create("").id)) }) { Glyph(Icons.Plus, "New playlist", tint = Muted, modifier = Modifier.size(18.dp)) }
            }
            LazyColumn(Modifier.weight(1f)) {
                item { ListLink("Liked Songs", "${likes.size} songs", nav.page == Page.Liked) { nav.go(Page.Liked) } }
                items(playlists, key = { it.id }) { p ->
                    ListLink(p.name, "${p.songs.size} songs", nav.page == Page.Playlist(p.id)) { nav.go(Page.Playlist(p.id)) }
                }
            }
            syncStatus?.let { Text(it, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            NavItem(Icons.Settings, "Settings", nav.page == Page.Settings, Modifier.padding(horizontal = 12.dp)) { nav.go(Page.Settings) }
        }
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Glyph(icon, null, tint = if (selected) Color.White else Muted, modifier = Modifier.size(22.dp))
        Text(label, color = if (selected) Color.White else Muted, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun ListLink(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(if (selected) Hover else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(title, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, color = Muted, fontSize = 12.sp)
    }
}

/** Position and length, refreshed several times a second while the window is open. */
@Composable
private fun rememberProgress(): Pair<Long, Long> {
    var position by remember { mutableLongStateOf(0L) }
    var length by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            Playback.tick()
            val (p, l) = Playback.progress()
            position = p
            length = l
            delay(250)
        }
    }
    return position to length
}

@Composable
private fun PlayerBar(nav: Navigator, side: SidePanel, onSide: (SidePanel) -> Unit) {
    val ui by Playback.ui.collectAsState()
    val likes by Likes.ids.collectAsState()
    val song = ui.songId?.let(Library::song)
    val (position, length) = rememberProgress()
    var dragging by remember { mutableStateOf<Float?>(null) }
    var timerMenu by remember { mutableStateOf(false) }

    Row(Modifier.fillMaxWidth().height(88.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        // What is playing.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (song != null) {
                Cover(song.id, song.miniThumbnail, song.thumbnailFileId, Modifier.size(56.dp).clip(RoundedCornerShape(4.dp)).clickable { onSide(if (side == SidePanel.Lyrics) SidePanel.None else SidePanel.Lyrics) })
                Column(Modifier.weight(1f, fill = false)) {
                    Text(song.title, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        song.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { Music.artistNames(song).firstOrNull()?.let { nav.go(Page.Artist(Music.artistKey(it), it)) } },
                    )
                }
                IconButton(onClick = { Likes.toggle(song) }) {
                    val liked = Likes.isLiked(likes, song)
                    Glyph(if (liked) Icons.HeartFilled else Icons.Heart, if (liked) "Unlike" else "Like", tint = if (liked) Accent else Muted, modifier = Modifier.size(18.dp))
                }
            }
        }
        // The controls and the seek bar.
        Column(Modifier.weight(1.4f), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconButton(onClick = Playback::toggleShuffle) { Glyph(Icons.Shuffle, "Shuffle", tint = if (ui.shuffle) Accent else Muted, modifier = Modifier.size(18.dp)) }
                IconButton(onClick = Playback::previous) { Glyph(Icons.Previous, "Previous", tint = Color.White, modifier = Modifier.size(20.dp)) }
                Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White).clickable(onClick = Playback::toggle), contentAlignment = Alignment.Center) {
                    if (ui.isBuffering) CircularProgressIndicator(Modifier.size(20.dp), color = Color.Black, strokeWidth = 2.dp)
                    else Glyph(if (ui.isPlaying) Icons.Pause else Icons.Play, if (ui.isPlaying) "Pause" else "Play", tint = Color.Black, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = Playback::next) { Glyph(Icons.Next, "Next", tint = Color.White, modifier = Modifier.size(20.dp)) }
                Box(contentAlignment = Alignment.BottomCenter) {
                    IconButton(onClick = Playback::cycleRepeat) { Glyph(Icons.Repeat, "Repeat", tint = if (ui.repeatMode != RepeatMode.OFF) Accent else Muted, modifier = Modifier.size(18.dp)) }
                    if (ui.repeatMode == RepeatMode.ONE) Text("1", color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val shown = dragging?.let { (it * length).toLong() } ?: position
                Text(formatTime(shown), color = Muted, fontSize = 11.sp, modifier = Modifier.width(40.dp))
                Slider(
                    value = dragging ?: if (length > 0) (position.toFloat() / length).coerceIn(0f, 1f) else 0f,
                    onValueChange = { dragging = it },
                    onValueChangeFinished = { dragging?.let { Playback.seekTo((it * length).toLong()) }; dragging = null },
                    enabled = song != null && length > 0,
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Hover),
                    modifier = Modifier.weight(1f).height(20.dp),
                )
                Text(formatTime(length), color = Muted, fontSize = 11.sp, modifier = Modifier.width(40.dp))
            }
        }
        // Panels, sleep timer and volume.
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            ui.error?.let { message ->
                Text(message, color = Color(0xFFFF8A80), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).clickable { Playback.clearError() })
            }
            IconButton(onClick = { onSide(if (side == SidePanel.Lyrics) SidePanel.None else SidePanel.Lyrics) }) {
                Glyph(Icons.Lyrics, "Lyrics", tint = if (side == SidePanel.Lyrics) Accent else Muted, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { onSide(if (side == SidePanel.Queue) SidePanel.None else SidePanel.Queue) }) {
                Glyph(Icons.Queue, "Queue", tint = if (side == SidePanel.Queue) Accent else Muted, modifier = Modifier.size(18.dp))
            }
            Box {
                IconButton(onClick = { timerMenu = true }) { Glyph(Icons.Timer, "Sleep timer", tint = if (ui.sleepAt != null) Accent else Muted, modifier = Modifier.size(18.dp)) }
                DropdownMenu(timerMenu, { timerMenu = false }) {
                    listOf(15, 30, 45, 60, 90).forEach { m ->
                        DropdownMenuItem(text = { Text("$m minutes") }, onClick = { Playback.sleepIn(m); timerMenu = false })
                    }
                    if (ui.sleepAt != null) DropdownMenuItem(text = { Text("Turn off timer") }, onClick = { Playback.sleepIn(0); timerMenu = false })
                }
            }
            var before by remember { mutableFloatStateOf(0.8f) }
            IconButton(onClick = {
                if (ui.volume > 0f) { before = ui.volume; Playback.setVolume(0f) } else Playback.setVolume(before.takeIf { it > 0f } ?: 0.8f)
            }) { Glyph(if (ui.volume > 0f) Icons.Volume else Icons.Mute, "Volume", tint = Muted, modifier = Modifier.size(18.dp)) }
            Slider(
                value = ui.volume,
                onValueChange = Playback::setVolume,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Hover),
                modifier = Modifier.width(110.dp).height(20.dp),
            )
        }
    }
}

@Composable
private fun PanelFrame(title: String, onClose: () -> Unit, background: Color = Panel, content: @Composable () -> Unit) {
    val shown by animateColorAsState(background, label = "panel")
    Column(Modifier.width(340.dp).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(Brush.verticalGradient(listOf(shown, Panel)))) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Glyph(Icons.Close, "Close", tint = Muted, modifier = Modifier.size(16.dp)) }
        }
        content()
    }
}

@Composable
private fun LyricsPanel(onClose: () -> Unit) {
    val ui by Playback.ui.collectAsState()
    val enabled by Lyrics.enabled.collectAsState()
    val song = ui.songId?.let(Library::song)
    val (position, length) = rememberProgress()
    var lyrics by remember(song?.id) { mutableStateOf<SongLyrics?>(null) }
    var looked by remember(song?.id) { mutableStateOf(false) }
    var tint by remember { mutableStateOf(Raised) }
    LaunchedEffect(song?.id, enabled, length > 0) {
        if (song == null) return@LaunchedEffect
        lyrics = runCatching { Lyrics.forSong(song, length) }.getOrNull()
        looked = true
    }
    LaunchedEffect(song?.id) { song?.let { tint = coverColor(it) ?: Raised } }

    PanelFrame("Lyrics", onClose, tint) {
        if (song == null) return@PanelFrame Hint("Play a song to see its words.", Modifier.padding(16.dp))
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(song.id, song.miniThumbnail, song.thumbnailFileId, Modifier.size(64.dp).clip(RoundedCornerShape(4.dp)))
            Column {
                Text(song.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(song.artist, color = Muted, fontSize = 13.sp, maxLines = 1)
            }
        }
        val l = lyrics
        when {
            !enabled -> Hint("Lyrics are off. Turn them on in Settings.", Modifier.padding(horizontal = 16.dp))
            l == null -> Hint(if (looked) "No lyrics found for this song." else "Looking for lyrics…", Modifier.padding(horizontal = 16.dp))
            else -> {
                val state = rememberLazyListState()
                val current = l.indexAt(position)
                LaunchedEffect(current) { if (current > 2) state.animateScrollToItem(current - 2) }
                LazyColumn(state = state, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(l.lines) { i, line ->
                        Text(
                            line.text.ifBlank { "♪" },
                            color = when {
                                !l.synced -> Color.White
                                i == current -> Color.White
                                i < current -> Color.White.copy(alpha = 0.55f)
                                else -> Color.Black.copy(alpha = 0.65f)
                            },
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = if (l.synced) Modifier.clickable { Playback.seekTo(line.timeMs) } else Modifier,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QueuePanel(nav: Navigator, onClose: () -> Unit) {
    val ui by Playback.ui.collectAsState()
    val song = ui.songId?.let(Library::song)
    // upcoming() reads the live queue; the ui value changes whenever the queue does.
    val upcoming = remember(ui) { Playback.upcoming(200) }
    PanelFrame("Queue", onClose) {
        LazyColumn(contentPadding = PaddingValues(8.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Autoplay similar songs", color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(ui.autoplay, { Playback.toggleAutoplay() }, colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Color.Black))
                }
            }
            if (song != null) {
                item { Text("Now playing" + (ui.source?.let { " from ${it.name}" } ?: ""), color = Muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp)) }
                item { QueueRow(song, playing = true, onClick = {}, onRemove = null) }
            }
            if (upcoming.isNotEmpty()) item { Text("Next up", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp)) }
            items(upcoming, key = { "q" + it.first }) { (index, s) ->
                QueueRow(s, playing = false, onClick = { Playback.jumpToIndex(index) }, onRemove = { Playback.removeFromQueue(index) })
            }
            if (song == null) item { Hint("Nothing is playing.", Modifier.padding(8.dp)) }
            if (upcoming.isEmpty() && song != null) item {
                Column(Modifier.padding(8.dp)) {
                    Hint(if (ui.autoplay) "Similar songs follow when this one ends." else "The queue ends after this song.")
                    TextButton(onClick = { Music.artistNames(song).firstOrNull()?.let { nav.go(Page.Artist(Music.artistKey(it), it)) } }) { Text("More by this artist", color = Accent) }
                }
            }
        }
    }
}

@Composable
private fun QueueRow(song: Song, playing: Boolean, onClick: () -> Unit, onRemove: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Cover(song.id, song.miniThumbnail, song.thumbnailFileId, Modifier.size(40.dp).clip(RoundedCornerShape(4.dp)))
        Column(Modifier.weight(1f)) {
            Text(song.title, color = if (playing) Accent else Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onRemove != null) IconButton(onClick = onRemove) { Glyph(Icons.Remove, "Remove from queue", tint = Muted, modifier = Modifier.size(16.dp)) }
        else Spacer(Modifier.width(8.dp))
    }
}
