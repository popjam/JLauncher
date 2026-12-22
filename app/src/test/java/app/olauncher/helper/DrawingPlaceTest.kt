package app.olauncher.helper

import app.olauncher.helper.DrawingPlace.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawingPlaceTest {

    private val room = DrawingPlace.Room(min = 48, edge = 12, gap = 6)
    private val clock = Box(36, 84, 232, 200)
    private val date = Box(36, 240, 260, 270)
    private val firstApp = Box(36, 390, 180, 440)
    private val widgets = Box(330, 40, 465, 300)

    private fun home(
        widgets: Box? = this.widgets,
        keep: List<Box> = listOf(clock, date, firstApp),
        right: Boolean = true,
        beside: Boolean = true,
    ) = DrawingPlace.Home(480, 854, widgets, keep, right, beside, 170, 24)

    private fun clear(spot: DrawingPlace.Spot, home: DrawingPlace.Home) {
        home.keepClear.forEach { assertFalse("$spot over $it", it.overlaps(spot.box)) }
        home.widgets?.let { assertFalse("$spot over widgets", it.overlaps(spot.box)) }
    }

    @Test fun sitsBesideTheWidgetsAtTheTopOfTheUpperRow() {
        val h = home(keep = listOf(Box(36, 84, 180, 200), firstApp))
        val spot = DrawingPlace.default(h, 96, room)
        assertEquals(DrawingPlace.Spot(234, 40, 96), spot)
        clear(spot, h)
    }

    @Test fun shrinksWhenTheClockIsWide() {
        val h = home()
        val spot = DrawingPlace.default(h, 96, room)
        assertEquals(92, spot.size)
        assertEquals(330, spot.left + spot.size)
        assertEquals(40, spot.top)
        clear(spot, h)
    }

    @Test fun goesToTheOtherTopCornerWhenThereIsNoRoomBeside() {
        val h = home(keep = listOf(Box(120, 60, 300, 260), firstApp))
        assertEquals(DrawingPlace.Spot(12, 24, 96), DrawingPlace.default(h, 96, room))
    }

    @Test fun goesUnderTheWidgetsWhenTheCornerIsTaken() {
        val h = home()
        val spot = DrawingPlace.default(home(keep = listOf(Box(12, 60, 300, 260))), 96, room)
        assertEquals(DrawingPlace.Spot(369, 300, 96), spot)
        clear(spot, h)
    }

    @Test fun movedOrCentredWidgetsUseTheCorner() {
        val h = home(beside = false, keep = listOf(Box(140, 150, 340, 260)))
        assertEquals(DrawingPlace.Spot(12, 24, 96), DrawingPlace.default(h, 96, room))
    }

    @Test fun mirrorsWhenTheWidgetsAreOnTheLeft() {
        val left = Box(15, 40, 150, 300)
        val h = home(widgets = left, right = false, keep = listOf(Box(248, 84, 444, 200)))
        assertEquals(DrawingPlace.Spot(150, 40, 92), DrawingPlace.default(h, 96, room))
    }

    @Test fun takesTheWidgetsCornerWithNoWidgets() {
        val h = home(widgets = null, keep = listOf(Box(36, 120, 232, 230)))
        assertEquals(DrawingPlace.Spot(372, 122, 96), DrawingPlace.default(h, 96, room))
    }

    @Test fun neverCoversTheFirstAppWhenTheClockIsAtTheBottom() {
        val app = Box(36, 130, 460, 190)
        val h = home(widgets = Box(330, 100, 465, 300), keep = listOf(app))
        val spot = DrawingPlace.default(h, 96, room)
        assertTrue(spot.size >= 48)
        assertFalse(app.overlaps(spot.box))
    }

    @Test fun movedPlacesStayOnScreen() {
        assertEquals(DrawingPlace.Spot(384, 758, 96), DrawingPlace.moved(1f, 1f, 480, 854, 96))
        assertEquals(DrawingPlace.Spot(0, 0, 96), DrawingPlace.moved(-1f, 0f, 480, 854, 96))
        assertEquals(DrawingPlace.Spot(240, 427, 96), DrawingPlace.moved(0.5f, 0.5f, 480, 854, 96))
    }

    @Test fun sizes() {
        assertEquals(listOf(32, 44, 64, 80, 64), listOf("small", "medium", "large", "xlarge", "?").map(DrawingPlace::sizeDp))
    }
}
