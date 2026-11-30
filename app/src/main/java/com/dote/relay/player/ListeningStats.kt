package com.dote.relay.player

import android.content.Context
import java.io.File
import java.util.Calendar
import java.util.TimeZone

/**
 * What the listener actually heard, for the listening stats ("Wrapped") screen: every song play
 * with how long it was listened to and when. The player service feeds it while music plays, so it
 * counts songs started from the car, a headset or the widget too.
 *
 * Kept as a plain text file in the app's own storage, one line per stretch of listening:
 * play start, song id, milliseconds heard, title, artist. A play paused and resumed writes more
 * than one line with the same start, and they are added up.
 */
object ListeningStats {
    private const val FILE = "listening.log"

    /** A play counts once 30 seconds of it were heard, as streaming services count them. */
    const val PLAY_MS = 30_000L

    class Entry(val start: Long, val id: String, val ms: Long, val title: String, val artist: String)

    private var currentId: String? = null
    private var currentStart = 0L
    private var title = ""
    private var artist = ""
    private var pendingMs = 0L

    private fun file(context: Context) = File(context.filesDir, FILE)

    /** [ms] more of [id] was heard. Called by the player service about ten times a second while playing. */
    fun heard(context: Context, id: String, songTitle: String, songArtist: String, ms: Long) {
        if (id != currentId) {
            flush(context)
            currentId = id
            currentStart = System.currentTimeMillis()
            title = songTitle
            artist = songArtist
        }
        pendingMs += ms
        if (pendingMs >= 60_000) flush(context)
    }

    /** Writes what was heard since the last write. Called on pause, on a new song, and as Relay closes. */
    fun flush(context: Context) {
        val id = currentId ?: return
        if (pendingMs < 1_000) return
        val line = listOf(currentStart.toString(), id, pendingMs.toString(), clean(title), clean(artist)).joinToString("\t")
        runCatching { file(context).appendText(line + "\n") }
        pendingMs = 0
    }

    /** A pause ends the stretch; the same play carries on if the same song resumes. */
    fun paused(context: Context) = flush(context)

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ')

    fun load(context: Context): List<Entry> = runCatching {
        file(context).takeIf { it.exists() }?.readLines()?.mapNotNull(::parse).orEmpty()
    }.getOrDefault(emptyList())

    fun parse(line: String): Entry? {
        val p = line.split('\t')
        if (p.size < 5) return null
        return Entry(p[0].toLongOrNull() ?: return null, p[1], p[2].toLongOrNull() ?: return null, p[3], p[4])
    }

    /** The first day anything was counted, for "since …" on the stats screen. */
    fun since(entries: List<Entry>): Long? = entries.minOfOrNull { it.start }

    fun clear(context: Context) {
        currentId = null
        pendingMs = 0
        runCatching { file(context).delete() }
    }

    // ---- Summaries ----

    class Top(val id: String, val title: String, val artist: String, val plays: Int, val ms: Long)
    class TopArtist(val name: String, val plays: Int, val ms: Long)

    class Summary(
        val totalMs: Long,
        val plays: Int,
        val songs: Int,
        val artists: Int,
        val topSongs: List<Top>,
        val topArtists: List<TopArtist>,
        /** Milliseconds heard in the morning (5–12), afternoon (12–17), evening (17–22) and night (22–5). */
        val timeOfDay: List<Long>,
        /** Milliseconds heard on each day of the week, Monday first. */
        val weekdays: List<Long>,
        /** Milliseconds heard in each month of the period, oldest first, as (year, month 0–11, ms). */
        val months: List<Triple<Int, Int, Long>>,
    )

    /** The main artist of an artist line: "A, B", "A & B" and "A feat. B" all give A. */
    fun mainArtist(artist: String): String =
        artist.split(Regex("""\s*(,|&|;|/|\bfeat\b\.?|\bft\b\.?)\s*""", RegexOption.IGNORE_CASE))
            .firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    /** Everything listened to from [from] (inclusive) to [to] (exclusive), in epoch milliseconds. */
    fun summarize(entries: List<Entry>, from: Long, to: Long, zone: TimeZone = TimeZone.getDefault(), limit: Int = 5): Summary {
        val inRange = entries.filter { it.start in from until to }
        // Lines from the same play are added up first, so a paused song still counts once.
        val plays = inRange.groupBy { it.start to it.id }.map { (key, lines) ->
            val first = lines.first()
            Entry(key.first, key.second, lines.sumOf { it.ms }, first.title, first.artist)
        }
        val counted = plays.filter { it.ms >= PLAY_MS }
        val bySong = plays.groupBy { it.id }.map { (id, list) ->
            Top(id, list.last().title, list.last().artist, list.count { it.ms >= PLAY_MS }, list.sumOf { it.ms })
        }
        val byArtist = plays.filter { mainArtist(it.artist).isNotBlank() }
            .groupBy { mainArtist(it.artist).lowercase() }
            .map { (_, list) ->
                // Shown the way it is most often written.
                val name = list.groupingBy { mainArtist(it.artist) }.eachCount().maxByOrNull { it.value }!!.key
                TopArtist(name, list.count { it.ms >= PLAY_MS }, list.sumOf { it.ms })
            }
        val calendar = Calendar.getInstance(zone)
        val timeOfDay = LongArray(4)
        val weekdays = LongArray(7)
        val months = LinkedHashMap<Pair<Int, Int>, Long>()
        plays.sortedBy { it.start }.forEach { p ->
            calendar.timeInMillis = p.start
            val hour = calendar.get(Calendar.HOUR_OF_DAY)
            val slot = when (hour) {
                in 5..11 -> 0
                in 12..16 -> 1
                in 17..21 -> 2
                else -> 3
            }
            timeOfDay[slot] += p.ms
            // Calendar's Sunday is 1; Monday comes first here.
            weekdays[(calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7] += p.ms
            val month = calendar.get(Calendar.YEAR) to calendar.get(Calendar.MONTH)
            months[month] = (months[month] ?: 0L) + p.ms
        }
        return Summary(
            totalMs = plays.sumOf { it.ms },
            plays = counted.size,
            songs = counted.map { it.id }.distinct().size,
            artists = counted.map { mainArtist(it.artist).lowercase() }.filter { it.isNotBlank() }.distinct().size,
            topSongs = bySong.filter { it.plays > 0 }.sortedWith(compareByDescending<Top> { it.plays }.thenByDescending { it.ms }).take(limit),
            topArtists = byArtist.filter { it.plays > 0 }.sortedWith(compareByDescending<TopArtist> { it.ms }.thenByDescending { it.plays }).take(limit),
            timeOfDay = timeOfDay.toList(),
            weekdays = weekdays.toList(),
            months = months.map { (k, v) -> Triple(k.first, k.second, v) },
        )
    }
}
