package com.dote.relay.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Playlists travel between apps as CSV files with Exportify's column names. Another Relay user can
 * open the file to rebuild the playlist from their own chats, and tools such as TuneMyMusic or
 * Soundiiz can turn the same file into a playlist on Spotify, YouTube Music or Apple Music.
 */
object Share {
    private fun quote(s: String) = "\"" + s.replace("\"", "\"\"") + "\""

    fun csv(songs: List<Song>): String = buildString {
        append("Track Name,Artist Name(s),Duration (ms)\r\n")
        songs.forEach { s ->
            append(quote(s.title)).append(',')
            append(quote(Music.artistNames(s).joinToString(", ").ifBlank { s.artist })).append(',')
            append(s.durationSeconds * 1000L).append("\r\n")
        }
    }

    fun playlist(context: Context, name: String, songs: List<Song>) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val safe = name.replace(Regex("""[^\p{L}\p{N} _-]"""), "").trim().ifBlank { "playlist" }.replace(' ', '_')
        val file = File(dir, "$safe.csv").apply { writeText(csv(songs)) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/csv")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, name)
            .putExtra(Intent.EXTRA_TEXT, "\"$name\" — ${songs.size} songs. Open the file in Relay to play it from your own Telegram chats.")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share playlist").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private val _incoming = MutableStateFlow<Uri?>(null)
    /** A playlist file opened from another app, waiting to be imported. */
    val incoming: StateFlow<Uri?> = _incoming.asStateFlow()

    fun receive(uri: Uri?) {
        if (uri != null) _incoming.value = uri
    }

    fun take(): Uri? = _incoming.value.also { _incoming.value = null }
}
