package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3QuickTest {

    private fun item(key: String, kind: T3Kind = T3Kind.DONE, at: String = "2026-12-19T10:00:00Z", iconId: String? = T3Pa.ICON_ID,
                     title: String = "Personal Assistant", thread: String = "t-$key", snoozed: String? = null) =
        T3Item(id = key, kind = kind, threadId = thread, projectId = "p", projectTitle = title, threadTitle = "Thread $key", at = at,
            requestId = if (kind == T3Kind.QUIZ) "r-$key" else null, key = key, iconId = iconId, snoozedUntil = snoozed, turnId = "turn-$key")

    private fun project(id: String, title: String, iconId: String? = null) = T3Project(id, title, iconId)

    // --- Personal Assistant ---

    @Test fun personalAssistantIsKnownByIconElseTitle() {
        assertTrue(T3Pa.isPa(T3Pa.ICON_ID, "Anything"))
        assertTrue(T3Pa.isPa("folder", " Personal Assistant "))
        assertTrue(T3Pa.isPa(null, "personal assistant"))
        assertFalse(T3Pa.isPa("jlauncher", "JLauncher"))
    }

    @Test fun theFaceIsAWholeIcon() {
        val rows = T3Pa.GRID.split("\n")
        assertEquals(11, rows.size)
        assertTrue(rows.all { it.length == 11 })
    }

    @Test fun resolveFallsBackToThePhonesFace() {
        val folder = T3Icon("folder", "Folder", emptyList(), 0, T3Pa.GRID)
        assertEquals(T3Pa.ICON_ID, T3Inbox.resolve(listOf(folder), T3Pa.ICON_ID, "Personal Assistant")?.id)
        assertEquals(T3Pa.ICON_ID, T3Inbox.resolve(listOf(folder), "folder", "Personal Assistant")?.id)
        val server = T3Icon(T3Pa.ICON_ID, "Personal Assistant", emptyList(), 1, T3Pa.GRID)
        assertEquals(1, T3Inbox.resolve(listOf(server, folder), T3Pa.ICON_ID, "Personal Assistant")?.color)
        assertEquals("folder", T3Inbox.resolve(listOf(folder), null, "Tama")?.id)
    }

    @Test fun aLockedAssistantRowShutsTheCardAndTheChat() {
        assertTrue(T3QuickRules.refuses(true, T3SideButton.CARD, requestWaits = false))
        assertTrue(T3QuickRules.refuses(true, T3SideButton.CARD, requestWaits = true))
        assertTrue(T3QuickRules.refuses(true, T3SideButton.CHAT, requestWaits = false))
        assertFalse(T3QuickRules.refuses(true, T3SideButton.CHAT, requestWaits = true))
        assertFalse(T3QuickRules.refuses(true, T3SideButton.VOICE, requestWaits = false))
        assertTrue(T3QuickRules.refuses(true, T3SideButton.OVERLAY, requestWaits = true))
        T3SideButton.entries.forEach { assertFalse(T3QuickRules.refuses(false, it, requestWaits = false)) }
    }

    // --- The side key ---

    @Test fun pressOnAnEmptyNewMessageStartsTheMic() {
        assertEquals(T3KeyAction.START_MIC, T3QuickRules.press(T3KeyState()))
    }

    @Test fun pressWhileListeningStopsAndSends() {
        assertEquals(T3KeyAction.STOP_AND_SEND, T3QuickRules.press(T3KeyState(listening = true)))
        // Even with the recorder's popup counting as something open
        assertEquals(T3KeyAction.STOP_AND_SEND, T3QuickRules.press(T3KeyState(listening = true, overlay = true)))
    }

    @Test fun pressWhileWritingOutDoesNothing() {
        assertEquals(T3KeyAction.NOTHING, T3QuickRules.press(T3KeyState(transcribing = true, mode = T3QuickMode.REPLY)))
    }

    @Test fun pressWithAMenuOpenClosesIt() {
        assertEquals(T3KeyAction.CLOSE_OVERLAY, T3QuickRules.press(T3KeyState(overlay = true, mode = T3QuickMode.REPLY)))
    }

    @Test fun pressOnAConversationStartsANewChat() {
        assertEquals(T3KeyAction.NEW_CHAT, T3QuickRules.press(T3KeyState(mode = T3QuickMode.REPLY)))
        assertEquals(T3KeyAction.NEW_CHAT, T3QuickRules.press(T3KeyState(mode = T3QuickMode.QUIZ)))
    }

    @Test fun openingTheChatThrowsTheRecordingAway() {
        assertEquals(T3ToChat.CANCEL, T3QuickRules.toChat(recording = true, writingOut = false, sendAsked = false))
        assertEquals(T3ToChat.DROP_WRITING, T3QuickRules.toChat(recording = false, writingOut = true, sendAsked = false))
        assertEquals(T3ToChat.GO, T3QuickRules.toChat(recording = false, writingOut = false, sendAsked = false))
    }

    @Test fun openingTheChatNeverDropsAMessageAlreadySent() {
        assertEquals(T3ToChat.STAY, T3QuickRules.toChat(recording = false, writingOut = true, sendAsked = true))
    }

    // --- Unread replies ---

    private val older = item("a", at = "2026-12-19T09:00:00Z")
    private val newer = item("b", at = "2026-12-19T11:00:00Z")
    private val other = item("c", at = "2026-12-19T12:00:00Z", iconId = "jlauncher", title = "JLauncher")
    private fun ms(iso: String) = java.time.Instant.parse(iso).toEpochMilli()

    @Test fun allOpensTheNewestPersonalAssistantReply() {
        val got = T3QuickRules.unread(listOf(older, other, newer), T3QuickReplies.ALL, T3QuickSeveral.NEWEST_ONLY, emptySet(), 0)
        assertEquals("b", got?.key)
    }

    @Test fun newestOnlyOpensANewMessageOnceTheNewestWasShown() {
        // The newest was shown (and read): the older unread one doesn't take its place
        val got = T3QuickRules.unread(listOf(older), T3QuickReplies.ALL, T3QuickSeveral.NEWEST_ONLY, emptySet(), ms("2026-12-19T11:00:00Z"))
        assertNull(got)
    }

    @Test fun newestFirstGoesOnToTheNext() {
        assertEquals("a", T3QuickRules.unread(listOf(older), T3QuickReplies.ALL, T3QuickSeveral.NEWEST_FIRST, emptySet(), ms("2026-12-19T11:00:00Z"))?.key)
    }

    @Test fun oldestFirst() {
        assertEquals("a", T3QuickRules.unread(listOf(newer, older), T3QuickReplies.ALL, T3QuickSeveral.OLDEST_FIRST, emptySet(), 0)?.key)
    }

    @Test fun sentHereIncludesOtherProjectsSentFromTheSheet() {
        val sent = setOf(other.threadId)
        assertEquals("c", T3QuickRules.unread(listOf(older, other), T3QuickReplies.SENT_HERE, T3QuickSeveral.NEWEST_ONLY, sent, 0)?.key)
        assertNull(T3QuickRules.unread(listOf(older, other), T3QuickReplies.PA_SENT_HERE, T3QuickSeveral.NEWEST_ONLY, sent, 0))
        assertEquals("a", T3QuickRules.unread(listOf(older, other), T3QuickReplies.PA_SENT_HERE, T3QuickSeveral.NEWEST_ONLY, setOf(older.threadId), 0)?.key)
    }

    @Test fun quizzesAndApprovalsAreNotReplies() {
        val q = item("q", kind = T3Kind.QUIZ)
        assertNull(T3QuickRules.unread(listOf(q), T3QuickReplies.ALL, T3QuickSeveral.NEWEST_ONLY, emptySet(), 0))
        assertEquals("q", T3QuickRules.waitingQuiz(listOf(q, older))?.key)
    }

    @Test fun aSnoozedQuizIsntWaiting() {
        val q = item("q", kind = T3Kind.QUIZ, snoozed = "2999-01-01T00:00:00Z")
        assertNull(T3QuickRules.waitingQuiz(listOf(q)))
    }

    @Test fun openingKeepsADraftOverAReply() {
        assertEquals(T3QuickMode.NEW, T3QuickRules.opening(draftEmpty = false, unread = older, quiz = null))
        assertEquals(T3QuickMode.REPLY, T3QuickRules.opening(draftEmpty = true, unread = older, quiz = item("q", kind = T3Kind.QUIZ)))
        assertEquals(T3QuickMode.QUIZ, T3QuickRules.opening(draftEmpty = true, unread = null, quiz = item("q", kind = T3Kind.QUIZ)))
        assertEquals(T3QuickMode.NEW, T3QuickRules.opening(draftEmpty = true, unread = null, quiz = null))
    }

    // --- The face ---

    @Test fun faceStates() {
        assertEquals(T3PaState.IDLE, T3PaStates.of(listOf(older), running = 0, sending = false))
        assertEquals(T3PaState.WORKING, T3PaStates.of(listOf(older), running = 1, sending = false))
        assertEquals(T3PaState.WORKING, T3PaStates.of(emptyList(), running = 0, sending = true))
        assertEquals(T3PaState.WAITING, T3PaStates.of(listOf(item("q", kind = T3Kind.QUIZ)), running = 1, sending = false))
        assertEquals(T3PaState.FAILED, T3PaStates.of(listOf(older, item("s", kind = T3Kind.STOPPED, at = "2026-12-19T13:00:00Z")), running = 0, sending = false))
        // Another project's stop isn't Personal Assistant's
        assertEquals(T3PaState.IDLE, T3PaStates.of(listOf(item("s", kind = T3Kind.STOPPED, iconId = "tama", title = "Tama")), running = 0, sending = false))
    }

    // --- Moving the draft, changing project ---

    @Test fun aMovedDraftKeepsItsWordsAndDropsTheMachineAndAgent() {
        val d = T3Draft(text = "hi", environmentId = "env-mac", model = T3Model("c", "opus"), size = T3Size.LARGE, quizFirst = true,
            added = listOf(T3Added("s", T3Added.Kind.SKILL, "quiz-me")))
        val moved = T3QuickRules.moved(d)
        assertEquals("hi", moved.text)
        assertNull(moved.environmentId)
        assertNull(moved.model)
        assertEquals(T3Size.LARGE, moved.size)
        assertTrue(moved.quizFirst)
        assertEquals(listOf("quiz-me"), moved.skills)
    }

    @Test fun nextProjectWrapsRound() {
        val list = listOf(project("1", "Personal Assistant", T3Pa.ICON_ID), project("2", "JLauncher", "jlauncher"), project("3", "Tama", "tama"))
        assertEquals("2", T3QuickRules.next(list, "icon:personal-assistant")?.id)
        assertEquals("1", T3QuickRules.next(list, "icon:tama")?.id)
        assertEquals("1", T3QuickRules.next(list, "icon:gone")?.id)
        assertEquals("1", T3QuickRules.home(list.reversed())?.id)
    }

    @Test fun menuItemsDependOnTheMode() {
        assertFalse(T3QuickItem.NEW_MESSAGE in T3QuickRules.menu(T3QuickMode.NEW, empty = true))
        assertTrue(T3QuickItem.NEW_MESSAGE in T3QuickRules.menu(T3QuickMode.NEW, empty = false))
        val replying = T3QuickRules.menu(T3QuickMode.REPLY, empty = true)
        assertFalse(T3QuickItem.MACHINE in replying)
        assertFalse(T3QuickItem.SIZE in replying)
        assertTrue(T3QuickItem.ADD_SCREEN in replying)
        assertTrue(T3QuickItem.NEW_MESSAGE in replying)
    }

    // --- The shared order ---

    @Test fun orderKeysMatchT3Mod() {
        assertEquals("icon:jlauncher", T3ProjectOrder.key("jlauncher", "JLauncher"))
        assertEquals("title:notes", T3ProjectOrder.key("folder", " Notes "))
        assertEquals("title:notes", T3ProjectOrder.key(null, "Notes"))
        assertEquals("title:notes", T3ProjectOrder.key("", "NOTES"))
    }

    @Test fun olderKeysAreUpgraded() {
        val list = listOf(project("1", "Notes"), project("2", "JLauncher", "jlauncher"))
        assertEquals(listOf("icon:jlauncher", "title:notes", "icon:gone"), T3ProjectOrder.upgraded(listOf("jlauncher", "notes", "icon:gone"), list))
    }

    @Test fun aDragSetsTheWholeOrderAndKeepsUnknownKeys() {
        val list = listOf(project("1", "Notes"), project("2", "JLauncher", "jlauncher"), project("3", "Tama", "tama"))
        val order = listOf("icon:mac-only", "icon:tama")
        val next = T3ProjectOrder.dragged(order, list, listOf("icon:jlauncher", "icon:tama", "title:notes"))
        assertEquals(listOf("icon:jlauncher", "icon:tama", "title:notes", "icon:mac-only"), next)
        assertEquals(listOf("2", "3", "1"), T3ProjectOrder.apply(list, next).map { it.id })
    }

    // --- Wire ---

    @Test fun sheetSendsQueueWhenThePcIsOutOfReach() {
        assertEquals(T3SendOutcome.REFUSED, T3Queue.outcome(0, queued = false))
        assertEquals(T3SendOutcome.WAIT, T3Queue.outcome(0, queued = false, unreachableWaits = true))
        assertEquals(T3SendOutcome.WAIT, T3Queue.outcome(503, queued = false, unreachableWaits = true))
        assertEquals(T3SendOutcome.REFUSED, T3Queue.outcome(404, queued = false, unreachableWaits = true))
    }

    @Test fun runningThreadsAndUserMessageAreRead() {
        val meta = T3Inbox.meta("""{"items":[],"running":[{"threadId":"t1","projectTitle":"Personal Assistant","iconId":"personal-assistant"},{"x":1}]}""")
        assertEquals(listOf("t1"), meta.running.map { it.threadId })
        val i = T3Models.item(org.json.JSONObject("""{"kind":"done","threadId":"t","turnId":"u","userMessage":"Book the MOT"}"""))
        assertEquals("Book the MOT", i?.userMessage)
        assertEquals("Book the MOT", T3ItemJson.of(i!!).optString("userMessage"))
    }

    @Test fun anOutgoingRemembersItCameFromTheSheet() {
        val o = T3Outgoing("id", reply = false, draftKey = T3QuickRules.DRAFT_KEY, title = "PA", draft = T3Draft(text = "x"), environmentId = null,
            projectId = "p", fromSheet = true)
        assertTrue(T3Outgoing.of(o.json())!!.fromSheet)
        assertFalse(T3Outgoing.of(o.copy(fromSheet = false).json())!!.fromSheet)
    }

    @Test fun pillsShowWhatIsSwitchedOn() {
        val five = listOf(T3ChatPill.FILE, T3ChatPill.PHOTO, T3ChatPill.IMAGE, T3ChatPill.SCREENSHOTS, T3ChatPill.COPY)
        assertEquals(five, T3QuickRules.pills(on = true, off = emptySet(), overApp = false))
        assertEquals(listOf(T3ChatPill.SCREEN) + five, T3QuickRules.pills(on = true, off = emptySet(), overApp = true))
        assertEquals(five - T3ChatPill.COPY, T3QuickRules.pills(on = true, off = setOf("copy", "screen"), overApp = true))
        assertTrue(T3QuickRules.pills(on = false, off = emptySet(), overApp = true).isEmpty())
        assertEquals(T3PillStyle.COLOUR, T3PillStyle.of(null))
        T3PillStyle.entries.forEach { assertEquals(it, T3PillStyle.of(it.wire)) }
    }

    @Test fun theCardKeepsTheChatsButtons() {
        val every = T3ChatPill.entries.map { it.id }.toSet()
        assertEquals(T3QuickRules.pills(on = true, off = emptySet(), overApp = true) - T3ChatPill.COPY, T3QuickRules.cardPills(on = true, off = emptySet()))
        assertEquals(listOf(T3ChatPill.SCREENSHOTS), T3QuickRules.cardPills(on = true, off = every - "screenshots"))
        assertTrue(T3QuickRules.cardPills(on = false, off = emptySet()).isEmpty())
    }

    @Test fun theSideButtonOpensWhatWasChosen() {
        T3SideButton.entries.forEach { assertEquals(it, T3QuickRules.opens(it, cardAsked = false, chatUsable = true, chatHidden = false)) }
        T3SideButton.entries.forEach { assertEquals(it, T3SideButton.of(it.wire)) }
        assertEquals(T3SideButton.OVERLAY, T3SideButton.of(null))
    }

    @Test fun theCardStandsInForAChatThatCannotOpen() {
        assertEquals(T3SideButton.CARD, T3QuickRules.opens(T3SideButton.CHAT, cardAsked = false, chatUsable = false, chatHidden = false))
        assertEquals(T3SideButton.CARD, T3QuickRules.opens(T3SideButton.CHAT, cardAsked = false, chatUsable = true, chatHidden = true))
        assertEquals(T3SideButton.VOICE, T3QuickRules.opens(T3SideButton.VOICE, cardAsked = false, chatUsable = false, chatHidden = true))
        assertEquals(T3SideButton.CARD, T3QuickRules.opens(T3SideButton.OVERLAY, cardAsked = false, chatUsable = false, chatHidden = false))
        assertEquals(T3SideButton.OVERLAY, T3QuickRules.opens(T3SideButton.OVERLAY, cardAsked = false, chatUsable = true, chatHidden = true))
        T3SideButton.entries.forEach { assertEquals(T3SideButton.CARD, T3QuickRules.opens(it, cardAsked = true, chatUsable = true, chatHidden = false)) }
    }

    @Test
    fun aPressInAnOpenChatRecordsThenSends() {
        assertEquals(T3KeyAction.START_MIC, T3QuickRules.chatPress(false, false, false, false))
        assertEquals(T3KeyAction.STOP_AND_SEND, T3QuickRules.chatPress(true, false, false, false))
        assertEquals(T3KeyAction.STOP_AND_SEND, T3QuickRules.chatPress(true, false, true, false))
        assertEquals(T3KeyAction.NOTHING, T3QuickRules.chatPress(false, true, false, false))
        assertEquals(T3KeyAction.NOTHING, T3QuickRules.chatPress(false, false, true, false))
        assertEquals(T3KeyAction.CLOSE_OVERLAY, T3QuickRules.chatPress(false, false, false, true))
    }

    @Test
    fun holdingHomeIsTheSideButtonSetToGlassChat() {
        T3SideButton.entries.forEach {
            assertEquals(T3SideButton.GLASS, T3QuickRules.asked(it, held = true, bubble = false))
            assertEquals(it, T3QuickRules.asked(it, held = false, bubble = false))
        }
        assertEquals(T3SideButton.CARD, T3QuickRules.opens(T3SideButton.GLASS, false, chatUsable = true, chatHidden = true))
    }
}
