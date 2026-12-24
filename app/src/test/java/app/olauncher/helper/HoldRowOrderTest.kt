package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class HoldRowOrderTest {

    @Test fun startsInHomesOrderWithDeleteLast() {
        assertEquals(
            listOf("lock", "rename", "hide", "info", "uninstall"),
            HoldRowOrder.starting(listOf("uninstall", "rename", "hide", "lock", "info")),
        )
    }

    @Test fun ownButtonsKeepTheirOrderBetweenSharedAndSelect() {
        assertEquals(
            listOf("edit", "notice", "later-notice", "select", "delete"),
            HoldRowOrder.starting(listOf("delete", "notice", "select", "later-notice", "edit")),
        )
    }

    @Test fun savedOrderWinsOverTheStart() {
        assertEquals(listOf("info", "lock", "rename"), HoldRowOrder.arranged(listOf("lock", "rename", "info"), listOf("info", "lock", "rename")))
    }

    @Test fun buttonsMissingFromTheSavedOrderStayInTheirStartingSlot() {
        assertEquals(listOf("hide", "snooze", "select"), HoldRowOrder.arranged(listOf("select", "snooze", "hide"), listOf("hide", "select")))
    }

    @Test fun draggingSavesTheShownOrder() {
        val saved = HoldRowOrder.moved(emptyList(), listOf("info", "lock", "rename"), "info")
        assertEquals(listOf("info", "lock", "rename"), HoldRowOrder.arranged(listOf("lock", "rename", "info"), saved))
    }

    @Test fun aMoveInARowWithFewerButtonsKeepsTheOthers() {
        val saved = HoldRowOrder.moved(listOf("lock", "replace", "rename", "remove", "info", "uninstall"), listOf("rename", "lock", "info", "uninstall"), "rename")
        assertEquals(listOf("rename", "lock", "replace", "remove", "info", "uninstall"), HoldRowOrder.arranged(listOf("lock", "replace", "rename", "remove", "info", "uninstall"), saved))
    }

    @Test fun slotFollowsTheFinger() {
        assertEquals(0, HoldRowOrder.slot(-30f, 0f, 60f, 4))
        assertEquals(2, HoldRowOrder.slot(100f, 0f, 60f, 4))
        assertEquals(3, HoldRowOrder.slot(900f, 0f, 60f, 4))
    }

    @Test fun placedPutsTheItemAtItsSlot() {
        assertEquals(listOf("b", "c", "a"), HoldRowOrder.placed(listOf("a", "b", "c"), "a", 2))
        assertEquals(listOf("c", "a", "b"), HoldRowOrder.placed(listOf("a", "b", "c"), "c", 0))
    }

    @Test
    fun `lists start with Open, then Lock, and end with Delete`() {
        val ids = listOf("delete", "rename", "lock", "open", "select")
        val order = HoldRowOrder.starting(ids, lists = true)
        assertEquals(listOf("open", "lock"), order.take(2))
        assertEquals("delete", order.last())
        assertEquals("lock", HoldRowOrder.starting(ids - "open", lists = true).first())
    }

    @Test
    fun `a dragged order wins over the starting one`() {
        assertEquals(listOf("lock", "open", "delete"), HoldRowOrder.arranged(listOf("open", "lock", "delete"), listOf("lock", "open", "delete"), lists = true))
    }
}
