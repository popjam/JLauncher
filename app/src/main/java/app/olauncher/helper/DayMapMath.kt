package app.olauncher.helper

import java.time.LocalDate
import java.time.ZoneId

/** The day page's "Where you went" map: which fixes are a day's route, and which place a held point is in */
object DayMapMath {

    /** Most route points drawn on a day's map (and passed to the full map) */
    const val MAX_POINTS = 2_000

    /** A place's range bubble: its id, centre and radius in metres */
    data class Bubble(val id: Int, val lat: Double, val lon: Double, val metres: Double)

    /** [date]'s route in [zone]: its fixes dot to dot ([RouteMath.route]), at most [max] points */
    fun route(fixes: List<RouteMath.Fix>, date: LocalDate, zone: ZoneId, max: Int = MAX_POINTS): List<Pair<Double, Double>> {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return RouteMath.thin(RouteMath.route(fixes.filter { it.time in start until end }), max)
    }

    /**
     * The bubble [lat], [lon] is inside; where several overlap, the smallest. Each counts as at least [touch]
     * metres across from its centre, so one drawn tiny can still be held; of the same size, the one whose
     * centre is nearest. Null when it's in none
     */
    fun bubbleAt(bubbles: List<Bubble>, lat: Double, lon: Double, touch: Double = 0.0): Bubble? =
        bubbles.map { it to PlaceMath.distance(it.lat, it.lon, lat, lon) }
            .filter { (b, d) -> d <= maxOf(b.metres, touch) }
            .minWithOrNull(compareBy<Pair<Bubble, Double>> { it.first.metres }.thenBy { it.second })?.first
}
