package com.dote.relay.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ImportTest {
    private fun song(title: String, artist: String, seconds: Int = 0) =
        Song(1, title.hashCode().toLong(), 1, title, artist, seconds, null, null, 0)

    @Test
    fun readsExportifyFile() {
        val csv = "﻿\"Track URI\",\"Track Name\",\"Album Name\",\"Artist Name(s)\",\"Duration (ms)\"\r\n" +
            "\"spotify:track:1\",\"Pirai Thedum\",\"Mayakkam Enna\",\"G. V. Prakash, Saindhavi\",\"332000\"\r\n" +
            "\"spotify:track:2\",\"Song, With Comma\",\"Album\",\"Someone\",\"180000\"\r\n"
        val parsed = PlaylistCsv.parse(csv, "Sad_Melodies_Tamil.csv")
        assertEquals("Sad Melodies Tamil", parsed.name)
        assertEquals(2, parsed.tracks.size)
        assertEquals(listOf("G. V. Prakash", "Saindhavi"), parsed.tracks[0].artists)
        assertEquals(332000L, parsed.tracks[0].durationMs)
        assertEquals("Song, With Comma", parsed.tracks[1].title)
    }

    @Test
    fun readsTuneMyMusicFile() {
        val csv = "Track name,Artist name,Album,Playlist name,Type\nHello,Adele,25,My Mix,Playlist\n"
        val parsed = PlaylistCsv.parse(csv, "export.csv")
        assertEquals("My Mix", parsed.name)
        assertEquals("Adele", parsed.tracks.single().artistLine)
    }

    @Test
    fun matchesDespiteFileNameNoise() {
        val track = CsvTrack("Pirai Thedum", listOf("G. V. Prakash", "Saindhavi"), 332000)
        val good = song("Pirai Thedum (From \"Mayakkam Enna\")", "G.V. Prakash Kumar", 333)
        val wrongLength = song("Pirai Thedum", "Someone", 120)
        val unrelated = song("Another Song", "G. V. Prakash", 332)
        assertEquals(good, Matcher.best(track, listOf(unrelated, wrongLength, good)))
    }

    @Test
    fun rejectsWeakMatches() {
        val track = CsvTrack("Love", listOf("Artist"), 200000)
        assertNull(Matcher.best(track, listOf(song("Lovely Day", "Other", 250))))
        assertNotNull(Matcher.best(track, listOf(song("Love", "Artist", 201))))
    }
}
