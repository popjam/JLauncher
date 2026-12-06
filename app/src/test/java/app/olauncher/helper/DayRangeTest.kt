package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DayRangeTest {

    private val today = LocalDate.of(2026, 12, 6)

    @Test
    fun earliestIgnoresBadKeysAndTheFuture() {
        assertEquals(LocalDate.of(2026, 6, 1), DayRange.earliest(listOf("2026-07-01", "nonsense", "2026-06-01", "2027-01-01"), today))
        assertNull(DayRange.earliest(listOf("x", "2027-01-01"), today))
    }

    @Test
    fun daysRunOldestFirstUpToToday() {
        val days = DayRange.days(LocalDate.of(2026, 6, 1), today)
        assertEquals(LocalDate.of(2026, 6, 1), days.first())
        assertEquals(today, days.last())
        assertEquals(189, days.size)
        assertTrue(days.zipWithNext().all { (a, b) -> b == a.plusDays(1) })
    }

    @Test
    fun atLeastAMonthBackWithLittleOrNoData() {
        assertEquals(today.minusDays(30), DayRange.days(null, today).first())
        assertEquals(today.minusDays(30), DayRange.days(today.minusDays(3), today).first())
        assertEquals(31, DayRange.days(null, today).size)
    }

    @Test
    fun firstReachesADayAskedForBeforeAnyData() {
        val asked = LocalDate.of(2025, 1, 1)
        assertEquals(asked, DayRange.first(LocalDate.of(2026, 1, 1), today, asked))
    }

    @Test
    fun manyDaysStayCheap() {
        // Ten years of days: one list, built at once
        assertEquals(3653, DayRange.days(today.minusYears(10), today).size)
    }

    @Test
    fun names() {
        assertEquals(DayRange.Name.TODAY, DayRange.name(today, today))
        assertEquals(DayRange.Name.YESTERDAY, DayRange.name(today.minusDays(1), today))
        assertEquals(DayRange.Name.DATE, DayRange.name(LocalDate.of(2026, 1, 1), today))
        assertEquals(DayRange.Name.DATE_WITH_YEAR, DayRange.name(LocalDate.of(2025, 12, 31), today))
        // Yesterday on 1 January is last year's, but still Yesterday
        val newYear = LocalDate.of(2027, 1, 1)
        assertEquals(DayRange.Name.YESTERDAY, DayRange.name(LocalDate.of(2026, 12, 31), newYear))
        assertFalse(DayRange.showsWeekday(today, today))
        assertFalse(DayRange.showsWeekday(today.minusDays(1), today))
        assertTrue(DayRange.showsWeekday(today.minusDays(2), today))
    }
}
