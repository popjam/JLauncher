package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class DetailMathTest {

    private val today = LocalDate.of(2026, 12, 3) // a Thursday
    private fun d(s: String) = LocalDate.parse(s)

    @Test
    fun trendWeeksAveragesOverTheDaysCountedOnly() {
        val first = d("2026-11-25") // a Wednesday
        val values = mapOf(d("2026-11-25") to 2f, d("2026-11-29") to 3f, d("2026-11-30") to 1f, d("2026-12-03") to 3f)
        val points = DetailMath.trend(values, first, today, DetailMath.Grouping.WEEKS, DayOfWeek.MONDAY)
        assertEquals(2, points.size)
        // Week of 23 Nov counted from Wed 25 to Sun 29: 5 days, 5 hours
        assertEquals(d("2026-11-23"), points[0].start)
        assertEquals(5, points[0].days)
        assertEquals(5f, points[0].total, 0.001f)
        assertEquals(1f, points[0].average, 0.001f)
        // This week so far, Mon 30 Nov to Thu 3 Dec: 4 days
        assertEquals(4, points[1].days)
        assertEquals(1f, points[1].average, 0.001f)
    }

    @Test
    fun trendStopsAtItsLengthAndFollowsTheWeekStart() {
        val first = d("2025-01-01")
        val weeks = DetailMath.trend(emptyMap(), first, today, DetailMath.Grouping.WEEKS, DayOfWeek.SUNDAY)
        assertEquals(13, weeks.size)
        assertEquals(DayOfWeek.SUNDAY, weeks.last().start.dayOfWeek)
        assertEquals(12, DetailMath.trend(emptyMap(), first, today, DetailMath.Grouping.MONTHS).size)
        val years = DetailMath.trend(mapOf(d("2025-06-01") to 365f), first, today, DetailMath.Grouping.YEARS)
        assertEquals(listOf(2025, 2026), years.map { it.start.year })
        assertEquals(1f, years[0].average, 0.001f)
        assertEquals(today.dayOfYear, years[1].days)
    }

    @Test
    fun trendIsEmptyBeforeTheFirstDay() {
        assertEquals(emptyList<DetailMath.Point>(), DetailMath.trend(emptyMap(), today.plusDays(1), today, DetailMath.Grouping.MONTHS))
    }

    @Test
    fun allTimeTotalsAverageBestAndEnds() {
        val first = d("2026-11-24")
        val values = mapOf(d("2026-11-20") to 50f, d("2026-11-25") to 4f, d("2026-11-27") to 6f, d("2026-11-30") to 6f, d("2026-12-01") to 0f, d("2026-12-04") to 9f)
        val all = DetailMath.allTime(values, first, today)
        // Days before the first day and after today don't count; 10 days from 24 Nov to 3 Dec
        assertEquals(16f, all.total, 0.001f)
        assertEquals(1.6f, all.perDay, 0.001f)
        // The earlier of two equal best days
        assertEquals(d("2026-11-27"), all.bestDay)
        assertEquals(6f, all.best, 0.001f)
        assertEquals(d("2026-11-25"), all.firstActive)
        assertEquals(d("2026-11-30"), all.lastActive)
        assertEquals(3, all.activeDays)
    }

    @Test
    fun allTimeWithNothing() {
        val all = DetailMath.allTime(emptyMap(), today, today)
        assertEquals(0f, all.total, 0f)
        assertNull(all.bestDay)
        assertNull(all.firstActive)
    }

    @Test
    fun activeDaysAreThoseWithMoreThanNothingInTheRange() {
        val values = mapOf(d("2026-11-01") to 1f, d("2026-11-02") to 0f, d("2026-11-03") to -5f, d("2026-11-30") to 2f, d("2026-12-01") to 1f)
        assertEquals(setOf(d("2026-11-01"), d("2026-11-30")), DetailMath.activeDays(values, d("2026-11-01"), d("2026-12-01")))
    }

    @Test
    fun weekdayAveragesCountEmptyDaysAsNothing() {
        // Mon 23 Nov to Thu 3 Dec: two Mondays to Thursdays, one Friday to Sunday
        val values = mapOf(d("2026-11-23") to 4f, d("2026-11-29") to 3f)
        val averages = DetailMath.weekdayAverages(values, d("2026-11-23"), today, DayOfWeek.MONDAY)
        assertEquals(2f, averages[0]!!, 0.001f)
        assertEquals(3f, averages[6]!!, 0.001f)
        assertEquals(0f, averages[1]!!, 0.001f)
        // Starting on Sunday, Sunday comes first
        val fromSunday = DetailMath.weekdayAverages(values, d("2026-11-23"), today, DayOfWeek.SUNDAY)
        assertEquals(3f, fromSunday[0]!!, 0.001f)
        assertEquals(2f, fromSunday[1]!!, 0.001f)
    }

    @Test
    fun weekdaysNotReachedYetHaveNoAverage() {
        val averages = DetailMath.weekdayAverages(emptyMap(), d("2026-12-01"), today, DayOfWeek.MONDAY)
        assertNull(averages[0])
        assertEquals(0f, averages[1]!!, 0f)
        assertNull(averages[4])
    }

    @Test
    fun swipeOrderIsMostRecentFirstWithTheRestAtTheEnd() {
        val last = mapOf("Cafe" to 300L, "Gym" to 500L, "Library" to 100L)
        assertEquals(listOf("Gym", "Cafe", "Library", "Never", "Also never"),
            DetailMath.swipeOrder(listOf("Cafe", "Never", "Library", "Gym", "Also never"), last))
        // A page opened that isn't among them goes first
        assertEquals(listOf("New", "Gym", "Cafe", "Library"), DetailMath.swipeOrder(last.keys, last, "New"))
        assertEquals(listOf("Gym", "Cafe", "Library"), DetailMath.swipeOrder(last.keys, last, "Cafe"))
    }

    @Test
    fun niceMaxIsTwiceARoundStep() {
        assertEquals(1f, DetailMath.niceMax(0f), 0f)
        assertEquals(10f, DetailMath.niceMax(7f), 0.001f)
        assertEquals(4f, DetailMath.niceMax(4f), 0.001f)
        assertEquals(0.4f, DetailMath.niceMax(0.3f), 0.001f)
        assertEquals(50f, DetailMath.niceMax(42f), 0.001f)
        assertEquals(200f, DetailMath.niceMax(130f), 0.001f)
    }
}
