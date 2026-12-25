package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AheadRulesTest {

    private fun now(on: Boolean = true, showing: Boolean = true, locked: Boolean = false, saving: Boolean = false, screenOn: Boolean = true) =
        AheadRules.Now(on, showing, locked, saving, screenOn)

    @Test fun readsWhenHomeShowsUnlocked() = assertTrue(AheadRules.reads(now()))

    @Test fun neverWhenOffLeftLockedOrSaving() {
        assertFalse(AheadRules.reads(now(on = false)))
        assertFalse(AheadRules.reads(now(showing = false)))
        assertFalse(AheadRules.reads(now(locked = true)))
        assertFalse(AheadRules.reads(now(saving = true)))
        assertFalse(AheadRules.reads(now(screenOn = false)))
    }

    @Test fun aPageIsDueAfterItsMinutes() {
        val every = AheadRules.everyMs(5)
        assertTrue(AheadRules.due(null, 1_000L, every))
        assertFalse(AheadRules.due(1_000L, 1_000L + every - 1, every))
        assertTrue(AheadRules.due(1_000L, 1_000L + every, every))
        assertTrue(AheadRules.due(9_000L, 1_000L, every))
    }

    @Test fun aNewerReadIsNeverReplaced() {
        assertTrue(AheadRules.keeps(null, 500L))
        assertTrue(AheadRules.keeps(400L, 500L))
        assertFalse(AheadRules.keeps(600L, 500L))
    }

    @Test fun minutesStayInRange() {
        assertEquals(60_000L, AheadRules.everyMs(0))
        assertEquals(300_000L, AheadRules.everyMs(5))
        assertEquals(7_200_000L, AheadRules.everyMs(9_999))
    }

    @Test fun onPhoneHoldsOnlyWhileReadingOnThatThread() {
        assertFalse(OnPhone.now)
        OnPhone.only {
            assertTrue(OnPhone.now)
            OnPhone.only { assertTrue(OnPhone.now) }
            assertTrue(OnPhone.now)
            var other = true
            Thread { other = OnPhone.now }.apply { start(); join() }
            assertFalse(other)
        }
        assertFalse(OnPhone.now)
        runCatching { OnPhone.only { error("made up") } }
        assertFalse(OnPhone.now)
    }

    @Test fun anEditIsOnlyCoveredByAReadThatBeganAfterIt() {
        assertTrue(AheadRules.covers(null, 0L))
        assertFalse(AheadRules.covers(null, 500L))
        assertFalse(AheadRules.covers(499L, 500L))
        assertTrue(AheadRules.covers(500L, 500L))
    }

    @Test fun unchangedDataIsSkippedUntilItsOld() {
        val every = AheadRules.everyMs(5)
        var asked = 0
        val same = { asked++; false }
        assertFalse(AheadRules.again(1_000L, 1_000L + every - 1, every, same))
        assertEquals(0, asked)
        assertFalse(AheadRules.again(1_000L, 1_000L + every, every, same))
        assertEquals(1, asked)
        assertTrue(AheadRules.again(1_000L, 1_000L + every, every) { true })
        assertTrue(AheadRules.again(1_000L, 1_000L + every * 6, every, same))
        assertTrue(AheadRules.again(null, 1_000L, every, same))
        assertEquals(1, asked)
    }

    @Test fun aRoundEndsAfterAFewSeconds() {
        assertFalse(AheadRules.over(1_000L, 1_000L + AheadRules.ROUND_MS - 1))
        assertTrue(AheadRules.over(1_000L, 1_000L + AheadRules.ROUND_MS))
    }

    @Test fun onlyAPageThatTookMostOfTheRoundRests() {
        val every = AheadRules.everyMs(5)
        assertTrue(AheadRules.gaveUp(0L, AheadRules.ROUND_MS))
        assertFalse(AheadRules.gaveUp(4_900L, 5_000L))
        assertFalse(AheadRules.rests(null, 1_000L, every))
        assertTrue(AheadRules.rests(1_000L, 1_000L + every, every))
        assertFalse(AheadRules.rests(1_000L, 1_000L + every * 6, every))
    }

    @Test fun aReadStopsAtItsNextLook() {
        var stop = false
        var rows = 0
        val read = {
            repeat(10) {
                OnPhone.goOn()
                rows++
                if (rows == 4) stop = true
            }
        }
        assertTrue(runCatching { OnPhone.only({ stop }, read) }.exceptionOrNull() is OnPhone.Stopped)
        assertEquals(4, rows)
        assertFalse(OnPhone.now)
        read()
        assertEquals(14, rows)
    }

    @Test fun aStoppedReadStaysStoppedWhenAPartOfItSwallowsTheStop() {
        var stop = true
        val read = {
            runCatching { OnPhone.goOn() }
            stop = false
            OnPhone.goOn()
        }
        assertTrue(runCatching { OnPhone.only({ stop }, read) }.exceptionOrNull() is OnPhone.Stopped)
    }
}
