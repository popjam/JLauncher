package app.olauncher.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

class PhoneRulesTest {

    private val now = ZonedDateTime.of(2026, 12, 22, 8, 30, 20, 0, ZoneId.of("Australia/Melbourne"))

    private fun next(hour: Int, minute: Int, vararg days: DayOfWeek) =
        PhoneRules.nextAlarm(now, hour, minute, days.toSet()).toLocalDateTime().toString()

    @Test
    fun readsTimesAndDays() {
        assertEquals(7 to 5, PhoneRules.time("7:05"))
        assertNull(PhoneRules.time("24:00"))
        assertNull(PhoneRules.time("7am"))
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY), PhoneRules.days(listOf("sun", "Mon")))
        assertNull(PhoneRules.days(listOf("monday")))
        assertEquals(emptySet<DayOfWeek>(), PhoneRules.days(null))
        assertEquals(1, PhoneRules.calendarDay(DayOfWeek.SUNDAY))
        assertEquals(2, PhoneRules.calendarDay(DayOfWeek.MONDAY))
    }

    @Test
    fun nextAlarmIsTheFirstOneAfterNow() {
        assertEquals("2026-12-22T09:00", next(9, 0))
        assertEquals("2026-12-23T08:30", next(8, 30))
        assertEquals("2026-12-28T07:00", next(7, 0, DayOfWeek.MONDAY))
        assertEquals("2026-12-29T07:00", next(7, 0, DayOfWeek.TUESDAY))
    }

    @Test
    fun volumeStaysInRange() {
        assertEquals(8, PhoneRules.volumeIndex(50, 0, 15))
        assertEquals(1, PhoneRules.volumeIndex(0, 1, 7))
        assertEquals(7, PhoneRules.volumeIndex(100, 1, 7))
    }

    @Test
    fun brightnessFollowsTheSlider() {
        assertEquals(1, PhoneRules.brightnessLevel(0, 1, 255))
        assertEquals(255, PhoneRules.brightnessLevel(100, 1, 255))
        assertTrue(PhoneRules.brightnessLevel(50, 1, 255) in 20..25)
        (0..100 step 10).forEach { assertEquals(it.toDouble(), PhoneRules.brightnessPercent(PhoneRules.brightnessLevel(it, 1, 4095), 1, 4095).toDouble(), 1.0) }
    }

    @Test
    fun expiredAndOldCommands() {
        fun command(at: Long, expiresAt: Long) = AssistantRules.parse("p", JSONObject().put("op", "torch.set").put("at", at).put("expiresAt", expiresAt))!!
        val day = AssistantRules.MAX_AGE_MS
        assertFalse(AssistantRules.expired(command(1000, 0), 5 * day))
        assertFalse(AssistantRules.expired(command(1000, 2000), 2000))
        assertTrue(AssistantRules.expired(command(1000, 2000), 2001))
        assertTrue(AssistantRules.tooOld(command(1000, 0), 1001 + day))
        assertFalse(AssistantRules.tooOld(command(1000, 6 * day), 3 * day))
        assertTrue(AssistantRules.tooOld(command(1000, 2 * day), 3 * day))
    }
}
