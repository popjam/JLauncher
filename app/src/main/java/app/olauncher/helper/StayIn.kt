package app.olauncher.helper

import java.time.LocalDate

/** Staying in's streaks, apart from Android */
object StayIn {
    /**
     * The most days in a row of [dates] (in order) where [stayedIn] is [want]. A day it doesn't know
     * (null) ends a streak.
     */
    fun longestRun(dates: List<LocalDate>, want: Boolean, stayedIn: (LocalDate) -> Boolean?): Int {
        var best = 0
        var run = 0
        dates.forEach { date ->
            run = if (stayedIn(date) == want) run + 1 else 0
            best = maxOf(best, run)
        }
        return best
    }
}
