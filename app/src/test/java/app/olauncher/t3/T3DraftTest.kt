package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3DraftTest {

    private val words = T3LineWords(quiz = "Quiz", size = { it.label }, added = { "$it added" })
    private fun file(id: String) = T3Added(id, T3Added.Kind.FILE, "$id.txt", "/x/$id.txt", "text/plain", 10)
    private fun skill(name: String) = T3Added("s-$name", T3Added.Kind.SKILL, name)

    // --- The amber line ---

    @Test fun lineIsNullWithNothingChosen() {
        assertNull(T3DraftRules.line(T3Draft(text = "hello"), null, null, words))
    }

    @Test fun lineShowsOnlyTheCountWhenNothingElse() {
        val d = T3Draft(added = listOf(file("a"), skill("quiz-me")))
        assertEquals("2 added", T3DraftRules.line(d, null, null, words))
    }

    @Test fun lineShowsEveryNonDefaultChoiceInOrder() {
        val d = T3Draft(quizFirst = true, size = T3Size.LARGE, added = listOf(file("a"), file("b")))
        assertEquals("Quiz · Mac · Opus · Large · 2 added", T3DraftRules.line(d, "Mac", "Claude Opus 5.5", words))
    }

    @Test fun agentNamesAreShortened() {
        assertEquals("Opus", T3DraftRules.agentName("Claude Opus 5.5"))
        assertEquals("Neon", T3DraftRules.agentName("Gemini 4 Neon"))
        assertEquals("Astra", T3DraftRules.agentName("ChatGPT Astra 6.3"))
        assertEquals("gpt-5", T3DraftRules.agentName("gpt-5"))
        assertEquals("Sonnet", T3DraftRules.agentName("Sonnet 5.5"))
    }

    // --- Draft handling ---

    @Test fun draftRoundTripsThroughJson() {
        val d = T3Draft("Fix it", listOf(file("a"), skill("goosepipe-update")), "env-mac", T3Model("claudeAgent", "claude-opus-5-5", "Claude Opus 5.5"),
            T3Size.LONG_RUNNING, quizFirst = true)
        assertEquals(d, T3Draft.of(d.json()))
    }

    @Test fun emptyDraftIsEmptyAndCantSend() {
        assertTrue(T3Draft().isEmpty)
        assertFalse(T3Draft().canSend)
        assertTrue(T3Draft(added = listOf(file("a"))).canSend)
        assertFalse(T3Draft(size = T3Size.LARGE).isEmpty)
    }

    @Test fun aSkillIsAddedOnce() {
        val d = T3Draft().plus(skill("quiz-me")).plus(T3Added("other", T3Added.Kind.SKILL, "quiz-me"))
        assertEquals(listOf("quiz-me"), d.skills)
    }

    @Test fun skillsKeepTheOrderAdded() {
        val d = T3Draft().plus(skill("b")).plus(file("f")).plus(skill("a"))
        assertEquals(listOf("b", "a"), d.skills)
        assertEquals(1, d.files.size)
    }

    @Test fun aSentDraftComingBackGoesBeforeWhatWasTypedSince() {
        val sent = T3Draft("First", listOf(file("a")), quizFirst = true)
        val now = T3Draft("Second", listOf(file("b")))
        val back = sent.merged(now)
        assertEquals("First\n\nSecond", back.text)
        assertEquals(listOf("a", "b"), back.added.map { it.id })
        assertTrue(back.quizFirst)
        assertEquals(sent, sent.merged(T3Draft()))
        assertEquals(now, T3Draft().merged(now))
    }

    @Test fun sharedTextGoesAfterTheText() {
        assertEquals("note", T3Draft().withText(" note ").text)
        assertEquals("a\n\nb", T3Draft("a").withText("b").text)
    }

    @Test fun limitsRefuseTheEleventhFileAndOversizedOnes() {
        val ten = T3Draft(added = (1..10).map { file("$it") } + skill("x"))
        assertEquals(T3AddRefusal.TOO_MANY, T3DraftRules.refusal(ten, 1, image = false))
        val nine = T3Draft(added = (1..9).map { file("$it") })
        assertNull(T3DraftRules.refusal(nine, T3Draft.MAX_FILE_BYTES, image = false))
        assertEquals(T3AddRefusal.TOO_LARGE, T3DraftRules.refusal(nine, T3Draft.MAX_FILE_BYTES + 1, image = false))
        assertEquals(T3AddRefusal.TOO_LARGE, T3DraftRules.refusal(nine, T3Draft.MAX_IMAGE_BYTES + 1, image = true))
    }

    @Test fun skillsTheNewMachineLacksAreFound() {
        val d = T3Draft(added = listOf(skill("a"), skill("b")))
        assertEquals(listOf("b"), T3DraftRules.skillsMissing(d, T3SkillList(listOf(T3Skill("a")), offline = false)))
        assertEquals(emptyList<String>(), T3DraftRules.skillsMissing(d, T3SkillList(emptyList(), offline = true)))
    }

    // --- Ordering ---

    @Test fun handSetOrderComesFirstThenTheRestAsSent() {
        val items = listOf("a", "b", "c", "d")
        assertEquals(listOf("c", "a", "b", "d"), T3DraftRules.ordered(items, listOf("c", "zz", "a")) { it })
    }

    @Test fun reorderingKeepsKeysNotShown() {
        assertEquals(listOf("b", "a", "old"), T3DraftRules.reordered(listOf("a", "old", "b"), listOf("b", "a")))
    }

    @Test fun projectsFollowTheSharedOrderByIconThenTitle() {
        val pc = T3Project("p1", "JLauncher", "jlauncher")
        val t3 = T3Project("p2", "T3 Mod", "t3")
        val plain = T3Project("p3", "Notes")
        val ordered = T3ProjectOrder.apply(listOf(pc, t3, plain), listOf("notes", "t3"))
        assertEquals(listOf("p3", "p2", "p1"), ordered.map { it.id })
    }

    // --- The queue ---

    private fun out(id: String, at: Long, state: T3OutState = T3OutState.WAITING, machine: String = "Mac") =
        T3Outgoing(id, reply = false, draftKey = "p1", title = "JLauncher", draft = T3Draft("Do the thing\nmore"), environmentId = "env-mac",
            machine = machine, projectId = "p9", projectTitle = "JLauncher", state = state, at = at)

    @Test fun firstSendQueuesOnlyWhenTheMachineIsOffline() {
        assertEquals(T3SendOutcome.SENT, T3Queue.outcome(null, queued = false))
        assertEquals(T3SendOutcome.WAIT, T3Queue.outcome(503, queued = false))
        assertEquals(T3SendOutcome.REFUSED, T3Queue.outcome(0, queued = false))
        assertEquals(T3SendOutcome.REFUSED, T3Queue.outcome(409, queued = false))
        assertEquals(T3SendOutcome.REFUSED, T3Queue.outcome(404, queued = false))
    }

    @Test fun aQueuedSendWaitsThroughOutagesAndStopsOnARefusal() {
        assertEquals(T3SendOutcome.WAIT, T3Queue.outcome(503, queued = true))
        assertEquals(T3SendOutcome.WAIT, T3Queue.outcome(0, queued = true))
        assertEquals(T3SendOutcome.WAIT, T3Queue.outcome(502, queued = true))
        assertEquals(T3SendOutcome.WAIT, T3Queue.outcome(401, queued = true))
        assertEquals(T3SendOutcome.REFUSED, T3Queue.outcome(403, queued = true))
        assertEquals(T3SendOutcome.REFUSED, T3Queue.outcome(400, queued = true))
        assertEquals(T3SendOutcome.REFUSED, T3Queue.outcome(413, queued = true))
        assertEquals(T3SendOutcome.SENT, T3Queue.outcome(null, queued = true))
    }

    @Test fun rowsAreNewestFirstAndDueOldestFirst() {
        val list = listOf(out("a", 1), out("b", 3), out("c", 2, T3OutState.NOT_SENT), out("d", 4, T3OutState.SENDING))
        assertEquals(listOf("d", "b", "c", "a"), T3Queue.rows(list).map { it.id })
        assertEquals(listOf("a", "b"), T3Queue.due(list, inFlight = setOf("d")).map { it.id })
        // One left "sending" when the app stopped is sent again
        assertEquals(listOf("a", "b", "d"), T3Queue.due(list, inFlight = emptySet()).map { it.id })
    }

    @Test fun hintsSayWhatEachWaitsFor() {
        val w = T3QueueWords({ "Waiting for $it" }, "Waiting", "Not sent")
        assertEquals("Waiting for Mac", T3Queue.hint(out("a", 1), w))
        assertEquals("Waiting", T3Queue.hint(out("a", 1, machine = ""), w))
        assertEquals("Not sent", T3Queue.hint(out("a", 1, T3OutState.NOT_SENT), w))
        assertEquals("Do the thing", T3Queue.name(out("a", 1)))
    }

    @Test fun switchingMachineResetsTheAgentAndRetries() {
        val o = out("a", 1, T3OutState.NOT_SENT).copy(draft = T3Draft("x", model = T3Model("i", "m")), error = "nope")
        val s = T3Queue.switched(o, "env-pc", "Jomes", "p1")
        assertEquals("env-pc", s.environmentId)
        assertEquals("p1", s.projectId)
        assertNull(s.draft.model)
        assertEquals(T3OutState.WAITING, s.state)
        assertNull(s.error)
    }

    @Test fun queueRoundTripsThroughJson() {
        val list = listOf(out("a", 1), out("b", 2, T3OutState.NOT_SENT).copy(error = "Bad"),
            T3Outgoing("r", reply = true, draftKey = "reply:t-1", title = "Vouchers", draft = T3Draft("ok"), environmentId = null, threadId = "t-1", itemKey = "k", at = 5))
        assertEquals(list, T3Outgoing.list(T3Outgoing.listJson(list)))
    }

    // --- Summary sections ---

    @Test fun sectionsSplitAtHeadingsButNotInCode() {
        val md = "Intro line\n\n## What changed\n- a\n- b\n```\n# not a heading\n```\n### **Next**\nDo it"
        val s = T3Sections.split(md)
        assertEquals(listOf(null, "What changed", "Next"), s.map { it.first })
        assertEquals("Intro line\n", s[0].second + "\n")
        assertTrue(s[1].second.contains("# not a heading"))
        assertEquals("Do it", s[2].second)
    }

    @Test fun sectionsWithoutAnIntroStartAtTheFirstHeading() {
        assertEquals(listOf<String?>("A"), T3Sections.split("# A\ntext").map { it.first })
    }
}
