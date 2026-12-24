package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class StatRanksTest {

    private val first = LocalDate.of(2026, 3, 1)
    private val days = (0L until 4).map { first.plusDays(it) }

    @Test fun averagesByGroup() {
        val found = StatRanks.averages(3, days, { if (it < first.plusDays(2)) 0 else 1 }, { it.dayOfMonth.toFloat() })
        assertEquals(1.5f to 2, found[0])
        assertEquals(3.5f to 2, found[1])
        assertNull(found[2])
    }

    @Test fun totalsLargestFirstThenName() {
        val found = StatRanks.totals(days) { if (it == first) mapOf("Bo" to 2L, "Al" to 2L, "Cy" to 0L) else mapOf("Dee" to 1L) }
        assertEquals(listOf("Dee" to 3L, "Al" to 2L, "Bo" to 2L), found)
    }

    @Test fun streaksCountFromYesterdayWhenTodayIsNotDone() {
        val done = setOf(first, first.plusDays(1), first.plusDays(2), first.plusDays(4), first.plusDays(5))
        assertEquals(2 to 3, StatRanks.streaks(done, first.plusDays(6)))
        assertEquals(0 to 3, StatRanks.streaks(done, first.plusDays(8)))
    }
}
