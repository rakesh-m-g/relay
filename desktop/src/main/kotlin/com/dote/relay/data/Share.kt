package com.dote.relay.data

import java.awt.FileDialog
import java.awt.Frame
import java.io.File

/**
 * Playlists travel as CSV files with Exportify's column names, the same files the phone app shares,
 * so a playlist exported here imports on the phone and the other way round.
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

    /** Asks where to save, then writes the playlist there. Returns the file, or null if cancelled. */
    fun exportPlaylist(name: String, songs: List<Song>): File? {
        val safe = name.replace(Regex("""[^\p{L}\p{N} _-]"""), "").trim().ifBlank { "playlist" }.replace(' ', '_')
        val dialog = FileDialog(null as Frame?, "Export playlist", FileDialog.SAVE).apply {
            file = "$safe.csv"
            isVisible = true
        }
        val chosen = dialog.file ?: return null
        val file = File(dialog.directory, if (chosen.endsWith(".csv", ignoreCase = true)) chosen else "$chosen.csv")
        file.writeText(csv(songs))
        return file
    }

    /** Asks for a CSV file and starts matching its tracks against the listener's chats. */
    fun importPlaylist(): Boolean {
        val dialog = FileDialog(null as Frame?, "Import a playlist (CSV)", FileDialog.LOAD).apply {
            setFilenameFilter { _, n -> n.endsWith(".csv", ignoreCase = true) }
            file = "*.csv"
            isVisible = true
        }
        val chosen = dialog.file ?: return false
        val file = File(dialog.directory, chosen)
        Importer.start(PlaylistCsv.parse(file.readText(), file.name))
        return true
    }
}
