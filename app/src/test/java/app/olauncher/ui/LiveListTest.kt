package app.olauncher.ui

import app.olauncher.t3.T3PhoneKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveListTest {

    private fun row(key: String, value: String? = "1", name: String = key, section: Boolean = false) = DataRow(key, name, value = value, section = section)

    @Test fun waitsTheSetTime() = assertEquals(10_000L, LiveList.waitMs(10, saving = false, failing = false))

    @Test fun offNeverReads() {
        assertNull(LiveList.waitMs(0, saving = false, failing = false))
        assertNull(LiveList.waitMs(0, saving = true, failing = true))
    }

    @Test fun slowsDownInBatterySaverAndWhenReadsFail() {
        assertEquals(60_000L, LiveList.waitMs(10, saving = true, failing = false))
        assertEquals(60_000L, LiveList.waitMs(10, saving = false, failing = true))
        assertEquals(300_000L, LiveList.waitMs(300, saving = true, failing = false))
    }

    @Test fun takesNewValuesAndKeepsTheShownOrder() {
        val merged = LiveList.merge(listOf(row("mem"), row("cpu")), listOf(row("cpu", "5"), row("mem", "6")))
        assertEquals(listOf("mem" to "6", "cpu" to "5"), merged?.map { it.key to it.value })
    }

    @Test fun takesAProgramsNewName() =
        assertEquals("Chrome", LiveList.merge(listOf(row("app:0", name = "Code")), listOf(row("app:0", name = "Chrome")))?.single()?.name)

    @Test fun redrawsWhenTheRowsDiffer() {
        assertNull(LiveList.merge(listOf(row("cpu")), listOf(row("cpu"), row("mem"))))
        assertNull(LiveList.merge(listOf(row("cpu")), listOf(row("off"))))
        assertNull(LiveList.merge(listOf(row("cpu")), listOf(row("cpu", null))))
        assertNull(LiveList.merge(listOf(row("m", name = "PC", section = true)), listOf(row("m", name = "Mac", section = true))))
    }

    @Test fun neverReadsMoreOftenThanEveryFiveSeconds() {
        assertEquals(0, T3PhoneKey.STATS_SECONDS.clamp(0))
        assertEquals(5, T3PhoneKey.STATS_SECONDS.clamp(1))
        assertEquals(10, T3PhoneKey.STATS_SECONDS.clamp(10))
    }
}
