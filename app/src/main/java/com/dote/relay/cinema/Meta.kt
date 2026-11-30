package com.dote.relay.cinema

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.dote.relay.BuildConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class CastMember(val name: String, val role: String, val photo: String?)

data class Rating(val source: String, val value: String)

/** One episode as TMDB lists it, whether or not it's in the listener's chats. */
data class EpisodeInfo(val season: Int, val episode: Int, val name: String, val overview: String, val still: String?, val runtime: Int?)

/** What TMDB (and OMDb, for outside ratings) know about a film or series. */
data class TitleInfo(
    val tmdbId: Int,
    val tv: Boolean,
    val title: String,
    val year: Int?,
    val overview: String,
    val genres: List<String>,
    val runtimeMinutes: Int?,
    val certification: String?,
    val poster: String?,
    val backdrop: String?,
    /** The title drawn as artwork, shown in place of plain text when there is one. */
    val logo: String?,
    val cast: List<CastMember>,
    val director: String?,
    val trailerYoutubeKey: String?,
    val ratings: List<Rating>,
    val seasons: List<Int>,
    /** "tmdb" or "omdb": which service these details came from. */
    val source: String = "tmdb",
    val imdbId: String? = null,
    /** TVmaze's id for a series, used for its full episode list when TMDB isn't available. */
    val tvmazeId: Int? = null,
)

/**
 * Film and series details from TMDB (themoviedb.org), with IMDb, Rotten Tomatoes and Metacritic
 * ratings from OMDb (omdbapi.com). Both need a free key from their sites, entered in settings or put
 * in local.properties as TMDB_API_KEY and OMDB_API_KEY. Only titles and years are sent. Results
 * are cached on the phone, so each title is looked up once.
 */
object Meta {
    private const val TAG = "RelayMeta"
    private const val TMDB = "https://api.themoviedb.org/3"
    const val IMG = "https://image.tmdb.org/t/p/"

    private lateinit var prefs: SharedPreferences
    private lateinit var dir: File
    private val memory = ConcurrentHashMap<String, TitleInfo>()
    private val misses = ConcurrentHashMap.newKeySet<String>()
    private val seasons = ConcurrentHashMap<String, List<EpisodeInfo>>()
    private val lock = Mutex()

    private val _tmdbKey = MutableStateFlow("")
    val tmdbKey: StateFlow<String> = _tmdbKey.asStateFlow()
    private val _omdbKey = MutableStateFlow("")
    val omdbKey: StateFlow<String> = _omdbKey.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("relay.meta", Context.MODE_PRIVATE)
        dir = File(context.filesDir, "meta").apply { mkdirs() }
        // Keys typed into settings win over ones built into this copy.
        _tmdbKey.value = prefs.getString("tmdb", null)?.takeIf { it.isNotBlank() } ?: BuildConfig.TMDB_API_KEY
        _omdbKey.value = prefs.getString("omdb", null)?.takeIf { it.isNotBlank() } ?: BuildConfig.OMDB_API_KEY
    }

    /** Details need TMDB or OMDb; series episode lists also use TVmaze, which needs no key. */
    val ready: Boolean get() = _tmdbKey.value.isNotBlank() || _omdbKey.value.isNotBlank()

    /** A full image link: TMDB gives paths to put on its image server, OMDb and TVmaze give whole links. */
    fun img(size: String, path: String?): String? = path?.let { if (it.startsWith("http")) it else IMG + size + it }

    fun setKeys(tmdb: String, omdb: String) {
        prefs.edit().putString("tmdb", tmdb.trim()).putString("omdb", omdb.trim()).apply()
        _tmdbKey.value = tmdb.trim().ifBlank { BuildConfig.TMDB_API_KEY }
        _omdbKey.value = omdb.trim().ifBlank { BuildConfig.OMDB_API_KEY }
        misses.clear()
    }

    /** The listener's fix for a wrong match: a movie key or show name pointed at a TMDB id or an IMDb id ("tt…"). */
    fun override(key: String, id: String, tv: Boolean) {
        prefs.edit().putString("o:$key", if (id.startsWith("tt")) "imdb:$id" else "${if (tv) "tv" else "movie"}:$id").apply()
        memory.remove(key)
        misses.remove(key)
        File(dir, safe(key) + CACHE_SUFFIX).delete()
    }

    /** Bumped when saved details change shape or were saved incomplete, so each title is fetched once more. */
    private const val CACHE_SUFFIX = ".v2.json"

    private fun safe(s: String) = s.lowercase().replace(Regex("""[^a-z0-9]+"""), "_").take(80)

    private fun keyOf(movie: Movie) = if (movie.isEpisode) "tv:" + movie.show!!.lowercase() else "movie:" + movie.title.lowercase() + ":" + (movie.year ?: "")

    /** Details already in memory, without waiting: lets a poster draw complete on its first frame. */
    fun peek(movie: Movie): TitleInfo? = memory[keyOf(movie)]

    /** Details for a film, or for the series an episode belongs to. Null when there's no key or no match. */
    suspend fun forMovie(movie: Movie): TitleInfo? {
        val key = keyOf(movie)
        // A year written into the name, as in "Dark (2017)", is searched as a year, not as part of the title.
        val raw = movie.show ?: movie.title
        // "Dark (2017)" and "Bodies 2023" both mean a name plus a year.
        val written = BRACKET_YEAR.find(raw) ?: TRAILING_YEAR.find(raw)
        val name = raw.replace(BRACKET_YEAR, " ").replace(TRAILING_YEAR, " ").replace(Regex("""\s+"""), " ").trim().ifBlank { raw }
        val year = movie.year ?: written?.groupValues?.get(1)?.toIntOrNull()
        return lookup(key, movie.isEpisode, name, year)
    }

    private val BRACKET_YEAR = Regex("""[(\[]\s*((?:19|20)\d\d)\s*[)\]]""")
    private val TRAILING_YEAR = Regex("""(?<=\S)\s+((?:19|20)\d\d)\s*$""")

    private suspend fun lookup(key: String, tv: Boolean, title: String, year: Int?): TitleInfo? = withContext(Dispatchers.IO) {
        if (!ready) {
            Log.i(TAG, "no TMDB or OMDb key set, skipping $key")
            return@withContext null
        }
        memory[key]?.let { return@withContext it }
        if (key in misses) return@withContext null
        lock.withLock {
            memory[key]?.let { return@withLock it }
            val file = File(dir, safe(key) + CACHE_SUFFIX)
            file.takeIf { it.exists() }?.let { f -> runCatching { JSONObject(f.readText()) }.getOrNull() }?.let { saved ->
                // Details saved from OMDb before a TMDB key was added get one more try with TMDB.
                val retryWithTmdb = saved.optString("source", "tmdb") != "tmdb" && !saved.optBoolean("tmdbTried") && _tmdbKey.value.isNotBlank()
                if (!retryWithTmdb) runCatching { parse(saved) }.getOrNull()?.let {
                    memory[key] = it
                    return@withLock it
                }
            }
            val forced = prefs.getString("o:$key", null)
            val found = runCatching {
                when {
                    forced?.startsWith("imdb:") == true -> omdbById(forced.removePrefix("imdb:"), tv)
                    forced != null -> forced.split(':').let { details(it[0] == "tv", it[1].toInt()) }
                    // TMDB first when it has a key; OMDb with TVmaze when it hasn't, or can't be reached.
                    else -> (if (_tmdbKey.value.isNotBlank()) search(tv, title, year)?.let { details(tv, it) } else null)
                        ?: omdbLookup(tv, title, year)
                }
            }.onFailure { Log.w(TAG, "lookup $key failed", it) }.getOrNull()
            if (found == null) Log.i(TAG, "no match for $key")
            if (found == null) {
                misses.add(key)
                null
            } else {
                file.writeText(serialize(found).toString())
                memory[key] = found
                found
            }
        }
    }

    /** Thrown when a host can't be reached at all, as opposed to answering with an error. */
    private class Unreachable(cause: Throwable) : Exception(cause)

    private fun get(url: String): JSONObject? {
        val shown = url.substringBefore("api_key").substringBefore("apikey")
        val c = try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
            }.also { it.responseCode }
        } catch (e: Exception) {
            Log.w(TAG, "can't reach $shown: ${e::class.simpleName}: ${e.message}")
            throw Unreachable(e)
        }
        return try {
            if (c.responseCode == 200) JSONObject(c.inputStream.bufferedReader().use { it.readText() }) else {
                Log.w(TAG, "HTTP ${c.responseCode} for $shown${if (c.responseCode == 401) " (the key was refused)" else ""}")
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "bad reply from $shown: ${e.message}")
            null
        } finally {
            c.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    // Some networks (some Indian ISPs among them) block api.themoviedb.org; TMDB answers on
    // api.tmdb.org too, so that goes first and the main address is the fallback.
    private val hosts = listOf("https://api.tmdb.org/3", TMDB)
    @Volatile private var host = 0

    /** Asks TMDB, switching to its other address when this network can't reach the first. */
    private fun tmdb(path: String, query: String = ""): JSONObject? {
        for (attempt in hosts.indices) {
            val base = hosts[(host + attempt) % hosts.size]
            try {
                return get("$base$path?api_key=${enc(_tmdbKey.value)}$query").also { host = (host + attempt) % hosts.size }
            } catch (_: Unreachable) {
                continue
            }
        }
        return null
    }

    /** The best TMDB id for a title: same year first, then the most popular result. */
    private fun search(tv: Boolean, title: String, year: Int?): Int? {
        val kind = if (tv) "tv" else "movie"
        val yearParam = when {
            year == null -> ""
            tv -> "&first_air_date_year=$year"
            else -> "&year=$year"
        }
        val results = tmdb("/search/$kind", "&query=${enc(title)}$yearParam")?.optJSONArray("results")
            ?.takeIf { it.length() > 0 }
            ?: tmdb("/search/$kind", "&query=${enc(title)}")?.optJSONArray("results")
            ?: return null
        return (0 until results.length()).map(results::getJSONObject).maxByOrNull { it.optDouble("popularity") }?.optInt("id")
    }

    /** Candidates for the "Wrong match" picker: (id, "Name (year)", poster). TMDB ids are numbers, IMDb ids start with "tt". */
    suspend fun candidates(query: String, tv: Boolean): List<Triple<String, String, String?>> = withContext(Dispatchers.IO) {
        val fromTmdb = if (_tmdbKey.value.isBlank()) null else tmdb("/search/${if (tv) "tv" else "movie"}", "&query=${enc(query)}")?.optJSONArray("results")
        if (fromTmdb != null) {
            return@withContext (0 until fromTmdb.length()).map(fromTmdb::getJSONObject).take(12).map { o ->
                val name = o.optString(if (tv) "name" else "title")
                val year = o.optString(if (tv) "first_air_date" else "release_date").take(4)
                Triple(o.getInt("id").toString(), if (year.isNotBlank()) "$name ($year)" else name, o.optString("poster_path").takeIf { it.isNotBlank() && it != "null" })
            }
        }
        val found = omdb("&s=${enc(query)}&type=${if (tv) "series" else "movie"}")?.optJSONArray("Search") ?: return@withContext emptyList()
        (0 until found.length()).map(found::getJSONObject).take(12).map { o ->
            Triple(o.optString("imdbID"), "${o.optString("Title")} (${o.optString("Year")})", o.optString("Poster").takeIf { it.startsWith("http") })
        }
    }

    // ---- OMDb and TVmaze: the details source when TMDB has no key or can't be reached ----

    /** An OMDb reply, or null when there's no key, no connection, or no match. */
    private fun omdb(params: String): JSONObject? {
        // The key typed into settings first, then the one built into this copy, in case the typed one is wrong.
        val keys = listOf(_omdbKey.value, BuildConfig.OMDB_API_KEY).filter { it.isNotBlank() }.distinct()
        for ((i, key) in keys.withIndex()) {
            val reply = runCatching { get("https://www.omdbapi.com/?apikey=${enc(key)}$params") }.getOrNull() ?: continue
            // The typed key was refused but the built-in one worked: forget the typed one, so later
            // lookups don't waste a refused request first.
            if (i > 0 && key == BuildConfig.OMDB_API_KEY) {
                Log.i(TAG, "the OMDb key typed in settings was refused; using the built-in key from now on")
                prefs.edit().remove("omdb").apply()
                _omdbKey.value = key
            }
            // A reply means the key worked; "False" just means no match, so there's no point trying another key.
            return reply.takeIf { it.optString("Response") == "True" }
        }
        return null
    }

    private fun JSONObject.real(k: String): String? = optString(k).takeIf { it.isNotBlank() && it != "N/A" }

    /** Finds a title on OMDb: by name and year, then by name alone, then the first search result. */
    private fun omdbLookup(tv: Boolean, title: String, year: Int?): TitleInfo? {
        val type = if (tv) "series" else "movie"
        val o = year?.let { omdb("&t=${enc(title)}&y=$it&type=$type&plot=full") }
            ?: omdb("&t=${enc(title)}&type=$type&plot=full")
            ?: omdb("&s=${enc(title)}&type=$type")?.optJSONArray("Search")?.optJSONObject(0)?.real("imdbID")?.let { omdb("&i=$it&plot=full") }
            ?: return null
        return omdbInfo(o, tv)
    }

    private fun omdbById(imdbId: String, tv: Boolean): TitleInfo? = omdb("&i=$imdbId&plot=full")?.let { omdbInfo(it, tv) }

    private fun omdbInfo(o: JSONObject, tv: Boolean): TitleInfo {
        val imdbId = o.real("imdbID")
        val ratings = o.optJSONArray("Ratings")?.let { list ->
            (0 until list.length()).map(list::getJSONObject).mapNotNull { r ->
                val source = when (r.optString("Source")) {
                    "Internet Movie Database" -> "IMDb"
                    "Rotten Tomatoes" -> "Rotten Tomatoes"
                    "Metacritic" -> "Metacritic"
                    else -> return@mapNotNull null
                }
                Rating(source, r.optString("Value").substringBefore("/10").substringBefore("/100"))
            }
        }.orEmpty().ifEmpty { listOfNotNull(o.real("imdbRating")?.let { Rating("IMDb", it) }) }
        // TVmaze adds what OMDb lacks for series: a wide image, cast photos and the full episode list.
        val maze = if (tv && imdbId != null) tvmazeShow(imdbId) else null
        val mazeCast = maze?.optJSONObject("_embedded")?.optJSONArray("cast")?.let { a ->
            (0 until minOf(a.length(), 15)).map(a::getJSONObject).map { c ->
                val person = c.optJSONObject("person")
                CastMember(
                    person?.optString("name").orEmpty(),
                    c.optJSONObject("character")?.optString("name").orEmpty(),
                    person?.optJSONObject("image")?.optString("medium")?.takeIf { it.startsWith("http") },
                )
            }
        }
        val poster = o.real("Poster")
        return TitleInfo(
            tmdbId = 0,
            tv = tv,
            title = o.optString("Title"),
            year = o.optString("Year").take(4).toIntOrNull(),
            overview = o.real("Plot").orEmpty(),
            genres = o.real("Genre")?.split(',')?.map { it.trim() }.orEmpty(),
            runtimeMinutes = o.real("Runtime")?.substringBefore(' ')?.toIntOrNull(),
            certification = o.real("Rated"),
            poster = poster,
            backdrop = maze?.optJSONObject("image")?.optString("original")?.takeIf { it.startsWith("http") } ?: poster,
            logo = null,
            cast = mazeCast?.takeIf { it.isNotEmpty() } ?: o.real("Actors")?.split(',')?.map { CastMember(it.trim(), "", null) }.orEmpty(),
            director = o.real("Director") ?: o.real("Writer")?.substringBefore(','),
            trailerYoutubeKey = null,
            ratings = ratings,
            seasons = o.real("totalSeasons")?.toIntOrNull()?.let { (1..it).toList() }.orEmpty(),
            source = "omdb",
            imdbId = imdbId,
            tvmazeId = maze?.optInt("id")?.takeIf { it > 0 },
        )
    }

    /** A TVmaze show found by its IMDb id, with its cast. TVmaze is free and needs no key. */
    private fun tvmazeShow(imdbId: String): JSONObject? = runCatching {
        get("https://api.tvmaze.com/lookup/shows?imdb=$imdbId")?.optInt("id")?.takeIf { it > 0 }?.let { id ->
            get("https://api.tvmaze.com/shows/$id?embed=cast")
        }
    }.getOrNull()

    /** Every episode of a TVmaze show, kept for three days. */
    private fun tvmazeEpisodes(id: Int): JSONArray? {
        val file = File(dir, "tvmaze_$id.json")
        file.takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() < 3 * 86_400_000L }?.let { return runCatching { JSONArray(it.readText()) }.getOrNull() }
        // The episode list is a JSON array, which get() doesn't read, so this request is made directly.
        return runCatching {
            val c = URL("https://api.tvmaze.com/shows/$id/episodes").openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 10000
            try {
                if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() }.also { file.writeText(it) }.let(::JSONArray) else null
            } finally {
                c.disconnect()
            }
        }.onFailure { Log.w(TAG, "TVmaze episodes for $id: ${it.message}") }.getOrNull()
    }

    private fun stripHtml(s: String) = s.replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").trim()

    private fun details(tv: Boolean, id: Int): TitleInfo? {
        val kind = if (tv) "tv" else "movie"
        val extra = if (tv) "credits,videos,images,external_ids,content_ratings" else "credits,videos,images,external_ids,release_dates"
        val d = tmdb("/$kind/$id", "&append_to_response=$extra&include_image_language=en,null") ?: return null
        val credits = d.optJSONObject("credits")
        val cast = credits?.optJSONArray("cast")?.let { a ->
            (0 until minOf(a.length(), 15)).map { a.getJSONObject(it) }.map { c ->
                CastMember(c.optString("name"), c.optString("character"), c.optString("profile_path").takeIf { it.isNotBlank() && it != "null" })
            }
        }.orEmpty()
        val director = if (tv) d.optJSONArray("created_by")?.optJSONObject(0)?.optString("name")
        else credits?.optJSONArray("crew")?.let { a -> (0 until a.length()).map(a::getJSONObject).firstOrNull { it.optString("job") == "Director" }?.optString("name") }
        val trailer = d.optJSONObject("videos")?.optJSONArray("results")?.let { a ->
            (0 until a.length()).map(a::getJSONObject).firstOrNull { it.optString("site") == "YouTube" && it.optString("type") == "Trailer" }?.optString("key")
        }
        val logo = d.optJSONObject("images")?.optJSONArray("logos")?.let { a ->
            (0 until a.length()).map(a::getJSONObject).firstOrNull { it.optString("iso_639_1") == "en" }?.optString("file_path")
                ?: a.optJSONObject(0)?.optString("file_path")
        }
        val date = d.optString(if (tv) "first_air_date" else "release_date")
        val certification = if (tv) {
            d.optJSONObject("content_ratings")?.optJSONArray("results")?.let { a ->
                (0 until a.length()).map(a::getJSONObject).firstOrNull { it.optString("iso_3166_1") == "US" }?.optString("rating")
            }
        } else {
            d.optJSONObject("release_dates")?.optJSONArray("results")?.let { a ->
                (0 until a.length()).map(a::getJSONObject).firstOrNull { it.optString("iso_3166_1") == "US" }
                    ?.optJSONArray("release_dates")?.let { r -> (0 until r.length()).map(r::getJSONObject).map { it.optString("certification") }.firstOrNull { it.isNotBlank() } }
            }
        }
        val imdbId = d.optJSONObject("external_ids")?.optString("imdb_id")?.takeIf { it.startsWith("tt") }
        val ratings = buildList {
            omdbRatings(imdbId)?.let(::addAll)
            val avg = d.optDouble("vote_average", 0.0)
            if (avg > 0) add(Rating("TMDB", "%.1f".format(avg)))
        }
        return TitleInfo(
            tmdbId = id,
            tv = tv,
            title = d.optString(if (tv) "name" else "title"),
            year = date.take(4).toIntOrNull(),
            overview = d.optString("overview"),
            genres = d.optJSONArray("genres")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).optString("name") } }.orEmpty(),
            runtimeMinutes = if (tv) d.optJSONArray("episode_run_time")?.optInt(0)?.takeIf { it > 0 } else d.optInt("runtime").takeIf { it > 0 },
            certification = certification?.takeIf { it.isNotBlank() },
            poster = d.optString("poster_path").takeIf { it.isNotBlank() && it != "null" },
            backdrop = d.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" },
            logo = logo?.takeIf { it.isNotBlank() && it != "null" },
            cast = cast,
            director = director?.takeIf { it.isNotBlank() },
            trailerYoutubeKey = trailer,
            ratings = ratings,
            seasons = d.optJSONArray("seasons")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).optInt("season_number") }.filter { it > 0 } }.orEmpty(),
        )
    }

    /** IMDb, Rotten Tomatoes and Metacritic scores, when an OMDb key is set. */
    private fun omdbRatings(imdbId: String?): List<Rating>? {
        if (imdbId == null) return null
        // Outside ratings are a bonus: if OMDb can't be reached, the TMDB details still show.
        // Goes through omdb(), which falls back to the built-in key if the typed one is refused.
        val o = omdb("&i=$imdbId") ?: return null
        val list = o.optJSONArray("Ratings") ?: return null
        return (0 until list.length()).map(list::getJSONObject).mapNotNull { r ->
            val source = when (r.optString("Source")) {
                "Internet Movie Database" -> "IMDb"
                "Rotten Tomatoes" -> "Rotten Tomatoes"
                "Metacritic" -> "Metacritic"
                else -> return@mapNotNull null
            }
            Rating(source, r.optString("Value").substringBefore("/10").substringBefore("/100"))
        }
    }

    /** Every episode of one season, for listing a series in full. */
    suspend fun season(info: TitleInfo, season: Int): List<EpisodeInfo> = withContext(Dispatchers.IO) {
        if (info.source != "tmdb") return@withContext otherSeason(info, season)
        val key = "${info.tmdbId}:$season"
        seasons[key]?.let { return@withContext it }
        val file = File(dir, "season_$key.json".replace(':', '_'))
        val json = file.takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() < 3 * 86_400_000L }?.readText()?.let(::JSONObject)
            ?: tmdb("/tv/${info.tmdbId}/season/$season")?.also { file.writeText(it.toString()) }
            ?: return@withContext emptyList()
        val eps = json.optJSONArray("episodes") ?: return@withContext emptyList()
        (0 until eps.length()).map(eps::getJSONObject).map { e ->
            EpisodeInfo(
                season, e.optInt("episode_number"), e.optString("name"), e.optString("overview"),
                e.optString("still_path").takeIf { it.isNotBlank() && it != "null" }, e.optInt("runtime").takeIf { it > 0 },
            )
        }.also { seasons[key] = it }
    }

    /**
     * A season's episodes without TMDB: TVmaze gives names, pictures, summaries and lengths;
     * OMDb's season list is the fallback, with names only.
     */
    private fun otherSeason(info: TitleInfo, season: Int): List<EpisodeInfo> {
        val key = "${info.imdbId ?: info.title}:$season"
        seasons[key]?.let { return it }
        val fromMaze = info.tvmazeId?.let(::tvmazeEpisodes)?.let { all ->
            (0 until all.length()).map(all::getJSONObject).filter { it.optInt("season") == season && !it.isNull("number") }.map { e ->
                EpisodeInfo(
                    season, e.optInt("number"), e.optString("name"), stripHtml(e.optString("summary").takeIf { it != "null" }.orEmpty()),
                    e.optJSONObject("image")?.optString("original")?.takeIf { it.startsWith("http") }, e.optInt("runtime").takeIf { it > 0 },
                )
            }
        }?.takeIf { it.isNotEmpty() }
        val list = fromMaze ?: info.imdbId?.let { id ->
            omdb("&i=$id&Season=$season")?.optJSONArray("Episodes")?.let { eps ->
                (0 until eps.length()).map(eps::getJSONObject).mapNotNull { e ->
                    val n = e.optString("Episode").toIntOrNull() ?: return@mapNotNull null
                    EpisodeInfo(season, n, e.real("Title").orEmpty(), "", null, null)
                }
            }
        }.orEmpty()
        return list.also { if (it.isNotEmpty()) seasons[key] = it }
    }

    // ---- Cache format ----

    private fun serialize(t: TitleInfo) = JSONObject()
        .put("id", t.tmdbId).put("tv", t.tv).put("title", t.title).put("year", t.year ?: JSONObject.NULL)
        .put("overview", t.overview).put("genres", JSONArray(t.genres)).put("runtime", t.runtimeMinutes ?: JSONObject.NULL)
        .put("cert", t.certification ?: JSONObject.NULL).put("poster", t.poster ?: JSONObject.NULL)
        .put("backdrop", t.backdrop ?: JSONObject.NULL).put("logo", t.logo ?: JSONObject.NULL)
        .put("director", t.director ?: JSONObject.NULL).put("trailer", t.trailerYoutubeKey ?: JSONObject.NULL)
        .put("seasons", JSONArray(t.seasons))
        .put("source", t.source).put("imdb", t.imdbId ?: JSONObject.NULL).put("tvmaze", t.tvmazeId ?: JSONObject.NULL)
        .put("tmdbTried", _tmdbKey.value.isNotBlank())
        .put("cast", JSONArray().apply { t.cast.forEach { put(JSONObject().put("n", it.name).put("r", it.role).put("p", it.photo ?: JSONObject.NULL)) } })
        .put("ratings", JSONArray().apply { t.ratings.forEach { put(JSONObject().put("s", it.source).put("v", it.value)) } })

    private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }

    private fun parse(o: JSONObject): TitleInfo {
        val cast = o.optJSONArray("cast")
        val ratings = o.optJSONArray("ratings")
        val genres = o.optJSONArray("genres")
        val seasons = o.optJSONArray("seasons")
        return TitleInfo(
            o.getInt("id"), o.optBoolean("tv"), o.optString("title"), if (o.isNull("year")) null else o.optInt("year"),
            o.optString("overview"), (0 until (genres?.length() ?: 0)).map { genres!!.getString(it) },
            if (o.isNull("runtime")) null else o.optInt("runtime"), o.str("cert"), o.str("poster"), o.str("backdrop"), o.str("logo"),
            (0 until (cast?.length() ?: 0)).map { cast!!.getJSONObject(it) }.map { CastMember(it.optString("n"), it.optString("r"), it.str("p")) },
            o.str("director"), o.str("trailer"),
            (0 until (ratings?.length() ?: 0)).map { ratings!!.getJSONObject(it) }.map { Rating(it.optString("s"), it.optString("v")) },
            (0 until (seasons?.length() ?: 0)).map { seasons!!.getInt(it) },
            source = o.optString("source", "tmdb"),
            imdbId = o.str("imdb"),
            tvmazeId = if (o.isNull("tvmaze")) null else o.optInt("tvmaze"),
        )
    }
}

/** Technical details read from a release file name, such as "Film.2026.1080p.WEBRip.x265.10bit.AAC5.1". */
data class FileDetails(val resolution: String?, val codec: String?, val source: String?, val audio: String?, val bitDepth: String?, val container: String?)

object FileNames {
    private fun find(name: String, options: List<Pair<Regex, String>>): String? = options.firstOrNull { it.first.containsMatchIn(name) }?.second

    // Built once: these run for every poster on screen, so compiling them per call made scrolling stutter.
    private val RESOLUTION = listOf(Regex("""(?i)\b(2160p|4k|uhd)\b""") to "4K", Regex("""(?i)\b1080p\b""") to "1080p", Regex("""(?i)\b720p\b""") to "720p", Regex("""(?i)\b480p\b""") to "480p")
    private val CODEC = listOf(Regex("""(?i)\b(x265|h\.?265|hevc)\b""") to "HEVC", Regex("""(?i)\b(x264|h\.?264|avc)\b""") to "H.264", Regex("""(?i)\bav1\b""") to "AV1", Regex("""(?i)\bvp9\b""") to "VP9")
    private val SOURCE = listOf(
        Regex("""(?i)\bweb[-. ]?dl\b""") to "WEB-DL", Regex("""(?i)\bwebrip\b""") to "WEBRip", Regex("""(?i)\b(bluray|blu-ray|bdrip|brrip)\b""") to "BluRay",
        Regex("""(?i)\bhdrip\b""") to "HDRip", Regex("""(?i)\bhdtv\b""") to "HDTV", Regex("""(?i)\b(hdcam|camrip|cam)\b""") to "CAM", Regex("""(?i)\bpredvd\b""") to "PreDVD",
    )
    private val AUDIO = listOf(
        Regex("""(?i)\batmos\b""") to "Dolby Atmos", Regex("""(?i)\b(ddp|dd\+|eac3)\s?5\.?1\b""") to "DD+ 5.1", Regex("""(?i)\b(dd|ac3)\s?5\.?1\b""") to "DD 5.1",
        Regex("""(?i)\baac\s?5\.?1\b""") to "AAC 5.1", Regex("""(?i)\baac\b""") to "AAC", Regex("""(?i)\b(dts)\b""") to "DTS",
    )
    private val BIT_DEPTH = listOf(Regex("""(?i)\b10[- ]?bit\b""") to "10-bit")
    private val memo = java.util.concurrent.ConcurrentHashMap<String, FileDetails>()

    fun details(fileName: String, mime: String): FileDetails = memo.getOrPut(fileName + "|" + mime) {
        val n = fileName
        FileDetails(
            resolution = find(n, RESOLUTION),
            codec = find(n, CODEC),
            source = find(n, SOURCE),
            audio = find(n, AUDIO),
            bitDepth = find(n, BIT_DEPTH),
            container = n.substringAfterLast('.', "").uppercase().takeIf { it.length in 2..4 } ?: mime.substringAfter('/').uppercase().takeIf { it.isNotBlank() },
        )
    }
}