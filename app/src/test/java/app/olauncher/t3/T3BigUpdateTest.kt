package app.olauncher.t3

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3BigUpdateTest {

    private val words = T3CardWords(
        question = "Question", questions = { "$it questions" }, allow = "Allow?", allows = { "$it to allow" },
        password = "Password", passwords = { "$it passwords" }, signIn = "Sign in", done = "Done", stopped = "Stopped",
        ongoing = "In progress", snoozed = "Snoozed", offline = { "$it offline" }, offlineAlone = "Offline",
        restarting = { "$it restarting" }, restartingAlone = "Restarting", sendsAfterRestart = "Sends after restart",
    )

    private fun card(state: T3CardState = T3CardState.NEEDS_YOU, reason: String? = null, count: Int = 1, availability: T3Availability = T3Availability.ONLINE,
                     restartingUntil: String? = null, snoozedUntil: String? = null, machine: String = "Mac") =
        T3Card("k", "env", machine, availability, "t", "p", "Project", "Thread", null, "2026-12-22T10:00:00Z", state, reason, count, false,
            listOf("r1"), null, snoozedUntil, restartingUntil)

    @Test
    fun oldServerHasNoCards() {
        assertNull(T3Cards.parse("""{"items":[]}"""))
        assertNull(T3Cards.parse(null))
        assertNull(T3Cards.parse("nonsense"))
    }

    @Test
    fun parsesCardsAndMachineStates() {
        val body = """{"cards":[{"key":"a","threadId":"t1","environmentId":"e1","machine":"PC","availability":"restarting","state":"needsYou",
            "reason":"quiz","count":2,"requests":["q1","q2"],"unread":"u1","restartingUntil":"2026-12-22T10:05:00Z"},{"threadId":"x"}],
            "machineStates":[{"environmentId":"e1","name":"PC","availability":"restarting","restartingUntil":"2026-12-22T10:05:00Z"}]}"""
        val list = T3Cards.parse(body)!!
        assertEquals(1, list.cards.size)
        val c = list.cards[0]
        assertEquals(T3CardState.NEEDS_YOU, c.state)
        assertEquals(T3Availability.RESTARTING, c.availability)
        assertEquals(listOf("q1", "q2"), c.requests)
        assertEquals(2, c.count)
        assertEquals(1, list.machines.size)
    }

    @Test
    fun hintsFollowTheStateAndTheMachine() {
        val now = T3Inbox.millis("2026-12-22T10:00:00Z")!!
        assertEquals("Question", T3Cards.hint(card(), emptyList(), false, words, now = now).text)
        assertEquals("3 questions", T3Cards.hint(card(count = 3), emptyList(), false, words, now = now).text)
        assertEquals("Allow?", T3Cards.hint(card(reason = "approval"), emptyList(), false, words, now = now).text)
        assertEquals("2 passwords", T3Cards.hint(card(reason = "secret", count = 2), emptyList(), false, words, now = now).text)
        assertEquals("In progress", T3Cards.hint(card(T3CardState.WORKING), emptyList(), false, words, now = now).text)
        assertEquals("Done", T3Cards.hint(card(T3CardState.TO_READ), emptyList(), false, words, now = now).text)
        assertEquals("Stopped", T3Cards.hint(card(T3CardState.TO_READ, "stopped"), emptyList(), false, words, now = now).text)
        assertEquals("Question · Mac", T3Cards.hint(card(), emptyList(), true, words, now = now).text)
        assertEquals(T3Tone.ASK, T3Cards.hint(card(), emptyList(), false, words, now = now).tone)
    }

    @Test
    fun restartingBeatsEverythingUntilItRunsOut() {
        val until = "2026-12-22T10:05:00Z"
        val before = T3Inbox.millis("2026-12-22T10:01:00Z")!!
        val after = T3Inbox.millis("2026-12-22T10:06:00Z")!!
        val c = card(availability = T3Availability.RESTARTING, restartingUntil = until, machine = "PC")
        val hint = T3Cards.hint(c, emptyList(), false, words, now = before)
        assertEquals("PC restarting", hint.text)
        assertEquals(T3Tone.INFO, hint.tone)
        assertEquals("PC offline", T3Cards.hint(c, emptyList(), false, words, now = after).text)
        assertEquals("Sends after restart", T3Cards.hint(card(), emptyList(), false, words, held = true, now = before).text)
    }

    @Test
    fun aMachineStateOverridesTheCard() {
        val c = card(availability = T3Availability.RESTARTING, restartingUntil = "2026-12-22T10:05:00Z")
        val now = T3Inbox.millis("2026-12-22T10:01:00Z")!!
        val online = listOf(T3MachineState("env", "Mac", T3Availability.ONLINE, null))
        assertEquals(T3Availability.ONLINE, T3Cards.availability(c, online, now))
    }

    @Test
    fun restartNoticesHoldOnlyTheLocalMachine() {
        val n = T3Notice("env-pc", "PC", 10_000L)
        assertTrue(T3RestartRules.holds(listOf(n), "env-pc", 5_000L))
        assertFalse(T3RestartRules.holds(listOf(n), "env-mac", 5_000L))
        assertTrue(T3RestartRules.holds(listOf(n), null, 5_000L))
        assertFalse(T3RestartRules.holds(listOf(n), "env-pc", 10_000L))
        assertTrue(T3RestartRules.clear(listOf(n), "env-pc").isEmpty())
        assertEquals(1, T3RestartRules.add(listOf(n), T3Notice("env-pc", "PC", 20_000L)).size)
    }

    @Test
    fun noticesSurviveTheRoundTrip() {
        val list = listOf(T3Notice("e1", "PC", 123L), T3Notice("e2", "Mac", 456L))
        assertEquals(list, T3RestartRules.decode(T3RestartRules.encode(list)))
        assertTrue(T3RestartRules.decode("garbage").isEmpty())
        assertTrue(T3RestartRules.decode(null).isEmpty())
    }

    @Test
    fun machineStatesAddAndClearNotices() {
        val restarting = listOf(T3MachineState("e1", "PC", T3Availability.RESTARTING, "2026-12-22T10:05:00Z"))
        val added = T3RestartRules.fromStates(emptyList(), restarting)
        assertEquals(1, added.size)
        assertEquals("PC", added[0].machine)
        val cleared = T3RestartRules.fromStates(added, listOf(T3MachineState("e1", "PC", T3Availability.ONLINE, null)))
        assertTrue(cleared.isEmpty())
    }

    @Test
    fun findsTheLocalMachine() {
        val json = """{"machines":[{"environmentId":"a","local":false},{"environmentId":"b","local":true}]}"""
        assertEquals("b", T3RestartRules.localEnvironment(json))
        assertNull(T3RestartRules.localEnvironment("""{"machines":[]}"""))
        assertNull(T3RestartRules.localEnvironment(null))
    }

    @Test
    fun restartingPushParses() {
        val m = T3PushMessage.parse(mapOf("kind" to "restarting", "environmentId" to "e1", "machine" to "PC", "until" to "2026-12-22T10:05:00Z", "silent" to "true"))
        assertNotNull(m)
        assertEquals("e1", m!!.environmentId)
        assertEquals("2026-12-22T10:05:00Z", m.until)
        assertNull(T3PushMessage.parse(mapOf("kind" to "quiz")))
    }

    @Test
    fun settingsPushParsesWithoutAThread() {
        val m = T3PushMessage.parse(mapOf("kind" to "settings", "pushId" to "p1", "title" to "", "body" to ""))!!
        assertTrue(m.settings)
        assertEquals("p1", m.pushId)
        assertNull(m.itemKind)
    }

    @Test
    fun lockSettingsAreReadAgainOnlyWhenOldAndNotJustTried() {
        val now = 100 * 60_000L
        assertTrue(T3LockSync.due(0L, 0L, now))
        assertFalse(T3LockSync.due(now - 9 * 60_000L, 0L, now))
        assertTrue(T3LockSync.due(now - 10 * 60_000L, 0L, now))
        assertFalse(T3LockSync.due(0L, now - 59_000L, now))
        assertTrue(T3LockSync.due(now + 60_000L, 0L, now))
    }

    private val waitWords = T3WaitWords("Waiting", { "Usage, $it" }, "Building", "Next to build", { "$it to build" }, { "Waiting for $it" })

    @Test
    fun waitHintsFitTheRow() {
        val usage = T3Waits.parseWait(JSONObject("""{"id":"w","kind":"usage","text":"","short":"Usage","resetsAt":"2026-12-22T16:00:00Z"}"""))
        assertEquals("Usage, 4:00 pm", T3Waits.hint(usage, null, waitWords) { "4:00 pm" })
        assertEquals("Usage", T3Waits.hint(usage, null, waitWords) { null })
        val other = T3Waits.parseWait(JSONObject("""{"id":"w","kind":"model","short":"Opus busy"}"""))
        assertEquals("Opus busy", T3Waits.hint(other, null, waitWords) { null })
        assertNull(T3Waits.parseWait(JSONObject("""{"kind":"usage"}""")))
        assertNull(T3Waits.hint(null, null, waitWords) { null })
    }

    @Test
    fun buildPlaceReadsFromTheBuildLine() {
        fun build(place: Int) = T3Waits.parseBuild(JSONObject("""{"leaseId":"l","place":$place,"actions":["next","cancel"]}"""))
        assertEquals("Building", T3Waits.hint(null, build(0), waitWords) { null })
        assertEquals("Next to build", T3Waits.hint(null, build(1), waitWords) { null })
        assertEquals("3 to build", T3Waits.hint(null, build(3), waitWords) { null })
        assertEquals(listOf("next", "cancel"), build(2)!!.actions)
        assertNull(T3Waits.parseBuild(JSONObject("""{"place":1}""")))
    }

    @Test
    fun waitActionsKeepTheServersLabelsOrFallBack() {
        val w = T3Waits.parseWait(JSONObject("""{"id":"w","actions":[{"action":"move","label":"Use the PC"},{"action":"stop"}]}"""))!!
        assertEquals("Use the PC", w.actions[0].label)
        assertEquals("Stop waiting", w.actions[1].label)
    }

    @Test
    fun notificationTitlesAndPrefixes() {
        assertEquals("Massage" to "Fix the form", T3NotifyRules.split("Massage · Fix the form"))
        assertEquals(null to "Plain", T3NotifyRules.split("Plain"))
        assertEquals("Needs you:".length, T3NotifyRules.prefixLength("Needs you: pick one"))
        assertEquals(0, T3NotifyRules.prefixLength("pick one: now"))
    }

    @Test
    fun quietHoursWrapMidnight() {
        assertTrue(T3NotifyRules.within(true, "22:00", "07:00", 23 * 60))
        assertTrue(T3NotifyRules.within(true, "22:00", "07:00", 3 * 60))
        assertFalse(T3NotifyRules.within(true, "22:00", "07:00", 12 * 60))
        assertFalse(T3NotifyRules.within(false, "22:00", "07:00", 23 * 60))
        assertFalse(T3NotifyRules.within(true, "09:00", "09:00", 9 * 60))
        assertTrue(T3NotifyRules.within(true, "09:00", "17:00", 10 * 60))
    }

    @Test
    fun quietHoursReadFromTheKeptSettings() {
        val json = """{"settings":{"quietHours":{"enabled":true,"start":"22:00","end":"07:00"}}}"""
        assertEquals(true, T3Quiet.now(null, json, 23 * 60))
        assertEquals(false, T3Quiet.now(null, json, 12 * 60))
        assertNull(T3Quiet.now(null, null, 23 * 60))
    }

    private val settingsBody = """{"groups":[{"id":"inbox","label":"Inbox","value":"3"}],
        "settings":[{"id":"t3Lock.graceSeconds","label":"Grace","group":"inbox","type":{"kind":"number","min":0,"max":300,"unit":"s"},"value":45,"default":60},
        {"id":"models.journal","label":"Journal","group":"models","type":{"kind":"model"},"value":"newest:sonnet"}],
        "machines":[{"environmentId":"e1","name":"PC"}]}"""

    @Test
    fun serverSettingsParseAndPatch() {
        val s = T3ServerSettingsRules.parse(settingsBody)!!
        assertEquals(1, s.groups.size)
        assertEquals(2, s.settings.size)
        assertEquals(45, T3ServerSettingsRules.intValue(s, "t3Lock.graceSeconds", 60))
        assertEquals(60, T3ServerSettingsRules.intValue(s, "missing", 60))
        assertNull(T3ServerSettingsRules.parse("""{"items":[]}"""))
        val patch = T3ServerSettingsRules.patch(mapOf("t3Lock.graceSeconds" to 30))
        assertEquals(30, patch.getJSONObject("changes").getInt("t3Lock.graceSeconds"))
    }

    @Test
    fun oneSharedQuietScheduleHidesTheOldRows() {
        assertFalse(T3ServerSettingsRules.hasSharedQuiet(T3ServerSettingsRules.parse(settingsBody)))
        val withQuiet = settingsBody.replace("\"models.journal\"", "\"quietHours.start\"")
        assertTrue(T3ServerSettingsRules.hasSharedQuiet(T3ServerSettingsRules.parse(withQuiet)))
        assertFalse(T3ServerSettingsRules.hasSharedQuiet(null))
    }

    @Test
    fun waitTitleKeepsTheServersWords() {
        val w = T3Waits.parseWait(JSONObject("""{"id":"w","text":"Claude usage to reset"}"""))!!
        assertEquals("Waiting for Claude usage to reset", T3Waits.title(w, "Waiting for"))
        val already = T3Waits.parseWait(JSONObject("""{"id":"w","text":"waiting for the Mac to wake"}"""))!!
        assertEquals("Waiting for the Mac to wake", T3Waits.title(already, "Waiting for"))
    }

    @Test
    fun graceComesFromTheSharedSettingElseSixtySeconds() {
        assertEquals(45, T3PhoneSettings.graceSeconds(T3ServerSettingsRules.parse(settingsBody)))
        assertEquals(60, T3PhoneSettings.graceSeconds(T3ServerSettingsRules.parse(null)))
        assertEquals(60, T3PhoneSettings.graceSeconds(T3ServerSettingsRules.parse("""{"groups":[],"settings":[]}""")))
        assertEquals(3600, T3PhoneSettings.graceSeconds(T3ServerSettingsRules.parse(settingsBody.replace("\"value\":45", "\"value\":99999"))))
    }

    @Test
    fun journalModelResolvesNewestAndInstances() {
        assertEquals("claude-opus-5-6", T3PhoneSettings.journalModel(null))
        assertEquals("claude-sonnet-5-5", T3PhoneSettings.journalModel("newest:sonnet"))
        assertEquals("claude-haiku-5-5", T3PhoneSettings.journalModel("newest:haiku"))
        assertEquals("claude-opus-5-6", T3PhoneSettings.journalModel("newest:astra"))
        assertEquals("claude-opus-5-6", T3PhoneSettings.journalModel("claudeAgent/claude-opus-5-6"))
        assertEquals("claude-opus-5-6", T3PhoneSettings.journalModel("codex/some-model"))
    }

    @Test
    fun phoneSettingDefaultsMatchTheOldConstants() {
        val defaults = T3PhoneKey.entries.associate { it.id to it.default }
        assertEquals(5, defaults["screenshotMinutes"])
        assertEquals(60, defaults["burstSeconds"])
        assertEquals(30, defaults["mediaDays"])
        assertEquals(250, defaults["mediaMegabytes"])
        assertEquals(2000, defaults["imagePx"])
        assertEquals(10, defaults["discardSeconds"])
        assertEquals(5, defaults["secretMinutes"])
        assertEquals(150, defaults["journalWords"])
        T3PhoneKey.entries.forEach { k ->
            assertTrue(k.id, k.default in k.min..k.max)
            assertTrue(k.id, k.default in k.choices)
            assertTrue(k.id, k.choices.all { it in k.min..k.max })
        }
        assertEquals(500, T3PhoneKey.IMAGE_PX.clamp(1))
    }

    @Test
    fun graceWindowUsesTheGivenLength() {
        val state = T3Lock.State(until = null, byLockdown = false, settings = T3Lock.Settings(), startedAt = 1_000L)
        val short = T3Lock.grace(null, state, 1_000L, 0L, 10_000L)
        assertEquals(10_000L, T3Lock.graceLeft(short, 0L))
        val gone = T3Lock.grace(null, state, 1_000L + 20_000L, 0L, 10_000L)
        assertEquals(0L, T3Lock.graceLeft(gone, 0L))
    }

    @Test
    fun answersWaitWhenThePcCannotTakeThemButNotWhenItRefuses() {
        for (status in listOf(0, 408, 429, 500, 502, 503)) assertTrue("$status", T3HeldRules.waits(status))
        for (status in listOf(400, 401, 404, 409, 410, 413)) assertFalse("$status", T3HeldRules.waits(status))
    }

    @Test
    fun waitingAnswersAreTriedOftenAtFirstThenLess() {
        val waits = listOf(0L, 2 * 60_000L, 10 * 60_000L, 60 * 60_000L).map { T3HeldRules.retryAfterMs(it) }
        assertEquals(10_000L, waits.first())
        assertEquals(waits.sorted().distinct(), waits)
    }

    @Test
    fun anAnsweredCardSaysItWaitsToBeSent() {
        assertEquals("Waiting to send", T3Cards.hint(card(), emptyList(), false, words, held = true, heldWords = "Waiting to send", now = 0L).text)
    }
}
