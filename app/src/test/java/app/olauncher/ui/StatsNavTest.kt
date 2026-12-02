package app.olauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsNavTest {

    private val slop = 16f

    @Test
    fun smallMovesStayUndecided() {
        assertEquals(ChartTouch.Way.UNDECIDED, ChartTouch.decide(0f, 0f, slop))
        assertEquals(ChartTouch.Way.UNDECIDED, ChartTouch.decide(10f, -12f, slop))
        assertEquals(ChartTouch.Way.UNDECIDED, ChartTouch.decide(16f, 0f, slop))
    }

    @Test
    fun sidewaysPastSlopDragsAlongTheChart() {
        assertEquals(ChartTouch.Way.ALONG, ChartTouch.decide(17f, 3f, slop))
        assertEquals(ChartTouch.Way.ALONG, ChartTouch.decide(-30f, 20f, slop))
    }

    @Test
    fun upOrDownLeavesItToThePage() {
        assertEquals(ChartTouch.Way.ACROSS, ChartTouch.decide(4f, 17f, slop))
        assertEquals(ChartTouch.Way.ACROSS, ChartTouch.decide(20f, -25f, slop))
        // Diagonal: not clearly sideways, so the page scrolls
        assertEquals(ChartTouch.Way.ACROSS, ChartTouch.decide(20f, 20f, slop))
    }

    @Test
    fun scrollRestoreStopsWhenThereMovedOrLate() {
        // Content not tall enough yet: clamped short of the target, try again
        assertTrue(ScrollRestore.keepTrying(placed = 400, now = 400, target = 900, elapsedMs = 100))
        // Reached
        assertFalse(ScrollRestore.keepTrying(placed = 900, now = 900, target = 900, elapsedMs = 100))
        // The finger moved it
        assertFalse(ScrollRestore.keepTrying(placed = 400, now = 350, target = 900, elapsedMs = 100))
        // Too late
        assertFalse(ScrollRestore.keepTrying(placed = 400, now = 400, target = 900, elapsedMs = ScrollRestore.RESTORE_MS + 1))
    }
}
