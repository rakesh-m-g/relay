package com.dote.relay.cinema

import android.util.Log
import com.dote.relay.data.Library
import com.dote.relay.data.Sync
import com.dote.relay.data.Telegram
import com.dote.relay.data.value
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.InputDocument
import dev.g000sha256.tdl.dto.InputFileLocal
import dev.g000sha256.tdl.dto.InputMessageDocument
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.SearchMessagesFilterDocument
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keeps where each film was left off, what was watched and My List the same on every device
 * signed in to the account, for every viewer. Like the music library sync, it is one small file in
 * Saved Messages: each sync reads the newest copy, merges it with this phone's, and posts the result
 * when anything differs. Stop a film on the phone and it resumes at the same second elsewhere.
 */
object MovieSync {
    private const val FILE = "relay-watching.json"
    private const val TAG = "relay-watching"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var pending: Job? = null
    private lateinit var dir: File

    fun init(context: android.content.Context) {
        dir = File(context.cacheDir, "sync").apply { mkdirs() }
        Watching.onChange = { soon(12_000) }
    }

    /** Syncs after [delayMs]; a newer request replaces an older one, so a burst of edits goes as one. */
    fun soon(delayMs: Long = 1_500) {
        if (!Sync.enabled.value) return
        pending?.cancel()
        pending = scope.launch {
            delay(delayMs)
            runCatching { syncNow() }.onFailure { Log.w(TAG, "sync failed", it) }
        }
    }

    // ---- File format ----

    private fun encode(viewers: List<Watching.Viewer>, all: Map<String, Watching.ViewerData>): String {
        val data = JSONObject()
        all.forEach { (id, d) ->
            data.put(
                id,
                JSONObject()
                    .put("p", JSONObject().apply { d.positions.forEach { (k, v) -> put(k, JSONArray().put(v.first).put(v.second).put(v.third)) } })
                    .put("w", JSONObject(d.watched as Map<*, *>))
                    .put("l", JSONArray(d.list))
                    .put("la", JSONObject(d.listAdded as Map<*, *>))
                    .put("lr", JSONObject(d.listRemoved as Map<*, *>)),
            )
        }
        return JSONObject()
            .put("v", 1)
            .put("viewers", JSONArray().apply { viewers.forEach { put(JSONArray().put(it.id).put(it.name)) } })
            .put("data", data)
            .toString()
    }

    private fun JSONObject?.longs(): Map<String, Long> = this?.keys()?.asSequence()?.associateWith { getLong(it) }.orEmpty()

    private fun decode(json: String): Pair<List<Watching.Viewer>, Map<String, Watching.ViewerData>> {
        val o = JSONObject(json)
        val viewers = o.optJSONArray("viewers")?.let { a -> (0 until a.length()).map { a.getJSONArray(it) }.map { Watching.Viewer(it.getString(0), it.getString(1)) } }.orEmpty()
        val data = o.optJSONObject("data")
        val all = data?.keys()?.asSequence()?.associateWith { id ->
            val d = data.getJSONObject(id)
            val p = d.optJSONObject("p")
            Watching.ViewerData(
                positions = p?.keys()?.asSequence()?.associateWith { k -> p.getJSONArray(k).let { Triple(it.getLong(0), it.getLong(1), it.getLong(2)) } }.orEmpty(),
                watched = d.optJSONObject("w").longs(),
                list = d.optJSONArray("l")?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty(),
                listAdded = d.optJSONObject("la").longs(),
                listRemoved = d.optJSONObject("lr").longs(),
            )
        }.orEmpty()
        return viewers to all
    }

    /** The newest action wins: a later position beats an earlier one, finishing beats both. */
    internal fun merge(a: Watching.ViewerData, b: Watching.ViewerData?): Watching.ViewerData {
        if (b == null) return a
        fun maxMap(x: Map<String, Long>, y: Map<String, Long>) = (x.keys + y.keys).associateWith { maxOf(x[it] ?: 0, y[it] ?: 0) }
        val watched = maxMap(a.watched, b.watched)
        val positions = (a.positions.keys + b.positions.keys).mapNotNull { k ->
            val pick = listOfNotNull(a.positions[k], b.positions[k]).maxBy { it.third }
            if ((watched[k] ?: -1) >= pick.third) null else k to pick
        }.toMap()
        val added = maxMap(a.listAdded, b.listAdded)
        val removed = maxMap(a.listRemoved, b.listRemoved)
        val listKeys = (a.list + b.list + added.keys).distinct().filter { k ->
            val addedAt = maxOf(added[k] ?: 0, if (k in a.list || k in b.list) 1 else 0)
            addedAt > (removed[k] ?: 0)
        }
        val list = listKeys.sortedByDescending { added[it] ?: 0 }
        return Watching.ViewerData(positions, watched, list, added, removed)
    }

    suspend fun syncNow() = lock.withLock {
        if (!Sync.enabled.value) return@withLock
        val td = Telegram.client
        val saved = Library.savedMessages() ?: return@withLock
        val found = td.searchChatMessages(
            chatId = saved.id, topicId = null, query = TAG, senderId = null,
            fromMessageId = 0, offset = 0, limit = 20, filter = SearchMessagesFilterDocument(),
        ).value().messages.filter { (it.content as? MessageDocument)?.document?.fileName == FILE }.sortedByDescending { it.date }

        val remote = found.firstOrNull()?.let { message ->
            val doc = (message.content as MessageDocument).document.document
            val file = td.downloadFile(fileId = doc.id, priority = 16, offset = 0, limit = 0, synchronous = true).value()
            runCatching { decode(File(file.local.path).readText()) }.getOrNull()
        }

        val localViewers = Watching.viewers.value
        val viewers = (localViewers + remote?.first.orEmpty()).distinctBy { it.id }
        val merged = viewers.associate { v -> v.id to merge(Watching.read(v.id), remote?.second?.get(v.id)) }
        if (viewers.size != localViewers.size) Watching.setViewers(viewers)
        merged.forEach { (id, d) -> Watching.write(id, d) }

        val out = encode(viewers, merged)
        val same = remote != null && encode(remote.first.ifEmpty { viewers }, remote.second) == out
        if (!same) {
            val f = File(dir, FILE).apply { writeText(out) }
            td.sendMessage(
                saved.id, null, null, null, null,
                InputMessageDocument(
                    InputDocument(InputFileLocal(f.absolutePath), null, true),
                    FormattedText("Relay watching ($TAG). Keep this message: it lets you resume films on your other devices.", emptyArray()),
                ),
            ).value()
            if (found.isNotEmpty()) td.deleteMessages(saved.id, found.map { it.id }.toLongArray(), true)
        } else if (found.size > 1) {
            td.deleteMessages(saved.id, found.drop(1).map { it.id }.toLongArray(), true)
        }
    }
}
