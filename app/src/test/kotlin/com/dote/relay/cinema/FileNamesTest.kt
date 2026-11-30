package com.dote.relay.cinema

import org.junit.Assert.assertEquals
import org.junit.Test

class FileNamesTest {
    @Test
    fun readsReleaseDetails() {
        val d = FileNames.details("Some.Film.2026.1080p.WEBRip.x265.10bit.AAC5.1-GROUP.mp4", "video/mp4")
        assertEquals("1080p", d.resolution)
        assertEquals("HEVC", d.codec)
        assertEquals("WEBRip", d.source)
        assertEquals("AAC 5.1", d.audio)
        assertEquals("10-bit", d.bitDepth)
        assertEquals("MP4", d.container)
    }

    @Test
    fun readsOtherSpellings() {
        val d = FileNames.details("Show.S01E02.2160p.WEB-DL.DDP5.1.Atmos.H.264.mkv", "video/x-matroska")
        assertEquals("4K", d.resolution)
        assertEquals("H.264", d.codec)
        assertEquals("WEB-DL", d.source)
        assertEquals("Dolby Atmos", d.audio)
        assertEquals("MKV", d.container)
    }
}
