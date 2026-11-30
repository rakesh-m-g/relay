package com.dote.relay.data

import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.InputDocument
import dev.g000sha256.tdl.dto.InputFileLocal
import dev.g000sha256.tdl.dto.InputMessageDocument
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.SearchMessagesFilterDocument
import kotlinx.coroutines.CoroutineScope
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Everything that syncs, as one value that can be merged and written to a file. */
internal data class Snapshot(
    val likes: Set<String>,
    val follows: Map<String, String>,
    val playlists: List<Playlist>,
    /** When an item was last added, by "kind:key". */
    val stamps: Map<String, Long>,
    /** When an item was last removed, by "kind:key". */
    val tombs: Map<String, Long>,
    val artistPlays: Map<String, Int>,
    val songPlays: Map<String, Int>,
) {
    /** The parts that matter, without times, to tell whether anything really changed. */
    fun content() = listOf(likes.sorted(), follows.entries.sortedBy { it.key }.map { it.key to it.value }, playlists.sortedBy { it.id }.map { listOf(it.id, it.name, it.songs) })

    fun toJson(): String = jsonOf(
        "v" to 1,
        "likes" to likes.toList(),
        "follows" to follows,
        "playlists" to playlists.map { p -> jsonOf("id" to p.id, "name" to p.name, "updated" to p.updated, "songs" to p.songs) },
        "stamps" to stamps,
        "tombs" to tombs,
        "artistPlays" to artistPlays,
        "songPlays" to songPlays,
    ).toString()

    companion object {
        fun fromJson(json: String): Snapshot {
            val o = parseObject(json) ?: error("Not a Relay sync file")
            return Snapshot(
                likes = o.arr("likes").strings().toSet(),
                follows = o.obj("follows").texts(),
                playlists = o.arr("playlists").objects().map { p -> Playlist(p.str("id"), p.str("name"), p.arr("songs").strings(), p.long("updated")) },
                stamps = o.obj("stamps").longs(),
                tombs = o.obj("tombs").longs(),
                artistPlays = o.obj("artistPlays").ints(),
                songPlays = o.obj("songPlays").ints(),
            )
        }
    }
}

/**
 * Merges two devices' libraries. For each like, follow and playlist the newest action wins: an item
 * added after it was removed comes back, one removed after it was added stays gone. Items with no
 * recorded time count as added at the very start, so any removal outranks them.
 */
internal fun merge(a: Snapshot, b: Snapshot?): Snapshot {
    if (b == null) return a
    val stamps = (a.stamps.keys + b.stamps.keys).associateWith { maxOf(a.stamps[it] ?: 0, b.stamps[it] ?: 0) }
    val tombs = (a.tombs.keys + b.tombs.keys).associateWith { maxOf(a.tombs[it] ?: 0, b.tombs[it] ?: 0) }
    fun keep(key: String, inA: Boolean, inB: Boolean, addedAt: Long = 0): Boolean {
        val added = maxOf(stamps[key] ?: 0, if (inA || inB) 1 else 0, addedAt)
        return added > (tombs[key] ?: 0)
    }
    val likes = (a.likes + b.likes + stamps.keys.filter { it.startsWith("like:") }.map { it.removePrefix("like:") })
        .filter { keep("like:$it", it in a.likes, it in b.likes) }.toSet()
    val followNames = b.follows + a.follows
    val follows = (followNames.keys + stamps.keys.filter { it.startsWith("follow:") }.map { it.removePrefix("follow:") })
        .filter { keep("follow:$it", it in a.follows, it in b.follows) }
        .associateWith { followNames[it] ?: it }
    val byId = (a.playlists + b.playlists).groupBy { it.id }.mapValues { (_, copies) -> copies.maxBy { it.updated } }
    val playlists = byId.values.filter { keep("playlist:${it.id}", true, true, it.updated) }
    val artistPlays = (a.artistPlays.keys + b.artistPlays.keys).associateWith { maxOf(a.artistPlays[it] ?: 0, b.artistPlays[it] ?: 0) }
    val songPlays = (a.songPlays.keys + b.songPlays.keys).associateWith { maxOf(a.songPlays[it] ?: 0, b.songPlays[it] ?: 0) }
    return Snapshot(likes, follows, playlists, stamps, tombs, artistPlays, songPlays)
}

/**
 * Keeps likes, followed artists, playlists and play counts the same on every phone signed in to the
 * same Telegram account. The library is saved as a small file in the account's Saved Messages,
 * which only the account owner can see. Each sync reads the newest file, merges it with this
 * phone's library, and posts the result, removing the older file.
 */
object Sync {
    private const val FILE = "relay-sync.json"
    private const val TAG = "relay-sync"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private lateinit var prefs: Store
    private lateinit var dir: String
    private val guard = SynchronizedObject()
    private var pending: Job? = null

    private val stamps = HashMap<String, Long>()
    private val tombs = HashMap<String, Long>()

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _lastSync = MutableStateFlow(0L)
    val lastSync: StateFlow<Long> = _lastSync.asStateFlow()

    private val _status = MutableStateFlow<String?>(null)
    /** "Syncing…", an error, or null when idle. */
    val status: StateFlow<String?> = _status.asStateFlow()

    fun init() {
        prefs = Platform.store("relay.sync")
        dir = Files.dir(Files.join(Platform.cacheDir, "sync"))
        _enabled.value = prefs.getBoolean("enabled", true)
        _lastSync.value = prefs.getLong("last", 0L)
        stamps.putAll(parseObject(prefs.getString("stamps", "{}")).longs())
        tombs.putAll(parseObject(prefs.getString("tombs", "{}")).longs())
    }

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        prefs.edit().putBoolean("enabled", on).apply()
        if (on) soon(0)
    }

    /** Records that something was added or removed here, so the merge knows which side is newer. */
    fun mark(kind: String, key: String, present: Boolean) {
        val k = "$kind:$key"
        val now = nowMs()
        synchronized(guard) { if (present) stamps[k] = now else tombs[k] = now }
        saveMarks()
        changed()
    }

    /** Something synced changed here; send it after a short pause so a burst of edits goes as one. */
    fun changed() {
        prefs.edit().putBoolean("dirty", true).apply()
        soon(10_000)
    }

    fun soon(delayMs: Long) {
        if (!_enabled.value) return
        pending?.cancel()
        pending = scope.launch {
            delay(delayMs)
            runCatching { syncNow() }
        }
    }

    private fun saveMarks() = synchronized(guard) {
        prefs.edit().putString("stamps", toJson(stamps).toString()).putString("tombs", toJson(tombs).toString()).apply()
    }

    private fun local(): Snapshot = synchronized(guard) {
        Snapshot(
            likes = Likes.ids.value,
            follows = Follows.artists.value,
            playlists = Playlists.all.value,
            stamps = HashMap(stamps),
            tombs = HashMap(tombs),
            artistPlays = History.artistPlays.value,
            songPlays = History.songPlays.value,
        )
    }

    suspend fun syncNow() = lock.withLock {
        if (!_enabled.value) return@withLock
        _status.value = "Syncing…"
        runCatching {
            val td = Telegram.client
            val saved = Library.savedMessages() ?: error("Saved Messages isn't available")
            val found = td.searchChatMessages(
                chatId = saved.id, topicId = null, query = TAG, senderId = null,
                fromMessageId = 0, offset = 0, limit = 20, filter = SearchMessagesFilterDocument(),
            ).value().messages.filter { (it.content as? MessageDocument)?.document?.fileName == FILE }.sortedByDescending { it.date }

            val remote = found.firstOrNull()?.let { message ->
                val doc = (message.content as MessageDocument).document.document
                val file = td.downloadFile(fileId = doc.id, priority = 16, offset = 0, limit = 0, synchronous = true).value()
                runCatching { Snapshot.fromJson(Files.readText(file.local.path)) }.getOrNull()
            }
            val mine = local()
            val merged = merge(mine, remote)

            // Bring this phone up to date without recording the changes as new local edits.
            Likes.replace(merged.likes)
            Follows.replace(merged.follows)
            Playlists.replace(merged.playlists)
            History.mergeCounts(merged.artistPlays, merged.songPlays)
            synchronized(guard) {
                stamps.clear(); stamps.putAll(merged.stamps)
                tombs.clear(); tombs.putAll(merged.tombs)
            }
            saveMarks()

            val dirty = prefs.getBoolean("dirty", false)
            if (remote == null || dirty || merged.content() != remote.content()) {
                val out = Files.absolute(Files.join(dir, FILE)).also { Files.writeText(it, merged.toJson()) }
                td.sendMessage(
                    saved.id, null, null, null, null,
                    InputMessageDocument(
                        InputDocument(InputFileLocal(out), null, true),
                        FormattedText("Relay library ($TAG). Keep this message: it syncs your playlists, likes and artists to your other phones.", emptyArray()),
                    ),
                ).value()
                // Older copies are no longer needed once the new one is posted.
                if (found.isNotEmpty()) td.deleteMessages(saved.id, found.map { it.id }.toLongArray(), true)
            } else if (found.size > 1) {
                td.deleteMessages(saved.id, found.drop(1).map { it.id }.toLongArray(), true)
            }
            val now = nowMs()
            prefs.edit().putBoolean("dirty", false).putLong("last", now).apply()
            _lastSync.value = now
        }.onFailure { _status.value = "Couldn't sync: ${it.message}" }.onSuccess { _status.value = null }
    }
}
