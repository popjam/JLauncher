package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class RoutesBetweenTest {

    @Test fun aStretchOfTheFileReadsAsItDoesFromTheWholeOfIt() {
        val file = File.createTempFile("fixes", ".csv")
        try {
            val fixes = (1..3000).map { RouteMath.Fix(it * 700L, 10.0 + it / 1e4, 20.0, (it % 90).toFloat()) }
            file.writeText(fixes.joinToString("") { RouteMath.line(it) + "\n" })
            val all = fixes.map { RouteMath.parse(RouteMath.line(it))!! }
            listOf(0L to 1L, 0L to 900L, 700L to 1400L, 5_000L to 90_000L, 1_000_123L to 1_100_000L, 2_099_000L to 9_000_000L, 5_000_000L to 6_000_000L).forEach { (from, until) ->
                assertEquals(all.filter { it.time in from until until }, RouteMath.between(file, from, until))
            }
        } finally {
            file.delete()
        }
        assertEquals(emptyList<RouteMath.Fix>(), RouteMath.between(file, 0, 9))
    }
}
