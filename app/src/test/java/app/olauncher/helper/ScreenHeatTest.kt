package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenHeatTest {

    private fun cellAt(minute: Int) = minute * ScreenHeat.CELLS / ScreenSpans.DAY

    @Test
    fun quickChecksAreDimAndLongMultiDeviceUseIsBright() {
        // Three 2-minute checks in the morning on the phone
        val checks = listOf(listOf(480 until 482, 500 until 502, 520 until 522))
        // 18:00-22:00 on the phone and the TV together
        val evening = listOf(listOf(1080 until 1320), listOf(1080 until 1320))
        val heat = ScreenHeat.heat(checks + evening)
        val morning = heat[cellAt(500)]
        val night = heat[cellAt(1200)]
        assertTrue("checks dim: $morning", morning in 0.01f..0.15f)
        assertEquals(1f, night, 0.001f)
        // Nothing in between stays empty
        assertEquals(0f, heat[cellAt(720)], 0f)
        assertEquals(0f, heat[cellAt(120)], 0f)
    }

    @Test
    fun oneScreenForHoursIsAboutHalf() {
        val heat = ScreenHeat.heat(listOf(listOf(600 until 840)))
        assertEquals(0.5f, heat[cellAt(720)], 0.01f)
    }

    @Test
    fun spreadSharesMinutesOverTheHoursUsed() {
        // 30 minutes in hour 9 and 90 in hours 20-21
        val hours = ScreenHeat.spread(listOf(540 until 570, 1200 until 1290), 60.0)
        assertEquals(15.0, hours[9], 0.001)
        assertEquals(30.0, hours[20], 0.001)
        assertEquals(15.0, hours[21], 0.001)
        assertEquals(60.0, hours.sum(), 0.001)
        assertEquals(0.0, ScreenHeat.spread(emptyList(), 60.0).sum(), 0.0)
    }
}
