package com.dote.relay.player

import android.os.Bundle
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.dote.relay.data.Downloads
import com.dote.relay.data.History
import com.dote.relay.data.Library
import com.dote.relay.data.Music
import com.dote.relay.data.Playlists
import com.dote.relay.data.Song
import kotlinx.coroutines.withTimeoutOrNull

/** A song as the player, Android Auto and other media apps see it. */
fun songItem(song: Song): MediaItem {
    val metadata = MediaMetadata.Builder()
        .setTitle(song.title)
        .setArtist(song.artist)
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .apply { song.miniThumbnail?.let { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) } }
        .build()
    return MediaItem.Builder()
        .setMediaId(song.id)
        .setUri(telegramUri(song.fileId, History.key(song)))
        .setMediaMetadata(metadata)
        .build()
}

/**
 * What Android Auto (and other apps that browse media) can open in Relay: recently played, Liked
 * Songs, your playlists, your mixes and downloads. Each list is read when the car asks for it.
 */
object CarLibrary {
    const val ROOT = "relay.root"
    private const val RECENT = "relay.recent"
    private const val LIKED = "relay.liked"
    private const val PLAYLISTS = "relay.playlists"
    private const val MIXES = "relay.mixes"
    private const val DOWNLOADS = "relay.downloads"
    private const val PLAYLIST = "relay.playlist:"
    private const val MIX = "relay.mix:"

    /** The songs of the list last opened in the car, so tapping one plays the rest of it after. */
    private val lists = LinkedHashMap<String, List<Song>>()

    fun folder(id: String, title: String, subtitle: String? = null, type: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, art: ByteArray? = null): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .apply { if (subtitle != null) setSubtitle(subtitle) }
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(type)
                    .apply { art?.let { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) } }
                    .build(),
            )
            .build()

    val root: MediaItem get() = folder(ROOT, "Relay")

    /** The items under [parentId]: folders at the top, songs inside them. */
    suspend fun children(parentId: String): List<MediaItem> {
        if (parentId == ROOT) return listOf(
            folder(RECENT, "Recently played", type = MediaMetadata.MEDIA_TYPE_PLAYLIST),
            folder(LIKED, "Liked Songs", type = MediaMetadata.MEDIA_TYPE_PLAYLIST),
            folder(PLAYLISTS, "Your playlists", type = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
            folder(MIXES, "Made for you", type = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
            folder(DOWNLOADS, "Downloaded", type = MediaMetadata.MEDIA_TYPE_PLAYLIST),
        )
        if (parentId == PLAYLISTS) return Playlists.all.value.map {
            folder(PLAYLIST + it.id, it.name, "${it.songs.size} songs", MediaMetadata.MEDIA_TYPE_PLAYLIST)
        }
        if (parentId == MIXES) return (listOfNotNull(Music.discover.value) + Music.mixes.value).map {
            folder(MIX + it.id, it.title, it.description, MediaMetadata.MEDIA_TYPE_PLAYLIST, it.cover?.miniThumbnail)
        }
        val songs = songsOf(parentId) ?: return emptyList()
        remember(parentId, songs)
        return songs.map(::songItem)
    }

    private suspend fun songsOf(id: String): List<Song>? = withTimeoutOrNull(20_000) {
        runCatching {
            when {
                id == RECENT -> Library.songsByKeys(History.recent.value.take(50))
                id == LIKED -> Library.liked()
                id == DOWNLOADS -> Downloads.songs.value
                id.startsWith(PLAYLIST) -> Playlists.get(id.removePrefix(PLAYLIST))?.let { Library.songsByKeys(it.songs) }
                id.startsWith(MIX) -> Music.mix(id.removePrefix(MIX))?.songs
                else -> null
            }
        }.getOrNull()
    }

    private fun remember(id: String, songs: List<Song>) {
        lists.remove(id)
        lists[id] = songs
        while (lists.size > 8) lists.remove(lists.keys.first())
    }

    /**
     * The car asked to play one song: the list it was tapped in plays from that song on, as in a
     * phone's own lists. Null when the song wasn't picked from a list.
     */
    fun expand(songId: String): Pair<List<Song>, Int>? {
        for (songs in lists.values.reversed()) {
            val at = songs.indexOfFirst { it.id == songId }
            if (at >= 0) return songs to at
        }
        return null
    }

    fun song(id: String): Song? = Library.song(id) ?: lists.values.firstNotNullOfOrNull { list -> list.firstOrNull { it.id == id } }

    fun item(id: String): MediaItem? = when (id) {
        ROOT -> root
        else -> song(id)?.let(::songItem)
    }
}

/**
 * Turns what was said to the Google Assistant ("play Coldplay on Relay", "play my liked songs on
 * Relay") into songs to play. Used for voice requests to the app and to the player, including the
 * voice button on Bluetooth headsets and cars.
 */
object VoiceSearch {
    class Result(val songs: List<Song>, val start: Int, val source: PlaySource?)

    private val LIKED_WORDS = listOf("liked", "likes", "favourite", "favorite", "my songs", "my music")

    private fun norm(s: String) = s.lowercase().replace(Regex("""[^\p{L}\p{N} ]"""), " ").replace(Regex("""\s+"""), " ").trim()

    /**
     * [query] is what was said; [extras] can name an artist, a song or a playlist when the
     * Assistant understood that much. An empty request plays the last queue, or Liked Songs.
     */
    suspend fun find(query: String?, extras: Bundle?): Result? = withTimeoutOrNull(25_000) {
        runCatching { resolve(query.orEmpty(), extras) }.getOrNull()
    }

    private suspend fun resolve(query: String, extras: Bundle?): Result? {
        val q = norm(query)
        val focus = extras?.getString(MediaStore.EXTRA_MEDIA_FOCUS)
        val artist = extras?.getString(MediaStore.EXTRA_MEDIA_ARTIST)?.let(::norm)?.takeIf { it.isNotBlank() }
        val title = extras?.getString(MediaStore.EXTRA_MEDIA_TITLE)?.let(::norm)?.takeIf { it.isNotBlank() }
        val playlist = extras?.getString("android.intent.extra.playlist")?.let(::norm)?.takeIf { it.isNotBlank() }

        if (q.isBlank() && artist == null && title == null && playlist == null) {
            return liked()?.let { Result(it.shuffled(), 0, PlaySource("Playlist", "Liked Songs", SmartShuffle.LIKED)) }
        }
        if (LIKED_WORDS.any { q == it || q == "my $it" || q.contains("liked songs") }) {
            return liked()?.let { Result(it, 0, PlaySource("Playlist", "Liked Songs", SmartShuffle.LIKED)) }
        }
        // One of the listener's own playlists, by name.
        val wanted = playlist ?: q.removeSuffix(" playlist").removePrefix("playlist ").removePrefix("my ")
        Playlists.all.value.firstOrNull { norm(it.name) == wanted }?.let { p ->
            val songs = Library.songsByKeys(p.songs)
            if (songs.isNotEmpty()) return Result(songs, 0, PlaySource("Playlist", p.name, p.id))
        }

        // An artist: everything known by them, searching the chats for more.
        val artistQuery = artist ?: if (focus == MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE) q else null
        val known = Library.all.value
        val artistMatch = (artistQuery ?: q).let { a -> known.firstNotNullOfOrNull { s -> Music.artistNames(s).firstOrNull { norm(it) == a } } }
        if (artistMatch != null && title == null) {
            val songs = runCatching { Library.artistSongs(Music.artistKey(artistMatch), artistMatch) }.getOrDefault(emptyList())
            if (songs.isNotEmpty()) return Result(songs.shuffled(), 0, PlaySource("Artist", artistMatch))
        }

        // A song: the best match plays, then similar songs.
        val words = listOfNotNull(title, artist).joinToString(" ").ifBlank { q }
        val found = (known + runCatching { Library.search(title ?: q) }.getOrDefault(emptyList())).distinctBy { it.id }
        val best = found.maxByOrNull { score(it, words, title, artist) }?.takeIf { score(it, words, title, artist) > 0 } ?: return null
        val after = Music.radio(best, Library.all.value, setOf(best.id), limit = 20)
        return Result(listOf(best) + after, 0, PlaySource("Search", query.ifBlank { best.title }))
    }

    private suspend fun liked(): List<Song>? = runCatching { Library.liked() }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** How well [song] fits the request: words of the title and artist that were said. */
    private fun score(song: Song, words: String, title: String?, artist: String?): Int {
        val songTitle = norm(song.title)
        val songArtist = norm(song.artist)
        var score = 0
        if (title != null && songTitle == title) score += 50
        if (title != null && songTitle.contains(title)) score += 20
        if (artist != null && songArtist.contains(artist)) score += 20
        if (songTitle == words) score += 40
        if (words.contains(songTitle) && songTitle.length > 2) score += 15
        val said = words.split(' ').filter { it.length > 1 }.toSet()
        score += said.count { it in songTitle.split(' ') } * 4
        score += said.count { it in songArtist.split(' ') } * 2
        return score
    }
}
