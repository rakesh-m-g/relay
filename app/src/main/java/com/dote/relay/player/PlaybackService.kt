package com.dote.relay.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Player
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.dote.relay.MainActivity
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps music playing in the background and owns the lock screen and notification controls. It is
 * a media library as well, so Android Auto can browse Relay's lists and the Google Assistant can
 * ask it to play something.
 */
@UnstableApi
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(TelegramDataSource.Factory()))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, player, Callback()).setSessionActivity(open).build()

        AudioFx.onTrimSilence = { on -> player.skipSilenceEnabled = on }
        AudioFx.attach(player.audioSessionId)
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) = AudioFx.attach(audioSessionId)
            override fun onEvents(player: Player, events: Player.Events) {
                // Keeps the home-screen widget and Quick Settings tiles showing what's playing.
                RelayWidget.update(this@PlaybackService, player)
                val meta = player.currentMediaItem?.mediaMetadata
                TileState.update(this@PlaybackService, meta?.title?.toString(), meta?.artist?.toString(), player.wantsToPlay())
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) applySpeed(player)
                if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) && !player.isPlaying) ListeningStats.paused(this@PlaybackService)
                rememberQueue(player, events)
            }
        })
        fades.post(fadeTick(player))
        // The output picked in Connect: the phone's speaker, earbuds, or whatever else is connected.
        stopRouting = AudioOutput.listen { device -> player.setPreferredAudioDevice(device) }
    }

    /** Each chat keeps its own speed: a podcast channel at 1.5×, music at normal speed. */
    private fun applySpeed(player: Player) {
        val speed = PlaybackPrefs.speedFor(this, PlaybackPrefs.chatOf(player.currentMediaItem?.mediaId))
        if (player.playbackParameters.speed != speed) player.setPlaybackSpeed(speed)
    }

    private var stopRouting: (() -> Unit)? = null

    private val fades = Handler(Looper.getMainLooper())

    /**
     * Fades the volume down over the last seconds of a song and back up at the start of the next,
     * when the listener has turned fades on. Checked ten times a second.
     */
    private fun fadeTick(player: ExoPlayer): Runnable = object : Runnable {
        override fun run() {
            val fadeMs = AudioFx.settings.value.fadeSeconds * 1000L
            val volume = if (fadeMs > 0 && player.isPlaying) {
                val length = player.duration
                val at = player.currentPosition
                var v = 1f
                if (length > 0 && player.hasNextMediaItem() && length - at < fadeMs) v = (length - at).toFloat() / fadeMs
                if (at < fadeMs && player.hasPreviousMediaItem()) v = minOf(v, at.toFloat() / fadeMs)
                v.coerceIn(0.05f, 1f)
            } else 1f
            // The sleep timer's fade-out scales whatever the song fades say.
            val target = volume * Playback.sleepLevel
            if (player.volume != target) player.volume = target
            if (player.isPlaying) {
                // Every five seconds of playing, note where the song has got to.
                if (++ticks % 50 == 0) QueueMemory.savePosition(this@PlaybackService, player)
                // Counted for the listening stats.
                player.currentMediaItem?.let { item ->
                    ListeningStats.heard(this@PlaybackService, item.mediaId, item.mediaMetadata.title?.toString().orEmpty(), item.mediaMetadata.artist?.toString().orEmpty(), 100)
                }
            }
            fades.postDelayed(this, 100)
        }
    }

    private var ticks = 0

    private val saveQueue = Runnable { session?.player?.let { QueueMemory.saveQueue(this, it) } }

    /**
     * Keeps the saved queue current. A changed queue is written half a second after the last
     * change, since Smart Shuffle and playlist starts change it several times in a row; pausing,
     * seeking and new songs only update the position.
     */
    private fun rememberQueue(player: Player, events: Player.Events) {
        if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
            fades.removeCallbacks(saveQueue)
            fades.postDelayed(saveQueue, 500)
        } else if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_POSITION_DISCONTINUITY)) {
            QueueMemory.savePosition(this, player)
        }
    }

    /** Runs [block] off the main thread's way and hands its answer to Media3 as a future. */
    private fun <T> later(block: suspend () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        scope.launch {
            runCatching { block() }.onSuccess { future.set(it) }.onFailure { future.setException(it) }
        }
        return future
    }

    private inner class Callback : MediaLibrarySession.Callback {
        /**
         * Android asks for this when the listener presses play on a headset or car after Relay was
         * closed, or on the "resume" media card after a restart: the saved queue, where it stopped.
         */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val saved = QueueMemory.load(this@PlaybackService)
                ?: return Futures.immediateFailedFuture(UnsupportedOperationException("Nothing to resume"))
            mediaSession.player.repeatMode = saved.repeatMode
            mediaSession.player.shuffleModeEnabled = saved.shuffle
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(saved.items, saved.index, saved.positionMs))
        }

        /** A session does not carry a URI across, so it is rebuilt from the media ID. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val items = mediaItems.map(::withUri).toMutableList()
            return Futures.immediateFuture(items)
        }

        /**
         * What to play when a controller replaces the queue. Two cases differ from the app's own
         * requests: a voice request ("play … on Relay") arrives as a search, and a song tapped in
         * Android Auto plays with the rest of the list it was tapped in.
         */
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val only = mediaItems.singleOrNull()
            val query = only?.requestMetadata?.searchQuery
            if (only != null && (query != null || only.mediaId.isEmpty())) {
                return later {
                    val found = VoiceSearch.find(query?.toString(), only.requestMetadata.extras)
                        ?: throw UnsupportedOperationException("Nothing found for \"$query\"")
                    MediaSession.MediaItemsWithStartPosition(found.songs.map(::songItem), found.start, 0L)
                }
            }
            if (only != null && controller.packageName != packageName) {
                CarLibrary.expand(only.mediaId)?.let { (songs, at) ->
                    return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(songs.map(::songItem), at, startPositionMs.coerceAtLeast(0L)))
                }
            }
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(mediaItems.map(::withUri), startIndex, startPositionMs))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(LibraryResult.ofItem(CarLibrary.root, params))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = later {
            LibraryResult.ofItemList(pageOf(CarLibrary.children(parentId), page, pageSize), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val item = CarLibrary.item(mediaId) ?: return Futures.immediateFuture(LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE))
            return Futures.immediateFuture(LibraryResult.ofItem(item, null))
        }

        private val searches = HashMap<String, List<MediaItem>>()

        /** Search from the car's screen or its voice button. */
        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = later {
            val found = VoiceSearch.find(query, null)?.songs.orEmpty().map(::songItem)
            searches[query] = found
            session.notifySearchResultChanged(browser, query, found.size, params)
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = later {
            val found = searches[query] ?: VoiceSearch.find(query, null)?.songs.orEmpty().map(::songItem)
            LibraryResult.ofItemList(pageOf(found, page, pageSize), params)
        }
    }

    private fun pageOf(items: List<MediaItem>, page: Int, size: Int): List<MediaItem> {
        if (size <= 0 || size == Int.MAX_VALUE) return items
        val from = (page.toLong() * size).coerceAtMost(items.size.toLong()).toInt()
        return items.subList(from, minOf(items.size, from + size))
    }

    private fun withUri(item: MediaItem): MediaItem {
        if (item.localConfiguration != null) return item
        // A song the car or another app knows only by ID.
        CarLibrary.song(item.mediaId)?.let { return songItem(it) }
        val fileId = item.mediaId.substringAfterLast(':').toIntOrNull() ?: 0
        return item.buildUpon().setUri(telegramUri(fileId, item.mediaId.substringBeforeLast(':'))).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    /**
     * The listener swiped Relay away from recent apps. Music that's playing carries on, like other
     * music apps, unless they asked for swiping to stop it. Anything paused or stopped is cleared,
     * which removes the notification, and the service stops. Without this, the app's own connection
     * to the player kept a paused notification on screen indefinitely.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        // Saved first, so the queue comes back next time even though it is cleared here.
        player?.let { QueueMemory.saveQueue(this, it) }
        ListeningStats.flush(this)
        val playing = player != null && player.playWhenReady && player.mediaItemCount > 0
        if (!playing || PlaybackPrefs.stopOnSwipe(this)) {
            player?.stop()
            player?.clearMediaItems()
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.player?.let { QueueMemory.saveQueue(this, it) }
        ListeningStats.flush(this)
        scope.cancel()
        fades.removeCallbacksAndMessages(null)
        stopRouting?.invoke()
        AudioFx.onTrimSilence = null
        AudioFx.release()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
