package com.dote.relay.tv

import android.content.Context
import android.media.AudioManager
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.util.Base64
import com.dote.relay.data.History
import com.dote.relay.data.Library
import com.dote.relay.data.Song
import com.dote.relay.data.Telegram
import com.dote.relay.data.value
import com.dote.relay.player.PlaySource
import com.dote.relay.player.Playback
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.InputDocument
import dev.g000sha256.tdl.dto.InputFileLocal
import dev.g000sha256.tdl.dto.InputMessageDocument
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.SearchMessagesFilterDocument
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Relay on a phone and Relay on a TV, working as one.
 *
 * The TV offers itself on the home Wi-Fi (Android's network service discovery). A phone that sees
 * it connects, and the two prove to each other that they belong to the same Telegram account: both
 * hold a secret kept in that account's Saved Messages, which no one else can read. After that:
 *
 * - the phone tells the TV what it is playing, so the TV can show it and take it over with one press;
 * - the phone can send its music to the TV, at the same song and second, and then acts as its
 *   remote (play/pause, skip, volume) and keyboard (typing a search);
 * - either side can move the music back to the phone.
 *
 * Messages are lines of JSON over one TCP connection per phone.
 */
object TvLink {
    private const val SERVICE = "_relaytv._tcp."
    private const val KEY_FILE = "relay-link.key"
    private const val KEY_TAG = "relay-link"
    private const val PORT = 47_311
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context

    // ---------------- What the screens read ----------------

    /** On the TV: the phone that is playing music right now, if any. */
    data class PhoneState(val deviceName: String, val playing: Boolean, val title: String, val artist: String)

    /** On the phone: a Relay TV on this Wi-Fi. */
    data class TvTarget(val name: String, val connected: Boolean)

    /** On the phone: what the TV is playing, while the TV has the music. */
    data class TvState(val tvName: String, val playing: Boolean, val title: String, val artist: String, val position: Long, val length: Long, val volume: Int = 0, val maxVolume: Int = 0)

    data class Note(val text: String, val at: Long = System.nanoTime())
    data class Typed(val text: String, val at: Long = System.nanoTime())

    private val _phone = MutableStateFlow<PhoneState?>(null)
    val phone: StateFlow<PhoneState?> = _phone.asStateFlow()
    private val _phones = MutableStateFlow(0)
    /** On the TV: how many phones are linked. */
    val phones: StateFlow<Int> = _phones.asStateFlow()
    private val _note = MutableStateFlow<Note?>(null)
    val note: StateFlow<Note?> = _note.asStateFlow()
    private val _arrived = MutableStateFlow(0L)
    /** On the TV: changes each time a phone hands its music over, so Now Playing can open. */
    val arrived: StateFlow<Long> = _arrived.asStateFlow()
    private val _typed = MutableStateFlow<Typed?>(null)
    val typed: StateFlow<Typed?> = _typed.asStateFlow()

    private val _tvs = MutableStateFlow<List<TvTarget>>(emptyList())
    val tvs: StateFlow<List<TvTarget>> = _tvs.asStateFlow()
    private val _remote = MutableStateFlow<TvState?>(null)
    val remote: StateFlow<TvState?> = _remote.asStateFlow()

    fun init(context: Context) {
        app = context.applicationContext
    }

    private fun say(text: String) { _note.value = Note(text) }

    private val deviceName: String by lazy {
        runCatching { Settings.Global.getString(app.contentResolver, "device_name") }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: listOf(Build.MANUFACTURER.replaceFirstChar { it.uppercase() }, Build.MODEL).distinct().joinToString(" ")
    }

    // ---------------- The shared secret ----------------

    private val keyLock = Mutex()
    private var secret: ByteArray? = null

    /**
     * The account's link secret: from this device if it has it, else from Saved Messages, else a
     * new one posted there. If two devices post at once, the oldest message wins for both.
     */
    private suspend fun key(): ByteArray? = keyLock.withLock {
        secret?.let { return it }
        val prefs = app.getSharedPreferences("relay.link", Context.MODE_PRIVATE)
        prefs.getString("secret", null)?.let { s -> return Base64.decode(s, Base64.NO_WRAP).also { secret = it } }
        val found = runCatching {
            val td = Telegram.client
            val saved = Library.savedMessages() ?: return@runCatching null
            suspend fun search() = td.searchChatMessages(
                chatId = saved.id, topicId = null, query = KEY_TAG, senderId = null,
                fromMessageId = 0, offset = 0, limit = 20, filter = SearchMessagesFilterDocument(),
            )
            var posts = search().value().messages.filter { (it.content as? MessageDocument)?.document?.fileName == KEY_FILE }
            if (posts.isEmpty()) {
                val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
                val out = File(app.cacheDir, KEY_FILE).apply { writeText(Base64.encodeToString(fresh, Base64.NO_WRAP)) }
                td.sendMessage(
                    saved.id, null, null, null, null,
                    InputMessageDocument(
                        InputDocument(InputFileLocal(out.absolutePath), null, true),
                        FormattedText("Relay devices ($KEY_TAG). Keep this message: it lets your phone and TV recognise each other.", emptyArray()),
                    ),
                ).value()
                delay(2_500)
                posts = search().value().messages.filter { (it.content as? MessageDocument)?.document?.fileName == KEY_FILE }
            }
            val first = posts.minWithOrNull(compareBy({ it.date }, { it.id })) ?: return@runCatching null
            val doc = (first.content as MessageDocument).document.document
            val file = td.downloadFile(fileId = doc.id, priority = 16, offset = 0, limit = 0, synchronous = true).value()
            Base64.decode(File(file.local.path).readText().trim(), Base64.NO_WRAP)
        }.getOrNull()
        if (found != null && found.size >= 16) {
            prefs.edit().putString("secret", Base64.encodeToString(found, Base64.NO_WRAP)).apply()
            secret = found
        }
        found
    }

    private fun mac(key: ByteArray, text: String): String {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(key, "HmacSHA256"))
        return Base64.encodeToString(m.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    private fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    private fun nonce() = Base64.encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) }, Base64.NO_WRAP)

    /** One authenticated connection. Writes may come from any thread. */
    private class Peer(val socket: Socket, val name: String) {
        private val out = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
        fun send(o: JSONObject) = runCatching { synchronized(out) { out.write(o.toString()); out.write("\n"); out.flush() } }.isSuccess
        fun close() = runCatching { socket.close() }
    }

    private fun msg(type: String, vararg pairs: Pair<String, Any?>) = JSONObject().put("t", type).apply { pairs.forEach { (k, v) -> put(k, v) } }

    private fun songKeys(songs: List<Song>) = JSONArray(songs.map(History::key))

    // =====================================================================
    // TV side
    // =====================================================================

    private val phonesLinked = CopyOnWriteArrayList<Peer>()
    private val phoneStates = HashMap<Peer, PhoneState>()
    private var tvStarted = false

    /** Starts listening for phones and offering the TV on the Wi-Fi. */
    fun startTv() {
        if (tvStarted) return
        tvStarted = true
        scope.launch { key() } // fetched early, so the first phone links at once
        scope.launch {
            val server = ServerSocket()
            server.reuseAddress = true
            // A fixed port, so a phone can find the TV again after it restarts without waiting for discovery.
            if (runCatching { server.bind(InetSocketAddress(PORT)) }.isFailure) server.bind(InetSocketAddress(0))
            advertise(server.localPort)
            while (isActive) {
                val socket = runCatching { server.accept() }.getOrNull() ?: continue
                launch { runCatching { servePhone(socket) }; runCatching { socket.close() } }
            }
        }
        // The TV's playback, sent to every linked phone whenever it changes and every couple of seconds.
        scope.launch {
            var last = ""
            var tick = 0
            while (isActive) {
                val s = tvStateMessage()
                val sig = s.toString().substringBefore("\"pos\"")
                if (sig != last || tick % 4 == 0) { phonesLinked.forEach { it.send(s) }; last = sig }
                tick++
                delay(500)
            }
        }
    }

    private fun advertise(port: Int) {
        val nsd = app.getSystemService(NsdManager::class.java) ?: return
        val info = NsdServiceInfo().apply {
            serviceName = "Relay on $deviceName"
            serviceType = SERVICE
            this.port = port
        }
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onRegistrationFailed(i: NsdServiceInfo, code: Int) {}
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, code: Int) {}
        })
    }

    private suspend fun tvStateMessage(): JSONObject = withContext(Dispatchers.Main) {
        val ui = Playback.ui.value
        val (pos, len) = Playback.progress()
        val audio = app.getSystemService(AudioManager::class.java)
        // Volume goes before "pos": the loop sends right away when anything before "pos" changes.
        msg("tvstate", "tv" to deviceName, "active" to (ui.songId != null), "playing" to ui.wantsPlay,
            "title" to ui.title, "artist" to ui.artist,
            "vol" to (audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0), "vmax" to (audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0),
            "pos" to pos, "len" to len)
    }

    private suspend fun servePhone(socket: Socket) {
        socket.soTimeout = 0
        socket.tcpNoDelay = true
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
        val key = key() ?: return
        val challenge = nonce()
        val hello = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
        hello.write(msg("hello", "nonce" to challenge, "name" to deviceName).toString() + "\n"); hello.flush()
        socket.soTimeout = 15_000
        val auth = JSONObject(reader.readLine() ?: return)
        if (auth.optString("t") != "auth" || !same(auth.optString("mac"), mac(key, "phone|$challenge"))) return
        socket.soTimeout = 0
        val peer = Peer(socket, auth.optString("name", "your phone"))
        peer.send(msg("ok", "mac" to mac(key, "tv|" + auth.optString("nonce"))))
        phonesLinked += peer
        _phones.value = phonesLinked.size
        peer.send(tvStateMessage())
        say("Linked with ${peer.name}")
        try {
            while (true) {
                val line = reader.readLine() ?: break
                runCatching { onPhoneMessage(peer, JSONObject(line)) }
            }
        } finally {
            phonesLinked -= peer
            _phones.value = phonesLinked.size
            synchronized(phoneStates) { phoneStates.remove(peer) }
            refreshPhoneState()
        }
    }

    private fun refreshPhoneState() {
        _phone.value = synchronized(phoneStates) { phoneStates.values.firstOrNull { it.playing } ?: phoneStates.values.firstOrNull() }
    }

    private suspend fun onPhoneMessage(peer: Peer, m: JSONObject) {
        when (m.optString("t")) {
            "state" -> {
                val now = PhoneState(peer.name, m.optBoolean("playing"), m.optString("title"), m.optString("artist"))
                val before = synchronized(phoneStates) { phoneStates.put(peer, now) }
                refreshPhoneState()
                // One player for the account: when the phone starts playing, the TV steps back.
                if (before != null && !before.playing && now.playing) {
                    val wasPlaying = withContext(Dispatchers.Main) { Playback.ui.value.wantsPlay.also { if (it) Playback.pauseForCast() } }
                    if (wasPlaying) say("Paused here: playing on ${peer.name}")
                }
            }
            "play" -> {
                val keys = m.optJSONArray("keys") ?: return
                val songs = Library.songsByKeys((0 until keys.length()).map(keys::getString))
                if (songs.isEmpty()) return
                val pos = m.optLong("pos")
                withContext(Dispatchers.Main) {
                    Playback.play(songs, songs.first(), PlaySource("Phone", m.optString("source").ifBlank { peer.name }))
                    if (pos > 1_500) Playback.whenConnected { c -> c.seekTo(0, pos) }
                }
                _arrived.value = System.nanoTime()
                say("Moved here from ${peer.name}")
            }
            "control" -> withContext(Dispatchers.Main) {
                when (m.optString("a")) {
                    "toggle" -> Playback.toggle()
                    "next" -> Playback.next()
                    "prev" -> Playback.previous()
                    "seek" -> Playback.seekTo(m.optLong("ms"))
                }
            }
            "volume" -> {
                val audio = app.getSystemService(AudioManager::class.java)
                if (m.has("set")) audio?.setStreamVolume(AudioManager.STREAM_MUSIC, m.optInt("set"), AudioManager.FLAG_SHOW_UI)
                else audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (m.optInt("d") > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            }
            "type" -> m.optString("text").takeIf { it.isNotBlank() }?.let {
                _typed.value = Typed(it)
                say("Typed on ${peer.name}")
            }
            "handback" -> handBack(peer)
        }
    }

    /** The TV asks the playing phone for its music, which then plays here at the same second. */
    fun takeOver() {
        scope.launch {
            val playing = synchronized(phoneStates) { phoneStates.entries.firstOrNull { it.value.playing }?.key } ?: phonesLinked.firstOrNull() ?: return@launch
            playing.send(msg("takeover"))
        }
    }

    /** The TV gives its music back to a phone, which carries on from the same second. */
    fun sendToPhone() {
        scope.launch {
            val to = synchronized(phoneStates) { phoneStates.keys.firstOrNull() } ?: phonesLinked.firstOrNull() ?: return@launch
            handBack(to)
        }
    }

    private suspend fun handBack(to: Peer) {
        val (songs, pos) = withContext(Dispatchers.Main) { Playback.queueFromHere(200) to Playback.progress().first }
        if (songs.isEmpty()) return
        if (to.send(msg("takeback", "keys" to songKeys(songs), "pos" to pos))) {
            withContext(Dispatchers.Main) { Playback.pauseForCast() }
            say("Sent to ${to.name}")
        }
    }

    // =====================================================================
    // Phone side
    // =====================================================================

    private var tv: Peer? = null
    private var tvName: String = ""
    private var phoneStarted = false
    private val found = LinkedHashMap<String, NsdServiceInfo>()
    private var lock: WifiManager.MulticastLock? = null
    private var stateJob: Job? = null

    /** Starts looking for Relay TVs on the Wi-Fi and links to the first one found. */
    fun startPhone() {
        if (phoneStarted) return
        phoneStarted = true
        scope.launch { key() }
        app.getSharedPreferences("relay.link", Context.MODE_PRIVATE).getString("tv", null)?.let { saved ->
            val host = saved.substringBeforeLast(":")
            val port = saved.substringAfterLast(":").toIntOrNull() ?: PORT
            scope.launch { runCatching { java.net.InetAddress.getByName(host) }.getOrNull()?.let { dial(InetSocketAddress(it, port)) } }
        }
        val nsd = app.getSystemService(NsdManager::class.java) ?: return
        lock = runCatching { app.getSystemService(WifiManager::class.java)?.createMulticastLock("relay-tv")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
        nsd.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                if (!info.serviceType.startsWith("_relaytv")) return
                // Android resolves one service at a time.
                synchronized(found) { resolveQueue.add(info) }
                resolveNext(nsd)
            }
            override fun onServiceLost(info: NsdServiceInfo) {
                synchronized(found) { found.remove(info.serviceName) }
                publishTvs()
            }
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) {}
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
        })
        // The phone's own playback, so a TV can show it and offer to take it.
        stateJob = scope.launch {
            var last = ""
            while (isActive) {
                val ui = withContext(Dispatchers.Main) { Playback.ui.value }
                val s = msg("state", "playing" to ui.wantsPlay, "title" to ui.title, "artist" to ui.artist)
                if (s.toString() != last) { tv?.send(s); last = s.toString() }
                delay(1_000)
            }
        }
    }

    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    @Suppress("DEPRECATION")
    private fun resolveNext(nsd: NsdManager) {
        val next = synchronized(found) { if (resolving) null else resolveQueue.removeFirstOrNull()?.also { resolving = true } } ?: return
        nsd.resolveService(next, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, code: Int) { synchronized(found) { resolving = false }; resolveNext(nsd) }
            override fun onServiceResolved(info: NsdServiceInfo) {
                synchronized(found) { found[info.serviceName] = info; resolving = false }
                publishTvs()
                connect(info)
                resolveNext(nsd)
            }
        })
    }

    private fun publishTvs() {
        val names = synchronized(found) { found.keys.map { it.removePrefix("Relay on ") } }
            .let { if (tv != null && tvName !in it) it + tvName else it }
        _tvs.value = names.map { TvTarget(it, tv != null && it == tvName) }
    }

    /** The last TV address seen, and whether a loop is already dialling it. */
    @Volatile private var target: InetSocketAddress? = null
    @Volatile private var dialing = false

    /**
     * Links to the TV and keeps the link: if it drops (the TV restarted, slept, or the Wi-Fi
     * blinked) the phone keeps dialling the same address until the TV answers again.
     */
    @Suppress("DEPRECATION")
    private fun connect(info: NsdServiceInfo) {
        val host = info.host ?: return
        dial(InetSocketAddress(host, info.port))
    }

    private fun dial(to: InetSocketAddress) {
        target = to
        // Kept, so next time the phone dials the TV at once instead of waiting for discovery,
        // which Android holds back while the screen is off.
        to.address?.hostAddress?.let { app.getSharedPreferences("relay.link", Context.MODE_PRIVATE).edit().putString("tv", "$it:${to.port}").apply() }
        synchronized(found) { if (dialing) return; dialing = true }
        scope.launch {
            while (isActive) {
                val to = target ?: break
                val socket = runCatching { Socket().apply { connect(to, 5_000); tcpNoDelay = true } }.getOrNull()
                if (socket != null) {
                    runCatching { linkTo(socket) }
                    runCatching { socket.close() }
                    tv = null
                    _remote.value = null
                    withContext(Dispatchers.Main) { volumeKeys(null) }
                    publishTvs()
                }
                delay(if (socket == null) 8_000 else 2_000)
                // The TV's port is fixed, so after a restart the same address works again.
                if (target?.port != PORT && socket == null) target?.let { target = InetSocketAddress(it.address, PORT) }
            }
            dialing = false
        }
    }

    private suspend fun linkTo(socket: Socket) {
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
        val key = key() ?: return
        socket.soTimeout = 15_000
        val hello = JSONObject(reader.readLine() ?: return)
        if (hello.optString("t") != "hello") return
        val mine = nonce()
        val peer = Peer(socket, hello.optString("name", "TV"))
        peer.send(msg("auth", "mac" to mac(key, "phone|" + hello.optString("nonce")), "nonce" to mine, "name" to deviceName))
        val ok = JSONObject(reader.readLine() ?: return)
        // The TV must prove it too, so a stranger on the Wi-Fi can't pose as your TV.
        if (ok.optString("t") != "ok" || !same(ok.optString("mac"), mac(key, "tv|$mine"))) return
        socket.soTimeout = 0
        tv = peer
        tvName = peer.name
        tvWasPlaying = null
        publishTvs()
        // Tell the TV what this phone is playing straight away, not only when it next changes.
        val ui = withContext(Dispatchers.Main) { Playback.ui.value }
        peer.send(msg("state", "playing" to ui.wantsPlay, "title" to ui.title, "artist" to ui.artist))
        while (true) {
            val line = reader.readLine() ?: break
            runCatching { onTvMessage(JSONObject(line)) }
        }
    }

    private suspend fun onTvMessage(m: JSONObject) {
        when (m.optString("t")) {
            "tvstate" -> {
                val tvPlaying = m.optBoolean("playing")
                val started = tvWasPlaying == false && tvPlaying
                tvWasPlaying = tvPlaying
                // One player for the account: when the TV starts playing, the phone steps back.
                val phonePlaying = withContext(Dispatchers.Main) {
                    if (started && Playback.ui.value.wantsPlay) Playback.pauseForCast()
                    Playback.ui.value.wantsPlay && !started
                }
                // The phone is the TV's remote whenever the TV has music and the phone is quiet.
                _remote.value = if (m.optBoolean("active") && (tvPlaying || !phonePlaying)) TvState(
                    m.optString("tv", tvName), m.optBoolean("playing"), m.optString("title"), m.optString("artist"), m.optLong("pos"), m.optLong("len"),
                    m.optInt("vol"), m.optInt("vmax"),
                ) else null
                withContext(Dispatchers.Main) { volumeKeys(_remote.value) }
            }
            "takeover" -> playOnTv()
            "takeback" -> {
                val keys = m.optJSONArray("keys") ?: return
                val songs = Library.songsByKeys((0 until keys.length()).map(keys::getString))
                if (songs.isEmpty()) return
                val pos = m.optLong("pos")
                _remote.value = null
                withContext(Dispatchers.Main) {
                    volumeKeys(null)
                    Playback.play(songs, songs.first(), PlaySource("TV", tvName))
                    if (pos > 1_500) Playback.whenConnected { c -> c.seekTo(0, pos) }
                }
            }
        }
    }

    /** Whether the TV was playing at its last report; null until the first one after linking. */
    @Volatile private var tvWasPlaying: Boolean? = null

    /** Sends this phone's queue to the linked TV, from the same second, and pauses the phone. */
    fun playOnTv() {
        scope.launch {
            val peer = tv ?: return@launch
            val (songs, pos, source) = withContext(Dispatchers.Main) { Triple(Playback.queueFromHere(200), Playback.progress().first, Playback.ui.value.source?.name.orEmpty()) }
            if (songs.isEmpty()) return@launch
            if (peer.send(msg("play", "keys" to songKeys(songs), "pos" to pos, "source" to source))) {
                withContext(Dispatchers.Main) { Playback.pauseForCast() }
            }
        }
    }

    /** Remote buttons on the phone: "toggle", "next" or "prev". */
    fun control(action: String) { scope.launch { tv?.send(msg("control", "a" to action)) } }
    fun seek(ms: Long) { scope.launch { tv?.send(msg("control", "a" to "seek", "ms" to ms)) } }
    fun volume(up: Boolean) { scope.launch { tv?.send(msg("volume", "d" to if (up) 1 else -1)) } }
    /** Sets the TV's volume to a step between 0 and its maximum. */
    fun setVolume(step: Int) { scope.launch { tv?.send(msg("volume", "set" to step)) } }

    // Android 12 and later only hand the volume buttons to a remote media session while the app is
    // routed to an output of its own, so the phone "moves" to the TV output published by
    // TvRouteService while the TV has the music, and back when it doesn't.
    private var router: android.media.MediaRouter2? = null
    private var routed = false

    @androidx.annotation.RequiresApi(30)
    private fun systemOutput(on: Boolean) {
        val r = router ?: android.media.MediaRouter2.getInstance(app).also { mr ->
            router = mr
            mr.registerRouteCallback(app.mainExecutor, object : android.media.MediaRouter2.RouteCallback() {
                override fun onRoutesUpdated(routes: List<android.media.MediaRoute2Info>) { if (routed) moveTo(mr, routes) }
            }, android.media.RouteDiscoveryPreference.Builder(listOf(TvRouteService.FEATURE), true).build())
        }
        if (on == routed) return
        routed = on
        if (on) moveTo(r, r.routes) else runCatching { r.stop() }
    }

    @androidx.annotation.RequiresApi(30)
    private fun moveTo(r: android.media.MediaRouter2, routes: List<android.media.MediaRoute2Info>) {
        val route = routes.firstOrNull { TvRouteService.FEATURE in it.features } ?: return
        if (r.controllers.any { c -> c.selectedRoutes.any { it.id == route.id } }) return
        runCatching { r.transferTo(route) }
    }

    // The phone's own volume buttons drive the TV while it plays, even with the screen locked:
    // a media session with remote volume, the way cast apps do it.
    private var volumeSession: MediaSession? = null
    private var volumeProvider: VolumeProvider? = null

    private fun volumeKeys(state: TvState?) {
        if (Build.VERSION.SDK_INT >= 30) systemOutput(state != null && state.maxVolume > 0)
        if (state == null || state.maxVolume <= 0) {
            volumeSession?.run { isActive = false; release() }
            volumeSession = null; volumeProvider = null
            return
        }
        if (volumeProvider?.maxVolume != state.maxVolume) {
            volumeProvider = object : VolumeProvider(VOLUME_CONTROL_ABSOLUTE, state.maxVolume, state.volume) {
                override fun onAdjustVolume(direction: Int) {
                    if (direction == 0) return
                    currentVolume = (currentVolume + direction).coerceIn(0, maxVolume)
                    volume(direction > 0)
                }
                override fun onSetVolumeTo(volume: Int) {
                    currentVolume = volume.coerceIn(0, maxVolume)
                    setVolume(currentVolume)
                }
            }
            val session = volumeSession ?: MediaSession(app, "relay-tv-volume").also {
                // Without a callback Android drops the session's volume requests on the floor.
                it.setCallback(object : MediaSession.Callback() {}, android.os.Handler(android.os.Looper.getMainLooper()))
                volumeSession = it
            }
            session.setPlaybackToRemote(volumeProvider!!)
        }
        volumeProvider?.currentVolume = state.volume
        volumeSession?.run {
            setPlaybackState(PlaybackState.Builder().setState(if (state.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, state.position, 1f).build())
            isActive = true
        }
    }
    fun type(text: String) { scope.launch { tv?.send(msg("type", "text" to text)) } }
    /** Asks the TV for its music back, to carry on here. */
    fun moveBack() { scope.launch { tv?.send(msg("handback")) } }
}
