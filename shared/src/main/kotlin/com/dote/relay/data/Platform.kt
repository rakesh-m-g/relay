package com.dote.relay.data

/** A small key-value store, the part of Android's SharedPreferences the shared code uses. */
interface Store {
    val all: Map<String, *>
    fun getString(key: String, default: String?): String?
    fun getStringSet(key: String, default: Set<String>?): Set<String>?
    fun getInt(key: String, default: Int): Int
    fun getLong(key: String, default: Long): Long
    fun getBoolean(key: String, default: Boolean): Boolean
    fun edit(): Editor

    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putStringSet(key: String, value: Set<String>?): Editor
        fun putInt(key: String, value: Int): Editor
        fun putLong(key: String, value: Long): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun remove(key: String): Editor
        fun clear(): Editor
        fun apply()
    }
}

/**
 * What the shared code needs from the device it runs on. The Android app and the desktop app each
 * fill this in before anything else starts.
 */
object Platform {
    /** Opens the named store, such as "relay.likes". */
    lateinit var store: (name: String) -> Store
    /** Kept until the user signs out: TDLib's database. A folder path. */
    lateinit var filesDir: String
    /** May be cleared at any time: downloads, lyrics, sync files. A folder path. */
    lateinit var cacheDir: String

    var appVersion: String = "0.1.0"
    var deviceModel: String = ""
    var systemVersion: String = ""
    /** "Android music player", "Windows music player" or "iPhone music player", sent to LRCLIB. */
    var kind: String = "music player"
    /** API ID and hash built into this copy, if any. */
    var builtInKeys: Pair<Int, String>? = null
    /**
     * Splits accented letters into the letter and its accent (Unicode NFD), so matching can drop the
     * accents: "café" matches "cafe". Java's Normalizer on Android and Windows, Foundation on iPhone.
     */
    var foldAccents: (String) -> String = { it }
    /**
     * Fetches [url] and returns the body, or null when the answer isn't 200. Blocks, so call it off
     * the main thread. Used for lyrics. HttpURLConnection on Android and Windows, NSURLSession on iPhone.
     */
    var httpGet: (url: String, userAgent: String) -> String? = { _, _ -> null }
}
