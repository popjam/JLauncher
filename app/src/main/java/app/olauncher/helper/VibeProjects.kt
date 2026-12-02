package app.olauncher.helper

import java.time.LocalDate
import java.time.YearMonth

/**
 * The sums behind a vibecoding project's page (no Android in here, so it's unit-tested): one project's
 * days out of [Vibecoding.days], its totals, streaks and the bars a period is drawn with.
 */
object VibeProjects {

    /** [name]'s days, only those it was worked on (any time, prompt or commit) */
    fun days(all: Map<LocalDate, Vibecoding.Day>, name: String): Map<LocalDate, Vibecoding.Project> =
        all.mapNotNull { (date, day) -> day.projects[name]?.takeIf { worked(it) }?.let { date to it } }.toMap()

    fun worked(p: Vibecoding.Project) = p.minutes > 0 || p.prompts > 0 || p.commits > 0

    /** Everything in [days] added together */
    fun total(days: Collection<Vibecoding.Project>): Vibecoding.Project =
        days.fold(Vibecoding.Project(0, 0), Vibecoding.Project::plus)

    /**
     * The run of days in a row worked on up to [today] (or up to yesterday, while today hasn't been
     * worked on yet), and the longest run ever.
     */
    fun streaks(active: Set<LocalDate>, today: LocalDate): Pair<Int, Int> {
        var current = 0
        var day = if (today in active) today else today.minusDays(1)
        while (day in active) {
            current++
            day = day.minusDays(1)
        }
        var longest = 0
        var run = 0
        var last: LocalDate? = null
        active.sorted().forEach { d ->
            run = if (last != null && d == last!!.plusDays(1)) run + 1 else 1
            longest = maxOf(longest, run)
            last = d
        }
        return current to longest
    }

    /**
     * The bars for the days [start] to [end) (end is the day after the last): a bar a day, or a bar a
     * month when it's over [MAX_DAY_BARS] days. Each is (its first day, the day after its last).
     */
    fun buckets(start: LocalDate, end: LocalDate): List<Pair<LocalDate, LocalDate>> {
        if (!end.isAfter(start)) return emptyList()
        val count = java.time.temporal.ChronoUnit.DAYS.between(start, end)
        if (count <= MAX_DAY_BARS) return (0 until count).map { start.plusDays(it) to start.plusDays(it + 1) }
        val out = mutableListOf<Pair<LocalDate, LocalDate>>()
        var month = YearMonth.from(start)
        while (month.atDay(1) < end) {
            out.add(maxOf(month.atDay(1), start) to minOf(month.plusMonths(1).atDay(1), end))
            month = month.plusMonths(1)
        }
        return out
    }

    /** [days] added up within each of [buckets] */
    fun sums(days: Map<LocalDate, Vibecoding.Project>, buckets: List<Pair<LocalDate, LocalDate>>): List<Vibecoding.Project> =
        buckets.map { (from, to) -> total(days.filterKeys { it >= from && it < to }.values) }

    /** Days within a month's bars, so a month or less shows a bar a day */
    const val MAX_DAY_BARS = 62
}
