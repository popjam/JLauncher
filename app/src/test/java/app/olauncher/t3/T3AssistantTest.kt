package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3AssistantTest {

    private val cells = "...aaaaaa......bb......".padEnd(144, '.')
    private val rows = cells.chunked(12)

    private fun msg(id: String, at: Long, user: Boolean = false, read: Boolean = true, crid: String? = null) =
        AssistantMessage(id, at, user, "text $id", read = read, clientRequestId = crid)

    private fun chat(vararg m: AssistantMessage) =
        AssistantChat(true, "Pip", "env-pc", "PC", "online", null, "all", null, null, 0, false, null, m.toList())

    @Test fun faceParsesTwelveByTwelveWithUpToFourColours() {
        val f = AssistantFace.of(listOf("F59E0B", "#FFFFFF"), rows)
        assertNotNull(f)
        assertEquals(2, f!!.colors.size)
        assertEquals(12, f.rows.size)
    }

    @Test fun faceRejectsWrongShapesAndMissingColours() {
        assertNull(AssistantFace.of(listOf("F59E0B"), rows.take(11)))
        assertNull(AssistantFace.of(listOf("F59E0B"), rows.map { it.take(11) }))
        assertNull(AssistantFace.of(emptyList(), rows))
        assertNull(AssistantFace.of(List(5) { "FFFFFF" }, rows))
        assertNull(AssistantFace.of(listOf("zzzzzz"), rows))
        assertNull(AssistantFace.of(listOf("F59E0B"), rows.map { it.replace('b', 'x') }))
        assertNull(AssistantFace.of(listOf("F59E0B"), rows))
    }

    @Test fun suggestionsSurviveTheKeptCopy() {
        val c = chat(msg("a", 1).copy(suggestions = listOf("Yes", "Not now")), msg("b", 2))
        assertEquals(c.chat, T3Assistant.parse(T3Assistant.json(c))!!.chat)
    }

    @Test fun suggestionsShowOnlyUnderTheLastMessage() {
        val asks = msg("a", 1).copy(suggestions = listOf("Yes", "Not now"))
        fun shown(vararg m: AssistantMessage, held: List<T3Outgoing> = emptyList(), cardOpen: Boolean = false, closed: Boolean = false, writing: Boolean = false, editing: String? = null) =
            T3ReplySuggestions.shown(T3Assistant.rows(m.toList(), held, 10), cardOpen, closed, writing, editing)?.id
        assertEquals("a", shown(asks))
        assertNull(shown(asks, msg("b", 2)))
        assertNull(shown(asks, msg("b", 2, user = true)))
        assertNull(shown(asks, held = listOf(T3AssistantSend.outgoing("h", "Yes", "", null))))
        assertNull(shown(asks, cardOpen = true))
        assertNull(shown(asks, closed = true))
        assertNull(shown(asks, writing = true))
        assertNull(shown(asks, editing = "a"))
        assertEquals("a", shown(asks, editing = "older"))
        assertNull(shown(msg("a", 1)))
    }

    @Test fun onlySuggestionsThatFitShow() {
        assertEquals(3, T3ReplySuggestions.fit(listOf(40, 40, 10), 100, 5))
        assertEquals(2, T3ReplySuggestions.fit(listOf(40, 40, 11), 100, 5))
        assertEquals(0, T3ReplySuggestions.fit(listOf(101), 100, 5))
        assertEquals(listOf(2), T3ReplySuggestions.rows(listOf(40, 40, 50), 100, 1))
        assertEquals(listOf(2, 1), T3ReplySuggestions.rows(listOf(40, 40, 50), 100, 2))
        assertEquals(emptyList<Int>(), T3ReplySuggestions.rows(listOf(101), 100, 2))
    }

    @Test fun aTapKeepsWhichMessageItAnswers() {
        val o = T3AssistantSend.outgoing("h", "Yes", "", null).copy(tapped = "a")
        assertEquals("a", T3Outgoing.list(T3Outgoing.listJson(listOf(o))).single().tapped)
    }

    @Test fun faceTextFormParsesAndFailsToTheDefault() {
        val f = AssistantFace.parseText("F59E0B,FFFFFF;$cells")
        assertNotNull(f)
        assertEquals(12, f!!.rows.size)
        assertNull(AssistantFace.parseText("F59E0B;short"))
        assertNull(AssistantFace.parseText(null))
        assertEquals(AssistantFace.DEFAULT, AssistantFace.orDefault(AssistantFace.parseText("nonsense")))
    }

    @Test fun theDefaultFaceIsTwelveRowsOfTwelve() {
        assertEquals(12, AssistantFace.DEFAULT.rows.size)
        assertTrue(AssistantFace.DEFAULT.rows.all { it.length == 12 })
    }

    @Test fun sentPicturesAreLeftOutOfTheFileNames() {
        fun media(name: String) = T3Media("assistant-$name", T3MediaKind.IMAGE, name)
        val m = msg("a", 1, user = true)
        assertEquals(listOf("bill.pdf"), T3Assistant.fileNames(m.copy(files = listOf("a.png", "bill.pdf"), pictures = listOf(media("a.png")))))
        assertEquals(listOf("a.png"), T3Assistant.fileNames(m.copy(files = listOf("a.png", "a.png"), pictures = listOf(media("a.png")))))
        assertEquals(listOf("old.jpg"), T3Assistant.fileNames(m.copy(files = listOf("old.jpg"))))
        assertEquals(emptyList<String>(), T3Assistant.fileNames(m.copy(pictures = listOf(media("a.png")))))
    }

    @Test fun picturesParseAndSurviveTheRoundTrip() {
        val body = """{"enabled":true,"environmentId":"env-pc","chat":[{"id":"m1","at":"2026-12-22T08:00:00.000Z","from":"assistant","text":"",
              "pictures":[{"source":"/a/shot.png","kind":"image","name":"shot.png","mimeType":"image/png","sizeBytes":10,"width":400,"height":900},
                {"source":"/a/b.gif","kind":"gif","name":"b.gif","mimeType":"image/gif","sizeBytes":5,"pending":true}]}]}"""
        val c = T3Assistant.parse(body)!!
        val pictures = c.chat.single().pictures
        assertEquals(listOf("/a/shot.png", "/a/b.gif"), pictures.map { it.source })
        assertEquals(T3MediaKind.GIF, pictures[1].kind)
        assertEquals(900, pictures[0].height)
        assertEquals(pictures, T3Assistant.parse(T3Assistant.json(c))!!.chat.single().pictures)
    }

    @Test fun soundsParseAndSurviveTheRoundTrip() {
        val body = """{"enabled":true,"chat":[{"id":"m1","at":"2026-12-28T08:00:00.000Z","from":"assistant","text":"Six ideas",
              "sounds":[{"source":"assistant-1-wav","kind":"audio","name":"0 All six_in a row.wav","mimeType":"audio/wav","sizeBytes":10,"durationMs":9050},
                {"source":"assistant-2-mp3","kind":"audio","name":"Frog.mp3","mimeType":"audio/mpeg","sizeBytes":5}]}]}"""
        val c = T3Assistant.parse(body)!!
        val sounds = c.chat.single().sounds
        assertEquals(listOf(9050, null), sounds.map { it.durationMs })
        assertTrue(c.chat.single().pictures.isEmpty())
        assertEquals(sounds, T3Assistant.parse(T3Assistant.json(c))!!.chat.single().sounds)
        assertEquals("0 All six in a row", T3Sound.title(sounds[0].name))
        assertEquals(listOf("0:09", "", "0:01", "1:05"), listOf(9050, null, 90, 65_000).map { T3Sound.length(it) })
    }

    @Test fun aChatWithoutPicturesHasNone() {
        val body = """{"enabled":true,"chat":[{"id":"m1","at":"2026-12-22T08:00:00.000Z","from":"assistant","text":"Hi","files":[]}]}"""
        val c = T3Assistant.parse(body)!!
        assertTrue(c.chat.single().pictures.isEmpty())
        assertFalse(T3Assistant.json(c).contains("pictures"))
    }

    @Test fun chatParsesMessagesFilesAndThreads() {
        val body = """{"enabled":true,"name":"Pip","environmentId":"env-pc","machine":"PC","availability":"restarting","messages":"all",
            "unread":1,"answering":true,"fixing":"morning","snoozedUntil":"2026-12-22T10:00:00.000Z",
            "face":{"colors":["#F59E0B"],"rows":${rows.map { "\"$it\"" }.joinToString(",", "[", "]").replace('b', 'a')}},
            "chat":[{"id":"m1","at":"2026-12-22T08:00:00.000Z","from":"assistant","text":"Morning","kind":"morning","read":false,"topic":"day",
              "files":["f1"],"threads":[{"environmentId":"e","threadId":"t","title":"Fix"}]},
              {"id":"m2","at":"2026-12-22T08:05:00.000Z","from":"user","text":"Hi","clientRequestId":"c1","answer":"waiting"},
              {"id":"m3","at":"bad","from":"user","text":"x"},{"id":"m4","at":"2026-12-22T08:06:00.000Z","from":"robot","text":"x"}]}"""
        val c = T3Assistant.parse(body)!!
        assertEquals("Pip", c.name)
        assertEquals("restarting", c.availability)
        assertTrue(c.answering)
        assertEquals("morning", c.fixing)
        assertNotNull(c.face)
        assertEquals(2, c.chat.size)
        assertEquals("morning", c.chat[0].kind)
        assertEquals(listOf("f1"), c.chat[0].files)
        assertEquals("t", c.chat[0].threads[0].threadId)
        assertTrue(c.chat[1].fromUser)
        assertEquals("waiting", c.chat[1].answer)
        assertEquals("c1", c.chat[1].clientRequestId)
    }

    @Test fun anythingWithoutChatOrEnabledIsNotAnAssistantAnswer() {
        assertNull(T3Assistant.parse("""{"error":"not_found"}"""))
        assertNull(T3Assistant.parse("nope"))
        assertNull(T3Assistant.parse(null))
    }

    @Test fun chatRoundTripsThroughJson() {
        val c = chat(msg("a", 1_700_000_000_000), msg("b", 1_700_000_100_000, user = true, crid = "c9"))
        assertEquals(c.chat, T3Assistant.parse(T3Assistant.json(c))!!.chat)
        assertEquals("Pip", T3Assistant.parse(T3Assistant.json(c))!!.name)
    }

    @Test fun inboxRowIsAbsentOnAnOldServer() {
        assertNull(T3Assistant.parseInbox("""{"items":[]}"""))
        assertFalse(T3Assistant.supported("""{"items":[]}"""))
        val row = T3Assistant.parseInbox("""{"items":[],"assistant":{"name":"Pip","unread":3,"at":"2026-12-22T08:00:00.000Z","text":"Hi","answering":false}}""")!!
        assertEquals("Pip", row.name)
        assertEquals(3, row.unread)
        assertTrue(T3Assistant.supported("""{"assistant":{"name":"Pip"}}"""))
    }

    @Test fun messagesOlderThanAWeekAreGone() {
        val now = 10L * T3Assistant.WEEK_MS
        val shown = T3Assistant.visible(listOf(msg("old", now - T3Assistant.WEEK_MS - 1), msg("edge", now - T3Assistant.WEEK_MS), msg("new", now - 1000)), now)
        assertEquals(listOf("edge", "new"), shown.map { it.id })
    }

    @Test fun unreadAreOnlyTheAssistantsUnreadMessages() {
        val list = listOf(msg("a", 1, read = false), msg("b", 2, user = true, read = false), msg("c", 3, read = true), msg("d", 4, read = false))
        assertEquals(listOf("a", "d"), T3Assistant.unreadIds(list))
    }

    @Test fun readUpToClearsEarlierOnesOnly() {
        val c = chat(msg("a", 1, read = false), msg("b", 2, read = false), msg("c", 3, read = false)).copy(unread = 3)
        val next = T3Assistant.readUpTo(c, "b")
        assertEquals(1, next.unread)
        assertEquals(listOf(true, true, false), next.chat.map { it.read })
        assertEquals(c, T3Assistant.readUpTo(c, "missing"))
    }

    @Test fun aRepeatedSendIsNotAddedTwice() {
        val c = chat(msg("a", 1, user = true, crid = "c1"))
        assertEquals(c, T3Assistant.withAnswer(c, msg("a", 1, user = true, crid = "c1")))
        assertEquals(c, T3Assistant.withAnswer(c, msg("other", 5, user = true, crid = "c1")))
        assertEquals(2, T3Assistant.withAnswer(c, msg("b", 5, user = true, crid = "c2")).chat.size)
    }

    private val hour = 60L * 60 * 1000

    @Test fun stampsComeAfterLongGapsAndOnANewDay() {
        val day = 24 * hour
        val t0 = 100 * day + hour
        val list = listOf(msg("a", t0), msg("b", t0 + 10 * 60 * 1000), msg("c", t0 + 4 * hour), msg("d", t0 + 4 * hour + 1000), msg("e", t0 + 23 * hour))
        val rows = T3Assistant.rows(list, emptyList(), t0 + 24 * hour)
        val shape = rows.map { when (it) { is T3Assistant.Row.Stamp -> "S"; is T3Assistant.Row.Bubble -> it.message.id; is T3Assistant.Row.Held -> "H" } }
        assertEquals(listOf("S", "a", "b", "S", "c", "d", "S", "e"), shape)
    }

    @Test fun aHeldSendShowsAfterTheChatUntilTheServerKnowsIt() {
        val now = 100L * 24 * hour
        val held = T3Outgoing("c1", reply = false, draftKey = "assistant", title = "Pip", draft = T3Draft("later"), environmentId = null,
            state = T3OutState.WAITING, at = now - 1000, assistant = true)
        val other = held.copy(id = "x", assistant = false)
        val rows = T3Assistant.rows(listOf(msg("a", now - 2000)), listOf(held, other), now)
        assertEquals(1, rows.count { it is T3Assistant.Row.Held })
        val known = T3Assistant.rows(listOf(msg("a", now - 2000, user = true, crid = "c1")), listOf(held), now)
        assertEquals(0, known.count { it is T3Assistant.Row.Held })
    }

    @Test fun assistantOutgoingRoundTripsThroughJson() {
        val held = T3Outgoing("c1", reply = false, draftKey = "assistant", title = "Pip", draft = T3Draft("later"), environmentId = null,
            state = T3OutState.WAITING, at = 5, assistant = true)
        assertEquals(listOf(held), T3Outgoing.list(T3Outgoing.listJson(listOf(held))))
    }

    @Test fun assistantPushNeedsNoThreadAndResolvedClearsIt() {
        val m = T3PushMessage.parse(mapOf("kind" to "assistant", "key" to "assistant", "messageId" to "m7", "title" to "Pip", "body" to "Hello", "face" to "F59E0B;$cells"))!!
        assertTrue(m.assistant)
        assertFalse(m.resolved)
        assertEquals("m7", m.messageId)
        assertNotNull(AssistantFace.parseText(m.face?.replace("F59E0B;", "F59E0B,FFFFFF;")))
        val r = T3PushMessage.parse(mapOf("kind" to "resolved", "key" to "assistant"))!!
        assertTrue(r.assistant)
        assertTrue(r.resolved)
        assertNull(T3PushMessage.parse(mapOf("kind" to "resolved", "key" to "other")))
    }

    @Test fun theSendBoxHidesOnlyWhenTheAssistantIsOff() {
        assertTrue(T3Assistant.showsSendBox(null))
        assertTrue(T3Assistant.showsSendBox(chat()))
        assertFalse(T3Assistant.showsSendBox(chat().copy(enabled = false)))
    }

    @Test fun nameAndFaceComeFromTheChatThenTheInboxRow() {
        val row = AssistantInboxRow("Inbox name", 0, null, null, AssistantFace.DEFAULT, false, null, null)
        assertEquals("Pip", T3Assistant.nameOf(chat(), row))
        assertEquals("Inbox name", T3Assistant.nameOf(null, row))
        assertEquals(T3Assistant.DEFAULT_NAME, T3Assistant.nameOf(null, null))
        assertEquals(AssistantFace.DEFAULT, T3Assistant.faceNow(chat(), row))
    }

    private fun face(colour: String) = AssistantFace.of(listOf(colour), List(12) { "aaaaaaaaaaaa" })!!

    private fun faceText(colour: String) = """{"colors":["#$colour"],"rows":${List(12) { "\"aaaaaaaaaaaa\"" }.joinToString(",", "[", "]")}}"""

    @Test fun scheduleShowsTheLastEntryThatHasPassed() {
        val c = chat().copy(face = face("000000"), faceSchedule = listOf(AssistantFaceAt(100, face("111111")), AssistantFaceAt(200, face("222222"))))
        assertEquals(face("000000"), T3Assistant.faceNow(c, null, now = 50))
        assertEquals(face("111111"), T3Assistant.faceNow(c, null, now = 150))
        assertEquals(face("222222"), T3Assistant.faceNow(c, null, now = 200))
        assertEquals(face("222222"), T3Assistant.faceNow(c, null, now = 9_000))
    }

    @Test fun nextScheduledFaceIsTheSoonestStillToCome() {
        val c = T3Assistant.parse("""{"chat":[],"faceSchedule":[]}""")!!.copy(faceSchedule = listOf(
            AssistantFaceAt(100, face("111111")), AssistantFaceAt(300, face("222222"))))
        assertEquals(100L, T3Assistant.nextFaceAt(c, null, 50))
        assertEquals(300L, T3Assistant.nextFaceAt(c, null, 100))
        assertEquals(null, T3Assistant.nextFaceAt(c, null, 300))
    }

    @Test fun scheduleParsesSkipsBadEntriesAndSurvivesTheKeptCopy() {
        val body = """{"enabled":true,"chat":[],"faceSchedule":[
            {"at":"2026-12-22T09:00:00.000Z","face":${faceText("222222")}},
            {"at":"nonsense","face":${faceText("333333")}},
            {"at":"2026-12-22T10:00:00.000Z"},
            {"at":"2026-12-22T08:00:00.000Z","face":${faceText("111111")}}]}"""
        val parsed = T3Assistant.parse(body)!!
        assertEquals(listOf(face("111111"), face("222222")), parsed.faceSchedule.map { it.face })
        val kept = T3Assistant.parse(T3Assistant.json(parsed))!!
        assertEquals(parsed.faceSchedule, kept.faceSchedule)
        val row = T3Assistant.parseInbox("""{"assistant":{"faceSchedule":[{"at":"2026-12-22T08:00:00.000Z","face":${faceText("111111")}}]}}""")!!
        assertEquals(1, row.faceSchedule.size)
    }

    @Test fun theFresherCopyWinsForUnreadAndFace() {
        val c = chat().copy(unread = 0, face = face("111111"))
        val inbox = AssistantInboxRow("Pip", 3, null, null, face("222222"), false, null, null)
        assertTrue(T3Assistant.chatFresher(200, 100))
        assertFalse(T3Assistant.chatFresher(100, 200))
        assertEquals(0, T3Assistant.unreadNow(c, inbox, true))
        assertEquals(3, T3Assistant.unreadNow(c, inbox, false))
        assertEquals(face("111111"), T3Assistant.faceNow(c, inbox, true))
        assertEquals(face("222222"), T3Assistant.faceNow(c, inbox, false))
        assertEquals(3, T3Assistant.unreadNow(null, inbox, true))
        assertEquals(face("111111"), T3Assistant.faceNow(c, null, false))
        assertEquals(0, T3Assistant.unreadNow(null, null, true))
    }

    @Test fun theNameComesFromTheSameEntryAsTheFace() {
        val c = chat().copy(face = face("000000"), faceSchedule = listOf(AssistantFaceAt(100, face("111111"), "Robo"), AssistantFaceAt(200, face("222222"))))
        assertEquals("Pip", T3Assistant.nameOf(c, null, now = 50))
        assertEquals("Robo", T3Assistant.nameOf(c, null, now = 150))
        assertEquals("Pip", T3Assistant.nameOf(c, null, now = 250))
        val inbox = AssistantInboxRow("Row", 0, null, null, null, false, null, null, listOf(AssistantFaceAt(100, face("333333"), "Owl")))
        assertEquals("Robo", T3Assistant.nameOf(c, inbox, true, 150))
        assertEquals("Owl", T3Assistant.nameOf(c, inbox, false, 150))
        assertEquals(face("333333"), T3Assistant.faceNow(c, inbox, false, 150))
        assertEquals("Row", T3Assistant.nameOf(c, inbox, false, 50))
        assertEquals(T3Assistant.DEFAULT_NAME, T3Assistant.nameOf(null, null))
    }

    @Test fun aBlankScheduleNameCountsAsMissing() {
        val body = """{"enabled":true,"name":"Pip","chat":[],"faceSchedule":[
            {"at":"2026-12-22T08:00:00.000Z","name":"  ","plans":1,"face":${faceText("111111")}},
            {"at":"2026-12-22T09:00:00.000Z","name":"Robo","face":${faceText("222222")}}]}"""
        val parsed = T3Assistant.parse(body)!!
        assertEquals(listOf(null, "Robo"), parsed.faceSchedule.map { it.name })
        assertEquals(parsed.faceSchedule, T3Assistant.parse(T3Assistant.json(parsed))!!.faceSchedule)
    }

    @Test fun theFacePushNeedsNoThread() {
        val push = T3PushMessage.parse(mapOf("kind" to "assistant-face"))!!
        assertTrue(push.assistantFace)
        assertFalse(push.assistant)
    }

    @Test fun readingAMessageCoversTheUnreadOnesBeforeIt() {
        val list = listOf(msg("a", 1, read = false), msg("b", 2, user = true), msg("c", 3), msg("d", 4, read = false), msg("e", 5, read = false))
        assertEquals(setOf("a", "d"), T3Assistant.readWith(list, "d").toSet())
        assertEquals(listOf("gone"), T3Assistant.readWith(list, "gone"))
        assertTrue(T3Assistant.onlyUnread(list, "a"))
        assertFalse(T3Assistant.onlyUnread(list, "d"))
        assertTrue(T3Assistant.onlyUnread(emptyList(), "d"))
    }

    @Test fun onlyMessagesTheScreenHasReachedCount() {
        val rows = listOf(null to 0, "a" to 20, null to 200, "b" to 400, "c" to 900)
        assertEquals("b", T3Assistant.reached(rows, 900))
        assertEquals("c", T3Assistant.reached(rows, 901))
        assertEquals("a", T3Assistant.reached(rows, 300))
        assertEquals(null, T3Assistant.reached(rows, 10))
    }

    @Test fun aReadMessageStaysReadWhenAnOlderCopyArrives() {
        val body = """{"enabled":true,"unread":2,"requests":[{"key":"q"}],"chat":[
            {"id":"a","from":"assistant","text":"A","at":"2026-12-22T08:00:00.000Z","read":false},
            {"id":"b","from":"assistant","text":"B","at":"2026-12-22T09:00:00.000Z","read":false}]}"""
        val kept = T3Assistant.withRead(body, setOf("a", "x"))
        val parsed = T3Assistant.parse(kept)!!
        assertEquals(listOf("b"), T3Assistant.unreadIds(parsed.chat))
        assertEquals(1, parsed.unread)
        assertTrue(kept.contains("\"requests\""))
        assertEquals(body, T3Assistant.withRead(body, setOf("x")))
        assertEquals(body, T3Assistant.withRead(body, emptySet()))
    }

    @Test fun anInboxCopyFromBeforeTheReadDoesNotBringTheCountBack() {
        val c = chat(msg("a", 100), msg("b", 200)).copy(unread = 0)
        fun row(unread: Int, at: Long?) = AssistantInboxRow("Pip", unread, at, null, null, false, null, null, requests = 1)
        assertEquals(1, T3Assistant.unreadNow(c, row(2, 200), false))
        assertEquals(2, T3Assistant.unreadNow(c, row(1, 300), false))
        assertEquals(1, T3Assistant.unreadNow(c.copy(unread = 2), row(0, 200), false))
    }

    @Test fun aNotificationGoesOnceItsMessageWasRead() {
        val list = listOf(msg("a", 1), msg("b", 2, read = false))
        assertTrue(T3Assistant.gone("a", 10, 20, list))
        assertFalse(T3Assistant.gone("b", 10, 20, list))
        assertFalse(T3Assistant.gone("a", 30, 20, list))
    }
}
