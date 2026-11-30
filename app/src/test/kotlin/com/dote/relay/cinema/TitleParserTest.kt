package com.dote.relay.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleParserTest {
    @Test
    fun cleansReleaseNames() {
        val p = TitleParser.parse("Some.Movie.Name.2023.1080p.WEB-DL.x264-@SomeChannel.mkv", "")
        assertEquals("Some Movie Name", p.title)
        assertEquals(2023, p.year)
        assertNull(p.show)
    }

    @Test
    fun findsSeasonAndEpisode() {
        val p = TitleParser.parse("Show.Name.S02E05.720p.HEVC.mkv", "")
        assertEquals("Show Name", p.show)
        assertEquals(2, p.season)
        assertEquals(5, p.episode)
    }

    @Test
    fun usesCaptionWhenFileNameIsUseless() {
        val p = TitleParser.parse("video_2024-03-01.mp4", "Another Film (2019)\nA long description of the plot follows here.")
        assertEquals("Another Film", p.title)
        assertEquals(2019, p.year)
    }

    @Test
    fun readsGenres() {
        assertTrue("Thriller" in TitleParser.genres("Genre: Action, Thriller"))
        assertTrue("Action" in TitleParser.genres("Genre: Action, Thriller"))
    }

    @Test
    fun keepsLanguageWordsInTitles() {
        assertEquals("Tamil Kitchen", TitleParser.parse("Tamil.Kitchen.2021.mkv", "").title)
    }
}
