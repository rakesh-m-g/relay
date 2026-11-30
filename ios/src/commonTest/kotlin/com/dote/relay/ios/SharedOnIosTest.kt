package com.dote.relay.ios

import com.dote.relay.data.Files
import com.dote.relay.data.Groups
import com.dote.relay.data.urlEncode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Checks of the pieces written so the shared code runs on iPhone. They run on Windows (JVM) and,
 * on a Mac, in the iOS simulator.
 */
class SharedOnIosTest {
    private fun tempDir(): String = Files.dir(Files.join(Files.absolute("build"), "test-store-" + kotlin.random.Random.nextInt(1_000_000)))

    @Test
    fun storeKeepsTypesAcrossReopen() {
        val path = Files.join(tempDir(), "relay.test.json")
        JsonFileStore(path).edit()
            .putString("name", "Road trip")
            .putInt("count", 3)
            .putLong("at", 1_700_000_000_000L)
            .putBoolean("on", true)
            .putStringSet("ids", setOf("a", "b"))
            .apply()
        val again = JsonFileStore(path)
        assertEquals("Road trip", again.getString("name", null))
        assertEquals(3, again.getInt("count", 0))
        assertEquals(1_700_000_000_000L, again.getLong("at", 0))
        assertTrue(again.getBoolean("on", false))
        assertEquals(setOf("a", "b"), again.getStringSet("ids", null))
        again.edit().remove("name").apply()
        assertNull(JsonFileStore(path).getString("name", null))
    }

    @Test
    fun scriptsAreFoundWithoutJava() {
        assertEquals("Tamil", Groups.scriptLanguage("காதல் பாடல்"))
        assertEquals("Japanese", Groups.scriptLanguage("夜に駆ける"))
        assertEquals("Korean", Groups.scriptLanguage("사랑해요"))
        assertNull(Groups.scriptLanguage("Love song"))
    }

    @Test
    fun urlEncodingMatchesJava() {
        assertEquals("A+R+Rahman+%26+co", urlEncode("A R Rahman & co"))
        assertEquals("caf%C3%A9", urlEncode("café"))
    }
}
