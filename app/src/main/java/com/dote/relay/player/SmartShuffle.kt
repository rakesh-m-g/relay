package com.dote.relay.player

import com.dote.relay.data.Follows
import com.dote.relay.data.History
import com.dote.relay.data.Likes
import com.dote.relay.data.Music
import com.dote.relay.data.Platform
import com.dote.relay.data.Store
import com.dote.relay.data.Song
import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The three states of the shuffle button, as in Spotify: off, shuffle, then Smart Shuffle. */
enum class ShuffleMode { Off, Shuffle, Smart }

/**
 * How the listener reacts to each song on this phone: songs skipped early, songs heard to the end,
 * and recommendations they asked Smart Shuffle not to suggest again for a playlist.
 * Keys are History's "chat:message" keys, so a song keeps its record when its file is re-sent.
 */
object ListeningSignals {
    /** Under this much of a song (or under 30 seconds) a jump to another song counts as a skip. */
    const val SKIP_FRACTION = 0.25
    const val SKIP_MS = 30_000L
    /** Past this much of a song a jump counts as having heard it. */
    const val FINISH_FRACTION = 0.70

    private lateinit var prefs: Store

    private val _skips = MutableStateFlow<Map<String, Int>>(emptyMap())
    val skips: StateFlow<Map<String, Int>> = _skips.asStateFlow()

    private val _finishes = MutableStateFlow<Map<String, Int>>(emptyMap())
    val finishes: StateFlow<Map<String, Int>> = _finishes.asStateFlow()

    /** Playlist id to the song keys hidden from its Smart Shuffle. */
    private val _hidden = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val hidden: StateFlow<Map<String, Set<String>>> = _hidden.asStateFlow()

    fun init() {
        prefs = Platform.store("relay.signals")
        _skips.value = readCounts("skips")
        _finishes.value = readCounts("finishes")
        _hidden.value = prefs.getString("hidden", "").orEmpty().lines().mapNotNull { line ->
            val tab = line.indexOf('\t')
            if (tab <= 0) null else line.substring(0, tab) to line.substring(tab + 1).split(' ').filter { it.isNotBlank() }.toSet()
        }.toMap()
    }

    fun skipped(song: Song) {
        val k = History.key(song)
        _skips.update { it + (k to (it[k] ?: 0) + 1) }
        save()
    }

    fun finished(song: Song) {
        val k = History.key(song)
        _finishes.update { it + (k to (it[k] ?: 0) + 1) }
        save()
    }

    /** Sorts a jump away from [song] at [positionMs] into a skip, a full listen, or neither. */
    fun leftAt(song: Song, positionMs: Long, lengthMs: Long) {
        val length = if (lengthMs > 0) lengthMs else song.durationSeconds * 1000L
        when {
            positionMs < SKIP_MS || (length > 0 && positionMs < length * SKIP_FRACTION) -> skipped(song)
            length > 0 && positionMs > length * FINISH_FRACTION -> finished(song)
        }
    }

    /** From 0 (always heard through) towards 1 (always skipped). Songs with no record score 0. */
    fun skipRate(song: Song): Double {
        val k = History.key(song)
        val s = _skips.value[k] ?: 0
        val f = _finishes.value[k] ?: 0
        return s.toDouble() / (s + f + 1)
    }

    /** Skipped at least twice and more often than heard through: Smart Shuffle stops suggesting it. */
    fun disliked(song: Song): Boolean {
        val k = History.key(song)
        val s = _skips.value[k] ?: 0
        return s >= 2 && s > (_finishes.value[k] ?: 0)
    }

    fun hide(listId: String, song: Song) {
        val k = History.key(song)
        _hidden.update { it + (listId to (it[listId].orEmpty() + k)) }
        save()
    }

    fun isHidden(listId: String, song: Song) = History.key(song) in _hidden.value[listId].orEmpty()

    fun clear() {
        _skips.value = emptyMap()
        _finishes.value = emptyMap()
        _hidden.value = emptyMap()
        prefs.edit().clear().apply()
    }

    private fun save() {
        prefs.edit()
            .putString("skips", writeCounts(_skips.value))
            .putString("finishes", writeCounts(_finishes.value))
            .putString("hidden", _hidden.value.entries.joinToString("\n") { "${it.key}\t${it.value.joinToString(" ")}" })
            .apply()
    }

    private fun readCounts(name: String): Map<String, Int> =
        prefs.getString(name, "").orEmpty().lines().mapNotNull { line ->
            val tab = line.lastIndexOf('\t')
            if (tab <= 0) null else line.substring(0, tab) to (line.substring(tab + 1).toIntOrNull() ?: return@mapNotNull null)
        }.toMap()

    private fun writeCounts(counts: Map<String, Int>) = counts.entries.joinToString("\n") { "${it.key}\t${it.value}" }
}

/**
 * Smart Shuffle, modelled on Spotify's:
 * - only for your playlists and Liked Songs, with at least [MIN_SONGS] songs;
 * - the playlist's own songs play in a taste-weighted shuffle, with artists spread out and songs
 *   heard recently moved to the end;
 * - after every [EVERY] playlist songs comes one recommendation that fits the playlist (marked ✨),
 *   which the listener can add to the playlist or ask not to hear again;
 * - recommendations are picked fresh every time it starts, or on Refresh.
 */
object SmartShuffle {
    const val MIN_SONGS = 15
    /** One recommendation after every this many playlist songs, about a quarter of what plays. */
    const val EVERY = 3
    /** The list id Liked Songs uses, the same id downloads and recents use for it. */
    const val LIKED = "liked"
    /** Songs among the last this many plays go to the end of the order. */
    private const val RECENT = 20
    /** How far ahead the artist spreading looks for a song by someone else. */
    private const val LOOKAHEAD = 12

    fun eligible(listId: String?, songCount: Int) = listId != null && songCount >= MIN_SONGS

    class Result(val order: List<Song>, val picks: Set<String>)

    /**
     * The full play order: [first] (if given) and then the playlist's other songs, with a
     * recommendation after every [EVERY]. Heavy; call off the main thread.
     */
    fun build(listId: String, songs: List<Song>, all: List<Song>, first: Song? = null, random: Random = Random.Default): Result {
        val rest = songs.filter { it != first }.distinct()
        val ordered = order(rest, random)
        val wanted = (ordered.size + (if (first != null) 1 else 0)) / EVERY
        val recs = recommendations(listId, songs, all, wanted, random)
        return Result(interleave(listOfNotNull(first), ordered, recs), recs.map { it.id }.toSet())
    }

    /** Puts a recommendation after every [EVERY] playlist songs, counting [head] as already played. */
    fun interleave(head: List<Song>, ordered: List<Song>, recs: List<Song>): List<Song> {
        val out = ArrayList<Song>(head.size + ordered.size + recs.size)
        out += head
        var count = head.size
        val queue = ArrayDeque(recs)
        for (song in ordered) {
            out += song
            count++
            if (count % EVERY == 0) queue.removeFirstOrNull()?.let(out::add)
        }
        return out
    }

    /**
     * The playlist's own songs in a shuffle that leans towards what the listener enjoys: each song
     * gets a score, and songs are drawn at random with better scores more likely (weighted random
     * sampling), so the order varies every time but favourites tend to come sooner.
     */
    fun order(songs: List<Song>, random: Random = Random.Default): List<Song> {
        if (songs.size < 2) return songs
        val taste = artistTaste()
        val liked = Likes.ids.value
        val recent = History.recent.value.take(RECENT).toSet()
        val (heard, fresh) = songs.partition { History.key(it) in recent }
        fun draw(list: List<Song>): List<Song> = list
            .map { song ->
                val weight = exp(score(song, taste, Likes.isLiked(liked, song)))
                // Efraimidis–Spirakis: sorting by u^(1/w) draws without replacement in proportion to w.
                song to ln(random.nextDouble(1e-12, 1.0)) / weight
            }
            .sortedByDescending { it.second }
            .map { it.first }
        // Songs played lately still play, but after the others, oldest play first.
        val heardOrder = heard.sortedByDescending { History.recent.value.indexOf(History.key(it)) }
        return spread(draw(fresh) + heardOrder)
    }

    /**
     * How much the listener should enjoy [song] now, roughly from -2 to +3. Taste for the artist
     * counts most; liked songs get a lift; songs they keep skipping drop.
     */
    private fun score(song: Song, taste: Map<String, Double>, liked: Boolean): Double {
        val artist = Music.artistNames(song).maxOfOrNull { taste[Music.artistKey(it)] ?: 0.0 } ?: 0.0
        // Logarithmic, so a hundred plays of one artist doesn't drown out everyone else.
        val fondness = ln(1.0 + artist) / 2.0
        return fondness + (if (liked) 0.6 else 0.0) - 2.0 * ListeningSignals.skipRate(song)
    }

    /** Plays of each artist, plus a bonus for liked songs and followed artists. */
    private fun artistTaste(): Map<String, Double> {
        val score = HashMap<String, Double>()
        History.artistPlays.value.forEach { (k, n) -> score.merge(k, n.toDouble(), Double::plus) }
        Follows.artists.value.keys.forEach { score.merge(it, 5.0, Double::plus) }
        return score
    }

    /**
     * Keeps two songs by the same artist from playing back to back wherever another song can go
     * between, while keeping the order it was given as far as it can. It takes the next song by a
     * different artist (looking a few songs ahead), except when one artist has so many songs left
     * that they must be placed now to stay spread out to the end, as Spotify's shuffle spreads
     * each artist across the whole list.
     */
    private fun spread(songs: List<Song>): List<Song> {
        val left = songs.toMutableList()
        val remaining = HashMap<String, Int>()
        for (s in left) remaining.merge(lead(s), 1, Int::plus)
        val out = ArrayList<Song>(songs.size)
        var last: String? = null
        while (left.isNotEmpty()) {
            val (top, most) = remaining.maxBy { it.value }
            val i = if (top != last && most * 2 > left.size) {
                // This artist fills over half of what's left: if it waits, two of its songs will touch.
                left.indexOfFirst { lead(it) == top }
            } else {
                (0 until minOf(LOOKAHEAD, left.size)).firstOrNull { lead(left[it]) != last }
                    ?: left.indexOfFirst { lead(it) != last }.takeIf { it >= 0 }
                    ?: 0
            }
            val song = left.removeAt(i)
            out += song
            last = lead(song)
            remaining.merge(last, -1, Int::plus)
            if (remaining[last] == 0) remaining.remove(last)
        }
        return out
    }

    private fun lead(song: Song) = Music.artistNames(song).firstOrNull()?.let(Music::artistKey) ?: song.artist.lowercase()

    /**
     * [count] songs that fit the playlist and aren't in it: songs like its own (Music.similarTo),
     * topped up from the listener's general recommendations. Leaves out songs hidden from this
     * playlist and songs the listener keeps skipping.
     */
    fun recommendations(listId: String, songs: List<Song>, all: List<Song>, count: Int, random: Random = Random.Default): List<Song> {
        if (count <= 0) return emptyList()
        val inList = songs.map(History::key).toSet()
        fun ok(s: Song) = History.key(s) !in inList && !ListeningSignals.isHidden(listId, s) && !ListeningSignals.disliked(s)
        val picked = LinkedHashSet<Song>()
        // Several passes, as each picks different seed songs from the playlist.
        repeat(3) {
            if (picked.size >= count) return@repeat
            Music.similarTo(songs.shuffled(random), all, (count - picked.size) * 2 + 5).filter(::ok).forEach(picked::add)
        }
        if (picked.size < count) Music.recommended(all, count * 2).filter(::ok).forEach(picked::add)
        return spread(picked.take(count).shuffled(random))
    }
}
