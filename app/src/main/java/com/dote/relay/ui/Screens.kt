package com.dote.relay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.dote.relay.BuildConfig
import com.dote.relay.data.Artist
import com.dote.relay.data.ChatCursor
import com.dote.relay.data.ChatSource
import com.dote.relay.data.DownloadState
import com.dote.relay.data.Downloads
import com.dote.relay.data.Share
import com.dote.relay.data.Sync
import androidx.compose.ui.platform.LocalContext
import com.dote.relay.data.Follows
import com.dote.relay.data.History
import com.dote.relay.data.Library
import com.dote.relay.data.Likes
import com.dote.relay.data.Lyrics
import com.dote.relay.data.Music
import com.dote.relay.data.Playlists
import com.dote.relay.data.Recents
import com.dote.relay.data.Song
import com.dote.relay.data.Sources
import com.dote.relay.data.Telegram
import com.dote.relay.player.PlaySource
import com.dote.relay.player.PlaybackPrefs
import com.dote.relay.player.Playback
import com.dote.relay.player.SmartShuffle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LibraryRow(title: String, subtitle: String, cover: @Composable (Modifier) -> Unit, round: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        cover(Modifier.size(64.dp).clip(if (round) CircleShape else RoundedCornerShape(4.dp)))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The top of a song list: back, cover, title, a line of detail, and play and shuffle. */
@Composable
fun ListHeader(
    title: String,
    detail: String,
    songs: List<Song>,
    cover: @Composable (Modifier) -> Unit,
    round: Boolean = false,
    tint: Color = Color.White.copy(alpha = 0.18f),
    actions: @Composable () -> Unit = {},
) {
    val nav = LocalNav.current
    val from = LocalSource.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(tint, Panel)))
            .statusBarsPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        IconButton(onClick = nav.back) { Glyph(Icons.Back, "Back") }
        Box(Modifier.align(Alignment.CenterHorizontally)) {
            // Smaller when the window is short, so the songs aren't pushed off screen on a phone held sideways.
            cover(Modifier.size(LocalWindow.current.headerCover).clip(if (round) CircleShape else RoundedCornerShape(4.dp)))
        }
        Text(title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(detail, color = Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            actions()
            Spacer(Modifier.weight(1f))
            if (songs.isNotEmpty()) {
                IconButton(onClick = { Playback.shufflePlay(songs, from) }) { Glyph(Icons.Shuffle, "Shuffle play", Muted, Modifier.size(28.dp)) }
                Spacer(Modifier.size(8.dp))
                PlayFab { Playback.play(songs, from = from) }
            }
        }
    }
}

// ---- Your Library ----

private enum class LibraryFilter(val label: String) { Playlists("Playlists"), Artists("Artists") }

private class LibraryItem(val key: String, val title: String, val subtitle: String, val sortTime: Long, val round: Boolean, val onClick: () -> Unit, val cover: @Composable (Modifier) -> Unit)

@Composable
fun LibraryScreen() {
    val nav = LocalNav.current
    val playlists by Playlists.all.collectAsState()
    val follows by Follows.artists.collectAsState()
    val likes by Likes.ids.collectAsState()
    val visits by Recents.visits.collectAsState()
    val all by Library.all.collectAsState()
    val mixes by Music.mixes.collectAsState()
    val me = rememberDisplayName()
    val downloaded by Downloads.songs.collectAsState()
    var filter by remember { mutableStateOf<LibraryFilter?>(null) }
    var alphabetical by remember { mutableStateOf(false) }
    var artistsByKey by remember { mutableStateOf<Map<String, Artist>>(emptyMap()) }

    LaunchedEffect(all, follows) {
        artistsByKey = withContext(Dispatchers.Default) { Music.artists(all).filter { it.key in follows }.associateBy { it.key } }
    }

    val items = buildList {
        if (filter != LibraryFilter.Artists) {
            playlists.forEach { p ->
                add(LibraryItem("p:${p.id}", p.name, "Playlist • ${me ?: "You"}", maxOf(Recents.lastOpened(Recents.PLAYLIST, p.id), p.updated), false, { nav.open(Screen.Playlist(p.id)) }) { m -> PlaylistCover(p, m) })
            }
            // Mixes the listener opened are kept here too, the way Spotify lists the radios you played.
            mixes.filter { Recents.lastOpened(Recents.MIX, it.id) > 0 }.forEach { x ->
                add(LibraryItem("m:${x.id}", x.title, "Playlist • Made for ${me ?: "you"}", Recents.lastOpened(Recents.MIX, x.id), false, { nav.open(Screen.Mix(x.id)) }) { m -> MixCover(x, m) })
            }
        }
        if (filter != LibraryFilter.Playlists) {
            follows.forEach { (key, name) ->
                val artist = artistsByKey[key]
                add(LibraryItem("a:$key", artist?.name ?: name, "Artist", Recents.lastOpened(Recents.ARTIST, key), true, { nav.open(Screen.Artist(key, name)) }) { m ->
                    if (artist != null) ArtistCover(artist, m) else Box(m.background(artBrush(key)))
                })
            }
        }
    }.let { list -> if (alphabetical) list.sortedBy { it.title.lowercase() } else list.sortedByDescending { it.sortTime } }

    Refreshable({ Library.loadMe(); Sync.syncNow(); Library.reload() }) {
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Avatar { nav.open(Screen.Profile) }
                Title("Your Library", Modifier.weight(1f))
                IconButton(onClick = { nav.newPlaylist(emptyList()) }) { Glyph(Icons.Plus, "Create playlist", Color.White, Modifier.size(26.dp)) }
                IconButton(onClick = { nav.open(Screen.Settings) }) { Glyph(Icons.Settings, "Settings", Color.White, Modifier.size(24.dp)) }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibraryFilter.entries.forEach { f -> Chip(f.label, filter == f) { filter = if (filter == f) null else f } }
            }
        }
        item {
            Text(
                if (alphabetical) "Alphabetical" else "Recents",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable { alphabetical = !alphabetical }.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (filter != LibraryFilter.Artists) {
            item(key = "liked") {
                LibraryRow("Liked Songs", "Playlist • ${songCount(likes.size)}", { m -> LikedCover(m) }) { nav.open(Screen.Liked) }
            }
            if (downloaded.isNotEmpty()) {
                item(key = "downloaded") {
                    LibraryRow("Downloaded", "Plays offline • ${songCount(downloaded.size)}", { m ->
                        Box(m.background(Brush.linearGradient(listOf(Color(0xFF0D7A3E), Color(0xFF1ED760)))), contentAlignment = Alignment.Center) {
                            Glyph(Icons.Downloaded, null, Color.White, Modifier.size(28.dp))
                        }
                    }) { nav.open(Screen.Downloads) }
                }
            }
        }
        items(items, key = { it.key }) { item ->
            LibraryRow(item.title, item.subtitle, item.cover, item.round, item.onClick)
        }
        if (filter != LibraryFilter.Playlists) {
            item(key = "all-artists") {
                LibraryRow("Browse all artists", "Every singer in your chats", { m -> Box(m.background(Hover), contentAlignment = Alignment.Center) { Glyph(Icons.Person, null, Muted, Modifier.size(28.dp)) } }, round = true) {
                    nav.open(Screen.Artists)
                }
            }
        }
        if (filter != LibraryFilter.Artists) {
            item(key = "import") {
                LibraryRow("Import from Spotify", "Rebuild a Spotify playlist from songs in your chats", { m -> Box(m.background(Hover), contentAlignment = Alignment.Center) { Glyph(Icons.Queue, null, Accent, Modifier.size(28.dp)) } }) {
                    nav.open(Screen.Import)
                }
            }
        }
        if (filter != LibraryFilter.Artists) {
            item(key = "new") {
                LibraryRow("Create playlist", "Build one from any song in your chats", { m -> Box(m.background(Hover), contentAlignment = Alignment.Center) { Glyph(Icons.Plus, null, Muted, Modifier.size(28.dp)) } }) {
                    nav.newPlaylist(emptyList())
                }
            }
        }
    }
    }
}

// ---- Music sources ----

@Composable
private fun CheckRow(title: String, subtitle: String, checked: Boolean, cover: (@Composable (Modifier) -> Unit)? = null, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (cover != null) cover(Modifier.size(44.dp).clip(CircleShape))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Checkbox(checked = checked, onCheckedChange = { onToggle() }, colors = CheckboxDefaults.colors(checkedColor = Accent, checkmarkColor = Color.Black))
    }
}

/** Chooses which Telegram folders and chats Relay reads music from. Nothing chosen means every chat. */
@Composable
fun SourcesScreen() {
    val nav = LocalNav.current
    val folders by Telegram.folders.collectAsState()
    val chosenFolders by Sources.folders.collectAsState()
    val chosenChats by Sources.chats.collectAsState()
    var chats by remember { mutableStateOf<List<ChatSource>?>(null) }
    var saved by remember { mutableStateOf<ChatSource?>(null) }
    var filter by remember { mutableStateOf("") }
    var changed by remember { mutableStateOf(false) }
    val everything = chosenFolders.isEmpty() && chosenChats.isEmpty()

    LaunchedEffect(Unit) {
        saved = runCatching { Library.savedMessages() }.getOrNull()
        chats = runCatching { Library.chats(500) }.getOrDefault(emptyList())
    }
    // The library is rebuilt once, when leaving, rather than on every tick.
    DisposableEffect(Unit) {
        onDispose { if (changed) Library.reloadInBackground() }
    }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding().imePadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = nav.back) { Glyph(Icons.Back, "Back") }
                Title("Music sources")
            }
        }
        item {
            Text(
                "Relay only looks for songs in the folders and chats you tick here. Other chats are never searched. With nothing ticked, every chat is used.",
                color = Muted,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        item {
            CheckRow("All chats", "Search every chat for music", everything) {
                Sources.useEverything()
                changed = true
            }
        }
        if (folders.isNotEmpty()) {
            item { SettingsHeading("Telegram folders") }
            items(folders, key = { "f:" + it.id }) { f ->
                CheckRow(f.name, "Every chat in this folder", f.id in chosenFolders) {
                    Sources.toggleFolder(f.id)
                    changed = true
                }
            }
        }
        item { SettingsHeading("Chats and channels") }
        item {
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text("Find a chat") },
                leadingIcon = { Glyph(Icons.Search, null, Muted) },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        val all = listOfNotNull(saved) + chats.orEmpty().filter { it.id != saved?.id }
        val shown = all.filter { filter.isBlank() || it.title.contains(filter.trim(), ignoreCase = true) }
            // Ticked chats first, so the choice is easy to review.
            .sortedByDescending { it.id in chosenChats }
        items(shown, key = { "c:" + it.id }) { chat ->
            CheckRow(chat.title, if (chat.id == saved?.id) "Your private music store" else "Chat", chat.id in chosenChats, { m -> Cover(chat.id.toString(), chat.miniPhoto, chat.photoFileId, m) }) {
                Sources.toggleChat(chat.id)
                changed = true
            }
        }
        if (chats == null) item { Spinner() }
    }
}

// ---- Settings ----

@Composable
fun SettingsScreen() {
    val nav = LocalNav.current
    val me = rememberDisplayName()
    val ui by Playback.ui.collectAsState()
    val lyricsOn by Lyrics.enabled.collectAsState()
    val chosenFolders by Sources.folders.collectAsState()
    val chosenChats by Sources.chats.collectAsState()
    var confirmSignOut by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val context = LocalContext.current

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = nav.back) { Glyph(Icons.Back, "Back") }
                Title("Settings")
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Avatar(56) {}
                Column(Modifier.weight(1f)) {
                    Text(me ?: "Telegram account", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Signed in with Telegram", color = Muted, fontSize = 13.sp)
                }
            }
        }
        item { SettingsHeading("Music") }
        item {
            val summary = when {
                chosenFolders.isEmpty() && chosenChats.isEmpty() -> "All chats"
                else -> listOfNotNull(
                    chosenFolders.size.takeIf { it > 0 }?.let { if (it == 1) "1 folder" else "$it folders" },
                    chosenChats.size.takeIf { it > 0 }?.let { if (it == 1) "1 chat" else "$it chats" },
                ).joinToString(" and ")
            }
            SettingsAction("Music sources", "$summary • Choose where Relay finds songs") { nav.open(Screen.Sources) }
        }
        item { SettingsAction("Sound quality", "Equalizer, volume levelling, fades and quality tips") { nav.open(Screen.Sound) } }
        item { SettingsHeading("Sync across your phones") }
        item { SyncSettings() }
        item { SettingsHeading("Downloads and storage") }
        item { StorageSettings() }
        item { SettingsHeading("Background playback") }
        item { BackgroundPlaybackSettings() }
        item { SettingsHeading("Playback") }
        item { SwitchRow("Autoplay", "Keep playing similar songs when your queue ends", ui.autoplay, Playback::toggleAutoplay) }
        item {
            val stopOnSwipe by PlaybackPrefs.stopOnSwipeFlow.collectAsState()
            SwitchRow(
                "Stop music when Relay is swiped away",
                "Off: music keeps playing after you close Relay from recent apps. Paused music always clears.",
                stopOnSwipe,
            ) { PlaybackPrefs.setStopOnSwipe(context, !stopOnSwipe) }
        }
        item { SwitchRow("Lyrics", "Show synced lyrics from LRCLIB. Sends the song's title and artist to lrclib.net.", lyricsOn, Lyrics::toggle) }
        item {
            val detailsOn by SongDetails.enabled.collectAsState()
            SwitchRow("Song details", "Album, release date, genre and artwork in Now Playing, from Apple's iTunes search. Sends the song's title and artist.", detailsOn, SongDetails::toggle)
        }
        item { SettingsHeading("Privacy") }
        item {
            SettingsAction("Clear listening history", "Resets recommendations, Jump back in, recents and listening stats. Playlists and likes stay.") { confirmClear = !confirmClear }
        }
        if (confirmClear) {
            item {
                Confirm("Clear your listening history on this phone?", "Clear") {
                    History.clear()
                    com.dote.relay.player.ListeningSignals.clear()
                    com.dote.relay.player.ListeningStats.clear(context)
                    Recents.clear()
                    confirmClear = false
                    nav.notify("Listening history cleared")
                }
            }
        }
        item { SettingsAction("Sign out", "Songs cached by Relay are removed") { confirmSignOut = !confirmSignOut } }
        if (confirmSignOut) {
            item {
                Confirm("Sign out of Telegram on this phone?", "Sign out") {
                    Playback.stopForSignOut()
                    History.clear()
                    com.dote.relay.player.ListeningSignals.clear()
                    com.dote.relay.player.ListeningStats.clear(context)
                    Recents.clear()
                    Telegram.logOut()
                }
            }
        }
        item { Text("Relay ${BuildConfig.VERSION_NAME}", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp)) }
    }
}

@Composable
private fun SyncSettings() {
    val scope = rememberCoroutineScope()
    val on by Sync.enabled.collectAsState()
    val last by Sync.lastSync.collectAsState()
    val status by Sync.status.collectAsState()
    Column {
        SwitchRow(
            "Sync with Telegram",
            "Playlists, likes, followed artists and play counts are saved in your Saved Messages, so any phone signed in to this account shows the same library.",
            on,
        ) { Sync.setEnabled(!on) }
        if (on) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    status ?: if (last == 0L) "Not synced yet" else "Last synced ${android.text.format.DateUtils.getRelativeTimeSpanString(last)}",
                    color = if (status?.startsWith("Couldn't") == true) Color(0xFFFFB74D) else Muted,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { scope.launch { Sync.syncNow() } }) { Text("Sync now", color = Accent) }
            }
        }
    }
}

@Composable
private fun StorageSettings() {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val songs by Downloads.songs.collectAsState()
    val mobile by Downloads.mobileData.collectAsState()
    var cache by remember { mutableStateOf<Long?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { cache = runCatching { Library.cacheBytes() }.getOrNull() }
    Column {
        SettingsAction("Downloaded songs", "${songCount(songs.size)} • ${formatBytes(Downloads.bytesUsed())}") { nav.open(Screen.Downloads) }
        SwitchRow("Download using mobile data", "When off, downloads wait for Wi-Fi", mobile) { Downloads.setMobileData(!mobile) }
        SettingsAction("Clear streaming cache", "Songs kept from streaming: ${cache?.let(::formatBytes) ?: "…"}. Downloads are not affected.") {
            scope.launch {
                runCatching { Library.clearCache() }
                cache = runCatching { Library.cacheBytes() }.getOrNull()
                nav.notify("Streaming cache cleared")
            }
        }
        if (songs.isNotEmpty()) {
            SettingsAction("Remove all downloads", "Frees ${formatBytes(Downloads.bytesUsed())}") { confirmRemove = !confirmRemove }
            if (confirmRemove) {
                Confirm("Remove every downloaded song from this phone?", "Remove") {
                    Downloads.removeAll()
                    confirmRemove = false
                    nav.notify("Downloads removed")
                }
            }
        }
    }
}

@Composable
fun SettingsHeading(text: String) {
    Text(text, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 6.dp))
}

@Composable
fun SettingsAction(title: String, body: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(title, color = Color.White, fontSize = 15.sp)
        Text(body, color = Muted, fontSize = 13.sp)
    }
}

@Composable
private fun Confirm(question: String, action: String, onConfirm: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).background(Raised, RoundedCornerShape(8.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(question, color = Color.White, fontSize = 14.sp)
        Button(onClick = onConfirm) { Text(action) }
    }
}

// ---- Liked Songs ----

@Composable
fun LikedScreen() {
    val ids by Likes.ids.collectAsState()
    val player by Playback.ui.collectAsState()
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { Recents.record(Recents.LIKED, "liked", "Liked Songs") }
    LaunchedEffect(ids) {
        runCatching { Library.liked() }
            .onSuccess { songs = it }
            .onFailure { failed = it.message }
    }
    val list = songs.orEmpty()
    Refreshable({ songs = Library.liked() }) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ListHeader("Liked Songs", songCount(list.size), list, { m -> LikedCover(m) }, tint = Color(0xFF4A2BD8).copy(alpha = 0.6f)) {
                OfflineToggle(Downloads.LIKED, list)
                SmartShuffleButton(SmartShuffle.LIKED, list)
            }
        }
        smartSongRows(SmartShuffle.LIKED, list, player)
        when {
            failed != null -> item { Message("Liked songs could not load", failed.orEmpty()) }
            songs == null -> item { Spinner() }
            list.isEmpty() -> item { Message("Songs you like will appear here", "Save songs by tapping ⊕ or the heart.") }
        }
    }
    }
}

/**
 * Smart Shuffle on a playlist header, shown once the list has enough songs. Off, it starts the
 * list in Smart Shuffle; on, it turns Smart Shuffle off, and Refresh swaps the recommendations.
 */
@Composable
private fun SmartShuffleButton(listId: String, songs: List<Song>) {
    val nav = LocalNav.current
    val from = LocalSource.current ?: return
    val ui by Playback.ui.collectAsState()
    if (!SmartShuffle.eligible(listId, songs.size)) return
    val on = Playback.smartOn(ui, listId)
    IconButton(onClick = {
        if (on) {
            Playback.toggleShuffle()
            nav.notify("Smart Shuffle off")
        } else {
            Playback.smartShufflePlay(songs, from)
            nav.notify("Smart Shuffle on. Songs marked ✨ are recommendations")
        }
    }) {
        ShuffleGlyph(true, if (on) Accent else Muted, 26, if (on) "Smart Shuffle on. Tap to turn off" else "Smart Shuffle")
    }
    if (on) TextButton(onClick = { Playback.refreshSmart(); nav.notify("New recommendations") }) { Text("Refresh", color = Color.White) }
}

/**
 * A playlist's songs. While Smart Shuffle plays this list, its recommendations show among them
 * (one after every three songs, marked ✨), as Spotify does.
 */
private fun androidx.compose.foundation.lazy.LazyListScope.smartSongRows(listId: String, list: List<Song>, player: com.dote.relay.player.PlayerUi, playlistId: String? = null) {
    val recs = if (Playback.smartOn(player, listId)) Playback.smartRecommendations() else emptyList()
    if (recs.isEmpty()) {
        items(list, key = { it.id }) { SongRow(it, list, player.songId, playlistId = playlistId) }
        return
    }
    val picks = recs.map { it.id }.toSet()
    val rows = SmartShuffle.interleave(emptyList(), list, recs)
    items(rows, key = { (if (it.id in picks) "r:" else "") + it.id }) { song ->
        if (song.id in picks) SmartRow(song, player.songId) else SongRow(song, list, player.songId, playlistId = playlistId)
    }
}

/** A song Smart Shuffle recommends for this playlist: tap to hear it, ⊕ to keep it, ⊖ to never see it here again. */
@Composable
private fun SmartRow(song: Song, currentId: String?) {
    val nav = LocalNav.current
    val playing = currentId == song.id
    Row(
        Modifier.fillMaxWidth().clickable { Playback.jumpTo(song) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SongCover(song, Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Glyph(Icons.Sparkle, "Recommended", Accent, Modifier.size(13.dp))
                Text(song.title, color = if (playing) Accent else Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("Recommended • ${song.artist}", color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { Playback.keepRecommendation(song)?.let { nav.notify("Added to $it") } }) {
            Glyph(Icons.AddCircle, "Add ${song.title} to this playlist", Muted, Modifier.size(24.dp))
        }
        IconButton(onClick = { Playback.hideRecommendation(song); nav.notify("Won't recommend this song for this playlist") }) {
            Glyph(Icons.Remove, "Don't recommend ${song.title} in this playlist", Muted, Modifier.size(24.dp))
        }
    }
}

/**
 * The download switch on a playlist header. On keeps every song offline, including ones added
 * later; off removes the downloads that no other offline list still needs.
 */
@Composable
private fun OfflineToggle(listId: String, songs: List<Song>) {
    val nav = LocalNav.current
    val offline by Downloads.playlists.collectAsState()
    val states by Downloads.states.collectAsState()
    val on = listId in offline
    val done = songs.count { states[History.key(it)] == DownloadState.Done }
    IconButton(onClick = {
        if (on) {
            Downloads.stopOffline(listId, songs, Downloads.wantedKeys() - songs.map(History::key).toSet())
            nav.notify("Removed from downloads")
        } else {
            Downloads.keepOffline(listId, songs)
            nav.notify("Downloading ${songs.size} songs for offline")
        }
    }) {
        if (on && done < songs.size && songs.isNotEmpty()) {
            Box(contentAlignment = Alignment.Center) {
                androidx.compose.material3.CircularProgressIndicator(progress = { done.toFloat() / songs.size }, modifier = Modifier.size(26.dp), color = Accent, strokeWidth = 2.5.dp, trackColor = Hover)
                Glyph(Icons.Download, null, Accent, Modifier.size(16.dp))
            }
        } else {
            Glyph(if (on) Icons.Downloaded else Icons.Download, if (on) "Downloaded. Tap to remove" else "Download playlist", if (on) Accent else Muted, Modifier.size(28.dp))
        }
    }
}

// ---- Downloaded songs ----

@Composable
fun DownloadsScreen() {
    val songs by Downloads.songs.collectAsState()
    val player by Playback.ui.collectAsState()
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ListHeader("Downloaded", "${songCount(songs.size)} • ${formatBytes(Downloads.bytesUsed())} • plays without internet", songs, { m ->
                Box(m.background(Brush.linearGradient(listOf(Color(0xFF0D7A3E), Color(0xFF1ED760)))), contentAlignment = Alignment.Center) {
                    Glyph(Icons.Downloaded, null, Color.White, Modifier.size(64.dp))
                }
            })
        }
        items(songs, key = { it.id }) { SongRow(it, songs, player.songId) }
        if (songs.isEmpty()) item { Message("No downloads yet", "Tap the download arrow on a playlist, or choose Download in a song's menu.") }
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    else -> "%.0f KB".format(bytes / 1024.0)
}

// ---- Playlists ----

@Composable
fun PlaylistScreen(id: String) {
    val nav = LocalNav.current
    val playlists by Playlists.all.collectAsState()
    val all by Library.all.collectAsState()
    val player by Playback.ui.collectAsState()
    val me = rememberDisplayName()
    val playlist = playlists.firstOrNull { it.id == id }
    val context = LocalContext.current
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var reshuffle by remember { mutableIntStateOf(0) }
    var suggestions by remember { mutableStateOf<List<Song>>(emptyList()) }

    if (playlist == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            IconButton(onClick = nav.back) { Glyph(Icons.Back, "Back") }
            Message("Playlist not found", "It may have been deleted.")
        }
        return
    }
    LaunchedEffect(id) { Recents.record(Recents.PLAYLIST, id, playlist.name) }
    LaunchedEffect(playlist.songs) {
        songs = runCatching { Library.songsByKeys(playlist.songs) }.getOrDefault(emptyList())
    }
    val list = songs.orEmpty()
    LaunchedEffect(list, all, reshuffle) {
        delay(300)
        suggestions = withContext(Dispatchers.Default) { Music.similarTo(list, all, 10) }
    }

    Refreshable({ songs = Library.songsByKeys(playlist.songs); reshuffle++ }) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ListHeader(playlist.name, "${me ?: "You"} • ${songCount(playlist.songs.size)}", list, { m -> PlaylistCover(playlist, m) }) {
                OutlinedButton(onClick = { nav.open(Screen.AddSongs(id)) }) { Glyph(Icons.Plus, null, Color.White, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text("Add songs", color = Color.White) }
                OfflineToggle(id, list)
                SmartShuffleButton(id, list)
                Box {
                    IconButton(onClick = { menuOpen = true }) { Glyph(Icons.More, "Playlist options", Muted) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; renaming = true })
                        DropdownMenuItem(text = { Text("Add to queue") }, onClick = { menuOpen = false; list.forEach(Playback::addToQueue) })
                        DropdownMenuItem(text = { Text("Share as file") }, onClick = { menuOpen = false; Share.playlist(context, playlist.name, list) })
                        DropdownMenuItem(text = { Text("Delete playlist") }, onClick = { menuOpen = false; confirmDelete = true })
                    }
                }
            }
        }
        if (confirmDelete) {
            item {
                Confirm("Delete \"${playlist.name}\"? This cannot be undone.", "Delete") {
                    Playlists.delete(id)
                    Recents.forget(Recents.PLAYLIST, id)
                    nav.back()
                    nav.notify("Playlist deleted")
                }
            }
        }
        smartSongRows(id, list, player, playlistId = id)
        when {
            songs == null -> item { Spinner() }
            list.isEmpty() -> item {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Let's start building your playlist", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Button(onClick = { nav.open(Screen.AddSongs(id)) }) { Text("Add to this playlist") }
                }
            }
        }
        if (suggestions.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 24.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Title("Recommended songs")
                        Text(if (list.isEmpty()) "From your chats" else "Based on what's in this playlist", color = Muted, fontSize = 13.sp)
                    }
                    TextButton(onClick = { reshuffle++ }) { Text("Refresh", color = Color.White) }
                }
            }
            items(suggestions, key = { "s:" + it.id }) { song ->
                SongRow(song, suggestions, player.songId, trailing = {
                    IconButton(onClick = { Playlists.add(id, listOf(song)) }) { Glyph(Icons.AddCircle, "Add ${song.title}", Muted, Modifier.size(24.dp)) }
                })
            }
        }
    }
    }
    if (renaming) {
        NameDialog("Rename playlist", playlist.name, "Save", onDismiss = { renaming = false }) { name ->
            Playlists.rename(id, name)
            renaming = false
        }
    }
}

private enum class AddSource(val label: String) { Suggested("Suggested"), Recent("Recently played"), Liked("Liked Songs"), All("All songs") }

/**
 * Finds songs for a playlist. Unlike a short list of recent plays, it reaches every song in the
 * listener's chats: suggestions, history, likes, the whole index, and a live search.
 */
@Composable
fun AddSongsScreen(playlistId: String) {
    val nav = LocalNav.current
    val playlists by Playlists.all.collectAsState()
    val all by Library.all.collectAsState()
    val history by History.recent.collectAsState()
    val playlist = playlists.firstOrNull { it.id == playlistId } ?: return
    var query by remember { mutableStateOf("") }
    var source by remember { mutableStateOf(AddSource.Suggested) }
    var shown by remember { mutableStateOf<List<Song>?>(null) }
    var searched by remember { mutableStateOf<List<Song>>(emptyList()) }

    LaunchedEffect(Unit) { Library.startIndexing() }
    LaunchedEffect(query) {
        if (query.isBlank()) { searched = emptyList(); return@LaunchedEffect }
        delay(400)
        searched = runCatching { Library.search(query.trim()) }.getOrDefault(emptyList())
    }
    LaunchedEffect(source, all, history, query, searched) {
        val q = query.trim()
        shown = if (q.isNotBlank()) {
            withContext(Dispatchers.Default) {
                (all.filter { it.title.contains(q, true) || it.artist.contains(q, true) } + searched).distinct().take(200)
            }
        } else when (source) {
            AddSource.Suggested -> withContext(Dispatchers.Default) {
                val inList = playlist.songs.mapNotNull(Library::cached)
                Music.similarTo(inList, all, 40)
            }
            AddSource.Recent -> runCatching { Library.songsByKeys(history) }.getOrDefault(emptyList())
            AddSource.Liked -> runCatching { Library.liked() }.getOrDefault(emptyList())
            AddSource.All -> all
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = nav.back) { Glyph(Icons.Back, "Back") }
            Column(Modifier.weight(1f)) {
                Text("Add to playlist", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(playlist.name, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = nav.back) { Text("Done", color = Accent) }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search every song in your chats") },
            leadingIcon = { Glyph(Icons.Search, null, Muted) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (query.isBlank()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AddSource.entries) { s -> Chip(s.label, s == source) { source = s } }
            }
        } else Spacer(Modifier.height(10.dp))
        val list = shown
        when {
            list == null -> Spinner()
            list.isEmpty() -> Message(
                if (query.isBlank()) "Nothing here yet" else "No songs match \"$query\"",
                if (query.isBlank()) "Try another tab, or search for a song." else "Try a different word from the title or artist.",
            )
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.id }) { song ->
                    val added = History.key(song) in playlist.songs
                    SongRow(song, list, null, trailing = {
                        IconButton(onClick = { Playlists.toggle(playlistId, song) }) {
                            Glyph(if (added) Icons.Check else Icons.AddCircle, if (added) "Remove ${song.title}" else "Add ${song.title}", if (added) Accent else Muted, Modifier.size(26.dp))
                        }
                    })
                }
            }
        }
    }
}

// ---- Mixes ----

@Composable
fun MixScreen(id: String) {
    val nav = LocalNav.current
    val mixes by Music.mixes.collectAsState()
    val discover by Music.discover.collectAsState()
    val player by Playback.ui.collectAsState()
    val me = rememberDisplayName()
    val mix = if (id == Music.DISCOVER) discover else mixes.firstOrNull { it.id == id }
    if (mix == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            IconButton(onClick = nav.back) { Glyph(Icons.Back, "Back") }
            Message("This mix is being rebuilt", "Mixes refresh as Relay finds more music. Go back and open it again in a moment.")
        }
        return
    }
    LaunchedEffect(id) { Recents.record(Recents.MIX, id, mix.title) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ListHeader(mix.title, "${mix.description}\nMade for ${me ?: "you"} • ${songCount(mix.songs.size)}", mix.songs, { m -> MixCover(mix, m) }) {
                IconButton(onClick = { val p = Playlists.create(mix.title, mix.songs); nav.notify("Saved as ${p.name}") }) {
                    Glyph(Icons.AddCircle, "Save as playlist", Muted, Modifier.size(28.dp))
                }
            }
        }
        items(mix.songs, key = { it.id }) { SongRow(it, mix.songs, player.songId) }
    }
}

// ---- Artists ----

@Composable
fun ArtistScreen(artistKey: String, name: String) {
    val all by Library.all.collectAsState()
    val plays by History.songPlays.collectAsState()
    val follows by Follows.artists.collectAsState()
    val player by Playback.ui.collectAsState()
    var fetching by remember { mutableStateOf(true) }
    var showAll by remember { mutableStateOf(false) }
    var related by remember { mutableStateOf<List<Artist>>(emptyList()) }

    LaunchedEffect(artistKey) {
        Recents.record(Recents.ARTIST, artistKey, name)
        runCatching { Library.artistSongs(artistKey, name) }
        fetching = false
    }
    LaunchedEffect(all) {
        delay(300)
        related = withContext(Dispatchers.Default) { Music.related(artistKey, all) }
    }
    val artist = remember(all) {
        Music.songsBy(artistKey, all).takeIf { it.isNotEmpty() }?.let { Artist(artistKey, name, it.sortedByDescending { s -> s.date }) }
    }
    // Most played first, like Spotify's "Popular"; unplayed songs follow, newest first.
    val popular = remember(artist, plays) {
        artist?.songs.orEmpty().sortedWith(compareByDescending<Song> { plays[History.key(it)] ?: 0 }.thenByDescending { it.date })
    }
    val shown = if (showAll) popular else popular.take(10)
    val following = artistKey in follows

    Refreshable({ Library.artistSongs(artistKey, name) }) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ListHeader(
                artist?.name ?: name,
                songCount(popular.size) + " in your chats",
                popular,
                { m -> if (artist != null) ArtistCover(artist, m) else Box(m.background(artBrush(artistKey))) },
                round = true,
            ) {
                OutlinedButton(onClick = { Follows.toggle(artistKey, artist?.name ?: name) }) {
                    Text(if (following) "Following" else "Follow", color = Color.White)
                }
                IconButton(onClick = {
                    val seed = popular.firstOrNull() ?: return@IconButton
                    Playback.play(listOf(seed) + Music.radio(seed, all, setOf(seed.id), 30), from = PlaySource("Radio", "${artist?.name ?: name} Radio"))
                }) { Glyph(Icons.Queue, "Play artist radio", Muted) }
            }
        }
        if (popular.isNotEmpty()) item { Title("Popular", Modifier.padding(start = 16.dp, top = 8.dp, bottom = 6.dp)) }
        items(shown, key = { it.id }) { SongRow(it, popular, player.songId) }
        if (popular.size > 10) {
            item {
                TextButton(onClick = { showAll = !showAll }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(if (showAll) "Show less" else "See all ${popular.size}", color = Muted)
                }
            }
        }
        when {
            fetching -> item { Spinner() }
            popular.isEmpty() -> item { Message("No songs found", "None of your chats have songs tagged with this artist.") }
        }
        if (related.isNotEmpty()) {
            item { SectionTitle("Fans also like") }
            item { ArtistShelf(related) }
        }
    }
    }
}

private enum class ArtistSort(val label: String) { Name("A–Z"), Songs("Most songs"), Played("Most played") }

@Composable
fun ArtistsScreen() {
    val nav = LocalNav.current
    val all by Library.all.collectAsState()
    val plays by History.artistPlays.collectAsState()
    val loading by Library.indexing.collectAsState()
    var sort by remember { mutableStateOf(ArtistSort.Name) }
    var artists by remember { mutableStateOf<List<Artist>>(emptyList()) }

    LaunchedEffect(Unit) { Library.startIndexing() }
    LaunchedEffect(all) {
        delay(300)
        artists = withContext(Dispatchers.Default) { Music.artists(all) }
    }
    val sorted = remember(artists, sort, plays) {
        when (sort) {
            ArtistSort.Name -> artists.sortedBy { it.name.lowercase() }
            ArtistSort.Songs -> artists.sortedByDescending { it.songs.size }
            ArtistSort.Played -> artists.sortedWith(compareByDescending<Artist> { plays[it.key] ?: 0 }.thenByDescending { it.songs.size })
        }
    }
    fun letterOf(a: Artist?) = a?.name?.firstOrNull()?.uppercaseChar()?.let { if (it.isLetter()) it else '#' }

    Refreshable({ Library.reload() }) {
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding()) {
        item {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = nav.back) { Glyph(Icons.Back, "Back") }
                Title("Artists")
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ArtistSort.entries.forEach { option -> Chip(option.label, option == sort) { sort = option } }
            }
        }
        sorted.forEachIndexed { index, artist ->
            val letter = letterOf(artist)
            if (sort == ArtistSort.Name && letter != letterOf(sorted.getOrNull(index - 1))) {
                item(key = "letter-$letter") {
                    Text(letter.toString(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 2.dp))
                }
            }
            item(key = artist.key) {
                val played = plays[artist.key] ?: 0
                LibraryRow(artist.name, songCount(artist.songs.size) + if (played > 0) " • played $played×" else "", { m -> ArtistCover(artist, m) }, round = true) {
                    nav.open(Screen.Artist(artist.key, artist.name))
                }
            }
        }
        when {
            loading && sorted.isEmpty() -> item { Spinner() }
            loading -> item { Text("Finding more artists…", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp)) }
            sorted.isEmpty() -> item { Message("No artists yet", "Songs need an artist in their tags or a file name like \"Artist - Title.mp3\".") }
        }
    }
    }
}

// ---- A Telegram chat ----

@Composable
fun ChatScreen(chatId: Long, title: String) {
    val songs = remember { mutableStateListOf<Song>() }
    var cursor by remember { mutableStateOf(ChatCursor()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val player by Playback.ui.collectAsState()

    LaunchedEffect(chatId) { Recents.record(Recents.CHAT, chatId.toString(), title) }

    fun load() {
        if (loading || cursor.done) return
        loading = true
        failed = null
        scope.launch {
            runCatching { Library.chatPage(chatId, cursor) }
                .onSuccess { page ->
                    val have = songs.toHashSet()
                    songs.addAll(page.songs.filterNot { it in have })
                    cursor = page.cursor
                }
                .onFailure { failed = it.message }
            loading = false
        }
    }

    val nearEnd by remember {
        derivedStateOf {
            val last = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= state.layoutInfo.totalItemsCount - 5
        }
    }
    LaunchedEffect(nearEnd, cursor, failed) {
        if (nearEnd && failed == null) load()
    }

    // Starting over from the newest message picks up anything posted since.
    Refreshable({ songs.clear(); failed = null; cursor = ChatCursor() }) {
    LazyColumn(Modifier.fillMaxSize(), state = state) {
        item {
            ListHeader(title, if (cursor.done) songCount(songs.size) else "${songs.size}+ songs", songs.toList(), { m -> Cover(chatId.toString(), null, null, m) })
        }
        items(songs, key = { it.id }) { SongRow(it, songs.toList(), player.songId) }
        when {
            loading -> item { Spinner() }
            failed != null -> item { Message("Songs could not load", failed.orEmpty(), "Try again") { failed = null } }
            cursor.done && songs.isEmpty() -> item { Message("No audio here", "This chat has no audio files, or its owner has restricted saving.") }
        }
    }
    }
}

// ---- Sheets and dialogs ----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongMenu(song: Song, playlistId: String?, onDismiss: () -> Unit) {
    val nav = LocalNav.current
    val liked by Likes.ids.collectAsState()
    val isLiked = Likes.isLiked(liked, song)
    fun act(block: () -> Unit) { onDismiss(); block() }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Raised) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SongCover(song, Modifier.size(52.dp).clip(RoundedCornerShape(4.dp)))
                Column(Modifier.weight(1f)) {
                    Text(song.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            MenuLine(if (isLiked) Icons.HeartFilled else Icons.Heart, if (isLiked) "Remove from Liked Songs" else "Add to Liked Songs", if (isLiked) Accent else Muted) { act { Likes.toggle(song) } }
            MenuLine(Icons.AddCircle, "Add to playlist") { act { nav.addToPlaylist(listOf(song)) } }
            val states by Downloads.states.collectAsState()
            when (states[History.key(song)]) {
                DownloadState.Done -> MenuLine(Icons.Downloaded, "Remove download", Accent) { act { Downloads.remove(listOf(song)); nav.notify("Download removed") } }
                is DownloadState.Running, DownloadState.Queued -> MenuLine(Icons.Download, "Downloading…") { act { } }
                else -> MenuLine(Icons.Download, "Download") { act { Downloads.download(listOf(song)); nav.notify("Downloading for offline") } }
            }
            if (playlistId != null) MenuLine(Icons.Remove, "Remove from this playlist") { act { Playlists.remove(playlistId, song) } }
            MenuLine(Icons.Next, "Play next") { act { Playback.playNext(song); nav.notify("Playing next") } }
            MenuLine(Icons.Queue, "Add to queue") { act { Playback.addToQueue(song); nav.notify("Added to queue") } }
            MenuLine(Icons.Shuffle, "Go to song radio") {
                act { Playback.play(listOf(song) + Music.radio(song, Library.all.value, setOf(song.id), 30), from = PlaySource("Radio", "${song.title} Radio")) }
            }
            Music.artistNames(song).forEach { name ->
                MenuLine(Icons.Person, "Go to $name") { act { nav.open(Screen.Artist(Music.artistKey(name), name)) } }
            }
        }
    }
}

@Composable
private fun MenuLine(icon: ImageVector, label: String, tint: Color = Muted, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Glyph(icon, null, tint, Modifier.size(24.dp))
        Text(label, color = Color.White, fontSize = 15.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(songs: List<Song>, onDismiss: () -> Unit) {
    val nav = LocalNav.current
    val playlists by Playlists.all.collectAsState()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Raised) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Add to playlist", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Done", color = Accent) }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Button(onClick = { onDismiss(); nav.newPlaylist(songs) }, modifier = Modifier.padding(8.dp)) { Text("New playlist") }
            }
            LazyColumn(Modifier.fillMaxWidth().height((playlists.size.coerceIn(1, 6) * 80).dp)) {
                items(playlists.sortedByDescending { it.updated }, key = { it.id }) { p ->
                    val has = songs.all { History.key(it) in p.songs }
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            if (songs.size == 1) Playlists.toggle(p.id, songs.first()) else Playlists.add(p.id, songs)
                        }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PlaylistCover(p, Modifier.size(56.dp).clip(RoundedCornerShape(4.dp)))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(songCount(p.songs.size), color = Muted, fontSize = 13.sp)
                        }
                        Glyph(if (has) Icons.Check else Icons.AddCircle, if (has) "In playlist" else "Add", if (has) Accent else Muted, Modifier.size(26.dp))
                    }
                }
                if (playlists.isEmpty()) item { Text("No playlists yet. Create your first one.", color = Muted, modifier = Modifier.padding(16.dp)) }
            }
        }
    }
}

@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Raised,
        title = { Text(title, color = Color.White) },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onDone(name) }) { Text(confirm, color = Accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Muted) } },
    )
}
