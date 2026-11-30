package com.dote.relay.data

import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.io.writeString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/*
 * Small pieces the shared code needs that Java gives the phone and Windows apps but an iPhone
 * doesn't have: the time, a map several threads can use, files, JSON and URL encoding. Written
 * once here, so the same code runs on Android, Windows and iOS.
 */

/** Milliseconds since 1970, like System.currentTimeMillis(). */
@OptIn(ExperimentalTime::class)
fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

/** Like Java's Map.merge: puts [value], or combines it with what is there. */
inline fun <K, V> MutableMap<K, V>.mergeValue(key: K, value: V, combine: (V, V) -> V) {
    val old = this[key]
    this[key] = if (old == null) value else combine(old, value)
}

/** A map that several threads can read and write at once. */
class SafeMap<K, V> {
    private val lock = reentrantLock()
    private val map = HashMap<K, V>()

    operator fun get(key: K): V? = lock.withLock { map[key] }
    operator fun set(key: K, value: V) = lock.withLock { map[key] = value }
    operator fun contains(key: K): Boolean = lock.withLock { key in map }
    fun remove(key: K): V? = lock.withLock { map.remove(key) }
    fun clear() = lock.withLock { map.clear() }
    val size: Int get() = lock.withLock { map.size }
    fun values(): List<V> = lock.withLock { map.values.toList() }
}

/** A set that several threads can use at once. */
class SafeSet<T> {
    private val lock = reentrantLock()
    private val set = HashSet<T>()

    fun add(value: T): Boolean = lock.withLock { set.add(value) }
    operator fun contains(value: T): Boolean = lock.withLock { value in set }
    fun remove(value: T): Boolean = lock.withLock { set.remove(value) }
    fun clear() = lock.withLock { set.clear() }
}

/** Files by path, through kotlinx-io, which works the same on every platform. */
object Files {
    fun join(dir: String, name: String): String = Path(dir, name).toString()

    /** Makes the folder and any missing parents; returns its path. */
    fun dir(path: String): String {
        runCatching { SystemFileSystem.createDirectories(Path(path)) }
        return path
    }

    fun exists(path: String): Boolean = SystemFileSystem.exists(Path(path))

    fun size(path: String): Long = SystemFileSystem.metadataOrNull(Path(path))?.size ?: 0L

    fun readText(path: String): String = SystemFileSystem.source(Path(path)).buffered().use { it.readString() }

    fun writeText(path: String, text: String) = SystemFileSystem.sink(Path(path)).buffered().use { it.writeString(text) }

    fun delete(path: String) {
        runCatching { SystemFileSystem.delete(Path(path), mustExist = false) }
    }

    /** The full path, as TDLib wants it. */
    fun absolute(path: String): String = runCatching { SystemFileSystem.resolve(Path(path)).toString() }.getOrDefault(path)
}

/** Percent-encodes [s] for a URL query, the way URLEncoder does (spaces become +). */
fun urlEncode(s: String): String = buildString {
    for (b in s.encodeToByteArray()) {
        val c = b.toInt() and 0xFF
        when {
            c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code || c == '-'.code || c == '_'.code || c == '.'.code || c == '*'.code -> append(c.toChar())
            c == ' '.code -> append('+')
            else -> {
                append('%')
                append("0123456789ABCDEF"[c shr 4])
                append("0123456789ABCDEF"[c and 0xF])
            }
        }
    }
}

// ---- JSON ----

internal val JsonFormat = Json { ignoreUnknownKeys = true }

/** Builds JSON from plain values: strings, numbers, booleans, null, lists, sets and maps. */
internal fun toJson(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is JsonElement -> value
    is String -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to toJson(v) })
    is Iterable<*> -> JsonArray(value.map(::toJson))
    is Array<*> -> JsonArray(value.map(::toJson))
    else -> JsonPrimitive(value.toString())
}

internal fun jsonOf(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(pairs.associate { (k, v) -> k to toJson(v) })

internal fun parseObject(text: String?): JsonObject? = runCatching { JsonFormat.parseToJsonElement(text ?: return null) as? JsonObject }.getOrNull()
internal fun parseArray(text: String?): JsonArray? = runCatching { JsonFormat.parseToJsonElement(text ?: return null) as? JsonArray }.getOrNull()

private fun JsonElement?.prim(): JsonPrimitive? = this as? JsonPrimitive

/** A string value; JSON null and missing keys read as empty. */
internal fun JsonObject.str(key: String): String = this[key].prim()?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
internal fun JsonObject.long(key: String): Long = this[key].prim()?.let { it.longOrNull ?: it.doubleOrNull?.toLong() } ?: 0L
internal fun JsonObject.int(key: String): Int = long(key).toInt()
internal fun JsonObject.double(key: String): Double = this[key].prim()?.doubleOrNull ?: 0.0
internal fun JsonObject.bool(key: String): Boolean = this[key].prim()?.booleanOrNull ?: false
internal fun JsonObject.isNull(key: String): Boolean = this[key] == null || this[key] is JsonNull
internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

internal fun JsonArray?.strings(): List<String> = this?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
internal fun JsonArray?.objects(): List<JsonObject> = this?.mapNotNull { it as? JsonObject }.orEmpty()
internal fun JsonObject?.longs(): Map<String, Long> = this?.keys?.associateWith { this.long(it) }.orEmpty()
internal fun JsonObject?.ints(): Map<String, Int> = this?.keys?.associateWith { this.int(it) }.orEmpty()
internal fun JsonObject?.texts(): Map<String, String> = this?.keys?.associateWith { this.str(it) }.orEmpty()
