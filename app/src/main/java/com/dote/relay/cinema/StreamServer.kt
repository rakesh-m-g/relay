package com.dote.relay.cinema

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.dote.relay.R
import com.dote.relay.data.Downloads
import com.dote.relay.data.Telegram
import com.dote.relay.data.value
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/**
 * A small HTTP server inside Relay that streams Telegram videos to other apps: VLC, MX Player, a
 * cast app, or a TV on the same Wi-Fi. Each link carries a random secret, so only links Relay hands
 * out work. It supports byte ranges, so the other app can seek anywhere: Relay downloads from that
 * point and passes bytes along as they arrive. Downloaded films are served from storage.
 */
object StreamServer {
    private const val TAG = "RelayStream"
    private const val PRIORITY = 32
    private val secret: String = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private var server: ServerSocket? = null
    private val mimes = ConcurrentHashMap<Int, String>()
    @Volatile private var lastUse = 0L
    private lateinit var appContext: Context

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    @Synchronized
    private fun ensureStarted(): Int {
        server?.takeIf { !it.isClosed }?.let { return it.localPort }
        // Listens on every interface so a TV or cast app on the same Wi-Fi can reach it; the secret guards it.
        val socket = ServerSocket(0, 50, InetAddress.getByName("0.0.0.0"))
        server = socket
        thread(name = "relay-stream", isDaemon = true) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                thread(name = "relay-stream-client", isDaemon = true) { runCatching { handle(client) }.onFailure { Log.d(TAG, "client ended: ${it.message}") } }
            }
        }
        return socket.localPort
    }

    /** This phone's address on the local network, for TVs and cast apps; null when not on Wi-Fi. */
    private fun lanAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    /** A link to [movie] for another app. [network] makes it reachable from other devices on the Wi-Fi. */
    fun urlFor(movie: Movie, network: Boolean = false): String? {
        val port = ensureStarted()
        mimes[movie.fileId] = movie.mime.ifBlank { "video/mp4" }
        val host = if (network) lanAddress() ?: return null else "127.0.0.1"
        val name = URLEncoder.encode(movie.fileName.ifBlank { movie.title + ".mp4" }, "UTF-8").replace("+", "%20")
        StreamService.start(appContext)
        lastUse = System.currentTimeMillis()
        return "http://$host:$port/$secret/${movie.fileId}/${URLEncoder.encode(movie.key, "UTF-8")}/$name"
    }

    private const val SONG = "song:"

    /** Playlists handed to a TV, by their id in the link. */
    private val playlists = ConcurrentHashMap<String, String>()

    /** A link to [song] for a TV or speaker on the same Wi-Fi; null when not on Wi-Fi. */
    fun urlForSong(song: com.dote.relay.data.Song): String? {
        val port = ensureStarted()
        val host = lanAddress() ?: return null
        mimes[song.fileId] = audioMime(song.format)
        val key = SONG + com.dote.relay.data.History.key(song)
        val ext = when (mimes[song.fileId]) { "audio/flac" -> "flac"; "audio/mp4" -> "m4a"; "audio/ogg" -> "ogg"; "audio/wav" -> "wav"; else -> "mp3" }
        val name = URLEncoder.encode("${song.artist} - ${song.title}.$ext", "UTF-8").replace("+", "%20")
        StreamService.start(appContext)
        lastUse = System.currentTimeMillis()
        return "http://$host:$port/$secret/${song.fileId}/${URLEncoder.encode(key, "UTF-8")}/$name"
    }

    /** An M3U playlist of [songs] for a TV or cast app that plays lists; null when not on Wi-Fi. */
    fun playlistUrl(songs: List<com.dote.relay.data.Song>): String? {
        val port = ensureStarted()
        val host = lanAddress() ?: return null
        val text = buildString {
            append("#EXTM3U\n")
            songs.forEach { s ->
                val url = urlForSong(s) ?: return null
                append("#EXTINF:${s.durationSeconds},${s.artist} - ${s.title}\n").append(url).append('\n')
            }
        }
        val id = ByteArray(6).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        playlists[id] = text
        while (playlists.size > 5) playlists.remove(playlists.keys.first())
        return "http://$host:$port/$secret/queue/$id.m3u"
    }

    private fun audioMime(format: String): String {
        val f = format.lowercase()
        return when {
            "flac" in f -> "audio/flac"
            "m4a" in f || "mp4" in f || "aac" in f || "alac" in f -> "audio/mp4"
            "ogg" in f || "opus" in f -> "audio/ogg"
            "wav" in f -> "audio/wav"
            else -> "audio/mpeg"
        }
    }

    /** True while another app has fetched video in the last two minutes, or a film is downloading. */
    val busy: Boolean get() = System.currentTimeMillis() - lastUse < 120_000 || MovieDownloads.active

    /** Keeps the background notification up while other work, such as a download, is running. */
    fun keepAwake() {
        lastUse = System.currentTimeMillis()
    }

    private fun handle(socket: Socket) = socket.use { s ->
        s.soTimeout = 60_000
        val input = BufferedReader(InputStreamReader(s.getInputStream()))
        val request = input.readLine() ?: return
        val headers = generateSequence { input.readLine()?.takeIf { it.isNotEmpty() } }
            .mapNotNull { line -> line.indexOf(':').takeIf { it > 0 }?.let { line.substring(0, it).trim().lowercase() to line.substring(it + 1).trim() } }
            .toMap()
        val (method, path) = request.split(' ').let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
        val out = s.getOutputStream()
        val parts = path.trimStart('/').split('/')
        if (parts.getOrNull(0) == secret && parts.getOrNull(1) == "queue") {
            val text = playlists[parts.getOrNull(2)?.removeSuffix(".m3u")]?.toByteArray()
            if (text == null) {
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            } else {
                out.write("HTTP/1.1 200 OK\r\nContent-Type: audio/x-mpegurl\r\nContent-Length: ${text.size}\r\nConnection: close\r\n\r\n".toByteArray())
                if (method != "HEAD") out.write(text)
            }
            lastUse = System.currentTimeMillis()
            return
        }
        val fileId = parts.getOrNull(1)?.toIntOrNull()
        if (parts.getOrNull(0) != secret || fileId == null || (method != "GET" && method != "HEAD")) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        lastUse = System.currentTimeMillis()

        // Downloaded films are found by the film named in the link, never by file number.
        val movieKey = parts.getOrNull(2)?.let { java.net.URLDecoder.decode(it, "UTF-8") }
        val offline = movieKey?.let { if (it.startsWith(SONG)) Downloads.pathFor(it.removePrefix(SONG)) else MovieDownloads.pathFor(it) }
        val size = offline?.let { java.io.File(it).length() } ?: runBlocking {
            val f = Telegram.client.getFile(fileId = fileId).value()
            if (f.size > 0) f.size else f.expectedSize
        }
        val range = headers["range"]?.removePrefix("bytes=")?.split('-')
        val start = range?.getOrNull(0)?.toLongOrNull() ?: 0L
        val end = (range?.getOrNull(1)?.toLongOrNull() ?: (size - 1)).coerceAtMost(size - 1)
        if (start >= size) {
            out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$size\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        val length = end - start + 1
        val head = buildString {
            append(if (range != null) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: ${mimes[fileId] ?: "video/mp4"}\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Content-Length: $length\r\n")
            if (range != null) append("Content-Range: bytes $start-$end/$size\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray())
        if (method == "HEAD") return
        if (offline != null) copyFile(offline, start, length, out) else stream(fileId, start, length, out)
        out.flush()
    }

    private fun copyFile(path: String, start: Long, length: Long, out: OutputStream) {
        RandomAccessFile(path, "r").use { f ->
            f.seek(start)
            val buf = ByteArray(256 * 1024)
            var left = length
            while (left > 0) {
                val n = f.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n <= 0) break
                out.write(buf, 0, n)
                left -= n
                lastUse = System.currentTimeMillis()
            }
        }
    }

    /** Sends bytes from [start] as TDLib downloads them, asking it to download from there first. */
    private fun stream(fileId: Int, start: Long, length: Long, out: OutputStream) = runBlocking {
        val td = Telegram.client
        td.downloadFile(fileId = fileId, priority = PRIORITY, offset = start, limit = 0, synchronous = false).value()
        val buf = ByteArray(256 * 1024)
        var pos = start
        var left = length
        var handle: RandomAccessFile? = null
        var waited = 0L
        try {
            while (left > 0) {
                val ready = td.getFileDownloadedPrefixSize(fileId = fileId, offset = pos).value().size
                if (ready <= 0) {
                    if (waited > 60_000) error("Telegram stopped sending this video")
                    // If the download stalled or is elsewhere in the file, point it back here.
                    val f = td.getFile(fileId = fileId).value()
                    if (!f.local.isDownloadingActive) td.downloadFile(fileId = fileId, priority = PRIORITY, offset = pos, limit = 0, synchronous = false)
                    delay(150)
                    waited += 150
                    continue
                }
                waited = 0
                if (handle == null) handle = RandomAccessFile(td.getFile(fileId = fileId).value().local.path, "r")
                handle.seek(pos)
                val n = handle.read(buf, 0, minOf(buf.size.toLong(), left, ready).toInt())
                if (n <= 0) { delay(100); continue }
                out.write(buf, 0, n)
                pos += n
                left -= n
                lastUse = System.currentTimeMillis()
            }
        } finally {
            runCatching { handle?.close() }
        }
    }
}

/**
 * Keeps Relay running, with a small notification, while another app plays a video from the stream
 * server. Without it the phone may close Relay in the background and the video would stop.
 * It stops itself two minutes after the last request.
 */
class StreamService : Service() {
    companion object {
        private const val CHANNEL = "relay.stream"
        private const val ID = 7

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, StreamService::class.java)
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
            }
        }
    }

    private var watcher: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Streaming to other apps", NotificationManager.IMPORTANCE_LOW))
        }
        val note = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Relay is working in the background")
            .setContentText("Streaming to a TV or another app, or downloading a film. This goes away when it finishes.")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, note)
        if (watcher?.isAlive != true) {
            watcher = thread(name = "relay-stream-watch", isDaemon = true) {
                do Thread.sleep(15_000) while (StreamServer.busy)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }
}
