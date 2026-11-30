package com.dote.relay.player

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class ListeningStatsTest {
    private val utc = TimeZone.getTimeZone("UTC")

    private fun at(year: Int, month: Int, day: Int, hour: Int): Long =
        Calendar.getInstance(utc).apply { clear(); set(year, month, day, hour, 0) }.timeInMillis

    private fun entry(start: Long, id: String, seconds: Long, artist: String = "Artist") =
        ListeningStats.Entry(start, id, seconds * 1000, "Song $id", artist)

    @Test
    fun pausedPlayCountsOnceAndShortPlaysDoNot() {
        val morning = at(2026, Calendar.NOVEMBER, 2, 9) // a Monday
        val entries = listOf(
            entry(morning, "a", 20),
            entry(morning, "a", 40), // same play, resumed after a pause
            entry(morning + 1, "b", 10), // skipped
        )
        val s = ListeningStats.summarize(entries, 0, Long.MAX_VALUE, utc)
        assertEquals(70_000L, s.totalMs)
        assertEquals(1, s.plays)
        assertEquals(1, s.songs)
        assertEquals("a", s.topSongs.single().id)
        assertEquals(70_000L, s.timeOfDay[0])
        assertEquals(70_000L, s.weekdays[0])
    }

    @Test
    fun artistsGroupByMainArtistAndPeriodFilters() {
        val night = at(2026, Calendar.OCTOBER, 3, 23)
        val evening = at(2026, Calendar.NOVEMBER, 3, 19)
        val entries = listOf(
            entry(night, "a", 200, "Coldplay feat. Rihanna"),
            entry(evening, "b", 100, "coldplay, BTS"),
            entry(evening + 1, "c", 60, "Adele"),
        )
        val all = ListeningStats.summarize(entries, 0, Long.MAX_VALUE, utc)
        assertEquals("Coldplay", all.topArtists.first().name)
        assertEquals(2, all.topArtists.first().plays)
        assertEquals(2, all.months.size)
        assertEquals(200_000L, all.timeOfDay[3])

        val november = ListeningStats.summarize(entries, at(2026, Calendar.NOVEMBER, 1, 0), Long.MAX_VALUE, utc)
        assertEquals(2, november.plays)
        assertEquals(160_000L, november.totalMs)
    }

    @Test
    fun parsesItsOwnLines() {
        val e = ListeningStats.parse("1700000000000\t1:2:3\t45000\tTitle\tArtist")!!
        assertEquals("1:2:3", e.id)
        assertEquals(45_000L, e.ms)
        assertEquals(null, ListeningStats.parse("broken line"))
    }
}
