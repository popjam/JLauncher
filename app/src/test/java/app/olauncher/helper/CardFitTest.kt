package app.olauncher.helper

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class CardFitTest {

    @Test
    fun holdsTheTallestState() {
        assertEquals(300, CardFit.held(listOf(200, 300, 250)))
        assertEquals(0, CardFit.held(emptyList()))
    }

    @Test
    fun neverShrinksWhatIsHeld() {
        // Stepped back to a taller period once: toggling to a shorter one keeps that height
        assertEquals(320, CardFit.held(listOf(200, 300), held = 320))
        assertEquals(340, CardFit.held(listOf(340), held = 320))
    }

    @Test
    fun spreadsRoomEvenlyNotAllAtTheBottom() {
        // One part: centred
        assertArrayEquals(intArrayOf(50), CardFit.spread(100, 1))
        // Three parts: the same gap above, between and below
        assertArrayEquals(intArrayOf(30, 60, 90), CardFit.spread(120, 3))
    }

    @Test
    fun spreadWithNothingToSpread() {
        assertArrayEquals(intArrayOf(0, 0), CardFit.spread(0, 2))
        assertArrayEquals(intArrayOf(), CardFit.spread(40, 0))
    }

    @Test
    fun placeholderRowsFillTheRoomOfTheLongestList() {
        // Five rows of 28 held, three shown: two blank rows
        assertEquals(2, CardFit.placeholderRows(140f, 28f, 3))
        // A rounding hair short still counts the row
        assertEquals(2, CardFit.placeholderRows(139.6f, 28f, 3))
        assertEquals(0, CardFit.placeholderRows(84f, 28f, 3))
        assertEquals(0, CardFit.placeholderRows(0f, 28f, 3))
    }

    @Test
    fun chartsStretchButNotIntoTowers() {
        assertEquals(150f, CardFit.stretched(120f, 150f), 0.01f)
        assertEquals(240f, CardFit.stretched(120f, 400f), 0.01f)
        assertEquals(120f, CardFit.stretched(120f, 100f), 0.01f)
    }
}
