package com.dote.relay.tv

import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.blur
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.dote.relay.data.Artist
import com.dote.relay.data.ChatCursor
import com.dote.relay.data.ChatSource
import com.dote.relay.data.Downloads
import com.dote.relay.data.Follows
import com.dote.relay.data.Groups
import com.dote.relay.data.History
import com.dote.relay.data.Library
import com.dote.relay.data.Likes
import com.dote.relay.data.Lyrics
import com.dote.relay.data.Music
import com.dote.relay.data.Playlists
import com.dote.relay.data.Recents
import com.dote.relay.data.Song
import com.dote.relay.data.Sync
import com.dote.relay.data.Telegram
import com.dote.relay.data.Visit
import com.dote.relay.player.PlaySource
import com.dote.relay.player.Playback
import com.dote.relay.ui.Accent
import com.dote.relay.ui.Cover
import com.dote.relay.ui.Glyph
import com.dote.relay.ui.Icons
import com.dote.relay.ui.formatTime
import java.time.LocalTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun greeting(): String = when (LocalTime.now().hour) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

@Composable
private fun PageTitle(text: String, sub: String? = null) {
    Column(Modifier.padding(start = 48.dp, top = 36.dp, end = 48.dp)) {
        Text(text, color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)
        if (sub != null) Text(sub, color = TvMuted, fontSize = 17.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

private val likedArt: @Composable () -> Unit = {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF4A2BD8), Color(0xFF9BC6E8)))), contentAlignment = Alignment.Center) {
        Glyph(Icons.HeartFilled, null, Color.White, Modifier.size(56.dp))
    }
}

@Composable
private fun SongCard(song: Song, list: List<Song>, source: PlaySource) {
    val nav = LocalTvNav.current
    SquareCard(song.title, song.artist, song.id, song.miniThumbnail, song.thumbnailFileId, onLongClick = { nav.songMenu(song) }) {
        Playback.play(list, song, source)
        nav.open(TvScreen.NowPlaying)
    }
}

@Composable
private fun ArtistCard(a: Artist) {
    val nav = LocalTvNav.current
    SquareCard(a.name, songCount(a.songs.size), a.key, a.miniThumbnail, a.thumbnailFileId, round = true) { nav.open(TvScreen.Artist(a.key, a.name)) }
}

private fun openVisit(v: Visit, nav: TvNav) = when (v.kind) {
    Recents.PLAYLIST -> nav.open(TvScreen.Playlist(v.id))
    Recents.ARTIST -> nav.open(TvScreen.Artist(v.id, v.title))
    Recents.MIX -> nav.open(TvScreen.Mix(v.id))
    Recents.CHAT -> v.id.toLongOrNull()?.let { nav.open(TvScreen.Chat(it, v.title)) } ?: Unit
    else -> nav.open(TvScreen.Liked)
}

/** What the spotlight at the top of Home says about the focused item. */
private data class Spot(
    val eyebrow: String,
    val title: String,
    val meta: String,
    val hint: String,
    val seed: String,
    val mini: ByteArray? = null,
    val fileId: Int? = null,
    val liked: Boolean = false,
)

/**
 * Music Home for the TV. The top of the screen is a spotlight on whatever the remote is on, over
 * its artwork, softly blurred. Below it the rows: the one in use slides up to the same line every
 * time and the others dim, so the eye never has to hunt for the focus.
 */
@Composable
fun TvHome() {
    val nav = LocalTvNav.current
    val all by Library.all.collectAsState()
    val recent by Library.recent.collectAsState()
    val mixes by Music.mixes.collectAsState()
    val discover by Music.discover.collectAsState()
    val groups by Groups.all.collectAsState()
    val visits by Recents.visits.collectAsState()
    val indexing by Library.indexing.collectAsState()
    val name by Library.me.collectAsState()
    val history by History.recent.collectAsState()
    val playlists by Playlists.all.collectAsState()
    val likes by Likes.ids.collectAsState()
    var played by remember { mutableStateOf<List<Song>>(emptyList()) }
    LaunchedEffect(history.take(20)) { played = runCatching { Library.songsByKeys(history.take(20)) }.getOrDefault(emptyList()) }
    val top = remember(all) { Music.topArtists(all, 15) }
    val first = remember { FocusRequester() }
    FocusFirst(first)

    val welcome = Spot(greeting().uppercase(), name?.let { "Hi, $it" } ?: "Relay", if (indexing) "Reading your chats… ${all.size} songs so far" else "${all.size} songs in your chats", "Pick something below", "home")
    var spot by remember { mutableStateOf(welcome) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var row by remember { mutableIntStateOf(0) }
    fun focusOn(r: Int, s: Spot) {
        spot = s
        if (r != row) { row = r; scope.launch { delay(80); runCatching { list.animateScrollToItem(r) } } }
    }

    // The rows, in order. Each knows its place, for locking to the line and dimming the rest.
    val rows = buildList<Pair<String, @Composable (Int) -> Unit>> {
        add("jump" to { r ->
            val tiles = listOf<Triple<String, String, () -> Unit>>(Triple("Liked Songs", "liked") { nav.open(TvScreen.Liked) }) +
                visits.filter { it.kind != Recents.LIKED }.take(5).map { v -> Triple(v.title, v.kind + v.id) { openVisit(v, nav) } }
            Column(Modifier.padding(start = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HomeRowTitle("Jump back in")
                tiles.chunked(3).forEachIndexed { line, three ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        three.forEachIndexed { i, (title, seed, open) ->
                            val liked = seed == "liked"
                            Tile(title, seed, focus = if (line == 0 && i == 0) first else null, art = if (liked) likedArt else null, onFocus = {
                                focusOn(r, Spot("Jump back in", title, if (liked) songCount(likes.size) else kindOf(seed), "Open", seed, liked = liked))
                            }, onClick = open)
                        }
                    }
                }
            }
        })
        val made = listOfNotNull(discover) + mixes
        if (made.isNotEmpty()) add("made" to { r ->
            HomeShelf("Made for you", made, { it.id }) { m ->
                SquareCard(m.title, m.description, m.id, m.cover?.miniThumbnail, m.cover?.thumbnailFileId, width = 160.dp,
                    onFocus = { focusOn(r, Spot("Made for you", m.title, m.description, "Open mix", m.id, m.cover?.miniThumbnail, m.cover?.thumbnailFileId)) }) { nav.open(TvScreen.Mix(m.id)) }
            }
        })
        fun songRow(key: String, title: String, songs: List<Song>, source: PlaySource) {
            if (songs.isNotEmpty()) add(key to { r ->
                HomeShelf(title, songs, { key + it.id }) { s ->
                    SquareCard(s.title, s.artist, s.id, s.miniThumbnail, s.thumbnailFileId, width = 160.dp, onLongClick = { nav.songMenu(s) },
                        onFocus = { focusOn(r, Spot(title, s.title, listOfNotNull(s.artist, s.durationSeconds.takeIf { it > 0 }?.let { formatTime(it * 1000L) }).joinToString("  ·  "), "Play  ·  hold OK for more", s.id, s.miniThumbnail, s.thumbnailFileId)) }) {
                        Playback.play(songs, s, source)
                        nav.open(TvScreen.NowPlaying)
                    }
                }
            })
        }
        songRow("played", "Recently played", played, PlaySource("Recently played", "Recently played"))
        songRow("new", "New in your chats", recent.take(30), PlaySource("New in your chats", "Recently added"))
        if (top.isNotEmpty()) add("artists" to { r ->
            HomeShelf("Your artists", top, { it.key }) { a ->
                SquareCard(a.name, songCount(a.songs.size), a.key, a.miniThumbnail, a.thumbnailFileId, round = true, width = 150.dp,
                    onFocus = { focusOn(r, Spot("Your artists", a.name, "${songCount(a.songs.size)} in your chats", "Open artist", a.key, a.miniThumbnail, a.thumbnailFileId)) }) { nav.open(TvScreen.Artist(a.key, a.name)) }
            }
        })
        if (playlists.isNotEmpty()) add("playlists" to { r ->
            HomeShelf("Your playlists", playlists, { it.id }) { p ->
                SquareCard(p.name, songCount(p.songs.size), p.id, null, null, width = 160.dp,
                    onFocus = { focusOn(r, Spot("Your playlists", p.name, songCount(p.songs.size), "Open playlist", p.id)) }) { nav.open(TvScreen.Playlist(p.id)) }
            }
        })
        if (groups.isNotEmpty()) add("groups" to { r ->
            HomeShelf("Languages and moods", groups, { it.id }) { g ->
                SquareCard(g.title, songCount(g.songs.size), g.id, null, null, width = 160.dp, art = {
                    Box(Modifier.fillMaxSize().background(Color.hsl(g.hue, 0.5f, 0.32f)), contentAlignment = Alignment.Center) {
                        Text(g.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }, onFocus = { focusOn(r, Spot(g.kind.name, g.title, songCount(g.songs.size), "Open", g.id)) }) { nav.open(TvScreen.Group(g.id)) }
            }
        })
    }

    Box(Modifier.fillMaxSize()) {
        SpotBackdrop(spot)
        Column(Modifier.fillMaxSize()) {
            SpotText(spot, Modifier.padding(start = 24.dp, top = 34.dp, end = 360.dp).height(176.dp))
            LazyColumn(
                state = list,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                // Room below the last row, so it too can slide up to the line.
                contentPadding = PaddingValues(bottom = 260.dp),
            ) {
                rows.forEachIndexed { r, (key, content) ->
                    item(key = key) {
                        val dim by animateFloatAsState(if (r == row) 1f else 0.42f, tween(220), label = "row")
                        Box(Modifier.graphicsLayer { alpha = dim }) { content(r) }
                    }
                }
                if (all.isEmpty() && !indexing) item { Hint("No music found yet. Relay lists audio files and songs from your Telegram chats; pick where it looks in Settings on your phone.") }
            }
        }
    }
}

private fun kindOf(seed: String) = when {
    seed.startsWith(Recents.PLAYLIST) -> "Playlist"
    seed.startsWith(Recents.ARTIST) -> "Artist"
    seed.startsWith(Recents.MIX) -> "Mix"
    seed.startsWith(Recents.CHAT) -> "Chat"
    else -> "Opened recently"
}

@Composable
private fun HomeRowTitle(text: String) = Text(text, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)

@Composable
private fun <T> HomeShelf(title: String, items: List<T>, key: (T) -> Any, card: @Composable (T) -> Unit) {
    Column(Modifier.padding(top = 14.dp)) {
        Box(Modifier.padding(start = 24.dp)) { HomeRowTitle(title) }
        LazyRow(contentPadding = PaddingValues(start = 24.dp, end = 48.dp, top = 14.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            items(items, key = key) { card(it) }
        }
    }
}

/** The focused item's artwork behind the spotlight, blurred and fading into the page. */
@Composable
private fun SpotBackdrop(spot: Spot) {
    Box(Modifier.bleedLeft(RailWidth).fillMaxWidth().height(440.dp)) {
        androidx.compose.runtime.key(spot.seed) {
            if (spot.liked) Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF4A2BD8), Color(0xFF203A6B)))))
            else Cover(spot.seed, spot.mini, spot.fileId, Modifier.fillMaxSize().blur(48.dp).graphicsLayer { alpha = 0.55f })
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to TvGround.copy(alpha = 0.6f), 0.75f to TvGround)))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to TvGround.copy(alpha = 0.85f), 0.6f to Color.Transparent)))
    }
}

@Composable
private fun SpotText(spot: Spot, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(spot.eyebrow.uppercase(), color = TvMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp, maxLines = 1)
        Text(spot.title, color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 44.sp)
        Text(spot.meta, color = Color.White.copy(alpha = 0.85f), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("OK", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 7.dp, vertical = 1.dp))
            Text(spot.hint, color = TvMuted, fontSize = 14.sp)
        }
    }
}

/** A wide Jump back in tile: art on the left, the name beside it. */
@Composable
private fun Tile(title: String, seed: String, focus: FocusRequester? = null, art: (@Composable () -> Unit)? = null, onFocus: () -> Unit, onClick: () -> Unit) {
    Row(
        Modifier.width(232.dp).height(60.dp).tvClick(RoundedCornerShape(10.dp), grow = 1.05f, focusRequester = focus, onFocus = onFocus, onClick = onClick)
            .background(Color.White.copy(alpha = 0.09f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(60.dp)) { if (art != null) art() else Cover(seed, null, null, Modifier.fillMaxSize()) }
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 14.dp))
    }
}

@Composable
fun TvSearch() {
    val nav = LocalTvNav.current
    var query by remember { mutableStateOf(TvLink.typed.value?.text.orEmpty()) }
    // A search typed on a linked phone arrives here.
    val typed by TvLink.typed.collectAsState()
    // Typed on the phone, so the TV's own keyboard isn't needed.
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(typed) { typed?.let { query = it.text; repeat(3) { delay(250); keyboard?.hide() } } }
    val all by Library.all.collectAsState()
    var searched by remember { mutableStateOf<List<Song>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        if (query.isBlank()) { searched = emptyList(); return@LaunchedEffect }
        delay(500)
        searching = true
        searched = runCatching { Library.search(query.trim()) }.getOrDefault(emptyList())
        searching = false
    }
    val q = query.trim().lowercase()
    val local = remember(all, q) { if (q.isEmpty()) emptyList() else all.filter { q in it.title.lowercase() || q in it.artist.lowercase() }.take(100) }
    val songs = remember(local, searched) { (local + searched).distinct() }
    val artists = remember(all, q) { if (q.length < 2) emptyList() else Music.artists(all).filter { q in it.name.lowercase() }.sortedByDescending { it.songs.size }.take(12) }
    val field = remember { FocusRequester() }
    FocusFirst(field)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
        item {
            PageTitle("Search")
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Songs or artists in your chats", fontSize = 20.sp) },
                leadingIcon = { Glyph(Icons.Search, null, TvMuted, Modifier.size(26.dp)) },
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 22.sp, color = Color.White),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {}),
                shape = RoundedCornerShape(32.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.White, unfocusedBorderColor = TvMuted),
                modifier = Modifier.padding(start = 48.dp, top = 20.dp).widthIn(max = 640.dp).fillMaxWidth().focusRequester(field),
            )
            if (searching) Hint("Searching your chats…")
        }
        item { Shelf("Artists", artists, key = { it.key }) { ArtistCard(it) } }
        if (songs.isNotEmpty()) item { RowTitle("Songs") }
        itemsIndexed(songs, key = { _, s -> s.id }) { i, s ->
            SongRow(i + 1, s) { Playback.play(songs, s, PlaySource("Search", query)); nav.open(TvScreen.NowPlaying) }
        }
        if (q.isNotEmpty() && songs.isEmpty() && !searching) item { Hint("Nothing called \"$query\" in your chats.") }
    }
}


@Composable
fun TvLibrary() {
    val nav = LocalTvNav.current
    val playlists by Playlists.all.collectAsState()
    val follows by Follows.artists.collectAsState()
    val recent by Library.recent.collectAsState()
    val likes by Likes.ids.collectAsState()
    val downloads by Downloads.songs.collectAsState()
    val all by Library.all.collectAsState()
    var chats by remember { mutableStateOf<List<ChatSource>>(emptyList()) }
    LaunchedEffect(recent) { chats = recent.map { it.chatId }.distinct().mapNotNull { runCatching { Library.chat(it) }.getOrNull() } }
    val byKey = remember(all) { Music.artists(all).associateBy { it.key } }
    val first = remember { FocusRequester() }
    FocusFirst(first)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
        item {
            PageTitle("Your Library")
            RowTitle("Playlists")
            LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                item {
                    Column(Modifier.width(180.dp)) {
                        Box(Modifier.fillMaxWidth().height(180.dp).tvClick(RoundedCornerShape(12.dp), focusRequester = first) { nav.open(TvScreen.Liked) }) { likedArt() }
                        Text("Liked Songs", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                        Text(songCount(likes.size), color = TvMuted, fontSize = 14.sp)
                    }
                }
                if (downloads.isNotEmpty()) item {
                    SquareCard("Downloaded", songCount(downloads.size), "downloads", null, null) { nav.open(TvScreen.Downloads) }
                }
                items(playlists, key = { it.id }) { p -> SquareCard(p.name, songCount(p.songs.size), p.id, null, null) { nav.open(TvScreen.Playlist(p.id)) } }
            }
        }
        item {
            Shelf("Artists you follow", follows.entries.toList(), key = { it.key }) { (key, name) ->
                val a = byKey[key]
                SquareCard(name, "Artist", key, a?.miniThumbnail, a?.thumbnailFileId, round = true) { nav.open(TvScreen.Artist(key, name)) }
            }
        }
        item { Shelf("Chats with music", chats, key = { it.id }) { c -> SquareCard(c.title, "Chat", c.id.toString(), c.miniPhoto, c.photoFileId) { nav.open(TvScreen.Chat(c.id, c.title)) } } }
    }
}

/** One song: OK plays it, a long press of OK opens its menu, the heart on the right likes it. */
@Composable
fun SongRow(number: Int?, song: Song, focus: FocusRequester? = null, onPlay: () -> Unit) {
    val nav = LocalTvNav.current
    val ui by Playback.ui.collectAsState()
    val likes by Likes.ids.collectAsState()
    val playing = ui.songId == song.id
    Row(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.weight(1f).height(72.dp).tvClick(RoundedCornerShape(10.dp), grow = 1.02f, focusRequester = focus, onLongClick = { nav.songMenu(song) }, onClick = onPlay)
                .background(TvRaised.copy(alpha = 0.6f)).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (number != null) Text("$number", color = if (playing) Accent else TvMuted, fontSize = 17.sp, modifier = Modifier.width(32.dp))
            Cover(song.id, song.miniThumbnail, song.thumbnailFileId, Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)))
            Column(Modifier.weight(1f)) {
                Text(song.title, color = if (playing) Accent else Color.White, fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, color = TvMuted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (song.durationSeconds > 0) Text(formatTime(song.durationSeconds * 1000L), color = TvMuted, fontSize = 15.sp)
        }
        val liked = Likes.isLiked(likes, song)
        TvIconButton(if (liked) Icons.HeartFilled else Icons.Heart, if (liked) "Unlike" else "Like", size = 52.dp, on = liked) { Likes.toggle(song) }
        TvIconButton(Icons.More, "More", size = 52.dp) { nav.songMenu(song) }
    }
}

/** The list layout every song page shares: a header with Play and Shuffle, then the songs. */
@Composable
private fun SongListPage(
    kind: String,
    title: String,
    subtitle: String,
    seed: String,
    songs: List<Song>?,
    listId: String? = null,
    actions: @Composable () -> Unit = {},
    footer: @Composable () -> Unit = {},
    empty: String = "No songs here yet.",
) {
    val nav = LocalTvNav.current
    val source = PlaySource(kind, title, listId)
    val cover = songs?.firstOrNull { it.thumbnailFileId != null || it.miniThumbnail != null }
    val play = remember { FocusRequester() }
    FocusFirst(play, songs != null)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
        item {
            Row(
                Modifier.bleedLeft(RailWidth).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.hsl(((seed.hashCode() and 0xFFFF) % 360).toFloat(), 0.45f, 0.26f), TvGround)))
                    .padding(start = 48.dp + RailWidth, end = 48.dp, top = 40.dp, bottom = 20.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                Box(Modifier.size(200.dp).clip(RoundedCornerShape(12.dp))) {
                    if (seed == "liked") likedArt() else Cover(seed, cover?.miniThumbnail, cover?.thumbnailFileId, Modifier.fillMaxSize())
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(kind, color = Color.White, fontSize = 16.sp)
                    Text(title, color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 48.sp)
                    Text(subtitle, color = TvMuted, fontSize = 17.sp, maxLines = 2)
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        TvButton("Play", Icons.Play, primary = true, focusRequester = play) {
                            if (!songs.isNullOrEmpty()) { Playback.play(songs, songs.first(), source); nav.open(TvScreen.NowPlaying) }
                        }
                        TvButton("Shuffle", Icons.Shuffle) {
                            if (!songs.isNullOrEmpty()) { Playback.shufflePlay(songs, source); nav.open(TvScreen.NowPlaying) }
                        }
                        actions()
                    }
                }
            }
        }
        when {
            songs == null -> item { Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) } }
            songs.isEmpty() -> item { Hint(empty) }
            else -> itemsIndexed(songs, key = { _, s -> s.id }) { i, s ->
                SongRow(i + 1, s) { Playback.play(songs, s, source); nav.open(TvScreen.NowPlaying) }
            }
        }
        item { footer() }
    }
}

@Composable
fun LikedPage() {
    val ids by Likes.ids.collectAsState()
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    LaunchedEffect(Unit) { Recents.record(Recents.LIKED, "liked", "Liked Songs") }
    LaunchedEffect(ids) { songs = runCatching { Library.liked() }.getOrDefault(emptyList()) }
    SongListPage("Playlist", "Liked Songs", songCount(ids.size), "liked", songs, listId = "liked", empty = "Songs you like appear here. Press the heart next to any song.")
}

@Composable
fun DownloadsPage() {
    val songs by Downloads.songs.collectAsState()
    SongListPage("Offline", "Downloaded", "${songs.size} songs on this TV", "downloads", songs)
}

@Composable
fun PlaylistPage(id: String) {
    val playlists by Playlists.all.collectAsState()
    val playlist = playlists.firstOrNull { it.id == id }
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    LaunchedEffect(playlist?.id, playlist?.name) { playlist?.let { Recents.record(Recents.PLAYLIST, it.id, it.name) } }
    LaunchedEffect(playlist?.songs) { songs = playlist?.let { runCatching { Library.songsByKeys(it.songs) }.getOrDefault(emptyList()) } }
    if (playlist == null) return Hint("This playlist was deleted.", Modifier.padding(top = 40.dp))
    SongListPage("Playlist", playlist.name, songCount(playlist.songs.size), playlist.id, songs, listId = playlist.id, empty = "Add songs to this playlist from their menu: hold OK on any song.")
}

@Composable
fun ArtistPage(key: String, name: String) {
    val follows by Follows.artists.collectAsState()
    val all by Library.all.collectAsState()
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    LaunchedEffect(key) {
        Recents.record(Recents.ARTIST, key, name)
        songs = Music.songsBy(key, Library.all.value).ifEmpty { null }
        songs = runCatching { Library.artistSongs(key, name) }.getOrDefault(songs.orEmpty())
    }
    val related = remember(all, key) { Music.related(key, all, 12) }
    SongListPage(
        "Artist", name, "${songs?.size ?: 0} songs in your chats", key, songs,
        actions = { TvButton(if (key in follows) "Following" else "Follow") { Follows.toggle(key, name) } },
        footer = { Shelf("Fans also like", related, key = { it.key }) { ArtistCard(it) } },
    )
}

@Composable
fun MixPage(id: String) {
    val mixes by Music.mixes.collectAsState()
    val discover by Music.discover.collectAsState()
    val mix = remember(mixes, discover, id) { Music.mix(id) }
    LaunchedEffect(mix?.id) { mix?.let { Recents.record(Recents.MIX, it.id, it.title) } }
    if (mix == null) return Hint("This mix is being rebuilt. Try again in a moment.", Modifier.padding(top = 40.dp))
    SongListPage("Mix", mix.title, mix.description, mix.id, mix.songs, listId = "mix:${mix.id}")
}

@Composable
fun GroupPage(id: String) {
    val groups by Groups.all.collectAsState()
    val group = remember(groups, id) { Groups.group(id) }
    if (group == null) return Hint("Nothing here yet.", Modifier.padding(top = 40.dp))
    SongListPage(group.kind.name, group.title, songCount(group.songs.size), group.id, group.songs)
}

@Composable
fun ChatPage(id: Long, title: String) {
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    var cursor by remember { mutableStateOf(ChatCursor()) }
    var loading by remember { mutableStateOf(false) }
    var request by remember { mutableStateOf(0) }
    suspend fun more() {
        if (loading || cursor.done) return
        loading = true
        runCatching { Library.chatPage(id, cursor) }
            .onSuccess { page -> songs = (songs.orEmpty() + page.songs).distinct(); cursor = page.cursor }
            .onFailure { songs = songs.orEmpty() }
        loading = false
    }
    LaunchedEffect(id) { Recents.record(Recents.CHAT, id.toString(), title); more() }
    LaunchedEffect(request) { if (request > 0) more() }
    SongListPage(
        "Chat", title, songCount(songs?.size ?: 0) + if (cursor.done) "" else " so far", id.toString(), songs,
        footer = {
            if (!cursor.done && songs != null) Box(Modifier.padding(start = 48.dp, top = 16.dp)) {
                TvButton(if (loading) "Loading…" else "Load more") { request++ }
            }
        },
    )
}

/** Hold OK on a song: what else can be done with it. */
@Composable
fun SongMenu(song: Song, onDone: () -> Unit) {
    val nav = LocalTvNav.current
    val likes by Likes.ids.collectAsState()
    val playlists by Playlists.all.collectAsState()
    var picking by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    FocusFirst(first, picking)
    Dialog(onDismissRequest = onDone) {
        Column(Modifier.width(520.dp).clip(RoundedCornerShape(20.dp)).background(TvRaised).padding(28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Cover(song.id, song.miniThumbnail, song.thumbnailFileId, Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)))
                Column {
                    Text(song.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, color = TvMuted, fontSize = 15.sp, maxLines = 1)
                }
            }
            Spacer(Modifier.height(6.dp))
            if (!picking) {
                MenuLine("Play next", first) { Playback.playNext(song); onDone() }
                MenuLine("Add to queue") { Playback.addToQueue(song); onDone() }
                MenuLine(if (Likes.isLiked(likes, song)) "Remove from Liked Songs" else "Add to Liked Songs") { Likes.toggle(song); onDone() }
                MenuLine("Add to playlist…") { picking = true }
                MenuLine("Song radio") {
                    val radio = listOf(song) + Music.radio(song, Library.all.value, setOf(song.id), 30)
                    Playback.play(radio, song, PlaySource("Radio", song.title))
                    onDone()
                    nav.open(TvScreen.NowPlaying)
                }
                Music.artistNames(song).take(2).forEach { name ->
                    MenuLine("Go to $name") { onDone(); nav.open(TvScreen.Artist(Music.artistKey(name), name)) }
                }
            } else {
                MenuLine("New playlist", first) { Playlists.create("", listOf(song)); onDone() }
                playlists.forEach { p ->
                    MenuLine(if (Playlists.contains(p, song)) "✓  ${p.name}" else p.name) { Playlists.toggle(p.id, song); onDone() }
                }
            }
        }
    }
}

@Composable
private fun MenuLine(label: String, focus: FocusRequester? = null, onClick: () -> Unit) {
    Text(
        label, color = Color.White, fontSize = 19.sp,
        modifier = Modifier.fillMaxWidth().tvClick(RoundedCornerShape(10.dp), grow = 1.02f, focusRequester = focus, onClick = onClick)
            .background(Color.White.copy(alpha = 0.06f)).padding(horizontal = 18.dp, vertical = 14.dp),
    )
}

@Composable
fun TvSettings() {
    val scope = rememberCoroutineScope()
    val name by Library.me.collectAsState()
    val syncOn by Sync.enabled.collectAsState()
    val syncStatus by Sync.status.collectAsState()
    val lastSync by Sync.lastSync.collectAsState()
    val lyricsOn by Lyrics.enabled.collectAsState()
    val ui by Playback.ui.collectAsState()
    var signingOut by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    FocusFirst(first)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
        item { PageTitle("Settings", name?.let { "Signed in to Telegram as $it" }) }
        item { RowTitle("Sync with your phone and PC") }
        item {
            SettingRow("Sync library", if (syncOn) "On: likes, playlists and artists match your other devices" else "Off", first) { Sync.setEnabled(!syncOn) }
            SettingRow("Sync now", syncStatus ?: if (lastSync > 0) "Last synced ${java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(lastSync))}" else "Not synced yet") {
                scope.launch { Sync.syncNow() }
            }
        }
        item { RowTitle("Playback") }
        item {
            SettingRow("Lyrics", if (lyricsOn) "On: shown on the Now Playing screen" else "Off") { Lyrics.toggle() }
            SettingRow("Autoplay", if (ui.autoplay) "On: similar songs follow when a queue ends" else "Off") { Playback.toggleAutoplay() }
            SettingRow("Sleep timer", ui.sleepAt?.let { "Stops at ${java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(it))}. Press to turn off" } ?: "Press to stop music in 30 minutes") {
                Playback.sleepIn(if (ui.sleepAt != null) 0 else 30)
            }
        }
        item { RowTitle("Account") }
        item {
            SettingRow("Log out", "Relay on this TV stops until you sign in again") { signingOut = true }
            SettingRow("Reload music", "Read your chats again for new songs") { scope.launch { runCatching { Library.reload() } } }
        }
    }
    if (signingOut) {
        val yes = remember { FocusRequester() }
        FocusFirst(yes)
        Dialog(onDismissRequest = { signingOut = false }) {
            Column(Modifier.width(520.dp).clip(RoundedCornerShape(20.dp)).background(TvRaised).padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Log out of Telegram on this TV?", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Your library stays in Saved Messages and comes back when you sign in.", color = TvMuted, fontSize = 16.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    TvButton("Cancel", focusRequester = yes) { signingOut = false }
                    TvButton("Log out", primary = true) { signingOut = false; Playback.stopForSignOut(); Telegram.logOut() }
                }
            }
        }
    }
}

@Composable
private fun SettingRow(title: String, detail: String, focus: FocusRequester? = null, onClick: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 40.dp, vertical = 4.dp).widthIn(max = 820.dp).fillMaxWidth()
            .tvClick(RoundedCornerShape(12.dp), grow = 1.02f, focusRequester = focus, onClick = onClick)
            .background(TvRaised.copy(alpha = 0.6f)).padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Text(detail, color = TvMuted, fontSize = 15.sp)
    }
}

private fun songCount(n: Int) = if (n == 1) "1 song" else "$n songs"
