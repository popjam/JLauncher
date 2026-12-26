package app.olauncher.helper

import app.olauncher.helper.UpdateSections.Group
import app.olauncher.helper.UpdateSections.Part
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateSectionsTest {

    private val updates = GoosepipeUpdates.parse("""
        {"updates": [
          {"name": "Old", "percent": 100, "waiting": "Nothing any more"},
          {"name": "Run", "percent": 10},
          {"name": "Thread", "percent": 20, "wait": {"id": "w", "kind": "thread", "short": "Waiting for a thread"}},
          {"name": "Ask", "percent": 30, "waiting": "Open the Mac", "wait": {"id": "x", "short": "Waiting"}},
          {"name": "Queue", "percent": 40, "build": {"leaseId": "a", "place": 2}},
          {"name": "Building", "percent": 50, "build": {"leaseId": "b", "place": 0}}
        ]}
    """.trimIndent())

    @Test
    fun eachUpdateIsUnderOneHeadingWithTheOnesThatNeedYouFirst() {
        val shown = UpdateSections.grouped(updates).map { (g, list) -> g to list.map { it.name } }
        assertEquals(listOf(
            Group.NEEDS_YOU to listOf("Ask"),
            Group.WORKING to listOf("Run", "Building"),
            Group.WAITING to listOf("Thread", "Queue"),
            Group.DONE to listOf("Old"),
        ), shown)
        assertEquals(listOf("Ask", "Run", "Building", "Thread", "Queue", "Old"), UpdateSections.ordered(updates).map { it.name })
    }

    @Test
    fun emptyHeadingsAreLeftOut() {
        assertEquals(listOf(Group.WORKING), UpdateSections.grouped(updates.filter { it.name == "Run" }).map { it.first })
    }

    private fun update(earlier: Int, vararg states: String) = GoosepipeUpdates.parse(
        """{"updates": [{"name": "U", "percent": 50, "earlier": $earlier, "steps": [${
            states.mapIndexed { i, s -> """{"id": "$i", "title": "$i", "state": "$s"}""" }.joinToString()}]}]}""").single()

    private fun titles(s: UpdateSections.Steps) = s.parts.map { (p, steps) -> p to steps.map { it.title } }

    @Test
    fun stepsAreGroupedByStateAndDoneOnesAreNewestFirst() {
        val s = UpdateSections.steps(update(1, "done", "done", "done", "built", "working", "failed", "open", "open"), all = false)
        assertEquals(listOf(Part.FAILED to listOf("5"), Part.WORKING to listOf("4"), Part.TO_CHECK to listOf("3"),
            Part.NEXT to listOf("6", "7"), Part.DONE to listOf("2", "1")), titles(s))
        assertEquals(1, s.folded)
    }

    @Test
    fun onlyDoneStepsAreFoldedAndTheirHeadingStays() {
        val s = UpdateSections.steps(update(2, "done", "failed", "working"), all = false)
        assertEquals(listOf(Part.FAILED to listOf("1"), Part.WORKING to listOf("2"), Part.DONE to emptyList<String>()), titles(s))
        assertEquals(1, s.folded)
        val open = UpdateSections.steps(update(2, "done", "failed", "working"), all = true)
        assertEquals(0, open.folded)
        assertEquals(listOf("0"), open.parts.last().second.map { it.title })
    }

    @Test
    fun aWaitDoesNotRepeatItsHeading() {
        assertEquals("For a thread", UpdateSections.underWaiting("Waiting for a thread", "Waiting"))
        assertEquals("To build · 2", UpdateSections.underWaiting("Waiting to build · 2", "Waiting"))
        assertEquals("Usage, 4:00 pm", UpdateSections.underWaiting("Usage, 4:00 pm", "Waiting"))
        assertNull(UpdateSections.underWaiting("Waiting", "Waiting"))
    }
}
