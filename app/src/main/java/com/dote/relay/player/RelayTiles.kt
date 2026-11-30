package com.dote.relay.player

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.dote.relay.R

/**
 * Relay in the Quick Settings panel: one tile plays or pauses and shows the song, another skips to
 * the next one. Long-pressing either opens Relay. Android 7 and later.
 */
object TileState {
    @Volatile var title: String? = null
    @Volatile var artist: String? = null
    @Volatile var playing: Boolean = false

    /** Called by the player service when the song or play state changes; redraws the tiles if they show. */
    fun update(context: Context, newTitle: String?, newArtist: String?, nowPlaying: Boolean) {
        if (newTitle == title && newArtist == artist && nowPlaying == playing) return
        title = newTitle
        artist = newArtist
        playing = nowPlaying
        if (Build.VERSION.SDK_INT >= 24) {
            runCatching { TileService.requestListeningState(context, ComponentName(context, PlayPauseTile::class.java)) }
            runCatching { TileService.requestListeningState(context, ComponentName(context, NextTile::class.java)) }
        }
    }
}

@RequiresApi(24)
class PlayPauseTile : TileService() {
    override fun onStartListening() = draw()

    override fun onClick() {
        Playback.connect(applicationContext)
        // The service redraws the tile once the player has changed.
        Playback.whenConnected { Playback.toggle() }
    }

    private fun draw() {
        val tile = qsTile ?: return
        val playing = TileState.playing
        tile.state = if (playing) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.icon = Icon.createWithResource(this, if (playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
        val title = TileState.title
        if (Build.VERSION.SDK_INT >= 29) {
            tile.label = title ?: "Relay"
            tile.subtitle = if (title == null) "Play music" else if (playing) "Playing" else "Paused"
        } else {
            tile.label = title ?: "Relay"
        }
        tile.contentDescription = if (playing) "Pause ${title ?: "music"}" else "Play ${title ?: "music"}"
        tile.updateTile()
    }
}

@RequiresApi(24)
class NextTile : TileService() {
    override fun onStartListening() = draw()

    override fun onClick() {
        Playback.connect(applicationContext)
        Playback.whenConnected { Playback.next() }
    }

    private fun draw() {
        val tile = qsTile ?: return
        tile.state = if (TileState.title != null) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
        tile.icon = Icon.createWithResource(this, R.drawable.ic_widget_next)
        tile.label = "Next song"
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = TileState.artist?.takeIf { it.isNotBlank() } ?: "Relay"
        tile.updateTile()
    }
}
