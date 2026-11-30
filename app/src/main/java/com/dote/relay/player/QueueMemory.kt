package com.dote.relay.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import org.json.JSONArray
import org.json.JSONObject

/**
 * "Pick up where you left off": the queue, the song playing, where in it, and repeat and shuffle,
 * kept on the phone so they come back after Android closes Relay, the phone restarts, or Relay is
 * swiped away. The player service writes the queue; the app writes what only it knows (where the
 * list came from, Smart Shuffle's picks, the list in its own order).
 *
 * Songs are kept by media ID ("chat:message:file") with their title and artist, which is all a
 * queue entry needs: the link is rebuilt from the ID, as it is when the app hands a song over.
 */
object QueueMemory {
    private const val FILE = "relay.queue"

    class Saved(val items: List<MediaItem>, val index: Int, val positionMs: Long, val repeatMode: Int, val shuffle: Boolean)

    /** The app's side of a saved queue. */
    class Extras(
        val source: PlaySource?,
        val mode: ShuffleMode,
        val picks: Set<String>,
        val contextIds: List<String>,
        val queued: List<String>,
    )

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Saves the whole queue. An empty player is never saved, so stopping keeps the last queue. */
    fun saveQueue(context: Context, player: Player) {
        if (player.mediaItemCount == 0) return
        val items = JSONArray()
        for (i in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(i)
            items.put(
                JSONObject()
                    .put("id", item.mediaId)
                    .put("t", item.mediaMetadata.title?.toString().orEmpty())
                    .put("a", item.mediaMetadata.artist?.toString().orEmpty()),
            )
        }
        prefs(context).edit()
            .putString("items", items.toString())
            .putInt("index", player.currentMediaItemIndex)
            .putLong("position", player.currentPosition.coerceAtLeast(0))
            .putInt("repeat", player.repeatMode)
            .putBoolean("shuffle", player.shuffleModeEnabled)
            .apply()
    }

    /** Saves only the song and position, cheap enough to run every few seconds. */
    fun savePosition(context: Context, player: Player) {
        if (player.mediaItemCount == 0) return
        prefs(context).edit()
            .putInt("index", player.currentMediaItemIndex)
            .putLong("position", player.currentPosition.coerceAtLeast(0))
            .apply()
    }

    fun load(context: Context): Saved? {
        val p = prefs(context)
        val json = p.getString("items", null) ?: return null
        val items = runCatching {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { i ->
                val o = array.getJSONObject(i)
                val id = o.optString("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                mediaItem(id, o.optString("t"), o.optString("a"))
            }
        }.getOrNull().orEmpty()
        if (items.isEmpty()) return null
        return Saved(
            items,
            p.getInt("index", 0).coerceIn(0, items.lastIndex),
            p.getLong("position", 0L),
            p.getInt("repeat", Player.REPEAT_MODE_OFF),
            p.getBoolean("shuffle", false),
        )
    }

    fun saveExtras(context: Context, extras: Extras) {
        val source = extras.source
        prefs(context).edit()
            .putString("sourceKind", source?.kind)
            .putString("sourceName", source?.name)
            .putString("sourceList", source?.listId)
            .putString("mode", extras.mode.name)
            .putString("picks", JSONArray(extras.picks.toList()).toString())
            .putString("context", JSONArray(extras.contextIds).toString())
            .putString("queued", JSONArray(extras.queued).toString())
            .apply()
    }

    fun loadExtras(context: Context): Extras {
        val p = prefs(context)
        val kind = p.getString("sourceKind", null)
        val name = p.getString("sourceName", null)
        fun list(key: String) = runCatching {
            val a = JSONArray(p.getString(key, "[]"))
            (0 until a.length()).map(a::getString)
        }.getOrNull().orEmpty()
        return Extras(
            source = if (kind != null && name != null) PlaySource(kind, name, p.getString("sourceList", null)) else null,
            mode = runCatching { ShuffleMode.valueOf(p.getString("mode", null) ?: "") }.getOrNull() ?: ShuffleMode.Off,
            picks = list("picks").toSet(),
            contextIds = list("context"),
            queued = list("queued"),
        )
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }

    private fun mediaItem(id: String, title: String, artist: String): MediaItem {
        val fileId = id.substringAfterLast(':').toIntOrNull() ?: 0
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(telegramUri(fileId, id.substringBeforeLast(':')))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).build())
            .build()
    }
}
