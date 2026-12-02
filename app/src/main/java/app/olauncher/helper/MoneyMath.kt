package app.olauncher.helper

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** The sums behind a shop's or a category's page (no Android in here, so it's unit-tested) */
object MoneyMath {

    /**
     * The bars a period of [span] from [start] to [end] (exclusive) is drawn as: a day each for a week or a
     * month, a month each for a year, and for everything a month each, or a year each past [MAX_MONTHS] months.
     */
    fun buckets(span: PeriodMode.Span, start: LocalDate, end: LocalDate): List<Pair<LocalDate, LocalDate>> {
        val step: (LocalDate) -> LocalDate = when (span) {
            PeriodMode.Span.YEAR -> { d -> d.plusMonths(1) }
            PeriodMode.Span.ALL -> if (ChronoUnit.MONTHS.between(start.withDayOfMonth(1), end) > MAX_MONTHS) { d -> d.plusYears(1) } else { d -> d.plusMonths(1) }
            else -> { d -> d.plusDays(1) }
        }
        val first = when (span) {
            PeriodMode.Span.YEAR -> start.withDayOfMonth(1)
            PeriodMode.Span.ALL -> if (ChronoUnit.MONTHS.between(start.withDayOfMonth(1), end) > MAX_MONTHS) start.withDayOfYear(1) else start.withDayOfMonth(1)
            else -> start
        }
        val list = mutableListOf<Pair<LocalDate, LocalDate>>()
        var at = first
        while (at < end) {
            val next = step(at)
            list += at to next
            at = next
        }
        return list
    }

    /** What's summed in [buckets]: each bucket's [cents] by [dates] */
    fun sums(buckets: List<Pair<LocalDate, LocalDate>>, spends: List<Pair<LocalDate, Long>>): List<Long> =
        buckets.map { (from, to) -> spends.filter { it.first >= from && it.first < to }.sumOf { it.second } }

    /** How someone shops somewhere: how many times, the usual spend, and on which day and hour usually */
    data class Habits(val visits: Int, val averageCents: Long, val usualDay: DayOfWeek?, val usualHour: Int?)

    /** [Habits] from each purchase's time and cents; refunds don't count as visits */
    fun habits(spends: List<Pair<LocalDateTime, Long>>): Habits {
        val visits = spends.filter { it.second > 0 }
        if (visits.isEmpty()) return Habits(0, 0, null, null)
        val day = visits.groupingBy { it.first.dayOfWeek }.eachCount().entries.sortedWith(compareBy({ -it.value }, { it.key.value })).first().key
        val hour = visits.groupingBy { it.first.hour }.eachCount().entries.sortedWith(compareBy({ -it.value }, { it.key })).first().key
        return Habits(visits.size, visits.sumOf { it.second } / visits.size, day, hour)
    }

    /** How much of a weekly [limitCents] a day may take: a seventh of it */
    fun dayShare(limitCents: Long): Long = limitCents / 7

    /** How full a day's jar is for [cents] against [perDayCents], 0 to 1, and whether it's over */
    fun jar(cents: Long, perDayCents: Long): Pair<Float, Boolean> {
        if (perDayCents <= 0 || cents <= 0) return 0f to false
        val level = cents.toFloat() / perDayCents
        return level.coerceAtMost(1f) to (cents > perDayCents)
    }

    private const val MAX_MONTHS = 24
}
