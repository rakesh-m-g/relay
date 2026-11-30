package com.dote.relay.ios

import com.dote.relay.data.Files
import com.dote.relay.data.Store
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * The iPhone's settings store: one small JSON file per store, like the Windows app keeps. Each value
 * remembers its type, so an Int comes back as an Int and a Long as a Long.
 *
 * Plain Kotlin with no Apple calls, so it is compiled and tested on Windows too.
 */
class JsonFileStore(private val path: String) : Store {
    private val lock = reentrantLock()
    private val values: MutableMap<String, Any> = load()

    private fun load(): MutableMap<String, Any> = runCatching {
        if (!Files.exists(path)) return@runCatching HashMap()
        val o = Json.parseToJsonElement(Files.readText(path)).jsonObject
        val out = HashMap<String, Any>()
        for ((key, entry) in o) {
            val e = entry.jsonObject
            val type = e["t"]?.jsonPrimitive?.contentOrNull
            val v = e["v"] ?: continue
            out[key] = when (type) {
                "s" -> v.jsonPrimitive.contentOrNull ?: continue
                "set" -> v.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull }.toSet()
                "i" -> v.jsonPrimitive.longOrNull?.toInt() ?: continue
                "l" -> v.jsonPrimitive.longOrNull ?: continue
                "b" -> v.jsonPrimitive.booleanOrNull ?: continue
                else -> continue
            }
        }
        out
    }.getOrDefault(HashMap())

    private fun save() {
        val o = JsonObject(values.mapValues { (_, v) ->
            when (v) {
                is String -> JsonObject(mapOf("t" to JsonPrimitive("s"), "v" to JsonPrimitive(v)))
                is Set<*> -> JsonObject(mapOf("t" to JsonPrimitive("set"), "v" to JsonArray(v.map { JsonPrimitive(it.toString()) })))
                is Int -> JsonObject(mapOf("t" to JsonPrimitive("i"), "v" to JsonPrimitive(v)))
                is Long -> JsonObject(mapOf("t" to JsonPrimitive("l"), "v" to JsonPrimitive(v)))
                is Boolean -> JsonObject(mapOf("t" to JsonPrimitive("b"), "v" to JsonPrimitive(v)))
                else -> JsonObject(mapOf("t" to JsonPrimitive("s"), "v" to JsonPrimitive(v.toString())))
            }
        })
        runCatching { Files.writeText(path, o.toString()) }
    }

    override val all: Map<String, *> get() = lock.withLock { HashMap(values) }
    override fun getString(key: String, default: String?): String? = lock.withLock { values[key] as? String ?: default }
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, default: Set<String>?): Set<String>? = lock.withLock { values[key] as? Set<String> ?: default }
    override fun getInt(key: String, default: Int): Int = lock.withLock { (values[key] as? Number)?.toInt() ?: default }
    override fun getLong(key: String, default: Long): Long = lock.withLock { (values[key] as? Number)?.toLong() ?: default }
    override fun getBoolean(key: String, default: Boolean): Boolean = lock.withLock { values[key] as? Boolean ?: default }

    override fun edit(): Store.Editor = object : Store.Editor {
        private val changes = ArrayList<(MutableMap<String, Any>) -> Unit>()
        override fun putString(key: String, value: String?) = also { changes += { m -> if (value == null) m.remove(key) else m[key] = value } }
        override fun putStringSet(key: String, value: Set<String>?) = also { changes += { m -> if (value == null) m.remove(key) else m[key] = value.toSet() } }
        override fun putInt(key: String, value: Int) = also { changes += { m -> m[key] = value } }
        override fun putLong(key: String, value: Long) = also { changes += { m -> m[key] = value } }
        override fun putBoolean(key: String, value: Boolean) = also { changes += { m -> m[key] = value } }
        override fun remove(key: String) = also { changes += { m -> m.remove(key) } }
        override fun clear() = also { changes += { m -> m.clear() } }
        override fun apply() = lock.withLock {
            changes.forEach { it(values) }
            save()
        }
    }
}
