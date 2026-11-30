package com.dote.relay.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.data.Song
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** What the music catalogue knows about a song. */
data class SongFacts(
    val album: String?,
    val released: String?,
    val genre: String?,
    val lengthMs: Long?,
    val artwork: String?,
    val explicit: Boolean,
    val trackNumber: Int?,
    val trackCount: Int?,
)

/**
 * Album, release date, genre and high-resolution artwork for the playing song, from Apple's free
 * iTunes Search API (no account or key). Only the song's title and artist are sent. Results,
 * including "not found", are kept on the phone so each song is looked up once.
 */
object SongDetails {
    private lateinit var prefs: SharedPreferences
    private lateinit var dir: File
    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("relay.songDetails", Context.MODE_PRIVATE)
        dir = File(context.filesDir, "song-details").apply { mkdirs() }
        _enabled.value = prefs.getBoolean("enabled", true)
    }

    fun toggle() {
        _enabled.value = !_enabled.value
        prefs.edit().putBoolean("enabled", _enabled.value).apply()
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("""\(.*?\)|\[.*?]|feat\..*|ft\..*"""), " ").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    suspend fun lookup(song: Song): SongFacts? = withContext(Dispatchers.IO) {
        if (!_enabled.value) return@withContext null
        val file = File(dir, (song.title + "|" + song.artist).hashCode().toUInt().toString(16) + ".json")
        if (file.exists()) return@withContext runCatching { parse(JSONObject(file.readText())) }.getOrNull()
        val term = URLEncoder.encode("${song.artist} ${song.title}".trim(), "UTF-8")
        val body = runCatching {
            val c = URL("https://itunes.apple.com/search?media=music&entity=song&limit=10&term=$term").openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 10000
            try { if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null } finally { c.disconnect() }
        }.getOrNull() ?: return@withContext null
        val results = runCatching { JSONObject(body).getJSONArray("results") }.getOrNull() ?: return@withContext null
        val title = norm(song.title)
        val artist = norm(song.artist)
        // The same title, and an artist that overlaps; otherwise better nothing than a wrong album.
        val best = (0 until results.length()).map(results::getJSONObject).firstOrNull { r ->
            val t = norm(r.optString("trackName"))
            val a = norm(r.optString("artistName"))
            (t == title || t.startsWith(title) || title.startsWith(t)) && t.isNotEmpty() &&
                (artist.isEmpty() || a.split(' ').any { it.length > 2 && it in artist } || artist.split(' ').any { it.length > 2 && it in a })
        }
        file.writeText((best ?: JSONObject()).toString())
        best?.let(::parse)
    }

    private fun parse(o: JSONObject): SongFacts? {
        if (!o.has("trackName")) return null
        return SongFacts(
            album = o.optString("collectionName").takeIf { it.isNotBlank() },
            released = o.optString("releaseDate").take(10).takeIf { it.length == 10 },
            genre = o.optString("primaryGenreName").takeIf { it.isNotBlank() },
            lengthMs = o.optLong("trackTimeMillis").takeIf { it > 0 },
            artwork = o.optString("artworkUrl100").takeIf { it.isNotBlank() }?.replace("100x100bb", "600x600bb"),
            explicit = o.optString("trackExplicitness") == "explicit",
            trackNumber = o.optInt("trackNumber").takeIf { it > 0 },
            trackCount = o.optInt("trackCount").takeIf { it > 0 },
        )
    }
}

/** "About this song" in Now Playing: album art, album, release date, genre and track number. */
@Composable
fun SongDetailsCard(song: Song, background: Color) {
    val on by SongDetails.enabled.collectAsState()
    if (!on) return
    val facts by produceState<SongFacts?>(null, song.id) { value = runCatching { SongDetails.lookup(song) }.getOrNull() }
    val f = facts ?: return
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(background).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("About this song", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            f.artwork?.let { UrlImage(it, Modifier.size(84.dp).clip(RoundedCornerShape(8.dp)), maxPx = 300, breathe = true) }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                f.album?.let { Text(it, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2) }
                val year = f.released?.take(4)
                Text(listOfNotNull(year, f.genre, if (f.explicit) "Explicit" else null).joinToString("  ·  "), color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
                if (f.trackNumber != null && f.trackCount != null) Text("Track ${f.trackNumber} of ${f.trackCount}", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
            }
        }
        f.released?.let { d ->
            val shown = runCatching { java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.getDefault()).format(java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(d)!!) }.getOrDefault(d)
            Row { Text("Released", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, modifier = Modifier.width(90.dp)); Text(shown, color = Color.White, fontSize = 13.sp) }
        }
        f.lengthMs?.let { Row { Text("Length", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, modifier = Modifier.width(90.dp)); Text(formatTime(it), color = Color.White, fontSize = 13.sp) } }
        Text("Details from Apple Music", color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp)
    }
}
