package com.dote.relay.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupsTest {
    private var next = 0L
    private fun song(title: String, artist: String, chat: Long = 1) =
        Song(chat, ++next, next.toInt(), title, artist, 200, null, null, 0)

    @Test
    fun readsTheScript() {
        assertEquals("Tamil", Groups.scriptLanguage("பிறை தேடும்"))
        assertEquals("Malayalam", Groups.scriptLanguage("അനുരാഗം"))
        assertEquals("Hindi", Groups.scriptLanguage("तुम ही हो"))
        assertEquals("Japanese", Groups.scriptLanguage("独りうた 〜September"))
        assertEquals("Korean", Groups.scriptLanguage("사랑해"))
        assertNull(Groups.scriptLanguage("Family Affair"))
    }

    @Test
    fun latinSongsBorrowTheirArtistsLanguage() {
        val a = song("பிறை தேடும்", "G. V. Prakash")
        val b = song("மயக்கம் என்ன", "G. V. Prakash")
        val c = song("Pirai Thedum Reprise", "G. V. Prakash")
        val langs = Groups.languages(listOf(a, b, c), emptyMap())
        assertEquals("Tamil", langs[c.id])
    }

    @Test
    fun chatNameIsTheLastClue() {
        val s = song("Some Track", "Nobody Known", chat = 42)
        assertEquals("Malayalam", Groups.languages(listOf(s), mapOf(42L to "Malayalam Hits 2026"))[s.id])
    }

    @Test
    fun findsMoods() {
        assertTrue("Lo-fi & chill" in Groups.moodsOf("Kadhal Lo-fi (Slowed + Reverb)"))
        assertTrue("Love & romance" in Groups.moodsOf("Kadhal Lo-fi (Slowed + Reverb)"))
        assertTrue("Devotional" in Groups.moodsOf("Murugan Bhakti Songs"))
        assertTrue(Groups.moodsOf("Family Affair").isEmpty())
    }
}
