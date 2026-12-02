package app.olauncher.helper

import app.olauncher.data.MoodStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MacHeartbeatTest {

    private val min = 60_000L

    @Test
    fun spansCloseTogetherJoin() {
        val a = listOf(0L to 30 * min, 100 * min to 120 * min)
        val b = listOf(35 * min to 60 * min, 200 * min to 210 * min)
        assertEquals(listOf(0L to 60 * min, 100 * min to 120 * min, 200 * min to 210 * min), MacHeartbeat.merge(a, b))
        // The same spans again change nothing
        assertEquals(MacHeartbeat.merge(a, b), MacHeartbeat.merge(MacHeartbeat.merge(a, b), b))
    }

    @Test
    fun encodesAndDecodes() {
        val spans = listOf(1_000L to 2_000L, 5_000L to 9_000L)
        assertEquals(spans, MacHeartbeat.decode(MacHeartbeat.encode(spans)))
        assertEquals(emptyList<Pair<Long, Long>>(), MacHeartbeat.decode("not json"))
        assertEquals(listOf(1L to 2L), MacHeartbeat.decode("[[1,2],[5],[0,3],[9,4]]"))
    }

    @Test
    fun connectedThroughoutAllowsAFewMinutesAtTheEdges() {
        val start = 1_000 * min
        val end = start + 1_440 * min
        assertTrue(MacHeartbeat.connectedThroughout(listOf(start + 3 * min to end - 2 * min), start, end))
        assertFalse(MacHeartbeat.connectedThroughout(listOf(start + 30 * min to end), start, end))
        assertTrue(MacHeartbeat.connectedThroughout(listOf(start to start + 500 * min, start + 508 * min to end), start, end))
        assertFalse(MacHeartbeat.connectedThroughout(listOf(start to start + 500 * min, start + 520 * min to end), start, end))
    }

    @Test
    fun gapsAreListed() {
        val spans = listOf(0L to 100 * min, 105 * min to 200 * min, 260 * min to 300 * min)
        assertEquals(listOf(200 * min to 260 * min, 300 * min to 400 * min), MacHeartbeat.gaps(spans, 0L, 400 * min))
        assertEquals(listOf(0L to 400 * min), MacHeartbeat.gaps(emptyList(), 0L, 400 * min))
        assertEquals(emptyList<Pair<Long, Long>>(), MacHeartbeat.gaps(spans, 0L, 200 * min))
    }

    @Test
    fun weatherFacesGoByTheHigh() {
        assertEquals(MoodStore.SAD, WeatherHistory.faceFor(8f))
        assertEquals(MoodStore.MILDLY_SAD, WeatherHistory.faceFor(12f))
        assertEquals(MoodStore.NEUTRAL, WeatherHistory.faceFor(21.5f))
        assertEquals(MoodStore.MILDLY_HAPPY, WeatherHistory.faceFor(29.9f))
        assertEquals(MoodStore.HAPPY, WeatherHistory.faceFor(30f))
        assertEquals(5, WeatherHistory.LABELS.size)
    }

    @Test
    fun theDevicesSwitchedOnAreKeptEachDay() {
        val at = { h: Int -> LocalDate.of(2026, 11, 16).atTime(h, 0) }
        var days = LockdownLog.credit(emptyMap(), at(1), at(2), LockdownLog.State(true, true, false, paired = Lockdown.Device.MAC.bit))
        days = LockdownLog.credit(days, at(2), at(3), LockdownLog.State(true, false, false, paired = Lockdown.Device.TV.bit))
        val day = days.getValue(LocalDate.of(2026, 11, 16))
        assertEquals(Lockdown.Device.MAC.bit or Lockdown.Device.TV.bit, day.devices)
        assertEquals(day, LockdownLog.decode(LockdownLog.encode(days)).getValue(LocalDate.of(2026, 11, 16)))
        // Old days without it read as none
        assertEquals(0, LockdownLog.decode("""{"2026-11-15":{"p":1,"m":0,"b":0,"s":"","t":0}}""").values.first().devices)
    }

    @Test
    fun theBreakLogIsKeptLongerHere() {
        val day = 24 * 60 * min
        val now = 500 * day
        val log = listOf(Breaks.Entry("old", now - 30 * day, now - 30 * day + 5 * min, "phone"), Breaks.Entry("new", now - day, now - day + 5 * min, "phone"))
        assertEquals(listOf("new"), Breaks.trim(log, now).map { it.id })
        assertEquals(listOf("old", "new"), Breaks.trim(log, now, Breaks.LOG_KEEP_MS).map { it.id })
    }
}
