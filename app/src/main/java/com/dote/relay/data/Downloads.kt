package com.dote.relay.data

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** Where a song's download has got to. [progress] runs from 0 to 1. */
sealed interface DownloadState {
    data object Queued : DownloadState
    data class Running(val progress: Float) : DownloadState
    data object Done : DownloadState
    data class Failed(val reason: String) : DownloadState
}

/**
 * Offline copies of songs. A finished download is moved out of TDLib's cache into the app's own
 * storage, where Android never clears it, and the player reads it from there with no network.
 * Playlists marked for offline keep their songs downloaded as they change.
 */
object Downloads {
    private const val WORKERS = 2
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var prefs: SharedPreferences
    private lateinit var dir: File
    private lateinit var appContext: Context

    /** Song key ("chat:message") to its saved song, for every finished download. */
    private val saved = ConcurrentHashMap<String, Song>()
    /** Song key ("chat:message") to its file. Never by file number: Telegram renumbers files between launches. */
    private val pathsByKey = ConcurrentHashMap<String, String>()
    private val queue = Channel<Song>(Channel.UNLIMITED)

    private val _states = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val states: StateFlow<Map<String, DownloadState>> = _states.asStateFlow()

    private val _songs = MutableStateFlow<List<Song>>(emptyList())
    /** Everything downloaded, newest first. */
    val songs: StateFlow<List<Song>> = _songs.asStateFlow()

    private val _playlists = MutableStateFlow<Set<String>>(emptySet())
    /** Playlist ids kept offline; "liked" stands for Liked Songs. */
    val playlists: StateFlow<Set<String>> = _playlists.asStateFlow()

    private val _mobileData = MutableStateFlow(true)
    val mobileData: StateFlow<Boolean> = _mobileData.asStateFlow()

    const val LIKED = "liked"

    fun init(context: Context) {
        appContext = context.applicationContext
        prefs = context.getSharedPreferences("relay.downloads", Context.MODE_PRIVATE)
        dir = File(context.filesDir, "offline").apply { mkdirs() }
        _playlists.value = prefs.getStringSet("playlists", emptySet()).orEmpty().toSet()
        _mobileData.value = prefs.getBoolean("mobileData", true)
        runCatching {
            val array = JSONArray(prefs.getString("songs", "[]"))
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val song = Song(
                    o.getLong("chat"), o.getLong("msg"), o.getInt("file"), o.getString("title"), o.getString("artist"),
                    o.getInt("dur"), null, null, o.getInt("date"), o.optLong("size"), o.optString("format"),
                )
                val path = o.getString("path")
                if (File(path).exists()) {
                    saved[History.key(song)] = song
                    pathsByKey[History.key(song)] = path
                }
            }
        }
        publish()
        Library.adopt(_songs.value)
        repeat(WORKERS) { scope.launch { for (song in queue) work(song) } }
    }

    fun isDownloaded(song: Song) = saved.containsKey(History.key(song))

    /** The offline file for the song with [key] ("chat:message"), used by the player instead of streaming. */
    fun pathFor(key: String): String? = pathsByKey[key]?.takeIf { File(it).exists() }

    fun bytesUsed(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    fun download(songs: List<Song>) {
        for (song in songs) {
            val key = History.key(song)
            if (saved.containsKey(key)) continue
            val current = _states.value[key]
            if (current is DownloadState.Queued || current is DownloadState.Running) continue
            _states.update { it + (key to DownloadState.Queued) }
            queue.trySend(song)
        }
    }

    fun remove(songs: List<Song>) {
        for (song in songs) {
            val key = History.key(song)
            saved.remove(key)?.let { pathsByKey.remove(key)?.let { File(it).delete() } }
            _states.update { it - key }
        }
        persist()
    }

    fun removeAll() {
        _playlists.value = emptySet()
        remove(saved.values.toList())
        dir.listFiles()?.forEach { it.delete() }
        prefs.edit().putStringSet("playlists", emptySet()).apply()
    }

    fun setMobileData(allowed: Boolean) {
        _mobileData.value = allowed
        prefs.edit().putBoolean("mobileData", allowed).apply()
    }

    /** Marks a playlist (or Liked Songs) for offline, downloading [songs] now. */
    fun keepOffline(playlistId: String, songs: List<Song>) {
        _playlists.update { it + playlistId }
        prefs.edit().putStringSet("playlists", _playlists.value).apply()
        download(songs)
    }

    /** Stops keeping a playlist offline. Its songs stay if another offline list still holds them. */
    fun stopOffline(playlistId: String, songs: List<Song>, stillWanted: Set<String>) {
        _playlists.update { it - playlistId }
        prefs.edit().putStringSet("playlists", _playlists.value).apply()
        remove(songs.filter { History.key(it) !in stillWanted })
    }

    private var watching = false

    /**
     * Keeps offline playlists complete: whenever a playlist or Liked Songs gains a song, it is
     * downloaded. Started once Telegram is signed in.
     */
    fun watch() {
        if (watching) return
        watching = true
        scope.launch {
            combine(Playlists.all, Likes.ids, _playlists) { lists, likes, offline ->
                offline.flatMap { id -> if (id == LIKED) likes.toList() else lists.firstOrNull { it.id == id }?.songs.orEmpty() }
            }.collectLatest { keys ->
                delay(1_000)
                val missing = keys.filter { !saved.containsKey(it) }
                if (missing.isNotEmpty()) download(runCatching { Library.songsByKeys(missing) }.getOrDefault(emptyList()))
            }
        }
    }

    /** Every song key that an offline playlist still wants. */
    fun wantedKeys(): Set<String> = _playlists.value.flatMap { id ->
        if (id == LIKED) Likes.ids.value.toList() else Playlists.get(id)?.songs.orEmpty()
    }.toSet()

    private fun metered(): Boolean =
        (appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered

    private suspend fun work(song: Song) {
        val key = History.key(song)
        if (saved.containsKey(key)) return
        // Wait for Wi-Fi when downloading on mobile data is off.
        while (!_mobileData.value && metered()) delay(15_000)
        _states.update { it + (key to DownloadState.Running(0f)) }
        val result = runCatching {
            val td = Telegram.client
            td.downloadFile(fileId = song.fileId, priority = 1, offset = 0, limit = 0, synchronous = false).value()
            var file = td.getFile(fileId = song.fileId).value()
            while (!file.local.isDownloadingCompleted) {
                if (!file.local.isDownloadingActive && !file.local.canBeDownloaded) error("Telegram no longer offers this file")
                val size = if (file.size > 0) file.size else file.expectedSize
                if (size > 0) _states.update { it + (key to DownloadState.Running(file.local.downloadedSize.toFloat() / size)) }
                // Wake on the next progress update, or check again after a few seconds.
                file = withTimeoutOrNull(3_000) { td.fileUpdates.first { it.file.id == song.fileId }.file }
                    ?: td.getFile(fileId = song.fileId).value()
                if (!file.local.isDownloadingActive && !file.local.isDownloadingCompleted) {
                    td.downloadFile(fileId = song.fileId, priority = 1, offset = 0, limit = 0, synchronous = false).value()
                }
            }
            val ext = song.format.ifBlank { "audio" }.take(5)
            val target = File(dir, key.replace(':', '_') + "." + ext)
            File(file.local.path).copyTo(target, overwrite = true)
            // The offline copy replaces TDLib's cached one, so the song isn't stored twice.
            runCatching { td.deleteFile(fileId = song.fileId) }
            target.absolutePath
        }
        result.onSuccess { path ->
            saved[key] = song
            pathsByKey[History.key(song)] = path
            _states.update { it + (key to DownloadState.Done) }
            persist()
        }.onFailure { e ->
            _states.update { it + (key to DownloadState.Failed(e.message ?: "Download failed")) }
        }
    }

    private fun publish() {
        _songs.value = saved.values.sortedByDescending { it.date }
        _states.update { states -> states + saved.keys.associateWith { DownloadState.Done } }
    }

    private fun persist() {
        val array = JSONArray()
        saved.values.forEach { s ->
            array.put(
                JSONObject().put("chat", s.chatId).put("msg", s.messageId).put("file", s.fileId).put("title", s.title)
                    .put("artist", s.artist).put("dur", s.durationSeconds).put("date", s.date).put("size", s.sizeBytes)
                    .put("format", s.format).put("path", pathsByKey[History.key(s)].orEmpty()),
            )
        }
        prefs.edit().putString("songs", array.toString()).apply()
        publish()
    }
}
