package app.olauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RowSameTest {

    private fun timeline(value: String, stamp: Any? = "x") = listOf(DataRow("timeline", "", part = RowPart.Timeline(listOf(
        RowPart.Moment("9 am", DataRow("a", "Walk", value = value, onTap = {}, stamp = stamp))))))

    @Test fun theSameRowsReadAgainAreTheSame() = assertEquals(RowSame.look(timeline("10m")), RowSame.look(timeline("10m")))

    @Test fun anotherValueOrStampIsAChange() {
        assertNotEquals(RowSame.look(timeline("10m")), RowSame.look(timeline("11m")))
        assertNotEquals(RowSame.look(timeline("10m", "x")), RowSame.look(timeline("10m", "y")))
    }

    @Test fun aRowWhoseTapMayHoldOldDataIsNeverTheSame() = assertNull(RowSame.look(timeline("10m", null)))

    @Test fun aPartDrawnByItsOwnCodeIsNeverTheSame() =
        assertNull(RowSame.look(listOf(DataRow("faces", "", part = RowPart.Custom { error("not drawn") }))))
}
