package app.olauncher.helper

import app.olauncher.data.MoodStore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class JournalSyncTest {

    private fun day(note: String?, mood: Int? = null) = MoodStore.Day(mood, null, note)

    @Test
    fun copiesAreTheDaysWithNotes() {
        val days = mapOf(
            "2026-12-01" to day("Walked to the beach", mood = 1),
            "2026-12-02" to day(null, mood = 3),
            "2026-12-03" to day("  "),
            "not a date" to day("x"),
        )
        val copies = JournalSync.copies(days, { date, _ -> if (date.dayOfMonth == 1) "A walk" else null }, mapOf("2026-12-01" to "e1"))
        assertEquals(setOf("2026-12-01"), copies.keys)
        val copy = copies.getValue("2026-12-01")
        assertEquals("Walked to the beach", copy.getString("t"))
        assertEquals(1, copy.getInt("m"))
        assertEquals("A walk", copy.getString("s"))
        assertEquals("e1", copy.getString("e"))
        assertFalse(JournalSync.copies(mapOf("2026-12-04" to day("Hi")), { _, _ -> null }, emptyMap()).getValue("2026-12-04").has("m"))
    }

    @Test
    fun onlyChangedNotesAreSent() {
        val a = JSONObject().put("t", "One")
        val b = JSONObject().put("t", "Two")
        val sent = mapOf("2026-12-01" to JournalSync.fingerprint(a), "2026-11-30" to "old")
        val body = JournalSync.changes(mapOf("2026-12-01" to a, "2026-12-02" to b), sent)
        assertEquals(setOf("2026-12-02", "2026-11-30"), body.keys().asSequence().toSet())
        assertEquals("Two", body.getJSONObject("2026-12-02").getString("t"))
        assertTrue(body.isNull("2026-11-30"))
        assertEquals(0, JournalSync.changes(mapOf("2026-12-01" to a), mapOf("2026-12-01" to JournalSync.fingerprint(a))).length())
    }

    @Test
    fun macNoteReplacesTheOneItWasWrittenOver() {
        assertEquals("New", JournalSync.merge("Old", "Old", "New"))
        assertEquals("New", JournalSync.merge("Old ", "Old", "New"))
        assertEquals("New", JournalSync.merge("", "", "New"))
    }

    @Test
    fun macNoteWithWhatThePhoneAddedSince() {
        // A spoken note added to the end here while the Mac edited
        assertEquals("Went out, then home.\n\nSpoken", JournalSync.merge("Went out.\n\nSpoken", "Went out.", "Went out, then home."))
        // Added to the start
        assertEquals("Morning\n\nWent out, then home.", JournalSync.merge("Morning\n\nWent out.", "Went out.", "Went out, then home."))
    }

    @Test
    fun macNoteBesideOneChangedHere() {
        assertEquals("Stayed in\n\nWent out, then home.", JournalSync.merge("Stayed in", "Went out.", "Went out, then home."))
        assertEquals("Mac's", JournalSync.merge("", "Old", "Mac's"))
    }

    @Test
    fun autosavesInARowAfterAClash() {
        // Each Mac save is written over the one before; the phone's part stays once
        var note = JournalSync.merge("Stayed in", "Went", "Went out")!!
        note = JournalSync.merge(note, "Went out", "Went out today")!!
        note = JournalSync.merge(note, "Went out today", "Went out today, late")!!
        assertEquals("Stayed in\n\nWent out today, late", note)
    }

    @Test
    fun comparedAsNotesAreKept() {
        // The phone keeps notes with spaces tidied, so the Mac's base still matches
        assertEquals("Went out. Then home, late.", JournalSync.merge("Went out. Then home.", "Went out.  Then home.\t", "Went out. Then home, late."))
    }

    @Test
    fun clearingOnTheMac() {
        assertNull(JournalSync.merge("Old", "Old", ""))
        // Changed here meanwhile: kept
        assertEquals("Stayed in", JournalSync.merge("Stayed in", "Old", ""))
    }

    @Test
    fun sameTextIsNoChange() {
        assertEquals("Same", JournalSync.merge("Same", "Before", "Same"))
    }

    @Test
    fun editsInOrder() {
        val json = JSONObject()
            .put("-b", JSONObject().put("id", "2").put("date", "2026-12-03").put("t", "Second").put("b", "First"))
            .put("-a", JSONObject().put("id", "1").put("date", "2026-12-03").put("t", "First").put("b", ""))
            .put("-c", JSONObject().put("id", "3").put("date", "nope").put("t", "x"))
        val edits = JournalSync.edits(json)
        assertEquals(listOf("1", "2"), edits.map { it.id })
        assertEquals(LocalDate.of(2026, 12, 3), edits[0].date)
        assertEquals("First", edits[1].base)
        assertTrue(JournalSync.edits(null).isEmpty())
    }
}
