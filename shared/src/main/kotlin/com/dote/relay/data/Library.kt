package com.dote.relay.data

import dev.g000sha256.tdl.dto.Audio
import dev.g000sha256.tdl.dto.ChatList
import dev.g000sha256.tdl.dto.ChatListFolder
import dev.g000sha256.tdl.dto.ChatListMain
import dev.g000sha256.tdl.dto.FileTypeAudio
import dev.g000sha256.tdl.dto.FileTypeDocument
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageAudio
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.SearchMessagesFilter
import dev.g000sha256.tdl.dto.SearchMessagesFilterAudio
import dev.g000sha256.tdl.dto.SearchMessagesFilterDocument
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** One playable message. Two songs are the same when they are the same message. */
class Song(
    val chatId: Long,
    val messageId: Long,
    val fileId: Int,
    val title: String,
    val artist: String,
    val durationSeconds: Int,
    val miniThumbnail: ByteArray?,
    val thumbnailFileId: Int?,
    val date: Int,
    val sizeBytes: Long = 0,
    /** Lowercase file extension or MIME subtype, such as "mp3" or "flac". */
    val format: String = "",
) {
    val id: String get() = "$chatId:$messageId:$fileId"
    override fun equals(other: Any?) = other is Song && other.id == id
    override fun hashCode() = id.hashCode()

    /** Average bitrate from size and length, or 0 when either is unknown. */
    val kbps: Int get() = if (durationSeconds > 0 && sizeBytes > 0) (sizeBytes * 8 / 1000 / durationSeconds).toInt() else 0

    val quality: Quality get() = when {
        format in LOSSLESS -> Quality.Lossless
        kbps >= 256 -> Quality.High
        kbps >= 150 -> Quality.Normal
        kbps > 0 -> Quality.Low
        else -> Quality.Unknown
    }

    private companion object {
        val LOSSLESS = setOf("flac", "x-flac", "alac", "wav", "x-wav", "aiff", "ape")
    }
}

enum class Quality { Lossless, High, Normal, Low, Unknown }

class ChatSource(
    val id: Long,
    val title: String,
    val miniPhoto: ByteArray?,
    val photoFileId: Int?,
)

/** Where a chat's listing has got to. One cursor per filter, because they page separately. */
data class ChatCursor(
    val audioFrom: Long = 0,
    val documentFrom: Long = 0,
    val audioDone: Boolean = false,
    val documentDone: Boolean = false,
) {
    val done: Boolean get() = audioDone && documentDone
}

class ChatPage(val songs: List<Song>, val cursor: ChatCursor)

object Library {
    private const val PAGE = 50
    private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma", "alac")

    private val known = SafeMap<String, Song>()
    private val byKey = SafeMap<String, Song>()
    private val chatCache = SafeMap<Long, ChatSource>()

    private val _recent = MutableStateFlow<List<Song>>(emptyList())
    val recent: StateFlow<List<Song>> = _recent.asStateFlow()

    /** Every song found so far across all chats. Artists and recommendations are built from this. */
    private val _all = MutableStateFlow<List<Song>>(emptyList())
    val all: StateFlow<List<Song>> = _all.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var indexJob: Job? = null
    private var indexed = false
    private val _indexing = MutableStateFlow(false)
    val indexing: StateFlow<Boolean> = _indexing.asStateFlow()

    fun song(id: String): Song? = known[id]

    fun clear() {
        indexJob?.cancel()
        indexed = false
        _indexing.value = false
        known.clear()
        byKey.clear()
        _me.value = null
        chatCache.clear()
        _recent.value = emptyList()
        _all.value = emptyList()
    }

    /** Builds the full index once per session, outside any screen so leaving a screen does not stop it. */
    fun startIndexing(force: Boolean = false) {
        if (indexJob?.isActive == true || (indexed && !force)) return
        indexJob = scope.launch {
            _indexing.value = true
            runCatching { refreshAll() }.onSuccess { indexed = true }
            _indexing.value = false
        }
    }

    private fun addToAll(songs: List<Song>) {
        if (songs.isEmpty()) return
        _all.update { (it + songs).distinct().let(::bestCopies).sortedByDescending { song -> song.date } }
    }

    /** Lets songs rebuilt elsewhere, such as offline downloads, be found by id. */
    fun adopt(songs: List<Song>) {
        songs.forEach { known[it.id] = it; byKey[History.key(it)] = it }
    }

    /**
     * Channels often post the same song more than once. Copies with the same title, artist and length
     * collapse to the best one: lossless first, then the highest bitrate, then the newest.
     * Songs without a known artist or length are never merged, since their names say too little.
     */
    internal fun bestCopies(songs: List<Song>): List<Song> {
        val out = ArrayList<Song>(songs.size)
        songs.groupBy { s ->
            val artist = Music.artistNames(s).firstOrNull()
            if (artist == null || s.durationSeconds <= 0) "id:" + s.id else Matcher.norm(s.title) + "|" + Matcher.norm(artist)
        }.forEach { (key, group) ->
            if (key.startsWith("id:") || group.size == 1) { out.addAll(group); return@forEach }
            val ranked = group.sortedWith(
                compareByDescending<Song> { it.quality == Quality.Lossless }.thenByDescending { it.kbps }.thenByDescending { it.date },
            )
            val kept = ArrayList<Song>()
            for (s in ranked) if (kept.none { abs(it.durationSeconds - s.durationSeconds) <= 4 }) kept.add(s)
            out.addAll(kept)
        }
        return out
    }

    /** Turns a message into a song, or null when it is not audio or must not be saved. */
    private fun toSong(message: Message): Song? {
        // Respects a chat's "restrict saving" setting and self-destructing media.
        if (!message.canBeSaved || message.selfDestructType != null) return null
        if (message.sendingState != null || message.schedulingState != null) return null
        val song = when (val content = message.content) {
            is MessageAudio -> fromAudio(message, content.audio)
            is MessageDocument -> {
                val doc = content.document
                val extension = doc.fileName.substringAfterLast('.', "").lowercase()
                if (!doc.mimeType.startsWith("audio/") && extension !in AUDIO_EXTENSIONS) return null
                val (artist, title) = splitName(doc.fileName)
                Song(
                    chatId = message.chatId,
                    messageId = message.id,
                    fileId = doc.document.id,
                    title = title,
                    artist = artist,
                    durationSeconds = 0,
                    miniThumbnail = doc.minithumbnail?.data,
                    thumbnailFileId = doc.thumbnail?.file?.id,
                    date = message.date,
                    sizeBytes = doc.document.size.takeIf { it > 0 } ?: doc.document.expectedSize,
                    format = extension.ifBlank { doc.mimeType.substringAfter('/').lowercase() },
                )
            }
            else -> return null
        }
        known[song.id] = song
        byKey[History.key(song)] = song
        return song
    }

    private fun fromAudio(message: Message, audio: Audio): Song {
        val (nameArtist, nameTitle) = splitName(audio.fileName)
        return Song(
            chatId = message.chatId,
            messageId = message.id,
            fileId = audio.audio.id,
            title = audio.title.ifBlank { nameTitle },
            artist = audio.performer.ifBlank { nameArtist },
            durationSeconds = audio.duration,
            miniThumbnail = audio.albumCoverMinithumbnail?.data,
            thumbnailFileId = audio.albumCoverThumbnail?.file?.id,
            date = message.date,
            sizeBytes = audio.audio.size.takeIf { it > 0 } ?: audio.audio.expectedSize,
            format = audio.fileName.substringAfterLast('.', "").lowercase().ifBlank { audio.mimeType.substringAfter('/').lowercase() },
        )
    }

    /** "Artist - Title.mp3" becomes the pair. Anything else is a title with no artist. */
    internal fun splitName(fileName: String): Pair<String, String> {
        val base = fileName.substringBeforeLast('.').replace('_', ' ').trim()
        val at = base.indexOf(" - ")
        return if (at > 0) base.substring(0, at).trim() to base.substring(at + 3).trim()
        else "Unknown artist" to base.ifBlank { "Untitled" }
    }

    private val FILTERS get() = listOf(SearchMessagesFilterAudio(), SearchMessagesFilterDocument())

    /** The chat lists and single chats music is read from, as chosen in Music sources. */
    private fun scopes(): Pair<List<ChatList>, List<Long>> =
        if (Sources.everything) listOf<ChatList>(ChatListMain()) to emptyList()
        else Sources.folders.value.map { ChatListFolder(it) } to Sources.chats.value.toList()

    private suspend fun searchList(list: ChatList, query: String, filter: SearchMessagesFilter, offset: String, limit: Int) =
        Telegram.client.searchMessages(
            chatList = list,
            query = query,
            offset = offset,
            limit = limit,
            filter = filter,
            chatTypeFilter = null,
            minDate = 0,
            maxDate = 0,
        ).value()

    private suspend fun searchChat(chatId: Long, query: String, filter: SearchMessagesFilter, from: Long, limit: Int) =
        Telegram.client.searchChatMessages(
            chatId = chatId,
            topicId = null,
            query = query,
            senderId = null,
            fromMessageId = from,
            offset = 0,
            limit = limit,
            filter = filter,
        ).value()

    private suspend fun searchEveryChat(query: String): List<Song> = coroutineScope {
        val (lists, chats) = scopes()
        FILTERS.flatMap { filter ->
            lists.map { list -> async { runCatching { searchList(list, query, filter, "", PAGE).messages.toList() }.getOrDefault(emptyList()) } } +
                chats.map { chat -> async { runCatching { searchChat(chat, query, filter, 0, PAGE).messages.toList() }.getOrDefault(emptyList()) } }
        }
            .awaitAll()
            .flatten()
            .mapNotNull(::toSong)
            .distinct()
            .sortedByDescending { it.date }
    }

    /** [reload] without waiting, for when a screen closes after the sources changed. */
    fun reloadInBackground() {
        scope.launch { runCatching { reload() } }
    }

    /** Forgets what was found and searches again, after the sources change or on pull to refresh. */
    suspend fun reload() {
        indexJob?.cancel()
        indexed = false
        _all.value = emptyList()
        refreshRecent()
        startIndexing(force = true)
    }

    /** The newest audio from every chat, which also shows which chats hold music. */
    suspend fun refreshRecent(): List<Song> = withContext(Dispatchers.IO) {
        searchEveryChat("").also { found ->
            _recent.update { found }
            addToAll(found)
        }
    }

    /** Pages through the audio in every chat, up to [max] songs, so artists and recommendations have enough to work with. */
    suspend fun refreshAll(max: Int = 2000) = withContext(Dispatchers.IO) {
        val (lists, chats) = scopes()
        coroutineScope {
            val listJobs = FILTERS.flatMap { filter ->
                lists.map { list ->
                    async {
                        var offset = ""
                        var count = 0
                        while (count < max / 2) {
                            val found = searchList(list, "", filter, offset, 100)
                            addToAll(found.messages.mapNotNull(::toSong))
                            count += found.messages.size
                            if (found.nextOffset.isBlank() || found.messages.isEmpty()) break
                            offset = found.nextOffset
                        }
                    }
                }
            }
            // Chosen chats are read in full (up to the cap), page by page from the newest message.
            val chatJobs = FILTERS.flatMap { filter ->
                chats.map { chat ->
                    async {
                        var from = 0L
                        var count = 0
                        while (count < max / 2) {
                            val found = runCatching { searchChat(chat, "", filter, from, 100) }.getOrNull() ?: break
                            addToAll(found.messages.mapNotNull(::toSong))
                            count += found.messages.size
                            if (found.nextFromMessageId == 0L || found.messages.isEmpty()) break
                            from = found.nextFromMessageId
                        }
                    }
                }
            }
            (listJobs + chatJobs).awaitAll()
        }
    }

    suspend fun search(query: String): List<Song> = withContext(Dispatchers.IO) {
        searchEveryChat(query).also(::addToAll)
    }

    /** Everything by one artist: what is already known plus a fresh search of every chat for their name. */
    suspend fun artistSongs(key: String, name: String): List<Song> = withContext(Dispatchers.IO) {
        runCatching { search(name) }
        Music.songsBy(key, _all.value)
    }

    /** Songs from "chat:message" keys, in the same order, skipping any that are gone. */
    suspend fun songsByKeys(keys: List<String>): List<Song> = withContext(Dispatchers.IO) {
        val td = Telegram.client
        coroutineScope {
            keys.map { key ->
                async {
                    val parts = key.split(":")
                    val chat = parts.getOrNull(0)?.toLongOrNull() ?: return@async null
                    val message = parts.getOrNull(1)?.toLongOrNull() ?: return@async null
                    byKey[key] ?: td.getMessage(chatId = chat, messageId = message).valueOrNull()?.let(::toSong)
                }
            }.awaitAll().filterNotNull()
        }
    }

    suspend fun chatPage(chatId: Long, cursor: ChatCursor): ChatPage = withContext(Dispatchers.IO) {
        coroutineScope {
            val td = Telegram.client
            val audio = if (cursor.audioDone) null else async {
                td.searchChatMessages(
                    chatId = chatId,
                    topicId = null,
                    query = "",
                    senderId = null,
                    fromMessageId = cursor.audioFrom,
                    offset = 0,
                    limit = PAGE,
                    filter = SearchMessagesFilterAudio(),
                ).value()
            }
            val document = if (cursor.documentDone) null else async {
                td.searchChatMessages(
                    chatId = chatId,
                    topicId = null,
                    query = "",
                    senderId = null,
                    fromMessageId = cursor.documentFrom,
                    offset = 0,
                    limit = PAGE,
                    filter = SearchMessagesFilterDocument(),
                ).value()
            }
            val a = audio?.await()
            val d = document?.await()
            val messages = a?.messages.orEmpty().toList() + d?.messages.orEmpty().toList()
            ChatPage(
                songs = messages.mapNotNull(::toSong).distinct().sortedByDescending { it.messageId },
                cursor = ChatCursor(
                    audioFrom = a?.nextFromMessageId ?: cursor.audioFrom,
                    documentFrom = d?.nextFromMessageId ?: cursor.documentFrom,
                    audioDone = cursor.audioDone || a == null || a.nextFromMessageId == 0L || a.messages.isEmpty(),
                    documentDone = cursor.documentDone || d == null || d.nextFromMessageId == 0L || d.messages.isEmpty(),
                ),
            )
        }
    }

    suspend fun chat(chatId: Long): ChatSource? = withContext(Dispatchers.IO) {
        chatCache[chatId] ?: Telegram.client.getChat(chatId = chatId).valueOrNull()?.let { chat ->
            ChatSource(chat.id, chat.title, chat.photo?.minithumbnail?.data, chat.photo?.small?.id)
                .also { chatCache[chat.id] = it }
        }
    }

    private val _me = MutableStateFlow<String?>(null)
    /** The signed-in user's first name, for the avatar and "Made for" lines. */
    val me: StateFlow<String?> = _me.asStateFlow()

    suspend fun loadMe() = withContext(Dispatchers.IO) {
        if (_me.value == null) _me.value = Telegram.client.getMe().valueOrNull()?.firstName?.takeIf { it.isNotBlank() }
    }

    /** A song already seen this session, by its "chat:message" key. */
    fun cached(key: String): Song? = byKey[key]

    /** Titles of the given chats, from the cache where possible. Used as clues for language and mood. */
    suspend fun chatTitles(ids: Collection<Long>): Map<Long, String> = withContext(Dispatchers.IO) {
        coroutineScope {
            ids.map { id -> async { runCatching { chat(id) }.getOrNull()?.let { id to it.title } } }.awaitAll().filterNotNull().toMap()
        }
    }

    /** The account's Saved Messages chat, the natural home for a personal music collection. */
    suspend fun savedMessages(): ChatSource? = withContext(Dispatchers.IO) {
        val td = Telegram.client
        val me = td.getMe().valueOrNull() ?: return@withContext null
        val chat = td.createPrivateChat(userId = me.id, force = false).valueOrNull() ?: return@withContext null
        ChatSource(chat.id, "Saved Messages", null, null).also { chatCache[chat.id] = it }
    }

    suspend fun chats(limit: Int = 100): List<ChatSource> = withContext(Dispatchers.IO) {
        val td = Telegram.client
        // loadChats answers 404 once the whole list is loaded, which is fine here.
        td.loadChats(chatList = ChatListMain(), limit = limit)
        val ids = td.getChats(chatList = ChatListMain(), limit = limit).value().chatIds
        coroutineScope {
            ids.toList().map { id -> async { chat(id) } }.awaitAll().filterNotNull()
        }
    }

    /** The liked songs, read back from Telegram so they are always current. */
    suspend fun liked(): List<Song> = withContext(Dispatchers.IO) {
        val td = Telegram.client
        Likes.ids.value.toList().mapNotNull { key ->
            val parts = key.split(":")
            val chat = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val message = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            td.getMessage(chatId = chat, messageId = message).valueOrNull()?.let(::toSong)
        }.sortedByDescending { it.date }
    }

    /** Bytes TDLib keeps from streaming. Offline downloads live elsewhere and aren't counted. */
    suspend fun cacheBytes(): Long = withContext(Dispatchers.IO) {
        Telegram.client.getStorageStatisticsFast().value().filesSize
    }

    /** Deletes songs kept from streaming. They download again the next time they play. */
    suspend fun clearCache() = withContext(Dispatchers.IO) {
        Telegram.client.optimizeStorage(
            0, 0, 0, 0,
            arrayOf(FileTypeAudio(), FileTypeDocument()),
            longArrayOf(), longArrayOf(), false, 0,
        ).value()
    }

    /** The local path of a small image, downloading it first if needed. */
    suspend fun imagePath(fileId: Int): String? = withContext(Dispatchers.IO) {
        Telegram.client.downloadFile(
            fileId = fileId,
            priority = 1,
            offset = 0,
            limit = 0,
            synchronous = true,
        ).valueOrNull()?.local?.path?.takeIf { it.isNotBlank() }
    }
}

/** Likes live on this device, keyed by chat and message. */
object Likes {
    private lateinit var prefs: Store
    private val _ids = MutableStateFlow<Set<String>>(emptySet())
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    fun init() {
        prefs = Platform.store("relay.likes")
        _ids.value = prefs.getStringSet("ids", emptySet()).orEmpty().toSet()
    }

    private fun key(song: Song) = "${song.chatId}:${song.messageId}"

    fun isLiked(ids: Set<String>, song: Song) = key(song) in ids

    fun toggle(song: Song) {
        val k = key(song)
        _ids.update { if (k in it) it - k else it + k }
        prefs.edit().putStringSet("ids", _ids.value).apply()
        Sync.mark("like", k, k in _ids.value)
    }

    /** Takes the merged set from a sync, without counting it as a new change. */
    fun replace(ids: Set<String>) {
        if (ids == _ids.value) return
        _ids.value = ids
        prefs.edit().putStringSet("ids", ids).apply()
    }
}
