package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek.*

class DayRunsTest {

    @Test fun daysInARowBecomeOneRunOverTheWeekend() =
        assertEquals(listOf(SUNDAY to THURSDAY), DayRuns.of(listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, SUNDAY)))

    @Test fun oneOrTwoDaysStayAsTheyAre() =
        assertEquals(listOf(MONDAY to MONDAY, WEDNESDAY to WEDNESDAY, THURSDAY to THURSDAY), DayRuns.of(listOf(MONDAY, WEDNESDAY, THURSDAY)))

    @Test fun runsAndSingleDaysMix() =
        assertEquals(listOf(MONDAY to WEDNESDAY, SATURDAY to SATURDAY), DayRuns.of(listOf(MONDAY, TUESDAY, WEDNESDAY, SATURDAY)))

    @Test fun everyDayAndNone() {
        assertEquals(listOf(MONDAY to SUNDAY), DayRuns.of(values().toList()))
        assertEquals(emptyList<Any>(), DayRuns.of(emptyList()))
    }
}
