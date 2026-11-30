package com.dote.relay.player

import com.dote.relay.data.History
import com.dote.relay.data.Library
import com.dote.relay.data.Music
import com.dote.relay.data.Platform
import com.dote.relay.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The same values as media3's Player.REPEAT_MODE_*, so both apps read the same. */
object RepeatMode {
    const val OFF = 0
    const val ONE = 1
    const val ALL = 2
}

/** Where the playing list came from, shown as "Playing from <kind>" over its name. */
data class PlaySource(val kind: String, val name: String)

data class PlayerUi(
    val source: PlaySource? = null,
    val songId: String? = null,
    val title: String = "",
    val artist: String = "",
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val shuffle: Boolean = false,
    val repeatMode: Int = RepeatMode.OFF,
    val upNext: List<Song> = emptyList(),
    val autoplay: Boolean = true,
    /** When the sleep timer pauses playback, in epoch milliseconds. */
    val sleepAt: Long? = null,
    val error: String? = null,
    val volume: Float = 0.8f,
    /** Changes whenever the queue does, so the queue panel knows to read it again. */
    val queueVersion: Int = 0,
)

/**
 * The desktop player, with the same calls as the Android app's Playback. The queue lives here;
 * each song is played by its own [AudioEngine]. Every call runs on the UI thread.
 */
object Playback {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val prefs by lazy { Platform.store("relay.player") }

    /** Songs in the order they were queued. */
    private val queue = ArrayList<Song>()
    /** Indexes into [queue], in the order they play (shuffled or not). */
    private val order = ArrayList<Int>()
    private var at = -1
    private var engine: AudioEngine? = null

    private var recorded: AudioEngine? = null
    private var extendedAfter: String? = null

    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui.asStateFlow()

    private val current: Song? get() = order.getOrNull(at)?.let(queue::getOrNull)

    fun init() {
        _ui.value = _ui.value.copy(volume = prefs.getInt("volume", 80) / 100f)
    }

    private val events = object : AudioEngine.Events {
        override fun ready(engine: AudioEngine) = onMain(engine) { refresh() }
        override fun ended(engine: AudioEngine) = onMain(engine) { finished() }
        override fun failed(engine: AudioEngine, message: String) = onMain(engine) {
            _ui.value = _ui.value.copy(error = message)
            this@Playback.engine = null
            refresh()
        }
    }

    /** Runs [block] on the UI thread if [engine] is still the one playing. */
    private fun onMain(engine: AudioEngine, block: () -> Unit) {
        scope.launch { if (this@Playback.engine === engine) block() }
    }

    private fun startCurrent(positionMs: Long = 0L, paused: Boolean = false) {
        engine?.stop()
        val song = current ?: run { engine = null; refresh(); return }
        val e = AudioEngine(song, positionMs, _ui.value.volume, events)
        engine = e
        if (paused) e.pause(true)
        e.start()
        if (recorded?.song != song) History.record(song)
        recorded = e
        refresh()
    }

    private fun finished() {
        if (_ui.value.repeatMode == RepeatMode.ONE) return startCurrent()
        if (at < order.lastIndex) {
            at++
            return startCurrent()
        }
        if (_ui.value.repeatMode == RepeatMode.ALL && order.isNotEmpty()) {
            at = 0
            return startCurrent()
        }
        // The end of the queue: stay on the last song, stopped, ready to play again.
        engine = null
        refresh()
    }

    /** Like the phone's autoplay: when the queue runs out, related songs follow. */
    private fun extendQueue(afterId: String) {
        if (extendedAfter == afterId) return
        extendedAfter = afterId
        val seed = Library.song(afterId) ?: current ?: return
        scope.launch {
            val queued = queue.map { it.id }.toSet()
            var more = withContext(Dispatchers.Default) { Music.radio(seed, Library.all.value, queued) }
            if (more.size < 5) {
                Music.artistNames(seed).firstOrNull()?.let { name -> runCatching { Library.search(name) } }
                more = withContext(Dispatchers.Default) { Music.radio(seed, Library.all.value, queued) }
            }
            if (more.isNotEmpty() && current?.id == afterId) {
                more.forEach { append(it) }
                refresh()
            }
        }
    }

    private fun refresh() {
        val song = current
        val e = engine
        if (song != null && _ui.value.autoplay && at == order.lastIndex && _ui.value.repeatMode == RepeatMode.OFF) {
            extendQueue(song.id)
        }
        _ui.value = _ui.value.copy(
            songId = song?.id,
            title = song?.title.orEmpty(),
            artist = song?.artist.orEmpty(),
            isPlaying = e != null && !e.isPaused,
            isBuffering = e != null && !e.isPaused && e.buffering,
            upNext = upcoming(5).map { it.second },
            queueVersion = _ui.value.queueVersion + 1,
        )
    }

    /** Called about four times a second by the UI, so buffering shows and hides promptly. */
    fun tick() {
        val e = engine ?: return
        val buffering = !e.isPaused && e.buffering
        if (buffering != _ui.value.isBuffering) _ui.value = _ui.value.copy(isBuffering = buffering)
    }

    fun toggleAutoplay() {
        _ui.value = _ui.value.copy(autoplay = !_ui.value.autoplay)
        refresh()
    }

    fun play(songs: List<Song>, start: Song? = songs.firstOrNull(), from: PlaySource? = null) {
        if (songs.isEmpty()) return
        _ui.value = _ui.value.copy(error = null, source = from)
        queue.clear()
        queue.addAll(songs)
        val first = songs.indexOf(start).coerceAtLeast(0)
        order.clear()
        if (_ui.value.shuffle) {
            order.add(first)
            order.addAll(songs.indices.filter { it != first }.shuffled())
            at = 0
        } else {
            order.addAll(songs.indices)
            at = first
        }
        extendedAfter = null
        startCurrent()
    }

    private fun append(song: Song) {
        queue.add(song)
        order.add(queue.lastIndex)
    }

    /** Puts [song] straight after the one playing, or starts it when nothing is. */
    fun playNext(song: Song) {
        if (queue.isEmpty()) return play(listOf(song))
        queue.add(song)
        order.add(at + 1, queue.lastIndex)
        refresh()
    }

    fun addToQueue(song: Song) {
        if (queue.isEmpty()) return play(listOf(song))
        append(song)
        refresh()
    }

    private var sleepJob: Job? = null

    /** Pauses after [minutes]; 0 cancels. */
    fun sleepIn(minutes: Int) {
        sleepJob?.cancel()
        val until = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else null
        _ui.value = _ui.value.copy(sleepAt = until)
        if (until == null) return
        sleepJob = scope.launch {
            delay(minutes * 60_000L)
            engine?.pause(true)
            _ui.value = _ui.value.copy(sleepAt = null)
            refresh()
        }
    }

    fun shufflePlay(songs: List<Song>, from: PlaySource? = null) {
        _ui.value = _ui.value.copy(shuffle = true)
        play(songs, songs.randomOrNull(), from)
    }

    /** What plays after the current song, in play order, with each song's place in the queue. */
    fun upcoming(limit: Int = 100): List<Pair<Int, Song>> =
        order.drop(at + 1).take(limit).mapNotNull { i -> queue.getOrNull(i)?.let { i to it } }

    fun removeFromQueue(index: Int) {
        val place = order.indexOf(index)
        if (place < 0 || place == at) return
        order.removeAt(place)
        if (place < at) at--
        refresh()
    }

    fun jumpToIndex(index: Int) {
        val place = order.indexOf(index)
        if (place < 0) return
        at = place
        startCurrent()
    }

    fun toggle() {
        val e = engine
        when {
            e != null -> e.pause(!e.isPaused)
            current != null -> startCurrent()
        }
        refresh()
    }

    fun next() {
        if (order.isEmpty()) return
        at = if (at < order.lastIndex) at + 1 else if (_ui.value.repeatMode == RepeatMode.ALL) 0 else return
        startCurrent()
    }

    /** Back to the start of the song, or to the one before when it has only just begun. */
    fun previous() {
        if (order.isEmpty()) return
        if (progress().first > 3_000 || (at == 0 && _ui.value.repeatMode != RepeatMode.ALL)) return seekTo(0)
        at = if (at > 0) at - 1 else order.lastIndex
        startCurrent()
    }

    fun seekTo(positionMs: Long) {
        val e = engine
        if (e != null) e.seek(positionMs) else if (current != null) startCurrent(positionMs)
        refresh()
    }

    fun jumpTo(song: Song) {
        val place = order.indexOfFirst { queue[it].id == song.id }
        if (place < 0) return
        at = place
        startCurrent()
    }

    fun toggleShuffle() {
        val on = !_ui.value.shuffle
        _ui.value = _ui.value.copy(shuffle = on)
        val playing = order.getOrNull(at)
        if (playing != null) {
            order.clear()
            if (on) {
                order.add(playing)
                order.addAll(queue.indices.filter { it != playing }.shuffled())
                at = 0
            } else {
                order.addAll(queue.indices)
                at = playing
            }
        }
        refresh()
    }

    /** Off, then all, then one. */
    fun cycleRepeat() {
        _ui.value = _ui.value.copy(
            repeatMode = when (_ui.value.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                else -> RepeatMode.OFF
            },
        )
        refresh()
    }

    fun setVolume(value: Float) {
        val v = value.coerceIn(0f, 1f)
        engine?.volume = v
        _ui.value = _ui.value.copy(volume = v)
        prefs.edit().putInt("volume", (v * 100).toInt()).apply()
    }

    fun clearError() {
        _ui.value = _ui.value.copy(error = null)
    }

    /** Current position and length in milliseconds. */
    fun progress(): Pair<Long, Long> {
        val e = engine ?: return 0L to (current?.durationSeconds?.times(1000L) ?: 0L)
        return e.positionMs.coerceAtMost(e.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE) to e.durationMs
    }

    fun stopForSignOut() {
        engine?.stop()
        engine = null
        queue.clear()
        order.clear()
        at = -1
        refresh()
    }
}
