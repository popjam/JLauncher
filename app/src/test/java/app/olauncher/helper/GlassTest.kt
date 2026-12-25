package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

class GlassTest {

    private fun over(base: DoubleArray, color: Int, alpha: Double) = DoubleArray(3) {
        val shade = (color shr (16 - 8 * it)) and 255
        base[it] + (shade - base[it]) * alpha
    }

    private fun shown(u: Double, v: Double): DoubleArray {
        if (hypot(u, v) > 1) return DoubleArray(3)
        val back = Glass.back(u.toFloat(), v.toFloat())
        return over(over(DoubleArray(3) { 31.0 }, back, (back ushr 24) / 255.0), 0xFFFFFF, Glass.front(u.toFloat(), v.toFloat()).toDouble())
    }

    @Test fun theGlassIsTheMockUps() {
        val rows = File("src/test/resources/glass/mockup.txt").readLines().filter { it.isNotBlank() }.map { it.split(" ") }
        assertEquals(36, rows.size)
        rows.forEachIndexed { y, row ->
            assertEquals(36, row.size)
            row.forEachIndexed { x, hex ->
                val sum = DoubleArray(3)
                for (j in 0 until 4) for (i in 0 until 4) {
                    shown((x + (i + 0.5) / 4 - 18) / 17.5, (y + (j + 0.5) / 4 - 18) / 17.5).forEachIndexed { c, value -> sum[c] += value / 16 }
                }
                val want = hex.toInt(16)
                sum.forEachIndexed { c, value -> assertTrue("$x $y $c", abs(value - ((want shr (16 - 8 * c)) and 255)) <= 3) }
            }
        }
    }

    @Test fun theMiddleOfTheFaceStaysClear() {
        for (y in -20..20) for (x in -20..20) {
            val u = x / 28f
            val v = y / 28f
            if (hypot(u, v) < 0.74f) assertEquals(0f, Glass.front(u, v), 0f)
        }
    }

    @Test fun theFrontPictureIsCenteredAndEmptyInTheMiddle() {
        val size = 202
        val pixels = Glass.frontPixels(size, 100f)
        assertEquals(size * size, pixels.size)
        assertEquals(0, pixels[size / 2 * size + size / 2] ushr 24)
        assertTrue(pixels.any { it ushr 24 > 150 })
    }

    @Test fun theBackPictureCoversTheWholeCircle() {
        assertTrue(Glass.backCell(100f) * Glass.BACK_SIZE >= 200f)
        assertEquals(Glass.BACK_SIZE * Glass.BACK_SIZE, Glass.backPixels().size)
    }
}
