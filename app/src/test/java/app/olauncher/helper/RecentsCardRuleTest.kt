package app.olauncher.helper

import app.olauncher.RecentsCardActivity
import app.olauncher.helper.RecentsCardRule.Open
import app.olauncher.helper.RecentsCardRule.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentsCardRuleTest {

    @Test
    fun madeOnceForAPage() {
        assertEquals(Step.MAKE, RecentsCardRule.step(on = true, inFront = true, onPage = true, cards = 0, behind = false))
        assertEquals(Step.NONE, RecentsCardRule.step(on = true, inFront = true, onPage = true, cards = 1, behind = false))
        assertEquals(Step.MAKE, RecentsCardRule.step(on = true, inFront = true, onPage = true, cards = 2, behind = false))
    }

    @Test
    fun madeAgainWhenOtherAppsCameInFrontOfIt() {
        assertEquals(Step.MAKE, RecentsCardRule.step(on = true, inFront = true, onPage = true, cards = 1, behind = true))
        assertEquals(Step.NONE, RecentsCardRule.step(on = true, inFront = true, onPage = false, cards = 1, behind = true))
        assertEquals(Step.REMOVE, RecentsCardRule.step(on = false, inFront = true, onPage = true, cards = 1, behind = true))
    }

    @Test
    fun neverMadeOnHomeOrOnceLeft() {
        assertEquals(Step.NONE, RecentsCardRule.step(on = true, inFront = true, onPage = false, cards = 0, behind = false))
        assertEquals(Step.NONE, RecentsCardRule.step(on = true, inFront = false, onPage = true, cards = 0, behind = false))
    }

    @Test
    fun offOnlyRemoves() {
        for (cards in 1..2) assertEquals(Step.REMOVE, RecentsCardRule.step(on = false, inFront = true, onPage = true, cards = cards, behind = false))
        assertEquals(Step.NONE, RecentsCardRule.step(on = false, inFront = true, onPage = true, cards = 0, behind = false))
    }

    @Test
    fun aLostCardIsMadeAgainOnLeaving() {
        assertEquals(Step.MAKE, RecentsCardRule.leaving(on = true, due = true, screenOn = true, cards = 0))
        assertEquals(Step.NONE, RecentsCardRule.leaving(on = true, due = true, screenOn = true, cards = 1))
        assertEquals(Step.NONE, RecentsCardRule.leaving(on = true, due = false, screenOn = true, cards = 0))
        assertEquals(Step.NONE, RecentsCardRule.leaving(on = true, due = true, screenOn = false, cards = 0))
        assertEquals(Step.NONE, RecentsCardRule.leaving(on = false, due = true, screenOn = true, cards = 0))
    }

    @Test
    fun opening() {
        assertEquals(Open.STAY, RecentsCardRule.open(onHome = false, remembered = true, locked = false))
        assertEquals(Open.STAY, RecentsCardRule.open(onHome = false, remembered = false, locked = false))
        assertEquals(Open.RESTORE, RecentsCardRule.open(onHome = true, remembered = true, locked = false))
        assertEquals(Open.HOME, RecentsCardRule.open(onHome = true, remembered = false, locked = false))
    }

    @Test
    fun aPageStillOpenAndNowLockedGoesHome() {
        assertEquals(Open.HOME, RecentsCardRule.open(onHome = false, remembered = false, locked = true))
        assertEquals(Open.HOME, RecentsCardRule.open(onHome = false, remembered = true, locked = true))
    }

    @Test
    fun theCardIsNotJLauncherInFront() {
        assertTrue(RecentsCardRule.isCard(RecentsCardActivity::class.java.name))
        assertFalse(RecentsCardRule.isCard("app.olauncher.MainActivity"))
        assertFalse(RecentsCardRule.isCard(null))
    }

    @Test
    fun waitsWhileThePageIsBeingTouched() {
        assertEquals(800L, RecentsCardRule.quietIn(sinceOpened = 700, sinceTouched = 900))
        assertEquals(800L, RecentsCardRule.quietIn(sinceOpened = 700, sinceTouched = 60_000))
        assertEquals(0L, RecentsCardRule.quietIn(sinceOpened = 1500, sinceTouched = 60_000))
        assertEquals(1300L, RecentsCardRule.quietIn(sinceOpened = 700, sinceTouched = 200))
        assertEquals(0L, RecentsCardRule.quietIn(sinceOpened = 2000, sinceTouched = 1500))
    }

    @Test
    fun keepsWaitingHoweverLongThePageMoves() {
        assertEquals(1400L, RecentsCardRule.quietIn(sinceOpened = 5500, sinceTouched = 100))
        assertEquals(1500L, RecentsCardRule.quietIn(sinceOpened = 60_000, sinceTouched = 0))
        assertEquals(0L, RecentsCardRule.quietIn(sinceOpened = 60_000, sinceTouched = 1500))
    }
}
