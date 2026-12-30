package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyDragRulesTest {

    private val screen = ReplyBubbleRules.Screen(480, 854, 36, 48)
    private val size = 84
    private val rules = ReplyDragRules(screen, size)

    @Test
    fun theFaceStaysOnTheScreen() {
        assertEquals(0, rules.x(-50))
        assertEquals(480 - size, rules.x(900))
        assertEquals(36, rules.y(0))
        assertEquals(854 - 48 - size, rules.y(900))
    }

    @Test
    fun zonesAreTheBubblesOwn() {
        for (x in 0..(480 - size) step 7) for (y in 36..(854 - 48 - size) step 7) {
            assertEquals(ReplyBubbleRules.zone(screen, x + size / 2, y + size / 2, size), rules.zone(x, y))
        }
    }

    @Test
    fun aDragEndsWhenTheBubbleMayNotShow() {
        assertFalse(ReplyDragRules.ends(on = true, locked = false, blocked = false, screenUsable = true))
        assertTrue(ReplyDragRules.ends(on = false, locked = false, blocked = false, screenUsable = true))
        assertTrue(ReplyDragRules.ends(on = true, locked = true, blocked = false, screenUsable = true))
        assertTrue(ReplyDragRules.ends(on = true, locked = false, blocked = true, screenUsable = true))
        assertTrue(ReplyDragRules.ends(on = true, locked = false, blocked = false, screenUsable = false))
    }
}
