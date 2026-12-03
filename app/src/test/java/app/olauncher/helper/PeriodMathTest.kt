package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class PeriodMathTest {

    private val today = LocalDate.of(2026, 12, 3) // a Thursday
    private val monday = DayOfWeek.MONDAY
    private val en = Locale.UK

    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)
    private fun range(mode: PeriodMode, back: Int, on: LocalDate = today, first: LocalDate? = null) =
        PeriodMath.range(mode, back, on, monday, first)
    private fun label(mode: PeriodMode, back: Int, on: LocalDate = today) =
        PeriodMath.label(mode, back, on, monday, locale = en)

    @Test fun dayIsACalendarDay() {
        assertEquals(d(2026, 12, 3) to d(2026, 12, 4), range(PeriodMode.DAY, 0))
        assertEquals(d(2026, 12, 1) to d(2026, 12, 2), range(PeriodMode.DAY, 2))
        assertEquals("Today", label(PeriodMode.DAY, 0))
        assertEquals("Tue 1 Dec", label(PeriodMode.DAY, 2))
        assertEquals("Wed 31 Dec 25", label(PeriodMode.DAY, 337))
    }

    @Test fun weekMonthAndYearAreRollingWindowsEndingToday() {
        assertEquals(d(2026, 11, 27) to d(2026, 12, 4), range(PeriodMode.WEEK, 0))
        assertEquals(d(2026, 11, 4) to d(2026, 12, 4), range(PeriodMode.MONTH, 0))
        assertEquals(d(2025, 12, 4) to d(2026, 12, 4), range(PeriodMode.YEAR, 0))
        assertEquals(7, PeriodMath.days(range(PeriodMode.WEEK, 0)).size)
        assertEquals(30, PeriodMath.days(range(PeriodMode.MONTH, 0)).size)
        assertEquals(365, PeriodMath.days(range(PeriodMode.YEAR, 0)).size)
        // The same on any day of the week: no calendar alignment
        assertEquals(d(2026, 11, 24) to d(2026, 12, 1), range(PeriodMode.WEEK, 0, on = d(2026, 11, 30)))
    }

    @Test fun steppingBackGoesAWholeWindowKeepingTheEndDay() {
        // Each step back ends the day before the last one started
        assertEquals(d(2026, 11, 20) to d(2026, 11, 27), range(PeriodMode.WEEK, 1))
        assertEquals(d(2026, 11, 13) to d(2026, 11, 20), range(PeriodMode.WEEK, 2))
        assertEquals(d(2026, 10, 5) to d(2026, 11, 4), range(PeriodMode.MONTH, 1))
        assertEquals(d(2024, 12, 4) to d(2025, 12, 4), range(PeriodMode.YEAR, 1))
        for (mode in listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR)) {
            for (back in 0..5) assertEquals(range(mode, back + 1).second, range(mode, back).first)
        }
    }

    @Test fun labelsNameThePresentThenGiveTheDates() {
        assertEquals("Week", label(PeriodMode.WEEK, 0))
        assertEquals("Month", label(PeriodMode.MONTH, 0))
        assertEquals("Year", label(PeriodMode.YEAR, 0))
        assertEquals("All", label(PeriodMode.ALL, 0))
        // Same month, different months
        assertEquals("20–26 Nov", label(PeriodMode.WEEK, 1))
        assertEquals("27 Nov–3 Dec", label(PeriodMode.WEEK, 0 + 1, on = d(2026, 12, 10)))
        assertEquals("5 Oct–3 Nov", label(PeriodMode.MONTH, 1))
        // A year's dates always carry the years
        assertEquals("4 Dec 24–3 Dec 25", label(PeriodMode.YEAR, 1))
    }

    @Test fun labelsAcrossTheYearBoundary() {
        val jan = d(2027, 1, 6)
        // 24-30 Dec 2026 seen from 2027
        assertEquals("24–30 Dec 26", label(PeriodMode.WEEK, 1, on = jan))
        // 31 Dec 2026 - 6 Jan 2027 straddles the turn
        assertEquals(d(2026, 12, 31) to d(2027, 1, 7), range(PeriodMode.WEEK, 0, on = jan))
        assertEquals("28 Dec 26–3 Jan 27", label(PeriodMode.WEEK, 1, on = d(2027, 1, 10)))
        // Both ends in one other year: the year once
        assertEquals("3 Nov–2 Dec 26", label(PeriodMode.MONTH, 1, on = d(2027, 1, 1)))
        assertEquals("5 Dec 26–3 Jan 27", label(PeriodMode.MONTH, 1, on = d(2027, 2, 2)))
        assertEquals("Thu 31 Dec 26", label(PeriodMode.DAY, 1, on = d(2027, 1, 1)))
    }

    @Test fun calendarWeekForTheWeeklyLimit() {
        assertEquals(d(2026, 11, 30) to d(2026, 12, 7), range(PeriodMode.CALENDAR_WEEK, 0))
        assertEquals(d(2026, 11, 23) to d(2026, 11, 30), range(PeriodMode.CALENDAR_WEEK, 1))
        assertEquals(d(2026, 11, 29) to d(2026, 12, 6), PeriodMath.range(PeriodMode.CALENDAR_WEEK, 0, today, DayOfWeek.SUNDAY))
        assertEquals("This week", label(PeriodMode.CALENDAR_WEEK, 0))
        assertEquals("23–29 Nov", label(PeriodMode.CALENDAR_WEEK, 1))
    }

    @Test fun allAndFixedWindowsOfDays() {
        assertEquals(d(2026, 6, 1) to d(2026, 12, 4), range(PeriodMode.ALL, 0, first = d(2026, 6, 1)))
        assertEquals(today to today.plusDays(1), range(PeriodMode.ALL, 0))
        val fourteen = PeriodMode.days(14)
        assertEquals(d(2026, 11, 20) to d(2026, 12, 4), range(fourteen, 0))
        assertEquals(d(2026, 11, 6) to d(2026, 11, 20), range(fourteen, 1))
        assertEquals("last 14 days", label(fourteen, 0))
        assertEquals("6–19 Nov", label(fourteen, 1))
    }

    @Test fun furthestBackReachesTheWindowHoldingTheFirstDay() {
        val first = d(2026, 6, 3)
        assertEquals(183, PeriodMath.furthestBack(PeriodMode.DAY, today, monday, first))
        val weeks = PeriodMath.furthestBack(PeriodMode.WEEK, today, monday, first)
        val furthest = range(PeriodMode.WEEK, weeks)
        assertTrue(first >= furthest.first && first < furthest.second)
        val months = PeriodMath.furthestBack(PeriodMode.MONTH, today, monday, first)
        assertEquals(6, months)
        assertTrue(first >= range(PeriodMode.MONTH, months).first)
        assertEquals(0, PeriodMath.furthestBack(PeriodMode.YEAR, today, monday, first))
        assertEquals(1, PeriodMath.furthestBack(PeriodMode.YEAR, today, monday, d(2025, 12, 3)))
        assertEquals(0, PeriodMath.furthestBack(PeriodMode.ALL, today, monday, first))
        assertEquals(0, PeriodMath.furthestBack(PeriodMode.MONTH, today, monday, null))
        assertEquals(0, PeriodMath.furthestBack(PeriodMode.DAY, today, monday, today))
    }

    @Test fun cyclingGoesDayWeekMonthYearAllThroughTheCardsModes() {
        val all = listOf(PeriodMode.ALL, PeriodMode.WEEK, PeriodMode.DAY, PeriodMode.YEAR, PeriodMode.MONTH)
        assertEquals(PeriodMode.WEEK, PeriodMath.nextMode(all, PeriodMode.DAY))
        assertEquals(PeriodMode.ALL, PeriodMath.nextMode(all, PeriodMode.YEAR))
        assertEquals(PeriodMode.DAY, PeriodMath.nextMode(all, PeriodMode.ALL))
        val some = listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.ALL)
        assertEquals(PeriodMode.ALL, PeriodMath.nextMode(some, PeriodMode.MONTH))
        assertEquals(PeriodMode.WEEK, PeriodMath.nextMode(some, PeriodMode.ALL))
    }

    @Test fun startModeIsTheSavedOneWhileTheCardHasIt() {
        val modes = listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.ALL)
        assertEquals(PeriodMode.ALL, PeriodMath.startMode(modes, "ALL", PeriodMode.MONTH))
        assertEquals(PeriodMode.MONTH, PeriodMath.startMode(modes, null, PeriodMode.MONTH))
        assertEquals(PeriodMode.MONTH, PeriodMath.startMode(modes, "DAY", PeriodMode.MONTH))
        assertEquals(PeriodMode.WEEK, PeriodMath.startMode(modes, null, PeriodMode.DAY))
    }

    @Test fun widestSamplesCoverEveryLabel() {
        for (mode in listOf(PeriodMode.DAY, PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR)) {
            val samples = PeriodMath.widestSamples(mode, today, monday, locale = en)
            val widest = samples.maxOf { it.length }
            for (back in 0..400 step 7) assertTrue("$mode $back", label(mode, back).length <= widest)
        }
    }

    @Test fun rollingWindowsAcrossDaylightSavingInSydney() {
        val sydney = ZoneId.of("Australia/Sydney")
        // Clocks go forward at 2am on Sun 4 Oct 2026: a 23-hour day
        val (s1, e1) = PeriodMath.millis(d(2026, 10, 4) to d(2026, 10, 5), sydney)
        assertEquals(23 * 3_600_000L, e1 - s1)
        // And back at 3am on Sun 5 Apr 2026: a 25-hour day
        val (s2, e2) = PeriodMath.millis(d(2026, 4, 5) to d(2026, 4, 6), sydney)
        assertEquals(25 * 3_600_000L, e2 - s2)
        // The 7 days to Wed 7 Oct hold the change: still 7 whole days, each end at local midnight
        val week = PeriodMath.range(PeriodMode.WEEK, 0, d(2026, 10, 7), monday)
        assertEquals(d(2026, 10, 1) to d(2026, 10, 8), week)
        val (ws, we) = PeriodMath.millis(week, sydney)
        assertEquals(7 * 24 * 3_600_000L - 3_600_000L, we - ws)
        assertEquals(java.time.ZonedDateTime.of(2026, 10, 1, 0, 0, 0, 0, sydney).toInstant().toEpochMilli(), ws)
        // Stepping back across it keeps whole days: the window before ends where this one starts
        val before = PeriodMath.millis(PeriodMath.range(PeriodMode.WEEK, 1, d(2026, 10, 7), monday), sydney)
        assertEquals(ws, before.second)
        assertEquals(7 * 24 * 3_600_000L, before.second - before.first)
    }

    private fun dates(mode: PeriodMode, back: Int, on: LocalDate = today, first: LocalDate? = null) =
        PeriodMath.dates(mode, back, on, monday, first, locale = en)

    @Test fun namesAndDatesForControlsWithRoomForBoth() {
        assertEquals("Today", PeriodMath.name(PeriodMode.DAY, 0))
        assertEquals("Day", PeriodMath.name(PeriodMode.DAY, 1))
        assertEquals("Week", PeriodMath.name(PeriodMode.WEEK, 3))
        assertEquals("14 days", PeriodMath.name(PeriodMode.days(14), 0))
        assertEquals("This week", PeriodMath.name(PeriodMode.CALENDAR_WEEK, 0))
        assertEquals("Thu 3 Dec", dates(PeriodMode.DAY, 0))
        assertEquals("Tue 1 Dec", dates(PeriodMode.DAY, 2))
        assertEquals("27 Nov – today", dates(PeriodMode.WEEK, 0))
        assertEquals("20–26 Nov", dates(PeriodMode.WEEK, 1))
        assertEquals("4 Nov – today", dates(PeriodMode.MONTH, 0))
        assertEquals("4 Dec 25 – today", dates(PeriodMode.YEAR, 0))
        assertEquals("4 Dec 24–3 Dec 25", dates(PeriodMode.YEAR, 1))
        assertEquals("7 Aug – today", dates(PeriodMode.ALL, 0, first = d(2026, 8, 7)))
        assertEquals("7 Aug 25 – today", dates(PeriodMode.ALL, 0, first = d(2025, 8, 7)))
        assertEquals(null, dates(PeriodMode.ALL, 0))
        assertEquals("20 Nov – today", dates(PeriodMode.days(14), 0))
        // Early January: the window's start is last year
        assertEquals("31 Dec 26 – today", dates(PeriodMode.WEEK, 0, on = d(2027, 1, 6)))
        assertEquals("30 Nov–6 Dec", dates(PeriodMode.CALENDAR_WEEK, 0))
    }

    @Test fun calendarMonthForTheMonthCalendars() {
        assertEquals(d(2026, 12, 1) to d(2027, 1, 1), range(PeriodMode.CALENDAR_MONTH, 0))
        assertEquals(d(2026, 11, 1) to d(2026, 12, 1), range(PeriodMode.CALENDAR_MONTH, 1))
        assertEquals(d(2025, 12, 1) to d(2026, 1, 1), range(PeriodMode.CALENDAR_MONTH, 12))
        // From the 31st, stepping back still lands on whole months
        assertEquals(d(2026, 2, 1) to d(2026, 3, 1), range(PeriodMode.CALENDAR_MONTH, 1, on = d(2026, 3, 31)))
        assertEquals("Month", label(PeriodMode.CALENDAR_MONTH, 0))
        assertEquals("Nov 2026", label(PeriodMode.CALENDAR_MONTH, 1))
        assertEquals("Dec 2025", label(PeriodMode.CALENDAR_MONTH, 12))
        assertEquals(0, PeriodMath.furthestBack(PeriodMode.CALENDAR_MONTH, today, monday, d(2026, 12, 1)))
        assertEquals(1, PeriodMath.furthestBack(PeriodMode.CALENDAR_MONTH, today, monday, d(2026, 11, 30)))
        assertEquals(6, PeriodMath.furthestBack(PeriodMode.CALENDAR_MONTH, today, monday, d(2026, 6, 4)))
        assertEquals(0, PeriodMath.furthestBack(PeriodMode.CALENDAR_MONTH, today, monday, null))
    }

    @Test fun reachableSamplesCoverOnlyWhatTheCardCanShow() {
        val first = d(2026, 6, 4)
        val modes = listOf(PeriodMode.DAY, PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL)
        val samples = PeriodMath.reachableSamples(modes, today, monday, first, locale = en)
        val widest = samples.maxOf { it.length }
        for (mode in modes) {
            val furthest = PeriodMath.furthestBack(mode, today, monday, first)
            for (back in 0..furthest) assertTrue("$mode $back", label(mode, back).length <= widest)
            assertTrue(label(mode, 0) in samples)
        }
        // A year can't step back here, so no year's dates make the slot wider
        assertTrue(widest < PeriodMath.widestSamples(PeriodMode.YEAR, today, monday, locale = en).maxOf { it.length })
    }
}
