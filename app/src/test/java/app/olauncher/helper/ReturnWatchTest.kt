package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ReturnWatchTest {

    @Test fun backToAppOnceThePageIsLeftForHome() {
        val w = ReturnWatch()
        w.arm("com.app")
        assertNull(w.onPage(home = true, resumed = true))
        assertNull(w.onPage(home = false, resumed = true))
        assertNull(w.onPage(home = false, resumed = true))
        assertEquals("com.app", w.onPage(home = true, resumed = true))
        assertFalse(w.armed)
        assertNull(w.onPage(home = false, resumed = true))
        assertNull(w.onPage(home = true, resumed = true))
    }

    @Test fun nothingWhenNotArmed() {
        val w = ReturnWatch()
        assertNull(w.onPage(home = false, resumed = true))
        assertNull(w.onPage(home = true, resumed = true))
    }

    @Test fun leavingTheLauncherForgetsIt() {
        val w = ReturnWatch()
        w.arm("com.app")
        w.onPage(home = false, resumed = true)
        assertNull(w.onPage(home = true, resumed = false))
        assertFalse(w.armed)
    }

    @Test fun clearedStaysQuiet() {
        val w = ReturnWatch()
        w.arm("com.app")
        w.onPage(home = false, resumed = true)
        w.clear()
        assertNull(w.onPage(home = true, resumed = true))
    }
}
