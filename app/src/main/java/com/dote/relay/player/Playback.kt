package com.dote.relay.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.dote.relay.data.History
import com.dote.relay.data.Library
import com.dote.relay.data.Likes
import com.dote.relay.data.Music
import com.dote.relay.data.Playlists
import com.dote.relay.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Where the playing list came from, shown as "Playing from <kind>" over its name. [listId] is set
 * for the user's own playlists (the playlist id) and Liked Songs ([SmartShuffle.LIKED]), the lists
 * Smart Shuffle works on.
 */
data class PlaySource(val kind: String, val name: String, val listId: String? = null)

/**
 * The listener wants music playing, even if nothing is heard right now (loading, or held for a
 * call). Play/pause buttons follow this, so pausing during a call keeps music paused after it.
 */
fun Player.wantsToPlay() = playWhenReady && playbackState != Player.STATE_ENDED && playbackState != Player.STATE_IDLE

data class PlayerUi(
    val source: PlaySource? = null,
    val songId: String? = null,
    val title: String = "",
    val artist: String = "",
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    /** What the play/pause button shows: see [wantsToPlay]. */
    val wantsPlay: Boolean = false,
    /** Paused by a phone call (or another app's short sound); music resumes when it ends unless paused. */
    val heldByCall: Boolean = false,
    /** Shuffle or Smart Shuffle is on. */
    val shuffle: Boolean = false,
    val shuffleMode: ShuffleMode = ShuffleMode.Off,
    /** The playing list can use Smart Shuffle: one of the user's playlists or Liked Songs, with enough songs. */
    val smartAvailable: Boolean = false,
    /** Song ids Smart Shuffle added to the queue as recommendations, shown with ✨. */
    val smartPicks: Set<String> = emptySet(),
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val upNext: List<Song> = emptyList(),
    val autoplay: Boolean = true,
    /** When the sleep timer pauses playback, in epoch milliseconds. */
    val sleepAt: Long? = null,
    /** The sleep timer pauses when the song playing now ends. */
    val sleepEndOfSong: Boolean = false,
    /** Playback speed, 1 being normal; remembered per chat. */
    val speed: Float = 1f,
    val error: String? = null,
)

/** The app's side of the player. Every call runs on the main thread. */
@OptIn(UnstableApi::class)
object Playback {
    private var controller: MediaController? = null
    private var pending: (() -> Unit)? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var appContext: Context? = null

    /** The song last written to History, so each song is counted once per play. */
    private var recorded: String? = null

    /** The song the queue was last extended after, so it is extended once. */
    private var extendedAfter: String? = null

    /** The list that was played, in its own order: what Smart Shuffle draws from and shuffle-off returns to. */
    private var context: List<Song> = emptyList()

    /** Songs the listener put in the queue themselves, kept when shuffle reorders the rest. */
    private val userQueued = LinkedHashSet<String>()

    /** The last length the player reported, with its song, for telling skips from full listens. */
    private var lastLength: Pair<String, Long>? = null

    /** Smart Shuffle working out an order; autoplay waits for it rather than adding songs of its own. */
    private var smartJob: Job? = null

    /** The listener's last choice was Smart Shuffle, so lists that allow it start that way. */
    private var wantSmart = false

    /** Like Spotify's autoplay: when the queue runs out, similar songs follow. */
    private val autoplay get() = _ui.value.autoplay

    fun toggleAutoplay() {
        _ui.value = _ui.value.copy(autoplay = !_ui.value.autoplay)
        refresh()
    }

    /** Adds related songs after the last one in the queue, searching for more by the same artist when few are known. */
    private fun extendQueue(c: MediaController, afterId: String) {
        if (extendedAfter == afterId) return
        extendedAfter = afterId
        val seed = Library.song(afterId) ?: return
        scope.launch {
            val queued = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }.toSet()
            var more = withContext(Dispatchers.Default) { Music.radio(seed, Library.all.value, queued) }
            if (more.size < 5) {
                Music.artistNames(seed).firstOrNull()?.let { name -> runCatching { Library.search(name) } }
                more = withContext(Dispatchers.Default) { Music.radio(seed, Library.all.value, queued) }
            }
            if (more.isNotEmpty() && controller === c && c.currentMediaItem?.mediaId == afterId) {
                c.addMediaItems(more.map(::mediaItem))
            }
        }
    }

    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui.asStateFlow()

    private var connecting = false

    fun connect(context: Context) {
        // The app and the widget both ask; one connection serves them all.
        if (controller != null || connecting) return
        connecting = true
        val app = context.applicationContext
        appContext = app
        wantSmart = PlaybackPrefs.smartShuffle(app)
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener({
            connecting = false
            val connected = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = connected
            connected.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = refresh()
                override fun onPlayerError(error: PlaybackException) {
                    val cause = error.cause?.message ?: error.message ?: "This song could not be played."
                    _ui.value = _ui.value.copy(error = cause)
                }
                override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) =
                    noteListen(oldPosition, newPosition, reason)
            })
            // Pick up where the listener left off, unless they already asked for something else.
            if (pending == null) restore(connected)
            refresh()
            pending?.invoke()
            pending = null
            waiting.forEach { it(connected) }
            waiting.clear()
        }, ContextCompat.getMainExecutor(app))
    }

    /**
     * Learns from how a song was left: played to its end, or after most of it, counts as heard;
     * a jump to another song in its first 30 seconds or first quarter counts as a skip. Smart
     * Shuffle uses these to place songs and to stop recommending songs that keep being skipped.
     */
    private fun noteListen(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
        val oldId = old.mediaItem?.mediaId ?: return
        val song = Library.song(oldId) ?: return
        when (reason) {
            Player.DISCONTINUITY_REASON_AUTO_TRANSITION -> ListeningSignals.finished(song)
            Player.DISCONTINUITY_REASON_SEEK -> {
                // A seek inside the same song is not leaving it.
                if (new.mediaItem?.mediaId == oldId && new.mediaItemIndex == old.mediaItemIndex) return
                val length = lastLength?.takeIf { it.first == oldId }?.second ?: 0L
                ListeningSignals.leftAt(song, old.positionMs, length)
            }
        }
    }

    /**
     * After Relay was closed: the saved queue goes back in the player, paused at the same second,
     * with where it came from, its shuffle mode and Smart Shuffle's picks. If the player service
     * survived (or a headset already resumed it), only the app's side is put back.
     */
    private fun restore(c: MediaController) {
        val app = appContext ?: return
        val playerEmpty = c.mediaItemCount == 0
        if (!playerEmpty && _ui.value.source != null) return
        if (playerEmpty) {
            val saved = QueueMemory.load(app) ?: return
            // The restored song isn't a new play, so it isn't counted again.
            recorded = saved.items[saved.index].mediaId
            c.setMediaItems(saved.items, saved.index, saved.positionMs)
            c.repeatMode = saved.repeatMode
            c.shuffleModeEnabled = saved.shuffle
            c.prepare()
        }
        val extras = QueueMemory.loadExtras(app)
        val mode = if (extras.mode == ShuffleMode.Smart && c.shuffleModeEnabled) ShuffleMode.Shuffle else extras.mode
        _ui.value = _ui.value.copy(source = extras.source, shuffleMode = mode, smartPicks = extras.picks)
        userQueued.clear()
        userQueued.addAll(extras.queued)
        // The songs are found again as the library loads; until then the list waits here.
        pendingContext = extras.contextIds.takeIf { it.isNotEmpty() }
        resolveContext()
        if (pendingContext != null) {
            scope.launch {
                Library.all.first {
                    resolveContext()
                    refresh()
                    pendingContext == null
                }
            }
        }
    }

    /** Song ids of a restored list, kept until the library knows the songs. */
    private var pendingContext: List<String>? = null

    private fun resolveContext() {
        val ids = pendingContext ?: return
        val songs = ids.mapNotNull(Library::song)
        if (songs.size == ids.size || (songs.isNotEmpty() && !Library.indexing.value)) {
            context = songs
            pendingContext = null
        }
    }

    /** What was last written for the app's side of the queue, so it is written only when it changes. */
    private var savedExtras: Any? = null

    private fun saveExtras() {
        val app = appContext ?: return
        // A restored list still loading would be saved as empty.
        if (pendingContext != null) return
        val ui = _ui.value
        val key = listOf(ui.source, ui.shuffleMode, ui.smartPicks, System.identityHashCode(context), context.size, userQueued.toList())
        if (key == savedExtras) return
        savedExtras = key
        QueueMemory.saveExtras(app, QueueMemory.Extras(ui.source, ui.shuffleMode, ui.smartPicks, context.map { it.id }, userQueued.toList()))
    }

    private fun refresh() {
        val c = controller ?: return
        resolveContext()
        val item = c.currentMediaItem
        val id = item?.mediaId
        if (id != null && id != recorded) {
            recorded = id
            userQueued.remove(id)
            Library.song(id)?.let(History::record)
        }
        if (id != null && c.duration != C.TIME_UNSET && c.duration > 0) lastLength = id to c.duration
        if (id != null && autoplay && smartJob?.isActive != true && c.nextMediaItemIndex == C.INDEX_UNSET && c.repeatMode == Player.REPEAT_MODE_OFF) {
            extendQueue(c, id)
        }
        val upNext = ArrayList<Song>()
        var index = c.nextMediaItemIndex
        val seen = HashSet<Int>()
        while (index != C.INDEX_UNSET && upNext.size < 5 && seen.add(index)) {
            Library.song(c.getMediaItemAt(index).mediaId)?.let(upNext::add)
            index = c.currentTimeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
        }
        // Smart Shuffle keeps the player's own shuffle off and plays the queue in the order it built.
        val mode = when {
            _ui.value.shuffleMode == ShuffleMode.Smart && !c.shuffleModeEnabled -> ShuffleMode.Smart
            c.shuffleModeEnabled -> ShuffleMode.Shuffle
            else -> ShuffleMode.Off
        }
        _ui.value = _ui.value.copy(
            songId = item?.mediaId,
            title = item?.mediaMetadata?.title?.toString().orEmpty(),
            artist = item?.mediaMetadata?.artist?.toString().orEmpty(),
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            wantsPlay = c.wantsToPlay(),
            heldByCall = c.wantsToPlay() && c.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS,
            shuffle = mode != ShuffleMode.Off,
            shuffleMode = mode,
            smartAvailable = SmartShuffle.eligible(_ui.value.source?.listId, context.size),
            repeatMode = c.repeatMode,
            upNext = upNext,
            speed = c.playbackParameters.speed,
        )
        saveExtras()
    }

    private fun mediaItem(song: Song): MediaItem = songItem(song)

    /**
     * Playback speed for the song playing and every other song from its chat, so a podcast
     * channel keeps its speed while music stays normal. The player service applies it as songs change.
     */
    fun setSpeed(speed: Float) {
        val c = controller ?: return
        val chat = PlaybackPrefs.chatOf(c.currentMediaItem?.mediaId)
        appContext?.let { app -> if (chat != null) PlaybackPrefs.setSpeed(app, chat, speed) }
        c.setPlaybackSpeed(speed)
    }

    fun play(songs: List<Song>, start: Song? = songs.firstOrNull(), from: PlaySource? = null) {
        if (songs.isEmpty()) return
        val c = controller
        if (c == null) {
            pending = { play(songs, start, from) }
            return
        }
        smartJob?.cancel()
        pendingContext = null
        context = songs
        userQueued.clear()
        _ui.value = _ui.value.copy(error = null, source = from, smartPicks = emptySet())
        val listId = from?.listId
        if (wantSmart && listId != null && SmartShuffle.eligible(listId, songs.size)) {
            startSmart(c, songs, start, listId)
            return
        }
        if (wantSmart || _ui.value.shuffleMode == ShuffleMode.Smart) {
            // Smart Shuffle isn't offered here (not a playlist, or too short): plain shuffle instead.
            c.shuffleModeEnabled = true
            _ui.value = _ui.value.copy(shuffleMode = ShuffleMode.Shuffle)
        }
        val index = songs.indexOf(start).coerceAtLeast(0)
        c.setMediaItems(songs.map(::mediaItem), index, 0L)
        c.prepare()
        c.play()
    }

    /**
     * Starts [songs] in Smart Shuffle. The first song plays straight away; the rest of the order,
     * with its recommendations, follows a moment later once it is worked out.
     */
    private fun startSmart(c: MediaController, songs: List<Song>, start: Song?, listId: String) {
        c.shuffleModeEnabled = false
        _ui.value = _ui.value.copy(shuffleMode = ShuffleMode.Smart, smartPicks = emptySet())
        val first = start ?: SmartShuffle.order(songs).first()
        c.setMediaItems(listOf(mediaItem(first)), 0, 0L)
        c.prepare()
        c.play()
        smartJob = scope.launch {
            val result = withContext(Dispatchers.Default) { SmartShuffle.build(listId, songs, Library.all.value, first) }
            if (controller !== c || _ui.value.shuffleMode != ShuffleMode.Smart) return@launch
            val i = c.currentMediaItemIndex.coerceAtLeast(0)
            if (i + 1 < c.mediaItemCount) c.removeMediaItems(i + 1, c.mediaItemCount)
            c.addMediaItems(result.order.drop(1).map(::mediaItem))
            _ui.value = _ui.value.copy(smartPicks = result.picks)
            refresh()
        }
    }

    /** Puts [song] straight after the one playing, or starts it when nothing is. */
    fun playNext(song: Song) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(listOf(song))
        userQueued.add(song.id)
        c.addMediaItem(c.currentMediaItemIndex + 1, mediaItem(song))
    }

    fun addToQueue(song: Song) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(listOf(song))
        userQueued.add(song.id)
        c.addMediaItem(mediaItem(song))
    }

    private var sleepJob: Job? = null

    /**
     * Sleep timer "End of this song": the song fades over its last seconds and the music pauses
     * as it ends, before the next one is heard. Skipping to another song moves the stop to the
     * end of that one, as in Spotify.
     */
    fun sleepAtEndOfSong() {
        sleepJob?.cancel()
        val token = ++sleepToken
        _ui.value = _ui.value.copy(sleepAt = null, sleepEndOfSong = true)
        sleepJob = scope.launch {
            val fadeMs = 10_000L
            var lastId: String? = null
            var lastIndex = -1
            var lastLeft = Long.MAX_VALUE
            try {
                while (true) {
                    val c = controller ?: break
                    val id = c.currentMediaItem?.mediaId
                    val index = c.currentMediaItemIndex
                    val length = c.duration.takeIf { it != C.TIME_UNSET && it > 0 }
                    val position = c.currentPosition
                    val ended = c.playbackState == Player.STATE_ENDED
                    // The song before reached its end and the next one (or the same, on repeat one) began.
                    val movedOn = lastId != null && (id != lastId || index != lastIndex || position < lastLeft - 5_000)
                    if (ended || (movedOn && lastLeft < 2_000)) {
                        c.pause()
                        if (!ended && id != null) c.seekTo(index, 0L)
                        break
                    }
                    val left = if (length != null) (length - position).coerceAtLeast(0) else Long.MAX_VALUE
                    sleepLevel = if (left < fadeMs) (left.toFloat() / fadeMs).coerceIn(0.02f, 1f) else 1f
                    lastId = id
                    lastIndex = index
                    lastLeft = left
                    delay(200)
                }
            } finally {
                // Only if no newer timer has been set since.
                if (token == sleepToken) {
                    sleepLevel = 1f
                    _ui.value = _ui.value.copy(sleepEndOfSong = false)
                }
            }
        }
    }

    /** Goes up with every new sleep timer, so an old one finishing doesn't undo the new one. */
    private var sleepToken = 0

    /** Pauses after [minutes]; 0 cancels. */
    fun sleepIn(minutes: Int) {
        sleepJob?.cancel()
        ++sleepToken
        val until = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else null
        _ui.value = _ui.value.copy(sleepAt = until, sleepEndOfSong = false)
        if (until == null) return
        sleepJob = scope.launch {
            // The last half minute fades out slowly, so sleep isn't broken by music cutting off.
            val total = minutes * 60_000L
            val fade = minOf(30_000L, total / 2)
            try {
                delay(total - fade)
                val steps = 60
                for (i in 1..steps) {
                    sleepLevel = 1f - i.toFloat() / steps
                    delay(fade / steps)
                }
                controller?.pause()
            } finally {
                sleepLevel = 1f
            }
            _ui.value = _ui.value.copy(sleepAt = null)
        }
    }

    /** How loud the sleep timer lets the music be, from 1 down to 0 as it fades out. Read by the player service. */
    @Volatile var sleepLevel = 1f
        private set

    private val waiting = ArrayList<(MediaController) -> Unit>()

    /** Runs [block] with the player once connected, at once if it already is. Used by the home-screen widget. */
    fun whenConnected(block: (MediaController) -> Unit) {
        controller?.let(block) ?: waiting.add(block)
    }

    /**
     * The shuffle button on a list. Keeps Smart Shuffle if that is the listener's choice and the
     * list allows it; otherwise plain shuffle from a random song.
     */
    fun shufflePlay(songs: List<Song>, from: PlaySource? = null) {
        if (wantSmart && SmartShuffle.eligible(from?.listId, songs.size)) return play(songs, null, from)
        // Plain shuffle here; a Smart Shuffle choice still applies to the next playlist that allows it.
        _ui.value = _ui.value.copy(shuffleMode = ShuffleMode.Shuffle)
        controller?.shuffleModeEnabled = true
        play(songs, songs.randomOrNull(), from)
    }

    /** The Smart Shuffle button on a playlist: plays it in Smart Shuffle from a well-picked song. */
    fun smartShufflePlay(songs: List<Song>, from: PlaySource) {
        wantSmart = true
        saveSmart()
        play(songs, null, from)
    }

    /** What plays after the current song, in play order, with each song's place in the queue. */
    fun upcoming(limit: Int = 100): List<Pair<Int, Song>> {
        val c = controller ?: return emptyList()
        val out = ArrayList<Pair<Int, Song>>()
        val seen = HashSet<Int>()
        var index = c.nextMediaItemIndex
        while (index != C.INDEX_UNSET && out.size < limit && seen.add(index)) {
            Library.song(c.getMediaItemAt(index).mediaId)?.let { out.add(index to it) }
            index = c.currentTimeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
        }
        return out
    }

    /** The song playing and everything after it, in play order: what a TV gets when the queue is cast. */
    fun queueFromHere(limit: Int = 200): List<Song> =
        listOfNotNull(_ui.value.songId?.let(Library::song)) + upcoming(limit).map { it.second }

    /** The music went to a TV, so the phone stops playing it. */
    fun pauseForCast() {
        controller?.pause()
    }

    fun removeFromQueue(index: Int) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount && index != c.currentMediaItemIndex) c.removeMediaItem(index)
    }

    fun jumpToIndex(index: Int) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount) {
            c.seekTo(index, 0L)
            c.play()
        }
    }

    /**
     * Play/pause. Goes by what the listener asked for rather than what is heard, so pause works
     * while a song loads or a call holds the music, and a song paused during a call stays paused.
     */
    fun toggle() {
        val c = controller ?: return
        if (c.wantsToPlay()) c.pause()
        else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0)
            c.play()
        }
    }

    fun next() {
        controller?.seekToNext()
    }

    fun previous() {
        controller?.seekToPrevious()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
    }

    fun jumpTo(song: Song) {
        val c = controller ?: return
        for (i in 0 until c.mediaItemCount) {
            if (c.getMediaItemAt(i).mediaId == song.id) {
                c.seekTo(i, 0L)
                c.play()
                return
            }
        }
    }

    /**
     * The player's shuffle button, as in Spotify: off, then shuffle, then Smart Shuffle (only on
     * your playlists and Liked Songs with enough songs), then off again.
     */
    fun toggleShuffle() {
        val c = controller ?: return
        val next = when (_ui.value.shuffleMode) {
            ShuffleMode.Off -> ShuffleMode.Shuffle
            ShuffleMode.Shuffle -> if (_ui.value.smartAvailable) ShuffleMode.Smart else ShuffleMode.Off
            ShuffleMode.Smart -> ShuffleMode.Off
        }
        val was = _ui.value.shuffleMode
        wantSmart = next == ShuffleMode.Smart
        saveSmart()
        when (next) {
            ShuffleMode.Shuffle -> {
                _ui.value = _ui.value.copy(shuffleMode = ShuffleMode.Shuffle)
                c.shuffleModeEnabled = true
            }
            ShuffleMode.Smart -> {
                c.shuffleModeEnabled = false
                _ui.value = _ui.value.copy(shuffleMode = ShuffleMode.Smart)
                reorderSmart(c)
            }
            ShuffleMode.Off -> {
                smartJob?.cancel()
                c.shuffleModeEnabled = false
                _ui.value = _ui.value.copy(shuffleMode = ShuffleMode.Off)
                if (was == ShuffleMode.Smart) restoreOrder(c)
            }
        }
        refresh()
    }

    /** Turning Smart Shuffle on mid-song: the song carries on, and everything after it is re-picked. */
    private fun reorderSmart(c: MediaController) {
        val listId = _ui.value.source?.listId ?: return
        val current = c.currentMediaItem?.mediaId?.let(Library::song) ?: return
        val songs = context
        smartJob?.cancel()
        smartJob = scope.launch {
            val result = withContext(Dispatchers.Default) { SmartShuffle.build(listId, songs, Library.all.value, current) }
            if (controller !== c || _ui.value.shuffleMode != ShuffleMode.Smart || c.currentMediaItem?.mediaId != current.id) return@launch
            val queued = queuedAfterCurrent(c)
            replaceAfterCurrent(c, queued + result.order.drop(1))
            _ui.value = _ui.value.copy(smartPicks = result.picks)
            refresh()
        }
    }

    /** Turning shuffle off after Smart Shuffle: recommendations leave and the list plays in its own order from here. */
    private fun restoreOrder(c: MediaController) {
        val songs = context
        val current = c.currentMediaItem?.mediaId?.let(Library::song)
        if (songs.isEmpty() || current == null) {
            _ui.value = _ui.value.copy(smartPicks = emptySet())
            return
        }
        val queued = queuedAfterCurrent(c)
        val at = songs.indexOf(current)
        val before = if (at >= 0) songs.take(at) else emptyList()
        val after = if (at >= 0) songs.drop(at + 1) else songs
        val i = c.currentMediaItemIndex
        if (i > 0) c.removeMediaItems(0, i)
        replaceAfterCurrent(c, queued + after)
        if (before.isNotEmpty()) c.addMediaItems(0, before.map(::mediaItem))
        _ui.value = _ui.value.copy(smartPicks = emptySet())
    }

    /** Songs the listener queued themselves that haven't played yet, in queue order. */
    private fun queuedAfterCurrent(c: MediaController): List<Song> =
        (c.currentMediaItemIndex + 1 until c.mediaItemCount)
            .map { c.getMediaItemAt(it).mediaId }
            .filter { it in userQueued }
            .distinct()
            .mapNotNull(Library::song)

    private fun replaceAfterCurrent(c: MediaController, songs: List<Song>) {
        val i = c.currentMediaItemIndex
        if (i + 1 < c.mediaItemCount) c.removeMediaItems(i + 1, c.mediaItemCount)
        if (songs.isNotEmpty()) c.addMediaItems(songs.map(::mediaItem))
    }

    /** The recommendations Smart Shuffle has queued from the playing song on, in play order. */
    fun smartRecommendations(): List<Song> {
        val c = controller ?: return emptyList()
        val picks = _ui.value.smartPicks
        if (picks.isEmpty()) return emptyList()
        return (c.currentMediaItemIndex.coerceAtLeast(0) until c.mediaItemCount)
            .map { c.getMediaItemAt(it).mediaId }
            .filter { it in picks }
            .distinct()
            .mapNotNull(Library::song)
    }

    /** Smart Shuffle is playing [listId] right now. */
    fun smartOn(ui: PlayerUi, listId: String) = ui.shuffleMode == ShuffleMode.Smart && ui.source?.listId == listId

    /**
     * Swaps the recommendations still to come for new ones, keeping the playlist's own songs where
     * they are. Like Spotify's Refresh in Smart Shuffle.
     */
    fun refreshSmart() {
        val c = controller ?: return
        val listId = _ui.value.source?.listId ?: return
        if (_ui.value.shuffleMode != ShuffleMode.Smart) return
        val old = _ui.value.smartPicks
        val songs = context
        val slots = (c.currentMediaItemIndex + 1 until c.mediaItemCount).filter { c.getMediaItemAt(it).mediaId in old }
        if (slots.isEmpty()) return reorderSmart(c)
        smartJob?.cancel()
        smartJob = scope.launch {
            val fresh = withContext(Dispatchers.Default) {
                SmartShuffle.recommendations(listId, songs, Library.all.value, slots.size * 2)
                    .filter { it.id !in old }
                    .take(slots.size)
            }
            if (controller !== c || _ui.value.shuffleMode != ShuffleMode.Smart) return@launch
            // From the end, so removing a slot doesn't move the ones still to fill.
            val stillThere = slots.filter { it < c.mediaItemCount && c.getMediaItemAt(it).mediaId in old }
            val replaced = stillThere.map { c.getMediaItemAt(it).mediaId }.toSet()
            for ((n, index) in stillThere.withIndex().reversed()) {
                val song = fresh.getOrNull(n)
                if (song != null) c.replaceMediaItem(index, mediaItem(song)) else c.removeMediaItem(index)
            }
            _ui.value = _ui.value.copy(smartPicks = (old - replaced) + fresh.map { it.id })
            refresh()
        }
    }

    /**
     * Keeps a recommendation: it joins the playlist (or Liked Songs) and stops being marked as one.
     * Returns the list's name for the confirmation, or null when there's no list to add to.
     */
    fun keepRecommendation(song: Song): String? {
        val source = _ui.value.source ?: return null
        val listId = source.listId ?: return null
        if (listId == SmartShuffle.LIKED) {
            if (!Likes.isLiked(Likes.ids.value, song)) Likes.toggle(song)
        } else {
            Playlists.add(listId, listOf(song))
        }
        if (song !in context) context = context + song
        _ui.value = _ui.value.copy(smartPicks = _ui.value.smartPicks - song.id)
        return source.name
    }

    /** "Don't recommend in this playlist": the song leaves the queue and won't be suggested for this list again. */
    fun hideRecommendation(song: Song) {
        val c = controller ?: return
        val listId = _ui.value.source?.listId ?: return
        ListeningSignals.hide(listId, song)
        _ui.value = _ui.value.copy(smartPicks = _ui.value.smartPicks - song.id)
        for (i in c.mediaItemCount - 1 downTo 0) {
            if (c.getMediaItemAt(i).mediaId == song.id && c.mediaItemCount > 1) c.removeMediaItem(i)
        }
        refresh()
    }

    private fun saveSmart() {
        appContext?.let { PlaybackPrefs.setSmartShuffle(it, wantSmart) }
    }

    /** Off, then all, then one. */
    fun cycleRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    fun clearError() {
        _ui.value = _ui.value.copy(error = null)
    }

    /** Current position and length in milliseconds. */
    fun progress(): Pair<Long, Long> {
        val c = controller ?: return 0L to 0L
        val length = c.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        return c.currentPosition to length
    }

    fun stopForSignOut() {
        controller?.run {
            stop()
            clearMediaItems()
        }
        pendingContext = null
        context = emptyList()
        userQueued.clear()
        savedExtras = null
        _ui.value = _ui.value.copy(source = null, smartPicks = emptySet())
        appContext?.let(QueueMemory::clear)
    }

    /** The music queue set aside while Movies is open: song ids, the song that was playing, and where in it. */
    private var parked: Triple<List<String>, Int, Long>? = null

    /**
     * Movies opens like a separate app: music stops completely, its notification goes, and nothing
     * can play over a film. The queue and position are kept for when the listener comes back.
     */
    fun parkForMovies() {
        val c = controller ?: return
        if (c.mediaItemCount > 0) {
            parked = Triple((0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }, c.currentMediaItemIndex, c.currentPosition)
        }
        sleepIn(0)
        c.stop()
        c.clearMediaItems()
    }

    /** Back in Music: the queue returns where it was, paused, so nothing starts playing by surprise. */
    fun unparkAfterMovies() {
        val (ids, index, position) = parked ?: return
        parked = null
        val c = controller ?: return
        val songs = ids.mapNotNull(Library::song)
        if (songs.isEmpty()) return
        c.setMediaItems(songs.map(::mediaItem), index.coerceIn(0, songs.lastIndex), position)
        c.prepare()
    }
}
