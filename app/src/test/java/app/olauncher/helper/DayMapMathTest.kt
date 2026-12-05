package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DayMapMathTest {

    private val zone = ZoneId.of("Australia/Sydney")
    private val day = LocalDate.of(2026, 11, 30)

    private fun at(hour: Int, minute: Int = 0, date: LocalDate = day) =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun routeKeepsOnlyThatDaysFixesInOrder() {
        val fixes = listOf(
            RouteMath.Fix(at(23, 50, day.minusDays(1)), -33.0, 151.0, 10f),
            RouteMath.Fix(at(9), -33.1, 151.1, 10f),
            RouteMath.Fix(at(8), -33.2, 151.2, 10f),
            RouteMath.Fix(at(0, 1, day.plusDays(1)), -33.3, 151.3, 10f),
        )
        assertEquals(listOf(-33.2 to 151.2, -33.1 to 151.1), DayMapMath.route(fixes, day, zone))
    }

    @Test
    fun routeLeavesOutRoughFixesAndThins() {
        val fixes = (0 until 100).map { RouteMath.Fix(at(0) + it * 60_000L, -33.0 - it / 1000.0, 151.0, 20f) } +
            RouteMath.Fix(at(12), -40.0, 140.0, 900f)
        val route = DayMapMath.route(fixes, day, zone, max = 10)
        assertEquals(10, route.size)
        assertEquals(-33.0 to 151.0, route.first())
        assertEquals(-33.099 to 151.0, route.last())
    }

    @Test
    fun routeOfADayWithNothingIsEmpty() {
        assertEquals(emptyList<Pair<Double, Double>>(), DayMapMath.route(emptyList(), day, zone))
    }

    private val home = DayMapMath.Bubble(1, -33.9113, 151.1552, 150.0)
    private val cafe = DayMapMath.Bubble(2, -33.9118, 151.1556, 40.0)
    private val gym = DayMapMath.Bubble(3, -33.95, 151.20, 100.0)

    @Test
    fun holdingWhereBubblesOverlapPicksTheSmallest() {
        assertEquals(2, DayMapMath.bubbleAt(listOf(home, cafe, gym), -33.9118, 151.1556)?.id)
    }

    @Test
    fun holdingInsideOnlyTheBigOnePicksIt() {
        // About 110 m north of the cafe, still inside home's 150 m
        assertEquals(1, DayMapMath.bubbleAt(listOf(home, cafe, gym), -33.9108, 151.1552)?.id)
    }

    @Test
    fun holdingOutsideEveryBubblePicksNone() {
        assertNull(DayMapMath.bubbleAt(listOf(home, cafe, gym), -33.80, 151.0))
        assertNull(DayMapMath.bubbleAt(emptyList(), -33.9113, 151.1552))
    }
}
