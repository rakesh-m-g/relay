package com.dote.relay.data

import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A playlist keeps "chat:message" keys, so songs are read back from Telegram and never copied. */
data class Playlist(val id: String, val name: String, val songs: List<String>, val updated: Long)

object Playlists {
    private lateinit var prefs: Store
    private val _all = MutableStateFlow<List<Playlist>>(emptyList())
    val all: StateFlow<List<Playlist>> = _all.asStateFlow()

    fun init() {
        prefs = Platform.store("relay.playlists")
        _all.value = parseArray(prefs.getString("all", "[]")).objects().map { o ->
            Playlist(o.str("id"), o.str("name"), o.arr("songs").strings(), o.long("updated"))
        }
    }

    fun get(id: String): Playlist? = _all.value.firstOrNull { it.id == id }

    fun contains(playlist: Playlist, song: Song) = History.key(song) in playlist.songs

    @OptIn(ExperimentalUuidApi::class)
    fun create(name: String, songs: List<Song> = emptyList()): Playlist {
        val playlist = Playlist(Uuid.random().toString(), name.trim().ifBlank { "My playlist #${_all.value.size + 1}" }, songs.map(History::key).distinct(), now())
        change { it + playlist }
        return playlist
    }

    fun rename(id: String, name: String) = edit(id) { it.copy(name = name.trim().ifBlank { it.name }) }

    fun delete(id: String) {
        change { list -> list.filterNot { it.id == id } }
        Sync.mark("playlist", id, false)
    }

    /** Takes the merged playlists from a sync, without counting it as a new change. */
    fun replace(playlists: List<Playlist>) {
        if (playlists.toSet() == _all.value.toSet()) return
        _all.value = playlists
        save()
    }

    fun add(id: String, songs: List<Song>) = edit(id) { p -> p.copy(songs = (p.songs + songs.map(History::key)).distinct()) }

    fun remove(id: String, song: Song) = edit(id) { p -> p.copy(songs = p.songs - History.key(song)) }

    fun toggle(id: String, song: Song) {
        val p = get(id) ?: return
        if (contains(p, song)) remove(id, song) else add(id, listOf(song))
    }

    private fun now() = nowMs()

    private fun edit(id: String, block: (Playlist) -> Playlist) =
        change { list -> list.map { if (it.id == id) block(it).copy(updated = now()) else it } }

    private fun change(block: (List<Playlist>) -> List<Playlist>) {
        _all.update(block)
        save()
        Sync.changed()
    }

    private fun save() {
        val array = toJson(_all.value.map { p -> jsonOf("id" to p.id, "name" to p.name, "updated" to p.updated, "songs" to p.songs) })
        prefs.edit().putString("all", array.toString()).apply()
    }
}

/** Artists the listener follows. They are listed in the Library and lift recommendations. */
object Follows {
    private lateinit var prefs: Store
    private val _artists = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Artist key to display name. */
    val artists: StateFlow<Map<String, String>> = _artists.asStateFlow()

    fun init() {
        prefs = Platform.store("relay.follows")
        _artists.value = prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
    }

    fun toggle(key: String, name: String) {
        if (key in _artists.value) {
            _artists.update { it - key }
            prefs.edit().remove(key).apply()
        } else {
            _artists.update { it + (key to name) }
            prefs.edit().putString(key, name).apply()
        }
        Sync.mark("follow", key, key in _artists.value)
    }

    fun replace(artists: Map<String, String>) {
        if (artists == _artists.value) return
        _artists.value = artists
        prefs.edit().clear().apply { artists.forEach { (k, v) -> putString(k, v) } }.apply()
    }
}

/** Something the listener opened: liked songs, a playlist, an artist, a mix or a chat. */
data class Visit(val kind: String, val id: String, val title: String, val at: Long)

/** Places opened recently, newest first. Home's shortcut grid and the Library's Recents order use them. */
object Recents {
    const val LIKED = "liked"
    const val PLAYLIST = "playlist"
    const val ARTIST = "artist"
    const val MIX = "mix"
    const val CHAT = "chat"

    private lateinit var prefs: Store
    private val _visits = MutableStateFlow<List<Visit>>(emptyList())
    val visits: StateFlow<List<Visit>> = _visits.asStateFlow()

    fun init() {
        prefs = Platform.store("relay.recents")
        _visits.value = parseArray(prefs.getString("visits", "[]")).objects().map { o ->
            Visit(o.str("kind"), o.str("id"), o.str("title"), o.long("at"))
        }
    }

    fun record(kind: String, id: String, title: String) {
        _visits.update { list -> (listOf(Visit(kind, id, title, nowMs())) + list.filterNot { it.kind == kind && it.id == id }).take(40) }
        save()
    }

    fun forget(kind: String, id: String) {
        _visits.update { list -> list.filterNot { it.kind == kind && it.id == id } }
        save()
    }

    fun clear() {
        _visits.value = emptyList()
        save()
    }

    fun lastOpened(kind: String, id: String): Long = _visits.value.firstOrNull { it.kind == kind && it.id == id }?.at ?: 0L

    private fun save() {
        val array = toJson(_visits.value.map { jsonOf("kind" to it.kind, "id" to it.id, "title" to it.title, "at" to it.at) })
        prefs.edit().putString("visits", array.toString()).apply()
    }
}

/**
 * Where Relay looks for music. With nothing chosen it searches every chat; otherwise only the chosen
 * Telegram folders and chats, so other chats are never read for audio.
 */
object Sources {
    private lateinit var prefs: Store

    private val _folders = MutableStateFlow<Set<Int>>(emptySet())
    val folders: StateFlow<Set<Int>> = _folders.asStateFlow()

    private val _chats = MutableStateFlow<Set<Long>>(emptySet())
    val chats: StateFlow<Set<Long>> = _chats.asStateFlow()

    val everything: Boolean get() = _folders.value.isEmpty() && _chats.value.isEmpty()

    fun init() {
        prefs = Platform.store("relay.sources")
        _folders.value = prefs.getStringSet("folders", emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()
        _chats.value = prefs.getStringSet("chats", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    }

    fun toggleFolder(id: Int) {
        _folders.update { if (id in it) it - id else it + id }
        save()
    }

    fun toggleChat(id: Long) {
        _chats.update { if (id in it) it - id else it + id }
        save()
    }

    fun useEverything() {
        _folders.value = emptySet()
        _chats.value = emptySet()
        save()
    }

    private fun save() {
        prefs.edit()
            .putStringSet("folders", _folders.value.map(Int::toString).toSet())
            .putStringSet("chats", _chats.value.map(Long::toString).toSet())
            .apply()
    }
}

/** A generated playlist: a Daily Mix built around one artist, or the Discover mix of recommendations. */
class Mix(val id: String, val title: String, val description: String, val songs: List<Song>, val cover: Artist?, val number: Int)
