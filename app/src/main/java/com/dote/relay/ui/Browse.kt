package com.dote.relay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.data.Group
import com.dote.relay.data.Groups
import com.dote.relay.data.History
import com.dote.relay.data.Music
import com.dote.relay.data.Recents
import com.dote.relay.data.Song
import com.dote.relay.player.PlaySource
import com.dote.relay.player.Playback

fun groupColor(g: Group): Color = Color.hsl(g.hue, 0.55f, 0.42f)

/** A coloured card with the group's name and one cover tilted into the corner, like a browse tile. */
@Composable
fun GroupTile(group: Group, modifier: Modifier, height: Int = 96) {
    val nav = LocalNav.current
    Box(
        modifier
            .height(height.dp)
            .pressable { nav.open(Screen.Group(group.id)) }
            .clip(RoundedCornerShape(8.dp))
            .background(groupColor(group)),
    ) {
        Text(
            group.title,
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(12.dp).fillMaxWidth(0.66f),
        )
        group.songs.firstOrNull { it.thumbnailFileId != null || it.miniThumbnail != null }?.let { s ->
            SongCover(s, Modifier.align(Alignment.BottomEnd).offset(x = 14.dp, y = 6.dp).rotate(22f).size(62.dp).clip(RoundedCornerShape(4.dp)))
        }
    }
}

/** Groups [columns] to a row: two on a phone, more on a tablet. */
fun LazyListScope.groupGrid(groups: List<Group>, columns: Int = 2) {
    items(groups.chunked(columns), key = { row -> "g:" + row.joinToString { it.id } }) { row ->
        Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { GroupTile(it, Modifier.weight(1f)) }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
fun GroupShelf(groups: List<Group>) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(groups, key = { it.id }) { g ->
            val size = LocalWindow.current.cardSize
            GroupTile(g, Modifier.size(size), height = size.value.toInt())
        }
    }
}

/** Most played first, then newest: the order a "popular" list should have. */
private fun popular(songs: List<Song>, plays: Map<String, Int>) =
    songs.sortedWith(compareByDescending<Song> { plays[History.key(it)] ?: 0 }.thenByDescending { it.date })

/**
 * Home when a language chip is chosen: what's popular and new in that language, its artists, and
 * its moods.
 */
private class LanguageRows(val count: Int, val top: List<Song>, val fresh: List<Song>, val artists: List<com.dote.relay.data.Artist>, val shared: List<Group>)

/** The last language page worked out, since Home rebuilds its list on every change and sorting is costly. */
private var languageCache: Pair<List<Any>, LanguageRows>? = null

private fun languageRows(language: Group, moods: List<Group>, plays: Map<String, Int>): LanguageRows {
    val key = listOf(language, moods, plays)
    languageCache?.let { (k, rows) -> if (k == key) return rows }
    val rows = LanguageRows(
        count = language.songs.toSet().size,
        top = popular(language.songs, plays).take(15),
        fresh = language.songs.sortedByDescending { it.date }.take(15),
        artists = Music.artists(language.songs).sortedByDescending { it.songs.size }.take(12),
        shared = moods.mapNotNull { m -> Groups.group("both:${m.id}|${language.id}")?.takeIf { it.songs.size >= 3 } },
    )
    languageCache = key to rows
    return rows
}

fun LazyListScope.languageHome(language: Group, moods: List<Group>, plays: Map<String, Int>) {
    val rows = languageRows(language, moods, plays)
    val top = rows.top
    val fresh = rows.fresh
    val artists = rows.artists
    val shared = rows.shared
    item { SectionTitle("Popular in ${language.title}") }
    item { SongShelf(top, PlaySource("Playlist", "Popular in ${language.title}")) }
    if (shared.isNotEmpty()) {
        item { SectionTitle("Moods in ${language.title}") }
        item { GroupShelf(shared) }
    }
    item { SectionTitle("New in ${language.title}") }
    item { SongShelf(fresh, PlaySource("Playlist", "New in ${language.title}")) }
    if (artists.isNotEmpty()) {
        item { SectionTitle("${language.title} artists") }
        item { ArtistShelf(artists) }
    }
    item {
        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            val nav = LocalNav.current
            Chip("All ${songCount(rows.count)} in ${language.title}", false) { nav.open(Screen.Group(language.id)) }
        }
    }
}

@Composable
fun GroupScreen(id: String) {
    val nav = LocalNav.current
    val groups by Groups.all.collectAsState()
    val plays by History.songPlays.collectAsState()
    val player by Playback.ui.collectAsState()
    val group = remember(groups, id) { Groups.group(id) }
    if (group == null) {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(40.dp))
            Message("This list is still being built", "Relay sorts your songs as it finds them. Go back and try again in a moment.")
        }
        return
    }
    LaunchedEffect(id) { Recents.record(Recents.MIX, id, group.title) }
    val songs = remember(group, plays) { popular(group.songs, plays) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ListHeader(
                group.title,
                (if (group.kind == Group.Kind.Language) "Songs in ${group.title}" else "A mix from your chats") + " • ${songCount(songs.size)}",
                songs,
                { m ->
                    Box(m.background(Brush.linearGradient(listOf(groupColor(group), Color.Black.copy(alpha = 0.6f)))), contentAlignment = Alignment.BottomStart) {
                        Text(group.title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(14.dp))
                    }
                },
                tint = groupColor(group).copy(alpha = 0.7f),
            )
        }
        items(songs, key = { it.id }) { SongRow(it, songs, player.songId) }
    }
}
