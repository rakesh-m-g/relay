package com.dote.relay.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import androidx.media3.common.Player
import com.dote.relay.MainActivity
import com.dote.relay.R

/**
 * The home-screen player: cover, song and artist, with previous, play or pause and next. Buttons
 * reach the same player as the app, through its connection to the playback service; tapping the
 * rest opens Relay.
 */
class RelayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        push(context, last ?: State("Relay", "Tap to open your music", false, null))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action !in setOf(PLAY_PAUSE, NEXT, PREVIOUS)) return
        val done = goAsync()
        val main = Handler(Looper.getMainLooper())
        // Never hold the broadcast longer than Android allows, even if the player is slow to connect.
        val finish = Runnable { runCatching { done.finish() } }
        main.postDelayed(finish, 8_000)
        main.post {
            Playback.connect(context.applicationContext)
            Playback.whenConnected { c ->
                when (action) {
                    PLAY_PAUSE -> Playback.toggle()
                    NEXT -> c.seekToNext()
                    PREVIOUS -> c.seekToPrevious()
                }
                main.removeCallbacks(finish)
                runCatching { done.finish() }
            }
        }
    }

    private data class State(val title: String, val artist: String, val playing: Boolean, val art: Bitmap?)

    companion object {
        private const val PLAY_PAUSE = "com.dote.relay.widget.PLAY_PAUSE"
        private const val NEXT = "com.dote.relay.widget.NEXT"
        private const val PREVIOUS = "com.dote.relay.widget.PREVIOUS"
        private var last: State? = null
        private var lastArtKey: Int = 0

        /** Called by the playback service as things change; only redraws when something shown changed. */
        fun update(context: Context, player: Player) {
            val meta = player.mediaMetadata
            val title = meta.title?.toString()?.takeIf { it.isNotBlank() } ?: "Relay"
            val artist = meta.artist?.toString()?.takeIf { it.isNotBlank() } ?: if (player.mediaItemCount == 0) "Tap to open your music" else ""
            val bytes = meta.artworkData
            val artKey = bytes?.contentHashCode() ?: 0
            val art = if (artKey == lastArtKey) last?.art else bytes?.let { b ->
                runCatching { BitmapFactory.decodeByteArray(b, 0, b.size)?.let { Bitmap.createScaledBitmap(it, 160, 160, true) } }.getOrNull()
            }
            val state = State(title, artist, player.wantsToPlay(), art)
            if (state == last) return
            last = state
            lastArtKey = artKey
            push(context, state)
        }

        private fun push(context: Context, s: State) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(context, RelayWidget::class.java)) }.getOrNull() ?: return
            if (ids.isEmpty()) return
            val views = RemoteViews(context.packageName, R.layout.widget_player).apply {
                setTextViewText(R.id.widget_title, s.title)
                setTextViewText(R.id.widget_artist, s.artist)
                setImageViewResource(R.id.widget_play, if (s.playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
                if (s.art != null) setImageViewBitmap(R.id.widget_art, s.art) else setImageViewResource(R.id.widget_art, R.drawable.ic_launcher)
                setOnClickPendingIntent(R.id.widget_play, broadcast(context, PLAY_PAUSE))
                setOnClickPendingIntent(R.id.widget_next, broadcast(context, NEXT))
                setOnClickPendingIntent(R.id.widget_previous, broadcast(context, PREVIOUS))
                setOnClickPendingIntent(
                    R.id.widget_root,
                    PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                )
            }
            runCatching { manager.updateAppWidget(ids, views) }
        }

        private fun broadcast(context: Context, action: String): PendingIntent =
            PendingIntent.getBroadcast(context, action.hashCode(), Intent(context, RelayWidget::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
