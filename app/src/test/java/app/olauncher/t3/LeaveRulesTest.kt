package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeaveRulesTest {

    @Test
    fun theAssistantDiscardsWhatIsBeingRecorded() {
        assertEquals(OnLeave.DISCARD, LeaveRules.onLeave(discards = true, away = false, recording = true, writingOut = false))
        assertEquals(OnLeave.DISCARD, LeaveRules.onLeave(discards = true, away = false, recording = true, writingOut = true))
    }

    @Test
    fun otherPagesKeepTheWords() {
        assertEquals(OnLeave.WRITE, LeaveRules.onLeave(discards = false, away = false, recording = true, writingOut = false))
        assertEquals(OnLeave.NOTHING, LeaveRules.onLeave(discards = false, away = false, recording = true, writingOut = true))
    }

    @Test
    fun aPickerOnlyPauses() {
        assertEquals(OnLeave.NOTHING, LeaveRules.onLeave(discards = true, away = true, recording = true, writingOut = false))
        assertFalse(LeaveRules.quiet(discards = true, away = true))
    }

    @Test
    fun wordsBeingWrittenOutAreLeftToFinishQuietly() {
        assertEquals(OnLeave.NOTHING, LeaveRules.onLeave(discards = true, away = false, recording = false, writingOut = true))
        assertTrue(LeaveRules.quiet(discards = true, away = false))
        assertFalse(LeaveRules.quiet(discards = false, away = false))
    }
}
