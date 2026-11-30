package com.dote.relay.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.dote.relay.cinema.StreamServer
import com.dote.relay.data.Song

/**
 * Music on a TV, Chromecast or smart speaker, the way Movies casts films: Relay serves the songs
 * over the Wi-Fi and a cast app on the phone (Web Video Caster, LocalCast, BubbleUPnP, VLC…)
 * sends them to the device. Relay pauses on the phone while the TV plays.
 */
object MusicCast {
    /** Sends [song] to a cast app. Returns a problem to show, or null when the app opened. */
    fun song(context: Context, song: Song): String? {
        val url = StreamServer.urlForSong(song) ?: return "Connect to Wi-Fi to play on a TV or speaker."
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(url), "audio/*")
            .putExtra(Intent.EXTRA_TITLE, "${song.title} – ${song.artist}")
            .putExtra("title", "${song.title} – ${song.artist}")
        return open(context, intent, "No app on this phone can cast music. Install a cast app such as Web Video Caster or BubbleUPnP.")
    }

    /** Sends [songs] as one playlist, for cast apps that play lists. */
    fun queue(context: Context, songs: List<Song>): String? {
        if (songs.isEmpty()) return "Nothing is queued."
        val url = StreamServer.playlistUrl(songs) ?: return "Connect to Wi-Fi to play on a TV or speaker."
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(url), "audio/x-mpegurl")
            .putExtra(Intent.EXTRA_TITLE, "Relay queue")
            .putExtra("title", "Relay queue")
        return open(context, intent, "No app on this phone plays playlists. Try \"This song\", or a cast app such as BubbleUPnP or VLC.")
    }

    private fun open(context: Context, intent: Intent, none: String): String? = runCatching {
        context.startActivity(Intent.createChooser(intent, "Play on TV with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        // The TV plays it now; the phone stops so the two don't play over each other.
        Playback.pauseForCast()
        null
    }.getOrElse { none }
}
