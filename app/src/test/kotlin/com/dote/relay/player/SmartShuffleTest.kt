package com.dote.relay.player

import com.dote.relay.data.Follows
import com.dote.relay.data.History
import com.dote.relay.data.Likes
import com.dote.relay.data.Platform
import com.dote.relay.data.Song
import com.dote.relay.data.Store
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SmartShuffleTest {
    /** SharedPreferences stand-in kept in memory. */
    private class MemoryStore : Store {
        private val map = HashMap<String, Any?>()
        override val all: Map<String, *> get() = map
        override fun getString(key: String, default: String?) = map[key] as String? ?: default
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, default: Set<String>?) = map[key] as Set<String>? ?: default
        override fun getInt(key: String, default: Int) = map[key] as Int? ?: default
        override fun getLong(key: String, default: Long) = map[key] as Long? ?: default
        override fun getBoolean(key: String, default: Boolean) = map[key] as Boolean? ?: default
        override fun edit(): Store.Editor = object : Store.Editor {
            override fun putString(key: String, value: String?) = apply { map[key] = value }
            override fun putStringSet(key: String, value: Set<String>?) = apply { map[key] = value }
            override fun putInt(key: String, value: Int) = apply { map[key] = value }
            override fun putLong(key: String, value: Long) = apply { map[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { map[key] = value }
            override fun remove(key: String) = apply { map.remove(key) }
            override fun clear() = apply { map.clear() }
            override fun apply() {}
        }
    }

    private var next = 1L
    private fun song(artist: String, chat: Long = 1, seconds: Int = 200) =
        Song(chat, next, next.toInt(), "Song $next", artist, seconds, null, null, next.toInt()).also { next++ }

    @Before
    fun setUp() {
        val stores = HashMap<String, Store>()
        Platform.store = { name -> stores.getOrPut(name) { MemoryStore() } }
        History.init()
        Likes.init()
        Follows.init()
        ListeningSignals.init()
    }

    @Test
    fun aRecommendationFollowsEveryThreePlaylistSongs() {
        val list = (1..9).map { song("A$it") }
        val recs = (1..5).map { song("R$it") }
        val out = SmartShuffle.interleave(emptyList(), list, recs)
        assertEquals(list + recs.take(3), out.filter { it in list } + out.filter { it in recs })
        assertEquals(listOf(3, 7, 11), out.indices.filter { out[it] in recs })
    }

    @Test
    fun theSongAlreadyPlayingCountsTowardsTheFirstThree() {
        val first = song("A")
        val list = (1..5).map { song("B$it") }
        val rec = song("R")
        val out = SmartShuffle.interleave(listOf(first), list, listOf(rec))
        assertEquals(3, out.indexOf(rec))
        assertEquals(first, out.first())
    }

    @Test
    fun orderKeepsEverySongOnceAndSpreadsArtists() {
        val list = (1..6).map { song("Alpha") } + (1..6).map { song("Beta") } + (1..6).map { song("Gamma") }
        repeat(20) { seed ->
            val out = SmartShuffle.order(list, Random(seed))
            assertEquals(list.toSet(), out.toSet())
            assertEquals(list.size, out.size)
            val backToBack = out.zipWithNext().count { (a, b) -> a.artist == b.artist }
            assertEquals("same artist twice in a row with seed $seed: ${out.map { it.artist }}", 0, backToBack)
        }
    }

    @Test
    fun songsPlayedLatelyGoToTheEnd() {
        val list = (1..20).map { song("Artist$it") }
        val recent = list.take(3)
        recent.forEach(History::record)
        val out = SmartShuffle.order(list, Random(7))
        assertEquals(recent.toSet(), out.takeLast(3).toSet())
    }

    @Test
    fun skippedSongsTendToComeLater() {
        val list = (1..30).map { song("Artist$it") }
        val skipped = list.take(5)
        skipped.forEach { s -> repeat(4) { ListeningSignals.skipped(s) } }
        var skippedPlace = 0.0
        repeat(200) { seed ->
            val out = SmartShuffle.order(list, Random(seed))
            skippedPlace += skipped.sumOf { out.indexOf(it) }.toDouble() / skipped.size
        }
        // Unbiased they would average the middle (14.5); skipped songs should sit well past it.
        assertTrue("average place ${skippedPlace / 200}", skippedPlace / 200 > 17.0)
    }

    @Test
    fun earlyJumpsAreSkipsAndLateOnesAreListens() {
        val s = song("A", seconds = 240)
        ListeningSignals.leftAt(s, 10_000, 240_000)          // 10 s in: skip
        ListeningSignals.leftAt(s, 50_000, 240_000)          // past 30 s but under a quarter: skip
        assertTrue(ListeningSignals.disliked(s))
        ListeningSignals.leftAt(s, 120_000, 240_000)         // halfway: neither
        assertEquals(2, ListeningSignals.skips.value[History.key(s)])
        ListeningSignals.leftAt(s, 200_000, 240_000)         // over 70%: heard
        ListeningSignals.leftAt(s, 230_000, 0)               // length from the song's tags
        ListeningSignals.finished(s)
        assertFalse(ListeningSignals.disliked(s))
    }

    @Test
    fun smartShuffleNeedsAnOwnListWithFifteenSongs() {
        assertFalse(SmartShuffle.eligible(null, 100))
        assertFalse(SmartShuffle.eligible("p1", 14))
        assertTrue(SmartShuffle.eligible("p1", 15))
        assertTrue(SmartShuffle.eligible(SmartShuffle.LIKED, 15))
    }

    @Test
    fun recommendationsFitThePlaylistAndRespectHiding() {
        // Two chats: one the playlist draws from, with more songs by the same artists than the playlist has.
        val playlist = (1..15).map { song("Artist${it % 5}", chat = 1) }
        val extra = (1..20).map { song("Artist${it % 5}", chat = 1) }
        val unrelated = (1..10).map { song("Other$it", chat = 2) }
        val all = playlist + extra + unrelated
        val hidden = extra.first()
        ListeningSignals.hide("p1", hidden)

        val result = SmartShuffle.build("p1", playlist, all, playlist.first(), Random(3))
        assertEquals(playlist.first(), result.order.first())
        assertEquals(playlist.toSet(), result.order.filter { it.id !in result.picks }.toSet())
        assertEquals(playlist.size / SmartShuffle.EVERY, result.picks.size)
        val recs = result.order.filter { it.id in result.picks }
        assertTrue(recs.none { it in playlist })
        assertTrue(recs.none { it == hidden })
        // A rec after every three playlist songs.
        result.order.forEachIndexed { i, s -> if (s.id in result.picks) assertEquals(3, i % 4) }
    }
}
