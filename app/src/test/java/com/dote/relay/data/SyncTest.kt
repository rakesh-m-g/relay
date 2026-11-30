package com.dote.relay.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncTest {
    private fun snap(
        likes: Set<String> = emptySet(),
        playlists: List<Playlist> = emptyList(),
        stamps: Map<String, Long> = emptyMap(),
        tombs: Map<String, Long> = emptyMap(),
    ) = Snapshot(likes, emptyMap(), playlists, stamps, tombs, emptyMap(), emptyMap())

    @Test
    fun likesFromBothPhonesAreKept() {
        val merged = merge(snap(likes = setOf("1:1")), snap(likes = setOf("2:2")))
        assertEquals(setOf("1:1", "2:2"), merged.likes)
    }

    @Test
    fun unlikeOnOnePhoneRemovesItEverywhere() {
        val phoneA = snap(likes = setOf("1:1"))
        val phoneB = snap(tombs = mapOf("like:1:1" to 500))
        assertFalse("1:1" in merge(phoneA, phoneB).likes)
    }

    @Test
    fun likingAgainAfterUnlikeWins() {
        val phoneA = snap(likes = setOf("1:1"), stamps = mapOf("like:1:1" to 900))
        val phoneB = snap(tombs = mapOf("like:1:1" to 500))
        assertTrue("1:1" in merge(phoneA, phoneB).likes)
    }

    @Test
    fun newerPlaylistEditWinsAndDeletesStick() {
        val old = Playlist("p", "Old name", listOf("1:1"), 100)
        val new = Playlist("p", "New name", listOf("1:1", "2:2"), 200)
        val gone = Playlist("q", "Deleted", emptyList(), 100)
        val merged = merge(snap(playlists = listOf(old, gone)), snap(playlists = listOf(new), tombs = mapOf("playlist:q" to 300)))
        assertEquals(listOf(new), merged.playlists)
    }

    @Test
    fun bestCopyIsKept() {
        fun song(id: Long, size: Long, format: String = "mp3") = Song(1, id, id.toInt(), "Pirai Thedum", "G. V. Prakash", 332, null, null, 0, size, format)
        val low = song(1, 332L * 128 * 125)
        val high = song(2, 332L * 320 * 125)
        val flac = song(3, 30_000_000, "flac")
        assertEquals(listOf(flac), Library.bestCopies(listOf(low, high, flac)))
        // A different song with the same name but another length is not merged.
        val other = Song(1, 9, 9, "Pirai Thedum", "G. V. Prakash", 120, null, null, 0, 1_000_000, "mp3")
        assertEquals(2, Library.bestCopies(listOf(high, other)).size)
    }

    @Test
    fun sharedCsvImportsBack() {
        val songs = listOf(Song(1, 1, 1, "Song, With \"Quotes\"", "A feat. B", 200, null, null, 0))
        val parsed = PlaylistCsv.parse(Share.csv(songs), "Road_trip.csv")
        assertEquals("Road trip", parsed.name)
        assertEquals("Song, With \"Quotes\"", parsed.tracks.single().title)
        assertEquals(listOf("A", "B"), parsed.tracks.single().artists)
        assertEquals(200_000L, parsed.tracks.single().durationMs)
    }
}
