package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class PeriodMathTest {

    private val today = LocalDate.of(2026, 12, 2) // a Wednesday
    private val monday = DayOfWeek.MONDAY
    private val en = Locale.UK

    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)
    private fun label(mode: PeriodMode, back: Int, weekStart: DayOfWeek = monday, on: LocalDate = today) =
        PeriodMath.label(mode, back, on, weekStart, locale = en)

    @Test fun dayRangesAndLabels() {
        assertEquals(d(2026, 12, 2) to d(2026, 12, 3), PeriodMath.range(PeriodMode.DAY, 0, today, monday))
        assertEquals(d(2026, 11, 30) to d(2026, 12, 1), PeriodMath.range(PeriodMode.DAY, 2, today, monday))
        assertEquals("Today", label(PeriodMode.DAY, 0))
        assertEquals("Tue 1 Dec", label(PeriodMode.DAY, 1))
        assertEquals("Wed 31 Dec 2025", label(PeriodMode.DAY, 336))
    }

    @Test fun weeksFollowTheWeekStart() {
        assertEquals(d(2026, 11, 30) to d(2026, 12, 7), PeriodMath.range(PeriodMode.WEEK, 0, today, monday))
        assertEquals(d(2026, 11, 23) to d(2026, 11, 30), PeriodMath.range(PeriodMode.WEEK, 1, today, monday))
        // Weeks starting Sunday: Wed 2 Dec is in Sun 29 Nov - Sat 5 Dec
        assertEquals(d(2026, 11, 29) to d(2026, 12, 6), PeriodMath.range(PeriodMode.WEEK, 0, today, DayOfWeek.SUNDAY))
        // On the first day of the week itself
        assertEquals(d(2026, 11, 30) to d(2026, 12, 7), PeriodMath.range(PeriodMode.WEEK, 0, d(2026, 11, 30), monday))
        assertEquals("This week", label(PeriodMode.WEEK, 0))
        assertEquals("23–29 Nov", label(PeriodMode.WEEK, 1))
        assertEquals("26 Oct – 1 Nov", label(PeriodMode.WEEK, 5))
        assertEquals("29 Dec 2025 – 4 Jan 2026", label(PeriodMode.WEEK, 48))
        assertEquals("22–28 Dec 2025", label(PeriodMode.WEEK, 49))
    }

    @Test fun monthsAndYears() {
        assertEquals(d(2026, 12, 1) to d(2027, 1, 1), PeriodMath.range(PeriodMode.MONTH, 0, today, monday))
        assertEquals(d(2026, 2, 1) to d(2026, 3, 1), PeriodMath.range(PeriodMode.MONTH, 10, today, monday))
        assertEquals(d(2025, 12, 1) to d(2026, 1, 1), PeriodMath.range(PeriodMode.MONTH, 12, today, monday))
        // From the 31st, a month back is still the whole previous month
        assertEquals(d(2026, 2, 1) to d(2026, 3, 1), PeriodMath.range(PeriodMode.MONTH, 1, d(2026, 3, 31), monday))
        assertEquals("Nov 2026", label(PeriodMode.MONTH, 1))
        assertEquals(d(2025, 1, 1) to d(2026, 1, 1), PeriodMath.range(PeriodMode.YEAR, 1, today, monday))
        assertEquals("2026", label(PeriodMode.YEAR, 0))
        assertEquals("2024", label(PeriodMode.YEAR, 2))
    }

    @Test fun allAndWindowsOfDays() {
        assertEquals(d(2026, 6, 1) to d(2026, 12, 3), PeriodMath.range(PeriodMode.ALL, 0, today, monday, d(2026, 6, 1)))
        assertEquals(today to today.plusDays(1), PeriodMath.range(PeriodMode.ALL, 0, today, monday, null))
        assertEquals("All", label(PeriodMode.ALL, 0))
        val fourteen = PeriodMode.days(14)
        assertEquals(d(2026, 11, 19) to d(2026, 12, 3), PeriodMath.range(fourteen, 0, today, monday))
        assertEquals(d(2026, 11, 5) to d(2026, 11, 19), PeriodMath.range(fourteen, 1, today, monday))
        assertEquals(14, PeriodMath.days(PeriodMath.range(fourteen, 1, today, monday)).size)
        assertEquals("last 14 days", label(fourteen, 0))
        assertEquals("5 Nov – 18 Nov", label(fourteen, 1))
    }

    @Test fun furthestBackReachesThePeriodOfTheFirstDay() {
        val first = d(2026, 6, 3) // a Wednesday
        assertEquals(182, PeriodMath.furthestBack(PeriodMode.DAY, today, monday, first))
        assertEquals(26, PeriodMath.furthestBack(PeriodMode.WEEK, today, monday, first))
        // The week holding the first day is reached
        assertEquals(d(2026, 6, 1), PeriodMath.range(PeriodMode.WEEK, 26, today, monday).first)
        assertEquals(6, PeriodMath.furthestBack(PeriodMode.MONTH, today, monday, first))
        assertEquals(0, PeriodMath.furthestBack(PeriodMode.YEAR, today, monday, first))
        assertEquals(1, PeriodMath.furthestBack(PeriodMode.YEAR, today, monday, d(2025, 12, 31)))
        assertEquals(0, PeriodMath.furthestBack(PeriodMode.ALL, today, monday, first))
        assertEquals(13, PeriodMath.furthestBack(PeriodMode.days(14), today, monday, first))
        assertEquals(0, PeriodMath.furthestBack(PeriodMode.MONTH, today, monday, null))
        assertEquals(0, PeriodMath.furthestBack(PeriodMode.DAY, today, monday, today))
    }

    @Test fun millisAcrossDaylightSavingInSydney() {
        val sydney = ZoneId.of("Australia/Sydney")
        // Clocks go forward at 2am on Sun 4 Oct 2026: a 23-hour day
        val (s1, e1) = PeriodMath.millis(d(2026, 10, 4) to d(2026, 10, 5), sydney)
        assertEquals(23 * 3_600_000L, e1 - s1)
        // And back at 3am on Sun 5 Apr 2026: a 25-hour day
        val (s2, e2) = PeriodMath.millis(d(2026, 4, 5) to d(2026, 4, 6), sydney)
        assertEquals(25 * 3_600_000L, e2 - s2)
        // The week holding the change is 7 days less an hour, each end at local midnight
        val week = PeriodMath.range(PeriodMode.WEEK, 0, d(2026, 10, 1), monday)
        val (ws, we) = PeriodMath.millis(week, sydney)
        assertEquals(7 * 24 * 3_600_000L - 3_600_000L, we - ws)
        assertEquals(java.time.ZonedDateTime.of(2026, 9, 28, 0, 0, 0, 0, sydney).toInstant().toEpochMilli(), ws)
    }
}
