package com.dote.relay.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.dote.relay.data.Artist
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.dote.relay.profile.Profile
import com.dote.relay.cinema.AppMode
import com.dote.relay.cinema.CinemaShell
import com.dote.relay.cinema.ModeOrb
import com.dote.relay.cinema.MovieSourcesScreen
import androidx.compose.animation.Crossfade
import com.dote.relay.data.Auth
import com.dote.relay.data.DownloadState
import com.dote.relay.data.Downloads
import com.dote.relay.data.Groups
import com.dote.relay.data.Quality
import com.dote.relay.data.Share
import com.dote.relay.data.Sync
import com.dote.relay.data.Follows
import com.dote.relay.data.History
import com.dote.relay.data.Library
import com.dote.relay.data.Likes
import com.dote.relay.data.Mix
import com.dote.relay.data.Music
import com.dote.relay.data.Playlist
import com.dote.relay.data.Playlists
import com.dote.relay.data.Recents
import com.dote.relay.data.Song
import com.dote.relay.data.Telegram
import com.dote.relay.player.PlaySource
import com.dote.relay.player.Playback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Library : Screen
    data object Settings : Screen
    data object Sources : Screen
    data object Import : Screen
    data object Sound : Screen
    data object Profile : Screen
    data object EditProfile : Screen
    data object MovieSources : Screen
    data object Downloads : Screen
    data object Liked : Screen
    data object Artists : Screen
    data object Stats : Screen
    data class Artist(val key: String, val name: String) : Screen
    data class Chat(val id: Long, val title: String) : Screen
    data class Playlist(val id: String) : Screen
    data class AddSongs(val playlistId: String) : Screen
    data class Mix(val id: String) : Screen
    data class Group(val id: String) : Screen
}

/** What any screen can ask of the shell, so callbacks need not be threaded through every call. */
class Nav(
    val open: (Screen) -> Unit,
    val back: () -> Unit,
    /** Opens the song's action sheet. [playlistId] adds "Remove from this playlist". */
    val songMenu: (Song, String?) -> Unit,
    val addToPlaylist: (List<Song>) -> Unit,
    val newPlaylist: (List<Song>) -> Unit,
    val notify: (String) -> Unit,
)

val LocalNav = staticCompositionLocalOf<Nav> { error("Nav is set by Shell") }

/** The list a screen plays from, so the player can say "Playing from Playlist: Road trip". */
val LocalSource = staticCompositionLocalOf<PlaySource?> { null }

private fun sourceOf(screen: Screen): PlaySource? = when (screen) {
    // Your playlists and Liked Songs carry their id, which is what lets Smart Shuffle play them.
    Screen.Liked -> PlaySource("Playlist", "Liked Songs", com.dote.relay.player.SmartShuffle.LIKED)
    Screen.Downloads -> PlaySource("Playlist", "Downloaded")
    is Screen.Playlist -> PlaySource("Playlist", Playlists.get(screen.id)?.name ?: "Playlist", screen.id)
    is Screen.AddSongs -> PlaySource("Playlist", Playlists.get(screen.playlistId)?.name ?: "Playlist")
    is Screen.Mix -> PlaySource("Playlist", Music.mix(screen.id)?.title ?: "Mix")
    is Screen.Group -> PlaySource("Playlist", Groups.group(screen.id)?.title ?: "Mix")
    is Screen.Artist -> PlaySource("Artist", screen.name)
    is Screen.Chat -> PlaySource("Chat", screen.title)
    Screen.Search -> PlaySource("Search", "Your search")
    Screen.Home -> PlaySource("Home", "Made for you")
    else -> null
}

/**
 * Switching between Music and Movies: the new side grows out of the mode button in a circle until
 * it fills the screen, over the old one. Both stay composed during the reveal and each keeps its
 * state, so neither side reloads or jumps.
 */
@Composable
private fun ModeReveal(mode: AppMode.Mode, content: @Composable (AppMode.Mode) -> Unit) {
    var layers by remember { mutableStateOf(listOf(mode)) }
    val reveal = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(mode) {
        if (layers.last() == mode) return@LaunchedEffect
        reveal.snapTo(0f)
        layers = listOf(layers.last(), mode)
        // The new side is built and drawn hidden first, so its first heavy frame happens before
        // the circle starts growing rather than as a jump in the middle of it.
        repeat(3) { androidx.compose.runtime.withFrameNanos { } }
        reveal.animateTo(1f, tween(560, easing = FastOutSlowInEasing))
        layers = listOf(mode)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        layers.forEachIndexed { i, m ->
            androidx.compose.runtime.key(m) {
                val growing = layers.size > 1 && i == layers.lastIndex
                Box(
                    Modifier.fillMaxSize().then(
                        if (!growing) Modifier else Modifier.graphicsLayer {
                            val o = AppMode.origin ?: androidx.compose.ui.geometry.Offset(w / 2, h)
                            // Far enough to cover the farthest corner from where the finger was.
                            val far = listOf(o, androidx.compose.ui.geometry.Offset(w - o.x, o.y), androidx.compose.ui.geometry.Offset(o.x, h - o.y), androidx.compose.ui.geometry.Offset(w - o.x, h - o.y))
                                .maxOf { kotlin.math.hypot(it.x, it.y) }
                            val r = far * reveal.value
                            clip = true
                            shape = androidx.compose.foundation.shape.GenericShape { _, _ -> addOval(androidx.compose.ui.geometry.Rect(o, r)) }
                        },
                    ),
                ) { content(m) }
            }
        }
    }
}

@Composable
fun RelayRoot() {
    RelayTheme {
        val auth by Telegram.auth.collectAsState()
        val mode by AppMode.mode.collectAsState()
        var intro by remember { mutableStateOf(!IntroState.shown) }
        ProvideWindow {
        Box(Modifier.fillMaxSize()) {
            if (auth != Auth.Ready) SignIn(auth)
            // One app, two faces on the same Telegram account: the mode button reveals the other.
            else ModeReveal(mode) { m -> if (m == AppMode.Mode.Movies) CinemaShell() else Shell() }
            // The entry animation plays over the app, which loads underneath in the meantime.
            if (intro) Intro {
                IntroState.shown = true
                intro = false
            }
        }
        }
    }
}

/** Screens with shelves and tile grids use the full width; the rest are lists and text, kept readable. */
private fun fullWidth(screen: Screen) = screen == Screen.Home || screen == Screen.Search

@Composable
private fun Shell() {
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    var nowOpen by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<Pair<Song, String?>?>(null) }
    var picking by remember { mutableStateOf<List<Song>?>(null) }
    var naming by remember { mutableStateOf<List<Song>?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var connectOpen by remember { mutableStateOf(false) }
    var motion by remember { mutableStateOf(Motion.Switch) }
    val player by Playback.ui.collectAsState()
    val screen = stack.last()
    fun open(s: Screen) { motion = Motion.Push; stack.add(s) }
    fun root(s: Screen) { motion = Motion.Switch; stack.clear(); stack.add(s) }
    fun pop() { motion = Motion.Pop; stack.removeAt(stack.lastIndex) }

    val nav = remember {
        Nav(
            open = { s -> nowOpen = false; open(s) },
            back = { if (stack.size > 1) pop() },
            songMenu = { song, playlist -> menu = song to playlist },
            addToPlaylist = { songs -> picking = songs },
            newPlaylist = { songs -> naming = songs },
            notify = { notice = it },
        )
    }

    // Once signed in: keep offline playlists complete and bring the library in line with other phones.
    LaunchedEffect(Unit) {
        Downloads.watch()
        Sync.soon(2_000)
        // Find Relay on a TV on this Wi-Fi, so music can move there and this phone can be its remote.
        com.dote.relay.tv.TvLink.startPhone()
    }
    // App icon shortcuts and voice requests: a screen to open, Now Playing, or a message.
    val shortcut by AppActions.open.collectAsState()
    LaunchedEffect(shortcut) {
        AppActions.takeOpen()?.let { s -> nowOpen = false; if (s == Screen.Search) root(s) else { root(Screen.Home); open(s) } }
    }
    val outside by AppActions.showPlayer.collectAsState()
    LaunchedEffect(outside) { if (AppActions.takeShowPlayer()) nowOpen = true }
    val said by AppActions.message.collectAsState()
    LaunchedEffect(said) { said?.let { notice = it } }
    // A playlist file opened from another app goes straight to the importer.
    val incoming by Share.incoming.collectAsState()
    LaunchedEffect(incoming) {
        if (incoming != null && screen != Screen.Import) open(Screen.Import)
    }

    BackHandler(enabled = nowOpen || stack.size > 1 || screen != Screen.Home) {
        when {
            nowOpen -> nowOpen = false
            stack.size > 1 -> pop()
            else -> root(Screen.Home)
        }
    }

    CompositionLocalProvider(LocalNav provides nav) {
        val window = LocalWindow.current
        Box(Modifier.fillMaxSize().background(Ground)) {
            // On tablets and phones on their side the tabs become a rail down the left, so songs get the height.
            Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            if (window.sideTabs) SideTabs(screen, onSelect = { root(it) }, onCreate = { naming = emptyList() })
            Column(Modifier.weight(1f).fillMaxHeight()) {
                // Opening slides the new screen in from the right, going back slides it away,
                // and switching tabs cross-fades.
                AnimatedContent(
                    targetState = screen,
                    modifier = Modifier.weight(1f).fillMaxWidth().background(Panel),
                    transitionSpec = {
                        when (motion) {
                            Motion.Push -> (slideInHorizontally(tween(300)) { it / 3 } + fadeIn(tween(300))) togetherWith
                                (slideOutHorizontally(tween(300)) { -it / 6 } + fadeOut(tween(200)))
                            Motion.Pop -> (slideInHorizontally(tween(300)) { -it / 6 } + fadeIn(tween(300))) togetherWith
                                (slideOutHorizontally(tween(300)) { it / 3 } + fadeOut(tween(200)))
                            Motion.Switch -> fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(160))
                        }
                    },
                    label = "screen",
                ) { screen ->
                    CompositionLocalProvider(LocalSource provides sourceOf(screen)) {
                    // Lists and text stay a comfortable width on tablets, centred.
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Box(if (fullWidth(screen)) Modifier.fillMaxSize() else Modifier.fillMaxHeight().widthIn(max = window.readable).fillMaxWidth()) {
                    when (val s = screen) {
                        Screen.Home -> HomeScreen()
                        Screen.Search -> SearchScreen()
                        Screen.Library -> LibraryScreen()
                        Screen.Settings -> SettingsScreen()
                        Screen.Sources -> SourcesScreen()
                        Screen.Import -> ImportScreen()
                        Screen.Sound -> SoundScreen()
                        Screen.Profile -> ProfileScreen()
                        Screen.EditProfile -> EditProfileScreen()
                        Screen.MovieSources -> MovieSourcesScreen()
                        Screen.Downloads -> DownloadsScreen()
                        Screen.Liked -> LikedScreen()
                        Screen.Artists -> ArtistsScreen()
                        Screen.Stats -> StatsScreen()
                        is Screen.Artist -> androidx.compose.runtime.key(s.key) { ArtistScreen(s.key, s.name) }
                        is Screen.Chat -> androidx.compose.runtime.key(s.id) { ChatScreen(s.id, s.title) }
                        is Screen.Playlist -> androidx.compose.runtime.key(s.id) { PlaylistScreen(s.id) }
                        is Screen.AddSongs -> androidx.compose.runtime.key(s.playlistId) { AddSongsScreen(s.playlistId) }
                        is Screen.Mix -> androidx.compose.runtime.key(s.id) { MixScreen(s.id) }
                        is Screen.Group -> androidx.compose.runtime.key(s.id) { GroupScreen(s.id) }
                    }
                    }
                    }
                    }
                }
                // While Relay on the TV has the music, this phone is its remote.
                val tvRemote by com.dote.relay.tv.TvLink.remote.collectAsState()
                AnimatedVisibility(
                    visible = tvRemote != null,
                    enter = slideInVertically(spring(dampingRatio = 0.8f)) { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    tvRemote?.let { com.dote.relay.tv.TvRemoteCard(it) }
                }
                AnimatedVisibility(
                    visible = player.songId != null && tvRemote == null,
                    enter = slideInVertically(spring(dampingRatio = 0.8f)) { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    MiniPlayer(onOpen = { nowOpen = true }, onDevice = { connectOpen = true })
                }
                if (!window.sideTabs) Tabs(screen, onSelect = { root(it) }, onCreate = { naming = emptyList() })
                else Spacer(Modifier.navigationBarsPadding())
            }
            }
            AnimatedVisibility(
                visible = nowOpen,
                enter = slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(250)),
                exit = slideOutVertically(tween(320, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(250, delayMillis = 70)),
            ) {
                NowPlaying(onClose = { nowOpen = false }, onDevice = { connectOpen = true })
            }
            val message = player.error ?: notice
            AnimatedVisibility(
                visible = message != null,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 130.dp),
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = fadeOut(),
            ) {
                // Keep the last text while fading out, so the banner doesn't empty first.
                var shown by remember { mutableStateOf("") }
                if (message != null) shown = message
                Banner(shown, Modifier) {
                    if (player.error != null) Playback.clearError() else notice = null
                }
            }
        }
        if (connectOpen) ConnectSheet(onDismiss = { connectOpen = false })
        menu?.let { (song, playlist) -> SongMenu(song, playlist, onDismiss = { menu = null }) }
        picking?.let { songs -> AddToPlaylistSheet(songs, onDismiss = { picking = null }) }
        naming?.let { songs ->
            NameDialog(
                title = "Give your playlist a name",
                initial = "My playlist #${Playlists.all.value.size + 1}",
                confirm = "Create",
                onDismiss = { naming = null },
            ) { name ->
                val created = Playlists.create(name, songs)
                naming = null
                if (songs.isEmpty()) open(Screen.Playlist(created.id)) else notice = "Added to ${created.name}"
            }
        }
    }
}

private enum class Motion { Push, Pop, Switch }

/**
 * Clickable that sinks slightly while pressed and springs back, so taps feel physical.
 * A composable function rather than `composed {}`, which is cheaper for every card that scrolls
 * into view; the scale is read only in the layer, so a press never recomposes the card.
 */
@Composable
fun Modifier.pressable(scaleDown: Float = 0.96f, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) scaleDown else 1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "press")
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .clickable(interactionSource = source, indication = LocalIndication.current, onClick = onClick)
}

@Composable
private fun Banner(message: String, modifier: Modifier, onDone: () -> Unit) {
    LaunchedEffect(message) {
        delay(4_000)
        onDone()
    }
    Text(
        message,
        color = Color.Black,
        fontSize = 14.sp,
        modifier = modifier
            .padding(horizontal = 16.dp)
            .background(Color.White, RoundedCornerShape(8.dp))
            .padding(12.dp),
    )
}

@Composable
private fun Tabs(screen: Screen, onSelect: (Screen) -> Unit, onCreate: () -> Unit) {
    val inLibrary = screen !is Screen.Search && screen != Screen.Home && screen != Screen.Settings && screen != Screen.Sources
    Row(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Panel, Ground)))
            .navigationBarsPadding()
            .height(58.dp),
    ) {
        Tab("Home", Icons.Home, screen == Screen.Home || screen == Screen.Settings || screen == Screen.Sources, Modifier.weight(1f)) { onSelect(Screen.Home) }
        Tab("Search", Icons.Search, screen == Screen.Search, Modifier.weight(1f)) { onSelect(Screen.Search) }
        Tab("Your Library", Icons.Library, inLibrary, Modifier.weight(1f)) { onSelect(Screen.Library) }
        Tab("Create", Icons.Plus, false, Modifier.weight(1f), onCreate)
        // The way to Movies: an ordinary tab, styled like its neighbours.
        ModeOrb(Modifier.weight(1f).fillMaxHeight(), Muted)
    }
}

/** The same tabs as a rail down the left side, for tablets and phones held sideways. */
@Composable
private fun SideTabs(screen: Screen, onSelect: (Screen) -> Unit, onCreate: () -> Unit) {
    val inLibrary = screen !is Screen.Search && screen != Screen.Home && screen != Screen.Settings && screen != Screen.Sources
    Column(
        Modifier
            .fillMaxHeight()
            .width(84.dp)
            .background(Ground)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        val tab = Modifier.fillMaxWidth().height(64.dp)
        Tab("Home", Icons.Home, screen == Screen.Home || screen == Screen.Settings || screen == Screen.Sources, tab) { onSelect(Screen.Home) }
        Tab("Search", Icons.Search, screen == Screen.Search, tab) { onSelect(Screen.Search) }
        Tab("Library", Icons.Library, inLibrary, tab) { onSelect(Screen.Library) }
        Tab("Create", Icons.Plus, false, tab, onCreate)
        ModeOrb(tab, Muted)
    }
}

@Composable
private fun Tab(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tint by animateColorAsState(if (selected) Color.White else Muted, label = "tab")
    val lift by animateFloatAsState(if (selected) 1.08f else 1f, spring(dampingRatio = 0.5f), label = "tabScale")
    Column(
        modifier.fillMaxHeight().pressable(0.9f, onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Glyph(icon, null, tint, Modifier.size(24.dp).graphicsLayer { scaleX = lift; scaleY = lift })
        Text(label, color = tint, fontSize = 11.sp)
    }
}

// ---- Shared pieces ----

@Composable
fun Title(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, modifier = modifier)
}

@Composable
fun SectionTitle(text: String, over: String? = null) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 12.dp)) {
        if (over != null) Text(over, color = Muted, fontSize = 13.sp)
        Title(text)
    }
}

@Composable
fun SongCover(song: Song, modifier: Modifier) =
    Cover(song.id, song.miniThumbnail, song.thumbnailFileId, modifier)

/** Four covers in a square, the way generated playlists look. One cover when there are fewer songs. */
@Composable
fun Mosaic(songs: List<Song>, seed: String, modifier: Modifier) {
    val four = songs.distinctBy { it.thumbnailFileId ?: it.id.hashCode() }.take(4)
    when {
        four.size >= 4 -> Column(modifier) {
            Row(Modifier.weight(1f)) {
                SongCover(four[0], Modifier.weight(1f).fillMaxHeight())
                SongCover(four[1], Modifier.weight(1f).fillMaxHeight())
            }
            Row(Modifier.weight(1f)) {
                SongCover(four[2], Modifier.weight(1f).fillMaxHeight())
                SongCover(four[3], Modifier.weight(1f).fillMaxHeight())
            }
        }
        four.isNotEmpty() -> SongCover(four[0], modifier)
        else -> Box(modifier.background(artBrush(seed)), contentAlignment = Alignment.Center) {
            Glyph(Icons.Library, null, Color.White.copy(alpha = 0.8f), Modifier.fillMaxSize(0.4f))
        }
    }
}

@Composable
fun PlaylistCover(playlist: Playlist, modifier: Modifier) {
    val songs = remember(playlist.songs) { playlist.songs.take(12).mapNotNull(Library::cached) }
    Mosaic(songs, playlist.id, modifier)
}

@Composable
fun LikedCover(modifier: Modifier) {
    Box(
        modifier.background(Brush.linearGradient(listOf(Color(0xFF4A2BD8), Color(0xFF8FC9C0)))),
        contentAlignment = Alignment.Center,
    ) { Glyph(Icons.HeartFilled, null, Color.White, Modifier.fillMaxSize(0.38f)) }
}

/** A Daily Mix cover: the lead artist's art with a coloured label and number along the bottom. */
@Composable
fun MixCover(mix: Mix, modifier: Modifier) {
    val label = listOf(Color(0xFF1ED760), Color(0xFFF7E04B), Color(0xFFFF6437), Color(0xFFFF8AC8), Color(0xFF9CF0E1), Color(0xFFB49BC8))[(mix.number - 1).mod(6)]
    BoxWithConstraints(modifier) {
        if (mix.cover != null) Cover(mix.cover.key, mix.cover.miniThumbnail, mix.cover.thumbnailFileId, Modifier.matchParentSize())
        else Mosaic(mix.songs, mix.id, Modifier.matchParentSize())
        // Small tiles have no room for the label; the title beside them already says which mix it is.
        if (mix.number > 0 && maxWidth >= 100.dp) {
            Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.Bottom) {
                Text("Daily Mix", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.background(label).padding(horizontal = 4.dp, vertical = 1.dp))
                Spacer(Modifier.weight(1f))
                Text(mix.number.toString().padStart(2, '0'), color = Color.Black, fontSize = 18.sp, fontWeight = FontWeight.Black, modifier = Modifier.background(label).padding(horizontal = 4.dp))
            }
        }
    }
}

@Composable
fun ArtistCover(artist: Artist, modifier: Modifier) =
    Cover(artist.key, artist.miniThumbnail, artist.thumbnailFileId, modifier.clip(CircleShape))

@Composable
fun Avatar(size: Int = 34, onClick: () -> Unit) {
    val name = rememberDisplayName()
    val photo by Profile.photo.collectAsState()
    // Decoded once per saved version, off the main thread.
    val image by produceState<ImageBitmap?>(null, photo) {
        value = photo?.first?.let { path -> withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull() } }
    }
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(artBrush(name ?: "me")).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val pic = image
        if (pic != null) {
            Image(pic, "Your profile", contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        } else {
            val initial = name?.firstOrNull()?.uppercase()
            if (initial != null) Text(initial, color = Color.Black, fontWeight = FontWeight.Bold, fontSize = (size / 2).sp)
            else Glyph(Icons.Person, "Your profile", Color.Black, Modifier.size((size / 2).dp))
        }
    }
}

/** The name Relay shows: the profile name if one is set, otherwise the Telegram first name. */
@Composable
fun rememberDisplayName(): String? {
    val custom by Profile.name.collectAsState()
    val telegram by Library.me.collectAsState()
    LaunchedEffect(Unit) { runCatching { Library.loadMe() } }
    return custom ?: telegram
}

@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val fill by animateColorAsState(if (selected) Accent else Hover, label = "chip")
    val ink by animateColorAsState(if (selected) Color.Black else Color.White, label = "chipText")
    Text(
        label,
        color = ink,
        fontSize = 14.sp,
        modifier = Modifier
            .pressable(0.92f, onClick)
            .clip(RoundedCornerShape(18.dp))
            .background(fill)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
fun LikeButton(song: Song) {
    // Only this song's answer is watched, so liking one song doesn't redraw every row.
    val liked = Likes.ids.collectAsState()
    val on by remember(song.id) { derivedStateOf { Likes.isLiked(liked.value, song) } }
    IconButton(onClick = { Likes.toggle(song) }) {
        Glyph(
            if (on) Icons.HeartFilled else Icons.Heart,
            if (on) "Remove from Liked Songs" else "Add to Liked Songs",
            if (on) Accent else Muted,
            Modifier.size(22.dp),
        )
    }
}

/** A small tag for lossless and high-bitrate files, and a dim one for low-bitrate copies. */
@Composable
fun QualityTag(song: Song) {
    val (text, ink, fill) = when (song.quality) {
        Quality.Lossless -> Triple("FLAC", Color.Black, Accent)
        Quality.High -> Triple(if (song.kbps >= 300) "320k" else "${song.kbps}k", Color.Black, Color.White.copy(alpha = 0.85f))
        Quality.Low -> Triple("${song.kbps}k", Muted, Hover)
        else -> return
    }
    Text(
        text,
        color = ink,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 10.sp,
        modifier = Modifier.clip(RoundedCornerShape(3.dp)).background(fill).padding(horizontal = 3.dp, vertical = 1.dp),
    )
}

/** A green arrow when the song is saved for offline, or a filling ring while it downloads. */
@Composable
fun DownloadMark(song: Song, size: Int = 14) {
    // Downloads report progress many times a second; each row watches only its own song.
    val states = Downloads.states.collectAsState()
    val key = remember(song.id) { History.key(song) }
    val state by remember(key) { derivedStateOf { states.value[key] } }
    when (val s = state) {
        DownloadState.Done -> Glyph(Icons.Downloaded, "Downloaded", Accent, Modifier.size(size.dp))
        is DownloadState.Running -> CircularProgressIndicator(progress = { s.progress }, modifier = Modifier.size(size.dp), color = Accent, strokeWidth = 2.dp, trackColor = Hover)
        DownloadState.Queued -> CircularProgressIndicator(modifier = Modifier.size(size.dp), color = Muted, strokeWidth = 2.dp)
        else -> Unit
    }
}

/** A song line. Tap plays [queue] from here; the dots or a long press open its actions. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(song: Song, queue: List<Song>, currentId: String?, playlistId: String? = null, trailing: (@Composable () -> Unit)? = null) {
    val nav = LocalNav.current
    val from = LocalSource.current
    val playing = currentId == song.id
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = { Playback.play(queue, song, from) }, onLongClick = { nav.songMenu(song, playlistId) })
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SongCover(song, Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (playing) {
                    val ui by Playback.ui.collectAsState()
                    PlayingBars(ui.isPlaying)
                }
                Text(song.title, color = if (playing) Accent else Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                DownloadMark(song)
                QualityTag(song)
                Text(song.artist, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing != null) trailing()
        else IconButton(onClick = { nav.songMenu(song, playlistId) }) { Glyph(Icons.More, "More options for ${song.title}", Muted, Modifier.size(20.dp)) }
    }
}

@Composable
fun PlayFab(onClick: () -> Unit) {
    Box(
        Modifier.size(56.dp).pressable(0.9f, onClick).clip(CircleShape).background(Accent),
        contentAlignment = Alignment.Center,
    ) { Glyph(Icons.Play, "Play", Color.Black, Modifier.size(28.dp)) }
}

@Composable
fun Message(title: String, body: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(body, color = Muted, fontSize = 15.sp, lineHeight = 21.sp)
        if (action != null && onAction != null) Button(onClick = onAction) { Text(action) }
    }
}

/** Pull down from the top to run [onRefresh]; the spinner stays until it finishes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Refreshable(onRefresh: suspend () -> Unit, content: @Composable () -> Unit) {
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            scope.launch {
                runCatching { onRefresh() }
                refreshing = false
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { content() }
}

@Composable
fun Spinner() = SongSkeletons(6)

/**
 * A soft highlight that sweeps across placeholder shapes while content loads, so a wait reads as
 * "almost there" rather than "stuck".
 */
fun Modifier.shimmer(shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(4.dp)): Modifier = composed {
    val t = rememberInfiniteTransition(label = "shimmer")
    val x = t.animateFloat(-400f, 1400f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "sweep")
    // Read only while drawing, so the sweep repaints without recomposing anything.
    clip(shape).drawBehind {
        drawRect(
            Brush.linearGradient(
                listOf(Hover, Color(0xFF3A3A3A), Hover),
                start = androidx.compose.ui.geometry.Offset(x.value, 0f),
                end = androidx.compose.ui.geometry.Offset(x.value + 400f, 200f),
            ),
        )
    }
}

/** Placeholder rows shaped like songs: cover, title and artist. */
@Composable
fun SongSkeletons(count: Int) {
    Column {
        repeat(count) { i ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(48.dp).shimmer())
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    // Varied widths look like real titles rather than a grid of bars.
                    Box(Modifier.height(12.dp).fillMaxWidth(listOf(0.62f, 0.48f, 0.7f, 0.55f)[i % 4]).shimmer())
                    Box(Modifier.height(10.dp).fillMaxWidth(listOf(0.35f, 0.42f, 0.3f, 0.38f)[i % 4]).shimmer())
                }
            }
        }
    }
}

/** A row of placeholder cards, for shelves still loading. */
@Composable
fun ShelfSkeleton(round: Boolean = false) {
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(3) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(LocalWindow.current.cardSize).shimmer(if (round) CircleShape else RoundedCornerShape(6.dp)))
                Box(Modifier.height(12.dp).width(110.dp).shimmer())
                Box(Modifier.height(10.dp).width(80.dp).shimmer())
            }
        }
    }
}

/** Home's first paint before any music is found: tile grid, a title, and two shelves. */
@Composable
private fun HomeSkeleton() {
    Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(4) {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f).height(48.dp).shimmer(RoundedCornerShape(6.dp)))
                Box(Modifier.weight(1f).height(48.dp).shimmer(RoundedCornerShape(6.dp)))
            }
        }
        Box(Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp).height(22.dp).width(180.dp).shimmer())
        ShelfSkeleton()
        Box(Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp).height(22.dp).width(150.dp).shimmer())
        ShelfSkeleton(round = true)
    }
}

fun songCount(n: Int) = if (n == 1) "1 song" else "$n songs"

/** A titled card in a horizontal shelf. */
@Composable
fun ShelfCard(title: String, subtitle: String, onClick: () -> Unit, round: Boolean = false, cover: @Composable (Modifier) -> Unit) {
    val size = LocalWindow.current.cardSize
    Column(Modifier.width(size).pressable(onClick = onClick), horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start) {
        cover(Modifier.size(size).clip(if (round) CircleShape else RoundedCornerShape(6.dp)))
        Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(subtitle, color = Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp)
    }
}

@Composable
fun SongShelf(songs: List<Song>, from: PlaySource, label: String = "Song") {
    val player by Playback.ui.collectAsState()
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(songs, key = { it.id }) { song ->
            ShelfCard(song.title, "$label • ${song.artist}", onClick = { Playback.play(songs, song, from) }) { m ->
                Box(m) {
                    SongCover(song, Modifier.matchParentSize())
                    if (player.songId == song.id) {
                        Box(
                            Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 5.dp),
                        ) { PlayingBars(player.isPlaying) }
                    }
                }
            }
        }
    }
}

@Composable
fun ArtistShelf(artists: List<Artist>) {
    val nav = LocalNav.current
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(artists, key = { it.key }) { artist ->
            ShelfCard(artist.name, "Artist", onClick = { nav.open(Screen.Artist(artist.key, artist.name)) }, round = true) { m -> ArtistCover(artist, m) }
        }
    }
}

@Composable
fun MixShelf(mixes: List<Mix>) {
    val nav = LocalNav.current
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(mixes, key = { it.id }) { mix ->
            ShelfCard(mix.title, mix.description, onClick = { nav.open(Screen.Mix(mix.id)) }) { m -> MixCover(mix, m) }
        }
    }
}

// ---- Home ----

// Fixed sources, so shelves receive the same value each time and can skip recomposing.
private val JUMP_BACK = PlaySource("Recently played", "Jump back in")
private val RECOMMENDED = PlaySource("Playlist", "Recommended for you")
private val ON_REPEAT = PlaySource("Playlist", "On repeat")
private val FORGOTTEN = PlaySource("Playlist", "Forgotten favourites")

private enum class HomeFilter(val label: String) { All("All"), Mixes("Mixes"), Artists("Artists") }

/** One tile in Home's two-column shortcut grid. */
private class Shortcut(val key: String, val title: String, val onClick: () -> Unit, val cover: @Composable (Modifier) -> Unit)

@Composable
private fun HomeScreen() {
    val nav = LocalNav.current
    val recent by Library.recent.collectAsState()
    val all by Library.all.collectAsState()
    val history by History.recent.collectAsState()
    val likes by Likes.ids.collectAsState()
    val follows by Follows.artists.collectAsState()
    val visits by Recents.visits.collectAsState()
    val playlists by Playlists.all.collectAsState()
    val mixes by Music.mixes.collectAsState()
    val discover by Music.discover.collectAsState()
    val me = rememberDisplayName()
    val columns = LocalWindow.current.tileColumns
    // Two rows on a tablet, four on a phone; always whole rows.
    val tileCount = if (columns == 2) 8 else columns * 2
    var filter by remember { mutableStateOf(HomeFilter.All) }
    var language by remember { mutableStateOf<String?>(null) }
    val groups by Groups.all.collectAsState()
    val plays by History.songPlays.collectAsState()
    val languageGroups = groups.filter { it.kind == com.dote.relay.data.Group.Kind.Language }
    val moodGroups = groups.filter { it.kind == com.dote.relay.data.Group.Kind.Mood }
    var loading by remember { mutableStateOf(recent.isEmpty()) }
    var failed by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var top by remember { mutableStateOf<List<Artist>>(emptyList()) }
    var suggested by remember { mutableStateOf<List<Artist>>(emptyList()) }
    var artistsByKey by remember { mutableStateOf<Map<String, Artist>>(emptyMap()) }
    var jumpBack by remember { mutableStateOf<List<Song>>(emptyList()) }

    LaunchedEffect(attempt) {
        failed = null
        runCatching { Library.refreshRecent() }.onFailure { failed = it.message }
        loading = false
        // The full index arrives page by page; recommendations sharpen as it grows.
        Library.startIndexing(force = attempt > 0)
    }
    LaunchedEffect(all, likes, follows) {
        delay(400) // the index grows in bursts; wait for it to settle
        withContext(Dispatchers.Default) {
            Music.refreshMixes(all)
            val t = Music.topArtists(all)
            val s = Music.suggestedArtists(all)
            val byKey = Music.artists(all).associateBy { it.key }
            withContext(Dispatchers.Main) { top = t; suggested = s; artistsByKey = byKey }
            // Chat names help tell the language and mood of songs with plain Latin titles.
            val titles = runCatching { Library.chatTitles(all.map { it.chatId }.distinct()) }.getOrDefault(emptyMap())
            Groups.refresh(all, titles)
        }
    }
    val lastPlayed = history.take(12)
    LaunchedEffect(lastPlayed) {
        jumpBack = runCatching { Library.songsByKeys(lastPlayed) }.getOrDefault(emptyList())
    }
    // Two mixes made from listening history: what's on repeat lately, and favourites not heard in a while.
    var onRepeat by remember { mutableStateOf<List<Song>>(emptyList()) }
    var forgotten by remember { mutableStateOf<List<Song>>(emptyList()) }
    LaunchedEffect(plays, history, all.size / 200) {
        val recentSet = history.take(60).toSet()
        val favourites = plays.entries.filter { it.value >= 3 }.sortedByDescending { it.value }.map { it.key }
        val repeatKeys = favourites.filter { it in recentSet }.take(20)
        val forgottenKeys = favourites.filter { it !in recentSet }.take(20)
        onRepeat = runCatching { Library.songsByKeys(repeatKeys) }.getOrDefault(emptyList())
        forgotten = runCatching { Library.songsByKeys(forgottenKeys) }.getOrDefault(emptyList())
    }

    val shortcuts = buildList {
        add(Shortcut("liked", "Liked Songs", { nav.open(Screen.Liked) }) { m -> LikedCover(m) })
        for (v in visits) {
            if (size >= tileCount) break
            when (v.kind) {
                Recents.PLAYLIST -> Playlists.get(v.id)?.let { p -> add(Shortcut("p:${p.id}", p.name, { nav.open(Screen.Playlist(p.id)) }) { m -> PlaylistCover(p, m) }) }
                Recents.ARTIST -> artistsByKey[v.id]?.let { a -> add(Shortcut("a:${a.key}", a.name, { nav.open(Screen.Artist(a.key, a.name)) }) { m -> ArtistCover(a, m) }) }
                Recents.MIX -> Music.mix(v.id)?.let { x -> add(Shortcut("m:${x.id}", x.title, { nav.open(Screen.Mix(x.id)) }) { m -> MixCover(x, m) }) }
                Recents.CHAT -> v.id.toLongOrNull()?.let { id -> add(Shortcut("c:$id", v.title, { nav.open(Screen.Chat(id, v.title)) }) { m -> Cover(v.id, null, null, m) }) }
            }
        }
        // Fill the grid with the listener's own playlists and mixes until it has eight tiles.
        for (p in playlists.sortedByDescending { it.updated }) if (size < tileCount && none { it.key == "p:${p.id}" }) add(Shortcut("p:${p.id}", p.name, { nav.open(Screen.Playlist(p.id)) }) { m -> PlaylistCover(p, m) })
        for (x in mixes) if (size < tileCount && none { it.key == "m:${x.id}" }) add(Shortcut("m:${x.id}", x.title, { nav.open(Screen.Mix(x.id)) }) { m -> MixCover(x, m) })
        for (a in top) if (size < tileCount && none { it.key == "a:${a.key}" }) add(Shortcut("a:${a.key}", a.name, { nav.open(Screen.Artist(a.key, a.name)) }) { m -> ArtistCover(a, m) })
    }.take(tileCount).let { if (it.size > columns) it.take(it.size / columns * columns) else it }

    // Built once per Discover mix, not on every recomposition, so the shelf can skip redrawing.
    val recommended = remember(discover) { discover?.songs?.let { s -> s.drop(10).ifEmpty { s }.take(15) }.orEmpty() }

    Refreshable({ Library.reload() }) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xFF2A2450), Panel)))
                    .statusBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Avatar { nav.open(Screen.Profile) }
                // Language chips follow the usual filters; the row scrolls when there are many.
                LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(HomeFilter.entries) { f -> Chip(f.label, language == null && f == filter) { filter = f; language = null } }
                    items(languageGroups.take(6), key = { it.id }) { g ->
                        Chip(g.title, language == g.title) { language = if (language == g.title) null else g.title; filter = HomeFilter.All }
                    }
                }
            }
        }
        val langGroup = language?.let { l -> languageGroups.firstOrNull { it.title == l } }
        if (langGroup != null) {
            languageHome(langGroup, moodGroups, plays)
        } else {
        // Every row has a stable key and a content type, so while scrolling Compose reuses a
        // shelf's layout for the next shelf instead of building one from scratch.
        item(key = "battery", contentType = "prompt") { BackgroundPlaybackPrompt() }
        if (filter == HomeFilter.All && shortcuts.isNotEmpty()) {
            item(key = "shortcuts", contentType = "grid") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    shortcuts.chunked(columns).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { s -> QuickTile(s, Modifier.weight(1f)) }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        val pick = discover
        if (filter != HomeFilter.Artists && pick != null) {
            item(key = "t:picked", contentType = "title") { SectionTitle("Picked for you") }
            item(key = "picked", contentType = "picked") { PickedCard(pick) }
        }
        if (filter == HomeFilter.All && jumpBack.isNotEmpty()) {
            item(key = "t:jump", contentType = "title") { SectionTitle("Jump back in") }
            item(key = "jump", contentType = "songShelf") { SongShelf(jumpBack, JUMP_BACK) }
        }
        if (filter != HomeFilter.Artists && mixes.isNotEmpty()) {
            item(key = "t:mixes", contentType = "title") { SectionTitle(me ?: "you", over = "Made for") }
            item(key = "mixes", contentType = "mixShelf") { MixShelf(mixes) }
        }
        if (filter != HomeFilter.Artists && onRepeat.size >= 4) {
            item(key = "t:repeat", contentType = "title") { SectionTitle("On repeat") }
            item(key = "repeat", contentType = "songShelf") { SongShelf(onRepeat, ON_REPEAT) }
        }
        if (filter != HomeFilter.Artists && forgotten.size >= 4) {
            item(key = "t:forgotten", contentType = "title") { SectionTitle("Forgotten favourites") }
            item(key = "forgotten", contentType = "songShelf") { SongShelf(forgotten, FORGOTTEN) }
        }
        if (filter != HomeFilter.Artists && pick != null && pick.songs.size > 1) {
            item(key = "t:rec", contentType = "title") { SectionTitle("Recommended for you") }
            item(key = "rec", contentType = "songShelf") { SongShelf(recommended, RECOMMENDED) }
        }
        if (filter != HomeFilter.Mixes && top.isNotEmpty()) {
            item(key = "t:top", contentType = "title") { SectionTitle("Your top artists") }
            item(key = "top", contentType = "artistShelf") { ArtistShelf(top) }
        }
        if (filter != HomeFilter.Mixes && suggested.isNotEmpty()) {
            item(key = "t:suggested", contentType = "title") { SectionTitle("Artists you might like") }
            item(key = "suggested", contentType = "artistShelf") { ArtistShelf(suggested) }
        }
        if (filter == HomeFilter.All && languageGroups.size > 1) {
            item(key = "t:langs", contentType = "title") { SectionTitle("Your languages") }
            item(key = "langs", contentType = "groupShelf") { GroupShelf(languageGroups) }
        }
        if (filter != HomeFilter.Artists && moodGroups.isNotEmpty()) {
            item(key = "t:moods", contentType = "title") { SectionTitle("Moods and more") }
            item(key = "moods", contentType = "groupShelf") { GroupShelf(moodGroups) }
        }
        }
        when {
            all.isNotEmpty() -> Unit
            loading -> item { HomeSkeleton() }
            failed != null -> item { Message("Songs could not load", failed.orEmpty(), "Try again") { attempt++ } }
            else -> item { Message("No music yet", "Send an audio file to your Saved Messages, or join a channel that shares music you are allowed to listen to. It will appear here. If you chose music sources in Settings, check they hold audio.", "Check again") { attempt++ } }
        }
    }
    }
}

@Composable
private fun QuickTile(s: Shortcut, modifier: Modifier) {
    val player = Playback.ui.collectAsState()
    // The tile whose list is playing gets beat bars, the way the playing row does. Each tile
    // redraws only when its own answer changes.
    val playing by remember(s.title) { derivedStateOf { player.value.songId != null && player.value.source?.name == s.title } }
    val isPlaying by remember { derivedStateOf { player.value.isPlaying } }
    Row(
        modifier
            .height(48.dp)
            .pressable(onClick = s.onClick)
            .clip(RoundedCornerShape(6.dp))
            .background(Hover),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        s.cover(Modifier.size(48.dp))
        Text(
            s.title,
            color = if (playing) Accent else Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 15.sp,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        if (playing) Box(Modifier.padding(end = 10.dp)) { PlayingBars(isPlaying) }
    }
}

/** The large "Picked for you" card: the Discover mix, playable and savable as a playlist. */
@Composable
private fun PickedCard(mix: Mix) {
    val nav = LocalNav.current
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .height(170.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Hover)
            .clickable { nav.open(Screen.Mix(mix.id)) },
    ) {
        Mosaic(mix.songs, mix.id, Modifier.fillMaxHeight().aspectRatio(1f))
        Column(Modifier.weight(1f).fillMaxHeight().padding(14.dp)) {
            Text("Mix", color = Muted, fontSize = 13.sp)
            Text(mix.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(mix.description, color = Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp)
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { val p = Playlists.create(mix.title, mix.songs); nav.notify("Saved as ${p.name}") }) {
                    Glyph(Icons.AddCircle, "Save as playlist", Muted, Modifier.size(28.dp))
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(Color.White).clickable { Playback.play(mix.songs, from = PlaySource("Playlist", mix.title)) },
                    contentAlignment = Alignment.Center,
                ) { Glyph(Icons.Play, "Play ${mix.title}", Color.Black, Modifier.size(22.dp)) }
            }
        }
    }
}

// ---- Search ----

@Composable
private fun SearchScreen() {
    val nav = LocalNav.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    val player by Playback.ui.collectAsState()
    val all by Library.all.collectAsState()
    val playlists by Playlists.all.collectAsState()
    var artistHits by remember { mutableStateOf<List<Artist>>(emptyList()) }
    var browse by remember { mutableStateOf<List<Artist>>(emptyList()) }
    val groups by Groups.all.collectAsState()
    val columns = LocalWindow.current.tileColumns

    LaunchedEffect(query) {
        failed = null
        if (query.isBlank()) {
            results = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(400) // a new letter cancels this and starts again
        runCatching { Library.search(query.trim()) }
            .onSuccess { results = it }
            .onFailure { failed = it.message }
        searching = false
    }
    LaunchedEffect(results) {
        val q = query.trim()
        artistHits = if (q.isBlank()) emptyList() else withContext(Dispatchers.Default) {
            Music.artists(Library.all.value + results)
                .filter { it.name.contains(q, ignoreCase = true) }
                .sortedWith(compareByDescending<Artist> { it.name.startsWith(q, ignoreCase = true) }.thenByDescending { it.songs.size })
                .take(10)
        }
    }
    LaunchedEffect(all) {
        delay(400)
        browse = withContext(Dispatchers.Default) { Music.artists(all).sortedByDescending { it.songs.size }.take(16) }
    }
    val playlistHits = if (query.isBlank()) emptyList() else playlists.filter { it.name.contains(query.trim(), ignoreCase = true) }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar { nav.open(Screen.Profile) }
            Title("Search")
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("What do you want to listen to?") },
            leadingIcon = { Glyph(Icons.Search, null, Muted) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(8.dp))
        when {
            query.isBlank() -> LazyColumn(Modifier.fillMaxSize()) {
                val langs = groups.filter { it.kind == com.dote.relay.data.Group.Kind.Language }
                val moods = groups.filter { it.kind == com.dote.relay.data.Group.Kind.Mood }
                if (langs.isNotEmpty()) {
                    item { SectionTitle("Languages") }
                    groupGrid(langs, columns)
                }
                if (moods.isNotEmpty()) {
                    item { SectionTitle("Moods and more") }
                    groupGrid(moods, columns)
                }
                if (browse.isNotEmpty()) {
                    item { SectionTitle("Browse your artists") }
                    items(browse.chunked(columns)) { row ->
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { a -> BrowseTile(a, Modifier.weight(1f)) }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                } else item { Message("Search all your chats", "Find songs, artists and playlists across your Telegram chats.") }
            }
            searching && results.isEmpty() -> Spinner()
            failed != null -> Message("Search failed", failed.orEmpty())
            results.isEmpty() && artistHits.isEmpty() && playlistHits.isEmpty() -> Message("No results for \"$query\"", "Check the spelling, or try a different word from the song or file name.")
            else -> LazyColumn(Modifier.fillMaxSize()) {
                if (artistHits.isNotEmpty()) {
                    item { SectionTitle("Artists") }
                    item { ArtistShelf(artistHits) }
                }
                if (playlistHits.isNotEmpty()) {
                    item { SectionTitle("Your playlists") }
                    items(playlistHits, key = { "p:" + it.id }) { p ->
                        LibraryRow(p.name, "Playlist • ${songCount(p.songs.size)}", { m -> PlaylistCover(p, m) }) { nav.open(Screen.Playlist(p.id)) }
                    }
                }
                if (results.isNotEmpty()) item { SectionTitle("Songs") }
                items(results, key = { it.id }) { SongRow(it, results, player.songId) }
            }
        }
    }
}

@Composable
private fun BrowseTile(artist: Artist, modifier: Modifier) {
    val nav = LocalNav.current
    Box(
        modifier
            .height(96.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(artBrush(artist.key))
            .clickable { nav.open(Screen.Artist(artist.key, artist.name)) },
    ) {
        Text(artist.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(12.dp).fillMaxWidth(0.62f))
        ArtistCover(artist, Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 8.dp).size(58.dp))
    }
}

/** A labelled on/off line, used in Settings. */
@Composable
fun SwitchRow(title: String, body: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            Text(body, color = Muted, fontSize = 13.sp)
        }
        Switch(checked = checked, onCheckedChange = { onToggle() }, colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Color.White))
    }
}
