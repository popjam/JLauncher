package app.olauncher.helper

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * What a card's period choice can be. [DAY] is a calendar day; [WEEK], [MONTH] and [YEAR] are rolling
 * windows of 7, 30 and 365 days ending today; [ALL] is everything; [days] is a fixed window of any
 * number of days ([Span.DAYS]); [CALENDAR_WEEK] is a calendar week from the phone's first day of the
 * week (for the weekly spending limit, which runs by calendar weeks); [CALENDAR_MONTH] is a calendar month
 * (for the month calendars). [length] is the days in a window.
 */
data class PeriodMode(val span: Span, val length: Int = 1) {
    enum class Span { DAY, WEEK, MONTH, YEAR, ALL, DAYS, CALENDAR_WEEK, CALENDAR_MONTH }

    /** For a window of days, how many; the same as [length] */
    val days: Int get() = length

    /** Whether it's a window of days ending today, stepped back a whole window at a time */
    val isWindow: Boolean get() = span == Span.WEEK || span == Span.MONTH || span == Span.YEAR || span == Span.DAYS

    companion object {
        val DAY = PeriodMode(Span.DAY)
        val WEEK = PeriodMode(Span.WEEK, 7)
        val MONTH = PeriodMode(Span.MONTH, 30)
        val YEAR = PeriodMode(Span.YEAR, 365)
        val ALL = PeriodMode(Span.ALL)
        val CALENDAR_WEEK = PeriodMode(Span.CALENDAR_WEEK, 7)
        val CALENDAR_MONTH = PeriodMode(Span.CALENDAR_MONTH, 31)

        /** A window of [count] days, the latest ending today, stepping back [count] days at a time */
        fun days(count: Int) = PeriodMode(Span.DAYS, count.coerceAtLeast(1))

        /** The order tapping a card's period label goes through them */
        val CYCLE = listOf(DAY, WEEK, MONTH, YEAR, ALL)
    }
}

/**
 * The date maths behind period controls (no Android in here, so it's unit-tested): which days a mode
 * covers [back] steps before the present, how far back it can go, and its label.
 */
object PeriodMath {

    /** The words a label needs, from strings.xml on the phone */
    data class Words(
        val today: String = "Today",
        val day: String = "Day",
        val week: String = "Week",
        val month: String = "Month",
        val year: String = "Year",
        val all: String = "All",
        val thisWeek: String = "This week",
        val lastDays: (Int) -> String = { "last $it days" },
        /** A window of days' name, "14 days" */
        val days: (Int) -> String = { "$it days" },
        /** From a date to today, "27 Nov – today" */
        val untilToday: (String) -> String = { "$it – today" },
    )

    /**
     * The days [mode] covers [back] steps before the present, as [start, end): end is the day after the
     * last. A day is [today] less [back] days; a window ends [back] windows before today; for
     * [PeriodMode.Span.ALL] it starts at [first] (today when null). [weekStart] is only used by
     * [PeriodMode.CALENDAR_WEEK].
     */
    fun range(mode: PeriodMode, back: Int, today: LocalDate, weekStart: DayOfWeek = DayOfWeek.MONDAY, first: LocalDate? = null): Pair<LocalDate, LocalDate> {
        val b = back.toLong()
        return when (mode.span) {
            PeriodMode.Span.DAY -> today.minusDays(b).let { it to it.plusDays(1) }
            PeriodMode.Span.ALL -> minOf(first ?: today, today) to today.plusDays(1)
            PeriodMode.Span.CALENDAR_WEEK -> today.with(TemporalAdjusters.previousOrSame(weekStart)).minusWeeks(b).let { it to it.plusWeeks(1) }
            PeriodMode.Span.CALENDAR_MONTH -> today.withDayOfMonth(1).minusMonths(b).let { it to it.plusMonths(1) }
            PeriodMode.Span.WEEK, PeriodMode.Span.MONTH, PeriodMode.Span.YEAR, PeriodMode.Span.DAYS -> {
                val end = today.minusDays(mode.length * b)
                end.minusDays(mode.length - 1L) to end.plusDays(1)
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
            PeriodMode.Span.ALL -> 0L
            PeriodMode.Span.CALENDAR_WEEK -> ChronoUnit.WEEKS.between(
                first.with(TemporalAdjusters.previousOrSame(weekStart)), today.with(TemporalAdjusters.previousOrSame(weekStart)))
            PeriodMode.Span.CALENDAR_MONTH -> ChronoUnit.MONTHS.between(java.time.YearMonth.from(first), java.time.YearMonth.from(today))
            else -> ChronoUnit.DAYS.between(first, today) / mode.length
        }.toInt()
    }

    /**
     * The label of [mode] [back] steps back. On the present period it's the period's name ("Today",
     * "Week", "Month", "Year", "All"; "This week" for a calendar week, "last 14 days" for a window of
     * days); once stepped back, its dates: "Tue 1 Dec", "20–26 Nov", "5 Oct–3 Nov", "4 Dec 24–3 Dec 25".
     * A year's dates always carry their years, others only when they're not in [today]'s year.
     */
    fun label(mode: PeriodMode, back: Int, today: LocalDate, weekStart: DayOfWeek = DayOfWeek.MONDAY, words: Words = Words(), locale: Locale = Locale.getDefault()): String {
        if (back == 0) return when (mode.span) {
            PeriodMode.Span.DAY -> words.today
            PeriodMode.Span.WEEK -> words.week
            PeriodMode.Span.MONTH, PeriodMode.Span.CALENDAR_MONTH -> words.month
            PeriodMode.Span.YEAR -> words.year
            PeriodMode.Span.ALL -> words.all
            PeriodMode.Span.CALENDAR_WEEK -> words.thisWeek
            PeriodMode.Span.DAYS -> words.lastDays(mode.length)
        }
        if (mode.span == PeriodMode.Span.ALL) return words.all
        val (start, endEx) = range(mode, back, today, weekStart)
        fun f(pattern: String, date: LocalDate) = date.format(DateTimeFormatter.ofPattern(pattern, locale))
        if (mode.span == PeriodMode.Span.CALENDAR_MONTH) return f("MMM yyyy", start)
        if (mode.span == PeriodMode.Span.DAY) return f(if (start.year == today.year) "EEE d MMM" else "EEE d MMM yy", start)
        return rangeText(start, endEx.minusDays(1), today, withYears = mode.span == PeriodMode.Span.YEAR, locale = locale)
    }

    /**
     * The period's name over its dates, as a control with room for both shows it: "Today" (a day on the
     * present one), "Day", "Week", "Month", "Year", "All", "This week" or "Week" for a calendar
     * week, "14 days" for a window of days.
     */
    fun name(mode: PeriodMode, back: Int, words: Words = Words()): String = when (mode.span) {
        PeriodMode.Span.DAY -> if (back == 0) words.today else words.day
        PeriodMode.Span.WEEK -> words.week
        PeriodMode.Span.MONTH, PeriodMode.Span.CALENDAR_MONTH -> words.month
        PeriodMode.Span.YEAR -> words.year
        PeriodMode.Span.ALL -> words.all
        PeriodMode.Span.CALENDAR_WEEK -> if (back == 0) words.thisWeek else words.week
        PeriodMode.Span.DAYS -> words.days(mode.length)
    }

    /**
     * The dates under a period's [name]: the day ("Thu 3 Dec"), a window up to today ("27 Nov – today",
     * "4 Dec 25 – today" for a year), [first] up to today for All, and once stepped back the same dates
     * as [label]. Null for All with no [first].
     */
    fun dates(mode: PeriodMode, back: Int, today: LocalDate, weekStart: DayOfWeek = DayOfWeek.MONDAY, first: LocalDate? = null,
              words: Words = Words(), locale: Locale = Locale.getDefault()): String? {
        fun f(date: LocalDate, years: Boolean) = date.format(DateTimeFormatter.ofPattern(if (years) "d MMM yy" else "d MMM", locale))
        val (start, endEx) = range(mode, back, today, weekStart, first)
        return when (mode.span) {
            PeriodMode.Span.ALL -> first?.let { words.untilToday(f(minOf(it, today), it.year != today.year)) }
            PeriodMode.Span.DAY -> start.format(DateTimeFormatter.ofPattern(if (start.year == today.year) "EEE d MMM" else "EEE d MMM yy", locale))
            PeriodMode.Span.CALENDAR_WEEK -> rangeText(start, endEx.minusDays(1), today, locale = locale)
            PeriodMode.Span.CALENDAR_MONTH -> start.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale))
            else -> if (back == 0) words.untilToday(f(start, mode.span == PeriodMode.Span.YEAR || start.year != today.year))
                else label(mode, back, today, weekStart, words, locale)
        }
    }

    /**
     * [start] to [last] as short as reads clearly: "20–26 Nov", "5 Oct–3 Nov", with two-digit years when
     * either end is outside [today]'s year ("3 Nov–2 Dec 25", "29 Dec 25–4 Jan 26"), and on both ends
     * with [withYears] ("4 Dec 24–3 Dec 25").
     */
    fun rangeText(start: LocalDate, last: LocalDate, today: LocalDate, withYears: Boolean = false, locale: Locale = Locale.getDefault()): String {
        fun f(pattern: String, date: LocalDate) = date.format(DateTimeFormatter.ofPattern(pattern, locale))
        val years = withYears || start.year != today.year || last.year != today.year
        val end = f(if (years) "d MMM yy" else "d MMM", last)
        return when {
            start == last -> end
            start.year == last.year && start.month == last.month && !withYears -> "${start.dayOfMonth}–$end"
            // One year, said once at the end
            start.year == last.year && !withYears -> f("d MMM", start) + "–" + end
            else -> f(if (years) "d MMM yy" else "d MMM", start) + "–" + end
        }
    }

    /**
     * Labels at least as wide as any [mode] can show, to size the slot its label sits in so the arrows
     * never move: its present name and its stepped-back dates through this year and the next.
     */
    fun widestSamples(mode: PeriodMode, today: LocalDate, weekStart: DayOfWeek = DayOfWeek.MONDAY, words: Words = Words(), locale: Locale = Locale.getDefault()): List<String> =
        samples.getOrPut(listOf(mode, today, weekStart, locale, words.today, words.week, words.month, words.year, words.all, words.thisWeek, words.lastDays(mode.length))) {
            // Stepped back once from every few days of a year and the next one, crossing a year's turn
            val ons = (0 until 730 step 3).map { today.withDayOfYear(1).plusDays(it.toLong()) }
            val labels = listOf(label(mode, 0, today, weekStart, words, locale)) + ons.map { label(mode, 1, it, weekStart, words, locale) }
            // The widest few of each length is all a slot needs
            labels.distinct().sortedByDescending { it.length }.take(12) + labels.first()
        }

    private val samples = java.util.concurrent.ConcurrentHashMap<List<Any>, List<String>>()

    /**
     * Labels at least as wide as any a card with [modes] can actually show, back as far as [first]: every
     * mode's present name and its stepped-back labels (at most about [cap] of each, evenly spread, plus
     * the furthest). Sizes the slot its label sits in so the arrows never move, without making room for
     * dates the card can't reach.
     */
    fun reachableSamples(modes: List<PeriodMode>, today: LocalDate, weekStart: DayOfWeek = DayOfWeek.MONDAY, first: LocalDate? = null,
                         words: Words = Words(), locale: Locale = Locale.getDefault(), cap: Int = 400): List<String> =
        samples.getOrPut(listOf("reachable", modes, today, weekStart, first ?: "", locale, cap, words.today, words.week, words.month, words.year,
            words.all, words.thisWeek, modes.map { words.lastDays(it.length) })) {
            val labels = modes.flatMap { mode ->
                val furthest = furthestBack(mode, today, weekStart, first)
                val step = furthest / cap.coerceAtLeast(1) + 1
                ((0..furthest step step) + furthest).distinct().map { label(mode, it, today, weekStart, words, locale) }
            }.distinct()
            // The widest few of each length is all a slot needs
            labels.sortedByDescending { it.length }.take(80) + modes.map { label(it, 0, today, weekStart, words, locale) }
        }.distinct()

    /** [range] as [start, end) milliseconds in [zone], each end at the start of its day there */
    fun millis(range: Pair<LocalDate, LocalDate>, zone: ZoneId = ZoneId.systemDefault()): Pair<Long, Long> =
        range.first.atStartOfDay(zone).toInstant().toEpochMilli() to range.second.atStartOfDay(zone).toInstant().toEpochMilli()

    /** The next of [modes] after [current] in the cycle Day → Week → Month → Year → All → Day */
    fun nextMode(modes: List<PeriodMode>, current: PeriodMode): PeriodMode {
        val ordered = sortedModes(modes)
        val i = ordered.indexOf(current)
        return ordered[(i + 1) % ordered.size]
    }

    /** [modes] in cycle order (fixed windows of days after the others) */
    fun sortedModes(modes: List<PeriodMode>): List<PeriodMode> =
        modes.distinct().sortedBy { PeriodMode.CYCLE.indexOf(it).let { i -> if (i < 0) PeriodMode.CYCLE.size + it.length else i } }

    /** The mode a card starts on: [saved] (a span's name) if the card still has it, else [default] */
    fun startMode(modes: List<PeriodMode>, saved: String?, default: PeriodMode): PeriodMode =
        modes.firstOrNull { it.span.name == saved && saved != PeriodMode.Span.DAYS.name } ?: default.takeIf { it in modes } ?: modes.first()
}
