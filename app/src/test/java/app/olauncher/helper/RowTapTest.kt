package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RowTapTest {

    private fun tap(selecting: Boolean = false, selectable: Boolean = true, locked: Boolean = false, does: Boolean = true, menu: Boolean = false,
                    refuses: () -> Boolean = { true }) = RowTap.of(selecting, selectable, locked, does, menu, refuses)

    @Test
    fun aLockedRowRefusesWhateverItWouldDo() {
        assertEquals(RowTap.NOTHING, tap(locked = true))
        assertEquals(RowTap.NOTHING, tap(locked = true, does = false, menu = true))
    }

    @Test
    fun aLockedRowStillOpensForRequests() = assertEquals(RowTap.RUN, tap(locked = true) { false })

    @Test
    fun anOpenRowIsNeverAskedToRefuse() {
        var asked = false
        assertEquals(RowTap.RUN, tap { asked = true; true })
        assertFalse(asked)
        assertEquals(RowTap.MENU, tap(does = false, menu = true))
        assertEquals(RowTap.NOTHING, tap(does = false))
    }

    @Test
    fun selectingTicksOnlyWhatCanBeTicked() {
        assertEquals(RowTap.SELECT, tap(selecting = true))
        assertEquals(RowTap.NOTHING, tap(selecting = true, locked = true))
        assertEquals(RowTap.NOTHING, tap(selecting = true, selectable = false))
    }
}
