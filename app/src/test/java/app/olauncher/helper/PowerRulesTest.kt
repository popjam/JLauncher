package app.olauncher.helper

import android.view.accessibility.AccessibilityEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerRulesTest {

    private fun content(types: Int) = types and AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED != 0

    @Test
    fun everythingIsWatchedWhileSomethingMayBlock() {
        listOf(true, false).forEach { onScreen ->
            assertEquals(PowerRules.ALL_EVENTS, PowerRules.eventTypes(true, true, onScreen))
            assertEquals(PowerRules.ALL_EVENTS, PowerRules.eventTypes(false, false, onScreen))
        }
    }

    @Test
    fun contentIsLeftOutOnlyWithNothingWatchedOnScreen() {
        assertTrue(content(PowerRules.eventTypes(true, false, true)))
        val quiet = PowerRules.eventTypes(true, false, false)
        assertFalse(content(quiet))
        assertTrue(quiet and AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED != 0)
        assertTrue(quiet and AccessibilityEvent.TYPE_WINDOWS_CHANGED != 0)
        assertTrue(quiet and AccessibilityEvent.TYPE_VIEW_CLICKED != 0)
    }

    @Test
    fun checksSlowDownOnlyWithTheScreenOffAndNothingToBlock() {
        assertEquals(300_000L, PowerRules.nextCheckMs(300, false, false, false))
        assertEquals(15_000L, PowerRules.nextCheckMs(300, true, false, false))
        assertEquals(15_000L, PowerRules.nextCheckMs(300, false, true, false))
        assertEquals(15_000L, PowerRules.nextCheckMs(300, false, false, true))
        assertEquals(15_000L, PowerRules.nextCheckMs(15, false, false, false))
        assertEquals(15_000L, PowerRules.nextCheckMs(0, false, false, false))
    }

    @Test
    fun changesAreReadEveryMinuteWhileSomethingMayBlock() {
        assertEquals(60_000L, PowerRules.pullEveryMs(1, false))
        assertEquals(900_000L, PowerRules.pullEveryMs(15, false))
        assertEquals(60_000L, PowerRules.pullEveryMs(15, true))
    }

    @Test
    fun musicWaitsForItsTimeAndNoLonger() {
        assertEquals(0L, PowerRules.musicBackupInMs(0, 1_000, 1_000))
        assertEquals(600_000L, PowerRules.musicBackupInMs(15, 0, 300_000))
        assertEquals(0L, PowerRules.musicBackupInMs(15, 0, 5_000_000))
        assertEquals(900_000L, PowerRules.musicBackupInMs(15, 9_000_000, 0))
    }
}
