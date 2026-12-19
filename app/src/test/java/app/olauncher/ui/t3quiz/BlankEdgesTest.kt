package app.olauncher.ui.t3quiz

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlankEdgesTest {

    private val mark = MockupRenderer.SENTINEL
    private val dark = 0xFF101010.toInt()
    private val red = 0xFFE53935.toInt()

    private fun page(w: Int, h: Int, draw: (x: Int, y: Int) -> Int?): IntArray =
        IntArray(w * h) { i -> draw(i % w, i / w) ?: mark }

    @Test
    fun aNarrowDrawingLosesTheEmptyPageBesideIt() {
        val px = page(100, 80) { x, _ -> if (x < 60) dark else null }
        assertArrayEquals(intArrayOf(0, 0, 60, 80), BlankEdges.content(px, 100, 80, mark))
    }

    @Test
    fun theDrawingsOwnBackgroundAndEmptySpaceStay() {
        val px = page(100, 100) { x, y -> if (x in 10..89 && y in 10..89) (if (y == 20 && x in 30..40) red else dark) else null }
        assertArrayEquals(intArrayOf(10, 10, 90, 90), BlankEdges.content(px, 100, 100, mark))
    }

    @Test
    fun aPageFilledByTheDrawingIsKeptWhole() {
        val px = page(50, 50) { _, _ -> dark }
        assertArrayEquals(intArrayOf(0, 0, 50, 50), BlankEdges.content(px, 50, 50, mark))
        assertFalse(BlankEdges.has(px, mark))
    }

    @Test
    fun anEmptyPageHasNoDrawing() {
        assertNull(BlankEdges.content(page(40, 40) { _, _ -> null }, 40, 40, mark))
    }

    @Test
    fun emptySpaceBelowAShortBodyGoes() {
        val px = page(60, 100) { _, y -> if (y < 70) dark else null }
        assertTrue(BlankEdges.has(px, mark))
        assertArrayEquals(intArrayOf(0, 0, 60, 70), BlankEdges.content(px, 60, 100, mark))
    }
}
