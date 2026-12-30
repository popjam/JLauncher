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

    @Test
    fun `an app has the same order on Home and in the app list`() {
        val home = HoldRowOrder.starting(listOf("lock", "replace", "rename", "remove", "icon", "info", "uninstall"), lists = true)
        val list = HoldRowOrder.starting(listOf("uninstall", "rename", "hide", "lock", "icon", "info"), lists = true)
        assertEquals(listOf("lock", "rename", "icon", "info", "replace", "remove", "uninstall"), home)
        assertEquals(listOf("lock", "rename", "icon", "info", "hide", "uninstall"), list)
        assertEquals(home.filter { it in list }, list.filter { it in home })
    }

    @Test
    fun `the old order stays while the lists are off`() {
        assertEquals(listOf("lock", "replace", "rename", "remove", "icon", "info", "uninstall"),
            HoldRowOrder.starting(listOf("uninstall", "info", "icon", "remove", "rename", "replace", "lock")))
    }

    @Test
    fun `with lists on what takes something away goes last`() {
        val ids = listOf("remove", "to-inbox", "copy", "select", "delete", "lock", "open")
        assertEquals(listOf("open", "lock", "to-inbox", "copy", "select", "remove", "delete"), HoldRowOrder.starting(ids, lists = true))
        assertEquals(listOf("lock", "open", "remove", "to-inbox", "copy", "select", "delete"), HoldRowOrder.starting(ids))
    }

    @Test
    fun `an update's own buttons come before the lock`() {
        val ids = listOf("open", "lock", "pause-update", "later", "urgent", "stop-update", "rename", "icon")
        assertEquals(listOf("open", "pause-update", "later", "urgent", "stop-update", "lock", "rename", "icon"), HoldRowOrder.starting(ids, lists = true))
    }
}
