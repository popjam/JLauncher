package app.olauncher.helper

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * The sums behind the cards every place, shop, category and project page has (Trends, All time, How
 * often, By weekday), from one number a day: hours there, dollars spent, hours worked on it. Days from
 * the first one counted up to today that have no number count as 0. No Android in here, so it's
 * unit-tested. Also the order those pages are swiped through.
 */
object DetailMath {

    enum class Grouping { WEEKS, MONTHS, YEARS }

    /** A week, month or year from [start] to [end] (the day after its last): its [total] over the [days] of it counted */
    data class Point(val start: LocalDate, val end: LocalDate, val total: Float, val days: Int) {
        /** The average a day */
        val average: Float get() = if (days > 0) total / days else 0f
    }

    /** How many weeks or months Trends goes back at most (every year shows) */
    fun trendLength(grouping: Grouping) = when (grouping) {
        Grouping.WEEKS -> 13
        Grouping.MONTHS -> 12
        Grouping.YEARS -> Int.MAX_VALUE
    }

    /** The start of the week, month or year [date] is in */
    fun periodStart(grouping: Grouping, date: LocalDate, weekStart: DayOfWeek): LocalDate = when (grouping) {
        Grouping.WEEKS -> date.with(TemporalAdjusters.previousOrSame(weekStart))
        Grouping.MONTHS -> date.withDayOfMonth(1)
        Grouping.YEARS -> date.withDayOfYear(1)
    }

    private fun next(grouping: Grouping, start: LocalDate) = when (grouping) {
        Grouping.WEEKS -> start.plusWeeks(1)
        Grouping.MONTHS -> start.plusMonths(1)
        Grouping.YEARS -> start.plusYears(1)
    }

    private fun previous(grouping: Grouping, start: LocalDate) = when (grouping) {
        Grouping.WEEKS -> start.minusWeeks(1)
        Grouping.MONTHS -> start.minusMonths(1)
        Grouping.YEARS -> start.minusYears(1)
    }

    /**
     * Each week, month or year from the one holding [first] (but at most [max] of them) up to the one
     * holding [today], oldest first, with its total and the days of it counted (from [first], up to today).
     */
    fun trend(values: Map<LocalDate, Float>, first: LocalDate, today: LocalDate, grouping: Grouping,
              weekStart: DayOfWeek = DayOfWeek.MONDAY, max: Int = trendLength(grouping)): List<Point> {
        if (first > today) return emptyList()
        val points = ArrayList<Point>()
        var start = periodStart(grouping, today, weekStart)
        while (points.size < max) {
            val end = next(grouping, start)
            val from = maxOf(start, first)
            val to = minOf(end, today.plusDays(1))
            val days = ChronoUnit.DAYS.between(from, to).toInt()
            if (days <= 0) break
            points.add(Point(start, end, total(values, from, to), days))
            if (start <= first) break
            start = previous(grouping, start)
        }
        return points.reversed()
    }

    /** What [values] add up to from [from] up to the day before [to] */
    fun total(values: Map<LocalDate, Float>, from: LocalDate, to: LocalDate): Float =
        values.entries.filter { it.key >= from && it.key < to }.sumOf { it.value.toDouble() }.toFloat()

    /** Everything so far: the total, the average a day since [first], the best day, and the first and last day with anything */
    data class AllTime(
        val total: Float,
        val perDay: Float,
        val bestDay: LocalDate?,
        val best: Float,
        val firstActive: LocalDate?,
        val lastActive: LocalDate?,
        val activeDays: Int,
    )

    fun allTime(values: Map<LocalDate, Float>, first: LocalDate, today: LocalDate): AllTime {
        val counted = values.filterKeys { it >= first && it <= today }
        val total = counted.values.sumOf { it.toDouble() }.toFloat()
        val days = (ChronoUnit.DAYS.between(first, today) + 1).coerceAtLeast(1)
        val active = counted.filterValues { it > 0f }.toSortedMap()
        // The earliest of equal best days
        val best = active.entries.fold(null as Map.Entry<LocalDate, Float>?) { most, e -> if (most == null || e.value > most.value) e else most }
        return AllTime(total, total / days, best?.key, best?.value ?: 0f, active.keys.firstOrNull(), active.keys.lastOrNull(), active.size)
    }

    /** The days from [start] up to the day before [end] with anything */
    fun activeDays(values: Map<LocalDate, Float>, start: LocalDate, end: LocalDate): Set<LocalDate> =
        values.filter { (date, value) -> date >= start && date < end && value > 0f }.keys

    /**
     * The average of every Monday, every Tuesday and so on from [first] up to [today] (days without
     * anything as 0), starting with [weekStart]'s; null for a weekday that hasn't come yet.
     */
    fun weekdayAverages(values: Map<LocalDate, Float>, first: LocalDate, today: LocalDate, weekStart: DayOfWeek = DayOfWeek.MONDAY): List<Float?> {
        val sums = DoubleArray(7)
        val counts = IntArray(7)
        var day = first
        while (day <= today) {
            val i = (day.dayOfWeek.value - weekStart.value + 7) % 7
            sums[i] += (values[day] ?: 0f).toDouble()
            counts[i]++
            day = day.plusDays(1)
        }
        return (0 until 7).map { if (counts[it] == 0) null else (sums[it] / counts[it]).toFloat() }
    }

    /** The top of a chart's axis for values up to [highest]: twice a round step (1, 2, 2.5 or 5 times a power of ten), so its middle is round too */
    fun niceMax(highest: Float): Float {
        if (highest <= 0f || highest.isNaN()) return 1f
        val half = highest / 2
        var power = 1f
        while (power * 10 <= half) power *= 10
        while (power > half) power /= 10
        val step = listOf(1f, 2f, 2.5f, 5f, 10f).map { it * power }.first { it >= half }
        return step * 2
    }

    /**
     * The order a kind of page is swiped through: [items] by when each last had anything ([lastActive],
     * e.g. its last visit or purchase), most recent first; ones with nothing at the end in their order.
     * [opened] is put first if it isn't among them.
     */
    fun <K> swipeOrder(items: Collection<K>, lastActive: Map<K, Long>, opened: K? = null): List<K> {
        val sorted = items.distinct().sortedWith(compareByDescending<K> { lastActive[it] ?: Long.MIN_VALUE })
        return if (opened != null && opened !in sorted) listOf(opened) + sorted else sorted
    }
}
