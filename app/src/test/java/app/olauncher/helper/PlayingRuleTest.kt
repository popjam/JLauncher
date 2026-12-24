package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayingRuleTest {

    @Test
    fun aShortGapBetweenSongsStaysOn() {
        val rule = PlayingRule()
        assertFalse(rule.on(0, 5_000))
        assertTrue(rule.set(100, true))
        assertFalse(rule.set(200, true))
        assertTrue(rule.on(100, 5_000))
        rule.set(1_000, false)
        assertTrue(rule.on(5_999, 5_000))
        assertFalse(rule.on(6_000, 5_000))
        rule.set(3_000, true)
        assertTrue(rule.on(60_000, 5_000))
    }

    @Test
    fun noDelayMeansOffAtOnce() {
        val rule = PlayingRule()
        rule.set(0, true)
        rule.set(10, false)
        assertEquals(false, rule.on(10, 0))
    }
}
