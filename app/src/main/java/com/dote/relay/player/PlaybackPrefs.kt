package com.dote.relay.player

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Playback choices read by the player service as well as the settings screen. */
object PlaybackPrefs {
    private const val FILE = "relay.playback"
    private const val STOP_ON_SWIPE = "stopOnSwipe"

    private val _stopOnSwipeFlow = MutableStateFlow(false)
    /** When on, swiping Relay away from recent apps stops music even while it plays. */
    val stopOnSwipeFlow: StateFlow<Boolean> = _stopOnSwipeFlow.asStateFlow()

    fun init(context: Context) {
        _stopOnSwipeFlow.value = stopOnSwipe(context)
    }

    /** Read fresh from storage, since the service may start before the app's screens. */
    fun stopOnSwipe(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(STOP_ON_SWIPE, false)

    fun setStopOnSwipe(context: Context, on: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(STOP_ON_SWIPE, on).apply()
        _stopOnSwipeFlow.value = on
    }

    private const val SMART_SHUFFLE = "smartShuffle"

    /** The listener last chose Smart Shuffle, so their playlists keep starting in it. */
    fun smartShuffle(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(SMART_SHUFFLE, false)

    fun setSmartShuffle(context: Context, on: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(SMART_SHUFFLE, on).apply()
    }

    /**
     * Playback speed, remembered per chat: a podcast or audiobook channel keeps its 1.5× while
     * music chats stay at normal speed. Read by the player service each time a song starts.
     */
    fun speedFor(context: Context, chatId: Long?): Float =
        if (chatId == null) 1f else context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getFloat("speed.$chatId", 1f)

    fun setSpeed(context: Context, chatId: Long, speed: Float) {
        val edit = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        if (speed == 1f) edit.remove("speed.$chatId") else edit.putFloat("speed.$chatId", speed)
        edit.apply()
    }

    /** The chat a song's media ID ("chat:message:file") belongs to. */
    fun chatOf(mediaId: String?): Long? = mediaId?.substringBefore(':')?.toLongOrNull()
}
