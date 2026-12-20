package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Test

class HoldOrderTest {

    @Test fun nothingSavedKeepsTheDefaultOrder() {
        assertEquals(listOf("a", "b", "c"), HoldOrder.arrange(listOf("a", "b", "c"), emptyList()))
    }

    @Test fun savedKeysAreSortedInTheirOwnSlots() {
        assertEquals(listOf("c", "x", "a"), HoldOrder.arrange(listOf("a", "x", "c"), listOf("c", "b", "a")))
    }

    @Test fun keysOfOtherMenusAreIgnored() {
        assertEquals(listOf("b", "a"), HoldOrder.arrange(listOf("a", "b"), listOf("q", "b", "z", "a")))
    }

    @Test fun movingInOneMenuGivesThatMenuItsNewOrder() {
        val shown = listOf("c", "a", "b")
        val g = HoldOrder.moved(emptyList(), shown, "c")
        assertEquals(shown, HoldOrder.arrange(listOf("a", "b", "c"), g))
    }

    @Test fun movingKeepsOtherMenusKeysWhereTheyWere() {
        val before = listOf("shuffle", "a", "you", "b")
        val g = HoldOrder.moved(before, listOf("b", "a"), "b")
        assertEquals(listOf("b", "a"), HoldOrder.arrange(listOf("a", "b"), g))
        assertEquals(listOf("shuffle", "you"), g.filter { it == "shuffle" || it == "you" })
    }

    @Test fun aSharedActionMovesInEveryMenu() {
        val g = HoldOrder.moved(emptyList(), listOf("file", "photo", "image"), "file")
        assertEquals(listOf("machine", "file", "photo", "image"), HoldOrder.arrange(listOf("machine", "photo", "image", "file"), g))
    }

    @Test fun movingToTheEndAndToTheStart() {
        val defaults = listOf("a", "b", "c", "d")
        var g = HoldOrder.moved(emptyList(), listOf("b", "c", "d", "a"), "a")
        assertEquals(listOf("b", "c", "d", "a"), HoldOrder.arrange(defaults, g))
        g = HoldOrder.moved(g, listOf("d", "b", "c", "a"), "d")
        assertEquals(listOf("d", "b", "c", "a"), HoldOrder.arrange(defaults, g))
    }

    @Test fun newActionsSlotInBesideTheirNeighbours() {
        val g = HoldOrder.moved(listOf("b", "a"), listOf("b", "new", "a", "c"), "c")
        assertEquals(listOf("b", "new", "a", "c"), HoldOrder.arrange(listOf("a", "b", "new", "c"), g))
    }

    @Test fun savedTextRoundTrips() {
        assertEquals(listOf("a", "b"), HoldOrder.parse(HoldOrder.write(listOf("a", "b"))))
        assertEquals(emptyList<String>(), HoldOrder.parse(null))
        assertEquals(listOf("a", "b"), HoldOrder.parse("a, ,b,a"))
    }
}
