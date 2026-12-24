package app.olauncher.helper

import java.time.LocalDate

internal object StatRanks {

    fun averages(groups: Int, days: List<LocalDate>, groupOf: (LocalDate) -> Int?, value: (LocalDate) -> Float?): List<Pair<Float, Int>?> {
        val found = List(groups) { mutableListOf<Float>() }
        days.forEach { date ->
            val group = groupOf(date) ?: return@forEach
            val amount = value(date) ?: return@forEach
            found.getOrNull(group)?.add(amount)
        }
        return found.map { list -> if (list.isEmpty()) null else list.average().toFloat() to list.size }
    }

    fun totals(days: List<LocalDate>, of: (LocalDate) -> Map<String, Long>): List<Pair<String, Long>> {
        val totals = mutableMapOf<String, Long>()
        days.forEach { date -> of(date).forEach { (name, amount) -> totals.merge(name, amount, Long::plus) } }
        return totals.entries.filter { it.value > 0 }.map { it.key to it.value }.sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
    }

    fun streaks(done: Set<LocalDate>, today: LocalDate): Pair<Int, Int> {
        var current = 0
        var date = if (today in done) today else today.minusDays(1)
        while (date in done) {
            current++
            date = date.minusDays(1)
        }
        var best = 0
        var run = 0
        var previous: LocalDate? = null
        done.sorted().forEach { day ->
            run = if (previous?.plusDays(1) == day) run + 1 else 1
            best = maxOf(best, run)
            previous = day
        }
        return current to best
    }
}
