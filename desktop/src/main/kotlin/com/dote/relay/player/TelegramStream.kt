package com.dote.relay.player

import com.dote.relay.data.Telegram
import com.dote.relay.data.value
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dev.g000sha256.tdl.TdlClient
import java.io.Closeable
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import dev.g000sha256.tdl.dto.File as TdFile

private const val PRIORITY = 32 // TDLib's highest
private const val STALL_MS = 60_000L
private const val FORWARD_SLACK = 1024L * 1024L

/** How many bytes can be read at [position] from TDLib's current download window. Same as on Android. */
internal fun bytesInWindow(position: Long, size: Long, offset: Long, prefix: Long, completed: Boolean): Long = when {
    completed -> (size - position).coerceAtLeast(0)
    position < offset || position >= offset + prefix -> 0
    else -> offset + prefix - position
}

/** True when the running download will not reach [position] soon, so it has to move there. */
internal fun mustMoveDownload(position: Long, offset: Long, prefix: Long, active: Boolean): Boolean =
    !active || position < offset || position > offset + prefix + FORWARD_SLACK

/**
 * Reads a Telegram file while it downloads: asks TDLib for the bytes at the wanted position, waits
 * for them to reach the partial file on disk, then reads them. The desktop twin of Android's
 * TelegramDataSource.
 */
class TelegramFile(private val fileId: Int) : RangeSource {
    private val td: TdlClient = Telegram.client
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val latest = MutableStateFlow<TdFile?>(null)
    private var requestedAt = -1L
    private var requestedTime = 0L
    private var handle: RandomAccessFile? = null
    private var handlePath: String? = null
    override val size: Long

    init {
        // Subscribed before getFile so an update that arrives during the call is not missed.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            td.fileUpdates.collect { if (it.file.id == fileId) latest.value = it.file }
        }
        val file = runBlocking { td.getFile(fileId = fileId).value() }
        latest.value = file
        size = if (file.size > 0) file.size else file.expectedSize
        if (size <= 0) throw IOException("Telegram did not report a size for this file")
    }

    /** Reads up to [length] bytes at [position], waiting for the download; -1 at the end. */
    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (position >= size) return -1
        val available = awaitBytes(position)
        val wanted = minOf(length.toLong(), available, size - position).toInt()
        val file = openHandle()
        file.seek(position)
        val count = file.read(buffer, offset, wanted)
        if (count <= 0) throw IOException("The partial file is shorter than TDLib reported")
        return count
    }

    private fun awaitBytes(position: Long): Long {
        var lastProgress = System.currentTimeMillis()
        var lastSeen: TdFile? = null
        while (true) {
            val file = latest.value ?: throw IOException("Source is closed")
            val local = file.local
            val inWindow = bytesInWindow(position, size, local.downloadOffset, local.downloadedPrefixSize, local.isDownloadingCompleted)
            if (inWindow > 0) return inWindow

            // The bytes may be from an earlier stretch, which is not in the current window.
            val onDisk = runBlocking { td.getFileDownloadedPrefixSize(fileId = fileId, offset = position).value() }.size
            if (onDisk > 0) return onDisk

            if (!local.canBeDownloaded) throw IOException("Telegram no longer offers this file")
            val moved = mustMoveDownload(position, local.downloadOffset, local.downloadedPrefixSize, local.isDownloadingActive)
            val now = System.currentTimeMillis()
            if (moved && (requestedAt != position || now - requestedTime > 3_000)) {
                requestedAt = position
                requestedTime = now
                runBlocking {
                    td.downloadFile(fileId = fileId, priority = PRIORITY, offset = position, limit = 0, synchronous = false).value()
                }
            }
            if (file !== lastSeen) {
                lastSeen = file
                lastProgress = now
            } else if (now - lastProgress > STALL_MS) {
                throw IOException("Telegram stopped sending this song. Check your connection.")
            }
            runBlocking { withTimeoutOrNull(1_000) { latest.first { it !== file } } }
        }
    }

    private fun openHandle(): RandomAccessFile {
        val path = latest.value?.local?.path.orEmpty().ifBlank {
            runBlocking { td.getFile(fileId = fileId).value() }.local.path
        }
        if (path.isBlank()) throw IOException("The partial file has no path yet")
        if (path != handlePath) {
            runCatching { handle?.close() }
            handle = RandomAccessFile(path, "r")
            handlePath = path
        }
        return handle ?: throw IOException("Could not open the partial file")
    }

    override fun close() {
        scope.cancel()
        latest.value = null
        runCatching { handle?.close() }
        handle = null
    }

    companion object {
        /** The finished file's path, when TDLib already has all of it, so it can be read with no network. */
        fun completedPath(fileId: Int): String? = runCatching {
            runBlocking { Telegram.client.getFile(fileId = fileId).value() }.local
                .takeIf { it.isDownloadingCompleted && it.path.isNotBlank() }?.path
        }.getOrNull()
    }
}

/** Bytes that can be read at any position, possibly waiting for them to arrive. */
interface RangeSource : Closeable {
    val size: Long
    /** Reads up to [length] bytes at [position]; -1 at the end. */
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int
}

/**
 * A tiny HTTP server on 127.0.0.1 that serves numbered files with range requests, so FFmpeg can
 * stream and seek a song that is still downloading. Nothing outside this PC can reach it.
 */
class RangeServer(private val open: (id: Int) -> RangeSource) {
    private val server: HttpServer by lazy {
        HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 16).apply {
            executor = Executors.newCachedThreadPool { r -> Thread(r, "relay-stream").apply { isDaemon = true } }
            createContext("/f/") { exchange -> runCatching { serve(exchange) }; exchange.close() }
            start()
        }
    }

    fun url(id: Int): String = "http://127.0.0.1:${server.address.port}/f/$id"

    fun stop() = server.stop(0)

    private val RANGE = Regex("""bytes=(\d*)-(\d*)""")

    private fun serve(exchange: HttpExchange) {
        val id = exchange.requestURI.path.removePrefix("/f/").toIntOrNull()
        if (id == null) {
            exchange.sendResponseHeaders(404, -1)
            return
        }
        open(id).use { file ->
            val size = file.size
            val range = exchange.requestHeaders.getFirst("Range")?.let(RANGE::matchEntire)
            var start = range?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            var end = range?.groupValues?.get(2)?.toLongOrNull() ?: (size - 1)
            if (range != null && range.groupValues[1].isEmpty()) {
                // "bytes=-500" asks for the last 500 bytes.
                start = (size - end).coerceAtLeast(0)
                end = size - 1
            }
            end = end.coerceAtMost(size - 1)
            val headers = exchange.responseHeaders
            headers["Accept-Ranges"] = "bytes"
            headers["Content-Type"] = "application/octet-stream"
            // FFmpeg tries to reuse a kept-alive connection for each seek, which this server can't
            // do mid-response. A fresh local connection per seek costs nothing.
            headers["Connection"] = "close"
            if (start > end) {
                headers["Content-Range"] = "bytes */$size"
                exchange.sendResponseHeaders(416, -1)
                return
            }
            val length = end - start + 1
            if (range != null) headers["Content-Range"] = "bytes $start-$end/$size"
            if (exchange.requestMethod == "HEAD") {
                headers["Content-Length"] = length.toString()
                exchange.sendResponseHeaders(if (range != null) 206 else 200, -1)
                return
            }
            exchange.sendResponseHeaders(if (range != null) 206 else 200, length)
            val buffer = ByteArray(64 * 1024)
            var position = start
            exchange.responseBody.use { out ->
                while (position <= end) {
                    val n = file.read(position, buffer, 0, minOf(buffer.size.toLong(), end - position + 1).toInt())
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    position += n
                }
            }
        }
    }
}

/** Serves Telegram files by file id, for the player. */
val TelegramStream = RangeServer { fileId -> TelegramFile(fileId) }
