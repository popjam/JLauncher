package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class SkyTest {

    private val limits = Skies.Limits()
    private val noon: LocalDateTime = LocalDateTime.of(2026, 12, 25, 12, 40)
    private val fetched = 1_800_000_000_000L

    private fun day(code: Int, celsius: Double = 24.0, uv: Int = 5, wind: Double = 10.0) = Skies.pick(code, celsius, uv, wind, true, limits)
    private fun night(code: Int, celsius: Double = 15.0, wind: Double = 10.0) = Skies.pick(code, celsius, 0, wind, false, limits)

    private fun forecast(code: Int = 0, temp: Int = 24, wind: Int = 10, uv: Int = 5, fahrenheit: Boolean = false, rise: LocalTime? = LocalTime.of(5, 30),
                         set: LocalTime? = LocalTime.of(20, 30), isDay: Boolean = true) = Weather.Forecast(fahrenheit, fetched,
        listOf(Weather.Day(LocalDate.of(2026, 12, 25), code, temp, temp, uv, 0, 0.0, wind, rise, set)),
        (0L until 24).map { Weather.Hour(LocalDateTime.of(2026, 12, 25, 0, 0).plusHours(it), code, temp, temp, 0, uv, isDay, wind) })

    private fun now(f: Weather.Forecast?, at: LocalDateTime = noon, later: Long = 60_000L) = Skies.now(f, fetched + later, at, limits)

    @Test fun theDaySkies() {
        assertEquals(Sky.SUNNY, day(0))
        assertEquals(Sky.SUNNY, day(1))
        assertEquals(Sky.PARTLY, day(2))
        assertEquals(Sky.CLOUDY, day(3))
        listOf(45, 48).forEach { assertEquals(Sky.FOG, day(it)) }
        listOf(51, 57, 61, 66, 80).forEach { assertEquals(Sky.LIGHT_RAIN, day(it)) }
        listOf(63, 65, 67, 81, 82).forEach { assertEquals(Sky.HEAVY_RAIN, day(it)) }
        listOf(71, 77, 85, 86).forEach { assertEquals(Sky.SNOW, day(it)) }
        listOf(95, 96, 99).forEach { assertEquals(Sky.STORM, day(it)) }
        assertEquals(Sky.UV, day(0, uv = 8))
        assertEquals(Sky.UV, day(2, uv = 11))
        assertEquals(Sky.CLOUDY, day(3, uv = 11))
        assertEquals(Sky.HOT, day(0, celsius = 35.0, uv = 11))
        assertEquals(Sky.FROSTY, day(0, celsius = 2.0))
        assertEquals(Sky.WINDY, day(3, wind = 40.0))
    }

    @Test fun rainAndStormsWinOverHeatAndWind() {
        assertEquals(Sky.STORM, day(95, celsius = 40.0, wind = 90.0))
        assertEquals(Sky.HEAVY_RAIN, day(65, celsius = 1.0, wind = 90.0))
        assertEquals(Sky.LIGHT_RAIN, day(51, celsius = 40.0))
    }

    @Test fun theNightSkies() {
        assertEquals(Sky.CLEAR_NIGHT, night(0))
        assertEquals(Sky.CLEAR_NIGHT, night(1, celsius = 36.0, wind = 80.0))
        listOf(2, 3, 45).forEach { assertEquals(Sky.CLOUDY_NIGHT, night(it)) }
        listOf(51, 63, 82).forEach { assertEquals(Sky.RAINY_NIGHT, night(it)) }
        assertEquals(Sky.STORM, night(95))
        assertEquals(Sky.SNOW, night(73))
    }

    @Test fun limitsAreTheOnesGiven() {
        assertEquals(Sky.HOT, Skies.pick(0, 30.0, 0, 0.0, true, limits.copy(hot = 30)))
        assertEquals(Sky.FROSTY, Skies.pick(0, 4.0, 0, 0.0, true, limits.copy(frosty = 4)))
        assertEquals(Sky.SUNNY, Skies.pick(0, 20.0, 0, 45.0, true, limits.copy(windy = 60)))
    }

    @Test fun sunriseAndSunsetDecideTheNightToTheMinute() {
        val f = forecast()
        assertEquals(Sky.CLEAR_NIGHT, now(f, noon.withHour(5).withMinute(29)))
        assertEquals(Sky.SUNNY, now(f, noon.withHour(5).withMinute(30)))
        assertEquals(Sky.SUNNY, now(f, noon.withHour(20).withMinute(29)))
        assertEquals(Sky.CLEAR_NIGHT, now(f, noon.withHour(20).withMinute(30)))
        assertEquals(Sky.CLEAR_NIGHT, now(forecast(rise = null, set = null, isDay = false)))
    }

    @Test fun oldMissingOrFutureWeatherIsNoSky() {
        assertNull(now(null))
        assertEquals(Sky.SUNNY, now(forecast(), later = Skies.OLD_MS))
        assertNull(now(forecast(), later = Skies.OLD_MS + 1))
        assertNull(now(forecast(), later = -1))
        assertNull(now(forecast(), noon.plusDays(1)))
        assertNull(now(forecast().copy(hours = emptyList())))
    }

    @Test fun fahrenheitAndMilesAreConverted() {
        assertEquals(Sky.SUNNY, now(forecast(temp = 90, wind = 20, fahrenheit = true)))
        assertEquals(Sky.HOT, now(forecast(temp = 96, wind = 20, fahrenheit = true)))
        assertEquals(Sky.FROSTY, now(forecast(temp = 35, fahrenheit = true)))
        assertEquals(Sky.WINDY, now(forecast(temp = 70, wind = 26, fahrenheit = true)))
    }

    @Test fun everySkyMatchesTheMockUp() {
        val lines = File("src/test/resources/sky/mockup.txt").readLines().filter { it.isNotBlank() }
        assertEquals(Sky.entries.size * (SkyArt.SCENE + 1), lines.size)
        Sky.entries.forEach { sky ->
            val at = lines.indexOf(sky.id)
            assertTrue(sky.id, at >= 0)
            val made = SkyArt.pixels(sky)
            for (y in 0 until SkyArt.SCENE) {
                val row = lines[at + 1 + y].split(" ")
                for (x in 1 until SkyArt.SCENE) {
                    val wanted = row[x].toInt(16)
                    val got = made[(y + SkyArt.PAD) * SkyArt.SIZE + x + SkyArt.PAD]
                    listOf(16, 8, 0).forEach { shift ->
                        val off = ((wanted shr shift) and 0xFF) - ((got shr shift) and 0xFF)
                        assertTrue("${sky.id} at $x,$y: ${row[x]} but ${"%08X".format(got)}", off in -1..1)
                    }
                }
            }
        }
    }

    @Test fun everySkyIsSolidAndTheirOwn() {
        val all = Sky.entries.map { SkyArt.pixels(it, 17.5f) }
        all.forEach { p -> assertTrue(p.all { it ushr 24 == 0xFF }) }
        all.forEachIndexed { i, a -> all.drop(i + 1).forEach { b -> assertNotEquals(a.toList(), b.toList()) } }
    }

    private fun square(color: Int) = IntArray(SkyArt.AVATAR * SkyArt.AVATAR) { i -> if (i / SkyArt.AVATAR in 0..9 && i % SkyArt.AVATAR in 4..13) color else 0 }

    @Test fun theEdgeGoesRoundWhateverIsDrawn() {
        val edge = SkyArt.edge(square(0xFFFF0000.toInt()), SkyArt.DARK_EDGE)
        assertEquals(12 * 12 - 10 * 10, edge.count { it == SkyArt.DARK_EDGE })
        for (i in 0 until SkyArt.EDGE_SIZE) listOf(edge[i], edge[i * SkyArt.EDGE_SIZE], edge[(SkyArt.EDGE_SIZE - 1) * SkyArt.EDGE_SIZE + i]).forEach { assertEquals(0, it) }
    }

    @Test fun aDarkCharacterGetsALightEdgeOnlyOnADarkSky() {
        val black = square(0xFF101018.toInt())
        val green = square(0xFF6CB04A.toInt())
        assertEquals(SkyArt.LIGHT_EDGE, SkyArt.edgeColor(black, SkyArt.pixels(Sky.CLEAR_NIGHT)))
        assertEquals(SkyArt.LIGHT_EDGE, SkyArt.edgeColor(black, SkyArt.pixels(Sky.STORM)))
        assertEquals(SkyArt.DARK_EDGE, SkyArt.edgeColor(black, SkyArt.pixels(Sky.SUNNY)))
        Sky.entries.forEach { assertEquals(it.id, SkyArt.DARK_EDGE, SkyArt.edgeColor(green, SkyArt.pixels(it))) }
    }
}
