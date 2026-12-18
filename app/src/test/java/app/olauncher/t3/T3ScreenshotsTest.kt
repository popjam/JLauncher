package app.olauncher.t3

import app.olauncher.t3.T3Screenshots.Shot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class T3ScreenshotsTest {
    private val now = 100_000_000L
    private fun shot(id: Long, minsAgo: Int, name: String = "Screenshot_$id.png") = Shot(id, name, now - minsAgo * 60_000L)

    @Test
    fun recentKeepsLastTenMinutesNewestFirst() {
        val shots = listOf(shot(1, 12), shot(2, 1), shot(3, 9))
        assertEquals(listOf(2L, 3L), T3Screenshots.shown(shots, now, all = false, addedNames = emptyList()).map { it.id })
    }

    @Test
    fun recentCapsAtSix() {
        val shots = (1L..9L).map { shot(it, it.toInt() % 5) }
        assertEquals(6, T3Screenshots.shown(shots, now, all = false, addedNames = emptyList()).size)
    }

    @Test
    fun allIgnoresAgeAndCapsAtTwelve() {
        val shots = (1L..20L).map { shot(it, it.toInt() * 60) }
        val shown = T3Screenshots.shown(shots, now, all = true, addedNames = emptyList())
        assertEquals(12, shown.size)
        assertEquals(1L, shown.first().id)
    }

    @Test
    fun hidesAddedEvenAsJpgAndTapped() {
        val shots = listOf(shot(1, 1), shot(2, 2), shot(3, 3))
        val shown = T3Screenshots.shown(shots, now, all = false, addedNames = listOf("screenshot_1.jpg"), tapped = setOf(3L))
        assertEquals(listOf(2L), shown.map { it.id })
    }

    @Test
    fun screenshotFolders() {
        assertTrue(T3Screenshots.isScreenshotFolder("Pictures/Screenshots/"))
        assertTrue(T3Screenshots.isScreenshotFolder("DCIM/Screenshots/"))
        assertTrue(T3Screenshots.isScreenshotFolder("/storage/emulated/0/Pictures/Screenshots/a.png"))
        assertFalse(T3Screenshots.isScreenshotFolder("DCIM/Camera/"))
        assertFalse(T3Screenshots.isScreenshotFolder(null))
    }
}
