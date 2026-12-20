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
}
