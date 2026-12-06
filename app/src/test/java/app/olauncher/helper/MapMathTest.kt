package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MapMathTest {

    @Test
    fun sizesRunFrom10MetresTo5KmFinerWhenSmall() {
        val sizes = MapMath.SIZES
        assertEquals(10, sizes.first())
        assertEquals(5_000, sizes.last())
        assertEquals(sizes.sorted(), sizes)
        assertEquals(sizes.size, sizes.toSet().size)
        // Every 10 m to 100 m, every 25 m to 500 m, every 50 m to 1 km, every 250 m after
        assertEquals(listOf(10, 20, 30, 40, 50, 60, 70, 80, 90, 100, 125, 150), sizes.take(12))
        assertTrue(475 in sizes && 500 in sizes && 550 in sizes && 1_000 in sizes && 1_250 in sizes && 4_750 in sizes)
        assertTrue(525 !in sizes && 1_100 !in sizes)
        sizes.zipWithNext().forEach { (a, b) -> assertTrue(b - a <= maxOf(10, a / 4)) }
    }

    @Test
    fun nearestSizeSnapsAndClamps() {
        assertEquals(0, MapMath.nearestSize(3.0))
        assertEquals(MapMath.SIZES.indexOf(300), MapMath.nearestSize(300.0))
        assertEquals(MapMath.SIZES.indexOf(300), MapMath.nearestSize(310.0))
        assertEquals(MapMath.SIZES.lastIndex, MapMath.nearestSize(20_000.0))
    }

    @Test
    fun diameterAndRadius() {
        assertEquals(300.0, MapMath.diameter(150.0), 0.0)
        assertEquals(5.0, MapMath.radius(10.0), 0.0)
        assertEquals(5.0, MapMath.radius(2.0), 0.0)
        assertEquals(2_500.0, MapMath.radius(9_000.0), 0.0)
        // The place limits match the wheel's ends
        assertEquals(PlaceMath.MIN_RANGE_M, MapMath.radius(MapMath.MIN_DIAMETER_M.toDouble()), 0.0)
        assertEquals(PlaceMath.MAX_RANGE_M, MapMath.radius(MapMath.MAX_DIAMETER_M.toDouble()), 0.0)
    }

    @Test
    fun sizeTextInMetresThenKilometres() {
        assertEquals(true to "10", MapMath.sizeText(10))
        assertEquals(true to "950", MapMath.sizeText(950))
        assertEquals(false to "1", MapMath.sizeText(1_000))
        assertEquals(false to "1.25", MapMath.sizeText(1_250))
        assertEquals(false to "1.5", MapMath.sizeText(1_500))
        assertEquals(false to "5", MapMath.sizeText(5_000))
    }

    private val home = DayMapMath.Bubble(1, -33.91, 151.155, 100.0)
    private val gym = DayMapMath.Bubble(2, -33.90, 151.16, 50.0)
    private val hobart = DayMapMath.Bubble(3, -42.88, 147.33, 200.0)

    @Test
    fun fitPointsTakeTheRouteAndThePlacesItTouchesOnly() {
        val route = listOf(-33.9101 to 151.1551, -33.9050 to 151.1580)
        val fit = MapMath.fitPoints(route, listOf(home, gym, hobart))
        assertEquals(route + MapMath.edges(home), fit)
        // Far-away places never widen it
        assertTrue(fit.none { it.first < -40 })
    }

    @Test
    fun fitPointsCountPlacesNearTheRoute() {
        val route = listOf(-33.9012 to 151.16)
        assertEquals(route, MapMath.fitPoints(route, listOf(gym)))
        assertEquals(route + MapMath.edges(gym), MapMath.fitPoints(route, listOf(gym), near = 100.0))
    }

    @Test
    fun fitPointsWithNothingShownTakeEveryPlace() {
        assertEquals(MapMath.edges(home) + MapMath.edges(hobart), MapMath.fitPoints(emptyList(), listOf(home, hobart)))
    }

    @Test
    fun edgesAreTheRadiusAwayFromTheCentre() {
        MapMath.edges(home).forEach { (lat, lon) -> assertEquals(100.0, PlaceMath.distance(home.lat, home.lon, lat, lon), 1.0) }
    }

    @Test
    fun routesInAPeriodNewestFirstSharingPoints() {
        val d = LocalDate.of(2026, 11, 30)
        val byDay = mapOf(
            d.minusDays(10) to listOf(1.0 to 1.0, 1.1 to 1.1),
            d.minusDays(2) to (0 until 100).map { it.toDouble() to 0.0 },
            d.minusDays(1) to emptyList(),
            d to (0 until 100).map { 0.0 to it.toDouble() },
            d.plusDays(1) to listOf(9.0 to 9.0),
        )
        val week = MapMath.routesIn(byDay, d.minusDays(6), d.plusDays(1), maxPoints = 20)
        assertEquals(listOf(d, d.minusDays(2)), week.map { it.first })
        week.forEach { (_, points) -> assertEquals(10, points.size) }
        assertEquals(0.0 to 0.0, week.first().second.first())
        assertEquals(0.0 to 99.0, week.first().second.last())
        val one = MapMath.routesIn(byDay, d.minusDays(10), d.minusDays(9), maxPoints = 20)
        assertEquals(listOf(d.minusDays(10) to listOf(1.0 to 1.0, 1.1 to 1.1)), one)
        assertEquals(emptyList<Any>(), MapMath.routesIn(byDay, d.minusDays(30), d.minusDays(20), 20))
    }
}
