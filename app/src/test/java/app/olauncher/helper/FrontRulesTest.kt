package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrontRulesTest {

    private val own = "app.olauncher"
    private val blockable = setOf("game", "video")

    private fun window(pkg: String?, app: Boolean = true, focused: Boolean = false, layer: Int = 0, covers: Boolean = true) =
        FrontRules.Window(pkg, app, focused, layer, covers)

    private fun front(top: String?, seen: String? = "game", calling: Boolean = false) = FrontRules.front(top, seen, own, calling) { it in blockable }

    @Test
    fun `a notification, the shade, a keyboard or a bubble over the app leaves the app in front`() {
        val app = window("game", layer = 0)
        assertEquals("game", FrontRules.top(listOf(window("com.android.systemui", app = false, focused = true, layer = 3), app)))
        assertEquals("game", FrontRules.top(listOf(window(own, app = false, layer = 5), window(null, app = false, layer = 4), app)))
    }

    @Test
    fun `the focused app window counts before a higher one`() {
        assertEquals("game", FrontRules.top(listOf(window("video", layer = 2), window("game", focused = true, layer = 1))))
    }

    @Test
    fun `without focus the highest app window that covers the screen counts`() {
        assertEquals("video", FrontRules.top(listOf(window("game", layer = 1), window("video", layer = 2), window("pip", layer = 3, covers = false))))
        assertNull(FrontRules.top(emptyList()))
        assertNull(FrontRules.top(listOf(window(null, focused = true), window("game"))))
    }

    @Test
    fun `an app really in front is checked whatever was seen last`() {
        assertEquals(FrontRules.Front("game", false), front("game", seen = own))
        assertEquals(FrontRules.Front("game", false), front("game", seen = null))
        assertEquals(FrontRules.Front("video", false), front("video", seen = "game"))
    }

    @Test
    fun `a call or a permission dialog on top holds the block back`() {
        assertEquals(FrontRules.Front("game", true), front("com.android.permissioncontroller"))
        assertEquals(FrontRules.Front("game", true), front("com.android.dialer", calling = true))
    }

    @Test
    fun `when it can't be told the app seen last is checked, except during a call`() {
        assertEquals(FrontRules.Front("game", false), front(null))
        assertEquals(FrontRules.Front("game", true), front(null, calling = true))
    }

    @Test
    fun `the windows are looked at while something may block or the app in front may be missed`() {
        assertEquals(true, FrontRules.looks(true, "game", own, systemOnTop = false, homeInFront = false))
        assertEquals(true, FrontRules.looks(true, own, own, systemOnTop = false, homeInFront = true))
        assertEquals(true, FrontRules.looks(false, null, own, systemOnTop = false, homeInFront = false))
        assertEquals(true, FrontRules.looks(false, own, own, systemOnTop = false, homeInFront = false))
        assertEquals(true, FrontRules.looks(false, "game", own, systemOnTop = true, homeInFront = false))
        assertEquals(false, FrontRules.looks(false, "game", own, systemOnTop = false, homeInFront = false))
        assertEquals(false, FrontRules.looks(false, own, own, systemOnTop = false, homeInFront = true))
    }

    @Test
    fun `a chat of JLauncher's over an app hides which app is under it, its own page doesn't`() {
        assertEquals(true, FrontRules.hides(own, own, homeInFront = false))
        assertEquals(true, FrontRules.hides(null, own, homeInFront = true))
        assertEquals(false, FrontRules.hides(own, own, homeInFront = true))
        assertEquals(false, FrontRules.hides("game", own, homeInFront = false))
    }

    @Test
    fun `JLauncher in front is never the app`() {
        assertEquals(FrontRules.Front(own, false), front(own))
    }
}
