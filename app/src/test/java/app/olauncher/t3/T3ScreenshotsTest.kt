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
    fun newestFirstAnyAge() {
        val shots = listOf(shot(1, 600), shot(2, 1), shot(3, 9))
        assertEquals(listOf(2L, 3L, 1L), T3Screenshots.page(shots, emptyList()).map { it.id })
    }

    @Test
    fun capsAtThirty() {
        val shots = (1L..50L).map { shot(it, it.toInt() * 60) }
        val shown = T3Screenshots.page(shots, emptyList())
        assertEquals(30, shown.size)
        assertEquals(1L, shown.first().id)
    }

    @Test
    fun leavesOutAddedEvenAsJpg() {
        val shots = listOf(shot(1, 1), shot(2, 2))
        assertEquals(listOf(2L), T3Screenshots.page(shots, listOf("screenshot_1.jpg")).map { it.id })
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
