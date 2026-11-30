package com.dote.relay.cinema

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.dote.relay.data.Telegram
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Fetches the opening seconds of films the viewer is likely to press Play on (the featured ones
 * and Continue watching), and for half-watched ones the stretch where they resume. Most of a slow
 * start is Telegram connecting to the server that holds the file and sending its first parts;
 * doing that ahead of time means Play starts from bytes already on the phone. On Wi-Fi only, a few
 * megabytes per film, and once per film per launch.
 */
object Warmup {
    private const val TAG = "RelayWarmup"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val done = ConcurrentHashMap.newKeySet<String>()
    // One at a time: TDLib downloads a file range by range, and the head of the queue matters most.
    private val lock = Mutex()
    private lateinit var app: Context

    fun init(context: Context) { app = context.applicationContext }

    private fun onWifi(): Boolean {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** Warms [movies] in order when on Wi-Fi. */
    fun background(movies: List<Movie>) {
        if (!::app.isInitialized || !onWifi()) return
        movies.forEach { now(it, quiet = true) }
    }

    /** Warms [movie] right away, whatever the network: the viewer is looking at its page. */
    fun now(movie: Movie, quiet: Boolean = false) {
        if (MovieDownloads.isDownloaded(movie) || !done.add(movie.key + quiet)) return
        scope.launch {
            val movie = MovieLibrary.resolve(movie)
            lock.withLock {
                val td = runCatching { Telegram.client }.getOrNull() ?: return@withLock
                val started = System.currentTimeMillis()
                val priority = if (quiet) 1 else 4
                // The opening: the container's header and the first seconds of picture.
                withTimeoutOrNull(12_000) {
                    runCatching { td.downloadFile(fileId = movie.fileId, priority = priority, offset = 0, limit = 3L * 1024 * 1024, synchronous = true) }
                }
                // Where a half-watched film resumes, estimated from how far through it was.
                val (at, length) = Watching.positions.value[movie.key] ?: (0L to 0L)
                if (at > 0 && length > 0 && movie.sizeBytes > 0) {
                    val offset = (movie.sizeBytes * (at.toDouble() / length)).toLong() - 1024 * 1024
                    withTimeoutOrNull(12_000) {
                        runCatching { td.downloadFile(fileId = movie.fileId, priority = priority, offset = offset.coerceAtLeast(0), limit = 4L * 1024 * 1024, synchronous = true) }
                    }
                }
                Log.i(TAG, "warmed ${movie.key} in ${System.currentTimeMillis() - started} ms")
            }
        }
    }
}
