package app.olauncher.helper

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Which days have a day page, and how the Days list names them, as pure rules. Day pages go from the
 * first day with anything in it (or [MIN_DAYS_BACK] days ago, whichever is earlier) up to today.
 */
object DayRange {

    /** Day pages always reach at least this far back, so a new install can still swipe through last month */
    const val MIN_DAYS_BACK = 30L

    /** The earliest of [keys] (ISO dates; others ignored), not after [today] */
    fun earliest(keys: Collection<String>, today: LocalDate): LocalDate? =
        keys.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.filter { !it.isAfter(today) }.minOrNull()

    /** The first day page: the [earliest] day with data, [opened] (a day asked for) or [MIN_DAYS_BACK] ago, whichever is first */
    fun first(earliest: LocalDate?, today: LocalDate, opened: LocalDate = today): LocalDate =
        minOf(earliest ?: opened, opened, today.minusDays(MIN_DAYS_BACK))

    /** Every day with a day page, oldest first, ending with [today] */
    fun days(earliest: LocalDate?, today: LocalDate): List<LocalDate> {
        val first = first(earliest, today)
        val count = ChronoUnit.DAYS.between(first, today).toInt() + 1
        return List(count) { first.plusDays(it.toLong()) }
    }

    /** How a day's row is named: Today, Yesterday, or its date (with the year when it's not this year's) */
    enum class Name { TODAY, YESTERDAY, DATE, DATE_WITH_YEAR }

    fun name(date: LocalDate, today: LocalDate): Name = when {
        date == today -> Name.TODAY
        date == today.minusDays(1) -> Name.YESTERDAY
        date.year == today.year -> Name.DATE
        else -> Name.DATE_WITH_YEAR
    }

    /** Whether a day's row shows its weekday on the right (not for Today and Yesterday) */
    fun showsWeekday(date: LocalDate, today: LocalDate): Boolean = name(date, today).let { it == Name.DATE || it == Name.DATE_WITH_YEAR }
}
