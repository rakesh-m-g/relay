package com.dote.relay.cinema

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.dote.relay.ui.UrlImage
import kotlinx.coroutines.launch
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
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
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.dote.relay.data.ChatSource
import com.dote.relay.data.Library
import com.dote.relay.data.Telegram
import com.dote.relay.player.TelegramDataSource
import com.dote.relay.player.telegramUri
import com.dote.relay.ui.Avatar
import com.dote.relay.ui.Cover
import com.dote.relay.ui.EditProfileScreen
import com.dote.relay.ui.Glyph
import com.dote.relay.ui.Icons
import com.dote.relay.ui.LocalNav
import com.dote.relay.ui.Nav
import com.dote.relay.ui.ProfileScreen
import com.dote.relay.ui.Screen
import com.dote.relay.ui.formatBytes
import com.dote.relay.ui.pressable
import com.dote.relay.ui.rememberDisplayName
import com.dote.relay.ui.shimmer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.dote.relay.ui.breathing

/** The movie side's accent: a deep cinema red, with near-black backgrounds. */
val CinemaRed = Color(0xFFE21221)
private val Night = Color(0xFF0B0B0B)
private val Card = Color(0xFF1C1C1C)
private val Grey = Color(0xFFB3B3B3)
private val MusicGreen = Color(0xFF1ED760)

/**
 * The way between the two sides: an ordinary tab in both bars, drawn exactly like its neighbours.
 * It names where it leads (a film from Music, a note from Movies), and a tap grows the other side
 * out of it in a circle (see ModeReveal in ui/App.kt).
 */
@Composable
fun ModeOrb(modifier: Modifier = Modifier, tint: Color = Color.White, iconSize: Int = 24) {
    val mode by AppMode.mode.collectAsState()
    val toMovies = mode == AppMode.Mode.Music
    var center by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    Column(
        modifier
            .onGloballyPositioned { c ->
                val p = c.positionInRoot()
                center = androidx.compose.ui.geometry.Offset(p.x + c.size.width / 2f, p.y + c.size.height / 2f)
            }
            .pressable(0.9f) { AppMode.switchFrom(center) },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Glyph(if (toMovies) Icons.Film else Icons.Note, if (toMovies) "Switch to Movies" else "Switch to Music", tint, Modifier.size(iconSize.dp))
        Text(if (toMovies) "Movies" else "Music", color = tint, fontSize = 11.sp)
    }
}

private sealed interface CScreen {
    data object Home : CScreen
    data object Search : CScreen
    data object MyList : CScreen
    data object Profile : CScreen
    data object EditProfile : CScreen
    data object Settings : CScreen
    data object Sources : CScreen
    data object Chats : CScreen
    data class Grid(val kind: String, val title: String) : CScreen
    data class Details(val key: String) : CScreen
    data class Show(val name: String) : CScreen
}

/** The movie side of the app: its own screens and tabs, the same Telegram account underneath. */
@Composable
fun CinemaShell() {
    val stack = remember { mutableStateListOf<CScreen>(CScreen.Home) }
    var playing by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val screen = stack.last()
    fun open(s: CScreen) { stack.add(s) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun root(s: CScreen) { stack.clear(); stack.add(s) }

    // Profile and its editor are shared with the music side; this maps their navigation here.
    val nav = remember {
        Nav(
            open = { s ->
                when (s) {
                    Screen.EditProfile -> open(CScreen.EditProfile)
                    Screen.Settings -> open(CScreen.Settings)
                    else -> Unit
                }
            },
            back = { back() },
            songMenu = { _, _ -> },
            addToPlaylist = {},
            newPlaylist = {},
            notify = { notice = it },
        )
    }

    // With several viewers, ask who is watching once per visit, the way a shared TV app does.
    val viewers by Watching.viewers.collectAsState()
    var who by remember { mutableStateOf(viewers.size > 1 && !ViewerChoice.askedThisLaunch) }
    LaunchedEffect(Unit) {
        MovieLibrary.ensureLoaded()
        MovieSync.soon(1_500)
    }
    BackHandler(enabled = playing == null && (stack.size > 1 || screen != CScreen.Home)) {
        if (stack.size > 1) back() else root(CScreen.Home)
    }

    CompositionLocalProvider(LocalNav provides nav) {
        Box(Modifier.fillMaxSize().background(Night)) {
            fun openItem(item: PosterItem) = item.series?.let { open(CScreen.Show(it.name)) } ?: open(CScreen.Details(item.movie.key))
            AnimatedContent(
                targetState = screen,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                label = "cinema",
            ) { s ->
                when (s) {
                    CScreen.Home -> CinemaHome(
                        onOpen = { open(CScreen.Details(it.key)) },
                        onShow = { open(CScreen.Show(it)) },
                        onPlay = { playing = it.key },
                        onSeeAll = { kind, title -> open(CScreen.Grid(kind, title)) },
                    )
                    CScreen.Search -> CinemaSearch(onOpen = { open(CScreen.Details(it.key)) })
                    CScreen.MyList -> GridScreen("list", "My List", onBack = { back() }, onOpen = ::openItem)
                    CScreen.Chats -> ChatsScreen(onOpen = { id, name -> open(CScreen.Grid("chat:$id", name)) })
                    CScreen.Profile -> ProfileScreen()
                    CScreen.EditProfile -> EditProfileScreen()
                    CScreen.Settings -> CinemaSettings(onSources = { open(CScreen.Sources) }, onChats = { open(CScreen.Chats) }, onWho = { who = true }, onBack = { back() })
                    CScreen.Sources -> MovieSourcesScreen()
                    is CScreen.Grid -> GridScreen(s.kind, s.title, onBack = { back() }, onOpen = ::openItem)
                    is CScreen.Details -> DetailsScreen(s.key, onBack = { back() }, onPlay = { playing = it.key }, onShow = { open(CScreen.Show(it)) })
                    is CScreen.Show -> ShowScreen(s.name, onBack = { back() }, onPlay = { playing = it.key })
                }
            }
            // The bar floats over browsing screens and steps aside on title pages and settings.
            val browsing = screen == CScreen.Home || screen == CScreen.Search || screen is CScreen.Grid || screen == CScreen.MyList
            androidx.compose.animation.AnimatedVisibility(
                visible = browsing,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn() + androidx.compose.animation.slideInVertically { it },
                exit = fadeOut() + androidx.compose.animation.slideOutVertically { it },
            ) {
                FloatingNav(screen, onSelect = { root(it) }, onProfile = { open(CScreen.Profile) }, onWho = { who = true }, modifier = Modifier)
            }
            notice?.let {
                LaunchedEffect(it) { delay(3000); notice = null }
                Text(it, color = Color.Black, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 110.dp).clip(RoundedCornerShape(6.dp)).background(Color.White).padding(12.dp))
            }
        }
        playing?.let { key ->
            // One player for the whole session, so moving to the next episode doesn't rotate the screen back and forth.
            MovieLibrary.movie(key)?.let { movie ->
                MoviePlayer(movie, onClose = { playing = null; MovieSync.soon(2_000) }, onNext = { playing = it.key })
            }
        }
        // "Open in…" and "Cast": a moment of the same start screen while the first part loads, so
        // the other app starts playing instead of sitting at 00:00.
        val handoff by ExternalOpen.request.collectAsState()
        handoff?.let { (movie, network) -> HandOff(movie, network, onDone = { ExternalOpen.request.value = null; it?.let { m -> notice = m } }) }
        if (who) WhoIsWatching(
            onDone = { ViewerChoice.askedThisLaunch = true; who = false },
            onProfile = { ViewerChoice.askedThisLaunch = true; who = false; open(CScreen.Profile) },
        )
    }
}

/** Remembers that the viewer was asked, so switching sides during one launch doesn't ask again. */
internal object ViewerChoice { var askedThisLaunch = false }

private val viewerColors = listOf(Color(0xFF4FC3F7), Color(0xFFFF8A65), Color(0xFFBA68C8), Color(0xFF81C784), Color(0xFFFFD54F), Color(0xFFF06292))

@Composable
internal fun ViewerFace(viewer: Watching.Viewer, size: Int, onClick: (() -> Unit)? = null) {
    val viewers by Watching.viewers.collectAsState()
    val color = viewerColors[(viewers.indexOfFirst { it.id == viewer.id }.coerceAtLeast(0)) % viewerColors.size]
    Box(
        Modifier.size(size.dp).then(if (onClick != null) Modifier.pressable(0.9f, onClick) else Modifier).clip(CircleShape)
            .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.55f)))),
        contentAlignment = Alignment.Center,
    ) {
        Text(viewer.name.take(1).uppercase(), color = Color.Black, fontSize = (size * 0.42f).sp, fontWeight = FontWeight.Bold)
    }
}

/** "Who's watching?": each viewer's own Continue watching and My List, one tap away. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WhoIsWatching(onDone: () -> Unit, onProfile: () -> Unit) {
    val viewers by Watching.viewers.collectAsState()
    var adding by remember { mutableStateOf(false) }
    BackHandler(onBack = onDone)
    Box(Modifier.fillMaxSize().background(Night.copy(alpha = 0.97f)).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(28.dp)) {
            Text("Who's watching?", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                modifier = Modifier.padding(horizontal = 24.dp),
            ) {
                viewers.forEach { v ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(92.dp)) {
                        ViewerFace(v, 84) { Watching.choose(v.id); onDone() }
                        Text(v.name, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(92.dp)) {
                    Box(Modifier.size(84.dp).pressable(0.9f) { adding = true }.clip(CircleShape).background(Card), contentAlignment = Alignment.Center) {
                        Glyph(Icons.Plus, "Add a viewer", Color.White, Modifier.size(30.dp))
                    }
                    Text("Add", color = Grey, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
            TextButton(onClick = onProfile) { Text("Profile and settings", color = Grey) }
        }
    }
    if (adding) NameViewerDialog("New viewer", "") { name -> adding = false; if (name != null) Watching.choose(Watching.addViewer(name).id) }
}

@Composable
private fun NameViewerDialog(title: String, initial: String, onDone: (String?) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        containerColor = Card,
        title = { Text(title, color = Color.White) },
        text = { OutlinedTextField(name, { name = it.take(24) }, singleLine = true, placeholder = { Text("Name") }, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onDone(name.trim().takeIf { it.isNotEmpty() }) }) { Text("Save", color = CinemaAccent) } },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel", color = Grey) } },
    )
}

/** Viewers in settings: rename, remove, or add. The first viewer can be renamed but stays. */
@Composable
private fun ViewersDialog(onDone: () -> Unit) {
    val viewers by Watching.viewers.collectAsState()
    var editing by remember { mutableStateOf<Watching.Viewer?>(null) }
    var adding by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = Card,
        title = { Text("Viewers", color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Each viewer has their own Continue watching, My List and watched films.", color = Grey, fontSize = 13.sp)
                viewers.forEach { v ->
                    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().clickable { editing = v }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ViewerFace(v, 34)
                        Text(v.name, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        if (v.id != Watching.MAIN) TextButton(onClick = { Watching.removeViewer(v.id) }) { Text("Remove", color = CinemaRed) }
                    }
                }
                TextButton(onClick = { adding = true }) { Text("Add a viewer", color = CinemaAccent) }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Done", color = Grey) } },
    )
    editing?.let { v -> NameViewerDialog("Rename", v.name) { name -> editing = null; if (name != null) Watching.renameViewer(v.id, name) } }
    if (adding) NameViewerDialog("New viewer", "") { name -> adding = false; if (name != null) Watching.addViewer(name) }
}

@Composable
private fun CinemaTabs(screen: CScreen, onSelect: (CScreen) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Night).navigationBarsPadding().height(58.dp)) {
        listOf(Triple("Home", Icons.Home, CScreen.Home), Triple("Search", Icons.Search, CScreen.Search), Triple("My List", Icons.Downloaded, CScreen.MyList)).forEach { (label, icon, target) ->
            val on = screen == target || (target == CScreen.Home && screen !is CScreen.Search && screen != CScreen.MyList)
            Column(Modifier.weight(1f).fillMaxHeight().clickable { onSelect(target) }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Glyph(icon, null, if (on) Color.White else Grey, Modifier.size(24.dp))
                Text(label, color = if (on) Color.White else Grey, fontSize = 11.sp)
            }
        }
    }
}

// ---- Pieces ----

/** A 16:9 card with the title over a dark fade, and a red progress line when partly watched. */
@Composable
private fun MovieCard(movie: Movie, width: Int = 180, onClick: () -> Unit) {
    val positions by Watching.positions.collectAsState()
    val progress = positions[movie.key]?.let { (p, l) -> if (l > 0) p.toFloat() / l else null }
    Box(Modifier.width(width.dp).aspectRatio(16f / 9f).pressable(onClick = onClick).clip(RoundedCornerShape(4.dp)).background(Card)) {
        Cover(movie.key, movie.mini, movie.posterFileId ?: movie.thumbFileId, Modifier.matchParentSize())
        // Film art from TMDB, when there's a key; channels often stamp their logo on every thumbnail.
        rememberInfo(movie)?.backdrop?.let { UrlImage(Meta.img("w780", it), Modifier.matchParentSize(), maxPx = 520, placeholder = Color.Transparent) }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(
                if (movie.isEpisode) "${movie.show} · S${movie.season ?: 1}E${movie.episode}" else movie.title,
                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 14.sp,
            )
        }
        if (movie.quality.isNotEmpty()) {
            Text(movie.quality, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).clip(RoundedCornerShape(2.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 4.dp, vertical = 1.dp))
        }
        if (progress != null) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.3f))) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(CinemaRed))
            }
        }
    }
}

@Composable
private fun MovieRow(title: String, movies: List<Movie>, onOpen: (Movie) -> Unit) {
    Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp))
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(movies, key = { it.key }) { m -> MovieCard(m) { onOpen(m) } }
    }
}

@Composable
private fun PlayButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.pressable(0.95f, onClick).clip(RoundedCornerShape(4.dp)).background(Color.White).padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Glyph(Icons.Play, null, Color.Black, Modifier.size(20.dp))
        Text(label, color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun ListButton(movie: Movie, modifier: Modifier = Modifier) {
    val list by Watching.myList.collectAsState()
    val inList = movie.key in list
    Row(
        modifier.pressable(0.95f) { Watching.toggleList(movie) }.clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.2f)).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Glyph(if (inList) Icons.Check else Icons.Plus, null, Color.White, Modifier.size(20.dp))
        Text("My List", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

private fun meta(m: Movie): String = listOfNotNull(
    m.year?.toString(),
    m.durationSeconds.takeIf { it > 0 }?.let { s -> if (s >= 3600) "${s / 3600}h ${(s % 3600) / 60}m" else "${s / 60}m" },
    m.quality.takeIf { it.isNotEmpty() },
    m.language,
    m.sizeBytes.takeIf { it > 0 }?.let(::formatBytes),
).joinToString("  •  ")

// ---- Home ----

/** A warm marquee gold for the movie side's links, tabs, progress and player. */
val CinemaAccent = Color(0xFFF5B841)

/** One tile in a poster row: a film, or a series shown by one of its episodes. */
internal data class PosterItem(val movie: Movie, val series: Series? = null, val versions: Int = 1)

/**
 * Rows and "See all" grids are both built from these named lists. Each film appears once: copies
 * of the same title stack into one card with a version count, and exact duplicates are hidden.
 */
internal fun listFor(kind: String, movies: List<Movie>, myList: List<String>, resume: List<String>, downloads: Collection<String>): List<PosterItem> {
    val films = MovieLibrary.stackedFilms(movies).map { (m, n) -> PosterItem(m, versions = n) }
    val series = MovieLibrary.series
    val filmOf = HashMap<String, PosterItem>().apply { films.forEach { f -> MovieLibrary.versionsOf(f.movie).forEach { v -> put(v.key, f) } } }
    // A saved key may point at a copy that isn't the one shown; map it to its stacked card.
    fun stacked(keys: Collection<String>) = keys.mapNotNull { k ->
        val m = MovieLibrary.movie(k) ?: return@mapNotNull null
        if (m.isEpisode) PosterItem(m) else filmOf[m.key]?.copy(movie = m) ?: PosterItem(m)
    }.distinctBy { if (it.movie.isEpisode) it.movie.key else it.movie.title.lowercase() + it.movie.year }
    return when {
        kind == "recent" -> (films + series.map { PosterItem(it.episodes.maxBy { e -> e.date }, it) }).sortedByDescending { it.movie.date }
        kind == "movies" -> films
        kind == "series" -> series.map { PosterItem(it.cover, it) }
        kind == "list" -> stacked(myList)
        kind == "resume" -> stacked(resume)
        kind == "downloads" -> stacked(downloads)
        kind.startsWith("genre:") -> films.filter { kind.removePrefix("genre:") in it.movie.genres }
        kind.startsWith("lang:") -> films.filter { it.movie.language == kind.removePrefix("lang:") }
        kind.startsWith("chat:") -> {
            val id = kind.removePrefix("chat:").toLongOrNull()
            films.filter { f -> MovieLibrary.versionsOf(f.movie).any { it.chatId == id } } +
                series.filter { s -> s.episodes.any { it.chatId == id } }.map { PosterItem(it.cover, it) }
        }
        else -> emptyList()
    }
}

internal data class HomeRow(val kind: String, val title: String, val items: List<PosterItem>)
internal data class HomeData(val featured: List<PosterItem>, val rows: List<HomeRow>, val empty: Boolean)

/**
 * Movie Home, worked out away from the screen. Every row is built on a background thread whenever
 * the library, My List, Continue watching or downloads change, and kept, so opening Movies (and
 * every scroll after) only draws. Posters and backdrops for the first rows are fetched ahead too,
 * while the listener is still on the music side.
 */
internal object HomeRows {
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    private val _data = kotlinx.coroutines.flow.MutableStateFlow<HomeData?>(null)
    val data: kotlinx.coroutines.flow.StateFlow<HomeData?> = _data
    private var chatNames: Map<Long, String> = emptyMap()
    private val warmed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    fun start(context: Context) {
        val app = context.applicationContext
        scope.launch {
            kotlinx.coroutines.flow.combine(
                MovieLibrary.movies,
                Watching.positions.map { Watching.resumeOrder() }.distinctUntilChanged(),
                Watching.myList,
                MovieDownloads.done.map { it.keys }.distinctUntilChanged(),
            ) { movies, resume, list, downloads -> Inputs(movies, resume, list, downloads) }
                .debounce(120)
                .collectLatest { input ->
                    if (input.movies.isEmpty()) { _data.value = HomeData(emptyList(), emptyList(), true); return@collectLatest }
                    val ids = input.movies.map { it.chatId }.distinct()
                    if (ids.any { it !in chatNames }) {
                        chatNames = kotlinx.coroutines.withTimeoutOrNull(4_000) { runCatching { Library.chatTitles(ids) }.getOrNull() } ?: chatNames
                    }
                    val built = build(input)
                    _data.value = built
                    warm(app, built)
                }
        }
    }

    private data class Inputs(val movies: List<Movie>, val resume: List<String>, val list: List<String>, val downloads: Set<String>)

    private fun build(i: Inputs): HomeData {
        fun rows(kind: String) = listFor(kind, i.movies, i.list, i.resume, i.downloads)
        val recent = rows("recent")
        val out = ArrayList<HomeRow>()
        fun add(kind: String, title: String, items: List<PosterItem> = rows(kind)) { if (items.isNotEmpty()) out += HomeRow(kind, title, items) }
        add("resume", "Continue watching")
        add("recent", "Recently added", recent)
        add("list", "My List")
        add("downloads", "Downloaded")
        add("movies", "Movies")
        add("series", "Series")
        val films = i.movies.filter { !it.isEpisode }
        films.flatMap { it.genres }.groupingBy { it }.eachCount().filterValues { it >= 3 }.keys.take(5).forEach { g -> add("genre:$g", g) }
        films.mapNotNull { it.language }.groupingBy { it }.eachCount().filterValues { it >= 3 }.entries.sortedByDescending { it.value }.take(4)
            .forEach { (l, _) -> add("lang:$l", "$l movies") }
        i.movies.groupBy { it.chatId }.filterValues { it.size >= 4 }.entries.sortedByDescending { it.value.size }.take(3)
            .forEach { (chat, _) -> add("chat:$chat", "From ${chatNames[chat] ?: "your chats"}") }
        return HomeData(recent.take(5), out, false)
    }

    /** Details and pictures for what's on screen first, so the hero and first rows draw complete. */
    private suspend fun warm(context: Context, d: HomeData) {
        // The films most likely to be played next get their first seconds fetched on Wi-Fi.
        val resume = d.rows.firstOrNull { it.kind == "resume" }?.items.orEmpty().take(4).map { it.movie }
        Warmup.background(resume + d.featured.take(3).map { it.movie })
        if (!Meta.ready) return
        val first = d.featured.map { it to true } + d.rows.take(3).flatMap { r -> r.items.take(8).map { it to false } }
        for ((item, hero) in first) {
            val id = item.movie.key + hero
            if (!warmed.add(id)) continue
            val info = runCatching { Meta.forMovie(item.movie) }.getOrNull() ?: continue
            info.poster?.let { Meta.img("w342", it) }?.let { com.dote.relay.ui.prefetchWebImage(context, it, 400) }
            if (hero) {
                (info.backdrop ?: info.poster)?.let { Meta.img("w1280", it) }?.let { com.dote.relay.ui.prefetchWebImage(context, it, 1280) }
                info.logo?.let { Meta.img("w500", it) }?.let { com.dote.relay.ui.prefetchWebImage(context, it, 500) }
            }
        }
    }

    fun chatName(id: Long) = chatNames[id]
}

/** A tall poster with rounded corners, a quality badge, and the title and year below. */
@Composable
private fun PosterCard(item: PosterItem, modifier: Modifier = Modifier.width(com.dote.relay.ui.LocalWindow.current.cardSize), onClick: () -> Unit) {
    val movie = item.movie
    val state = rememberInfoState(movie)
    val info = state.info
    val positions = Watching.positions.collectAsState()
    // Only this card's own progress is read, so a save elsewhere doesn't redraw every poster.
    val progress by remember(movie.key, item.series) {
        androidx.compose.runtime.derivedStateOf { if (item.series == null) positions.value[movie.key]?.let { (p, l) -> if (l > 0) p.toFloat() / l else null } else null }
    }
    val badge = remember(movie.key, item.versions, item.series) {
        val quality = FileNames.details(movie.fileName, movie.mime).resolution ?: movie.quality.takeIf { it.isNotBlank() }
        when {
            item.series != null -> "Series"
            item.versions > 1 -> listOfNotNull(quality, "${item.versions} versions").joinToString(" · ")
            else -> quality
        }
    }
    Column(modifier.pressable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(18.dp)).background(Card)) {
            Cover(movie.key, movie.mini, movie.posterFileId ?: movie.thumbFileId, Modifier.matchParentSize())
            // Still looking the title up: a soft pulse over the Telegram thumbnail says "coming".
            if (!state.done) Box(Modifier.matchParentSize().breathing(Color(0x99202020), Color(0x553A3A3A)))
            info?.poster?.let { UrlImage(Meta.img("w342", it), Modifier.matchParentSize(), maxPx = 400, placeholder = Color.Transparent, breathe = true) }
            if (badge != null) {
                Text(
                    badge, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            progress?.let { p ->
                Box(Modifier.align(Alignment.BottomCenter).padding(10.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f))) {
                    Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).fillMaxHeight().background(CinemaAccent))
                }
            }
        }
        Text(
            item.series?.let { info?.title ?: it.name } ?: info?.title ?: movie.title,
            color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp),
        )
        val sub = if (item.series != null) listOfNotNull(info?.year?.toString(), "${item.series.episodes.size} episode${if (item.series.episodes.size == 1) "" else "s"}")
        else listOfNotNull((info?.year ?: movie.year)?.toString(), formatBytes(movie.sizeBytes).takeIf { movie.sizeBytes > 0 })
        Text(sub.joinToString("  ·  "), color = Grey, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun PosterRow(title: String, items: List<PosterItem>, onSeeAll: () -> Unit, onOpen: (PosterItem) -> Unit) {
    if (items.isEmpty()) return
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 26.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        androidx.compose.foundation.layout.Row(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onSeeAll).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("See all", color = Grey, fontSize = 15.sp)
            Glyph(Icons.Back, null, Grey, Modifier.size(18.dp).graphicsLayer { rotationZ = 180f })
        }
    }
    val shown = remember(items) { items.take(20) }
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(shown, key = { it.series?.name ?: it.movie.key }, contentType = { "poster" }) { item -> PosterCard(item) { onOpen(item) } }
    }
}

/**
 * The featured titles at the top of Home, one page each: the backdrop, the title art, a line of
 * details, ratings, a short description and Play. It moves to the next page every few seconds
 * until the listener swipes it themselves.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HeroCarousel(items: List<PosterItem>, onPlay: (Movie) -> Unit, onInfo: (PosterItem) -> Unit) {
    if (items.isEmpty()) return
    val pager = androidx.compose.foundation.pager.rememberPagerState { items.size }
    LaunchedEffect(pager.settledPage, items.size) {
        delay(6_000)
        if (items.size > 1) pager.animateScrollToPage((pager.settledPage + 1) % items.size)
    }
    Column {
        androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxWidth().height(minOf(430.dp, com.dote.relay.ui.LocalWindow.current.height * 0.62f)), beyondViewportPageCount = 1, key = { items[it].movie.key }) { page ->
            HeroPage(items[page], onPlay, onInfo)
        }
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.Center) {
            repeat(items.size) { i ->
                val on = i == pager.currentPage
                val w by animateDpAsState(if (on) 28.dp else 7.dp, label = "dot")
                Box(Modifier.padding(horizontal = 3.dp).size(width = w, height = 7.dp).clip(CircleShape).background(if (on) Color.White else Color.White.copy(alpha = 0.35f)))
            }
        }
    }
}

@Composable
private fun HeroPage(item: PosterItem, onPlay: (Movie) -> Unit, onInfo: (PosterItem) -> Unit) {
    val movie = item.movie
    val state = rememberInfoState(movie)
    val info = state.info
    val positions by Watching.positions.collectAsState()
    Box(Modifier.fillMaxSize().clickable { onInfo(item) }) {
        val art = info?.backdrop ?: info?.poster
        Cover(movie.key, movie.mini, movie.posterFileId ?: movie.thumbFileId, Modifier.matchParentSize())
        if (!state.done) Box(Modifier.matchParentSize().breathing(Color(0xAA161616), Color(0x66303030)))
        if (art != null) UrlImage(Meta.img("w1280", art), Modifier.matchParentSize(), maxPx = 1280, placeholder = Color.Transparent, breathe = true)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.25f to Color.Transparent, 0.5f to Night.copy(alpha = 0.55f), 0.8f to Night.copy(alpha = 0.95f), 1f to Night)))
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (info?.logo != null) {
                UrlImage(Meta.img("w500", info.logo), Modifier.fillMaxWidth(0.78f).height(96.dp), contentScale = ContentScale.Fit, maxPx = 500, placeholder = Color.Transparent)
            } else {
                Text(info?.title ?: item.series?.name ?: movie.title, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black, lineHeight = 38.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            val line = listOfNotNull(
                if (item.series != null) "Series" else "Film",
                (info?.year ?: movie.year)?.toString(),
                (info?.genres?.takeIf { it.isNotEmpty() } ?: movie.genres.takeIf { it.isNotEmpty() })?.take(2)?.joinToString(", "),
                (info?.runtimeMinutes ?: movie.durationSeconds.takeIf { it > 0 }?.div(60))?.takeIf { item.series == null }?.let(::runtimeText),
            ).joinToString("  ·  ")
            Text(line, color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            RatingBadges(info?.ratings.orEmpty())
            info?.overview?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            // One centred Play pill; tapping anywhere else on the page opens the details.
            val target = item.series?.let { s -> s.episodes.firstOrNull { it.key in positions } ?: s.episodes.firstOrNull { !Watching.watched(it) } ?: s.episodes.first() } ?: movie
            Box(
                Modifier.padding(top = 2.dp).width(190.dp).height(48.dp).pressable(0.95f) { onPlay(target) }.clip(RoundedCornerShape(26.dp)).background(Color.White.copy(alpha = 0.94f)),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Glyph(Icons.Play, null, Color.Black, Modifier.size(20.dp))
                    Text(if (target.key in positions) "Resume" else "Play", color = Color.Black, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun CinemaHome(onOpen: (Movie) -> Unit, onShow: (String) -> Unit, onPlay: (Movie) -> Unit, onSeeAll: (String, String) -> Unit) {
    val data by HomeRows.data.collectAsState()
    val loading by MovieLibrary.loading.collectAsState()
    fun open(item: PosterItem) = item.series?.let { onShow(it.name) } ?: onOpen(item.movie)
    val home = data

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
        if (home == null || (home.empty && (loading || !MovieLibrary.scanFinished))) {
            item(key = "skeleton") { HomeSkeleton() }
            return@LazyColumn
        }
        if (home.featured.isNotEmpty()) item(key = "hero", contentType = "hero") { HeroCarousel(home.featured, onPlay, ::open) }
        home.rows.forEach { row ->
            item(key = row.kind, contentType = "row") { PosterRow(row.title, row.items, { onSeeAll(row.kind, row.title) }, ::open) }
        }
        if (home.empty) item(key = "empty") {
            val r by MovieLibrary.report.collectAsState()
            Column(Modifier.statusBarsPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("No movies found yet", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Relay looks for videos longer than five minutes in your movie sources.", color = Grey, fontSize = 14.sp)
                val lines = buildList {
                    add("Checked ${r.seen} videos and files")
                    if (r.short > 0) add("${r.short} shorter than five minutes")
                    if (r.protected > 0) add("${r.protected} in chats that restrict saving")
                    if (r.notVideo > 0) add("${r.notVideo} files that aren't videos")
                    r.errors.forEach { add("Problem: $it") }
                }
                lines.forEach { Text("• $it", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp) }
                PlayButton("Search again") { MovieLibrary.refresh() }
            }
        }
    }
}

/** The shape of Home before anything has arrived: a hero and two rows, gently breathing. */
@Composable
private fun HomeSkeleton() {
    Column {
        Box(Modifier.fillMaxWidth().height(minOf(430.dp, com.dote.relay.ui.LocalWindow.current.height * 0.62f)).breathing(Color(0xFF141414), Color(0xFF222222)), contentAlignment = Alignment.BottomCenter) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 18.dp)) {
                Box(Modifier.width(220.dp).height(44.dp).clip(RoundedCornerShape(10.dp)).breathing())
                Box(Modifier.width(260.dp).height(14.dp).clip(RoundedCornerShape(7.dp)).breathing())
                Box(Modifier.width(190.dp).height(48.dp).clip(RoundedCornerShape(26.dp)).breathing())
            }
        }
        repeat(2) {
            Box(Modifier.padding(start = 16.dp, top = 28.dp, bottom = 12.dp).height(22.dp).width(170.dp).clip(RoundedCornerShape(6.dp)).breathing())
            androidx.compose.foundation.layout.Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(3) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.width(150.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(18.dp)).breathing())
                        Box(Modifier.width(110.dp).height(12.dp).clip(RoundedCornerShape(6.dp)).breathing())
                    }
                }
            }
        }
    }
}
/** Every title in one named list, three posters to a row. */
@Composable
private fun GridScreen(kind: String, title: String, onBack: () -> Unit, onOpen: (PosterItem) -> Unit) {
    val movies by MovieLibrary.movies.collectAsState()
    val positions by Watching.positions.collectAsState()
    val myList by Watching.myList.collectAsState()
    val downloads by MovieDownloads.done.collectAsState()
    val list = remember(movies, positions, myList, downloads, kind) { listFor(kind, movies, myList, Watching.resumeOrder(), downloads.keys) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
            IconButton(onClick = onBack) { Glyph(Icons.Back, "Back") }
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${list.size}", color = Grey, fontSize = 15.sp, modifier = Modifier.padding(end = 12.dp))
        }
        LazyVerticalGrid(
            GridCells.Adaptive(100.dp),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 120.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(list, key = { it.series?.name ?: it.movie.key }) { item -> PosterCard(item, Modifier.fillMaxWidth()) { onOpen(item) } }
        }
    }
}

/** The movie sources one by one: each chat with how many films and series it holds. */
@Composable
private fun ChatsScreen(onOpen: (Long, String) -> Unit) {
    val movies by MovieLibrary.movies.collectAsState()
    var names by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    val byChat = remember(movies) { movies.groupBy { it.chatId }.entries.sortedByDescending { it.value.size } }
    LaunchedEffect(byChat.size) { names = runCatching { Library.chatTitles(byChat.map { it.key }) }.getOrDefault(emptyMap()) }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 120.dp)) {
        item { Text("Chats", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp)) }
        if (byChat.isEmpty()) item { Text("Movies you have in Telegram chats will be listed here by chat.", color = Grey, modifier = Modifier.padding(horizontal = 16.dp)) }
        items(byChat, key = { it.key }) { (chat, list) ->
            val name = names[chat] ?: "Chat"
            val films = list.count { !it.isEpisode }
            val shows = list.filter { it.isEpisode }.mapNotNull { it.show?.lowercase() }.distinct().size
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().clickable { onOpen(chat, name) }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Cover(chat.toString(), null, null, Modifier.size(52.dp).clip(CircleShape))
                Column(Modifier.weight(1f)) {
                    Text(name, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(films.takeIf { it > 0 }?.let { "$it film${if (it == 1) "" else "s"}" }, shows.takeIf { it > 0 }?.let { "$it series" }).joinToString("  ·  "), color = Grey, fontSize = 13.sp)
                }
                Glyph(Icons.Back, null, Grey, Modifier.size(18.dp).graphicsLayer { rotationZ = 180f })
            }
        }
    }
}

/** The floating bar at the bottom: Home, Chats, Search and the profile picture. */
@Composable
private fun FloatingNav(screen: CScreen, onSelect: (CScreen) -> Unit, onProfile: () -> Unit, onWho: () -> Unit, modifier: Modifier) {
    androidx.compose.foundation.layout.Row(
        modifier
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(Color(0xFF1C1C1E).copy(alpha = 0.96f))
            .padding(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(Triple("Home", Icons.Home, CScreen.Home), Triple("Search", Icons.Search, CScreen.Search), Triple("My List", Icons.Plus, CScreen.MyList)).forEach { (label, icon, target) ->
            val on = screen == target
            val fill by animateColorAsState(if (on) Color(0xFF3B2F14) else Color.Transparent, label = "tab")
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(28.dp)).background(fill).clickable { onSelect(target) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Glyph(icon, null, if (on) CinemaAccent else Color.White, Modifier.size(22.dp))
                Text(label, color = if (on) CinemaAccent else Color.White, fontSize = 11.sp)
            }
        }
        // The way back to Music, styled like the other tabs.
        ModeOrb(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(28.dp)), Color.White, 22)
        // With more than one viewer, the last tab shows who is watching and switches between them.
        val viewers by Watching.viewers.collectAsState()
        val me by Watching.viewer.collectAsState()
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (viewers.size > 1) {
                val v = viewers.firstOrNull { it.id == me } ?: viewers.first()
                ViewerFace(v, 38, onWho)
            } else Avatar(38, onProfile)
        }
    }
}

// ---- Details and series ----

/**
 * Opens [movie] in another app (VLC, MX Player…) or, with [network], a cast app that sends it to a TV.
 * The screens call this through [ExternalOpen], which shows the start screen while the first part
 * of the file loads; this is the last step.
 */
internal fun launchExternal(context: Context, movie: Movie, network: Boolean): String? {
    val url = StreamServer.urlFor(movie, network) ?: return "Connect to Wi-Fi to cast to a TV."
    val title = if (movie.isEpisode) "${movie.show} S${movie.season ?: 1}E${movie.episode}" else movie.title
    val resume = Watching.resumeAt(movie)
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(Uri.parse(url), movie.mime.ifBlank { "video/*" })
        .putExtra("title", title)
        .putExtra(Intent.EXTRA_TITLE, title)
        // VLC and MX Player read these to start where the viewer left off.
        .apply { if (resume > 0) { putExtra("position", resume); putExtra("from_start", false) } }
    return runCatching {
        context.startActivity(Intent.createChooser(intent, if (network) "Cast with" else "Open with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        null
    }.getOrElse { "No app on this phone can open videos." }
}

/** Starts fetching the first few megabytes quietly, so pressing Play starts at once. */
@Composable
private fun Prefetch(movie: Movie) {
    LaunchedEffect(movie.key) { Warmup.now(movie) }
}

/** A title's details and whether the lookup has finished (found or not). */
internal class InfoState(val info: TitleInfo?, val done: Boolean)

/** Details already in memory show on the first frame; anything else arrives without blocking. */
@Composable
internal fun rememberInfoState(movie: Movie?): InfoState {
    val key by Meta.tmdbKey.collectAsState()
    val start = remember(movie?.key, key) { movie?.let(Meta::peek).let { InfoState(it, movie == null || it != null || !Meta.ready) } }
    val state by produceState(start, movie?.key, key) {
        if (!value.done && movie != null) value = InfoState(runCatching { Meta.forMovie(movie) }.getOrNull(), true)
    }
    return state
}

@Composable
internal fun rememberInfo(movie: Movie?): TitleInfo? = rememberInfoState(movie).info

private fun runtimeText(minutes: Int) = if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"

/** Ratings as plain text badges in each source's colours. */
@Composable
private fun RatingBadges(ratings: List<Rating>) {
    if (ratings.isEmpty()) return
    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        ratings.forEach { r ->
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val (label, bg, fg) = when (r.source) {
                    "IMDb" -> Triple("IMDb", Color(0xFFF5C518), Color.Black)
                    "Rotten Tomatoes" -> Triple("RT", Color(0xFFFA320A), Color.White)
                    "Metacritic" -> Triple("MC", Color(0xFF66CC33), Color.Black)
                    else -> Triple("TMDB", Color(0xFF01B4E4), Color.Black)
                }
                Text(label, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.clip(RoundedCornerShape(3.dp)).background(bg).padding(horizontal = 5.dp, vertical = 2.dp))
                Text(r.value, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.width(78.dp).pressable(0.92f, onClick), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(if (on) CinemaRed.copy(alpha = 0.3f) else Card), contentAlignment = Alignment.Center) {
            Glyph(icon, null, if (on) CinemaRed else Color.White, Modifier.size(22.dp))
        }
        Text(label, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CastRow(cast: List<CastMember>) {
    if (cast.isEmpty()) return
    Text("Cast", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 10.dp))
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(cast, key = { it.name + it.role }) { c ->
            Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                UrlImage(c.photo?.let { Meta.img("w185", it) }, Modifier.size(84.dp).clip(CircleShape), maxPx = 185)
                Text(c.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                Text(c.role, color = Grey, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, color = Grey, fontSize = 14.sp, modifier = Modifier.width(110.dp))
        Text(value, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
    }
}

/** The "Wrong match" fix: search TMDB by hand and pick the right title. */
@Composable
private fun FixMatchDialog(movie: Movie, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf(movie.show ?: movie.title) }
    var results by remember { mutableStateOf<List<Triple<String, String, String?>>>(emptyList()) }
    LaunchedEffect(query) {
        delay(400)
        results = runCatching { Meta.candidates(query, movie.isEpisode) }.getOrDefault(emptyList())
    }
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = Card,
        title = { Text("Find the right title", color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.height(320.dp)) {
                    items(results, key = { it.first }) { (id, name, poster) ->
                        androidx.compose.foundation.layout.Row(
                            Modifier.fillMaxWidth().clickable {
                                val key = if (movie.isEpisode) "tv:" + movie.show!!.lowercase() else "movie:" + movie.title.lowercase() + ":" + (movie.year ?: "")
                                Meta.override(key, id, movie.isEpisode)
                                scope.launch { onDone() }
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            UrlImage(poster?.let { Meta.img("w92", it) }, Modifier.size(width = 40.dp, height = 60.dp).clip(RoundedCornerShape(3.dp)), maxPx = 92)
                            Text(name, color = Color.White, fontSize = 14.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Close", color = Grey) } },
    )
}

@Composable
private fun DetailsScreen(key: String, onBack: () -> Unit, onPlay: (Movie) -> Unit, onShow: (String) -> Unit) {
    val context = LocalContext.current
    val nav = LocalNav.current
    val movies by MovieLibrary.movies.collectAsState()
    val positions by Watching.positions.collectAsState()
    val list by Watching.myList.collectAsState()
    var chosenKey by remember { mutableStateOf(key) }
    val movie = remember(movies, chosenKey) { movies.firstOrNull { it.key == chosenKey } } ?: return
    var fixKey by remember { mutableStateOf(0) }
    val info = androidx.compose.runtime.key(fixKey) { rememberInfo(movie) }
    var expanded by remember { mutableStateOf(false) }
    var versionsOpen by remember { mutableStateOf(false) }
    var fixing by remember { mutableStateOf(false) }
    var watchedTick by remember { mutableStateOf(0) }
    var chatName by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(movie.chatId) { chatName = runCatching { Library.chat(movie.chatId)?.title }.getOrNull() }
    Prefetch(movie)

    // Every distinct copy of this film or episode, best first; exact duplicates are left out.
    val versions = remember(movies, movie) { MovieLibrary.versionsOf(movie) }
    val file = remember(movie) { FileNames.details(movie.fileName, movie.mime) }
    val resume = positions[movie.key]?.first
    val watched = remember(watchedTick, movie) { Watching.watched(movie) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Box(Modifier.fillMaxWidth().height(minOf(com.dote.relay.ui.LocalWindow.current.width / 0.72f, com.dote.relay.ui.LocalWindow.current.height * 0.75f)).background(Card)) {
                if (info?.poster != null) UrlImage(Meta.img("w780", info.poster), Modifier.matchParentSize())
                else Cover(movie.key, movie.mini, movie.posterFileId ?: movie.thumbFileId, Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.25f to Color.Transparent, 0.62f to Color.Transparent, 1f to Night)))
                IconButton(onClick = onBack, modifier = Modifier.statusBarsPadding().padding(8.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f))) {
                    Glyph(Icons.Back, "Back", Color.White)
                }
                IconButton(
                    onClick = { ExternalOpen.open(movie, network = true) },
                    modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
                ) { Glyph(Icons.Cast, "Cast to a TV", Color.White) }
                Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                    if (info?.logo != null) {
                        UrlImage(Meta.img("w500", info.logo), Modifier.fillMaxWidth(0.85f).height(110.dp), contentScale = ContentScale.Fit, maxPx = 500, placeholder = Color.Transparent)
                    } else {
                        Text(info?.title ?: movie.show ?: movie.title, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Black, lineHeight = 36.sp)
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (info?.year ?: movie.year)?.let { Text(it.toString(), color = Color.White, fontSize = 15.sp) }
                    (file.resolution ?: movie.quality.takeIf { it.isNotBlank() })?.let {
                        Text(it, color = Color.White, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.12f)).padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                    if (movie.sizeBytes > 0) Text(formatBytes(movie.sizeBytes), color = Color.White, fontSize = 15.sp)
                    chatName?.let { Text(it, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                val line = listOfNotNull(
                    (info?.genres?.takeIf { it.isNotEmpty() } ?: movie.genres.takeIf { it.isNotEmpty() })?.take(3)?.joinToString(", "),
                    (info?.runtimeMinutes ?: movie.durationSeconds.takeIf { it > 0 }?.div(60))?.let(::runtimeText),
                    info?.certification,
                ).joinToString("  ·  ")
                if (line.isNotBlank()) Text(line, color = Grey, fontSize = 14.sp)
                RatingBadges(info?.ratings.orEmpty())
                Box(
                    Modifier.fillMaxWidth().padding(top = 6.dp).pressable(0.97f) { onPlay(movie) }.clip(RoundedCornerShape(28.dp)).background(Color.White).padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Glyph(Icons.Play, null, Color.Black, Modifier.size(22.dp))
                        Text(if (resume != null) "Resume from ${com.dote.relay.ui.formatTime(resume)}" else "Play", color = Color.Black, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ActionButton(Icons.Check, "Watched", on = watched) {
                        Watching.markWatched(movie, !watched)
                        watchedTick++
                    }
                    ActionButton(if (movie.key in list) Icons.Check else Icons.Plus, "Watch later", on = movie.key in list) { Watching.toggleList(movie) }
                    val downloaded by MovieDownloads.done.collectAsState()
                    val downloading by MovieDownloads.progress.collectAsState()
                    val pct = downloading[movie.key]
                    when {
                        movie.key in downloaded -> ActionButton(Icons.Downloaded, "Downloaded", on = true) {
                            MovieDownloads.remove(movie)
                            nav.notify("Download removed")
                        }
                        pct != null -> ActionButton(Icons.Download, "${(pct * 100).toInt()}%", on = true) {
                            MovieDownloads.cancel(movie)
                            nav.notify("Download cancelled")
                        }
                        else -> ActionButton(Icons.Download, "Download") {
                            MovieDownloads.start(movie)
                            nav.notify("Downloading ${formatBytes(movie.sizeBytes).takeIf { movie.sizeBytes > 0 } ?: "the film"}. You can keep using Relay.")
                        }
                    }
                    ActionButton(Icons.Share, "Open in…") { ExternalOpen.open(movie, network = false) }
                    ActionButton(Icons.Film, "Trailer") {
                        // The exact trailer when TMDB names one; otherwise a YouTube search for it.
                        val name = info?.title ?: movie.show ?: movie.title
                        val year = info?.year ?: movie.year
                        val link = info?.trailerYoutubeKey?.let { "https://www.youtube.com/watch?v=$it" }
                            ?: "https://www.youtube.com/results?search_query=" + Uri.encode("$name ${year ?: ""} trailer".trim())
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                }
                // Which copy plays: quality, codec, source, size and chat, with the other versions to switch to.
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Card).padding(14.dp)) {
                    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                listOfNotNull(file.resolution, file.codec, file.source, formatBytes(movie.sizeBytes).takeIf { movie.sizeBytes > 0 }, chatName?.let { "from $it" }).joinToString("  ·  "),
                                color = Color.White, fontSize = 14.sp,
                            )
                            Text(if (versions.size > 1) "${versions.size} versions" else "1 version", color = Grey, fontSize = 13.sp)
                        }
                        if (versions.size > 1) TextButton(onClick = { versionsOpen = !versionsOpen }) { Text(if (versionsOpen) "Done" else "Change", color = CinemaAccent) }
                    }
                    if (versionsOpen) {
                        versions.forEach { v ->
                            val d = FileNames.details(v.fileName, v.mime)
                            Text(
                                (if (v == movie) "● " else "○ ") + listOfNotNull(d.resolution ?: v.quality, d.codec, d.source, formatBytes(v.sizeBytes)).joinToString("  ·  "),
                                color = if (v == movie) CinemaRed else Color.White,
                                fontSize = 14.sp,
                                modifier = Modifier.fillMaxWidth().clickable { chosenKey = v.key; versionsOpen = false }.padding(vertical = 8.dp),
                            )
                        }
                    }
                }
                val about = info?.overview?.takeIf { it.isNotBlank() } ?: movie.caption.trim()
                if (about.isNotEmpty()) {
                    Text(about, color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp, lineHeight = 21.sp, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
                    Text(if (expanded) "Less" else "More", color = CinemaAccent, fontSize = 15.sp, modifier = Modifier.clickable { expanded = !expanded })
                }
                if (!Meta.ready) {
                    Text(
                        "Add a free OMDb or TMDB key in Movie settings to see posters, cast, descriptions and ratings.",
                        color = Grey, fontSize = 13.sp,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Card).padding(12.dp),
                    )
                }
            }
        }
        item { CastRow(info?.cast.orEmpty()) }
        item {
            Column(Modifier.padding(16.dp)) {
                Text("About", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
                info?.director?.let { Text("${if (info.tv) "Created" else "Directed"} by $it", color = Grey, fontSize = 15.sp, modifier = Modifier.padding(bottom = 10.dp)) }
                InfoLine("File name", movie.fileName)
                InfoLine("Resolution", file.resolution ?: movie.quality)
                InfoLine("Video", listOfNotNull(file.codec, file.bitDepth, file.container).joinToString("  ·  "))
                InfoLine("Audio", file.audio)
                InfoLine("Source", file.source)
                InfoLine("Size", formatBytes(movie.sizeBytes).takeIf { movie.sizeBytes > 0 })
                InfoLine("Posted", java.text.SimpleDateFormat("MMM d, yyyy", java.util.Locale.getDefault()).format(java.util.Date(movie.date * 1000L)))
                Text("Video, audio and source are read from the file name.", color = Grey, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                if (info != null) {
                    val credit = when {
                        info.source == "tmdb" && info.ratings.any { it.source != "TMDB" } -> "TMDB and OMDb"
                        info.source == "tmdb" -> "TMDB"
                        info.tvmazeId != null -> "OMDb and TVmaze"
                        else -> "OMDb"
                    }
                    Text("Details from $credit", color = Grey, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
        item {
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                ActionButton(Icons.Cast, "Cast to TV") { ExternalOpen.open(movie, network = true) }
                ActionButton(Icons.Phone, "Mirror screen") {
                    runCatching { context.startActivity(Intent("android.settings.CAST_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                if (movie.isEpisode) ActionButton(Icons.Library, "All episodes") { onShow(movie.show!!) }
                if (Meta.ready) ActionButton(Icons.Search, "Wrong match") { fixing = true }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
    if (fixing) FixMatchDialog(movie) { fixing = false; fixKey++ }
}

/**
 * A series in full: every season and episode TMDB lists, with the ones in the listener's chats
 * playable and the rest marked. Opening it also searches the movie sources for the show's name,
 * so episodes posted elsewhere turn up on their own.
 */
@Composable
private fun ShowScreen(name: String, onBack: () -> Unit, onPlay: (Movie) -> Unit) {
    val context = LocalContext.current
    val movies by MovieLibrary.movies.collectAsState()
    val positions by Watching.positions.collectAsState()
    val series = remember(movies, name) { MovieLibrary.series.firstOrNull { it.name.equals(name, true) } } ?: return
    val info = rememberInfo(series.episodes.first())
    var searching by remember { mutableStateOf(true) }
    LaunchedEffect(name) {
        runCatching { MovieLibrary.search(name) }
        searching = false
    }
    val seasons = (info?.seasons?.takeIf { it.isNotEmpty() } ?: series.seasons).sorted()
    var season by remember(seasons) { mutableStateOf(series.episodes.firstOrNull()?.season ?: seasons.first()) }
    val listed by produceState<List<EpisodeInfo>>(emptyList(), info, season) { value = info?.let { runCatching { Meta.season(it, season) }.getOrDefault(emptyList()) }.orEmpty() }
    val have = series.episodes.filter { (it.season ?: 1) == season }.associateBy { it.episode }
    // TMDB's list where there is one; otherwise just what's in the chats.
    val rows: List<Pair<EpisodeInfo?, Movie?>> =
        if (listed.isNotEmpty()) listed.map { it to have[it.episode] } + have.filterKeys { k -> listed.none { it.episode == k } }.values.map { null to it }
        else have.values.sortedBy { it.episode }.map { null to it }
    val next = series.episodes.firstOrNull { it.key in positions } ?: series.episodes.firstOrNull { !Watching.watched(it) } ?: series.episodes.first()

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Box(Modifier.fillMaxWidth().height(minOf(com.dote.relay.ui.LocalWindow.current.width / 1.6f, com.dote.relay.ui.LocalWindow.current.height * 0.6f)).background(Card)) {
                if (info?.backdrop != null) UrlImage(Meta.img("w1280", info.backdrop), Modifier.matchParentSize(), maxPx = 1280)
                else Cover(series.name, series.cover.mini, series.cover.posterFileId ?: series.cover.thumbFileId, Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Night)))
                IconButton(onClick = onBack, modifier = Modifier.statusBarsPadding().padding(8.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f))) { Glyph(Icons.Back, "Back", Color.White) }
                Box(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                    if (info?.logo != null) UrlImage(Meta.img("w500", info.logo), Modifier.fillMaxWidth(0.7f).height(80.dp), contentScale = ContentScale.Fit, maxPx = 500, placeholder = Color.Transparent)
                    else Text(info?.title ?: series.name, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Black)
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val count = series.episodes.size
                val episodes = if (count == 1) "1 episode" else "$count episodes"
                val total = if (info != null) "$episodes in your chats" else episodes
                Text(listOfNotNull(info?.year?.toString(), total, info?.certification).joinToString("  ·  "), color = Grey, fontSize = 14.sp)
                RatingBadges(info?.ratings.orEmpty())
                if (searching) Text("Looking for more episodes in your chats…", color = Grey, fontSize = 13.sp)
                Box(
                    Modifier.fillMaxWidth().pressable(0.97f) { onPlay(next) }.clip(RoundedCornerShape(28.dp)).background(Color.White).padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text((if (next.key in positions) "Resume" else "Play") + " S${next.season ?: 1} E${next.episode}", color = Color.Black, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
                info?.overview?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, lineHeight = 20.sp, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                if (seasons.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(seasons) { s ->
                            Text("Season $s", color = Color.White, fontSize = 14.sp, modifier = Modifier.clickable { season = s }.clip(RoundedCornerShape(4.dp)).background(if (s == season) CinemaRed else Card).padding(horizontal = 14.dp, vertical = 7.dp))
                        }
                    }
                }
            }
        }
        items(rows, key = { (e, m) -> "${season}:${e?.episode ?: m?.episode}:${m?.key ?: "missing"}" }) { (ep, local) ->
            val number = ep?.episode ?: local?.episode
            val progress = local?.let { positions[it.key] }?.let { (p, l) -> if (l > 0) p.toFloat() / l else null }
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().clickable(enabled = local != null) { local?.let(onPlay) }.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(140.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(4.dp)).background(Card)) {
                    if (ep?.still != null) UrlImage(Meta.img("w300", ep.still), Modifier.matchParentSize(), maxPx = 300)
                    else if (local != null) Cover(local.key, local.mini, local.thumbFileId, Modifier.matchParentSize())
                    if (local == null) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)))
                    else Glyph(Icons.Play, null, Color.White, Modifier.align(Alignment.Center).size(26.dp))
                    if (progress != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp).background(CinemaRed))
                }
                Column(Modifier.weight(1f)) {
                    Text("$number. ${ep?.name?.takeIf { it.isNotBlank() } ?: "Episode $number"}", color = if (local != null) Color.White else Grey, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (local == null) "Not in your chats yet" else listOfNotNull(ep?.runtime?.let(::runtimeText), local.quality.takeIf { it.isNotBlank() }, formatBytes(local.sizeBytes).takeIf { local.sizeBytes > 0 }).joinToString("  ·  "),
                        color = Grey, fontSize = 12.sp,
                    )
                    ep?.overview?.takeIf { it.isNotBlank() }?.let { Text(it, color = Grey, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                if (local != null) IconButton(onClick = { ExternalOpen.open(local, network = false) }) { Glyph(Icons.Share, "Open in another app", Grey, Modifier.size(20.dp)) }
            }
        }
        item { CastRow(info?.cast.orEmpty()) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

// ---- Search and My List ----

@Composable
private fun CinemaSearch(onOpen: (Movie) -> Unit) {
    val movies by MovieLibrary.movies.collectAsState()
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Movie>?>(null) }
    LaunchedEffect(query) {
        if (query.isBlank()) { found = null; return@LaunchedEffect }
        found = movies.filter { it.title.contains(query.trim(), true) || it.show?.contains(query.trim(), true) == true }
        delay(400)
        found = runCatching { MovieLibrary.search(query.trim()) }.getOrDefault(found.orEmpty())
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text("Search movies and series") },
            leadingIcon = { Glyph(Icons.Search, null, Grey) },
            singleLine = true, shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        val list = found ?: movies.take(30)
        Text(if (found == null) "Recently added" else "${list.size} results", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp))
        LazyVerticalGrid(GridCells.Adaptive(100.dp), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 120.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(list, key = { it.key }) { m -> PosterCard(PosterItem(m), Modifier.fillMaxWidth()) { onOpen(m) } }
        }
    }
}

@Composable
private fun MyListScreen(onOpen: (Movie) -> Unit) {
    val keys by Watching.myList.collectAsState()
    val movies by MovieLibrary.movies.collectAsState()
    val list = remember(keys, movies) { keys.mapNotNull { k -> movies.firstOrNull { it.key == k } } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text("My List", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(16.dp))
        if (list.isEmpty()) Text("Tap + My List on any movie or series to keep it here.", color = Grey, modifier = Modifier.padding(horizontal = 16.dp))
        LazyVerticalGrid(GridCells.Adaptive(100.dp), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 120.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(list, key = { it.key }) { m -> PosterCard(PosterItem(m), Modifier.fillMaxWidth()) { onOpen(m) } }
        }
    }
}

// ---- Settings and sources ----

@Composable
private fun CinemaSettings(onSources: () -> Unit, onChats: () -> Unit, onWho: () -> Unit, onBack: () -> Unit) {
    val folders by MovieSources.folders.collectAsState()
    val chats by MovieSources.chats.collectAsState()
    val viewers by Watching.viewers.collectAsState()
    val smart by MovieDownloads.smart.collectAsState()
    var autoplay by remember { mutableStateOf(Watching.autoplayNext) }
    var managing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())) {
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Glyph(Icons.Back, "Back") }
            Text("Movie settings", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        // Whoever is watching can reach their own Telegram chats from here.
        SettingLine("Your Telegram chats", "Browse films and series by the chat they were posted in", onChats)
        SettingLine("Movie sources", if (folders.isEmpty() && chats.isEmpty()) "All chats" else "${folders.size} folders, ${chats.size} chats", onSources)
        val tmdb by Meta.tmdbKey.collectAsState()
        val omdb by Meta.omdbKey.collectAsState()
        var keys by remember { mutableStateOf(false) }
        SettingLine(
            "Movie details and ratings",
            when {
                tmdb.isBlank() -> "Add a free TMDB key for posters, cast and descriptions"
                omdb.isBlank() -> "TMDB key set. Add an OMDb key for IMDb, Rotten Tomatoes and Metacritic"
                else -> "TMDB and OMDb keys set"
            },
        ) { keys = true }
        SettingLine("Viewers", if (viewers.size > 1) "${viewers.size} viewers, each with their own Continue watching and My List" else "Add someone else who watches on this phone") { managing = true }
        if (viewers.size > 1) SettingLine("Switch viewer", "Choose who is watching now", onWho)
        SettingToggle("Play next episode automatically", "A countdown starts near the end of an episode", autoplay) { autoplay = it; Watching.autoplayNext = it }
        SettingToggle("Smart downloads", "On Wi-Fi, downloads the next episode while you watch, and deletes downloaded episodes once you finish them", smart) { MovieDownloads.setSmart(it) }
        SettingLine("Sync watching now", "Resume films where you stopped on your other devices, through your Saved Messages") { MovieSync.soon(0) }
        SettingLine("Find movies again", "Re-reads your movie sources") { MovieLibrary.refresh() }
        SettingLine("Music settings", "Sound, downloads, sync and sign out live on the music side") { AppMode.set(AppMode.Mode.Music) }
        if (keys) KeysDialog(tmdb, omdb) { keys = false }
        if (managing) ViewersDialog { managing = false }
    }
}

@Composable
private fun SettingToggle(title: String, body: String, on: Boolean, onChange: (Boolean) -> Unit) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            Text(body, color = Grey, fontSize = 13.sp)
        }
        androidx.compose.material3.Switch(
            on, onChange,
            colors = androidx.compose.material3.SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = CinemaAccent.copy(alpha = 0.8f)),
        )
    }
}

/** Where to paste the TMDB and OMDb keys, with where to get them. Both are free. */
@Composable
private fun KeysDialog(tmdbNow: String, omdbNow: String, onDone: () -> Unit) {
    var tmdb by remember { mutableStateOf(tmdbNow) }
    var omdb by remember { mutableStateOf(omdbNow) }
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = Card,
        title = { Text("Movie details and ratings", color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("TMDB gives posters, cast, descriptions and full episode lists. Create a free account at themoviedb.org, then Settings › API, and paste the API key (v3).", color = Grey, fontSize = 13.sp)
                OutlinedTextField(tmdb, { tmdb = it.trim() }, label = { Text("TMDB API key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Optional: OMDb adds IMDb, Rotten Tomatoes and Metacritic scores. Get a free key at omdbapi.com.", color = Grey, fontSize = 13.sp)
                OutlinedTextField(omdb, { omdb = it.trim() }, label = { Text("OMDb API key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Only film titles and years are sent to these services.", color = Grey, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { Meta.setKeys(tmdb, omdb); onDone() }) { Text("Save", color = CinemaRed) } },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel", color = Grey) } },
    )
}

@Composable
private fun SettingLine(title: String, body: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, color = Color.White, fontSize = 15.sp)
        Text(body, color = Grey, fontSize = 13.sp)
    }
}

/** Which Telegram folders and chats hold movies. Changes take effect when leaving the screen. */
@Composable
fun MovieSourcesScreen() {
    val nav = LocalNav.current
    val folders by Telegram.folders.collectAsState()
    val chosenFolders by MovieSources.folders.collectAsState()
    val chosenChats by MovieSources.chats.collectAsState()
    var chats by remember { mutableStateOf<List<ChatSource>?>(null) }
    var filter by remember { mutableStateOf("") }
    var changed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { chats = runCatching { Library.chats(500) }.getOrDefault(emptyList()) }
    DisposableEffect(Unit) { onDispose { if (changed) MovieLibrary.refresh() } }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        item {
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = nav.back) { Glyph(Icons.Back, "Back") }
                Text("Movie sources", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
        item { Text("Relay looks for movies only in what you tick. With nothing ticked, every chat is used. This is separate from your music sources.", color = Grey, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp)) }
        item { Check("All chats", "Look for videos everywhere", chosenFolders.isEmpty() && chosenChats.isEmpty()) { MovieSources.useEverything(); changed = true } }
        if (folders.isNotEmpty()) {
            item { Text("Telegram folders", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp)) }
            items(folders, key = { "f" + it.id }) { f -> Check(f.name, "Every chat in this folder", f.id in chosenFolders) { MovieSources.toggleFolder(f.id); changed = true } }
        }
        item { Text("Chats and channels", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp)) }
        item {
            OutlinedTextField(filter, { filter = it }, placeholder = { Text("Find a chat") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
        val shown = chats.orEmpty().filter { filter.isBlank() || it.title.contains(filter.trim(), true) }.sortedByDescending { it.id in chosenChats }
        items(shown, key = { "c" + it.id }) { c -> Check(c.title, "Chat", c.id in chosenChats) { MovieSources.toggleChat(c.id); changed = true } }
    }
}

@Composable
private fun Check(title: String, body: String, on: Boolean, onToggle: () -> Unit) {
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(body, color = Grey, fontSize = 12.sp)
        }
        Checkbox(on, { onToggle() }, colors = CheckboxDefaults.colors(checkedColor = CinemaRed, checkmarkColor = Color.White))
    }
}
