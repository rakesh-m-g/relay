package com.dote.relay.data

import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** One row of an exported playlist. */
data class CsvTrack(val title: String, val artists: List<String>, val durationMs: Long) {
    val artistLine: String get() = artists.joinToString(", ")
}

class ParsedPlaylist(val name: String, val tracks: List<CsvTrack>)

/**
 * Reads playlist exports. Column names are matched loosely, so files from Exportify
 * ("Track Name", "Artist Name(s)", "Duration (ms)") and from TuneMyMusic or Soundiiz
 * ("Track name", "Artist name") all work.
 */
object PlaylistCsv {
    fun parse(text: String, fileName: String?): ParsedPlaylist {
        val rows = rows(text.removePrefix("﻿"))
        require(rows.size >= 2) { "This file has no songs in it." }
        val header = rows.first().map { it.trim().lowercase() }
        fun col(vararg tests: (String) -> Boolean) = header.indexOfFirst { h -> tests.any { it(h) } }
        val title = col({ it == "track name" }, { it == "track name(s)" }, { it == "title" }, { it == "name" }, { it.contains("track") && it.contains("name") }, { it == "song" })
        val artist = col({ it.startsWith("artist name") }, { it == "artist" }, { it == "artists" }, { it.contains("artist") && !it.contains("uri") && !it.contains("id") })
        val duration = col({ it.startsWith("duration") }, { it.contains("length") })
        val playlist = col({ it == "playlist name" }, { it == "playlist" })
        require(title >= 0) { "Couldn't find a track name column. Export the playlist with Exportify and try again." }

        val tracks = rows.drop(1).mapNotNull { row ->
            val t = row.getOrNull(title)?.trim().orEmpty()
            if (t.isBlank()) return@mapNotNull null
            val a = row.getOrNull(artist)?.trim().orEmpty()
            // Exportify separates artists with commas; other tools use semicolons or slashes.
            val artists = a.split(Regex("""\s*[,;/]\s*""")).map { it.trim() }.filter { it.isNotBlank() }
            val d = row.getOrNull(duration)?.trim()?.let(::parseDuration) ?: 0L
            CsvTrack(t, artists, d)
        }
        require(tracks.isNotEmpty()) { "This file has no songs in it." }
        val name = rows.getOrNull(1)?.getOrNull(playlist)?.trim()?.takeIf { playlist >= 0 && it.isNotBlank() }
            ?: fileName?.substringBeforeLast('.')?.replace('_', ' ')?.trim()?.takeIf { it.isNotBlank() }
            ?: "Imported playlist"
        return ParsedPlaylist(name, tracks)
    }

    /** "215000" (ms), "3:35" or "215" (seconds). */
    private fun parseDuration(s: String): Long? {
        if (s.isBlank()) return null
        if (':' in s) {
            val parts = s.split(':').mapNotNull { it.toLongOrNull() }
            return parts.fold(0L) { acc, p -> acc * 60 + p } * 1000
        }
        val n = s.toDoubleOrNull() ?: return null
        return if (n > 10_000) n.toLong() else (n * 1000).toLong()
    }

    /** RFC 4180 CSV: quoted fields may hold commas, line breaks and doubled quotes. */
    private fun rows(text: String): List<List<String>> {
        val out = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { field.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == ',' -> { row.add(field.toString()); field.clear() }
                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                    row.add(field.toString()); field.clear()
                    if (row.any { it.isNotBlank() }) out.add(row)
                    row = ArrayList()
                }
                else -> field.append(c)
            }
            i++
        }
        row.add(field.toString())
        if (row.any { it.isNotBlank() }) out.add(row)
        return out
    }
}

/** Finds the song in the listener's chats that best fits an exported track, if any is close enough. */
object Matcher {
    private val BRACKETS = Regex("""\(.*?\)|\[.*?]""")
    private val FEAT = Regex("""(?i)\s(feat\.?|ft\.?|featuring|with)\s.*$""")
    private val VERSION = Regex("""(?i)\s-\s.*(remaster|version|edit|mix|live|mono|stereo|from).*$""")

    /** Lowercase, no accents, no brackets or "feat." tails, letters and digits only. Keeps Tamil, Hindi and other scripts. */
    fun norm(s: String): String {
        val plain = Platform.foldAccents(s).replace(Regex("""\p{Mn}+"""), "")
        return plain.replace(BRACKETS, " ").replace(VERSION, " ").replace(FEAT, " ")
            .lowercase()
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
    }

    private fun tokens(s: String) = norm(s).split(' ').filter { it.length > 1 }.toSet()

    fun score(track: CsvTrack, song: Song): Double {
        val want = norm(track.title)
        val have = norm(song.title)
        if (want.isBlank() || have.isBlank()) return 0.0
        val title = when {
            want == have -> 1.0
            have.contains(want) || want.contains(have) -> 0.8
            else -> {
                val a = tokens(track.title)
                val b = tokens(song.title)
                val overlap = if (a.isEmpty() || b.isEmpty()) 0.0 else (a intersect b).size.toDouble() / (a union b).size
                if (overlap >= 0.6) 0.6 else return 0.0
            }
        }
        // File names often put the artist in the title, so look for it in both.
        val songText = norm(song.artist + " " + song.title)
        val artist = if (track.artists.any { a -> norm(a).let { it.isNotBlank() && songText.contains(it) } }) 0.5 else 0.0
        val seconds = song.durationSeconds
        val duration = when {
            track.durationMs <= 0 || seconds <= 0 -> 0.0
            abs(track.durationMs / 1000 - seconds) <= 3 -> 0.3
            abs(track.durationMs / 1000 - seconds) > 15 -> -0.6
            else -> 0.0
        }
        return title + artist + duration
    }

    fun best(track: CsvTrack, songs: Collection<Song>): Song? =
        songs.map { it to score(track, it) }.filter { it.second >= 0.9 }.maxByOrNull { it.second }?.first
}

class ImportResult(val track: CsvTrack, val song: Song?)

data class ImportState(
    val name: String,
    val total: Int,
    val results: List<ImportResult> = emptyList(),
    val finished: Boolean = false,
) {
    val matched get() = results.count { it.song != null }
}

/**
 * Matches every track against the listener's music sources: first the songs already found, then a
 * search of the chats for the ones still missing. Runs outside any screen so it carries on if the
 * listener looks elsewhere.
 */
object Importer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val _state = MutableStateFlow<ImportState?>(null)
    val state: StateFlow<ImportState?> = _state.asStateFlow()

    fun start(playlist: ParsedPlaylist) {
        job?.cancel()
        _state.value = ImportState(playlist.name, playlist.tracks.size)
        job = scope.launch {
            val results = arrayOfNulls<ImportResult>(playlist.tracks.size)
            // A few searches at a time keeps Telegram from asking Relay to slow down.
            val gate = Semaphore(3)
            coroutineScope {
                playlist.tracks.mapIndexed { i, track ->
                    async {
                        val local = Matcher.best(track, Library.all.value)
                        val song = local ?: gate.withPermit {
                            val query = track.title.replace(Regex("""\(.*?\)|\[.*?]"""), " ").trim()
                            val found = runCatching { Library.search(query) }.getOrDefault(emptyList())
                            Matcher.best(track, found)
                        }
                        results[i] = ImportResult(track, song)
                        _state.update { s -> s?.copy(results = results.filterNotNull()) }
                    }
                }.awaitAll()
            }
            // Final list keeps the playlist's own order.
            _state.update { s -> s?.copy(results = results.filterNotNull(), finished = true) }
        }
    }

    fun rename(name: String) = _state.update { it?.copy(name = name) }

    /** Drops a match the listener says is wrong. */
    fun unmatch(track: CsvTrack) = _state.update { s ->
        s?.copy(results = s.results.map { if (it.track == track) ImportResult(track, null) else it })
    }

    fun clear() {
        job?.cancel()
        _state.value = null
    }
}
