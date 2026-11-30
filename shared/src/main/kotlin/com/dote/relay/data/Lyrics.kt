package com.dote.relay.data

import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

class LyricLine(val timeMs: Long, val text: String)

/** A song's words. [synced] lines carry times; plain lyrics have every time set to -1. */
class SongLyrics(val lines: List<LyricLine>, val synced: Boolean) {
    /** The line being sung at [positionMs], or -1 before the first. */
    fun indexAt(positionMs: Long): Int {
        if (!synced) return -1
        var found = -1
        for (i in lines.indices) if (lines[i].timeMs <= positionMs + 250) found = i else break
        return found
    }
}

/**
 * Lyrics from LRCLIB (lrclib.net), a free, open lyrics database. Only the song's title, artist and
 * length are sent. Results, including "none found", are cached on the device.
 */
object Lyrics {
    private const val API = "https://lrclib.net/api"
    private lateinit var prefs: Store
    private lateinit var dir: String
    private val memory = SafeMap<String, SongLyrics>()
    private val misses = SafeSet<String>()

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun init() {
        prefs = Platform.store("relay.lyrics")
        _enabled.value = prefs.getBoolean("enabled", true)
        dir = Files.dir(Files.join(Platform.cacheDir, "lyrics"))
    }

    fun toggle() {
        _enabled.value = !_enabled.value
        prefs.edit().putBoolean("enabled", _enabled.value).apply()
    }

    suspend fun forSong(song: Song, durationMs: Long): SongLyrics? = withContext(Dispatchers.IO) {
        if (!_enabled.value) return@withContext null
        val key = History.key(song)
        memory[key]?.let { return@withContext it }
        if (key in misses) return@withContext null
        val file = Files.join(dir, key.replace(':', '_') + ".json")
        // A miss is saved with its time and retried after a day, in case the lyrics were added since.
        val cached = file.takeIf { Files.exists(it) }?.let { runCatching { Files.readText(it) }.getOrNull() }?.takeIf { text ->
            val missedAt = parseObject(text)?.takeIf { "missedAt" in it }?.long("missedAt")
            missedAt == null || nowMs() - missedAt < 86_400_000L
        }?.takeIf { it.length > 2 }
        val json = cached ?: fetch(song, durationMs)?.also { Files.writeText(file, it) }
            ?: jsonOf("missedAt" to nowMs()).toString().also { Files.writeText(file, it) }
        val found = parse(json)
        if (found != null) memory[key] = found else misses.add(key)
        found
    }

    private fun fetch(song: Song, durationMs: Long): String? {
        val title = clean(song.title)
        val artist = Music.artistNames(song).firstOrNull().orEmpty()
        val seconds = (durationMs / 1000).toInt().takeIf { it > 0 } ?: song.durationSeconds
        if (title.isBlank()) return null

        if (artist.isNotBlank() && seconds > 0) {
            get("$API/get?track_name=${enc(title)}&artist_name=${enc(artist)}&duration=$seconds")?.let { body ->
                if (parseObject(body)?.hasLyrics() == true) return body
            }
        }
        val query = if (artist.isNotBlank()) "track_name=${enc(title)}&artist_name=${enc(artist)}" else "q=${enc(title)}"
        val found = parseArray(get("$API/search?$query") ?: return null) ?: return null
        val candidates = found.objects().filter { it.hasLyrics() }
        // The song length is the best guard against a same-named but different song.
        return candidates
            .filter { seconds <= 0 || abs(it.double("duration") - seconds) <= 4 }
            .sortedWith(compareByDescending<JsonObject> { it.text("syncedLyrics").isNotBlank() }.thenBy { abs(it.double("duration") - seconds) })
            .firstOrNull()?.toString()
    }

    /** JSON null reads as empty. */
    private fun JsonObject.text(name: String): String = str(name)

    private fun JsonObject.hasLyrics() =
        !bool("instrumental") && (text("syncedLyrics").isNotBlank() || text("plainLyrics").isNotBlank())

    private fun parse(json: String): SongLyrics? = runCatching {
        val o = parseObject(json) ?: return@runCatching null
        val synced = o.text("syncedLyrics").takeIf { it.isNotBlank() }
        if (synced != null) {
            val lines = synced.lines().mapNotNull { line ->
                val m = LRC.matchEntire(line.trim()) ?: return@mapNotNull null
                val (min, sec, frac, text) = m.destructured
                val ms = min.toLong() * 60_000 + sec.toLong() * 1000 + frac.padEnd(3, '0').take(3).toLong()
                LyricLine(ms, text.trim())
            }.sortedBy { it.timeMs }
            if (lines.isNotEmpty()) return@runCatching SongLyrics(lines, synced = true)
        }
        val plain = o.text("plainLyrics").takeIf { it.isNotBlank() } ?: return@runCatching null
        SongLyrics(plain.lines().map { LyricLine(-1, it.trim()) }, synced = false)
    }.getOrNull()

    private val LRC = Regex("""\[(\d+):(\d{1,2})(?:[.:](\d{1,3}))?](.*)""")

    /** Drops the noise file names carry: bracketed notes, site names, track numbers. */
    private fun clean(title: String): String =
        title
            .replace(Regex("""\(.*?\)|\[.*?]|\{.*?\}"""), " ")
            .replace(Regex("""(?i)\b(www\.)?\S+\.(com|net|in|org|co|me|cc)\b"""), " ")
            .replace(Regex("""(?i)\b(320|128)\s?kbps\b|\bofficial\b.*$|\blyrics?\b"""), " ")
            .replace(Regex("""^\s*\d{1,3}\s*[-.]\s*"""), "")
            .replace(Regex("""\s*[-|]\s*$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun enc(s: String) = urlEncode(s)

    // LRCLIB asks clients to identify themselves.
    private fun get(url: String): String? = runCatching { Platform.httpGet(url, "Relay ${Platform.appVersion} (${Platform.kind})") }.getOrNull()
}
