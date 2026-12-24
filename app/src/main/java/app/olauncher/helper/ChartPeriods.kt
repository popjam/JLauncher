package app.olauncher.helper

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

object ChartPeriods {

    enum class Span { WEEK, MONTH, YEAR, ALL }

    data class Bar(val from: LocalDate, val until: LocalDate, val label: String) {
        val day: LocalDate? get() = from.takeIf { it.plusDays(1) == until }
        val days: List<LocalDate> get() = PeriodMath.days(from to until)
    }

    data class Words(val thisWeek: String = "This week", val thisMonth: String = "This month", val thisYear: String = "This year", val all: String = "All")

    private const val MONTHS_AS_BARS = 24

    fun range(span: Span, back: Int, today: LocalDate, weekStart: DayOfWeek, first: LocalDate?): Pair<LocalDate, LocalDate> {
        val b = back.coerceAtLeast(0).toLong()
        return when (span) {
            Span.WEEK -> today.with(TemporalAdjusters.previousOrSame(weekStart)).minusWeeks(b).let { it to it.plusWeeks(1) }
            Span.MONTH -> today.withDayOfMonth(1).minusMonths(b).let { it to it.plusMonths(1) }
            Span.YEAR -> LocalDate.of(today.year, 1, 1).minusYears(b).let { it to it.plusYears(1) }
            Span.ALL -> minOf(first ?: today, today).withDayOfMonth(1) to today.withDayOfMonth(1).plusMonths(1)
        }
    }

    fun furthest(span: Span, today: LocalDate, weekStart: DayOfWeek, first: LocalDate?): Int {
        if (first == null || first >= today) return 0
        val now = range(span, 0, today, weekStart, first).first
        val then = range(span, 0, first, weekStart, first).first
        return when (span) {
            Span.WEEK -> ChronoUnit.WEEKS.between(then, now)
            Span.MONTH -> ChronoUnit.MONTHS.between(then, now)
            Span.YEAR -> ChronoUnit.YEARS.between(then, now)
            Span.ALL -> 0L
        }.toInt()
    }

    fun bars(span: Span, back: Int, today: LocalDate, weekStart: DayOfWeek, first: LocalDate?, locale: Locale = Locale.getDefault()): List<Bar> {
        val (from, until) = range(span, back, today, weekStart, first)
        fun months(names: Boolean) = generateSequence(from) { it.plusMonths(1) }.takeWhile { it < until }.toList().let { all ->
            all.map { Bar(it, it.plusMonths(1), if (names) it.month.getDisplayName(TextStyle.NARROW, locale) else "") }
        }
        return when (span) {
            Span.WEEK -> PeriodMath.days(from to until).map { Bar(it, it.plusDays(1), it.dayOfWeek.getDisplayName(TextStyle.NARROW, locale)) }
            Span.MONTH -> PeriodMath.days(from to until).map { Bar(it, it.plusDays(1), if (it.dayOfMonth % 7 == 1) it.dayOfMonth.toString() else "") }
            Span.YEAR -> months(names = true)
            Span.ALL -> if (ChronoUnit.MONTHS.between(from, until) <= MONTHS_AS_BARS) months(names = true)
                else (from.year..today.year).map { Bar(LocalDate.of(it, 1, 1), LocalDate.of(it + 1, 1, 1), it.toString()) }
        }
    }

    fun title(span: Span, back: Int, today: LocalDate, weekStart: DayOfWeek, words: Words, locale: Locale = Locale.getDefault()): String {
        if (span == Span.ALL) return words.all
        if (back <= 0) return when (span) {
            Span.WEEK -> words.thisWeek
            Span.MONTH -> words.thisMonth
            else -> words.thisYear
        }
        val (from, until) = range(span, back, today, weekStart, null)
        return when (span) {
            Span.WEEK -> PeriodMath.rangeText(from, until.minusDays(1), today, locale = locale)
            Span.MONTH -> month(YearMonth.from(from), today, locale)
            else -> from.year.toString()
        }
    }

    fun month(month: YearMonth, today: LocalDate, locale: Locale = Locale.getDefault()): String =
        month.format(DateTimeFormatter.ofPattern(if (month.year == today.year) "LLLL" else "LLLL yyyy", locale))

    fun title(bar: Bar, today: LocalDate, locale: Locale = Locale.getDefault()): String {
        fun f(pattern: String) = bar.from.format(DateTimeFormatter.ofPattern(pattern, locale))
        return when {
            bar.day != null -> f(if (bar.from.year == today.year) "EEE d MMM" else "EEE d MMM yyyy")
            bar.from.plusMonths(1) == bar.until -> month(YearMonth.from(bar.from), today, locale)
            else -> bar.from.year.toString()
        }
    }

    fun value(bar: Bar, values: Map<LocalDate, Float>, total: Boolean): Float? {
        bar.day?.let { return values[it] }
        var sum = 0f
        var count = 0
        values.forEach { (date, value) -> if (date >= bar.from && date < bar.until) { sum += value; count++ } }
        return if (count == 0) null else if (total) sum else sum / count
    }

    fun top(highest: Float?): Float {
        val high = highest?.takeIf { it > 0f && it.isFinite() } ?: return 1f
        val power = 10.0.pow(floor(log10(high.toDouble()))).toFloat()
        return TOPS.firstOrNull { it * power >= high * 0.9999f }?.let { it * power } ?: (ceil(high / power) * power)
    }

    private val TOPS = listOf(1f, 1.5f, 2f, 2.5f, 3f, 4f, 5f, 6f, 8f, 10f)

    fun weeks(month: YearMonth, weekStart: DayOfWeek): List<List<LocalDate?>> {
        val lead = (month.atDay(1).dayOfWeek.value - weekStart.value + 7) % 7
        val cells = List<LocalDate?>(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        return cells.chunked(7).map { week -> week + List(7 - week.size) { null } }
    }
}
