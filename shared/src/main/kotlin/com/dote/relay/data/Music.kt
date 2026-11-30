package com.dote.relay.data

import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** An artist built from song tags. A song with featured artists belongs to each of them. */
class Artist(val key: String, val name: String, val songs: List<Song>) {
    private val cover: Song? get() = songs.firstOrNull { it.thumbnailFileId != null || it.miniThumbnail != null }
    val miniThumbnail: ByteArray? get() = cover?.miniThumbnail
    val thumbnailFileId: Int? get() = cover?.thumbnailFileId
}

/** What this phone has played. It stays on the device and only ranks recommendations. */
object History {
    private const val KEEP = 50
    private lateinit var prefs: Store

    private val _recent = MutableStateFlow<List<String>>(emptyList())
    /** "chat:message" keys, newest first. */
    val recent: StateFlow<List<String>> = _recent.asStateFlow()

    private val _artistPlays = MutableStateFlow<Map<String, Int>>(emptyMap())
    val artistPlays: StateFlow<Map<String, Int>> = _artistPlays.asStateFlow()

    private val _songPlays = MutableStateFlow<Map<String, Int>>(emptyMap())
    val songPlays: StateFlow<Map<String, Int>> = _songPlays.asStateFlow()

    fun init() {
        prefs = Platform.store("relay.history")
        _recent.value = prefs.getString("recent", "").orEmpty().lines().filter { it.isNotBlank() }
        _artistPlays.value = readCounts("artists")
        _songPlays.value = readCounts("songs")
    }

    fun key(song: Song) = "${song.chatId}:${song.messageId}"

    fun record(song: Song) {
        val k = key(song)
        _recent.update { (listOf(k) + it.filter { old -> old != k }).take(KEEP) }
        _songPlays.update { it + (k to (it[k] ?: 0) + 1) }
        _artistPlays.update { plays ->
            Music.artistNames(song).fold(plays) { acc, name ->
                val a = Music.artistKey(name)
                acc + (a to (acc[a] ?: 0) + 1)
            }
        }
        prefs.edit()
            .putString("recent", _recent.value.joinToString("\n"))
            .putString("artists", writeCounts(_artistPlays.value))
            .putString("songs", writeCounts(_songPlays.value))
            .apply()
    }

    /** Takes the higher play counts from another phone, so stats and recommendations match. */
    fun mergeCounts(artists: Map<String, Int>, songs: Map<String, Int>) {
        if (artists == _artistPlays.value && songs == _songPlays.value) return
        _artistPlays.value = artists
        _songPlays.value = songs
        prefs.edit()
            .putString("artists", writeCounts(artists))
            .putString("songs", writeCounts(songs))
            .apply()
    }

    fun clear() {
        _recent.value = emptyList()
        _artistPlays.value = emptyMap()
        _songPlays.value = emptyMap()
        prefs.edit().clear().apply()
    }

    private fun readCounts(name: String): Map<String, Int> =
        prefs.getString(name, "").orEmpty().lines().mapNotNull { line ->
            val tab = line.lastIndexOf('\t')
            if (tab <= 0) null else line.substring(0, tab) to (line.substring(tab + 1).toIntOrNull() ?: return@mapNotNull null)
        }.toMap()

    private fun writeCounts(counts: Map<String, Int>) =
        counts.entries.joinToString("\n") { "${it.key}\t${it.value}" }
}

/** Artists, related artists and recommendations, worked out from the songs in the user's chats. */
object Music {
    private const val UNKNOWN = "unknown artist"
    private val SPLIT = Regex("""\s*(?:,|;|&|/|\bfeat\.|\bfeat\b|\bft\.|\bft\b|\bfeaturing\b|\bvs\.?)\s*|\s+x\s+""", RegexOption.IGNORE_CASE)

    fun artistKey(name: String) = name.trim().lowercase()

    /** "A feat. B, C" becomes A, B and C. */
    fun artistNames(song: Song): List<String> =
        song.artist.split(SPLIT)
            .map { it.trim().trim('(', ')', '[', ']').trim() }
            .filter { it.isNotBlank() && artistKey(it) != UNKNOWN }
            .distinctBy(::artistKey)

    fun artists(songs: List<Song>): List<Artist> {
        val byKey = LinkedHashMap<String, MutableList<Song>>()
        val names = HashMap<String, MutableMap<String, Int>>()
        for (song in songs) for (name in artistNames(song)) {
            val k = artistKey(name)
            byKey.getOrPut(k) { mutableListOf() }.add(song)
            // The spelling used most often wins, so "drake" and "Drake" show as "Drake".
            names.getOrPut(k) { HashMap() }.mergeValue(name, 1, Int::plus)
        }
        return byKey.map { (k, list) ->
            Artist(k, names[k]!!.maxBy { it.value }.key, list.distinct().sortedByDescending { it.date })
        }
    }

    fun songsBy(key: String, songs: List<Song>): List<Song> =
        songs.filter { song -> artistNames(song).any { artistKey(it) == key } }.distinct()

    /** How much the listener cares about each artist: plays plus a bonus for liked songs. */
    private fun taste(songs: List<Song>): Map<String, Double> {
        val score = HashMap<String, Double>()
        History.artistPlays.value.forEach { (k, n) -> score.mergeValue(k, n.toDouble(), Double::plus) }
        val liked = Likes.ids.value
        for (song in songs) if (Likes.isLiked(liked, song)) {
            for (name in artistNames(song)) score.mergeValue(artistKey(name), 3.0, Double::plus)
        }
        Follows.artists.value.keys.forEach { score.mergeValue(it, 5.0, Double::plus) }
        return score
    }

    private val _mixes = MutableStateFlow<List<Mix>>(emptyList())
    /** Daily Mixes, each built around one of the listener's artists and those like them. */
    val mixes: StateFlow<List<Mix>> = _mixes.asStateFlow()

    private val _discover = MutableStateFlow<Mix?>(null)
    val discover: StateFlow<Mix?> = _discover.asStateFlow()

    fun mix(id: String): Mix? = if (id == DISCOVER) _discover.value else _mixes.value.firstOrNull { it.id == id }

    const val DISCOVER = "discover"

    /** Rebuilds the generated mixes. Heavy; call off the main thread. */
    fun refreshMixes(songs: List<Song>) {
        val picks = recommended(songs, 50)
        _discover.value = if (picks.isEmpty()) null else Mix(
            DISCOVER, "Your Discover Mix", "Songs from your chats you have not played much, picked from what you like.", picks, null, 0,
        )
        _mixes.value = dailyMixes(songs)
    }

    /** Mixes stay the same all day, then reshuffle, like Spotify's. */
    private fun dailyMixes(songs: List<Song>, count: Int = 6): List<Mix> {
        val used = HashSet<String>()
        val out = ArrayList<Mix>()
        val day = (nowMs() / 86_400_000L).toInt()
        for (seed in topArtists(songs, 40)) {
            if (out.size >= count) break
            if (seed.key in used) continue
            val group = listOf(seed) + related(seed.key, songs, 10).filter { it.key !in used && it.key != seed.key }.take(4)
            val pool = group.flatMap { it.songs }.distinct()
            if (pool.size < 6) continue
            used += group.map { it.key }
            val n = out.size + 1
            val ordered = spread(pool.shuffled(Random(seed.key.hashCode() + day)), 50)
            out += Mix("mix:${seed.key}", "Daily Mix $n", group.joinToString(", ") { it.name }, ordered, seed, n)
        }
        return out
    }

    /** Artists related to the listener's favourites that they have not played yet. */
    fun suggestedArtists(songs: List<Song>, limit: Int = 10): List<Artist> {
        val t = taste(songs)
        val score = HashMap<String, Double>()
        for ((seed, weight) in t.entries.sortedByDescending { it.value }.take(8)) {
            affinity(seed, songs).forEach { (k, a) -> if (k !in t) score.mergeValue(k, weight * a, Double::plus) }
        }
        val byKey = artists(songs).associateBy { it.key }
        return score.entries.sortedByDescending { it.value }.mapNotNull { byKey[it.key] }.take(limit)
    }

    /**
     * How closely each artist is tied to [key]. Artists that share a chat are related, weighted so a
     * small themed channel counts for more than a huge mixed one. Collaborations count most.
     */
    fun affinity(key: String, songs: List<Song>): Map<String, Double> {
        val chatArtists = HashMap<Long, MutableSet<String>>()
        for (song in songs) for (name in artistNames(song)) chatArtists.getOrPut(song.chatId) { HashSet() }.add(artistKey(name))
        val score = HashMap<String, Double>()
        for (artists in chatArtists.values) if (key in artists && artists.size > 1) {
            val weight = 1.0 / (artists.size - 1)
            for (other in artists) if (other != key) score.mergeValue(other, weight, Double::plus)
        }
        for (song in songs) {
            val keys = artistNames(song).map(::artistKey)
            if (key in keys) for (other in keys) if (other != key) score.mergeValue(other, 2.0, Double::plus)
        }
        return score
    }

    /** Artists like [key], best match first. */
    fun related(key: String, songs: List<Song>, limit: Int = 12): List<Artist> {
        val byKey = artists(songs).associateBy { it.key }
        return affinity(key, songs).entries
            .sortedByDescending { it.value }
            .mapNotNull { byKey[it.key] }
            .take(limit)
    }

    /** The artists to show first: most listened, then those with the most songs. */
    fun topArtists(songs: List<Song>, limit: Int = 10): List<Artist> {
        val t = taste(songs)
        return artists(songs).sortedWith(
            compareByDescending<Artist> { t[it.key] ?: 0.0 }.thenByDescending { it.songs.size },
        ).take(limit)
    }

    /**
     * Songs picked for this listener. Artists they play and like score highest, artists related to
     * those come next, and songs heard recently are left out so the list keeps changing.
     */
    fun recommended(songs: List<Song>, limit: Int = 30): List<Song> {
        val t = taste(songs)
        val heard = History.recent.value.take(20).toSet()
        val pool = songs.filter { History.key(it) !in heard }
        if (t.isEmpty()) return spread(pool.sortedByDescending { it.date }, limit)

        val artistScore = HashMap<String, Double>(t)
        for ((seed, weight) in t.entries.sortedByDescending { it.value }.take(8)) {
            affinity(seed, songs).forEach { (k, a) -> artistScore.mergeValue(k, weight * a, Double::plus) }
        }
        val plays = History.songPlays.value
        val newest = songs.maxOfOrNull { it.date } ?: 0
        val ranked = pool.sortedByDescending { song ->
            val artist = artistNames(song).maxOfOrNull { artistScore[artistKey(it)] ?: 0.0 } ?: 0.0
            // Fresh songs get a small lift, songs already played a lot a small drop.
            val freshness = if (newest > 0) 0.5 * song.date / newest else 0.0
            artist + freshness - 0.2 * (plays[History.key(song)] ?: 0)
        }
        return spread(ranked, limit)
    }

    /** What to play after [seed] when the queue runs out: the same artist, then related artists. */
    fun radio(seed: Song, songs: List<Song>, exclude: Set<String>, limit: Int = 10): List<Song> {
        val keys = artistNames(seed).map(::artistKey)
        val related = HashMap<String, Double>()
        keys.forEach { k -> related.mergeValue(k, 3.0, Double::plus) }
        keys.forEach { k -> affinity(k, songs).forEach { (o, a) -> related.mergeValue(o, a, Double::plus) } }
        val heard = History.recent.value.take(10).toSet()
        val pool = songs.filter { it.id !in exclude && it != seed && History.key(it) !in heard }
        val ranked = pool
            .map { song -> song to (artistNames(song).maxOfOrNull { related[artistKey(it)] ?: 0.0 } ?: 0.0) }
            .filter { it.second > 0 || keys.isEmpty() }
            .sortedByDescending { it.second }
            .map { it.first }
        val picked = spread(ranked.shuffledWithin(limit * 3), limit)
        // Nothing related is known: fall back to songs from the same chat.
        return picked.ifEmpty { pool.filter { it.chatId == seed.chatId }.shuffled().take(limit) }
    }

    /** Songs that fit with [seeds], for a playlist's "Recommended songs". */
    fun similarTo(seeds: List<Song>, songs: List<Song>, limit: Int = 10): List<Song> {
        if (seeds.isEmpty()) return recommended(songs, limit)
        val exclude = seeds.map { it.id }.toSet()
        val picked = seeds.shuffled().take(5)
        val per = (limit / picked.size).coerceAtLeast(2)
        return picked.flatMap { radio(it, songs, exclude, per) }.distinct().filter { it.id !in exclude }.take(limit)
    }

    /** No more than two songs in a row from one artist. */
    private fun spread(ranked: List<Song>, limit: Int): List<Song> {
        val out = ArrayList<Song>()
        val perArtist = HashMap<String, Int>()
        val held = ArrayList<Song>()
        for (song in ranked) {
            if (out.size >= limit) break
            val k = artistNames(song).firstOrNull()?.let(::artistKey) ?: song.artist
            if ((perArtist[k] ?: 0) >= 2) { held.add(song); continue }
            perArtist.mergeValue(k, 1, Int::plus)
            out.add(song)
        }
        if (out.size < limit) out.addAll(held.take(limit - out.size))
        return out
    }

    /** Keeps the best [top] near the front but varies their order between plays. */
    private fun List<Song>.shuffledWithin(top: Int): List<Song> = take(top).shuffled() + drop(top)
}
