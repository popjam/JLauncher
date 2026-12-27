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

    private val stepped = """
        {"updates": [
          {"name": "Big", "done": 3, "total": 6, "percent": 40, "before": 62, "earlier": 2, "tracked": true, "mystery": 1,
           "steps": [{"id": "plan", "title": "Plan", "state": "done", "at": "2026-12-08T03:00:00Z", "size": "small"},
                     {"id": "a", "title": "Server", "state": "done"}, {"id": "b", "title": "Install", "state": "failed", "note": "No space."},
                     {"id": "c", "title": "Fix alert", "state": "working", "added": true}, {"id": "d", "title": "Check", "state": "done", "added": true},
                     {"id": "e", "title": "Release", "state": "somethingNew"}, {"id": "f"}, 7],
           "activity": [{"environmentId": "env-mac", "machine": "Mac", "at": "2026-12-08T03:00:00Z", "working": true, "offline": false},
                        {"environmentId": "env-pc", "machine": "PC", "offline": true}, {"at": null}]},
          {"name": "Small", "done": 0, "total": 1, "percent": 0, "tracked": false, "steps": [{"id": "s", "title": "Work", "state": "open"}]},
          {"name": "Odd", "done": 1, "total": 2, "steps": "none", "activity": {}, "earlier": 9, "before": null}
        ]}
    """.trimIndent()

    @Test
    fun readsStepsAndActivity() {
        val (big, small, odd) = GoosepipeUpdates.parse(stepped)
        assertTrue(big.timeline)
        assertEquals(listOf("plan", "a", "b", "c", "d", "e"), big.steps.map { it.id })
        assertEquals(GoosepipeUpdates.StepState.FAILED, big.steps[2].state)
        assertEquals("No space.", big.steps[2].note)
        assertEquals(GoosepipeUpdates.StepState.OPEN, big.steps[5].state)
        assertEquals(listOf("Fix alert"), big.addedOpen.map { it.title })
        assertEquals(2, big.earlier)
        assertEquals(62, big.before)
        assertEquals(listOf("Mac", "PC"), big.activity.map { it.machine })
        assertTrue(big.activity[0].working)
        assertTrue(big.activity[1].offline)
        assertNull(big.activity[1].at)
        assertTrue(!small.timeline)
        assertTrue(!odd.timeline)
        assertTrue(odd.activity.isEmpty())
        assertEquals(0, odd.earlier)
        assertNull(odd.before)
    }

    @Test
    fun oldShapeHasNoTimeline() {
        val a = GoosepipeUpdates.parse(file).first()
        assertTrue(a.tracked)
        assertTrue(!a.timeline)
        assertNull(a.before)
    }

    @Test
    fun splitsProjectFromName() {
        assertEquals("JLauncher" to "Old mail", GoosepipeUpdates.split("JLauncher · Old mail"))
        assertEquals("T3 Mod" to "Plain · summaries", GoosepipeUpdates.split("T3 Mod · Plain · summaries"))
        assertNull(GoosepipeUpdates.split("December"))
        assertNull(GoosepipeUpdates.split(" · Old mail"))
        assertNull(GoosepipeUpdates.split("JLauncher · "))
    }

    @Test
    fun readsPictures() {
        val (with, without) = GoosepipeUpdates.parse("""{"updates": [
          {"name": "A", "done": 1, "total": 1, "finished": true, "pictures": {"turnId": "run-1", "media": [{"source": "a.png", "kind": "image"}, {"source": "a.pdf", "kind": "file"}]}},
          {"name": "B", "done": 1, "total": 1, "finished": true}
        ]}""")
        assertEquals("run-1", with.pictures!!.turnId)
        assertEquals(listOf("a.png"), with.pictures!!.media.map { it.source })
        assertNull(without.pictures)
    }
}
