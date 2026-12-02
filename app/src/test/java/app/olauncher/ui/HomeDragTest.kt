package app.olauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeDragTest {

    // Beside the clock: two widgets centred at 700 and 900; under it: one at 900
    private val rows = listOf(
        HomeDrag.Row(top = 200f, bottom = 320f, left = 600f, right = 1000f, centres = listOf(700f, 900f)),
        HomeDrag.Row(top = 330f, bottom = 450f, left = 800f, right = 1000f, centres = listOf(900f)),
    )

    @Test
    fun landsBetweenTheWidgetsItsOver() {
        assertEquals(0 to 0, HomeDrag.target(rows, 650f, 260f, 100f))
        assertEquals(0 to 1, HomeDrag.target(rows, 800f, 260f, 100f))
        assertEquals(0 to 2, HomeDrag.target(rows, 950f, 260f, 100f))
    }

    @Test
    fun picksTheNearerRow() {
        assertEquals(1 to 0, HomeDrag.target(rows, 850f, 400f, 100f))
        assertEquals(1 to 1, HomeDrag.target(rows, 950f, 440f, 100f))
        // Below the under row, still within reach
        assertEquals(1 to 1, HomeDrag.target(rows, 950f, 520f, 100f))
    }

    @Test
    fun besideARowStillLandsAtItsEnd() {
        // Left of the under row, level with it
        assertEquals(1 to 0, HomeDrag.target(rows, 760f, 400f, 100f))
    }

    @Test
    fun farAwayLandsNowhere() {
        assertNull(HomeDrag.target(rows, 300f, 1200f, 100f))
        assertNull(HomeDrag.target(rows, 100f, 260f, 100f))
    }

    @Test
    fun anEmptyRowTakesItAlone() {
        val withEmpty = listOf(rows[0], HomeDrag.Row(330f, 450f, 880f, 1000f, emptyList()))
        assertEquals(1 to 0, HomeDrag.target(withEmpty, 940f, 400f, 100f))
    }

    @Test
    fun edgesOfTheScreen() {
        assertEquals(-1, HomeDrag.edgeSide(10f, 1080f, 100f))
        assertEquals(-1, HomeDrag.edgeSide(100f, 1080f, 100f))
        assertEquals(0, HomeDrag.edgeSide(540f, 1080f, 100f))
        assertEquals(1, HomeDrag.edgeSide(1075f, 1080f, 100f))
        assertEquals(0, HomeDrag.edgeSide(5f, 0f, 100f))
    }

    @Test
    fun pagesWrap() {
        assertEquals(1, HomeDrag.pageAfter(0, 1, 3))
        assertEquals(0, HomeDrag.pageAfter(2, 1, 3))
        assertEquals(2, HomeDrag.pageAfter(0, -1, 3))
        assertEquals(0, HomeDrag.pageAfter(0, 1, 1))
    }

    @Test
    fun firstEmptySlotTakesTheApp() {
        val filled = setOf(1, 2, 4)
        assertEquals(3, HomeDrag.freeSlot({ it in filled }, 4))
        assertNull(HomeDrag.freeSlot({ it in filled }, 2))
        assertEquals(5, HomeDrag.freeSlot({ it <= 4 }, 6))
    }

    @Test
    fun dropOrderKeepsWhereItWasLetGo() {
        // Page shows slots 1, 2, 4; the new app fills 3 and is let go at the top
        assertEquals(listOf(3, 1, 2, 4), HomeDrag.orderAfterDrop(listOf(3, 1, 2, 4)))
        // Let go where the free slot already is: nothing to reorder
        assertNull(HomeDrag.orderAfterDrop(listOf(1, 2, 3, 4)))
    }
}
