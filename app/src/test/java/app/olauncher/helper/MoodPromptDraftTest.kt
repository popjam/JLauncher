package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MoodPromptDraftTest {

    private val day = LocalDate.of(2026, 11, 30)

    @Test
    fun draftForTheSameDayComesBack() {
        assertEquals("half written", MoodPrompt.Draft.restore("saved", "2026-11-30", "half written", day))
    }

    @Test
    fun draftFromAnotherDayIsIgnored() {
        assertEquals("saved", MoodPrompt.Draft.restore("saved", "2026-11-29", "yesterday's words", day))
        assertEquals("", MoodPrompt.Draft.restore(null, "2026-11-29", "yesterday's words", day))
    }

    @Test
    fun blankDraftFallsBackToTheSavedNote() {
        assertEquals("saved", MoodPrompt.Draft.restore("saved", "2026-11-30", "  ", day))
        assertEquals("saved", MoodPrompt.Draft.restore("saved", null, null, day))
    }

    @Test
    fun onlyNewTextIsKept() {
        assertTrue(MoodPrompt.Draft.worthKeeping("new words", null))
        assertTrue(MoodPrompt.Draft.worthKeeping("saved and more", "saved"))
        assertFalse(MoodPrompt.Draft.worthKeeping("saved ", "saved"))
        assertFalse(MoodPrompt.Draft.worthKeeping("   ", null))
    }
}
