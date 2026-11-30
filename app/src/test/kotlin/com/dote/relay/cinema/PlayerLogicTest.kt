package com.dote.relay.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLogicTest {
    @Test fun readsSubRip() {
        val srt = "1\r\n00:00:01,500 --> 00:00:03,000\r\n<i>Hello</i> there\r\n\r\n2\r\n00:01:02,000 --> 00:01:04,250\r\nSecond\r\nline two\r\n"
        val cues = SubtitleParser.parse(srt, "film.srt")
        assertEquals(2, cues.size)
        assertEquals(SubCue(1_500, 3_000, "Hello there"), cues[0])
        assertEquals(SubCue(62_000, 64_250, "Second\nline two"), cues[1])
    }

    @Test fun readsWebVttWithoutHours() {
        val vtt = "WEBVTT\n\n00:05.000 --> 00:07.500\nShort form\n"
        assertEquals(listOf(SubCue(5_000, 7_500, "Short form")), SubtitleParser.parse(vtt, "film.vtt"))
    }

    @Test fun readsAss() {
        val ass = "[Events]\nDialogue: 0,0:00:10.50,0:00:12.00,Default,,0,0,0,,{\\an8}Top\\Nline, with comma\n"
        assertEquals(listOf(SubCue(10_500, 12_000, "Top\nline, with comma")), SubtitleParser.parse(ass, "film.ass"))
    }

    @Test fun mergeKeepsNewestPositionAndFinishing() {
        val phone = Watching.ViewerData(positions = mapOf("a" to Triple(100L, 1000L, 50L), "b" to Triple(10L, 1000L, 10L)))
        val pc = Watching.ViewerData(positions = mapOf("a" to Triple(700L, 1000L, 90L)), watched = mapOf("b" to 20L))
        val m = MovieSync.merge(phone, pc)
        assertEquals(700L, m.positions["a"]?.first)
        assertFalse("b was finished after its position was saved", "b" in m.positions)
        assertTrue("b" in m.watched)
    }

    @Test fun mergeListNewestActionWins() {
        val a = Watching.ViewerData(list = listOf("x"), listAdded = mapOf("x" to 5L))
        val b = Watching.ViewerData(listRemoved = mapOf("x" to 9L), list = listOf("y"), listAdded = mapOf("y" to 3L))
        assertEquals(listOf("y"), MovieSync.merge(a, b).list)
    }
}
