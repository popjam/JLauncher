package app.olauncher.helper

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReadInputsTest {

    private class Prefs(val map: HashMap<String, Any?> = HashMap()) : SharedPreferences {
        override fun getAll(): Map<String, *> = map
        override fun getString(key: String, other: String?) = map[key] as String? ?: other
        @Suppress("UNCHECKED_CAST") override fun getStringSet(key: String, other: Set<String>?) = map[key] as Set<String>? ?: other
        override fun getInt(key: String, other: Int) = map[key] as Int? ?: other
        override fun getLong(key: String, other: Long) = map[key] as Long? ?: other
        override fun getFloat(key: String, other: Float) = map[key] as Float? ?: other
        override fun getBoolean(key: String, other: Boolean) = map[key] as Boolean? ?: other
        override fun contains(key: String) = key in map
        override fun edit(): SharedPreferences.Editor = error("not here")
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    private val saved = Prefs(hashMapOf("shops" to "[1,2]", "alive" to 5L, "limit" to 30, "on" to true, "hidden" to setOf("a")))
    private val prefs = ReadInputs.WatchedPrefs("made_up", saved)

    private fun reads(block: () -> Unit) = ReadInputs().also { it.read(block) }

    @Test fun nothingReadIsNeverKnownUnchanged() {
        assertTrue(ReadInputs().changed())
        assertTrue(reads { }.changed())
    }

    @Test fun onlyWhatWasReadCounts() {
        val inputs = reads { assertEquals("[1,2]", prefs.getString("shops", null)) }
        assertFalse(inputs.changed())
        saved.map["alive"] = 6L
        assertFalse(inputs.changed())
        saved.map["shops"] = "[1,2,3]"
        assertTrue(inputs.changed())
    }

    @Test fun savedAgainTheSameIsUnchanged() {
        val inputs = reads { prefs.getString("shops", null) }
        saved.map["shops"] = String("[1,2]".toCharArray())
        assertFalse(inputs.changed())
    }

    @Test fun everyKindOfValueIsWatched() {
        listOf<Triple<String, Any, () -> Any?>>(
            Triple("limit", 31, { prefs.getInt("limit", 0) }),
            Triple("on", false, { prefs.getBoolean("on", false) }),
            Triple("alive", 9L, { prefs.getLong("alive", 0L) }),
            Triple("hidden", setOf("a", "b"), { prefs.getStringSet("hidden", null) }),
            Triple("share", 0.5f, { prefs.getFloat("share", 0f) }),
            Triple("new", "x", { prefs.contains("new") }),
            Triple("other", "x", { prefs.all.size }),
        ).forEach { (key, value, read) ->
            val inputs = reads { read() }
            assertFalse(key, inputs.changed())
            saved.map[key] = value
            assertTrue(key, inputs.changed())
        }
    }

    @Test fun aValueThatGoesIsAChangeEvenWhenItWasTheDefault() {
        saved.map["zero"] = 0
        val inputs = reads { prefs.getInt("zero", 0) }
        saved.map.remove("zero")
        assertTrue(inputs.changed())
    }

    @Test fun containsAndTheValueAreWatchedApart() {
        val inputs = reads {
            prefs.contains("shops")
            prefs.getString("shops", null)
        }
        saved.map["shops"] = "[]"
        assertTrue(inputs.changed())
    }

    @Test fun aFileIsWatched() {
        val file = File.createTempFile("made-up", ".json")
        try {
            val inputs = reads { ReadInputs.file(file) }
            assertFalse(inputs.changed())
            file.writeText("{}")
            assertTrue(inputs.changed())
        } finally {
            file.delete()
        }
    }

    @Test fun aLiveReadIsAlwaysReadAgain() {
        val inputs = reads {
            prefs.getString("shops", null)
            ReadInputs.live()
        }
        assertTrue(inputs.changed())
    }

    @Test fun outsideAReadNothingIsNoted() {
        ReadInputs.note("made up") { error("never asked") }
        assertEquals("[1,2]", prefs.getString("shops", null))
    }
}
