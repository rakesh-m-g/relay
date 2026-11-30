package com.dote.relay.tv

import android.view.KeyEvent
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.dote.relay.cinema.CinemaAccent
import com.dote.relay.cinema.HomeRows
import com.dote.relay.cinema.Meta
import com.dote.relay.cinema.Movie
import com.dote.relay.cinema.MovieDownloads
import com.dote.relay.cinema.MovieLibrary
import com.dote.relay.cinema.MovieSync
import com.dote.relay.cinema.PosterItem
import com.dote.relay.cinema.Watching
import com.dote.relay.cinema.rememberInfoState
import com.dote.relay.player.TelegramDataSource
import com.dote.relay.player.movieUri
import com.dote.relay.ui.Cover
import com.dote.relay.ui.Icons
import com.dote.relay.ui.UrlImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun runtime(seconds: Int) = if (seconds >= 3600) "${seconds / 3600}h ${(seconds % 3600) / 60}m" else "${seconds / 60}m"

private fun openItem(item: PosterItem, nav: TvNav) =
    item.series?.let { nav.open(TvScreen.Show(it.name)) } ?: nav.open(TvScreen.MovieDetails(item.movie.key))

/** A tall poster: Telegram's thumbnail first, the film's real poster once it is looked up. */
@Composable
private fun Poster(item: PosterItem, width: Int = 160, focus: FocusRequester? = null, onFocus: (() -> Unit)? = null, onClick: () -> Unit) {
    val movie = item.movie
    val info = rememberInfoState(movie).info
    val positions by Watching.positions.collectAsState()
    val progress = if (item.series == null) positions[movie.key]?.let { (p, l) -> if (l > 0) p.toFloat() / l else null } else null
    Column(Modifier.width(width.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).tvClick(RoundedCornerShape(12.dp), focusRequester = focus, onFocus = onFocus, onClick = onClick).background(TvRaised)) {
            Cover(movie.key, movie.mini, movie.posterFileId ?: movie.thumbFileId, Modifier.fillMaxSize())
            info?.poster?.let { UrlImage(Meta.img("w342", it), Modifier.fillMaxSize(), maxPx = 400, placeholder = Color.Transparent) }
            progress?.let { ProgressLine(it, CinemaAccent, Modifier.align(Alignment.BottomCenter).padding(10.dp)) }
        }
        Text(item.series?.let { info?.title ?: it.name } ?: info?.title ?: movie.title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(
            if (item.series != null) "${item.series.episodes.size} episodes" else listOfNotNull((info?.year ?: movie.year)?.toString(), movie.durationSeconds.takeIf { it > 0 }?.let(::runtime)).joinToString(" · "),
            color = TvMuted, fontSize = 13.sp, maxLines = 1,
        )
    }
}

@Composable
fun TvMoviesHome() {
    val nav = LocalTvNav.current
    val data by HomeRows.data.collectAsState()
    val loading by MovieLibrary.loading.collectAsState()
    LaunchedEffect(Unit) {
        MovieLibrary.ensureLoaded()
        MovieSync.soon(1_500)
    }
    val home = data
    // The big picture at the top follows whichever poster the remote is on.
    var focused by remember { mutableStateOf<PosterItem?>(null) }
    // The row in use slides up to the same line; the others dim.
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var lockedRow by remember { mutableIntStateOf(0) }
    fun lock(r: Int) { if (r != lockedRow) { lockedRow = r; scope.launch { delay(80); runCatching { list.animateScrollToItem(r) } } } }
    val hero = focused ?: home?.featured?.firstOrNull()
    val first = remember { FocusRequester() }
    FocusFirst(first, home?.rows?.isNotEmpty())

    // The film's details stay put at the top; only the rows below scroll, so the title never slides away.
    // Keyed by film: the details lookup keeps its first answer, so each film gets a fresh one.
    Box(Modifier.fillMaxSize()) {
        if (hero != null) key(hero.movie.key) { Backdrop(hero.movie) }
        Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(200.dp).padding(top = 32.dp)) { if (hero != null) key(hero.movie.key) { HeroText(hero) } }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(bottom = 200.dp)) {
            when {
                home == null || (home.empty && loading) -> item { Box(Modifier.fillMaxWidth().padding(60.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CinemaAccent) } }
                home.empty -> item { Hint("No movies found yet. Relay looks for videos longer than five minutes in your chats. Choose which chats in Movies settings on your phone.") }
                else -> home.rows.forEachIndexed { r, row ->
                    item(key = row.kind) {
                        val dim by androidx.compose.animation.core.animateFloatAsState(if (r == lockedRow) 1f else 0.42f, androidx.compose.animation.core.tween(220), label = "row")
                        Column(Modifier.graphicsLayer { alpha = dim }) {
                            Text(row.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 48.dp, top = 12.dp, bottom = 8.dp))
                            LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                items(row.items.take(30), key = { it.series?.name ?: it.movie.key }) { item ->
                                    Poster(item, width = 128, focus = if (r == 0 && item === row.items.first()) first else null, onFocus = { focused = item; lock(r) }) { openItem(item, nav) }
                                }
                                if (row.items.size > 30) item {
                                    Box(Modifier.width(128.dp).aspectRatio(2f / 3f).tvClick { nav.open(TvScreen.MovieGrid(row.kind, row.title)) }.background(TvRaised), contentAlignment = Alignment.Center) {
                                        Text("See all\n${row.items.size}", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun Backdrop(movie: Movie) {
    val info = rememberInfoState(movie).info
    Box(Modifier.bleedLeft(RailWidth).fillMaxWidth().height(420.dp)) {
        Cover(movie.key, movie.mini, movie.posterFileId ?: movie.thumbFileId, Modifier.fillMaxSize())
        (info?.backdrop ?: info?.poster)?.let { UrlImage(Meta.img("w1280", it), Modifier.fillMaxSize(), maxPx = 1280, placeholder = Color.Transparent) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.2f), 0.6f to TvGround.copy(alpha = 0.85f), 1f to TvGround)))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to TvGround.copy(alpha = 0.9f), 0.6f to Color.Transparent)))
    }
}

@Composable
private fun HeroText(item: PosterItem) {
    val info = rememberInfoState(item.movie).info
    Column(Modifier.padding(horizontal = 48.dp).widthIn(max = 620.dp)) {
        Text(info?.title ?: item.series?.name ?: item.movie.title, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val line = listOfNotNull(
            if (item.series != null) "Series" else "Film",
            (info?.year ?: item.movie.year)?.toString(),
            info?.genres?.take(2)?.joinToString(", ")?.takeIf { it.isNotBlank() },
            info?.ratings?.firstOrNull()?.let { "${it.source} ${it.value}" },
        ).joinToString("  ·  ")
        Text(line, color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp))
        info?.overview?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = Color.White.copy(alpha = 0.75f), fontSize = 16.sp, lineHeight = 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
fun TvMovieGrid(kind: String, title: String) {
    val nav = LocalTvNav.current
    val data by HomeRows.data.collectAsState()
    val items = data?.rows?.firstOrNull { it.kind == kind }?.items.orEmpty()
    val first = remember { FocusRequester() }
    FocusFirst(first, items.isNotEmpty())
    Column(Modifier.fillMaxSize()) {
        Text(title, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(start = 48.dp, top = 36.dp, bottom = 16.dp))
        LazyVerticalGrid(GridCells.Adaptive(170.dp), contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            items(items, key = { it.series?.name ?: it.movie.key }) { item ->
                Poster(item, focus = if (item === items.first()) first else null) { openItem(item, nav) }
            }
        }
    }
}

@Composable
fun TvMovieDetails(key: String) {
    val nav = LocalTvNav.current
    val movie = remember(key) { MovieLibrary.movie(key) }
    val positions by Watching.positions.collectAsState()
    val myList by Watching.myList.collectAsState()
    val play = remember { FocusRequester() }
    FocusFirst(play)
    if (movie == null) return Hint("This film is no longer in your chats.", Modifier.padding(top = 40.dp))
    val info = rememberInfoState(movie).info
    val resume = positions[movie.key]?.first?.takeIf { it > 30_000 }
    Box(Modifier.fillMaxSize()) {
        Backdrop(movie)
        // Title, then the buttons, then the reading: everything the remote needs fits above the fold.
        Column(Modifier.padding(start = 48.dp, top = 56.dp, end = 48.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(info?.title ?: movie.title, color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 44.sp)
            val line = listOfNotNull(
                (info?.year ?: movie.year)?.toString(),
                (info?.runtimeMinutes?.times(60) ?: movie.durationSeconds.takeIf { it > 0 })?.let(::runtime),
                info?.certification,
                movie.quality.takeIf { it.isNotBlank() },
                movie.language,
            ).joinToString("  ·  ")
            Text(line, color = Color.White.copy(alpha = 0.85f), fontSize = 17.sp)
            info?.ratings?.takeIf { it.isNotEmpty() }?.let { r -> Text(r.joinToString("   ") { "${it.source} ${it.value}" }, color = CinemaAccent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            resume?.let { at ->
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.width(220.dp)) { ProgressLine(positions[movie.key]?.let { (p, l) -> if (l > 0) p.toFloat() / l else 0f } ?: 0f, CinemaAccent) }
                    Text("Stopped at ${com.dote.relay.ui.formatTime(at)}", color = TvMuted, fontSize = 14.sp)
                }
            }
            Row(Modifier.padding(top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TvButton(if (resume != null) "Resume" else "Play", Icons.Play, primary = true, focusRequester = play) { nav.playMovie(movie.key) }
                if (resume != null) TvButton("Start over", Icons.Rewind) { Watching.save(movie, 0, movie.durationSeconds * 1000L); nav.playMovie(movie.key) }
                TvButton(if (movie.key in myList) "In My List" else "My List", if (movie.key in myList) Icons.Check else Icons.Plus) { Watching.toggleList(movie) }
            }
            info?.overview?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp, lineHeight = 22.sp, maxLines = 4, overflow = TextOverflow.Ellipsis) }
            info?.genres?.takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(", "), color = TvMuted, fontSize = 15.sp) }
            info?.director?.let { Text("Director: $it", color = TvMuted, fontSize = 15.sp) }
            info?.cast?.takeIf { it.isNotEmpty() }?.let { c -> Text("Cast: " + c.take(6).joinToString(", ") { it.name }, color = TvMuted, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
fun TvShow(name: String) {
    val nav = LocalTvNav.current
    val series = remember(name) { MovieLibrary.seriesNamed(name) }
    val positions by Watching.positions.collectAsState()
    val watched by Watching.watchedKeys.collectAsState()
    if (series == null) return Hint("This series is no longer in your chats.", Modifier.padding(top = 40.dp))
    val info = rememberInfoState(series.cover).info
    var season by remember { mutableIntStateOf(series.episodes.firstOrNull { it.key in positions }?.season ?: series.seasons.first()) }
    val episodes = series.episodes.filter { (it.season ?: 1) == season }.sortedBy { it.episode ?: 0 }
    val next = series.episodes.firstOrNull { it.key in positions && it.key !in watched } ?: series.episodes.firstOrNull { it.key !in watched } ?: series.episodes.first()
    val play = remember { FocusRequester() }
    FocusFirst(play)
    Box(Modifier.fillMaxSize()) {
        Backdrop(series.cover)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 150.dp, bottom = 48.dp)) {
            item {
                Column(Modifier.padding(horizontal = 48.dp).widthIn(max = 700.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(info?.title ?: series.name, color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${series.episodes.size} episodes · ${series.seasons.size} season${if (series.seasons.size == 1) "" else "s"}", color = Color.White.copy(alpha = 0.85f), fontSize = 17.sp)
                    info?.overview?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color.White.copy(alpha = 0.8f), fontSize = 17.sp, lineHeight = 24.sp, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        TvButton(
                            (if (next.key in positions) "Resume " else "Play ") + "S${next.season ?: 1} E${next.episode ?: 1}",
                            Icons.Play, primary = true, focusRequester = play,
                        ) { nav.playMovie(next.key) }
                    }
                }
            }
            if (series.seasons.size > 1) item {
                LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(series.seasons) { s -> TvButton("Season $s", primary = s == season) { season = s } }
                }
            }
            items(episodes, key = { it.key }) { e ->
                val p = positions[e.key]?.let { (a, l) -> if (l > 0) a.toFloat() / l else null }
                Row(
                    Modifier.padding(horizontal = 40.dp, vertical = 4.dp).widthIn(max = 900.dp).fillMaxWidth()
                        .tvClick(RoundedCornerShape(12.dp), grow = 1.02f) { nav.playMovie(e.key) }
                        .background(TvRaised.copy(alpha = 0.7f)).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Box(Modifier.width(180.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
                        Cover(e.key, e.mini, e.thumbFileId, Modifier.fillMaxSize())
                        p?.let { ProgressLine(it, CinemaAccent, Modifier.align(Alignment.BottomCenter).padding(6.dp)) }
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Episode ${e.episode ?: "?"}", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                        Text(e.title, color = TvMuted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        if (e.key in watched) "Watched" else e.durationSeconds.takeIf { it > 0 }?.let(::runtime).orEmpty(),
                        color = if (e.key in watched) CinemaAccent else TvMuted, fontSize = 15.sp,
                    )
                }
            }
        }
    }
}

/**
 * A film on the whole screen with controls made for the remote: OK pauses, left and right seek,
 * and the bar turns subtitles off or picks another audio track. Where the
 * viewer stops is saved for every device, and a series moves on to the next episode by itself.
 */
@OptIn(UnstableApi::class)
@Composable
fun TvMoviePlayer(key: String, onClose: () -> Unit, onNext: (String) -> Unit) {
    val context = LocalContext.current
    val movie = remember(key) { MovieLibrary.movie(key) }
    if (movie == null) { LaunchedEffect(Unit) { onClose() }; return }
    var error by remember(key) { mutableStateOf<String?>(null) }
    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, TelegramDataSource.Factory())))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 120_000, 1_000, 2_500).setPrioritizeTimeOverSizeThresholds(true).build())
            .build()
    }
    val next = remember(key) { MovieLibrary.nextEpisode(movie) }

    fun save(sync: Boolean = false) {
        val d = player.duration
        if (d > 0) Watching.save(movie, player.currentPosition, d, sync)
    }

    BackHandler { save(sync = true); onClose() }

    DisposableEffect(Unit) {
        onDispose { player.release() }
    }
    LaunchedEffect(key) {
        player.stop()
        player.clearMediaItems()
        val current = MovieLibrary.resolve(movie)
        player.setMediaItem(MediaItem.Builder().setUri(movieUri(current.fileId, current.key)).setMediaId(current.key).build())
        player.prepare()
        val at = Watching.resumeAt(movie)
        // Nearly finished counts as finished: start again from the top.
        if (at > 0 && (movie.durationSeconds <= 0 || at < movie.durationSeconds * 1000L - 60_000)) player.seekTo(at)
        player.playWhenReady = true
        MovieDownloads.episodeStarted(current)
    }
    // Progress is kept every few seconds, so a power cut or the TV's home button loses little.
    LaunchedEffect(key) {
        while (true) {
            delay(10_000)
            if (player.isPlaying) save()
        }
    }
    DisposableEffect(key) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state != Player.STATE_ENDED) return
                Watching.save(movie, player.duration, player.duration, sync = true)
                MovieDownloads.episodeFinished(movie)
                if (next != null && Watching.autoplayNext) onNext(next.key) else onClose()
            }
            override fun onPlayerError(e: PlaybackException) {
                error = "This file couldn't be played on this TV (${e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')})."
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); save(sync = true) }
    }

    // What the controls show, read from the player a few times a second.
    var playing by remember { mutableStateOf(true) }
    var buffering by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var subsOff by remember(key) { mutableStateOf(false) }
    var audioName by remember(key) { mutableStateOf<String?>(null) }
    LaunchedEffect(key) {
        while (true) {
            playing = player.playWhenReady
            buffering = player.playbackState == Player.STATE_BUFFERING
            position = player.currentPosition
            duration = player.duration.takeIf { it > 0 } ?: 0L
            delay(400)
        }
    }

    // The controls show on any key and hide a few seconds after the last one, unless paused.
    var shown by remember { mutableStateOf(true) }
    var poked by remember { mutableIntStateOf(0) }
    LaunchedEffect(poked, playing) {
        if (!playing) { shown = true; return@LaunchedEffect }
        delay(4_000)
        shown = false
    }
    val playFocus = remember { FocusRequester() }
    val catcher = remember { FocusRequester() }
    LaunchedEffect(shown) { runCatching { if (shown) playFocus.requestFocus() else catcher.requestFocus() } }

    fun seekBy(ms: Long) { player.seekTo((player.currentPosition + ms).coerceIn(0, (duration - 1_000).coerceAtLeast(0))); poked++ }
    fun cycleAudio() {
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
        if (groups.size < 2) { audioName = groups.firstOrNull()?.mediaTrackGroup?.getFormat(0)?.let { it.label ?: it.language } ?: "Only one audio track"; return }
        val now = groups.indexOfFirst { it.isSelected }
        val pick = groups[(now + 1) % groups.size]
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(pick.mediaTrackGroup, 0)).build()
        audioName = pick.mediaTrackGroup.getFormat(0).let { it.label ?: it.language ?: "Track ${(now + 1) % groups.size + 1}" }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            poked++
            if (shown) return@onPreviewKeyEvent false
            // Hidden controls: OK pauses, the arrows seek, up and down just bring the controls back.
            when (e.nativeKeyEvent.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { player.playWhenReady = !player.playWhenReady; shown = true; true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { seekBy(-10_000); shown = true; true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { seekBy(10_000); shown = true; true }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { shown = true; true }
                else -> false
            }
        },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    this.player = player
                    useController = false
                    keepScreenOn = true
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        // Holds the remote while the controls are hidden, so its keys reach the handler above.
        Box(Modifier.size(1.dp).focusRequester(catcher).focusable())
        if (buffering && error == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = CinemaAccent)
        if (shown && error == null) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                    .padding(horizontal = 48.dp, vertical = 28.dp),
            ) {
                Text(movie.show?.let { "$it · S${movie.season ?: 1} E${movie.episode ?: 1}" } ?: movie.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(14.dp))
                ProgressLine(if (duration > 0) position.toFloat() / duration else 0f, CinemaAccent)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Text(clock(position), color = TvMuted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(clock(duration), color = TvMuted, fontSize = 14.sp)
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    TvIconButton(Icons.Rewind, "Back 10 seconds", size = 50.dp) { seekBy(-10_000) }
                    TvIconButton(if (playing) Icons.Pause else Icons.Play, if (playing) "Pause" else "Play", size = 64.dp, big = true, focusRequester = playFocus) { player.playWhenReady = !player.playWhenReady; poked++ }
                    TvIconButton(Icons.Forward, "Forward 10 seconds", size = 50.dp) { seekBy(10_000) }
                    Spacer(Modifier.width(18.dp))
                    TvButton(if (subsOff) "Subtitles off" else "Subtitles on", Icons.Subtitles) {
                        subsOff = !subsOff
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subsOff).build()
                        poked++
                    }
                    TvButton(audioName ?: "Audio", Icons.Volume) { cycleAudio(); poked++ }
                    if (next != null) TvButton("Next episode", Icons.Next) { save(sync = true); onNext(next.key) }
                }
            }
        }
        error?.let {
            Column(Modifier.align(Alignment.Center).clip(RoundedCornerShape(16.dp)).background(TvRaised).padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(it, color = Color.White, fontSize = 20.sp)
                val ok = remember { FocusRequester() }
                FocusFirst(ok)
                TvButton("Back", focusRequester = ok) { onClose() }
            }
        }
    }
}

/** "1:05:09" for films, "4:07" for anything under an hour. */
private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
