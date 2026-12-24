package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3PhoneReviewTest {

    private fun held(state: T3OutState, key: String = "k1", payload: String? = "/p.json", assistant: Boolean = false) =
        T3Outgoing("o1", reply = false, draftKey = "held:o1", title = "JLauncher · Icons", draft = T3Draft(), environmentId = "pc", threadId = "t1",
            itemKey = key, state = state, payload = payload, assistant = assistant)

    @Test fun aFailedHeldAnswerIsAlwaysShown() {
        assertTrue(T3HeldRules.shown(held(T3OutState.NOT_SENT), setOf("k1")))
        assertTrue(T3HeldRules.shown(held(T3OutState.WAITING), emptySet()))
        assertFalse(T3HeldRules.shown(held(T3OutState.WAITING), setOf("k1")))
        assertFalse(T3HeldRules.shown(held(T3OutState.SENDING), emptySet()))
    }

    @Test fun onlyRefusalsEndAHeldAnswer() {
        assertFalse(T3HeldRules.refused(T3Failure(0, "no network")))
        assertFalse(T3HeldRules.refused(T3Failure(503, "PC is restarting.", "restarting")))
        assertFalse(T3HeldRules.refused(T3Failure(503, "PC is offline.")))
        assertTrue(T3HeldRules.refused(T3Failure(409, "answered", "answered")))
    }

    @Test fun clearKeepsWhatStillWaits() {
        assertFalse(T3Queue.clearedWithInbox(held(T3OutState.WAITING)))
        assertTrue(T3Queue.clearedWithInbox(held(T3OutState.NOT_SENT)))
        assertFalse(T3Queue.clearedWithInbox(held(T3OutState.WAITING, payload = null, assistant = true)))
    }

    @Test fun heldAnswersKeepTheirThreadsName() = assertEquals("JLauncher · Icons", T3Queue.name(held(T3OutState.WAITING)))

    @Test fun anApprovalFromANotificationCanBeHeldWithoutTheInbox() {
        val item = T3HeldRules.item("t1", "r1", "pc/r1", "pc", "PC", "JLauncher · Icons", null)
        assertEquals("pc/r1", item.key)
        assertEquals("JLauncher", item.projectTitle)
        assertEquals("Icons", item.threadTitle)
        assertEquals(T3Kind.APPROVAL, item.kind)
        assertEquals("t1/r1", T3HeldRules.item("t1", "r1", null, null, null, "Icons", null).key)
    }

    @Test fun aRestartNoticeHoldsItsMachineAndTheServer() {
        val notices = listOf(T3Notice("mac", "Mac", 10_000))
        assertTrue(T3RestartRules.holds(notices, "pc", 5_000, "mac"))
        assertFalse(T3RestartRules.holds(notices, "pc", 5_000, "pc"))
        assertFalse(T3RestartRules.holds(notices, "pc", 10_001, "mac"))
        assertTrue(T3RestartRules.holds(listOf(T3Notice("pc", "PC", 10_000)), "pc", 5_000, "mac"))
    }

    @Test fun theAssistantsMachineComingBackEndsItsHold() {
        fun state(availability: String, until: String = "") =
            T3Assistant.machineState(T3Assistant.parse("""{"enabled":true,"environmentId":"mac","machine":"Mac","availability":"$availability"$until,"chat":[]}""")!!)!!
        val held = T3RestartRules.fromStates(emptyList(), listOf(state("restarting", ""","restartingUntil":"2026-12-22T10:05:00Z"""")))
        assertEquals(listOf(T3Notice("mac", "Mac", 1_797_933_900_000L)), held)
        assertEquals(held, T3RestartRules.fromStates(held, listOf(state("offline"))))
        assertEquals(emptyList<T3Notice>(), T3RestartRules.fromStates(held, listOf(state("online"))))
    }

    @Test fun aRefusalWithoutATimeHoldsForAMinute() {
        val now = 1_000_000L
        assertEquals(now + T3RestartRules.UNKNOWN_MS, T3RestartRules.untilOf(null, now))
        assertEquals(now + T3RestartRules.SOONEST_MS, T3RestartRules.untilOf("1970-01-01T00:00:01Z", now))
        assertEquals(1_766_397_900_000L, T3RestartRules.untilOf("2025-12-22T10:05:00Z", now))
    }

    @Test fun aRefusalKeepsItsReasonAndTime() {
        val f = T3Failure.of(503, """{"error":"PC is restarting.","reason":"restarting","until":"2026-12-22T10:05:00Z"}""")
        assertTrue(f.restarting)
        assertEquals("2026-12-22T10:05:00Z", f.until)
        val offline = T3Failure.of(503, """{"error":"PC is offline."}""")
        assertFalse(offline.restarting)
        assertNull(offline.until)
        assertEquals("PC is offline.", offline.message)
    }

    @Test fun aLateResolvedLeavesANewerNotification() {
        val shown = T3ShownRef("pc/r2", "r2", null)
        assertFalse(T3NotifyRules.sameItem(shown, T3ShownRef("pc/r1", "r1", null)))
        assertTrue(T3NotifyRules.sameItem(shown, T3ShownRef("pc/r2", null, null)))
        assertTrue(T3NotifyRules.sameItem(shown, T3ShownRef(null, null, null)))
        assertTrue(T3NotifyRules.sameItem(null, T3ShownRef("pc/r1", "r1", null)))
        assertFalse(T3NotifyRules.sameItem(T3ShownRef("pc/t1", null, "turn2"), T3ShownRef(null, null, "turn1")))
    }

    @Test fun theFaceIconShowsItsFeatures() {
        val filled = AssistantFace.of(listOf("#FFCC00", "#000000"), listOf(
            "..aaaaaaaa..", ".aaaaaaaaaa.", "aaaaaaaaaaaa", "aaabbaabbaaa", "aaabbaabbaaa", "aaaaaaaaaaaa",
            "aaaaaaaaaaaa", "aabaaaaaabaa", "aaabbbbbbaaa", "aaaaaaaaaaaa", ".aaaaaaaaaa.", "..aaaaaaaa.."))!!
        val icon = filled.mono()
        assertEquals("...XX..XX...", icon[3])
        assertEquals("............", icon[0])
        val one = AssistantFace.of(listOf("#FFFFFF"), List(12) { "aaaaaaaaaaaa" })!!
        assertEquals(AssistantFace.DEFAULT.mono(), one.mono())
        val dots = AssistantFace.of(listOf("#FFFFFF", "#000000"), List(12) { if (it == 4) "aaabaaaabaaa" else "aaaaaaaaaaaa" })!!
        assertEquals(AssistantFace.DEFAULT.mono(), dots.mono())
        assertTrue(AssistantFace.DEFAULT.mono().any { 'X' in it })
    }

    @Test fun aRestartThatRanOutIsNotShown() {
        val chat = T3Assistant.parse("""{"enabled":true,"availability":"restarting","restartingUntil":"2026-12-22T10:05:00Z","chat":[]}""")!!
        val until = chat.restartingUntil!!
        assertEquals("restarting", T3Assistant.availabilityNow(chat, until - 1))
        assertEquals("online", T3Assistant.availabilityNow(chat, until))
        assertNotNull(T3Assistant.parse(T3Assistant.json(chat))!!.restartingUntil)
    }

    @Test fun aWaitCardShowsTheLongWordsUnderTheShortOnes() {
        val w = T3Waits.parseWait(org.json.JSONObject("""{"id":"w","kind":"other","text":"the Mac to wake up and finish its build","short":"Waiting for the Mac"}"""))!!
        val title = T3Waits.cardTitle(w, "Waiting for")
        assertEquals("Waiting for the Mac", title)
        assertEquals("The Mac to wake up and finish its build", T3Waits.detail(w, title))
        val plain = w.copy(short = "", text = "the Mac")
        assertNull(T3Waits.detail(plain, T3Waits.cardTitle(plain, "Waiting for")))
    }

    @Test fun onlyTheAppsOwnMarkOpensPages() {
        val secret = app.olauncher.helper.OwnIntents.fresh()
        assertEquals(64, secret.length)
        assertTrue(app.olauncher.helper.OwnIntents.matches(secret, secret))
        assertFalse(app.olauncher.helper.OwnIntents.matches(null, secret))
        assertFalse(app.olauncher.helper.OwnIntents.matches("", ""))
        assertFalse(app.olauncher.helper.OwnIntents.matches(app.olauncher.helper.OwnIntents.fresh(), secret))
    }
}
