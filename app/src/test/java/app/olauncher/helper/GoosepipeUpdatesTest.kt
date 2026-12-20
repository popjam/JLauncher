package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoosepipeUpdatesTest {

    private val file = """
        {"updates": [
          {"name": "A", "done": 3, "built": 2, "total": 10, "percent": 41, "phase": "build", "step": "Wiring", "updated": "2026-12-08T03:28:07Z", "machine": "Mac + PC",
           "summary": "Adds a separate text size for the T3 pages.",
           "lanes": [{"name": "Main", "step": "Coordinating", "state": "working", "at": "2026-12-08T03:03:26Z", "machine": "Mac"},
                     {"name": "Device", "step": null, "state": "stuck", "at": null}, {"step": "no name"}]},
          {"name": "B", "done": 4, "total": 4, "phase": null, "step": null, "waiting": null},
          {"name": "C", "done": 4, "total": 5, "percent": 53, "waiting": "Open the Mac so it can install the update."}
        ]}
    """.trimIndent()

    @Test
    fun readsTasksBuiltAndLanes() {
        val (a, b, c) = GoosepipeUpdates.parse(file)
        assertEquals(41, a.percent)
        assertEquals(2, a.built)
        assertEquals(listOf("Main", "Device"), a.lanes.map { it.name })
        assertEquals("working", a.lanes[0].state)
        assertNull(a.lanes[1].step)
        assertTrue(b.finished)
        assertEquals(0, b.built)
        assertTrue(b.lanes.isEmpty())
        assertEquals("Adds a separate text size for the T3 pages.", a.summary)
        assertNull(b.summary)
        assertNull(a.waiting)
        assertNull(b.waiting)
        assertEquals("Open the Mac so it can install the update.", c.waiting)
        assertEquals("Mac + PC", a.machine)
        assertNull(b.machine)
        assertEquals("Mac", a.lanes[0].machine)
        assertNull(a.lanes[1].machine)
    }

    @Test
    fun splitsProjectFromName() {
        assertEquals("JLauncher" to "Old mail", GoosepipeUpdates.split("JLauncher · Old mail"))
        assertEquals("T3 Mod" to "Plain · summaries", GoosepipeUpdates.split("T3 Mod · Plain · summaries"))
        assertNull(GoosepipeUpdates.split("December"))
        assertNull(GoosepipeUpdates.split(" · Old mail"))
        assertNull(GoosepipeUpdates.split("JLauncher · "))
    }
}
