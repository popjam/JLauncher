package app.olauncher.t3

import app.olauncher.t3.T3ScreenRules.Refusal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3ScreenRulesTest {

    private val fine = T3ScreenRules.State(
        assistantOn = true, picturesOn = true, screenOn = true, keyguard = false, lockdown = false,
        service = true, frontKnown = true, ownPage = false, overlay = false, password = false,
    )

    @Test
    fun refusals() {
        assertNull(T3ScreenRules.refusal(fine))
        assertEquals(Refusal.OFF, T3ScreenRules.refusal(fine.copy(assistantOn = false)))
        assertEquals(Refusal.OFF, T3ScreenRules.refusal(fine.copy(picturesOn = false, screenOn = false)))
        assertEquals(Refusal.SCREEN_OFF, T3ScreenRules.refusal(fine.copy(screenOn = false, keyguard = true)))
        assertEquals(Refusal.LOCKED, T3ScreenRules.refusal(fine.copy(keyguard = true, lockdown = true)))
        assertEquals(Refusal.LOCKDOWN, T3ScreenRules.refusal(fine.copy(lockdown = true)))
        assertEquals(Refusal.UNAVAILABLE, T3ScreenRules.refusal(fine.copy(service = false)))
        assertEquals(Refusal.UNAVAILABLE, T3ScreenRules.refusal(fine.copy(frontKnown = false)))
        assertEquals(Refusal.PRIVATE, T3ScreenRules.refusal(fine.copy(ownPage = true, frontKnown = false)))
        assertEquals(Refusal.PRIVATE, T3ScreenRules.refusal(fine.copy(overlay = true)))
        assertEquals(Refusal.PRIVATE, T3ScreenRules.refusal(fine.copy(password = true)))
    }

    @Test
    fun onlyFreshPushes() {
        assertTrue(T3ScreenRules.fresh(100_000, 129_000))
        assertFalse(T3ScreenRules.fresh(100_000, 131_000))
        assertFalse(T3ScreenRules.fresh(0, 1_000))
        assertFalse(T3ScreenRules.fresh(200_000, 100_000))
    }

    @Test
    fun ids() {
        assertTrue(T3ScreenRules.validId("a1B2-c3_d4.e5"))
        listOf("", ".", "..", "a/b", "a?b", "x".repeat(129)).forEach { assertFalse(it, T3ScreenRules.validId(it)) }
        val used = (1..60).fold(emptyList<String>()) { list, n -> T3ScreenRules.remember(list, "id$n") }
        assertEquals(T3ScreenRules.MAX_USED, used.size)
        assertEquals("id60", used.last())
    }

    @Test
    fun sizes() {
        assertEquals(720 to 1600, T3ScreenRules.size(1080, 2400))
        assertEquals(1600 to 720, T3ScreenRules.size(2400, 1080))
        assertEquals(480 to 854, T3ScreenRules.size(480, 854))
    }

    @Test
    fun aBlackMiddleIsProtected() {
        val pixels = IntArray(100 * 100) { 0xFF000000.toInt() }
        for (i in 0 until 500) pixels[i] = -1
        assertTrue(T3ScreenRules.blank(pixels, 100, 100))
        pixels[50 * 100 + 50] = 0xFF010101.toInt()
        assertFalse(T3ScreenRules.blank(pixels, 100, 100))
    }
}
