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

    @Test fun aFolderRowsHintComesAndGoesInPlace() {
        assertEquals("93%", LiveList.merge(listOf(row("usage", null)), listOf(row("usage", "93%")), blanks = true)?.single()?.value)
        assertNull(LiveList.merge(listOf(row("usage", null)), listOf(row("usage", null), row("stats")), blanks = true))
        assertNull(LiveList.merge(listOf(DataRow("inbox", "Inbox")), listOf(DataRow("inbox", "Inbox", locked = true)), blanks = true))
    }

    @Test fun rowNumbersAreReadOnlyWhenOld() {
        assertNull(RowNumberRules.waitMs(0, saving = false))
        assertEquals(120_000L, RowNumberRules.waitMs(2, saving = false))
        assertEquals(900_000L, RowNumberRules.waitMs(2, saving = true))
        assertEquals(3_600_000L, RowNumberRules.waitMs(60, saving = true))
        assertEquals(0L, left(null))
        assertEquals(90_000L, left(30_000L))
        assertEquals(0L, left(120_000L))
    }

    @Test fun aFailedReadIsTriedAgainOnlyByTheT3Page() {
        assertEquals(90_000L, left(30_000L, failed = true, from = RowNumberRules.From.HOME))
        assertEquals(0L, left(1_000L, failed = true, from = RowNumberRules.From.OPENED))
        assertEquals(30_000L, left(30_000L, failed = true, from = RowNumberRules.From.STAYING))
        assertEquals(90_000L, left(30_000L, from = RowNumberRules.From.OPENED))
    }

    private fun left(age: Long?, failed: Boolean = false, from: RowNumberRules.From = RowNumberRules.From.HOME) =
        RowNumberRules.leftMs(age, 120_000L, failed, from)

    @Test fun neverReadsMoreOftenThanEveryFiveSeconds() {
        assertEquals(0, T3PhoneKey.STATS_SECONDS.clamp(0))
        assertEquals(5, T3PhoneKey.STATS_SECONDS.clamp(1))
        assertEquals(10, T3PhoneKey.STATS_SECONDS.clamp(10))
    }
}
