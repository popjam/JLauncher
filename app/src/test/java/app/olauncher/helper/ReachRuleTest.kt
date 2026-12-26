package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReachRuleTest {

    private val wait = 10_000L
    private val rule = ReachRule()

    @Test
    fun noNetworkCountsOnceItHasLasted() {
        rule.network(1_000, there = false, internet = false, wait)
        assertTrue(rule.phoneOff)
        assertNull(rule.away(10_999, wait))
        assertEquals(10_000L, rule.nextIn(1_000, wait))
        rule.network(5_000, there = false, internet = false, wait)
        assertEquals(Away.PHONE, rule.away(11_000, wait))
        assertNull(rule.nextIn(11_000, wait))
        rule.network(20_000, there = true, internet = true, wait)
        assertNull(rule.away(20_000, wait))
        assertFalse(rule.phoneOff)
    }

    @Test
    fun aShortDropNeverShows() {
        rule.network(0, there = false, internet = false, wait)
        rule.network(4_000, there = true, internet = true, wait)
        rule.network(8_000, there = false, internet = false, wait)
        assertNull(rule.away(12_000, wait))
        assertEquals(Away.PHONE, rule.away(18_000, wait))
    }

    @Test
    fun requestsThatFailWithNoNetworkDontBlameTheComputer() {
        rule.network(0, there = false, internet = false, wait)
        rule.failed(1_000, wait)
        rule.failed(15_000, wait)
        rule.network(16_000, there = true, internet = true, wait)
        assertNull(rule.away(30_000, wait))
        assertNull(rule.nextIn(16_000, wait))
    }

    @Test
    fun oneFailedRequestAsksOnceMoreAndNeverShowsByItself() {
        rule.failed(0, wait)
        assertNull(rule.away(60_000, wait))
        assertEquals(10_000L, rule.nextIn(0, wait))
        assertFalse(rule.looksNow(9_999, wait))
        assertTrue(rule.looksNow(10_000, wait))
        assertFalse(rule.looksNow(11_000, wait))
        assertNull(rule.nextIn(11_000, wait))
        rule.answered()
        assertNull(rule.away(12_000, wait))
    }

    @Test
    fun theComputerIsAwayWhenRequestsKeepFailing() {
        rule.failed(0, wait)
        rule.failed(3_000, wait)
        assertNull(rule.away(20_000, wait))
        rule.failed(10_000, wait)
        assertEquals(Away.COMPUTER, rule.away(10_000, wait))
        assertFalse(rule.phoneOff)
        assertFalse(rule.looksNow(20_000, wait))
        rule.answered()
        assertNull(rule.away(10_000, wait))
    }

    @Test
    fun aWifiWithoutInternetIsThePhonesFaultUntilSomethingAnswers() {
        rule.network(0, there = true, internet = false, wait)
        assertTrue(rule.phoneOff)
        assertTrue(rule.looksNow(10_000, wait))
        rule.failed(13_000, wait)
        assertEquals(Away.PHONE, rule.away(13_000, wait))
        rule.answered()
        assertNull(rule.away(13_000, wait))
        rule.network(14_000, there = true, internet = false, wait)
        assertFalse(rule.phoneOff)
    }

    @Test
    fun arrivingLooksAgainAtMostOnceAMinute() {
        assertFalse(rule.looksOnArrival(100_000))
        rule.failed(0, wait)
        rule.failed(10_000, wait)
        assertFalse(rule.looksOnArrival(60_000))
        assertTrue(rule.looksOnArrival(70_000))
        rule.failed(73_000, wait)
        assertEquals(Away.COMPUTER, rule.away(73_000, wait))
        assertFalse(rule.looksOnArrival(80_000))
    }

    @Test
    fun noWaitShowsAtOnce() {
        rule.failed(5, 0)
        assertEquals(Away.COMPUTER, rule.away(5, 0))
        rule.network(6, there = false, internet = false, 0)
        assertEquals(Away.PHONE, rule.away(6, 0))
    }

    @Test
    fun aReturningNetworkKeepsAnAwayComputerAndLooksOnce() {
        rule.failed(0, wait)
        rule.failed(10_000, wait)
        rule.network(20_000, there = false, internet = false, wait)
        rule.network(25_000, there = true, internet = false, wait)
        rule.network(26_000, there = true, internet = true, wait)
        assertEquals(Away.COMPUTER, rule.away(26_000, wait))
        assertTrue(rule.looksNow(26_000, wait))
        assertFalse(rule.looksNow(26_100, wait))
        rule.answered()
        assertNull(rule.away(27_000, wait))
    }

    @Test
    fun anOldFailureDoesntSkipTheWait() {
        rule.failed(0, wait)
        rule.failed(3_600_000, wait)
        assertNull(rule.away(3_600_000, wait))
        assertEquals(10_000L, rule.nextIn(3_600_000, wait))
        rule.failed(3_610_000, wait)
        assertEquals(Away.COMPUTER, rule.away(3_610_000, wait))
    }

    @Test
    fun anOldOfflineIsntShownUntilCheckedAgain() {
        rule.failed(0, wait)
        rule.failed(10_000, wait)
        rule.forgetOld(69_999)
        assertEquals(Away.COMPUTER, rule.away(69_999, wait))
        rule.forgetOld(70_000)
        assertNull(rule.away(70_000, wait))
        assertFalse(rule.failing)
        rule.failed(75_000, wait)
        assertNull(rule.away(75_000, wait))
        assertTrue(rule.looksNow(85_000, wait))
        rule.failed(90_000, wait)
        assertEquals(Away.COMPUTER, rule.away(90_000, wait))
    }

    @Test
    fun anAnswerBetweenTwoFailuresStartsTheWaitAgain() {
        rule.failed(0, wait)
        assertTrue(rule.failing)
        rule.answered()
        assertFalse(rule.failing)
        rule.failed(12_000, wait)
        assertNull(rule.away(12_000, wait))
    }
}
