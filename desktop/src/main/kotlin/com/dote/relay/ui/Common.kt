package com.dote.relay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.data.Likes
import com.dote.relay.data.Music
import com.dote.relay.data.Playlists
import com.dote.relay.data.Song
import com.dote.relay.player.Playback

/** Every place the main panel can show. */
sealed interface Page {
    data object Home : Page
    data object Search : Page
    data object Library : Page
    data object Liked : Page
    data object Settings : Page
    data class Playlist(val id: String) : Page
    data class Artist(val key: String, val name: String) : Page
    data class Mix(val id: String) : Page
    data class Chat(val id: Long, val title: String) : Page
    data class Group(val id: String) : Page
}

/** The panel's history, so Back works like in a browser. */
class Navigator {
    var stack by mutableStateOf(listOf<Page>(Page.Home))
        private set
    val page: Page get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1

    fun go(page: Page) {
        if (page != this.page) stack = (stack + page).takeLast(50)
    }

    /** Sidebar destinations start a fresh history. */
    fun root(page: Page) {
        stack = listOf(page)
    }

    fun back() {
        if (canGoBack) stack = stack.dropLast(1)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = modifier.padding(top = 20.dp, bottom = 10.dp))

@Composable
fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, size: Int = 48, background: Color = Accent, tint: Color = Color.Black, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(background).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, description, tint = tint, modifier = Modifier.size((size * 0.45f).dp)) }
}

/** A square card for a playlist, mix, artist or chat. */
@Composable
fun Card(title: String, subtitle: String, seed: String, mini: ByteArray?, fileId: Int?, shape: Shape = RoundedCornerShape(6.dp), onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Column(
        Modifier.width(176.dp).clip(RoundedCornerShape(8.dp)).background(if (hovered) Hover else Color.Transparent)
            .hoverable(hover).clickable(onClick = onClick).padding(10.dp),
    ) {
        Cover(seed, mini, fileId, Modifier.fillMaxWidth().aspectRatio(1f).clip(shape))
        Spacer(Modifier.height(8.dp))
        Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, color = Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** What a song row's menu can do besides the usual actions. */
class RowExtras(val label: String, val action: (Song) -> Unit)

/** One song in a list: click to play, heart to like, ⋮ for the rest. */
@Composable
fun SongRow(
    number: Int?,
    song: Song,
    nav: Navigator,
    onPlay: () -> Unit,
    extra: RowExtras? = null,
) {
    val ui by Playback.ui.collectAsState()
    val likes by Likes.ids.collectAsState()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val playing = ui.songId == song.id
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(6.dp))
            .background(if (hovered) Hover else Color.Transparent)
            .hoverable(hover).clickable(onClick = onPlay).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (number != null) {
            Box(Modifier.width(28.dp), contentAlignment = Alignment.CenterEnd) {
                if (hovered) Glyph(Icons.Play, "Play", tint = Color.White, modifier = Modifier.size(16.dp))
                else Text("$number", color = if (playing) Accent else Muted, fontSize = 14.sp)
            }
        }
        Cover(song.id, song.miniThumbnail, song.thumbnailFileId, Modifier.size(40.dp).clip(RoundedCornerShape(4.dp)))
        Column(Modifier.weight(1f)) {
            Text(song.title, color = if (playing) Accent else Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (song.format.isNotBlank()) Text(song.format.removePrefix("x-").uppercase(), color = Muted, fontSize = 11.sp)
        IconButton(onClick = { Likes.toggle(song) }) {
            val liked = Likes.isLiked(likes, song)
            Glyph(if (liked) Icons.HeartFilled else Icons.Heart, if (liked) "Unlike" else "Like", tint = if (liked) Accent else Muted, modifier = Modifier.size(18.dp))
        }
        Text(if (song.durationSeconds > 0) formatTime(song.durationSeconds * 1000L) else "", color = Muted, fontSize = 13.sp, modifier = Modifier.width(44.dp))
        Box {
            IconButton(onClick = { menu = true }) { Glyph(Icons.More, "More", tint = Muted, modifier = Modifier.size(18.dp)) }
            SongMenu(song, nav, menu, { menu = false }, extra)
        }
    }
}

@Composable
fun SongMenu(song: Song, nav: Navigator, open: Boolean, onClose: () -> Unit, extra: RowExtras? = null) {
    val playlists by Playlists.all.collectAsState()
    var picking by remember { mutableStateOf(false) }
    DropdownMenu(expanded = open, onDismissRequest = { picking = false; onClose() }) {
        if (!picking) {
            DropdownMenuItem(text = { Text("Play next") }, onClick = { Playback.playNext(song); onClose() })
            DropdownMenuItem(text = { Text("Add to queue") }, onClick = { Playback.addToQueue(song); onClose() })
            DropdownMenuItem(text = { Text("Add to playlist…") }, onClick = { picking = true })
            Music.artistNames(song).take(3).forEach { name ->
                DropdownMenuItem(text = { Text("Go to $name") }, onClick = { nav.go(Page.Artist(Music.artistKey(name), name)); onClose() })
            }
            if (extra != null) {
                HorizontalDivider()
                DropdownMenuItem(text = { Text(extra.label) }, onClick = { extra.action(song); onClose() })
            }
        } else {
            DropdownMenuItem(text = { Text("New playlist") }, onClick = {
                Playlists.create("", listOf(song))
                picking = false
                onClose()
            })
            playlists.forEach { p ->
                val has = Playlists.contains(p, song)
                DropdownMenuItem(text = { Text(if (has) "✓ ${p.name}" else p.name) }, onClick = {
                    Playlists.toggle(p.id, song)
                    picking = false
                    onClose()
                })
            }
        }
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, color = Muted, fontSize = 14.sp, modifier = modifier.padding(vertical = 12.dp))
