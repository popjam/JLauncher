package app.olauncher.ui.t3ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class T3TextFollowsTest {

    @Test
    fun t3ListsAndPagesFollowIt() {
        listOf("t3.inbox", "t3.update", "t3.usage.provider", "t3.stats.history", "goosepipe.updates").forEach { assertTrue(it, T3TextContext.follows(it, "")) }
        assertTrue(T3TextContext.follows("folder", "t3"))
        assertTrue(T3TextContext.follows("folder", "t3/stats"))
    }

    @Test
    fun otherPagesDoNot() {
        assertFalse(T3TextContext.follows("folder", "massage"))
        assertFalse(T3TextContext.follows("folder", "t3x"))
        assertFalse(T3TextContext.follows("places", ""))
    }
}
