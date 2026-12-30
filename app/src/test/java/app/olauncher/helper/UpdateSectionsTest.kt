package app.olauncher.helper

import app.olauncher.helper.GoosepipeUpdates.Section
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
          {"name": "Building", "percent": 50, "build": {"leaseId": "b", "place": 0}, "paused": true},
          {"name": "Stopped", "percent": 60, "paused": true},
          {"name": "Cut off", "percent": 70, "activity": [{"machine": "Mac", "offline": true}]},
          {"name": "Asks", "percent": 80, "paused": true, "waiting": "Sign in"},
          {"name": "Waits", "percent": 90, "paused": true, "wait": {"id": "y", "kind": "thread", "short": "Waiting"}},
          {"name": "Over", "percent": 100, "paused": true}
        ]}
    """.trimIndent())

    @Test
    fun anOlderServersUpdatesAreUnderOneHeadingEachWithYoursFirstInWaiting() {
        val shown = UpdateSections.grouped(updates).map { (g, list) -> g to list.map { it.name } }
        assertEquals(listOf(
            Section.WORKING to listOf("Run", "Building", "Cut off"),
            Section.WAITING to listOf("Ask", "Asks", "Thread", "Queue", "Waits"),
            Section.PAUSED to listOf("Stopped"),
            Section.DONE to listOf("Old", "Over"),
        ), shown)
        assertEquals(listOf("Run", "Building", "Cut off", "Ask", "Asks", "Thread", "Queue", "Waits", "Stopped", "Old", "Over"), UpdateSections.ordered(updates).map { it.name })
    }

    @Test
    fun theServersSectionWinsAndSaysWhatItWaitsFor() {
        val list = GoosepipeUpdates.parse("""{"updates": [
            {"name": "Tama", "percent": 40, "section": "working", "wait": {"id": "w", "kind": "thread", "short": "Waiting for a thread"}},
            {"name": "Build", "percent": 40, "section": "waiting", "waitingFor": "Test phone, 2nd in line"},
            {"name": "Mine", "percent": 40, "section": "waiting", "waitingFor": "Your answer", "forYou": true,
             "picture": {"turnId": "picture", "mockup": true, "media": [{"source": "a.png", "kind": "image", "name": "a.png"}]}}]}""")
        assertEquals(listOf(Section.WORKING to listOf("Tama"), Section.WAITING to listOf("Mine", "Build")),
            UpdateSections.grouped(list).map { (s, l) -> s to l.map { it.name } })
        assertEquals("Test phone, 2nd in line", list[1].waitingFor)
        assertEquals(true, list[2].picture?.mockup)
        assertEquals("a.png", list[2].picture?.shown?.media?.single()?.source)
    }

    @Test
    fun planningHasItsOwnHeadingAlsoWhileItWaitsButNotOncePaused() {
        val list = GoosepipeUpdates.parse("""{"updates": [
            {"id": "a", "name": "Asks", "percent": 0, "section": "waiting", "planning": true, "forYou": true, "waitingFor": "Your answer", "rank": 1},
            {"id": "b", "name": "Plans", "percent": 0, "section": "working", "planning": true, "rank": 3},
            {"id": "c", "name": "Builds", "percent": 40, "section": "working", "rank": 2},
            {"id": "d", "name": "Waits", "percent": 40, "section": "waiting", "rank": 4},
            {"id": "e", "name": "Stopped", "percent": 0, "section": "paused", "paused": true, "planning": true}]}""")
        assertEquals(listOf(Section.WORKING to listOf("Builds"), Section.PLANNING to listOf("Asks", "Plans"), Section.WAITING to listOf("Waits"), Section.PAUSED to listOf("Stopped")),
            UpdateSections.grouped(list).map { (s, l) -> s to l.map { it.name } })
        assertEquals(Section.WAITING, UpdateSections.section(list.first()))
    }

    @Test
    fun aPausedUpdateShowsNoStepAsWorking() {
        val u = GoosepipeUpdates.parse("""{"updates": [{"name": "U", "percent": 50, "paused": true, "steps": [
            {"id": "a", "title": "a", "state": "working"}, {"id": "b", "title": "b", "state": "open"}]}]}""").single()
        assertEquals(listOf(Part.NEXT to listOf("a", "b")), titles(UpdateSections.steps(u, all = false)))
    }

    @Test
    fun emptyHeadingsAreLeftOut() {
        assertEquals(listOf(Section.WORKING), UpdateSections.grouped(updates.filter { it.name == "Run" }).map { it.first })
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

    private val ranked = """
        {"controls": true, "urgent": true, "later": {"minutes": 90, "tonight": "21:30", "tomorrow": "08:00"}, "updates": [
          {"id": "e/c", "name": "C", "percent": 45, "section": "working", "rank": 3},
          {"id": "e/a", "name": "A", "percent": 64, "section": "working", "rank": 1, "queueText": "Using the test phone", "urgentAt": "2026-12-30T01:00:00Z"},
          {"id": "e/d", "name": "D", "percent": 20, "section": "waiting", "rank": 4},
          {"id": "e/b", "name": "B", "percent": 80, "section": "waiting", "rank": 2, "queueText": "Test phone, next in line"},
          {"id": "e/p", "name": "P", "percent": 30, "section": "paused", "paused": true, "resumeAt": "2026-12-30T09:00:00Z", "behindUrgent": true}
        ]}
    """.trimIndent()

    @Test
    fun oneOrderRunsAcrossWorkingAndWaiting() {
        val list = GoosepipeUpdates.parse(ranked)
        assertEquals(listOf(Section.WORKING to listOf("A" to 1, "C" to 3), Section.WAITING to listOf("B" to 2, "D" to 4), Section.PAUSED to listOf("P" to null)),
            UpdateSections.grouped(list).map { (s, l) -> s to l.map { it.name to it.rank } })
        assertEquals(listOf("e/a", "e/b", "e/c", "e/d"), UpdateSections.order(list))
        val a = list.first { it.name == "A" }
        assertEquals("Using the test phone" to true, a.queueText to a.urgent)
        val p = list.first { it.name == "P" }
        assertEquals("2026-12-30T09:00:00Z" to true, p.resumeAt to p.behindUrgent)
    }

    @Test
    fun aDraggedUpdateLandsRightByTheRowItWasDroppedAt() {
        val order = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf("c", "a", "b", "d", "e"), UpdateSections.moved(order, listOf("c", "a"), "c"))
        assertEquals(listOf("b", "c", "a", "d", "e"), UpdateSections.moved(order, listOf("c", "a"), "a"))
        assertEquals(listOf("a", "e", "b", "c", "d"), UpdateSections.moved(order, listOf("e", "b", "d"), "e"))
        assertEquals(listOf("a", "c", "d", "b", "e"), UpdateSections.moved(order, listOf("d", "b", "e"), "b"))
        assertEquals(order, UpdateSections.moved(order, listOf("a", "c"), "c"))
        assertEquals(order, UpdateSections.moved(order, listOf("x"), "x"))
        assertEquals(order, UpdateSections.moved(order, listOf("a", "b", "x"), "b"))
    }

    @Test
    fun aNewOrderShowsBeforeTheServerHasIt() {
        val list = GoosepipeUpdates.parse(ranked, listOf("e/c", "e/a", "e/b", "e/d"))
        assertEquals(listOf("A", "C", "B", "D"), UpdateSections.order(list).map { id -> list.first { it.id == id }.name })
        assertEquals(listOf(1, 2, 3, 4), GoosepipeUpdates.parse(ranked, listOf("e/d", "gone", "e/c")).mapNotNull { it.rank }.sorted())
        assertNull(list.first { it.name == "P" }.rank)
    }

    private val threads = """{"updates": [
          {"id": "e/a", "threadId": "a", "environmentId": "e", "name": "A", "section": "working", "rank": 1, "urgentAt": "2026-12-30T01:00:00Z"},
          {"id": "e/b", "threadId": "b", "environmentId": "e", "name": "B", "section": "working", "rank": 2},
          {"id": "e/c", "threadId": "c", "environmentId": "e", "name": "C", "section": "working", "rank": 3}]}"""

    private fun marked(vararg marks: Pair<String, Boolean>) = GoosepipeUpdates.parse(threads, urgent = marks.associate { (id, on) -> GoosepipeUpdates.markKey(id, "e") to on })

    @Test
    fun anUrgentMarkShowsBeforeTheServerHasIt() {
        val list = marked("c" to true)
        assertEquals(listOf("C"), list.filter { it.urgent }.map { it.name })
        assertEquals(listOf("e/c", "e/a", "e/b"), UpdateSections.order(list))
    }

    @Test
    fun clearingUrgentShowsBeforeTheServerHasIt() {
        val list = marked("a" to false)
        assertEquals(emptyList<String>(), list.filter { it.urgent }.map { it.name })
        assertEquals(listOf("e/a", "e/b", "e/c"), UpdateSections.order(list))
    }

    @Test
    fun anOlderServerHasNoButtons() {
        assertNull(GoosepipeUpdates.controls("""{"updates": []}"""))
        val c = GoosepipeUpdates.controls(ranked)!!
        assertEquals(listOf(true, 90, java.time.LocalTime.of(21, 30), java.time.LocalTime.of(8, 0)), listOf(c.urgent, c.laterMinutes, c.tonight, c.tomorrow))
    }

    @Test
    fun tonightGoesOnceItHasPassed() {
        val c = GoosepipeUpdates.controls(ranked)!!
        val day = java.time.LocalDate.of(2026, 12, 30)
        assertEquals(listOf(UpdateLater.Choice.SOON to day.atTime(15, 30).atZone(zone), UpdateLater.Choice.TONIGHT to day.atTime(21, 30).atZone(zone), UpdateLater.Choice.TOMORROW to day.plusDays(1).atTime(8, 0).atZone(zone)),
            UpdateLater.choices(day.atTime(14, 0).atZone(zone), c))
        assertEquals(listOf(UpdateLater.Choice.SOON, UpdateLater.Choice.TOMORROW), UpdateLater.choices(day.atTime(21, 30).atZone(zone), c).map { it.first })
    }

    private val zone = java.time.ZoneId.of("Australia/Sydney")

    @Test
    fun aRepeatedHourMeansTheOneStillToCome() {
        val second = java.time.Instant.parse("2027-04-03T16:30:00Z").atZone(zone)
        val at = UpdateLater.at(second, second.toLocalDate().atTime(2, 45))
        assertEquals(java.time.Instant.parse("2027-04-03T16:45:00Z"), at.toInstant())
    }

    @Test
    fun lateInTheEveningTheFirstPickIsTomorrow() {
        val now = java.time.LocalDate.of(2026, 12, 30).atTime(23, 20).atZone(zone)
        assertEquals(java.time.LocalDate.of(2026, 12, 31).atTime(0, 0), UpdateLater.firstPick(now))
    }
}
