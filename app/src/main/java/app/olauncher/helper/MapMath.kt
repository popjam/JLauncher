package app.olauncher.helper

import java.math.BigDecimal
import java.time.LocalDate

/**
 * The maps' pure rules: a place's bubble size (its diameter, picked on a wheel), what a full-screen map
 * fits to, and which routes a period shows.
 */
object MapMath {

    // --- Bubble size: a place's diameter, 10 m to 5 km ---

    const val MIN_DIAMETER_M = 10
    const val MAX_DIAMETER_M = 5_000

    /**
     * Every diameter the wheel offers, in metres: every 10 m to 100 m, every 25 m to 500 m, every 50 m to
     * 1 km, then every 250 m to 5 km (finer where small)
     */
    val SIZES: List<Int> = (10..100 step 10) + (125..500 step 25) + (550..1_000 step 50) + (1_250..5_000 step 250)

    /** The wheel's stop nearest [diameter] metres (the smaller of two as near) */
    fun nearestSize(diameter: Double): Int = SIZES.indices.minByOrNull { kotlin.math.abs(SIZES[it] - diameter) } ?: 0

    /** A place's bubble size (diameter) from its range (radius), both in metres */
    fun diameter(radius: Double): Double = radius * 2

    /** A place's range (radius) from a bubble size (diameter), kept within 10 m to 5 km across */
    fun radius(diameter: Double): Double = diameter.coerceIn(MIN_DIAMETER_M.toDouble(), MAX_DIAMETER_M.toDouble()) / 2

    /**
     * [metres] as the wheel shows it: whole metres under 1 km (`metres` = true), else kilometres without
     * trailing zeros ("1", "1.25", "2.5")
     */
    fun sizeText(metres: Int): Pair<Boolean, String> =
        if (metres < 1_000) true to metres.toString()
        else false to BigDecimal(metres).divide(BigDecimal(1_000)).stripTrailingZeros().toPlainString()

    // --- Fitting a full-screen map to what it's about ---

    /**
     * What a full-screen map fits to: the [points] it's about (a route, pins) and the edges of each of
     * [bubbles] they pass through or near ([near] metres beyond its edge); the other places are drawn but
     * don't widen the view. With no points, every bubble.
     */
    fun fitPoints(points: List<Pair<Double, Double>>, bubbles: List<DayMapMath.Bubble>, near: Double = 0.0): List<Pair<Double, Double>> {
        if (points.isEmpty()) return bubbles.flatMap { edges(it) }
        val touched = bubbles.filter { b -> points.any { (lat, lon) -> PlaceMath.distance(b.lat, b.lon, lat, lon) <= b.metres + near } }
        return points + touched.flatMap { edges(it) }
    }

    /** The bubble's west, east, north and south edges */
    fun edges(b: DayMapMath.Bubble): List<Pair<Double, Double>> {
        val dLat = b.metres / 111_320.0
        val dLon = b.metres / (111_320.0 * kotlin.math.cos(Math.toRadians(b.lat)).coerceAtLeast(0.01))
        return listOf(b.lat to b.lon - dLon, b.lat to b.lon + dLon, b.lat + dLat to b.lon, b.lat - dLat to b.lon)
    }

    // --- Routes over a period ---

    /**
     * The routes of the days from [start] to [end] (the day after the last) out of [byDay], newest first,
     * sharing [maxPoints] between them (each thinned to its share, at least 2)
     */
    fun routesIn(byDay: Map<LocalDate, List<Pair<Double, Double>>>, start: LocalDate, end: LocalDate, maxPoints: Int): List<Pair<LocalDate, List<Pair<Double, Double>>>> {
        val days = byDay.filter { (date, points) -> date >= start && date < end && points.isNotEmpty() }.entries.sortedByDescending { it.key }
        val each = maxOf(2, maxPoints / maxOf(1, days.size))
        return days.map { (date, points) -> date to RouteMath.thin(points, each) }
    }
}
