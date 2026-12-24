package app.olauncher.helper

import app.olauncher.helper.ChartPeriods.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

class ChartPeriodsTest {

    private val today = LocalDate.of(2026, 12, 25)
    private val monday = DayOfWeek.MONDAY
    private val words = ChartPeriods.Words()

    private fun bars(span: Span, back: Int = 0, first: LocalDate? = null) = ChartPeriods.bars(span, back, today, monday, first, Locale.UK)

    @Test fun `a week is seven days from its first day`() {
        val week = bars(Span.WEEK)
        assertEquals(listOf("M", "T", "W", "T", "F", "S", "S"), week.map { it.label })
        assertEquals(LocalDate.of(2026, 12, 21), week.first().day)
        assertEquals(LocalDate.of(2026, 12, 14), bars(Span.WEEK, 1).first().day)
        assertEquals(LocalDate.of(2026, 12, 20), ChartPeriods.bars(Span.WEEK, 0, today, DayOfWeek.SUNDAY, null, Locale.UK).first().day)
    }

    @Test fun `a month is its days and a year its months`() {
        assertEquals(31, bars(Span.MONTH).size)
        assertEquals(30, bars(Span.MONTH, 1).size)
        assertEquals(listOf("1", "8", "15", "22", "29"), bars(Span.MONTH).map { it.label }.filter { it.isNotEmpty() })
        assertEquals(12, bars(Span.YEAR).size)
        assertNull(bars(Span.YEAR).first().day)
    }

    @Test fun `all is months, then years when there are many`() {
        assertEquals(3, bars(Span.ALL, first = LocalDate.of(2026, 10, 9)).size)
        assertEquals(listOf("2023", "2024", "2025", "2026"), bars(Span.ALL, first = LocalDate.of(2023, 5, 1)).map { it.label })
        assertEquals(1, bars(Span.ALL).size)
    }

    @Test fun `arrows stop at the first day with numbers`() {
        fun furthest(span: Span, first: LocalDate?) = ChartPeriods.furthest(span, today, monday, first)
        assertEquals(1, furthest(Span.WEEK, LocalDate.of(2026, 12, 20)))
        assertEquals(0, furthest(Span.WEEK, LocalDate.of(2026, 12, 21)))
        assertEquals(1, furthest(Span.MONTH, LocalDate.of(2026, 11, 30)))
        assertEquals(1, furthest(Span.YEAR, LocalDate.of(2025, 12, 31)))
        assertEquals(0, furthest(Span.ALL, LocalDate.of(2020, 1, 1)))
        assertEquals(0, furthest(Span.WEEK, null))
    }

    @Test fun titles() {
        fun title(span: Span, back: Int) = ChartPeriods.title(span, back, today, monday, words, Locale.UK)
        assertEquals("This week", title(Span.WEEK, 0))
        assertEquals("14–20 Dec", title(Span.WEEK, 1))
        assertEquals("November", title(Span.MONTH, 1))
        assertEquals("December 2025", title(Span.MONTH, 12))
        assertEquals("2025", title(Span.YEAR, 1))
        assertEquals("All", title(Span.ALL, 0))
        assertEquals("Fri 25 Dec", ChartPeriods.title(bars(Span.WEEK)[4], today, Locale.UK))
        assertEquals("March", ChartPeriods.title(bars(Span.YEAR)[2], today, Locale.UK))
    }

    @Test fun `a longer bar averages the days that have a number, or adds them up`() {
        val values = mapOf(LocalDate.of(2026, 3, 1) to 2f, LocalDate.of(2026, 3, 31) to 4f, LocalDate.of(2026, 4, 1) to 100f)
        val march = bars(Span.YEAR)[2]
        assertEquals(3f, ChartPeriods.value(march, values, total = false))
        assertEquals(6f, ChartPeriods.value(march, values, total = true))
        assertNull(ChartPeriods.value(bars(Span.YEAR)[0], values, total = true))
    }

    @Test fun `the axis ends on a round number`() {
        assertEquals(1f, ChartPeriods.top(null))
        assertEquals(1f, ChartPeriods.top(0f))
        assertEquals(10f, ChartPeriods.top(8.4f))
        assertEquals(10_000f, ChartPeriods.top(9_800f))
        assertEquals(10_000f, ChartPeriods.top(10_000f))
        assertEquals(15_000f, ChartPeriods.top(12_000f))
    }

    @Test fun `a calendar month in weeks`() {
        val weeks = ChartPeriods.weeks(YearMonth.of(2026, 12), monday)
        assertEquals(5, weeks.size)
        assertEquals(listOf(null, LocalDate.of(2026, 12, 1)), weeks.first().take(2))
        assertEquals(true, weeks.all { it.size == 7 })
        assertEquals(31, weeks.flatten().filterNotNull().size)
    }
}
