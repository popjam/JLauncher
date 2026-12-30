package app.olauncher.helper.usageStats

import android.app.usage.UsageEvents
import org.junit.Assert.assertEquals
import org.junit.Test

class ForegroundStatsTest {

    private val resumed = UsageLogEvent(1_000, UsageEvents.Event.ACTIVITY_RESUMED, "demo.shop", "Main")
    private val paused = UsageLogEvent(4_000, UsageEvents.Event.ACTIVITY_PAUSED, "demo.shop", "Main")

    private fun used(events: List<UsageLogEvent>, front: String?) =
        ForegroundStats.from(events, 0, 100_000, emptyList(), "own", { _, _, _ -> false }, { true }, { 61_000 }, front)
            .sumOf { it.endTime - it.beginTime }

    @Test
    fun `the app in front counts while it is still open`() = assertEquals(60_000, used(listOf(resumed), "demo.shop"))

    @Test
    fun `an open session of another app is not counted`() = assertEquals(0, used(listOf(resumed), "demo.shopping"))

    @Test
    fun `a closed session is not extended`() = assertEquals(3_000, used(listOf(resumed, paused), "demo.shop"))

    @Test
    fun `naming a front app with no events adds nothing`() = assertEquals(0, used(emptyList(), "demo.shop"))
}
