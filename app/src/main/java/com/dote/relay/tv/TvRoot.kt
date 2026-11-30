package com.dote.relay.tv

import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.animation.SizeTransform
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.cinema.AppMode
import com.dote.relay.data.Auth
import com.dote.relay.data.Downloads
import com.dote.relay.data.Follows
import com.dote.relay.data.Groups
import com.dote.relay.data.Library
import com.dote.relay.data.Likes
import com.dote.relay.data.Music
import com.dote.relay.data.Song
import com.dote.relay.data.Sync
import com.dote.relay.data.Telegram
import com.dote.relay.player.Playback
import com.dote.relay.ui.Accent
import com.dote.relay.ui.Cover
import com.dote.relay.ui.Glyph
import com.dote.relay.ui.Icons
import com.dote.relay.ui.RelayTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Every page the TV app can show. */
sealed interface TvScreen {
    data object Home : TvScreen
    data object Search : TvScreen
    data object Library : TvScreen
    data object Movies : TvScreen
    data object Settings : TvScreen
    data object NowPlaying : TvScreen
    data object Liked : TvScreen
    data object Downloads : TvScreen
    data class Playlist(val id: String) : TvScreen
    data class Artist(val key: String, val name: String) : TvScreen
    data class Mix(val id: String) : TvScreen
    data class Chat(val id: Long, val title: String) : TvScreen
    data class Group(val id: String) : TvScreen
    data class MovieDetails(val key: String) : TvScreen
    data class Show(val name: String) : TvScreen
    data class MovieGrid(val kind: String, val title: String) : TvScreen
}

/** How any TV page moves around: open a page, go back, act on a song, start a film. */
class TvNav(
    val open: (TvScreen) -> Unit,
    val back: () -> Unit,
    val songMenu: (Song) -> Unit,
    val playMovie: (String) -> Unit,
)

val LocalTvNav = staticCompositionLocalOf<TvNav> { error("No TV navigation") }

/** The width the slim menu takes; pages start just after it. */
val RailWidth = 84.dp

private val roots = listOf(TvScreen.Home, TvScreen.Search, TvScreen.Library, TvScreen.Movies, TvScreen.Settings)
private fun isMovies(s: TvScreen) = s is TvScreen.Movies || s is TvScreen.MovieDetails || s is TvScreen.Show || s is TvScreen.MovieGrid

/** The whole app on a TV: sign-in, then a slim menu floating over the page. */
@Composable
fun TvRoot() {
    RelayTheme {
        val auth by Telegram.auth.collectAsState()
        Box(Modifier.fillMaxSize().background(TvGround)) {
            if (auth != Auth.Ready) TvSignIn(auth) else TvShell()
        }
    }
}

@Composable
private fun TvShell() {
    val start = if (AppMode.mode.value == AppMode.Mode.Movies) TvScreen.Movies else TvScreen.Home
    val stack = remember { mutableStateListOf<TvScreen>(start) }
    var film by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<Song?>(null) }
    var railOpen by remember { mutableStateOf(false) }
    val railFocus = remember { roots.associateWith { FocusRequester() } }
    val screen = stack.last()
    val root = stack.first()

    fun open(s: TvScreen) { if (s != stack.last()) stack.add(s) }
    fun root(s: TvScreen) { stack.clear(); stack.add(s) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) else if (root != TvScreen.Home) root(TvScreen.Home) }

    val nav = remember { TvNav(open = ::open, back = ::back, songMenu = { menuFor = it }, playMovie = { film = it }) }

    // Movies is its own side, as on the phone: music is set aside while it is open.
    LaunchedEffect(isMovies(screen)) {
        AppMode.set(if (isMovies(screen)) AppMode.Mode.Movies else AppMode.Mode.Music)
    }
    TvStartup(onTyped = { if (root != TvScreen.Search) root(TvScreen.Search) })
    // Music handed over from a phone opens Now Playing, as if it had been started here.
    val arrived by TvLink.arrived.collectAsState()
    LaunchedEffect(arrived) { if (arrived != 0L && film == null) open(TvScreen.NowPlaying) }

    // Back walks out the way you came: through the pages, then to the menu, then Home, then out of the app.
    val showsRail = screen != TvScreen.NowPlaying
    BackHandler(enabled = film == null && menuFor == null && (stack.size > 1 || (showsRail && !railOpen) || root != TvScreen.Home)) {
        when {
            stack.size > 1 -> back()
            showsRail && !railOpen -> runCatching { railFocus.getValue(root).requestFocus() }
            else -> root(TvScreen.Home)
        }
    }

    CompositionLocalProvider(LocalTvNav provides nav) {
        // While a film plays nothing else is on screen, so the remote can't land on a page underneath.
        if (film == null) Box(Modifier.fillMaxSize()) {
            val dim by animateFloatAsState(if (railOpen) 0.5f else 1f, tween(320), label = "page")
            AnimatedContent(
                targetState = screen,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = dim },
                // No clipping, so page backgrounds can run under the menu.
                transitionSpec = { (fadeIn(tween(220)) togetherWith fadeOut(tween(140))).using(SizeTransform(clip = false)) },
                label = "tv",
            ) { s -> Box(Modifier.fillMaxSize().padding(start = if (s == TvScreen.NowPlaying) 0.dp else RailWidth)) { TvPage(s) } }
            if (showsRail) Rail(root, railFocus, railOpen, onOpen = { railOpen = it }, onSelect = ::root)
            if (showsRail) MiniPlayer(Modifier.align(Alignment.TopEnd).padding(top = 22.dp, end = 28.dp)) { open(TvScreen.NowPlaying) }
        }
        menuFor?.let { song -> SongMenu(song) { menuFor = null } }
        film?.let { key -> TvMoviePlayer(key, onClose = { film = null }, onNext = { film = it }) }
        TvLinkToasts()
    }
}

@Composable
private fun TvPage(s: TvScreen) {
    when (s) {
        TvScreen.Home -> TvHome()
        TvScreen.Search -> TvSearch()
        TvScreen.Library -> TvLibrary()
        TvScreen.Settings -> TvSettings()
        TvScreen.NowPlaying -> TvNowPlaying()
        TvScreen.Liked -> LikedPage()
        TvScreen.Downloads -> DownloadsPage()
        is TvScreen.Playlist -> PlaylistPage(s.id)
        is TvScreen.Artist -> ArtistPage(s.key, s.name)
        is TvScreen.Mix -> MixPage(s.id)
        is TvScreen.Chat -> ChatPage(s.id, s.title)
        is TvScreen.Group -> GroupPage(s.id)
        TvScreen.Movies -> TvMoviesHome()
        is TvScreen.MovieDetails -> TvMovieDetails(s.key)
        is TvScreen.Show -> TvShow(s.name)
        is TvScreen.MovieGrid -> TvMovieGrid(s.kind, s.title)
    }
}

/** What the phone does once signed in: read the chats, build the mixes, sync with other devices, wait for phones. */
@Composable
private fun TvStartup(onTyped: () -> Unit) {
    val all by Library.all.collectAsState()
    val likes by Likes.ids.collectAsState()
    val follows by Follows.artists.collectAsState()
    LaunchedEffect(Unit) {
        Downloads.watch()
        Sync.soon(2_000)
        TvLink.startTv()
        runCatching { Library.loadMe() }
        runCatching { Library.refreshRecent() }
        Library.startIndexing()
    }
    // Text typed on a phone opens Search with it.
    val typed by TvLink.typed.collectAsState()
    LaunchedEffect(typed) { if (typed != null) onTyped() }
    LaunchedEffect(all, likes, follows) {
        delay(400) // the index grows in bursts; wait for it to settle
        withContext(Dispatchers.Default) {
            Music.refreshMixes(all)
            val titles = runCatching { Library.chatTitles(all.map { it.chatId }.distinct()) }.getOrDefault(emptyMap())
            Groups.refresh(all, titles)
        }
    }
}

/**
 * The menu: icons floating on the page with no panel behind them. When the remote reaches it a
 * soft shadow washes in from the left edge and fades into the picture, and the labels drift out.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun Rail(root: TvScreen, focus: Map<TvScreen, FocusRequester>, open: Boolean, onOpen: (Boolean) -> Unit, onSelect: (TvScreen) -> Unit) {
    val shade by animateFloatAsState(if (open) 1f else 0f, tween(420), label = "shade")
    val width by animateDpAsState(if (open) 250.dp else RailWidth, tween(300), label = "rail")
    Box(Modifier.fillMaxHeight().width(520.dp).graphicsLayer { alpha = 1f }) {
        // The shade: a soft dark glow from the left edge, no edge of its own.
        Box(
            Modifier.fillMaxHeight().width(520.dp).graphicsLayer { alpha = shade; translationX = (1f - shade) * -80f }
                .drawBehind {
                    drawRect(
                        Brush.radialGradient(
                            0f to TvGround.copy(alpha = 0.97f), 0.35f to TvGround.copy(alpha = 0.85f), 0.65f to TvGround.copy(alpha = 0.4f), 1f to Color.Transparent,
                            center = Offset(0f, size.height / 2), radius = size.width,
                        ),
                    )
                },
        )
        Column(
            Modifier.fillMaxHeight().width(width).padding(start = 18.dp, top = 26.dp, bottom = 18.dp).onFocusChanged { onOpen(it.hasFocus) }
                // Coming in from the page always lands on the page you're on.
                .focusProperties { enter = { focus.getValue(root) } }.focusGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(Modifier.padding(start = 9.dp, bottom = 18.dp).size(30.dp).clip(CircleShape).background(Accent), contentAlignment = Alignment.Center) {
                Glyph(Icons.Play, null, Color.Black, Modifier.size(16.dp))
            }
            roots.forEachIndexed { i, s ->
                val (icon, label) = when (s) {
                    TvScreen.Home -> Icons.Home to "Home"
                    TvScreen.Search -> Icons.Search to "Search"
                    TvScreen.Library -> Icons.Library to "Your Library"
                    TvScreen.Movies -> Icons.Film to "Movies"
                    else -> Icons.Settings to "Settings"
                }
                RailItem(icon, label, here = root == s, open = open, delayMs = i * 30, accent = if (s == TvScreen.Movies) com.dote.relay.cinema.CinemaAccent else Accent, focus = focus.getValue(s)) { onSelect(s) }
            }
        }
    }
}

@Composable
private fun RailItem(icon: ImageVector, label: String, here: Boolean, open: Boolean, delayMs: Int, accent: Color, focus: FocusRequester, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val glow by animateFloatAsState(if (focused) 1f else 0f, tween(260), label = "glow")
    val grow by animateFloatAsState(if (focused) 1.18f else 1f, tween(260), label = "grow")
    val shown by animateFloatAsState(if (open) 1f else 0f, tween(260, delayMillis = if (open) delayMs else 0), label = "label")
    val tint = when {
        focused -> Color.White
        here -> Color.White.copy(alpha = 0.9f)
        else -> Color.White.copy(alpha = 0.55f)
    }
    Row(
        Modifier.height(48.dp).widthIn(min = 48.dp)
            // A soft glow behind the focused item instead of a box around it.
            .drawBehind {
                if (glow > 0f) drawCircle(
                    Brush.radialGradient(listOf(Color.White.copy(alpha = 0.16f * glow), Color.Transparent), center = Offset(size.height / 2, size.height / 2), radius = size.height * 1.4f),
                    radius = size.height * 1.4f, center = Offset(size.height / 2, size.height / 2),
                )
            }
            .focusRequester(focus)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Box(contentAlignment = Alignment.BottomCenter) {
            Glyph(icon, null, tint, Modifier.size(24.dp).graphicsLayer { scaleX = grow; scaleY = grow })
            // The page you're on: a small dot in its colour under the icon.
            if (here) Box(Modifier.offset(y = 9.dp).size(4.dp).clip(CircleShape).background(accent))
        }
        if (open || shown > 0f) Text(
            label, color = tint, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            modifier = Modifier.graphicsLayer { alpha = shown; translationX = (1f - shown) * -24f },
        )
    }
}

/**
 * The playing song at the top right of every page, one press up from the first row. When music
 * is playing on a linked phone instead, it says so, and OK brings that music here.
 */
@Composable
private fun MiniPlayer(modifier: Modifier, onOpen: () -> Unit) {
    val player by Playback.ui.collectAsState()
    val phone by TvLink.phone.collectAsState()
    val song = player.songId?.let(Library::song)
    val away = phone?.takeIf { it.playing && (song == null || !player.wantsPlay) }
    if (song == null && away == null) return
    Row(
        modifier.widthIn(max = 340.dp).tvClick(RoundedCornerShape(26.dp), grow = 1.05f) { if (away != null) TvLink.takeOver() else onOpen() }
            .background(TvRaised.copy(alpha = 0.85f)).padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (away != null) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(Accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Glyph(Icons.Phone, null, Accent, Modifier.size(18.dp))
            }
            Column {
                Text("On ${away.deviceName}", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(away.title, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else if (song != null) {
            Cover(song.id, song.miniThumbnail, song.thumbnailFileId, Modifier.size(36.dp).clip(CircleShape))
            Column {
                Text(if (player.wantsPlay) "Playing" else "Paused", color = if (player.wantsPlay) Accent else TvMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(song.title, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** What a linked phone just did, said briefly at the bottom of the TV. */
@Composable
private fun TvLinkToasts() {
    val note by TvLink.note.collectAsState()
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(note) {
        val n = note ?: return@LaunchedEffect
        shown = n.text
        delay(3_500)
        shown = null
    }
    val alpha by animateFloatAsState(if (shown != null) 1f else 0f, tween(300), label = "toast")
    if (alpha > 0f) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier.padding(bottom = 28.dp).graphicsLayer { this.alpha = alpha }.clip(RoundedCornerShape(26.dp)).background(TvRaised.copy(alpha = 0.95f))
                .padding(start = 8.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(Accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Glyph(Icons.Phone, null, Accent, Modifier.size(16.dp))
            }
            Text(shown.orEmpty(), color = Color.White, fontSize = 15.sp)
        }
    }
}
