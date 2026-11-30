package com.dote.relay.ui

import android.app.SearchManager
import android.content.Intent
import android.provider.MediaStore
import com.dote.relay.cinema.AppMode
import com.dote.relay.data.Library
import com.dote.relay.player.PlaySource
import com.dote.relay.player.Playback
import com.dote.relay.player.SmartShuffle
import com.dote.relay.player.VoiceSearch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Ways into Relay from outside the app: the shortcuts on a long press of its icon, and voice
 * requests such as "Hey Google, play Coldplay on Relay". MainActivity hands each intent here.
 */
object AppActions {
    const val LIKED = "com.dote.relay.action.LIKED"
    const val SMART_LIKED = "com.dote.relay.action.SMART_LIKED"
    const val DOWNLOADS = "com.dote.relay.action.DOWNLOADS"
    const val SEARCH = "com.dote.relay.action.SEARCH"
    const val STATS = "com.dote.relay.action.STATS"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _open = MutableStateFlow<Screen?>(null)
    /** A screen a shortcut asked for, opened by the music shell. */
    val open: StateFlow<Screen?> = _open.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    /** Something to tell the listener, such as a voice request that found nothing. */
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _showPlayer = MutableStateFlow(false)
    /** Something started playing from outside, so Now Playing opens. */
    val showPlayer: StateFlow<Boolean> = _showPlayer.asStateFlow()

    fun takeOpen(): Screen? = _open.value.also { _open.value = null }
    fun takeMessage(): String? = _message.value.also { _message.value = null }
    fun takeShowPlayer(): Boolean = _showPlayer.value.also { _showPlayer.value = false }

    /** Returns true when the intent was one of these. */
    fun receive(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        when (action) {
            LIKED -> show(Screen.Liked)
            DOWNLOADS -> show(Screen.Downloads)
            SEARCH -> show(Screen.Search)
            STATS -> show(Screen.Stats)
            SMART_LIKED -> {
                music()
                show(Screen.Liked)
                scope.launch {
                    val songs = runCatching { Library.liked() }.getOrDefault(emptyList())
                    if (songs.isEmpty()) _message.value = "Like some songs first, then Smart Shuffle can play them."
                    else {
                        Playback.smartShufflePlay(songs, PlaySource("Playlist", "Liked Songs", SmartShuffle.LIKED))
                        _showPlayer.value = true
                    }
                }
            }
            MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH -> {
                music()
                val query = intent.getStringExtra(SearchManager.QUERY)
                val extras = intent.extras
                _message.value = if (query.isNullOrBlank()) "Playing your music" else "Looking for \"$query\"…"
                scope.launch {
                    val found = VoiceSearch.find(query, extras)
                    if (found == null || found.songs.isEmpty()) {
                        _message.value = "Couldn't find \"${query.orEmpty()}\" in your chats"
                    } else {
                        Playback.play(found.songs, found.songs[found.start], found.source)
                        _message.value = null
                        _showPlayer.value = true
                    }
                }
            }
            else -> return false
        }
        return true
    }

    private fun show(screen: Screen) {
        music()
        _open.value = screen
    }

    /** These are all music actions, so Movies gives way to Music first. */
    private fun music() = AppMode.set(AppMode.Mode.Music)
}
