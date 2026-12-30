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

    @Test
    fun theFirstMovePastTheSlopPicksItUp() {
        assertFalse(ReplyDragRules.starts(0f, 0f, 12))
        assertFalse(ReplyDragRules.starts(8f, -8f, 12))
        assertTrue(ReplyDragRules.starts(0f, -13f, 12))
        assertTrue(ReplyDragRules.starts(13f, 0f, 12))
        assertTrue(ReplyDragRules.starts(9f, 9f, 12))
    }

    @Test
    fun aFlickIsShortFastAndSideways() {
        assertTrue(ReplyDragRules.flicked(120f, 10f, 120, 1_400f, size))
        assertTrue(ReplyDragRules.flicked(-120f, 10f, 120, -1_400f, size))
        assertFalse(ReplyDragRules.flicked(40f, 0f, 60, 1_400f, size))
        assertFalse(ReplyDragRules.flicked(120f, 100f, 120, 1_400f, size))
        assertFalse(ReplyDragRules.flicked(10f, -200f, 120, 1_400f, size))
        assertFalse(ReplyDragRules.flicked(300f, 0f, 600, 1_400f, size))
        assertFalse(ReplyDragRules.flicked(200f, 0f, 250, 100f, size))
        assertFalse(ReplyDragRules.flicked(200f, 0f, 250, -1_400f, size))
    }

    @Test
    fun theFaceReachesAFingerThatTookTheWords() {
        assertEquals(1f, ReplyDragRules.gapLeft(0f, size), 0f)
        assertEquals(0.5f, ReplyDragRules.gapLeft(size * 0.75f, size), 0.001f)
        assertEquals(0f, ReplyDragRules.gapLeft(size * 1.5f, size), 0f)
        assertEquals(0f, ReplyDragRules.gapLeft(900f, size), 0f)
    }
}
