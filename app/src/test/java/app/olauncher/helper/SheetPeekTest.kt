package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class SheetPeekTest {

    private val rows = (0 until 9).map { 16 + it * 67 to 16 + (it + 1) * 67 }

    @Test fun aListThatFitsIsLeftAlone() = assertEquals(700, SheetPeek.height(rows, 700, 750))

    @Test fun oneThatNearlyFitsIsShownWhole() = assertEquals(619, SheetPeek.height(rows, 600, 650))

    @Test fun aLongerOneEndsInTheMiddleOfARow() = assertEquals(16 + 4 * 67 + 33, SheetPeek.height(rows, 290, 360))

    @Test fun withoutRoomToGrowTheLastRowIsCutInstead() = assertEquals(16 + 3 * 67 + 33, SheetPeek.height(rows, 290, 300))

    @Test fun nothingToCutKeepsTheHeight() {
        assertEquals(100, SheetPeek.height(emptyList(), 100, 200))
        assertEquals(20, SheetPeek.height(rows, 20, 30))
    }
}
