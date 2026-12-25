package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ScreenTodayTest {

    private val today = LocalDate.of(2026, 3, 4)

    @Test
    fun theStatsAreUsedOnceTheyAreRead() {
        assertEquals(90L, ScreenToday.pick(today, true, 90L, "2026-03-04" to 60L))
        assertEquals(0L, ScreenToday.pick(today, true, null, "2026-03-04" to 60L))
    }

    @Test
    fun untilThenTodaysLastValueIs() {
        assertEquals(60L, ScreenToday.pick(today, false, null, "2026-03-04" to 60L))
        assertEquals(0L, ScreenToday.pick(today, false, null, "2026-03-03" to 60L))
        assertEquals(0L, ScreenToday.pick(today, false, null, null))
    }
}
