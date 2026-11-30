package com.dote.relay.cinema

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.dote.relay.data.Groups
import com.dote.relay.data.Library
import com.dote.relay.data.Telegram
import com.dote.relay.data.value
import dev.g000sha256.tdl.dto.ChatList
import dev.g000sha256.tdl.dto.ChatListFolder
import dev.g000sha256.tdl.dto.ChatListMain
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessageVideo
import dev.g000sha256.tdl.dto.SearchMessagesFilter
import dev.g000sha256.tdl.dto.SearchMessagesFilterDocument
import dev.g000sha256.tdl.dto.SearchMessagesFilterVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Which of the app's two faces is showing: music, or movies and series. */
object AppMode {
    enum class Mode { Music, Movies }

    private lateinit var prefs: SharedPreferences
    private val _mode = MutableStateFlow(Mode.Music)
    val mode: StateFlow<Mode> = _mode.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("relay.mode", Context.MODE_PRIVATE)
        _mode.value = if (prefs.getBoolean("movies", false)) Mode.Movies else Mode.Music
    }

    /** Where on screen the switch was tapped, in window pixels: the circle that reveals the other side grows from here. */
    var origin: androidx.compose.ui.geometry.Offset? = null

    fun set(mode: Mode) {
        if (mode == _mode.value) return
        // Each side behaves like its own app: entering Movies stops music outright (queue saved),
        // and leaving brings the queue back, paused.
        if (mode == Mode.Movies) com.dote.relay.player.Playback.parkForMovies() else com.dote.relay.player.Playback.unparkAfterMovies()
        _mode.value = mode
        prefs.edit().putBoolean("movies", mode == Mode.Movies).apply()
    }

    fun toggle() = set(if (_mode.value == Mode.Music) Mode.Movies else Mode.Music)

    /** Switches from a tap at [from], so the reveal starts under the finger. */
    fun switchFrom(from: androidx.compose.ui.geometry.Offset?) {
        origin = from
        toggle()
    }
}

/** Telegram folders and chats to look in for videos. Nothing chosen means every chat. Kept apart from music sources. */
object MovieSources {
    private lateinit var prefs: SharedPreferences
    private val _folders = MutableStateFlow<Set<Int>>(emptySet())
    val folders: StateFlow<Set<Int>> = _folders.asStateFlow()
    private val _chats = MutableStateFlow<Set<Long>>(emptySet())
    val chats: StateFlow<Set<Long>> = _chats.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("relay.movieSources", Context.MODE_PRIVATE)
        _folders.value = prefs.getStringSet("folders", emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()
        _chats.value = prefs.getStringSet("chats", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    }

    fun toggleFolder(id: Int) { _folders.update { if (id in it) it - id else it + id }; save() }
    fun toggleChat(id: Long) { _chats.update { if (id in it) it - id else it + id }; save() }
    fun useEverything() { _folders.value = emptySet(); _chats.value = emptySet(); save() }

    private fun save() = prefs.edit()
        .putStringSet("folders", _folders.value.map(Int::toString).toSet())
        .putStringSet("chats", _chats.value.map(Long::toString).toSet())
        .apply()
}

/** A video in the listener's chats: a film, or one episode of a series. */
data class Movie(
    val chatId: Long,
    val messageId: Long,
    val fileId: Int,
    val title: String,
    val year: Int?,
    val durationSeconds: Int,
    val height: Int,
    val sizeBytes: Long,
    val caption: String,
    val thumbFileId: Int?,
    val mini: ByteArray?,
    val posterFileId: Int?,
    val date: Int,
    val show: String?,
    val season: Int?,
    val episode: Int?,
    val genres: List<String>,
    val language: String?,
    /** The file's own name, which carries codec, source and audio details. */
    val fileName: String = "",
    val mime: String = "",
) {
    val key: String get() = "$chatId:$messageId"
    val isEpisode: Boolean get() = show != null
    override fun equals(other: Any?) = other is Movie && other.key == key
    override fun hashCode() = key.hashCode()

    /** "4K", "1080p", "720p" or "SD", from the picture height or the file name. */
    val quality: String get() = when {
        height >= 2000 -> "4K"
        height >= 1000 -> "1080p"
        height >= 700 -> "720p"
        height > 0 -> "SD"
        else -> ""
    }
}

/** A series: every episode found for one show, ordered by season and episode. */
data class Series(val name: String, val episodes: List<Movie>) {
    val seasons: List<Int> get() = episodes.mapNotNull { it.season }.distinct().sorted().ifEmpty { listOf(1) }
    val cover: Movie get() = episodes.firstOrNull { it.posterFileId != null } ?: episodes.first()
}

/**
 * Turns file names and captions into clean titles. Pure, so it can be unit tested.
 *
 * "Some.Movie.2023.1080p.WEB-DL.x264-@channel.mkv" becomes "Some Movie" (2023);
 * "Show.Name.S02E05.720p.mkv" becomes episode 5 of season 2 of "Show Name".
 */
object TitleParser {
    private val EPISODE = listOf(
        Regex("""(?i)\bS(\d{1,2})\s*[._ -]?\s*E[Pp]?(\d{1,3})\b"""),
        Regex("""(?i)\b(\d{1,2})x(\d{2,3})\b"""),
        Regex("""(?i)\bSeason\s*(\d{1,2}).{0,12}?Episode\s*(\d{1,3})\b"""),
    )
    private val GENERIC = Regex("""(?i)^(video|vid|img|mov|file|document|telegram|movie)[_ -]?\d""")
    private val EPISODE_ONLY =Regex("""(?i)\b(?:Ep|Episode|EP)\.?\s*(\d{1,3})\b""")
    private val YEAR = Regex("""(?<![0-9])(19[3-9]\d|20[0-4]\d)(?![0-9])""")
    private val NOISE = Regex(
        """(?i)\b(2160p|1080p|720p|480p|360p|4k|uhd|hdr|10bit|x264|x265|h\.?264|h\.?265|hevc|avc|web[- .]?dl|webrip|web|bluray|blu[- .]?ray|brrip|bdrip|dvdrip|hdrip|hdtv|camrip|cam|predvd|hq|esub|esubs|subs?|dual[- .]?audio|multi|aac\d?(\.\d)?|ddp?\d?(\.\d)?|dd5\.1|5\.1|atmos|proper|repack|uncut|extended|org|line)\b.*$""",
    )
    private val HANDLE = Regex("""@\w+|\b(?:www\.)?\S+\.(?:com|net|in|org|me|tv|cc|lol)\b|\bt\.me/\S+""", RegexOption.IGNORE_CASE)

    fun clean(raw: String): String =
        raw.replace(Regex("""(?i)\.(mkv|mp4|avi|webm|m4v|mov|ts|m2ts)$"""), "")
            .replace(HANDLE, " ")
            .replace(Regex("""[._]+"""), " ")
            // Brackets escaped in full: Android's regex engine rejects a bare "}" that desktop Java accepts.
            .replace(Regex("""\[[^\]]*\]|\{[^\}]*\}"""), " ")
            .replace(NOISE, " ")
            // A year in brackets, as in "Dark (2017)", is read separately and kept out of the name.
            .replace(Regex("""[(\[]\s*(19|20)\d\d\s*[)\]]"""), " ")
            .replace(Regex("""\(\s*\)"""), " ")
            .replace(Regex("""\s+-\s*$|^\s*-\s+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '|', ':', '(')

    data class Parsed(val title: String, val year: Int?, val show: String?, val season: Int?, val episode: Int?)

    fun parse(fileName: String, caption: String): Parsed {
        // A short first caption line is usually the title; long ones are descriptions.
        val firstLine = caption.lineSequence().map { it.trim() }.firstOrNull { it.isNotBlank() && !it.startsWith("http") }
            ?.takeIf { it.length in 2..80 }
        // Names like "video_2024-03-01.mp4" or "VID_20240301" say nothing; the caption knows better.
        val generic = GENERIC.containsMatchIn(fileName) || fileName.count { it.isLetter() } < 3
        val usable = fileName.takeIf { it.isNotBlank() && !(generic && firstLine != null) }
        val source = listOfNotNull(usable, firstLine).firstOrNull { name ->
            EPISODE.any { it.containsMatchIn(name) } || YEAR.containsMatchIn(name)
        } ?: usable ?: firstLine ?: fileName.ifBlank { "Untitled" }

        for (re in EPISODE) {
            val m = re.find(source) ?: continue
            val show = clean(source.substring(0, m.range.first)).ifBlank { clean(firstLine ?: "") }
            if (show.isNotBlank()) return Parsed(show, YEAR.find(source)?.value?.toInt(), show, m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }
        EPISODE_ONLY.find(source)?.let { m ->
            val show = clean(source.substring(0, m.range.first))
            if (show.isNotBlank()) return Parsed(show, null, show, 1, m.groupValues[1].toInt())
        }
        val year = YEAR.find(source)
        val title = clean(if (year != null && year.range.first > 0) source.substring(0, year.range.first) else source)
        return Parsed(title.ifBlank { clean(source) }.ifBlank { "Untitled" }, year?.value?.toInt(), null, null, null)
    }

    private val GENRES = linkedMapOf(
        "Action" to listOf("action", "fight", "war"),
        "Comedy" to listOf("comedy", "funny", "comic"),
        "Horror" to listOf("horror", "ghost", "haunted"),
        "Thriller" to listOf("thriller", "suspense", "mystery"),
        "Romance" to listOf("romance", "romantic", "love"),
        "Drama" to listOf("drama"),
        "Crime" to listOf("crime", "gangster", "heist", "mafia"),
        "Sci-fi" to listOf("sci-fi", "scifi", "science", "space", "alien"),
        "Fantasy" to listOf("fantasy", "magic"),
        "Animation" to listOf("animation", "animated", "anime", "cartoon"),
        "Family" to listOf("family", "kids"),
        "Documentary" to listOf("documentary", "docuseries"),
        "Adventure" to listOf("adventure"),
    )

    /** Genres named in a caption, such as "Genre: Action, Thriller". */
    fun genres(text: String): List<String> {
        val words = text.lowercase().split(Regex("""[^\p{L}\p{N}-]+""")).toSet()
        return GENRES.filter { (_, keys) -> keys.any { it in words } }.keys.toList()
    }
}

/**
 * Where each video was left off, what has been watched, and My List, kept separately for each
 * person who watches on this phone. The first viewer uses the original storage keys, so nothing
 * saved before viewers existed is lost. Every change carries a time, so another device's copy can
 * be merged in (see MovieSync) with the newest action winning.
 */
object Watching {
    data class Viewer(val id: String, val name: String)

    /** Everything one viewer has, in the form that is saved and synced. */
    data class ViewerData(
        /** Movie key to (position, length, when saved). */
        val positions: Map<String, Triple<Long, Long, Long>> = emptyMap(),
        /** Movie key to when it was finished. */
        val watched: Map<String, Long> = emptyMap(),
        /** My List, newest first. */
        val list: List<String> = emptyList(),
        val listAdded: Map<String, Long> = emptyMap(),
        val listRemoved: Map<String, Long> = emptyMap(),
    )

    const val MAIN = "main"
    private lateinit var prefs: SharedPreferences

    private val _viewers = MutableStateFlow<List<Viewer>>(emptyList())
    val viewers: StateFlow<List<Viewer>> = _viewers.asStateFlow()
    private val _viewer = MutableStateFlow(MAIN)
    val viewer: StateFlow<String> = _viewer.asStateFlow()

    private val _positions = MutableStateFlow<Map<String, Pair<Long, Long>>>(emptyMap())
    /** Movie key to (position, length) in milliseconds, for the current viewer. */
    val positions: StateFlow<Map<String, Pair<Long, Long>>> = _positions.asStateFlow()
    private val _list = MutableStateFlow<List<String>>(emptyList())
    val myList: StateFlow<List<String>> = _list.asStateFlow()
    private val _watched = MutableStateFlow<Map<String, Long>>(emptyMap())
    val watchedKeys: StateFlow<Map<String, Long>> = _watched.asStateFlow()

    private var data = ViewerData()

    /** Called after a change worth sending to other devices. */
    var onChange: (() -> Unit)? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences("relay.watching", Context.MODE_PRIVATE)
        _viewers.value = prefs.getString("viewers", "").orEmpty().lines().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size == 2 && parts[0].isNotBlank()) Viewer(parts[0], parts[1]) else null
        }.ifEmpty { listOf(Viewer(MAIN, "You")) }
        _viewer.value = prefs.getString("viewer", MAIN)!!.takeIf { id -> _viewers.value.any { it.id == id } } ?: MAIN
        load()
    }

    private fun key(name: String, viewer: String = _viewer.value) = if (viewer == MAIN) name else "v:$viewer:$name"

    private fun stamps(text: String?): Map<String, Long> = text.orEmpty().lines().mapNotNull { line ->
        val parts = line.split('\t')
        parts.getOrNull(1)?.toLongOrNull()?.let { parts[0] to it }
    }.toMap()

    private fun stampsText(map: Map<String, Long>) = map.entries.joinToString("\n") { "${it.key}\t${it.value}" }

    fun read(viewer: String): ViewerData {
        val positions = prefs.getString(key("positions", viewer), "").orEmpty().lines().mapNotNull { line ->
            val parts = line.split('\t')
            val at = parts.getOrNull(1)?.toLongOrNull()
            val length = parts.getOrNull(2)?.toLongOrNull()
            if (parts.size >= 3 && at != null && length != null) parts[0] to Triple(at, length, parts.getOrNull(3)?.toLongOrNull() ?: 0L) else null
        }.toMap()
        val watched = HashMap(stamps(prefs.getString(key("watched", viewer), null)))
        // Older copies marked each finished film with its own flag.
        if (viewer == MAIN) prefs.all.keys.filter { it.startsWith("watched:") }.forEach { watched.putIfAbsent(it.removePrefix("watched:"), 1L) }
        return ViewerData(
            positions = positions,
            watched = watched,
            list = prefs.getString(key("list", viewer), "").orEmpty().lines().filter { it.isNotBlank() },
            listAdded = stamps(prefs.getString(key("listAdded", viewer), null)),
            listRemoved = stamps(prefs.getString(key("listRemoved", viewer), null)),
        )
    }

    fun write(viewer: String, d: ViewerData) {
        prefs.edit()
            .putString(key("positions", viewer), d.positions.entries.joinToString("\n") { "${it.key}\t${it.value.first}\t${it.value.second}\t${it.value.third}" })
            .putString(key("watched", viewer), stampsText(d.watched))
            .putString(key("list", viewer), d.list.joinToString("\n"))
            .putString(key("listAdded", viewer), stampsText(d.listAdded))
            .putString(key("listRemoved", viewer), stampsText(d.listRemoved))
            .apply()
        if (viewer == _viewer.value) load()
    }

    private fun load() {
        data = read(_viewer.value)
        publish()
    }

    private fun publish() {
        _positions.value = data.positions.mapValues { it.value.first to it.value.second }
        _list.value = data.list
        _watched.value = data.watched
    }

    private fun commit(d: ViewerData, sync: Boolean = true) {
        data = d
        publish()
        write(_viewer.value, d)
        if (sync) onChange?.invoke()
    }

    // ---- Viewers ----

    fun choose(id: String) {
        if (_viewers.value.none { it.id == id }) return
        _viewer.value = id
        prefs.edit().putString("viewer", id).apply()
        load()
    }

    fun addViewer(name: String): Viewer {
        val v = Viewer("v" + System.currentTimeMillis().toString(36), name.trim().ifBlank { "Viewer" }.replace('\t', ' ').replace('\n', ' '))
        setViewers(_viewers.value + v)
        return v
    }

    fun renameViewer(id: String, name: String) = setViewers(_viewers.value.map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }.replace('\t', ' ').replace('\n', ' ')) else it })

    fun removeViewer(id: String) {
        if (id == MAIN) return
        setViewers(_viewers.value.filter { it.id != id })
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith("v:$id:") }.forEach(edit::remove)
        edit.apply()
        if (_viewer.value == id) choose(MAIN)
    }

    fun setViewers(list: List<Viewer>) {
        val merged = (listOf(list.firstOrNull { it.id == MAIN } ?: _viewers.value.firstOrNull { it.id == MAIN } ?: Viewer(MAIN, "You")) + list.filter { it.id != MAIN }).distinctBy { it.id }
        _viewers.value = merged
        prefs.edit().putString("viewers", merged.joinToString("\n") { "${it.id}\t${it.name}" }).apply()
        onChange?.invoke()
    }

    // ---- Progress, watched, My List ----

    fun save(movie: Movie, position: Long, length: Long, sync: Boolean = false) {
        if (length <= 0) return
        val now = System.currentTimeMillis()
        // Within the last 3% counts as finished, and drops out of Continue Watching.
        val done = position >= length * 0.97
        commit(
            data.copy(
                positions = if (done) data.positions - movie.key else data.positions + (movie.key to Triple(position, length, now)),
                watched = if (done) data.watched + (movie.key to now) else data.watched,
            ),
            sync = sync || done,
        )
    }

    fun markWatched(movie: Movie, on: Boolean) {
        val now = System.currentTimeMillis()
        commit(data.copy(watched = if (on) data.watched + (movie.key to now) else data.watched - movie.key, positions = if (on) data.positions - movie.key else data.positions))
        if (!on && _viewer.value == MAIN) prefs.edit().remove("watched:${movie.key}").apply()
    }

    fun resumeAt(movie: Movie): Long = _positions.value[movie.key]?.first ?: 0L

    /** Continue watching, the most recently watched first. */
    fun resumeOrder(): List<String> = data.positions.entries.sortedByDescending { it.value.third }.map { it.key }

    fun progress(movie: Movie): Float? = _positions.value[movie.key]?.let { (p, l) -> if (l > 0) p.toFloat() / l else null }

    fun watched(movie: Movie) = movie.key in _watched.value

    fun toggleList(movie: Movie) {
        val now = System.currentTimeMillis()
        val inList = movie.key in data.list
        commit(
            if (inList) data.copy(list = data.list - movie.key, listRemoved = data.listRemoved + (movie.key to now))
            else data.copy(list = listOf(movie.key) + data.list, listAdded = data.listAdded + (movie.key to now)),
        )
    }

    // ---- Per-show memory and player preferences (shared by every viewer) ----

    /** Where a show's intro starts and ends, learned from the viewer skipping it once. */
    fun intro(show: String): Pair<Long, Long>? = prefs.getString("intro:" + show.lowercase(), null)?.split('\t')?.let { p ->
        val a = p.getOrNull(0)?.toLongOrNull(); val b = p.getOrNull(1)?.toLongOrNull()
        if (a != null && b != null && b > a) a to b else null
    }

    fun setIntro(show: String, start: Long, end: Long) = prefs.edit().putString("intro:" + show.lowercase(), "$start\t$end").apply()

    var autoplayNext: Boolean
        get() = prefs.getBoolean("autoplayNext", true)
        set(on) = prefs.edit().putBoolean("autoplayNext", on).apply()

    var subtitleSize: Int
        get() = prefs.getInt("subtitleSize", 20)
        set(sp) = prefs.edit().putInt("subtitleSize", sp.coerceIn(12, 40)).apply()
}
/**
 * Every film and episode found in the movie sources. Videos come from Telegram's video search and
 * from video files sent as documents; clips under five minutes are left out.
 */
object MovieLibrary {
    private const val MIN_SECONDS = 300
    private val VIDEO_EXT = setOf("mkv", "mp4", "avi", "webm", "m4v", "mov", "ts", "m2ts")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private val _movies = MutableStateFlow<List<Movie>>(emptyList())
    val movies: StateFlow<List<Movie>> = _movies.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    fun movie(key: String): Movie? = index().byKey[key]

    /** Every series, one entry per episode: when an episode is posted several times, its best copy stands for it. */
    val series: List<Series> get() = index().series

    fun seriesNamed(name: String): Series? = index().seriesByName[name.lowercase()]

    /**
     * The film as its message is now: Telegram's number for the file is checked against the
     * message itself, so a saved list can never point Play, Download or VLC at a different file.
     * Without a connection the saved film is used as it is.
     */
    suspend fun resolve(movie: Movie): Movie = withContext(Dispatchers.IO) {
        val message = runCatching { Telegram.client.getMessage(chatId = movie.chatId, messageId = movie.messageId).value() }.getOrNull()
            ?: return@withContext movie
        val id = when (val c = message.content) {
            is MessageVideo -> c.video.video.id
            is MessageDocument -> c.document.document.id
            else -> return@withContext movie
        }
        if (id == movie.fileId) return@withContext movie
        Log.w(TAG, "file number for ${movie.key} changed from ${movie.fileId} to $id; using the message's")
        val fixed = movie.copy(fileId = id)
        _movies.update { list -> list.map { if (it.key == fixed.key) fixed else it } }
        saveCacheSoon()
        fixed
    }

    /** The episode after [movie] in its series, if there is one. */
    fun nextEpisode(movie: Movie): Movie? {
        val eps = movie.show?.let(::seriesNamed)?.episodes ?: return null
        val at = eps.indexOfFirst { (it.season ?: 1) == (movie.season ?: 1) && it.episode == movie.episode }
        return if (at >= 0) eps.getOrNull(at + 1) else null
    }

    // ---- Copies of the same title ----

    private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")
    private fun norm(s: String) = s.lowercase().replace(NON_WORD, " ").trim()

    /** Copies of the same film share this; so do copies of the same episode. */
    private fun stackKey(m: Movie): String =
        if (m.isEpisode) "e|" + norm(m.show!!) + "|" + (m.season ?: 1) + "|" + m.episode
        else "f|" + norm(m.title) + "|" + (m.year ?: "")

    /** The copy to show and play first: the sharpest picture, then the largest file. */
    private fun best(copies: List<Movie>): Movie = copies.maxWith(compareBy<Movie>({ it.height }, { it.sizeBytes }))

    private fun distinctCopies(copies: List<Movie>) = copies.distinctBy { if (it.sizeBytes > 0) "s${it.sizeBytes}" else it.key }

    /**
     * Everything derived from the list, worked out once per list instead of on every call. The
     * screens ask for versions, series and stacks constantly while scrolling; before this, each
     * question went through the whole library again.
     */
    private class Index(val list: List<Movie>) {
        val byKey: Map<String, Movie> = list.associateBy { it.key }
        val stackOf: Map<String, String> = list.associate { it.key to stackKey(it) }
        val versions: Map<String, List<Movie>> = list.groupBy { stackOf.getValue(it.key) }.mapValues { (_, copies) ->
            distinctCopies(copies).sortedWith(compareByDescending<Movie> { it.height }.thenByDescending { it.sizeBytes })
        }
        val films: List<Pair<Movie, Int>> = versions.filterKeys { it.startsWith("f|") }.values
            .map { v -> v.first() to v.size }.sortedByDescending { it.first.date }
        val series: List<Series> = list.filter { it.isEpisode }.groupBy { it.show!!.lowercase() }
            .map { (_, eps) ->
                val one = eps.groupBy { (it.season ?: 1) to it.episode }.values.map(::best)
                Series(eps.first().show!!, one.sortedWith(compareBy<Movie>({ it.season ?: 1 }, { it.episode ?: 0 })))
            }
            .sortedByDescending { s -> s.episodes.maxOf { it.date } }
        val seriesByName: Map<String, Series> = series.associateBy { it.name.lowercase() }
    }

    @Volatile private var cached: Index? = null

    private fun index(list: List<Movie> = _movies.value): Index {
        cached?.let { if (it.list === list) return it }
        return Index(list).also { if (list === _movies.value) cached = it }
    }

    /**
     * Every version of [movie] worth offering, best first. Exact copies (the same file size, so the
     * same file posted twice) are dropped; ones that differ in quality, codec or subtitles stay.
     */
    fun versionsOf(movie: Movie): List<Movie> {
        val i = index()
        return i.versions[i.stackOf[movie.key] ?: stackKey(movie)] ?: listOf(movie)
    }

    /** Films with each title shown once, as its best copy, paired with how many versions it has. */
    fun stackedFilms(movies: List<Movie>): List<Pair<Movie, Int>> = index(movies).films

    // ---- Kept on the phone between launches ----

    private var cacheFile: File? = null

    /** Loads the list saved last time, so Movies opens full straight away while a fresh scan runs. */
    fun init(context: Context) {
        cacheFile = File(context.filesDir, "movies-index.json")
        scope.launch {
            val saved = runCatching { readCache() }.onFailure { Log.w(TAG, "cache unreadable", it) }.getOrNull().orEmpty()
            if (saved.isNotEmpty()) _movies.update { now -> if (now.isEmpty()) saved else now }
        }
    }

    private fun readCache(): List<Movie> {
        val f = cacheFile?.takeIf { it.exists() } ?: return emptyList()
        val a = JSONArray(f.readText())
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            fun int(n: String) = if (o.isNull(n) || !o.has(n)) null else o.getInt(n)
            Movie(
                o.getLong("c"), o.getLong("m"), o.getInt("f"), o.getString("t"), int("y"), o.optInt("d"), o.optInt("h"), o.optLong("s"),
                o.optString("cap"), null, o.optString("mini").takeIf { it.isNotEmpty() }?.let { android.util.Base64.decode(it, android.util.Base64.NO_WRAP) },
                // Thumbnail file numbers go stale between launches like any other; the scan brings fresh ones.
                null, o.optInt("dt"), o.optString("show").takeIf { it.isNotEmpty() }, int("se"), int("ep"),
                o.optJSONArray("g")?.let { g -> (0 until g.length()).map(g::getString) }.orEmpty(), o.optString("lang").takeIf { it.isNotEmpty() },
                fileName = o.optString("fn"), mime = o.optString("mime"),
            )
        }
    }

    private var saveJob: Job? = null

    private fun saveCacheSoon() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(3_000)
            val a = JSONArray()
            _movies.value.forEach { m ->
                a.put(
                    JSONObject().put("c", m.chatId).put("m", m.messageId).put("f", m.fileId).put("t", m.title).put("y", m.year)
                        .put("d", m.durationSeconds).put("h", m.height).put("s", m.sizeBytes).put("cap", m.caption.take(600)).put("th", m.thumbFileId)
                        .put("mini", m.mini?.let { android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) } ?: "")
                        .put("p", m.posterFileId).put("dt", m.date).put("show", m.show ?: "").put("se", m.season).put("ep", m.episode)
                        .put("g", JSONArray(m.genres)).put("lang", m.language ?: "").put("fn", m.fileName).put("mime", m.mime),
                )
            }
            runCatching {
                val f = cacheFile ?: return@runCatching
                val tmp = File(f.path + ".part").apply { writeText(a.toString()) }
                tmp.renameTo(f)
            }
        }
    }

    /** What the last scan saw, so an empty Home can say why instead of just being empty. */
    data class ScanReport(
        val seen: Int = 0,
        val added: Int = 0,
        val short: Int = 0,
        val protected: Int = 0,
        val notVideo: Int = 0,
        val errors: List<String> = emptyList(),
    )

    private val _report = MutableStateFlow(ScanReport())
    val report: StateFlow<ScanReport> = _report.asStateFlow()

    private fun note(block: (ScanReport) -> ScanReport) = _report.update(block)

    private fun toMovie(message: Message, chatTitle: String?): Movie? {
        if (message.selfDestructType != null) return null
        if (!message.canBeSaved) {
            note { it.copy(protected = it.protected + 1) }
            return null
        }
        val captionText: String
        val parsed: TitleParser.Parsed
        val movie = when (val c = message.content) {
            is MessageVideo -> {
                val v = c.video
                if (v.duration in 1 until MIN_SECONDS) {
                    note { it.copy(short = it.short + 1) }
                    return null
                }
                captionText = c.caption.text
                parsed = TitleParser.parse(v.fileName, captionText)
                val poster = c.cover?.sizes?.maxByOrNull { it.width }?.photo?.id
                Triple(v, poster, v.video)
            }
            is MessageDocument -> {
                val d = c.document
                val ext = d.fileName.substringAfterLast('.', "").lowercase()
                if (!d.mimeType.startsWith("video/") && ext !in VIDEO_EXT) {
                    note { it.copy(notVideo = it.notVideo + 1) }
                    return null
                }
                captionText = c.caption.text
                parsed = TitleParser.parse(d.fileName, captionText)
                return Movie(
                    message.chatId, message.id, d.document.id, parsed.title, parsed.year, 0, 0,
                    d.document.size.takeIf { it > 0 } ?: d.document.expectedSize, captionText,
                    d.thumbnail?.file?.id, d.minithumbnail?.data, null, message.date,
                    parsed.show, parsed.season, parsed.episode,
                    TitleParser.genres(captionText), language(parsed.title, captionText, chatTitle),
                    fileName = d.fileName, mime = d.mimeType,
                )
            }
            else -> return null
        }
        val (v, poster, file) = movie
        return Movie(
            message.chatId, message.id, file.id, parsed.title, parsed.year, v.duration, v.height,
            file.size.takeIf { it > 0 } ?: file.expectedSize, captionText,
            v.thumbnail?.file?.id, v.minithumbnail?.data, poster, message.date,
            parsed.show, parsed.season, parsed.episode,
            TitleParser.genres(captionText), language(parsed.title, captionText, chatTitle),
            fileName = v.fileName, mime = v.mimeType,
        )
    }

    private fun language(title: String, caption: String, chat: String?): String? =
        Groups.scriptLanguage("$title $caption") ?: Groups.wordLanguage("$title $caption") ?: chat?.let(Groups::wordLanguage)

    private fun scopes(): Pair<List<ChatList>, List<Long>> {
        val folders = MovieSources.folders.value
        val chats = MovieSources.chats.value
        return if (folders.isEmpty() && chats.isEmpty()) listOf<ChatList>(ChatListMain()) to emptyList()
        else folders.map { ChatListFolder(it) } to chats.toList()
    }

    /** Re-reads every movie source, a page at a time; the list grows as pages arrive. */
    fun refresh(max: Int = 1500) {
        job?.cancel()
        _report.value = ScanReport()
        scanned = true
        // What's on screen stays while the scan runs; new finds join it as they arrive, and when
        // the scan finishes the list becomes exactly what it found, dropping deleted posts.
        fresh.clear()
        job = scope.launch {
            _loading.value = true
            val ok = runCatching { scan(max) }.onFailure { e -> fail("scan", e) }.isSuccess
            if (ok && fresh.isNotEmpty()) {
                val found = synchronized(fresh) { fresh.values.toList() }
                _movies.value = found.sortedByDescending { it.date }
            }
            saveCacheSoon()
            scanFinished = true
            _loading.value = false
            val r = _report.value
            Log.i(TAG, "scan done: seen=${r.seen} added=${_movies.value.size} short=${r.short} protected=${r.protected} notVideo=${r.notVideo} errors=${r.errors}")
        }
    }

    private const val TAG = "RelayMovies"

    private fun fail(where: String, e: Throwable) {
        Log.w(TAG, "$where failed", e)
        note { it.copy(errors = (it.errors + "$where: ${e.message ?: e::class.simpleName}").takeLast(5)) }
    }

    private var scanned = false

    /** True once a scan has finished this launch, so an empty library can be told from one still loading. */
    @Volatile var scanFinished = false
        private set
    private val fresh = java.util.Collections.synchronizedMap(LinkedHashMap<String, Movie>())

    /** Scans once per launch; the saved list fills the screen until then. */
    fun ensureLoaded() {
        if (!scanned && job?.isActive != true) refresh()
    }

    private suspend fun add(messages: Array<Message>) {
        note { it.copy(seen = it.seen + messages.size) }
        val titles = runCatching { Library.chatTitles(messages.map { it.chatId }.distinct()) }.getOrDefault(emptyMap())
        // One odd message must not stop the rest of the page.
        val found = messages.mapNotNull { m -> runCatching { toMovie(m, titles[m.chatId]) }.onFailure { fail("message ${m.id}", it) }.getOrNull() }
        note { it.copy(added = it.added + found.size) }
        found.forEach { fresh[it.key] = it }
        if (found.isNotEmpty()) {
            _movies.update { now ->
                val known = now.mapTo(HashSet()) { it.key }
                val new = found.filter { it.key !in known }
                // Nothing new means nothing to redraw.
                if (new.isEmpty()) now else (now + new).distinctBy { m -> m.key }.sortedByDescending { m -> m.date }
            }
        }
    }

    private suspend fun scan(max: Int) = withContext(Dispatchers.IO) {
        val td = Telegram.client
        val (lists, chats) = scopes()
        val filters: List<SearchMessagesFilter> = listOf(SearchMessagesFilterVideo(), SearchMessagesFilterDocument())
        coroutineScope {
            val listJobs = filters.flatMap { filter ->
                lists.map { list ->
                    async {
                        var offset = ""
                        var count = 0
                        while (count < max) {
                            val page = runCatching {
                                td.searchMessages(
                                    chatList = list, query = "", offset = offset, limit = 100, filter = filter,
                                    chatTypeFilter = null, minDate = 0, maxDate = 0,
                                ).value()
                            }.onFailure { fail("search ${filter::class.simpleName}", it) }.getOrNull() ?: break
                            add(page.messages)
                            count += page.messages.size
                            if (page.nextOffset.isBlank() || page.messages.isEmpty()) break
                            offset = page.nextOffset
                        }
                    }
                }
            }
            val chatJobs = filters.flatMap { filter ->
                chats.map { chat ->
                    async {
                        var from = 0L
                        var count = 0
                        while (count < max) {
                            val page = runCatching {
                                td.searchChatMessages(chatId = chat, topicId = null, query = "", senderId = null, fromMessageId = from, offset = 0, limit = 100, filter = filter).value()
                            }.onFailure { fail("chat $chat ${filter::class.simpleName}", it) }.getOrNull() ?: break
                            add(page.messages)
                            count += page.messages.size
                            if (page.nextFromMessageId == 0L || page.messages.isEmpty()) break
                            from = page.nextFromMessageId
                        }
                    }
                }
            }
            (listJobs + chatJobs).awaitAll()
        }
    }

    /** Searches the movie sources for a title, adding anything new it finds. */
    suspend fun search(query: String): List<Movie> = withContext(Dispatchers.IO) {
        val td = Telegram.client
        val (lists, chats) = scopes()
        val pages = coroutineScope {
            listOf(SearchMessagesFilterVideo(), SearchMessagesFilterDocument()).flatMap { f ->
                lists.map { l -> async { runCatching { td.searchMessages(l, query, "", 60, f, null, 0, 0).value().messages.toList() }.getOrDefault(emptyList()) } } +
                    chats.map { c -> async { runCatching { td.searchChatMessages(c, null, query, null, 0, 0, 60, f).value().messages.toList() }.getOrDefault(emptyList()) } }
            }.awaitAll().flatten()
        }
        add(pages.toTypedArray())
        saveCacheSoon()
        val keys = pages.map { "${it.chatId}:${it.id}" }.toSet()
        _movies.value.filter { it.key in keys || it.title.contains(query, true) || (it.show?.contains(query, true) == true) }
    }
}
