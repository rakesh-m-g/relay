package com.dote.relay.cinema

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.dote.relay.data.Telegram
import com.dote.relay.data.value
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Films and episodes kept on the phone. The download runs through TDLib; when it finishes the
 * file is moved, not copied, into the app's own storage, so a 3 GB film never takes 6 GB, and the
 * streaming cache can be cleared without losing it. The player and the stream server read it from
 * there with no network. While a download runs, Relay keeps itself alive with a notification.
 */
object MovieDownloads {
    private const val TAG = "RelayMovieDl"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var prefs: SharedPreferences
    private lateinit var dir: File
    private lateinit var appContext: Context
    private val jobs = ConcurrentHashMap<String, Job>()

    private val _done = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Movie key to the downloaded file's path. */
    val done: StateFlow<Map<String, String>> = _done.asStateFlow()

    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    /** Movie key to 0..1, for downloads under way. */
    val progress: StateFlow<Map<String, Float>> = _progress.asStateFlow()

    fun init(context: Context) {
        appContext = context.applicationContext
        prefs = context.getSharedPreferences("relay.movieDownloads", Context.MODE_PRIVATE)
        dir = File(context.filesDir, "movies").apply { mkdirs() }
        _smart.value = prefs.getBoolean("smart", false)
        runCatching {
            val o = JSONObject(prefs.getString("done", "{}")!!)
            val map = HashMap<String, String>()
            o.keys().forEach { k ->
                val e = o.getJSONObject(k)
                val path = e.getString("path")
                if (File(path).exists()) map[k] = path
            }
            _done.value = map
        }
    }

    fun isDownloaded(movie: Movie) = movie.key in _done.value

    /**
     * The downloaded file for the film with [key], for the player and stream server. When the film
     * is known, the file must also be its size, so a stale entry can never play something else.
     */
    fun pathFor(key: String): String? {
        val path = _done.value[key] ?: return null
        val f = File(path)
        if (!f.exists()) return null
        val expected = MovieLibrary.movie(key)?.sizeBytes ?: 0L
        return path.takeIf { expected <= 0 || f.length() == expected }
    }

    val active: Boolean get() = jobs.values.any { it.isActive }

    fun start(movie: Movie) {
        if (isDownloaded(movie) || jobs[movie.key]?.isActive == true) return
        _progress.update { it + (movie.key to 0f) }
        StreamService.start(appContext)
        jobs[movie.key] = scope.launch {
            runCatching { download(movie) }
                .onFailure { Log.w(TAG, "download ${movie.key} failed", it) }
            _progress.update { it - movie.key }
        }
    }

    fun cancel(movie: Movie) {
        jobs.remove(movie.key)?.cancel()
        _progress.update { it - movie.key }
        scope.launch { runCatching { Telegram.client.cancelDownloadFile(movie.fileId, false) } }
    }

    fun remove(movie: Movie) {
        cancel(movie)
        _done.value[movie.key]?.let { File(it).delete() }
        _done.update { it - movie.key }
        save(movie.fileId, null)
    }

    private suspend fun download(saved: Movie) {
        // Always the file the film's message holds now, never a remembered file number.
        val movie = MovieLibrary.resolve(saved)
        val td = Telegram.client
        td.downloadFile(fileId = movie.fileId, priority = 8, offset = 0, limit = 0, synchronous = false).value()
        while (true) {
            val f = td.getFile(fileId = movie.fileId).value()
            val size = if (f.size > 0) f.size else f.expectedSize
            if (size > 0) _progress.update { it + (movie.key to (f.local.downloadedSize.toFloat() / size).coerceIn(0f, 1f)) }
            StreamServer.keepAwake()
            if (f.local.isDownloadingCompleted) {
                val ext = movie.fileName.substringAfterLast('.', "").takeIf { it.length in 2..4 } ?: "mp4"
                val target = File(dir, movie.key.replace(':', '_') + "." + ext)
                val source = File(f.local.path)
                // A move is instant and needs no extra space; copy only if the move isn't possible.
                if (!source.renameTo(target)) source.copyTo(target, overwrite = true).also { source.delete() }
                runCatching { td.deleteFile(fileId = movie.fileId) }
                _done.update { it + (movie.key to target.absolutePath) }
                save(movie.fileId, movie.key to target.absolutePath)
                return
            }
            if (!f.local.isDownloadingActive) {
                if (!f.local.canBeDownloaded) error("Telegram no longer offers this file")
                td.downloadFile(fileId = movie.fileId, priority = 8, offset = 0, limit = 0, synchronous = false)
            }
            delay(1_000)
        }
    }

    // ---- Smart downloads ----

    private val _smart = MutableStateFlow(false)
    /** Fetch the next episode on Wi-Fi while one plays, and delete downloaded episodes once finished. */
    val smart: StateFlow<Boolean> = _smart.asStateFlow()

    fun setSmart(on: Boolean) {
        _smart.value = on
        prefs.edit().putBoolean("smart", on).apply()
    }

    private fun onUnmeteredNetwork(): Boolean {
        val cm = appContext.getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** An episode started: queue the next one if smart downloads are on and the phone is on Wi-Fi. */
    fun episodeStarted(movie: Movie) {
        if (!_smart.value || !movie.isEpisode) return
        val next = MovieLibrary.nextEpisode(movie) ?: return
        if (!isDownloaded(next) && onUnmeteredNetwork()) start(next)
    }

    /** An episode was watched to the end: with smart downloads on, its copy on the phone goes. */
    fun episodeFinished(movie: Movie) {
        if (_smart.value && movie.isEpisode && isDownloaded(movie)) remove(movie)
    }

    private fun save(fileId: Int, entry: Pair<String, String>?) {
        val o = runCatching { JSONObject(prefs.getString("done", "{}")!!) }.getOrDefault(JSONObject())
        if (entry == null) {
            o.keys().asSequence().toList().forEach { k -> if (o.getJSONObject(k).optInt("file") == fileId) o.remove(k) }
        } else {
            o.put(entry.first, JSONObject().put("path", entry.second).put("file", fileId))
        }
        prefs.edit().putString("done", o.toString()).apply()
    }
}
