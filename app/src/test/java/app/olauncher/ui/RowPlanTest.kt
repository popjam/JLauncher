package app.olauncher.ui

import app.olauncher.helper.Arrangement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RowPlanTest {

    @Test fun onlyTheRowsThatDifferAreDrawnAgain() =
        assertEquals(setOf("a", "c"), RowPlan.stay(mapOf("a" to 1, "b" to 2, "c" to 3), listOf("a" to 1, "b" to 9, "new" to 5, "c" to 3)))

    @Test fun aRowThatCannotBeComparedIsDrawnAgain() = assertEquals(setOf("b"), RowPlan.stay(mapOf("a" to null, "b" to 2), listOf("a" to null, "b" to 2)))

    @Test fun twoRowsOfOneNameCannotBeTold() = assertNull(RowPlan.stay(mapOf("a" to 1), listOf("a" to 1, "a" to 1)))

    @Test fun aDayHasTheSameRowsWhicheverSourceFinishesFirst() {
        fun piece(at: Long?, name: String) = DayList.Piece(listOf(DayList.Timed(at, DataRow(name, name))), listOf(DataRow("$name total", name)))
        val pieces = listOf(piece(null, "note"), piece(9, "place"), piece(3, "purchase"), piece(9, "music"), null, piece(5, "walk"))
        assertEquals(listOf("purchase", "walk", "place", "music", "note"), DayList.timeline(pieces).map { it.row.key })
        assertEquals(listOf("note total", "place total", "purchase total", "music total", "walk total"), DayList.totals(pieces).map { it.key })
    }

    @Test fun overviewHasEveryRowInItsPlaceWhateverIsReadAlready() {
        val cards = Arrangement.STATS_HOME_CARDS
        (0 until (1 shl cards.size)).forEach { some ->
            val read = cards.filterIndexed { i, _ -> some shr i and 1 == 1 }.associateWith { DataRow(it, it, value = "read") }
            assertEquals(cards, OverviewRows.inPlace(read) { DataRow(it, it) }.map { it.key })
        }
    }
}
