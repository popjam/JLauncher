package app.olauncher.helper

import app.olauncher.data.BackupManager
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class SavedTextsTest {

    private val date = LocalDate.of(2026, 12, 20)

    @Test
    fun onlyChangedDaysAreWrittenOutAgain() {
        val written = mutableListOf<String>()
        val texts = DayTexts<List<String>> { written += it.first(); JSONObject().put("v", it.first()).toString() }
        val a = listOf("a")
        val b = listOf("b")
        assertEquals("""{"2026-12-20":{"v":"a"},"2026-12-21":{"v":"b"}}""", texts.json(linkedMapOf(date to a, date.plusDays(1) to b)))
        assertEquals("""{"2026-12-20":{"v":"a"},"2026-12-21":{"v":"c"}}""", texts.json(linkedMapOf(date to a, date.plusDays(1) to listOf("c"))))
        assertEquals("""{"2026-12-21":{"v":"b"}}""", texts.json(mapOf(date.plusDays(1) to b)))
        assertEquals("{}", texts.json(emptyMap()))
        assertEquals(listOf("a", "b", "c", "b"), written)
    }

    @Test
    fun appTimesReadAsTheOldWayWroteThem() {
        val apps = linkedMapOf("com.a/\"b\"" to 61_000L, "com.é" to 9_000_000_000L)
        val old = JSONObject().put(date.toString(), JSONObject().apply { apps.forEach { (app, ms) -> put(app, ms) } }).toString()
        assertEquals(old, DayTexts(PhoneApps::encode).json(mapOf(date to apps)))
    }

    @Test
    fun musicReadsAsTheOldWayWroteIt() {
        val day = Music.Day(5_000, mapOf("Björk \"x\"" to 5_000L), mapOf(Music.trackKey("A/B", "Björk") to 5_000L), mapOf("k" to 2),
            List(24) { it * 10L }, mapOf("com.spotify" to 5_000L))
        fun map(of: Map<String, Any>) = JSONObject().also { o -> of.forEach { (k, v) -> o.put(k, v) } }
        val old = JSONObject().put(date.toString(), JSONObject().put("ms", day.ms).put("artists", map(day.artists)).put("tracks", map(day.tracks))
            .put("plays", map(day.plays)).put("apps", map(day.apps)).put("hours", JSONArray(day.hours))).toString()
        assertEquals(old, DayTexts(Music::encode).json(mapOf(date to day)))
    }

    @Test
    fun lockdownLogReadsBackTheSame() {
        val state = LockdownLog.State(phone = true, mac = true, onBreak = false)
        val days = LockdownLog.credit(emptyMap(), LocalDateTime.of(2026, 12, 19, 22, 0), LocalDateTime.of(2026, 12, 21, 3, 0), state)
        assertEquals(days, LockdownLog.decode(LockdownLog.encode(days)))
        val more = LockdownLog.credit(days, LocalDateTime.of(2026, 12, 21, 3, 0), LocalDateTime.of(2026, 12, 21, 4, 0), state)
        assertEquals(more, LockdownLog.decode(LockdownLog.encode(more)))
    }

    @Test
    fun sentBreaksAreTheTrimmedLog() {
        val log = listOf(Breaks.Entry("a", 1_000, 2_000, Breaks.PHONE), Breaks.Entry("a", 1_000, 3_000, Breaks.PHONE), Breaks.Entry("b", 90_000, 95_000, Breaks.PHONE))
        listOf(100_000L, 100_001L, 40L * 24 * 3_600_000, 100_000L).forEach { now ->
            assertEquals(Breaks.encodeLog(Breaks.trim(log, now)), Breaks.sentLog(log, now))
        }
    }

    @Test
    fun theBackupsTimeIsAddedWithoutTouchingTheRest() {
        val backup = JSONObject().put("a", JSONObject().put("b", "x\n}")).put("list", JSONArray(listOf(1, 2)))
        listOf(backup.toString(2), "{}").forEach { text ->
            val out = JSONObject(BackupManager.withSavedAt(text, 123))
            assertEquals(123L, out.getLong("savedAt"))
            out.remove("savedAt")
            assertEquals(JSONObject(text).toString(), out.toString())
        }
    }
}
