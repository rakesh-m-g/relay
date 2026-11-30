package com.dote.relay.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import com.dote.relay.data.Downloads
import com.dote.relay.data.Telegram
import com.dote.relay.data.value
import dev.g000sha256.tdl.TdlClient
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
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

/** A song's link, naming its message ("chat:message") so a downloaded copy is found by the song itself. */
fun telegramUri(fileId: Int, songKey: String? = null): Uri =
    Uri.Builder().scheme("tdaudio").authority(fileId.toString()).apply { if (songKey != null) appendQueryParameter("song", songKey) }.build()

/**
 * A film's link. It names the film's message as well as the file, so a downloaded copy is found by
 * the film itself and never by a file number, which Telegram can hand to a different file later.
 */
fun movieUri(fileId: Int, movieKey: String): Uri =
    Uri.Builder().scheme("tdaudio").authority(fileId.toString()).appendQueryParameter("movie", movieKey).build()

/**
 * How many bytes can be read at [position] from TDLib's current download window.
 * Pure, so the arithmetic that decides streaming can be unit tested.
 */
internal fun bytesInWindow(position: Long, size: Long, offset: Long, prefix: Long, completed: Boolean): Long = when {
    completed -> (size - position).coerceAtLeast(0)
    position < offset || position >= offset + prefix -> 0
    else -> offset + prefix - position
}

/** True when the running download will not reach [position] soon, so it has to move there. */
internal fun mustMoveDownload(position: Long, offset: Long, prefix: Long, active: Boolean): Boolean =
    !active || position < offset || position > offset + prefix + FORWARD_SLACK

/**
 * Lets ExoPlayer read a Telegram file while it is still downloading.
 *
 * read() asks TDLib to download from the byte the player wants, waits for those bytes
 * to reach the partial file on disk, then reads them. A seek reopens the source at a new byte.
 */
@UnstableApi
class TelegramDataSource : BaseDataSource(true) {

    class Factory : DataSource.Factory {
        override fun createDataSource(): DataSource = TelegramDataSource()
    }

    private var uri: Uri? = null
    private var td: TdlClient? = null
    private var scope: CoroutineScope? = null
    private val latest = MutableStateFlow<TdFile?>(null)
    private var fileId = 0
    private var size = 0L
    private var position = 0L
    private var remaining = 0L
    private var opened = false
    private var requestedAt = -1L
    private var requestedTime = 0L
    private var handle: RandomAccessFile? = null
    private var handlePath: String? = null

    override fun getUri(): Uri? = uri

    /** Set when the song was downloaded: it is read straight from the app's storage, with no network. */
    private var offline: RandomAccessFile? = null

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        uri = dataSpec.uri
        fileId = dataSpec.uri.authority?.toIntOrNull()
            ?: throw IOException("Not a Telegram file: ${dataSpec.uri}")
        // Films look up their own download by film; songs by file, as before. A film never falls
        // back to a song's download or another film's.
        val movieKey = dataSpec.uri.getQueryParameter("movie")
        val saved = movieKey?.let(com.dote.relay.cinema.MovieDownloads::pathFor) ?: dataSpec.uri.getQueryParameter("song")?.let(Downloads::pathFor)
        saved?.let { path ->
            val file = RandomAccessFile(path, "r")
            offline = file
            size = file.length()
            position = dataSpec.position
            if (position > size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) size - position else minOf(dataSpec.length, size - position)
            opened = true
            transferStarted(dataSpec)
            return remaining
        }
        val client = Telegram.client
        td = client
        requestedAt = -1L
        // Telegram can renumber files when it restarts, so a queue saved before an update or a
        // restart may hold numbers that no longer mean this song. The song's message is its lasting
        // address: look it up and use the file it carries now.
        dataSpec.uri.getQueryParameter("song")?.let { key ->
            blocking { withTimeoutOrNull(10_000) { com.dote.relay.data.Library.songsByKeys(listOf(key)).firstOrNull()?.fileId } }
                ?.let { fileId = it }
        }

        val job = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = job
        // Subscribed before getFile so an update that arrives during the call is not missed.
        job.launch(start = CoroutineStart.UNDISPATCHED) {
            client.fileUpdates.collect { update ->
                if (update.file.id == fileId) latest.value = update.file
            }
        }

        val file = blocking { client.getFile(fileId = fileId).value() }
        latest.value = file
        size = if (file.size > 0) file.size else file.expectedSize
        if (size <= 0) throw IOException("Telegram did not report a size for this file")

        position = dataSpec.position
        if (position > size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) size - position
        else minOf(dataSpec.length, size - position)

        // Ask for these bytes now, at top priority, rather than on the first read. A quiet
        // head-start download (from a title page) runs at the lowest priority and could otherwise
        // keep serving the player slowly.
        if (!file.local.isDownloadingCompleted && file.local.canBeDownloaded) {
            requestedAt = position
            requestedTime = System.currentTimeMillis()
            runCatching { blocking { client.downloadFile(fileId = fileId, priority = PRIORITY, offset = position, limit = 0, synchronous = false).value() } }
        }

        opened = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        offline?.let { file ->
            file.seek(position)
            val count = file.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
            if (count <= 0) return C.RESULT_END_OF_INPUT
            position += count
            remaining -= count
            bytesTransferred(count)
            return count
        }
        val available = awaitBytes()
        val wanted = minOf(length.toLong(), remaining, available).toInt()
        val file = openHandle()
        file.seek(position)
        val count = file.read(buffer, offset, wanted)
        if (count <= 0) throw IOException("The partial file is shorter than TDLib reported")
        position += count
        remaining -= count
        bytesTransferred(count)
        return count
    }

    override fun close() {
        uri = null
        scope?.cancel()
        scope = null
        latest.value = null
        runCatching { handle?.close() }
        handle = null
        handlePath = null
        runCatching { offline?.close() }
        offline = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun awaitBytes(): Long {
        val client = td ?: throw IOException("Source is closed")
        var lastProgress = System.currentTimeMillis()
        var lastSeen: TdFile? = null
        while (true) {
            val file = latest.value ?: throw IOException("Source is closed")
            val local = file.local
            val inWindow = bytesInWindow(position, size, local.downloadOffset, local.downloadedPrefixSize, local.isDownloadingCompleted)
            if (inWindow > 0) return inWindow

            // The bytes may be from an earlier stretch, which is not in the current window.
            val onDisk = blocking { client.getFileDownloadedPrefixSize(fileId = fileId, offset = position).value() }.size
            if (onDisk > 0) return onDisk

            if (!local.canBeDownloaded) throw IOException("Telegram no longer offers this file")
            val moved = mustMoveDownload(position, local.downloadOffset, local.downloadedPrefixSize, local.isDownloadingActive)
            val now = System.currentTimeMillis()
            if (moved && (requestedAt != position || now - requestedTime > 3_000)) {
                requestedAt = position
                requestedTime = now
                blocking {
                    client.downloadFile(
                        fileId = fileId,
                        priority = PRIORITY,
                        offset = position,
                        limit = 0, // keep going to the end of the file
                        synchronous = false,
                    ).value()
                }
            }

            if (file !== lastSeen) {
                lastSeen = file
                lastProgress = now
            } else if (now - lastProgress > STALL_MS) {
                throw IOException("Telegram stopped sending this song. Check your connection.")
            }
            blocking { withTimeoutOrNull(1_000) { latest.first { it !== file } } }
        }
    }

    private fun openHandle(): RandomAccessFile {
        val path = latest.value?.local?.path.orEmpty().ifBlank {
            td?.let { client -> blocking { client.getFile(fileId = fileId).value() }.local.path }.orEmpty()
        }
        if (path.isBlank()) throw IOException("The partial file has no path yet")
        if (path != handlePath) {
            runCatching { handle?.close() }
            handle = RandomAccessFile(path, "r")
            handlePath = path
        }
        return handle ?: throw IOException("Could not open the partial file")
    }

    /** Media3 stops a load by interrupting this thread, so the interrupt must become its IOException. */
    private fun <T> blocking(block: suspend () -> T): T = try {
        runBlocking { block() }
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw InterruptedIOException("Read was cancelled")
    }
}
