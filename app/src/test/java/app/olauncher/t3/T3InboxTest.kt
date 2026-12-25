package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3InboxTest {

    private val grid = """["...........","XXXX.......","X...X......","X....XXXXXX","X.........X","XXXXXXXXXXX","X.........X","X.........X","X.........X","XXXXXXXXXXX","..........."]"""

    private val inbox = """
    {"machines":["Jomes","Mac"],"snoozeMinutes":[15,60],
     "icons":[
       {"id":"t3","name":"T3","aliases":["t3-mod","T3 Mod"],"color":"#F59E0B","grid":$grid},
       {"id":"massage","name":"Massage","aliases":["James Massage"],"color":"#a8cfeb","grid":$grid},
       {"id":"bad","name":"Bad","aliases":[],"color":"#F59E0B","grid":["X"]},
       {"id":"nocolour","name":"No colour","aliases":[],"color":"orange","grid":$grid},
       {"id":"folder","name":"Folder","aliases":[],"color":"#F2B33D","grid":$grid}],
     "items":[
       {"key":"env-mac/t-9/r-9","kind":"quiz","environmentId":"env-mac","machine":"Mac","offline":true,"threadId":"t-9","requestId":"r-9",
        "projectId":"p","projectTitle":"T3 Mod","threadTitle":"Raycast","iconId":"t3","at":"2026-12-18T10:00:00Z",
        "quiz":{"questions":[{"id":"q","options":[{"id":"o","label":"O"}]}]}},
       {"key":"env-pc/t-1/turn:u-1","kind":"done","environmentId":"env-pc","machine":"Jomes","offline":false,"threadId":"t-1","turnId":"u-1",
        "projectTitle":"Massage","threadTitle":"Vouchers","snoozedUntil":"2026-12-18T12:00:00Z","at":"2026-12-18T11:00:00Z"}
     ]}"""

    private val words = T3HintWords(kind = { it.wire.replaceFirstChar(Char::uppercase) }, offline = { "$it offline" }, offlineAlone = "Offline", snoozed = "Snoozed")
    private val tenOClock = java.time.Instant.parse("2026-12-18T10:00:00Z").toEpochMilli()

    @Test fun metaReadsMachinesSnoozeAndOnlyWholeIcons() {
        val meta = T3Inbox.meta(inbox)
        assertEquals(listOf("Jomes", "Mac"), meta.machines)
        assertEquals(listOf(15, 60), meta.snoozeMinutes)
        assertEquals(listOf("t3", "massage", "folder"), meta.icons.map { it.id })
        assertEquals(0xFFA8CFEB.toInt(), meta.icons[1].color)
        assertEquals(11, meta.icons[0].grid.lines().size)
    }

    @Test fun anOlderServersInboxGivesTheDefaults() {
        val meta = T3Inbox.meta("""{"items":[]}""")
        assertTrue(meta.machines.isEmpty())
        assertEquals(T3Inbox.DEFAULT_SNOOZE, meta.snoozeMinutes)
        assertTrue(meta.icons.isEmpty())
        assertEquals(T3InboxMeta(), T3Inbox.meta("not json"))
    }

    @Test fun itemsReadTheSharedFields() {
        val items = T3Models.inbox(inbox)
        val mac = items[0]
        assertEquals("env-mac/t-9/r-9", mac.key)
        assertEquals("env-mac/t-9/r-9", mac.id)
        assertEquals("env-mac", mac.environmentId)
        assertEquals("Mac", mac.machine)
        assertTrue(mac.offline)
        assertEquals("t3", mac.iconId)
        assertEquals("2026-12-18T12:00:00Z", items[1].snoozedUntil)
        // An older server's item: its id is its key, no owner
        val old = T3Models.item(JSONObject("""{"id":"a","kind":"done","threadId":"t","turnId":"u"}"""))!!
        assertEquals("a", old.key)
        assertNull(old.environmentId)
        assertFalse(old.offline)
    }

    @Test fun iconResolvesByIdThenNameOrAliasThenFolder() {
        val icons = T3Inbox.meta(inbox).icons
        assertEquals("massage", T3Inbox.resolve(icons, "massage", "Anything")?.id)
        assertEquals("t3", T3Inbox.resolve(icons, "gone", "  t3 mod ")?.id)
        assertEquals("massage", T3Inbox.resolve(icons, null, "James Massage")?.id)
        // Personal Assistant gets the phone's own happy face when the set has none
        assertEquals(T3Pa.ICON_ID, T3Inbox.resolve(icons, null, "Personal Assistant")?.id)
        assertNull(T3Inbox.resolve(icons.filter { it.id != "folder" }, null, "Notes"))
        assertNull(T3Inbox.resolve(emptyList(), "t3", "T3"))
    }

    @Test fun hintSaysKindAndMachineOnlyWithSeveralMachines() {
        val done = T3Models.inbox(inbox)[1].copy(snoozedUntil = null)
        assertEquals("Done · Jomes", T3Inbox.hint(done, listOf("Jomes", "Mac"), words, tenOClock))
        assertEquals("Done", T3Inbox.hint(done, listOf("Jomes"), words, tenOClock))
        assertEquals("Done", T3Inbox.hint(done.copy(machine = ""), listOf("Jomes", "Mac"), words, tenOClock))
    }

    @Test fun anOngoingReplySaysInProgress() {
        val ongoing = T3Models.item(JSONObject("""{"id":"a","kind":"done","threadId":"t","turnId":"u","machine":"Jomes","ongoing":true}"""))!!
        assertTrue(ongoing.ongoing)
        assertEquals("In progress · Jomes", T3Inbox.hint(ongoing, listOf("Jomes", "Mac"), words, tenOClock))
        assertEquals("In progress", T3Inbox.hint(ongoing, listOf("Jomes"), words, tenOClock))
        // Kept for the summary page and read back
        assertTrue(T3Models.item(app.olauncher.t3.T3ItemJson.of(ongoing))!!.ongoing)
        // Only a done item can be ongoing; an older server sends none
        assertFalse(T3Models.item(JSONObject("""{"id":"a","kind":"stopped","threadId":"t","turnId":"u","ongoing":true}"""))!!.ongoing)
        assertFalse(T3Models.item(JSONObject("""{"id":"a","kind":"done","threadId":"t","turnId":"u"}"""))!!.ongoing)
    }

    @Test fun hintSaysOfflineFirstThenSnoozed() {
        val (mac, done) = T3Models.inbox(inbox)
        assertEquals("Mac offline", T3Inbox.hint(mac.copy(snoozedUntil = "2026-12-18T12:00:00Z"), listOf("Jomes", "Mac"), words, tenOClock))
        assertEquals("Offline", T3Inbox.hint(mac.copy(machine = ""), emptyList(), words, tenOClock))
        assertEquals("Snoozed", T3Inbox.hint(done, listOf("Jomes", "Mac"), words, tenOClock))
        // A snooze that has run out no longer counts
        val later = java.time.Instant.parse("2026-12-18T12:00:01Z").toEpochMilli()
        assertEquals("Done · Jomes", T3Inbox.hint(done, listOf("Jomes", "Mac"), words, later))
        assertFalse(T3Inbox.snoozed(done.copy(snoozedUntil = "garbage"), tenOClock))
    }

    @Test fun newestFirstWithUnreadableTimesLast() {
        val base = T3Models.inbox(inbox)[1]
        val items = listOf(base.copy(key = "a", at = "x"), base.copy(key = "b", at = "2026-12-18T09:00:00Z"), base.copy(key = "c", at = "2026-12-18T11:00:00Z"))
        assertEquals(listOf("c", "b", "a"), T3Inbox.newestFirst(items).map { it.key })
    }

    @Test fun snoozeButtonsAndLabels() {
        assertEquals("15m", T3Inbox.duration(15))
        assertEquals("1h", T3Inbox.duration(60))
        assertEquals("1h 30m", T3Inbox.duration(90))
        assertEquals(listOf(15), T3Inbox.snoozeButtons(T3Kind.APPROVAL, listOf(15, 60)))
        assertEquals(listOf(5, 15, 60), T3Inbox.snoozeButtons(T3Kind.QUIZ, listOf(5, 15, 60, 240)))
        assertEquals(T3Inbox.DEFAULT_SNOOZE, T3Inbox.snoozeButtons(T3Kind.DONE, emptyList()))
    }

    @Test fun pushReadsTheSharedInboxFields() {
        val m = T3PushMessage.parse(mapOf("kind" to "quiz", "threadId" to "t-9", "requestId" to "r-9", "title" to "T3 Mod · Raycast", "body" to "?",
            "environmentId" to "env-mac", "machine" to "Mac", "key" to "env-mac/t-9/r-9", "iconId" to "t3", "quiet" to "true"))!!
        assertEquals("env-mac", m.environmentId)
        assertEquals("Mac", m.machine)
        assertEquals("env-mac/t-9/r-9", m.key)
        assertEquals("t3", m.iconId)
        assertTrue(m.quiet)
        assertFalse(m.updateOnly)
    }

    @Test fun updateOnlyWinsOverSilentWhenSent() {
        // A newer server sends both: quiet hours are silent for old builds but a new notification here
        val quiet = T3PushMessage.parse(mapOf("kind" to "quiz", "threadId" to "t", "silent" to "true", "updateOnly" to "false", "quiet" to "true"))!!
        assertFalse(quiet.updateOnly)
        assertTrue(quiet.quiet)
        assertTrue(T3PushMessage.parse(mapOf("kind" to "quiz", "threadId" to "t", "silent" to "true", "updateOnly" to "true"))!!.updateOnly)
        assertFalse(T3PushMessage.parse(mapOf("kind" to "quiz", "threadId" to "t", "silent" to "true", "quiet" to "true"))!!.updateOnly)
        // An older server's silent means update only
        assertTrue(T3PushMessage.parse(mapOf("kind" to "quiz", "threadId" to "t", "silent" to "true"))!!.updateOnly)
    }

    @Test fun aDigestNeedsNoThread() {
        val d = T3PushMessage.parse(mapOf("kind" to "digest", "title" to "Finished", "body" to "3 updates finished", "key" to ""))!!
        assertTrue(d.digest)
        assertNull(d.threadId)
        assertNull(d.key)
        assertNull(d.itemKind)
        assertNull(T3PushMessage.parse(mapOf("kind" to "quiz")))
    }

    @Test fun notificationIdsFollowTheThread() {
        val id = "t3thread:t-9".hashCode()
        assertEquals(id, T3Push.notificationId("env-mac/t-9/r-9", "t-9", "r-9"))
        assertEquals(id, T3Push.notificationId(null, "t-9", "r-10"))
        assertEquals(id, T3Push.notificationId(null, "t-9", null))
        assertEquals("env-mac/key".hashCode(), T3Push.notificationId("env-mac/key", null, null))
        assertEquals("/turn".hashCode(), T3Push.notificationId(null, null, null))
    }

    @Test fun envGoesOnThreadCallsOnlyWhenKnown() {
        assertEquals("?env=env-mac", T3Api.envQuery("env-mac"))
        assertEquals("?env=a+b%2Fc", T3Api.envQuery("a b/c"))
        assertEquals("", T3Api.envQuery(null))
        assertEquals("", T3Api.envQuery(" "))
    }

    private val settingsReply = """
    {"settings":{"rules":{"quiz":{"phone":"away","desktop":"present"}},"presenceMinutes":5,"quietHours":{"enabled":true,"start":"23:00"},
       "projects":{"env-pc:massage":"mute"},"snoozeMinutes":[10,30],"projectIcons":{"env-mac:t3-mod":"massage"},
       "icons":[{"id":"t3","name":"T3","aliases":["T3 Mod"],"color":"#F59E0B","grid":$grid},{"id":"massage","name":"Massage","aliases":[],"color":"#A8CFEB","grid":$grid}]},
     "machines":[{"environmentId":"env-pc","name":"Jomes"},{"environmentId":"env-mac","name":"Mac"}],
     "projects":[{"key":"env-pc:massage","title":"Massage","machine":"Jomes"},{"key":"env-mac:t3-mod","title":"T3 Mod","machine":"Mac"},{"key":"env-pc:x","title":"T3 Mod","machine":"Jomes"}]}"""

    @Test fun settingsReadWithDefaultsForWhatsMissing() {
        val s = T3InboxSettings.parse(settingsReply)!!
        assertEquals(T3AlertRule.AWAY, s.rule(T3Kind.QUIZ, T3InboxSettings.PHONE))
        assertEquals(T3AlertRule.PRESENT, s.rule(T3Kind.APPROVAL, T3InboxSettings.DESKTOP))
        assertEquals(T3AlertRule.STARTER, s.rule(T3Kind.DONE, T3InboxSettings.PHONE))
        assertEquals(5, s.presenceMinutes)
        assertEquals(0, s.escalateMinutes)
        assertTrue(s.quietEnabled)
        assertEquals("23:00", s.quietStart)
        assertEquals("07:00", s.quietEnd)
        assertEquals(T3ProjectRule.MUTE, s.projectRule("env-pc:massage"))
        assertEquals(T3ProjectRule.DEFAULT, s.projectRule("env-mac:t3-mod"))
        assertEquals(listOf(10, 30), s.snoozeMinutes)
        assertTrue(s.digest)
        assertEquals("raycast", s.clickOpensOnMac)
        assertEquals(listOf("Jomes", "Mac"), s.machines.map { it.name })
        // A chosen icon wins over the name; one without falls back to its title
        assertEquals("massage", s.iconOf(s.projects[1])?.id)
        assertEquals("t3", s.iconOf(s.projects[2])?.id)
        assertNull(s.chosenIcon("env-pc:x"))
    }

    @Test fun patchesHoldOnlyWhatChangedAndApplyLikeTheServer() {
        val patch = T3InboxPatch.rule(T3Kind.QUIZ, T3InboxSettings.DESKTOP, T3AlertRule.ALWAYS)
        assertEquals("""{"rules":{"quiz":{"desktop":"always"}}}""", patch.toString())
        val applied = T3InboxSettings(T3InboxPatch.applied(JSONObject(settingsReply), patch))
        assertEquals(T3AlertRule.ALWAYS, applied.rule(T3Kind.QUIZ, T3InboxSettings.DESKTOP))
        assertEquals(T3AlertRule.AWAY, applied.rule(T3Kind.QUIZ, T3InboxSettings.PHONE))
        // Arrays (icons, snooze choices) are replaced whole; a project goes back by writing "default"
        val more = T3InboxPatch.applied(JSONObject(settingsReply), T3InboxPatch.snoozeMinutes(listOf(5)))
        assertEquals(listOf(5), T3InboxSettings(more).snoozeMinutes)
        val reset = T3InboxPatch.applied(JSONObject(settingsReply), T3InboxPatch.project("env-pc:massage", T3ProjectRule.DEFAULT))
        assertEquals("default", reset.getJSONObject("settings").getJSONObject("projects").getString("env-pc:massage"))
        assertEquals("""{"quietHours":{"end":"06:30"}}""", T3InboxPatch.quiet(end = "06:30").toString())
        assertEquals(JSONArray(listOf(15, 60)).toString(), T3InboxPatch.snoozeMinutes(listOf(15, 60)).getJSONArray("snoozeMinutes").toString())
    }

    @Test fun clockTextAndMinutes() {
        assertEquals(22 * 60, T3Clock.minutes("22:00"))
        assertEquals(7 * 60 + 5, T3Clock.minutes("07:05"))
        assertEquals("07:05", T3Clock.text(7 * 60 + 5))
        assertEquals("00:00", T3Clock.text(24 * 60))
    }

    @Test fun snoozedItemsDontCountForTheProjectsHint() {
        val (mac, done) = T3Models.inbox(inbox)
        assertEquals(T3Kind.QUIZ to 1, T3Hints.top(listOf(mac, done), tenOClock))
        assertNull(T3Hints.top(listOf(done), tenOClock))
    }

    @Test fun runningTotalIsReadWhenThere() {
        assertEquals(4, T3Inbox.meta("""{"items":[],"runningTotal":4}""").runningTotal)
        assertNull(T3Inbox.meta("""{"items":[]}""").runningTotal)
    }

    private fun waiting(key: String, kind: T3Kind, assistant: Boolean = false) = T3Item(id = key, kind = kind, threadId = "t-$key", projectId = "p",
        projectTitle = if (assistant) "Personal Assistant" else "Tama", threadTitle = "T", at = "2026-12-19T10:00:00Z", requestId = "r-$key", key = key,
        iconId = if (assistant) T3Pa.ICON_ID else null, turnId = "turn-$key")

    private val everything = listOf(waiting("done", T3Kind.DONE), waiting("quiz", T3Kind.QUIZ), waiting("ask", T3Kind.SECRET), waiting("paQuiz", T3Kind.QUIZ, true),
        waiting("paAsk", T3Kind.SECRET, true))

    @Test fun aLockedInboxShowsOnlyWhatWaits() {
        assertEquals(listOf("ask", "paQuiz", "paAsk"), T3InboxView(true, hidesAssistant = false, requestsOnly = false).items(everything).map { it.key })
        assertEquals(everything, T3InboxView(false, hidesAssistant = true, requestsOnly = true).items(everything))
    }

    @Test fun aLockedAssistantIsLeftOutOfALockedInbox() {
        assertEquals(listOf("ask"), T3InboxView(true, hidesAssistant = true, requestsOnly = false).items(everything).map { it.key })
    }
}
