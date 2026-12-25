package app.olauncher.helper

import java.time.DayOfWeek

object DayRuns {

    fun of(days: Collection<DayOfWeek>): List<Pair<DayOfWeek, DayOfWeek>> {
        val on = days.toSet()
        if (on.size == 7) return listOf(DayOfWeek.MONDAY to DayOfWeek.SUNDAY)
        return DayOfWeek.values().filter { it in on && it.minus(1) !in on }.flatMap { from ->
            val run = generateSequence(from) { it.plus(1) }.takeWhile { it in on }.toList()
            if (run.size < 3) run.map { it to it } else listOf(run.first() to run.last())
        }
    }
}
