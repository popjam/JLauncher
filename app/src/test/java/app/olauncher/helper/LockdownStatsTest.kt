package app.olauncher.helper

import app.olauncher.data.MoodStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class LockdownStatsTest {

    private val hour = 3_600_000L
    private val zone: ZoneId = ZoneOffset.UTC
    private fun date(day: Int) = LocalDate.of(2026, 11, day)
    private fun ms(day: Int, hour: Int = 0, minute: Int = 0) = LocalDateTime.of(2026, 11, day, hour, minute).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test
    fun facesRunFromNoneToSixteenHours() {
        assertEquals(MoodStore.SAD, LockdownStats.faceFor(0))
        assertEquals(MoodStore.SAD, LockdownStats.faceFor(4 * hour - 1))
        assertEquals(MoodStore.MILDLY_SAD, LockdownStats.faceFor(4 * hour))
        assertEquals(MoodStore.NEUTRAL, LockdownStats.faceFor(8 * hour))
        assertEquals(MoodStore.MILDLY_HAPPY, LockdownStats.faceFor(15 * hour))
        assertEquals(MoodStore.HAPPY, LockdownStats.faceFor(16 * hour))
        assertEquals(MoodStore.HAPPY, LockdownStats.faceFor(24 * hour))
    }

    @Test
    fun daysWithoutLockdownCountAsNone() {
        val days = mapOf(date(10) to LockdownLog.Day(phoneMs = 2 * hour), date(12) to LockdownLog.Day(phoneMs = hour))
        val hours = LockdownStats.hoursByDay(days, date(13))
        assertEquals(listOf(date(10), date(11), date(12), date(13)), hours.keys.sorted())
        assertEquals(2f, hours[date(10)])
        assertEquals(0f, hours[date(11)])
        assertEquals(0f, hours[date(13)])
        assertTrue(LockdownStats.hoursByDay(emptyMap(), date(13)).isEmpty())
    }

    @Test
    fun stretchesJoinAcrossMidnight() {
        val days = mapOf(
            date(10) to LockdownLog.Day(spans = listOf(600 until 660, 23 * 60 until 1440)),
            date(11) to LockdownLog.Day(spans = listOf(0 until 390)),
            date(12) to LockdownLog.Day(spans = listOf(0 until 60)),
        )
        val stretches = LockdownStats.stretches(days)
        assertEquals(3, stretches.size)
        assertEquals(LocalDateTime.of(2026, 11, 10, 23, 0), stretches[1].start)
        assertEquals(LocalDateTime.of(2026, 11, 11, 6, 30), stretches[1].end)
        assertEquals(450L, stretches[1].minutes)
        // Not joined: the 11th didn't run to midnight
        assertEquals(60L, stretches[2].minutes)
        val longest = LockdownStats.longest(days, null, null, count = 2)
        assertEquals(listOf(450L, 60L), longest.map { it.minutes })
        // Counted on the day it ended
        assertEquals(listOf(60L), LockdownStats.longest(days, date(10), date(11)).map { it.minutes })
        assertEquals(listOf(450L), LockdownStats.longest(days, date(11), date(12)).map { it.minutes })
    }

    @Test
    fun breaksAreSummed() {
        val log = listOf(
            Breaks.Entry("a", ms(10, 21, 0), ms(10, 21, 5), "phone"),
            Breaks.Entry("b", ms(11, 21, 30), ms(11, 21, 40), "phone"),
            Breaks.Entry("c", ms(12, 9, 0), ms(12, 9, 3), "mac"),
            Breaks.Entry("d", ms(20, 9, 0), ms(20, 9, 3), "mac"),
        )
        val summary = LockdownStats.breakSummary(log, ms(10), ms(17), 7, 36 * hour, zone)
        assertEquals(3, summary.count)
        assertEquals(3 / 7f, summary.perDay, 0.001f)
        assertEquals(18 * 60_000L, summary.totalMs)
        assertEquals(6 * 60_000L, summary.averageMs)
        assertEquals(12 * hour, summary.lockedPerBreakMs)
        assertEquals(2, summary.byHour[21])
        assertEquals(listOf(21), summary.commonHours)
        val none = LockdownStats.breakSummary(log, ms(13), ms(17), 4, hour, zone)
        assertEquals(0, none.count)
        assertEquals(null, none.lockedPerBreakMs)
        assertTrue(none.commonHours.isEmpty())
    }

    private val full = 24 * hour
    private val mac = Lockdown.Device.MAC.bit
    private val tv = Lockdown.Device.TV.bit

    @Test
    fun aTotalDayNeedsEveryDeviceLockedAndTheMacConnected() {
        val alive = listOf(ms(9, 23) to ms(11, 1))
        val start = ms(10)
        val end = ms(11)
        val day = LockdownLog.Day(phoneMs = full - 20 * 60_000L, breakMs = 15 * 60_000L, macMs = full, devices = mac)
        assertTrue(LockdownStats.isTotal(day, start, end, alive))
        // A little short of the whole day is fine (the log is kept every half minute)
        assertTrue(LockdownStats.isTotal(day.copy(phoneMs = full - 24 * 60_000L), start, end, alive))
        assertFalse(LockdownStats.isTotal(day.copy(phoneMs = full - 30 * 60_000L), start, end, alive))
        assertFalse(LockdownStats.isTotal(day.copy(phoneMs = full - 2 * hour), start, end, alive))
        // The Mac must be switched on, and locked
        assertFalse(LockdownStats.isTotal(day.copy(devices = 0), start, end, alive))
        assertFalse(LockdownStats.isTotal(day.copy(macMs = 20 * hour), start, end, alive))
        // The TV, when it's switched on
        assertFalse(LockdownStats.isTotal(day.copy(devices = mac or tv), start, end, alive))
        assertTrue(LockdownStats.isTotal(day.copy(devices = mac or tv, tvMs = full), start, end, alive))
        // A gap in the Mac's heartbeats over 10 minutes breaks the day
        val gap = listOf(ms(9, 23) to ms(10, 12), ms(10, 12, 11) to ms(11, 1))
        assertFalse(LockdownStats.isTotal(day, start, end, gap))
        val short = listOf(ms(9, 23) to ms(10, 12), ms(10, 12, 9) to ms(11, 1))
        assertTrue(LockdownStats.isTotal(day, start, end, short))
        assertFalse(LockdownStats.isTotal(day, start, end, emptyList()))
        assertFalse(LockdownStats.isTotal(null, start, end, alive))
    }

    @Test
    fun totalDaysLeaveTodayOut() {
        val day = LockdownLog.Day(phoneMs = full, macMs = full, devices = mac)
        val days = mapOf(date(10) to day, date(11) to day, date(12) to day.copy(macMs = 0))
        val alive = listOf(ms(9) to ms(13))
        assertEquals(setOf(date(10)), LockdownStats.totalDays(days, alive, date(11), zone))
        assertEquals(setOf(date(10), date(11)), LockdownStats.totalDays(days, alive, date(13), zone))
    }

    @Test
    fun streaksCountBackFromYesterday() {
        val total = setOf(date(1), date(2), date(3), date(7), date(8))
        assertEquals(2 to 3, LockdownStats.streaks(total, date(9)))
        assertEquals(0 to 3, LockdownStats.streaks(total, date(10)))
        assertEquals(2 to 3, LockdownStats.streaks(total, date(8)))
        assertEquals(0 to 0, LockdownStats.streaks(emptySet(), date(8)))
    }
}
