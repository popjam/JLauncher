package app.olauncher.helper

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * What a card's period choice can be: a calendar [Span] (a day, week, month, year, or everything), or a
 * fixed window of [days] days ending today ([Span.DAYS]). Build them with the constants and [days].
 */
data class PeriodMode(val span: Span, val days: Int = 1) {
    enum class Span { DAY, WEEK, MONTH, YEAR, ALL, DAYS }

    companion object {
        val DAY = PeriodMode(Span.DAY)
        val WEEK = PeriodMode(Span.WEEK)
        val MONTH = PeriodMode(Span.MONTH)
        val YEAR = PeriodMode(Span.YEAR)
        val ALL = PeriodMode(Span.ALL)

        /** A window of [count] days, the latest ending today, stepping back [count] days at a time */
        fun days(count: Int) = PeriodMode(Span.DAYS, count.coerceAtLeast(1))
    }
}

/**
 * The date maths behind period arrows (no Android in here, so it's unit-tested): which days a mode
 * covers [back] steps before the present, how far back it can go, and its label.
 */
object PeriodMath {

    /** The words a label needs, from strings.xml on the phone */
    data class Words(
        val today: String = "Today",
        val thisWeek: String = "This week",
        val all: String = "All",
        val lastDays: (Int) -> String = { "last $it days" },
        /** Two dates of a range, "1 Nov" and "18 Nov" -> "1 Nov – 18 Nov" */
        val range: (String, String) -> String = { a, b -> "$a – $b" },
    )

    /**
     * The days [mode] covers [back] steps before the one holding [today], as [start, end): end is
     * the day after the last. For [PeriodMode.Span.ALL] it starts at [first] (today when null).
     */
    fun range(mode: PeriodMode, back: Int, today: LocalDate, weekStart: DayOfWeek, first: LocalDate? = null): Pair<LocalDate, LocalDate> {
        val b = back.toLong()
        return when (mode.span) {
            PeriodMode.Span.DAY -> today.minusDays(b).let { it to it.plusDays(1) }
            PeriodMode.Span.WEEK -> today.with(TemporalAdjusters.previousOrSame(weekStart)).minusWeeks(b).let { it to it.plusWeeks(1) }
            PeriodMode.Span.MONTH -> today.withDayOfMonth(1).minusMonths(b).let { it to it.plusMonths(1) }
            PeriodMode.Span.YEAR -> today.withDayOfYear(1).minusYears(b).let { it to it.plusYears(1) }
            PeriodMode.Span.ALL -> minOf(first ?: today, today) to today.plusDays(1)
            PeriodMode.Span.DAYS -> {
                val end = today.minusDays(mode.days * b)
                end.minusDays(mode.days - 1L) to end.plusDays(1)
            }
        }
    }

    /** The days of [range] in order */
    fun days(range: Pair<LocalDate, LocalDate>): List<LocalDate> =
        (0 until ChronoUnit.DAYS.between(range.first, range.second)).map { range.first.plusDays(it) }

    /** How many steps back reach the period holding [first]; 0 with nothing to go back to */
    fun furthestBack(mode: PeriodMode, today: LocalDate, weekStart: DayOfWeek, first: LocalDate?): Int {
        if (first == null || first >= today) return 0
        return when (mode.span) {
            PeriodMode.Span.DAY -> ChronoUnit.DAYS.between(first, today)
            PeriodMode.Span.WEEK -> ChronoUnit.WEEKS.between(
                first.with(TemporalAdjusters.previousOrSame(weekStart)), today.with(TemporalAdjusters.previousOrSame(weekStart)))
            PeriodMode.Span.MONTH -> ChronoUnit.MONTHS.between(YearMonth.from(first), YearMonth.from(today))
            PeriodMode.Span.YEAR -> (today.year - first.year).toLong()
            PeriodMode.Span.ALL -> 0L
            PeriodMode.Span.DAYS -> ChronoUnit.DAYS.between(first, today) / mode.days
        }.toInt()
    }

    /**
     * The label between the arrows: "Today", "Wed 2 Dec", "This week", "23–29 Nov", "Nov 2026", "2026",
     * "All", and for a window of days "last 18 days" then "1 Nov – 18 Nov". Dates outside [today]'s year
     * carry their year.
     */
    fun label(mode: PeriodMode, back: Int, today: LocalDate, weekStart: DayOfWeek, words: Words = Words(), locale: Locale = Locale.getDefault()): String {
        val (start, endEx) = range(mode, back, today, weekStart)
        val last = endEx.minusDays(1)
        fun f(pattern: String, date: LocalDate) = date.format(DateTimeFormatter.ofPattern(pattern, locale))
        return when (mode.span) {
            PeriodMode.Span.DAY -> if (back == 0) words.today
                else f(if (start.year == today.year) "EEE d MMM" else "EEE d MMM yyyy", start)
            PeriodMode.Span.WEEK -> when {
                back == 0 -> words.thisWeek
                start.year != last.year -> words.range(f("d MMM yyyy", start), f("d MMM yyyy", last))
                start.month != last.month -> words.range(f("d MMM", start), f(if (last.year == today.year) "d MMM" else "d MMM yyyy", last))
                else -> "${start.dayOfMonth}–${f(if (last.year == today.year) "d MMM" else "d MMM yyyy", last)}"
            }
            PeriodMode.Span.MONTH -> f("MMM yyyy", start)
            PeriodMode.Span.YEAR -> start.year.toString()
            PeriodMode.Span.ALL -> words.all
            PeriodMode.Span.DAYS -> if (back == 0) words.lastDays(mode.days)
                else words.range(f("d MMM", start), f("d MMM", last))
        }
    }

    /** [range] as [start, end) milliseconds in [zone], each end at the start of its day there */
    fun millis(range: Pair<LocalDate, LocalDate>, zone: ZoneId = ZoneId.systemDefault()): Pair<Long, Long> =
        range.first.atStartOfDay(zone).toInstant().toEpochMilli() to range.second.atStartOfDay(zone).toInstant().toEpochMilli()
}
