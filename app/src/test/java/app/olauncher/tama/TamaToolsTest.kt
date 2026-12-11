package app.olauncher.tama

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TamaToolsTest {

    private fun event(category: String, name: String) = TamaLog.Event(0, 0.0, category, name, 0)

    @Test
    fun logFilters() {
        val sick = event("Care", "Became sick")
        val food = event("Care", "Food eaten")
        val poo = event("Care", "Poo deposited")
        val game = event("Games", "Climb platform")
        val shop = event("Shop", "Bought")
        val life = event("Lifecycle", "Stage changed")
        val tool = event(TamaLog.CATEGORY_TOOLS, "Make hungry")
        listOf(sick, food, poo, game, shop, life, tool).forEach { assertTrue(TamaLog.matches(it, TamaLog.Filter.ALL)) }
        assertTrue(TamaLog.matches(sick, TamaLog.Filter.HEALTH))
        assertTrue(TamaLog.matches(poo, TamaLog.Filter.HEALTH))
        assertFalse(TamaLog.matches(sick, TamaLog.Filter.CARE))
        assertTrue(TamaLog.matches(food, TamaLog.Filter.CARE))
        assertTrue(TamaLog.matches(game, TamaLog.Filter.GAMES))
        assertTrue(TamaLog.matches(shop, TamaLog.Filter.GAMES))
        assertTrue(TamaLog.matches(life, TamaLog.Filter.LIFE))
        assertFalse(TamaLog.matches(tool, TamaLog.Filter.CARE))
    }

    @Test
    fun logLinesRoundTrip() {
        val e = TamaLog.Event(1765500000000, 3600.5, "Care", "Food eaten", 3)
        assertEquals(listOf(e), TamaLog.parse(TamaLog.line(e)))
        assertEquals(emptyList<TamaLog.Event>(), TamaLog.parse("bad line\n\n"))
    }

    @Test
    fun durations() {
        assertEquals("12m 30s", TamaTimeText.duration(750.0))
        assertEquals("3h 15m", TamaTimeText.duration(3 * 3600.0 + 15 * 60))
        assertEquals("2d 4h", TamaTimeText.duration(2 * 86_400.0 + 4 * 3600))
        assertEquals(2 * 86_400.0 + 3 * 3600 + 10 * 60, TamaTimeText.parse("2d 3h 10m")!!, 0.0)
        assertEquals(45.0, TamaTimeText.parse("45")!!, 0.0)
        assertEquals(750.0, TamaTimeText.parse(TamaTimeText.duration(750.0))!!, 0.0)
        assertNull(TamaTimeText.parse("soon"))
        assertNull(TamaTimeText.parse("2x"))
        assertNull(TamaTimeText.parse(""))
    }

    @Test
    fun snapshotNames() {
        val at = java.time.LocalDateTime.of(2026, 12, 11, 14, 2).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals("Adult · 11 Dec 14:02", TamaSnapshots.defaultName("Adult", at))
    }
}
