package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class RoutesTest {

    private val zone = ZoneId.of("Australia/Sydney")
    private fun at(day: Int, hour: Int, minute: Int = 0) =
        LocalDate.of(2026, 12, day).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    private fun fix(time: Long, lat: Double = -33.9, lon: Double = 151.15, accuracy: Float = 20f) = RouteMath.Fix(time, lat, lon, accuracy)

    @Test fun linesRoundTrip() {
        val f = fix(at(1, 9), -33.911312, 151.155234, 18f)
        val line = RouteMath.line(f)
        assertEquals("${at(1, 9)},-33.911312,151.155234,18", line)
        assertEquals(f, RouteMath.parse(line))
        assertNull(RouteMath.parse("garbage"))
        assertNull(RouteMath.parse("1,2,3"))
        assertNull(RouteMath.parse("x,1,2,3"))
    }

    @Test fun keepsOnlyNewFreshRealFixes() {
        val now = at(2, 12)
        assertTrue(RouteMath.worthKeeping(fix(now - 60_000), now - 60_000, last = now - 600_000, now = now))
        // The same fix handed on again
        assertFalse(RouteMath.worthKeeping(fix(now - 60_000), now - 60_000, last = now - 60_000, now = now))
        // An old last-known fix
        assertFalse(RouteMath.worthKeeping(fix(now - 40 * 60_000), now - 40 * 60_000, last = 0, now = now))
        // No location at all
        assertFalse(RouteMath.worthKeeping(fix(now, 0.0, 0.0), now, last = 0, now = now))
    }

    @Test fun trimsTo400Days() {
        val now = at(2, 12)
        val old = fix(now - 401 * 86_400_000L)
        val recent = fix(now - 399 * 86_400_000L)
        assertEquals(listOf(recent), RouteMath.keep(listOf(old, recent), now))
    }

    @Test fun groupsByLocalDayInTimeOrder() {
        val a = fix(at(1, 23, 50))
        val b = fix(at(2, 0, 10))
        val c = fix(at(1, 8))
        val days = RouteMath.byDay(listOf(a, b, c), zone)
        assertEquals(listOf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2)), days.keys.toList())
        assertEquals(listOf(c, a), days[LocalDate.of(2026, 12, 1)])
        assertEquals(listOf(b), days[LocalDate.of(2026, 12, 2)])
    }

    @Test fun routeGoesDotToDotLeavingOutRoughFixesAndRepeats() {
        val route = RouteMath.route(listOf(
            fix(at(1, 10), -33.90, 151.10),
            fix(at(1, 9), -33.80, 151.00),
            fix(at(1, 11), -33.90, 151.10),
            fix(at(1, 12), -34.50, 151.50, accuracy = 2000f),
            fix(at(1, 13), -33.95, 151.20),
        ))
        assertEquals(listOf(-33.80 to 151.00, -33.90 to 151.10, -33.95 to 151.20), route)
    }

    @Test fun thinsEvenlyKeepingEnds() {
        val points = (0 until 100).map { it.toDouble() to 0.0 }
        val thin = RouteMath.thin(points, 5)
        assertEquals(5, thin.size)
        assertEquals(points.first(), thin.first())
        assertEquals(points.last(), thin.last())
        assertEquals(points, RouteMath.thin(points, 200))
    }

    @Test fun olderDaysFade() {
        assertEquals(255, RouteMath.fade(0, 10))
        assertEquals(50, RouteMath.fade(9, 10))
        assertTrue(RouteMath.fade(3, 10) > RouteMath.fade(4, 10))
        assertEquals(255, RouteMath.fade(0, 1))
    }

    @Test fun aDayKeepsItsColour() {
        val colors = listOf(1, 2, 3)
        val day = LocalDate.of(2026, 12, 1)
        assertEquals(RouteMath.colorOf(day, colors), RouteMath.colorOf(day, colors))
        assertTrue(RouteMath.colorOf(day, colors) != RouteMath.colorOf(day.plusDays(1), colors))
    }

    @Test fun longestStreaks() {
        val start = LocalDate.of(2026, 11, 1)
        val dates = (0 until 10).map { start.plusDays(it.toLong()) }
        // in in out out out ? in in in out
        val stayed = listOf(true, true, false, false, false, null, true, true, true, false)
        val of = { d: LocalDate -> stayed[(d.toEpochDay() - start.toEpochDay()).toInt()] }
        assertEquals(3, StayIn.longestRun(dates, true, of))
        assertEquals(3, StayIn.longestRun(dates, false, of))
        assertEquals(0, StayIn.longestRun(emptyList(), true, of))
        // An unknown day ends a streak
        val gap = listOf(true, true, null, true, true, true, false, false, false, false)
        assertEquals(3, StayIn.longestRun(dates, true) { d -> gap[(d.toEpochDay() - start.toEpochDay()).toInt()] })
    }
}
