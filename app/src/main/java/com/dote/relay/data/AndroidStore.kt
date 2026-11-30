package com.dote.relay.data

import android.content.SharedPreferences

/** The shared code's [Store] backed by SharedPreferences, so phones keep the data they already have. */
class AndroidStore(private val prefs: SharedPreferences) : Store {
    override val all: Map<String, *> get() = prefs.all
    override fun getString(key: String, default: String?) = prefs.getString(key, default)
    override fun getStringSet(key: String, default: Set<String>?): Set<String>? = prefs.getStringSet(key, default)
    override fun getInt(key: String, default: Int) = prefs.getInt(key, default)
    override fun getLong(key: String, default: Long) = prefs.getLong(key, default)
    override fun getBoolean(key: String, default: Boolean) = prefs.getBoolean(key, default)
    override fun edit(): Store.Editor = Editor(prefs.edit())

    private class Editor(private val e: SharedPreferences.Editor) : Store.Editor {
        override fun putString(key: String, value: String?) = apply { e.putString(key, value) }
        override fun putStringSet(key: String, value: Set<String>?) = apply { e.putStringSet(key, value) }
        override fun putInt(key: String, value: Int) = apply { e.putInt(key, value) }
        override fun putLong(key: String, value: Long) = apply { e.putLong(key, value) }
        override fun putBoolean(key: String, value: Boolean) = apply { e.putBoolean(key, value) }
        override fun remove(key: String) = apply { e.remove(key) }
        override fun clear() = apply { e.clear() }
        override fun apply() = e.apply()
    }
}
