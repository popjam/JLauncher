package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapGuardTest {

    private fun counted(times: List<Long>, real: Boolean = true): Int {
        val guard = TapGuard()
        return times.count { guard.down(it, real); guard.counts() }
    }

    @Test
    fun aFingerCounts() {
        val gaps = listOf(210L, 187, 240, 199, 223, 178, 265, 204, 190, 231, 216, 182)
        assertEquals(13, counted(gaps.runningFold(1_000L) { a, b -> a + b }))
    }

    @Test
    fun aClickerDoesnt() {
        assertTrue(counted((0 until 1_000).map { 1_000L + it * 100L }) <= TapGuard.SAME)
        assertEquals(1, counted((0 until 1_000).map { 1_000L + it * 10L }))
        assertEquals(0, counted(listOf(1_000L, 1_300L, 1_650L), real = false))
    }

    @Test
    fun aClickWithoutATouchDoesnt() {
        assertFalse(TapGuard().counts())
    }
}
