package com.dote.relay.desktop

import com.dote.relay.data.Store
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * The desktop's [Store]: one small JSON file per store under %APPDATA%\Relay\prefs. Writes go to a
 * temporary file first and replace the old one, so a crash never leaves half a file.
 */
class FileStore(private val file: File) : Store {
    private val values = LinkedHashMap<String, Any?>()

    init {
        runCatching {
            if (file.exists()) {
                val o = JSONObject(file.readText())
                for (key in o.keys()) values[key] = when (val v = o.get(key)) {
                    is JSONArray -> (0 until v.length()).map(v::getString).toSet()
                    JSONObject.NULL -> null
                    else -> v
                }
            }
        }
    }

    override val all: Map<String, *> get() = synchronized(values) { HashMap(values) }
    override fun getString(key: String, default: String?) = synchronized(values) { values[key] as? String ?: default }
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, default: Set<String>?) = synchronized(values) { values[key] as? Set<String> ?: default }
    override fun getInt(key: String, default: Int) = synchronized(values) { (values[key] as? Number)?.toInt() ?: default }
    override fun getLong(key: String, default: Long) = synchronized(values) { (values[key] as? Number)?.toLong() ?: default }
    override fun getBoolean(key: String, default: Boolean) = synchronized(values) { values[key] as? Boolean ?: default }
    override fun edit(): Store.Editor = Editor()

    private fun save() {
        val o = JSONObject()
        synchronized(values) {
            values.forEach { (k, v) -> o.put(k, if (v is Set<*>) JSONArray(v.toList()) else v ?: JSONObject.NULL) }
        }
        file.parentFile.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(o.toString())
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
    }

    private inner class Editor : Store.Editor {
        private val changes = ArrayList<(MutableMap<String, Any?>) -> Unit>()
        private fun change(block: (MutableMap<String, Any?>) -> Unit) = apply { changes += block }

        override fun putString(key: String, value: String?) = change { it[key] = value }
        override fun putStringSet(key: String, value: Set<String>?) = change { it[key] = value?.toSet() }
        override fun putInt(key: String, value: Int) = change { it[key] = value }
        override fun putLong(key: String, value: Long) = change { it[key] = value }
        override fun putBoolean(key: String, value: Boolean) = change { it[key] = value }
        override fun remove(key: String) = change { it.remove(key) }
        // As on Android, clear() empties the store before this editor's puts, whatever the call order.
        override fun clear() = apply { changes.add(0) { it.clear() } }

        override fun apply() {
            synchronized(this@FileStore) {
                synchronized(values) { changes.forEach { it(values) } }
                save()
            }
        }
    }
}
