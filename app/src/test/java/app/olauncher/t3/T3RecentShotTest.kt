package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class T3RecentShotTest {
    private val now = 1_000_000_000L
    private fun shot(id: Long, name: String, agoMs: Long) = T3Screenshots.Shot(id, name, now - agoMs)

    @Test fun theNewestUnderFiveMinutesIsOffered() {
        val shots = listOf(shot(1, "a.png", 60_000), shot(2, "b.png", 10_000))
        assertEquals(2L, T3Screenshots.recent(shots, emptyList(), now)?.id)
    }

    @Test fun olderThanFiveMinutesIsNot() {
        assertNull(T3Screenshots.recent(listOf(shot(1, "a.png", 5 * 60_000L)), emptyList(), now))
    }

    @Test fun alreadyAddedIsNot() {
        assertNull(T3Screenshots.recent(listOf(shot(1, "Screenshot_1.png", 1_000)), listOf("screenshot_1.jpg"), now))
    }

    @Test fun onlyTheNewestCounts() {
        val shots = listOf(shot(1, "a.png", 1_000), shot(2, "b.png", 500))
        assertNull(T3Screenshots.recent(shots, listOf("b.png"), now))
    }

    @Test fun nothingWithoutScreenshots() {
        assertNull(T3Screenshots.recent(emptyList(), emptyList(), now))
    }

    @Test fun burstTakesEverythingFromTheMinuteBeforeTheNewest() {
        val shots = listOf(shot(1, "old.png", 3 * 60_000L), shot(2, "a.jpg", 50_000), shot(3, "b.png", 20_000), shot(4, "c.png", 2_000))
        assertEquals(listOf(2L, 3L, 4L), T3Screenshots.burst(shots, emptyList(), now).map { it.id })
    }

    @Test fun burstLeavesOutAdded() {
        val shots = listOf(shot(1, "a.png", 30_000), shot(2, "b.png", 1_000))
        assertEquals(listOf(2L), T3Screenshots.burst(shots, listOf("a.jpg"), now).map { it.id })
    }

    @Test fun burstIsEmptyWhenNothingIsFresh() {
        assertEquals(emptyList<Long>(), T3Screenshots.burst(listOf(shot(1, "a.png", 6 * 60_000L)), emptyList(), now).map { it.id })
    }

    @Test fun burstCountsFromAnOlderSuggestion() {
        val shots = listOf(shot(1, "a.png", 4 * 60_000L), shot(2, "b.png", 3 * 60_000L + 30_000))
        assertEquals(listOf(1L, 2L), T3Screenshots.burst(shots, emptyList(), now).map { it.id })
    }

    @Test fun cameraAndScreenshotFolders() {
        org.junit.Assert.assertTrue(T3Screenshots.isRecentFolder("DCIM/Camera/"))
        org.junit.Assert.assertTrue(T3Screenshots.isRecentFolder("Pictures/Screenshots/"))
        org.junit.Assert.assertFalse(T3Screenshots.isRecentFolder("Pictures/WhatsApp/"))
    }
}
