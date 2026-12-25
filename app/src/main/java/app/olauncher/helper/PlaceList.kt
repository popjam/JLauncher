package app.olauncher.helper

import java.time.LocalDate

/** The sums behind Social's Places card and its "When you were out" lines, kept apart from the views to test them */
object PlaceList {

    /** How long ago a place was last visited, as the Places card says it */
    sealed class Ago {
        object Today : Ago()
        object Yesterday : Ago()
        /** 2 to 6 days ago */
        data class Days(val days: Int) : Ago()
        /** A week or more ago: its date, with the year when it isn't this year's */
        data class On(val date: LocalDate, val withYear: Boolean) : Ago()
    }

    fun ago(last: LocalDate, today: LocalDate): Ago {
        val days = java.time.temporal.ChronoUnit.DAYS.between(last, today)
        return when {
            days <= 0 -> Ago.Today
            days == 1L -> Ago.Yesterday
            days < 7 -> Ago.Days(days.toInt())
            else -> Ago.On(last, last.year != today.year)
        }
    }

    /**
     * When a place was last visited: the end of its latest stay of [PlaceMath.MIN_VISIT_MS] or more (stretches
     * close together joined), or null if it never was.
     */
    fun lastVisit(stretches: List<Pair<Long, Long>>): Long? =
        PlaceMath.joinStays(stretches).filter { it.second - it.first >= PlaceMath.MIN_VISIT_MS }.maxOfOrNull { it.second }

    fun wentOn(days: Map<LocalDate, Social.Day>): Map<Int, Set<LocalDate>> {
        val went = HashMap<Int, MutableSet<LocalDate>>()
        days.forEach { (date, day) ->
            val spent = HashMap<Int, Long>()
            day.stretches.forEach { if (it.place >= 0) spent.merge(it.place, it.ms, Long::plus) }
            spent.forEach { (place, ms) -> if (PlaceMath.wentTo(ms)) went.getOrPut(place) { HashSet() } += date }
        }
        return went
    }

    fun lastVisits(days: Collection<Social.Day>): Map<Int, Long> {
        val stays = HashMap<Int, MutableList<Pair<Long, Long>>>()
        days.forEach { day -> day.stretches.forEach { if (it.place >= 0) stays.getOrPut(it.place) { mutableListOf() } += it.start to it.end } }
        return stays.entries.mapNotNull { (place, list) -> lastVisit(list)?.let { place to it } }.toMap()
    }

    /** [items] most recently visited first (by [last]), then the never visited ones by [name] */
    fun <T> byRecent(items: List<T>, last: (T) -> Long?, name: (T) -> String): List<T> =
        items.sortedWith(compareByDescending<T, Long?>(nullsFirst()) { last(it) }.thenBy(String.CASE_INSENSITIVE_ORDER) { name(it) })

    /** The old card merged into Places, by its key */
    const val OLD_SUGGESTED = "Suggested places"

    /**
     * A saved card [order] and [hidden] set with the old "Suggested places" card taken out: it's part of the
     * Places card now, which keeps its own place and stays hidden only if it was hidden itself.
     */
    fun withoutOldSuggested(order: List<String>, hidden: Set<String>): Pair<List<String>, Set<String>> =
        order.filter { it != OLD_SUGGESTED } to hidden.filter { it != OLD_SUGGESTED }.toSet()

    // --- When you were out ---

    /** The lines start at 7am and end at midnight */
    const val DAY_FROM_HOUR = 7

    /** Hours labelled under the lines, from [DAY_FROM_HOUR] to midnight (24) */
    val HOUR_LABELS = listOf(7, 12, 18, 24)

    /**
     * Where a stretch from [start] to [end] sits on a line from [from] to [to], as fractions of it (0 to 1),
     * cut to the line; null when none of it is on the line.
     */
    fun span(start: Long, end: Long, from: Long, to: Long): Pair<Float, Float>? {
        val a = maxOf(start, from)
        val b = minOf(end, to)
        if (b <= a || to <= from) return null
        val length = (to - from).toFloat()
        return (a - from) / length to (b - from) / length
    }

    /** Where [hour] (7 to 24) sits on the line, 0 to 1 */
    fun hourAt(hour: Int): Float = (hour - DAY_FROM_HOUR) / (24f - DAY_FROM_HOUR)
}
