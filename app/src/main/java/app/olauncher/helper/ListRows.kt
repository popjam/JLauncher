package app.olauncher.helper

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Pure rules for the list pages (Places, People, Projects, Shops, Categories) and the card pages opened
 * from them: their natural order, the order their pages are swiped through, and how long ago things were.
 */
object ListRows {

    /** [last] (when each key last had anything) as keys, most recent first, then by key; keys never active last */
    fun recentFirst(last: Map<String, Long>): List<String> =
        last.entries.sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key.lowercase() }).map { it.key }

    /**
     * The pages swiped through from [opened]: [order] (the list's order, hidden ones included) without
     * the [hidden] ones, except [opened] itself, which is always there: at the front when the list
     * doesn't have it (a person seen too rarely to be listed, a project folder not on the list).
     */
    fun pagerOrder(order: List<String>, hidden: Set<String>, opened: String): List<String> {
        val shown = order.filter { it !in hidden || it == opened }.distinct()
        return if (opened in shown || opened.isEmpty()) shown else listOf(opened) + shown
    }

    /** How long ago a day was, for a row's value: today, yesterday, a few days ago, or the date */
    sealed class Ago {
        object Today : Ago()
        object Yesterday : Ago()
        class Days(val n: Int) : Ago()
        class Date(val date: LocalDate, val withYear: Boolean) : Ago()
    }

    /** "Today", "Yesterday", "3 days ago" up to [DAYS_AGO] days, then the date (with its year if not this year) */
    fun ago(date: LocalDate, today: LocalDate): Ago {
        val days = ChronoUnit.DAYS.between(date, today)
        return when {
            days <= 0L -> Ago.Today
            days == 1L -> Ago.Yesterday
            days <= DAYS_AGO -> Ago.Days(days.toInt())
            else -> Ago.Date(date, date.year != today.year)
        }
    }

    const val DAYS_AGO = 6
}
