package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class EarlyEndsTest {

    @Test fun keepsTheLastHundred() {
        var list = emptyList<EarlyEnds.End>()
        repeat(105) { list = EarlyEnds.added(list, EarlyEnds.End(it.toLong(), EarlyEnds.PHONE, true, 0L)) }
        assertEquals(EarlyEnds.KEEP, list.size)
        assertEquals(5L, list.first().at)
        assertEquals(104L, list.last().at)
    }

    @Test fun onlyAManualOrRunningTimerCounts() {
        assertTrue(EarlyEnds.counts(manual = true, timedUntil = 0L, now = 10L))
        assertTrue(EarlyEnds.counts(manual = false, timedUntil = 20L, now = 10L))
        assertFalse(EarlyEnds.counts(manual = false, timedUntil = 5L, now = 10L))
    }

    @Test fun roundTrips() {
        val list = listOf(EarlyEnds.End(1L, EarlyEnds.ASSISTANT, false, 9L), EarlyEnds.End(2L, EarlyEnds.MAC, true, 0L))
        assertEquals(list, EarlyEnds.decode(EarlyEnds.json(list).toString()))
        assertEquals(emptyList<EarlyEnds.End>(), EarlyEnds.decode("nonsense"))
    }

    @Test fun historyKeepsTheLastMonth() {
        val today = LocalDate.of(2026, 12, 21)
        val days = mapOf(
            today to LockdownLog.Day(phoneMs = 1, macMs = 2, breakMs = 3, tvMs = 4),
            today.minusDays(30) to LockdownLog.Day(phoneMs = 5),
            today.minusDays(31) to LockdownLog.Day(phoneMs = 6),
        )
        val o = LockdownSync.historyJson(days, today).getJSONObject("days")
        assertEquals(setOf("2026-12-21", "2026-11-21"), o.keys().asSequence().toSet())
        val d = o.getJSONObject("2026-12-21")
        assertEquals(listOf(1L, 2L, 4L, 3L), listOf(d.getLong("p"), d.getLong("m"), d.getLong("t"), d.getLong("b")))
    }
}
