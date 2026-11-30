package com.dote.relay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.data.Artist
import com.dote.relay.data.ChatCursor
import com.dote.relay.data.ChatSource
import com.dote.relay.data.Follows
import com.dote.relay.data.Groups
import com.dote.relay.data.History
import com.dote.relay.data.Importer
import com.dote.relay.data.Library
import com.dote.relay.data.Likes
import com.dote.relay.data.Music
import com.dote.relay.data.Playlists
import com.dote.relay.data.Recents
import com.dote.relay.data.Share
import com.dote.relay.data.Song
import com.dote.relay.data.Visit
import com.dote.relay.player.PlaySource
import com.dote.relay.player.Playback
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun PageContent(page: Page, nav: Navigator) {
    when (page) {
        Page.Home -> HomePage(nav)
        Page.Search -> SearchPage(nav)
        Page.Library -> LibraryPage(nav)
        Page.Liked -> LikedPage(nav)
        Page.Settings -> SettingsPage()
        is Page.Playlist -> PlaylistPage(page.id, nav)
        is Page.Artist -> ArtistPage(page.key, page.name, nav)
        is Page.Mix -> MixPage(page.id, nav)
        is Page.Chat -> ChatPage(page.id, page.title, nav)
        is Page.Group -> GroupPage(page.id, nav)
    }
}

/** Keeps the generated mixes, top artists and language groups current as the index grows. */
@Composable
fun KeepMixesFresh() {
    val all by Library.all.collectAsState()
    val likes by Likes.ids.collectAsState()
    val follows by Follows.artists.collectAsState()
    LaunchedEffect(Unit) {
        runCatching { Library.refreshRecent() }
        Library.startIndexing()
    }
    LaunchedEffect(all, likes, follows) {
        delay(400) // the index grows in bursts; wait for it to settle
        withContext(Dispatchers.Default) {
            Music.refreshMixes(all)
            val titles = runCatching { Library.chatTitles(all.map { it.chatId }.distinct()) }.getOrDefault(emptyMap())
            Groups.refresh(all, titles)
        }
    }
}

private fun greeting(): String = when (LocalTime.now().hour) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomePage(nav: Navigator) {
    val all by Library.all.collectAsState()
    val recent by Library.recent.collectAsState()
    val mixes by Music.mixes.collectAsState()
    val discover by Music.discover.collectAsState()
    val groups by Groups.all.collectAsState()
    val visits by Recents.visits.collectAsState()
    val indexing by Library.indexing.collectAsState()
    val name by Library.me.collectAsState()
    val top = remember(all) { Music.topArtists(all, 12) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(greeting() + (name?.let { ", $it" } ?: ""), fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, modifier = Modifier.weight(1f))
                if (indexing) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("  Reading your chats… ${all.size} songs", color = Muted, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Shortcut("Liked Songs", "liked", null, null) { nav.go(Page.Liked) }
                visits.filter { it.kind != Recents.LIKED }.take(7).forEach { v -> Shortcut(v.title, v.kind + v.id, null, null) { open(v, nav) } }
            }
        }
        if (all.isEmpty() && !indexing) item { Hint("No music found yet. Relay lists audio files and songs from your chats; check Settings, Music sources.") }
        val mixCards = listOfNotNull(discover) + mixes
        if (mixCards.isNotEmpty()) {
            item { SectionTitle("Made for you") }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(mixCards, key = { it.id }) { mix ->
                        Card(mix.title, mix.description, mix.id, mix.cover?.miniThumbnail, mix.cover?.thumbnailFileId) { nav.go(Page.Mix(mix.id)) }
                    }
                }
            }
        }
        if (groups.isNotEmpty()) {
            item { SectionTitle("Languages and moods") }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    groups.forEach { g ->
                        Box(
                            Modifier.clip(RoundedCornerShape(16.dp)).background(Color.hsl(g.hue, 0.5f, 0.3f)).clickable { nav.go(Page.Group(g.id)) }.padding(horizontal = 14.dp, vertical = 8.dp),
                        ) { Text("${g.title} · ${g.songs.size}", color = Color.White, fontSize = 13.sp) }
                    }
                }
            }
        }
        if (recent.isNotEmpty()) {
            item { SectionTitle("New in your chats") }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(recent.take(30), key = { it.id }) { song ->
                        Card(song.title, song.artist, song.id, song.miniThumbnail, song.thumbnailFileId) {
                            Playback.play(recent, song, PlaySource("New in your chats", "Recently added"))
                        }
                    }
                }
            }
        }
        if (top.isNotEmpty()) {
            item { SectionTitle("Your artists") }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(top, key = { it.key }) { a -> ArtistCard(a, nav) }
                }
            }
        }
    }
}

@Composable
private fun ArtistCard(a: Artist, nav: Navigator) =
    Card(a.name, "${a.songs.size} songs", a.key, a.miniThumbnail, a.thumbnailFileId, CircleShape) { nav.go(Page.Artist(a.key, a.name)) }

private fun open(v: Visit, nav: Navigator) = when (v.kind) {
    Recents.PLAYLIST -> nav.go(Page.Playlist(v.id))
    Recents.ARTIST -> nav.go(Page.Artist(v.id, v.title))
    Recents.MIX -> nav.go(Page.Mix(v.id))
    Recents.CHAT -> v.id.toLongOrNull()?.let { nav.go(Page.Chat(it, v.title)) } ?: Unit
    else -> nav.go(Page.Liked)
}

@Composable
private fun Shortcut(title: String, seed: String, mini: ByteArray?, fileId: Int?, onClick: () -> Unit) {
    Row(
        Modifier.width(260.dp).height(56.dp).clip(RoundedCornerShape(6.dp)).background(Raised).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (seed == "liked") {
            Box(Modifier.size(56.dp).background(Brush.linearGradient(listOf(Color(0xFF4A2BD8), Color(0xFF9BC6E8)))), contentAlignment = Alignment.Center) {
                Glyph(Icons.HeartFilled, null, modifier = Modifier.size(22.dp))
            }
        } else {
            Cover(seed, mini, fileId, Modifier.size(56.dp))
        }
        Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp))
    }
}

@Composable
private fun SearchPage(nav: Navigator) {
    var query by remember { mutableStateOf("") }
    val all by Library.all.collectAsState()
    var searched by remember { mutableStateOf<List<Song>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(query) {
        if (query.isBlank()) { searched = emptyList(); return@LaunchedEffect }
        delay(400)
        searching = true
        searched = runCatching { Library.search(query.trim()) }.getOrDefault(emptyList())
        searching = false
    }
    // What is already known shows at once; Telegram's own search adds the rest a moment later.
    val q = query.trim().lowercase()
    val local = remember(all, q) { if (q.isEmpty()) emptyList() else all.filter { q in it.title.lowercase() || q in it.artist.lowercase() }.take(200) }
    val songs = remember(local, searched) { (local + searched).distinct() }
    val artists = remember(all, q) { if (q.length < 2) emptyList() else Music.artists(all).filter { q in it.name.lowercase() }.sortedByDescending { it.songs.size }.take(10) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp)) {
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("What do you want to listen to?") },
                leadingIcon = { Glyph(Icons.Search, null, tint = Muted) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.width(480.dp).focusRequester(focus),
            )
            if (searching) Hint("Searching your chats…")
        }
        if (artists.isNotEmpty()) {
            item { SectionTitle("Artists") }
            item { LazyRow { items(artists, key = { it.key }) { a -> ArtistCard(a, nav) } } }
        }
        if (songs.isNotEmpty()) item { SectionTitle("Songs") }
        itemsIndexed(songs, key = { _, s -> s.id }) { i, song ->
            SongRow(i + 1, song, nav, onPlay = { Playback.play(songs, song, PlaySource("Search", query)) })
        }
        if (q.isNotEmpty() && songs.isEmpty() && !searching) item { Hint("Nothing called \"$query\" in your chats.") }
    }
}

@Composable
private fun LibraryPage(nav: Navigator) {
    val playlists by Playlists.all.collectAsState()
    val follows by Follows.artists.collectAsState()
    val recent by Library.recent.collectAsState()
    val likes by Likes.ids.collectAsState()
    val all by Library.all.collectAsState()
    var chats by remember { mutableStateOf<List<ChatSource>>(emptyList()) }
    LaunchedEffect(recent) {
        chats = recent.map { it.chatId }.distinct().mapNotNull { runCatching { Library.chat(it) }.getOrNull() }
    }
    val byKey = remember(all) { Music.artists(all).associateBy { it.key } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Your Library", fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { Share.importPlaylist() }) { Text("Import playlist (CSV)") }
            }
            SectionTitle("Playlists")
            LazyRow {
                item { Card("Liked Songs", "${likes.size} songs", "liked", null, null) { nav.go(Page.Liked) } }
                items(playlists, key = { it.id }) { p ->
                    Card(p.name, "Playlist · ${p.songs.size} songs", p.id, null, null) { nav.go(Page.Playlist(p.id)) }
                }
                item {
                    Card("New playlist", "Create an empty playlist", "new", null, null) { nav.go(Page.Playlist(Playlists.create("").id)) }
                }
            }
        }
        if (follows.isNotEmpty()) {
            item { SectionTitle("Artists you follow") }
            item {
                LazyRow {
                    items(follows.entries.toList(), key = { it.key }) { (key, name) ->
                        val a = byKey[key]
                        Card(name, "Artist", key, a?.miniThumbnail, a?.thumbnailFileId, CircleShape) { nav.go(Page.Artist(key, name)) }
                    }
                }
            }
        }
        if (chats.isNotEmpty()) {
            item { SectionTitle("Chats with music") }
            item {
                LazyRow {
                    items(chats, key = { it.id }) { c ->
                        Card(c.title, "Chat", c.id.toString(), c.miniPhoto, c.photoFileId) { nav.go(Page.Chat(c.id, c.title)) }
                    }
                }
            }
        }
    }
}

/** The common layout for any list of songs: a header with Play and Shuffle, then the rows. */
@Composable
private fun SongListPage(
    kind: String,
    title: String,
    subtitle: String,
    seed: String,
    songs: List<Song>?,
    nav: Navigator,
    cover: Song? = songs?.firstOrNull { it.thumbnailFileId != null || it.miniThumbnail != null },
    actions: @Composable () -> Unit = {},
    extra: RowExtras? = null,
    empty: String = "No songs here yet.",
    footer: @Composable () -> Unit = {},
) {
    val source = PlaySource(kind, title)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.hsl((seed.hashCode() and 0xFFFF) % 360f, 0.45f, 0.28f), Panel))).padding(24.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Cover(seed, cover?.miniThumbnail, cover?.thumbnailFileId, Modifier.size(200.dp).clip(RoundedCornerShape(6.dp)))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(kind, color = Color.White, fontSize = 13.sp)
                    Text(title, color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 48.sp)
                    Text(subtitle, color = Muted, fontSize = 14.sp, maxLines = 2)
                }
            }
            Row(Modifier.padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                RoundButton(Icons.Play, "Play", 56) { songs?.let { Playback.play(it, it.firstOrNull(), source) } }
                RoundButton(Icons.Shuffle, "Shuffle", 40, Raised, Color.White) { songs?.let { Playback.shufflePlay(it, source) } }
                actions()
            }
        }
        when {
            songs == null -> item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            songs.isEmpty() -> item { Hint(empty, Modifier.padding(horizontal = 24.dp)) }
            else -> itemsIndexed(songs, key = { _, s -> s.id }) { i, song ->
                Box(Modifier.padding(horizontal = 12.dp)) { SongRow(i + 1, song, nav, onPlay = { Playback.play(songs, song, source) }, extra = extra) }
            }
        }
        item { Box(Modifier.padding(horizontal = 24.dp)) { footer() } }
    }
}

@Composable
private fun LikedPage(nav: Navigator) {
    val ids by Likes.ids.collectAsState()
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    LaunchedEffect(Unit) { Recents.record(Recents.LIKED, "liked", "Liked Songs") }
    LaunchedEffect(ids) { songs = runCatching { Library.liked() }.getOrDefault(emptyList()) }
    SongListPage("Playlist", "Liked Songs", "${ids.size} songs", "liked", songs, nav, empty = "Songs you like appear here. Click the heart next to any song.")
}

@Composable
private fun PlaylistPage(id: String, nav: Navigator) {
    val playlists by Playlists.all.collectAsState()
    val playlist = playlists.firstOrNull { it.id == id }
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val all by Library.all.collectAsState()
    LaunchedEffect(playlist?.id, playlist?.name) { playlist?.let { Recents.record(Recents.PLAYLIST, it.id, it.name) } }
    LaunchedEffect(playlist?.songs) { songs = playlist?.let { runCatching { Library.songsByKeys(it.songs) }.getOrDefault(emptyList()) } }
    if (playlist == null) {
        Hint("This playlist was deleted.", Modifier.padding(24.dp))
        return
    }
    val recommended = remember(songs, all) { songs?.let { Music.similarTo(it, all, 10) }.orEmpty() }
    SongListPage(
        "Playlist", playlist.name, "${playlist.songs.size} songs", playlist.id, songs, nav,
        actions = {
            OutlinedButton(onClick = { renaming = true }) { Text("Rename") }
            OutlinedButton(onClick = { songs?.let { Share.exportPlaylist(playlist.name, it) } }, enabled = !songs.isNullOrEmpty()) { Text("Export CSV") }
            OutlinedButton(onClick = { deleting = true }) { Text("Delete") }
        },
        extra = RowExtras("Remove from this playlist") { Playlists.remove(playlist.id, it) },
        empty = "Add songs from their ⋮ menu, or pick some below.",
        footer = {
            if (recommended.isNotEmpty()) {
                Column {
                    SectionTitle("Recommended songs")
                    recommended.forEach { song ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { SongRow(null, song, nav, onPlay = { Playback.play(listOf(song)) }) }
                            OutlinedButton(onClick = { Playlists.add(playlist.id, listOf(song)) }) { Text("Add") }
                        }
                    }
                }
            }
        },
    )
    if (renaming) {
        var name by remember { mutableStateOf(playlist.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename playlist") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { Button(onClick = { Playlists.rename(playlist.id, name); renaming = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete ${playlist.name}?") },
            text = { Text("It is removed from every device that syncs with this Telegram account. The songs stay in your chats.") },
            confirmButton = { Button(onClick = { deleting = false; Playlists.delete(playlist.id); Recents.forget(Recents.PLAYLIST, playlist.id); nav.back() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ArtistPage(key: String, name: String, nav: Navigator) {
    val follows by Follows.artists.collectAsState()
    val all by Library.all.collectAsState()
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    LaunchedEffect(key) {
        Recents.record(Recents.ARTIST, key, name)
        songs = Music.songsBy(key, Library.all.value).ifEmpty { null }
        songs = runCatching { Library.artistSongs(key, name) }.getOrDefault(songs.orEmpty())
    }
    val related = remember(all, key) { Music.related(key, all, 10) }
    val following = key in follows
    SongListPage(
        "Artist", name, "${songs?.size ?: 0} songs in your chats", key, songs, nav,
        actions = { OutlinedButton(onClick = { Follows.toggle(key, name) }) { Text(if (following) "Following" else "Follow") } },
        footer = {
            if (related.isNotEmpty()) {
                Column {
                    SectionTitle("Fans also like")
                    LazyRow { items(related, key = { it.key }) { a -> ArtistCard(a, nav) } }
                }
            }
        },
    )
}

@Composable
private fun MixPage(id: String, nav: Navigator) {
    val mixes by Music.mixes.collectAsState()
    val discover by Music.discover.collectAsState()
    val mix = remember(mixes, discover, id) { Music.mix(id) }
    LaunchedEffect(mix?.id) { mix?.let { Recents.record(Recents.MIX, it.id, it.title) } }
    if (mix == null) {
        Hint("This mix is being rebuilt. Try again in a moment.", Modifier.padding(24.dp))
        return
    }
    SongListPage("Mix", mix.title, mix.description, mix.id, mix.songs, nav, cover = mix.cover?.songs?.firstOrNull { it.thumbnailFileId != null })
}

@Composable
private fun GroupPage(id: String, nav: Navigator) {
    val groups by Groups.all.collectAsState()
    val group = remember(groups, id) { Groups.group(id) }
    if (group == null) {
        Hint("Nothing here yet.", Modifier.padding(24.dp))
        return
    }
    SongListPage(group.kind.name, group.title, "${group.songs.size} songs", group.id, group.songs, nav)
}

@Composable
private fun ChatPage(id: Long, title: String, nav: Navigator) {
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    var cursor by remember { mutableStateOf(ChatCursor()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    suspend fun more() {
        if (loading || cursor.done) return
        loading = true
        runCatching { Library.chatPage(id, cursor) }
            .onSuccess { page -> songs = (songs.orEmpty() + page.songs).distinct(); cursor = page.cursor }
            .onFailure { failed = it.message; songs = songs.orEmpty() }
        loading = false
    }
    LaunchedEffect(id) {
        Recents.record(Recents.CHAT, id.toString(), title)
        more()
    }
    var request by remember { mutableStateOf(0) }
    LaunchedEffect(request) { if (request > 0) more() }
    SongListPage(
        "Chat", title, "${songs?.size ?: 0} songs" + if (cursor.done) "" else " so far", id.toString(), songs, nav,
        footer = {
            Column {
                failed?.let { Hint("Couldn't read this chat: $it") }
                if (!cursor.done && songs != null) {
                    OutlinedButton(onClick = { request++ }, enabled = !loading) { Text(if (loading) "Loading…" else "Load more") }
                }
            }
        },
    )
}

/** Progress of a CSV import, then a review of what matched before it becomes a playlist. */
@Composable
fun ImportDialog(nav: Navigator) {
    val state by Importer.state.collectAsState()
    val s = state ?: return
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Import ${s.name}") },
        text = {
            Column(Modifier.width(520.dp).height(380.dp)) {
                Text(
                    if (s.finished) "Found ${s.matched} of ${s.total} songs in your chats."
                    else "Looking for songs in your chats… ${s.results.size} of ${s.total}",
                    color = Muted,
                )
                LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
                    items(s.results, key = { it.track.title + it.track.artistLine + it.track.durationMs }) { r ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.track.title, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(r.song?.let { "→ ${it.title} · ${it.artist}" } ?: "Not found", color = if (r.song != null) Muted else Color(0xFFFF8A80), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (r.song != null) TextButton(onClick = { Importer.unmatch(r.track) }) { Text("Wrong", color = Muted) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val p = Playlists.create(s.name, s.results.mapNotNull { it.song })
                    Importer.clear()
                    nav.go(Page.Playlist(p.id))
                },
                enabled = s.finished && s.matched > 0,
            ) { Text("Save playlist") }
        },
        dismissButton = { TextButton(onClick = Importer::clear) { Text("Cancel") } },
    )
}

/** For the History stats line in Settings. */
internal fun playsSummary(): String {
    val plays = History.songPlays.value.values.sum()
    return if (plays == 0) "Nothing played yet" else "$plays plays across ${History.artistPlays.value.size} artists"
}
