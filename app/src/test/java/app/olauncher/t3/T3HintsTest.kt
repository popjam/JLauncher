package app.olauncher.t3

import app.olauncher.helper.GoosepipeUpdates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class T3HintsTest {

    private fun item(kind: T3Kind, n: Int = 0) = T3Item("$kind$n", kind, "t$n", "p", "Project", "Thread $n", "2026-12-17T00:00:00Z")

    @Test fun emptyInboxHasNoHint() {
        assertNull(T3Hints.top(emptyList()))
    }

    @Test fun mostUrgentKindWinsWithItsOwnCount() {
        val items = listOf(item(T3Kind.DONE, 1), item(T3Kind.STOPPED, 2), item(T3Kind.DONE, 3), item(T3Kind.APPROVAL, 4), item(T3Kind.QUIZ, 5), item(T3Kind.QUIZ, 6))
        assertEquals(T3Kind.QUIZ to 2, T3Hints.top(items))
        assertEquals(T3Kind.APPROVAL to 1, T3Hints.top(items.filter { it.kind != T3Kind.QUIZ }))
        assertEquals(T3Kind.STOPPED to 1, T3Hints.top(items.filter { it.kind == T3Kind.STOPPED || it.kind == T3Kind.DONE }))
        assertEquals(T3Kind.DONE to 2, T3Hints.top(items.filter { it.kind == T3Kind.DONE }))
    }

    @Test fun yesNoCountsWithQuizzesButNamesItselfWhenAlone() {
        val yesNo = listOf(item(T3Kind.YESNO, 1), item(T3Kind.YESNO, 2), item(T3Kind.APPROVAL, 3))
        assertEquals(T3Kind.YESNO to 2, T3Hints.top(yesNo))
        assertEquals(T3Kind.QUIZ to 3, T3Hints.top(yesNo + item(T3Kind.QUIZ, 4)))
    }

    @Test fun eachSoundStateHasItsOwnChannel() {
        assertEquals("t3_quiz_sound_w", T3Push.channelId(T3Kind.QUIZ, true))
        assertEquals("t3_quiz_quiet_w", T3Push.channelId(T3Kind.QUIZ, false))
        assertEquals(T3Kind.entries.size * 2, T3Kind.entries.flatMap { listOf(T3Push.channelId(it, true), T3Push.channelId(it, false)) }.toSet().size)
    }

    @Test fun goosepipeUpdatesKeepWhatTheyEndedWith() {
        val text = """{"updates":[{"name":"T3 Mod · Ultraquiz","done":11,"total":11,"percent":100,"healthText":"Finished: PC + Mac installed","lanes":[]},
            {"name":"Tama · Mail","done":1,"total":4,"percent":25}]}"""
        val updates = GoosepipeUpdates.parse(text)
        assertEquals("Finished: PC + Mac installed", updates[0].healthText)
        assertNull(updates[1].healthText)
        assertEquals(listOf(true, false), updates.map { it.finished })
    }
}
