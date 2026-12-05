package app.olauncher.helper

import app.olauncher.data.MoodStore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StatsSyncTest {

    private val today = LocalDate.parse("2026-12-05")

    private fun data(): MoodStore.Data = MoodStore.Data().apply {
        stats += MoodStore.Stat("s1", "Energy", 0x1565C0, daily = true, scale = 5)
        stats += MoodStore.Stat("s2", "Coffee", 0x6D4C41, daily = false, scale = 3)
        days["2026-12-04"] = MoodStore.Day(1, 3_600_000L, "Walked", mapOf("s1" to 2, "auto" to 4))
        days["2026-12-05"] = MoodStore.Day(null, null, null, mapOf("s2" to 0))
    }

    @Test
    fun aDayIsItsFacesAndWhetherItsDone() {
        val d = data()
        val day = StatsSync.dayJson(d, LocalDate.parse("2026-12-04"), setOf("mood", "s1", "s2"))
        assertEquals(1, day.getInt("m"))
        assertEquals(setOf("s1"), day.getJSONObject("v").keys().asSequence().toSet())
        assertEquals(2, day.getJSONObject("v").getInt("s1"))
        assertTrue(day.getBoolean("c"))
        assertFalse(day.has("sq"))
        assertFalse(day.has("at"))
        val empty = StatsSync.dayJson(d, LocalDate.parse("2026-12-01"), setOf("mood"))
        assertEquals(-1, empty.getInt("m"))
        assertFalse(empty.getBoolean("c"))
        assertFalse(StatsSync.dayJson(d, today, setOf("mood", "s1", "s2")).getBoolean("c"))
    }

    @Test
    fun onlyChangedDaysAreSentWithTheirTime() {
        val a = JSONObject().put("m", 1)
        val b = JSONObject().put("m", 2)
        val sent = mapOf("2026-12-04" to StatsSync.fingerprint(a))
        val body = StatsSync.changes(mapOf("2026-12-04" to a, "2026-12-05" to b), sent, at = 42L)
        assertEquals(setOf("2026-12-05"), body.keys().asSequence().toSet())
        assertEquals(42L, body.getJSONObject("2026-12-05").getLong("at"))
        // The copy kept for the fingerprint isn't changed
        assertFalse(b.has("at"))
        assertEquals(0, StatsSync.changes(mapOf("2026-12-04" to a), sent, 1L).length())
    }

    @Test
    fun theWindowIsTheLastSixtyDays() {
        val w = StatsSync.window(today)
        assertEquals(60, w.size)
        assertEquals(today, w.first())
        assertEquals(today.minusDays(59), w.last())
    }

    @Test
    fun defsCarryWhatTheMacShows() {
        val def = StatsSync.Def("s1", "Energy", 0xFF1565C0.toInt(), "X..\n.X.", listOf(0, 2, 4), listOf("High", "", "Low"),
            daily = true, invert = true, medicine = false, question = "")
        val check = StatsSync.checkJson(data().apply { promptEnabled = true; promptMinutes = 1260 }, today, "Australia/Sydney", listOf("Same", "Changed"))
        val defs = StatsSync.defsJson(listOf(def), check)
        val s = defs.getJSONArray("stats").getJSONObject(0)
        assertEquals("#1565C0", s.getString("color"))
        assertEquals("X..\n.X.", s.getString("grid"))
        assertEquals(3, s.getJSONArray("faces").length())
        assertTrue(s.getBoolean("invert"))
        val c = defs.getJSONObject("check")
        assertTrue(c.getBoolean("on"))
        assertEquals(1260, c.getInt("at"))
        assertEquals("2026-12-05", c.getString("today"))
        assertEquals("Australia/Sydney", c.getString("zone"))
    }

    @Test
    fun readsFacesAndChecksFromTheMac() {
        val stats = JSONObject()
            .put("-b", JSONObject().put("id", "e2").put("date", "2026-12-04").put("stat", "s1").put("face", -1))
            .put("-a", JSONObject().put("id", "e1").put("date", "2026-12-04").put("stat", "mood").put("face", 3))
            .put("-c", JSONObject().put("date", "bad").put("stat", "s1").put("face", 1))
        val edits = StatsSync.faceEdits(stats)
        assertEquals(listOf("e1", "e2"), edits.map { it.id })
        assertEquals(3, edits[0].face)
        assertNull(edits[1].face)

        val checks = JSONObject().put("-x", JSONObject().put("id", "c1").put("date", "2026-12-04").put("mood", 0)
            .put("values", JSONObject().put("s1", 1).put("s2", 9)).put("note", "Good day").put("sc", true))
        val c = StatsSync.checks(checks).single()
        assertEquals("c1", c.id)
        assertEquals(0, c.mood)
        assertEquals(mapOf("s1" to 1), c.values)
        assertEquals(true, c.supplementsChanged)
        assertNull(StatsSync.checks(JSONObject().put("-y", JSONObject().put("date", "2026-12-04").put("mood", 1))).single().supplementsChanged)
    }

    @Test
    fun theCheckAddsItsNoteToTheEndOnce() {
        assertEquals("Walked\n\nGood day", StatsSync.appendNote("Walked", "Good day"))
        assertEquals("Good day", StatsSync.appendNote(null, " Good day "))
        assertEquals("Walked", StatsSync.appendNote("Walked", "  "))
        // Taken twice (a retry that slipped past the ids): not added again
        assertEquals("Walked\n\nGood day", StatsSync.appendNote("Walked\n\nGood day", "Good day"))
        assertEquals("Good day", StatsSync.appendNote("Good day", "Good day"))
    }

    @Test
    fun aCheckFillsTheDay() {
        val day = MoodStore.Day(3, 100L, "Walked", mapOf("s1" to 4, "s2" to 1))
        val check = StatsSync.Check("-p", "c1", LocalDate.parse("2026-12-04"), 0, mapOf("s1" to 1), "Good day", false)
        val after = StatsSync.applyCheck(day, check)
        assertEquals(0, after.mood)
        assertEquals(mapOf("s1" to 1, "s2" to 1), after.values)
        assertEquals("Walked\n\nGood day", after.note)
        assertEquals(false, after.supplementsChanged)
        assertEquals(100L, after.usageMs)
        // A day the phone had nothing for
        val fresh = StatsSync.applyCheck(null, check.copy(note = ""))
        assertEquals(0, fresh.mood)
        assertNull(fresh.note)
        // Done for the phone's check too
        val d = data()
        d.days["2026-12-05"] = StatsSync.applyCheck(d.days["2026-12-05"], check.copy(date = today))
        assertTrue(d.isComplete(today))
    }

    @Test
    fun oldOrFutureDaysAreIgnoredAndIdsRemembered() {
        assertTrue(StatsSync.inRange(today, today))
        assertTrue(StatsSync.inRange(today.minusDays(30), today))
        assertFalse(StatsSync.inRange(today.plusDays(2), today))
        assertFalse(StatsSync.inRange(today.minusDays(StatsSync.MAX_AGE_DAYS + 1), today))
        assertEquals(listOf("a", "b", "c"), StatsSync.remember(listOf("a", "b"), listOf("b", "c")))
        assertEquals(listOf("b", "c"), StatsSync.remember(listOf("a", "b"), listOf("c"), keep = 2))
    }

    @Test
    fun colourIsHex() {
        assertEquals("#00897B", StatsSync.hex(0xFF00897B.toInt()))
        assertEquals("#000000", StatsSync.hex(0))
    }
}
