package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class PlaceDailyTest {

    private val zone: ZoneId = ZoneOffset.UTC
    private val hour = 3_600_000L
    private fun at(date: String, h: Double) = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli() + (h * hour).toLong()

    @Test
    fun dailyHoursSplitsAtMidnightAndFillsZeros() {
        val stays = listOf(
            at("2026-11-01", 9.0) to at("2026-11-01", 12.0),
            at("2026-11-01", 22.0) to at("2026-11-02", 7.5),
        )
        val hours = PlaceMath.dailyHours(stays, zone, LocalDate.parse("2026-10-31"), LocalDate.parse("2026-11-03"))
        assertEquals(listOf("2026-10-31", "2026-11-01", "2026-11-02", "2026-11-03").map(LocalDate::parse), hours.keys.toList())
        assertEquals(0.0, hours.getValue(LocalDate.parse("2026-10-31")), 1e-9)
        assertEquals(5.0, hours.getValue(LocalDate.parse("2026-11-01")), 1e-9)
        assertEquals(7.5, hours.getValue(LocalDate.parse("2026-11-02")), 1e-9)
        assertEquals(0.0, hours.getValue(LocalDate.parse("2026-11-03")), 1e-9)
    }

    @Test
    fun dailyHoursIgnoresTimeOutsideTheRange() {
        val stays = listOf(at("2026-11-01", 20.0) to at("2026-11-02", 2.0))
        val hours = PlaceMath.dailyHours(stays, zone, LocalDate.parse("2026-11-02"), LocalDate.parse("2026-11-02"))
        assertEquals(mapOf(LocalDate.parse("2026-11-02") to 2.0), hours)
    }

    @Test
    fun daysThereCountsEveryDayAStayTouches() {
        val stays = listOf(
            at("2026-11-01", 23.0) to at("2026-11-02", 1.0),
            at("2026-11-05", 10.0) to at("2026-11-05", 10.25),
        )
        assertEquals(setOf("2026-11-01", "2026-11-02", "2026-11-05").map(LocalDate::parse).toSet(), PlaceMath.daysThere(stays, zone))
    }

    @Test
    fun moneyPerDayDividesByDaysThere() {
        assertEquals(1_500L, PlaceMath.perDay(4_500L, 3))
        assertEquals(333L, PlaceMath.perDay(1_000L, 3))
        assertEquals(667L, PlaceMath.perDay(2_000L, 3))
        assertEquals(0L, PlaceMath.perDay(4_500L, 0))
    }

    @Test
    fun summaryGivesUsualTimesAverageStayAndCount() {
        val visits = listOf(
            at("2026-11-02", 8.5) to at("2026-11-02", 17.5),
            at("2026-11-03", 9.5) to at("2026-11-03", 16.5),
        )
        val s = PlaceMath.summary(visits, zone)
        assertEquals(2, s.count)
        assertEquals(9 * 3600, s.arrive!!, 1)
        assertEquals(17 * 3600, s.leave!!, 1)
        assertEquals(8 * hour, s.averageMs)
    }

    @Test
    fun summaryOfNothing() {
        val s = PlaceMath.summary(emptyList(), zone)
        assertEquals(0, s.count)
        assertNull(s.arrive)
        assertNull(s.leave)
        assertNull(s.averageMs)
    }

    private fun assertEquals(expected: Int, actual: Int, delta: Int) = assertEquals(expected.toDouble(), actual.toDouble(), delta.toDouble())
}
