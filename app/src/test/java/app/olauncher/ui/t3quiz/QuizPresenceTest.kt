package app.olauncher.ui.t3quiz

import app.olauncher.t3.T3CardMemory
import app.olauncher.t3.T3Option
import app.olauncher.t3.T3Progress
import app.olauncher.t3.T3ProgressAnswer
import app.olauncher.t3.T3Question
import app.olauncher.t3.T3Quiz
import app.olauncher.t3.T3Status
import app.olauncher.ui.t3quiz.QuizPresence.Verdict
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizPresenceTest {

    private val now = 1_000_000_000L

    private fun verdict(status: Int?, reason: String? = null, own: Boolean = true, refusedAt: Long = 0, since: Long = now - 5_000) =
        QuizPresence.verdict(status, reason, own, refusedAt, since, now)

    @After fun clear() = T3CardMemory.clear()

    @Test fun aQuizMissingFromTheListStaysOpenWhileTheServerStillHasIt() {
        assertEquals(Verdict.OPEN, verdict(null))
        assertEquals(Verdict.OPEN, verdict(null, own = false, refusedAt = now - 60_000))
    }

    @Test fun aQuizAnsweredOrCancelledClosesOnTheOwnersWord() {
        assertEquals(Verdict.CLOSED, verdict(409))
        assertEquals(Verdict.CLOSED, verdict(409, "already_answered"))
        assertEquals(Verdict.CLOSED, verdict(409, "not_found"))
    }

    @Test fun anotherComputersQuizIsAskedAboutTwice() {
        assertEquals(Verdict.ASK_AGAIN, verdict(409, own = false))
        assertEquals(Verdict.ASK_AGAIN, verdict(409, own = false, refusedAt = now - 3_000))
        assertEquals(Verdict.CLOSED, verdict(409, own = false, refusedAt = now - QuizPresence.ASK_AGAIN_MS))
    }

    @Test fun noAnswerOrAnotherRefusalNeverClosesIt() {
        for (status in listOf(0, 401, 404, 408, 429, 500, 502, 503)) assertEquals(Verdict.UNSURE, verdict(status))
        assertEquals(Verdict.UNSURE, verdict(409, "outdated"))
        assertEquals(Verdict.UNSURE, verdict(503, "restarting", own = false, refusedAt = now - 60_000))
    }

    @Test fun aQuizNobodyKnowsAnythingAboutForADayIsLetGo() {
        assertEquals(Verdict.CLOSED, verdict(404, since = now - QuizPresence.GIVE_UP_MS))
        assertEquals(Verdict.OPEN, verdict(null, since = now - QuizPresence.GIVE_UP_MS))
    }

    @Test fun askingIsSpacedOut() {
        assertTrue(QuizPresence.mayAsk(0, now))
        assertFalse(QuizPresence.mayAsk(now - 2_000, now))
        assertTrue(QuizPresence.mayAsk(now - QuizPresence.ASK_EVERY_MS, now))
    }

    @Test fun aClosedQuizListedAgainOpensUnlessThatListMayBeOlder() {
        assertTrue(QuizPresence.reopens(0, now))
        assertFalse(QuizPresence.reopens(now - 1_000, now))
        assertTrue(QuizPresence.reopens(now - QuizPresence.RELISTED_MS, now))
    }

    @Test fun askingNeverOverwritesNewerAnswersOnTheServer() {
        val mine = listOf(T3ProgressAnswer("a", T3Status.YOU_DECIDE))
        val theirs = listOf(T3ProgressAnswer("b", T3Status.SKIPPED))
        val server = T3Progress("x", theirs)
        assertEquals(mine, QuizPresence.answers(mine, 10, null, null))
        assertEquals(mine, QuizPresence.answers(mine, 10, server, 5))
        assertEquals(theirs, QuizPresence.answers(mine, 10, server, 20))
        assertEquals(theirs, QuizPresence.answers(emptyList(), 0, server, null))
        assertEquals(emptyList<T3ProgressAnswer>(), QuizPresence.answers(emptyList(), 0, null, null))
    }

    @Test fun aCardDoneHereComesBackWhenALaterReadStillListsIt() {
        val second = 1_000_000_000L
        T3CardMemory.finished("one", at = 0)
        T3CardMemory.listed(setOf("one", "two"), askedAt = second)
        assertEquals(setOf("one"), T3CardMemory.gone())
        T3CardMemory.listed(setOf("two"), askedAt = 60 * second)
        assertEquals(setOf("one"), T3CardMemory.gone())
        T3CardMemory.listed(setOf("one", "two"), askedAt = 60 * second)
        assertEquals(emptySet<String>(), T3CardMemory.gone())
    }

    private val pages = listOf("a", "b", "c")

    private fun open(vararg ids: String): (String) -> Boolean = { it in ids }

    @Test fun mockItUpGoesToTheNextOpenQuestion() {
        assertEquals(QuizLogic.Onward.To("b"), QuizLogic.onward(pages, "a", setOf("a"), open("a", "b", "c")))
        assertEquals(QuizLogic.Onward.To("c"), QuizLogic.onward(pages, "a", setOf("a"), open("a", "c")))
        assertEquals(QuizLogic.Onward.To("a"), QuizLogic.onward(pages, "c", setOf("c"), open("a", "c")))
        assertEquals(QuizLogic.Onward.To("c"), QuizLogic.onward(pages, "a", setOf("a", "b"), open("a", "b", "c")))
    }

    @Test fun mockItUpLeavesTheQuizWhenEveryOtherQuestionIsAnsweredOrBeingDrawn() {
        assertEquals(QuizLogic.Onward.Leave, QuizLogic.onward(pages, "a", setOf("a"), open("a")))
        assertEquals(QuizLogic.Onward.Leave, QuizLogic.onward(pages, "c", setOf("a", "c"), open("a", "c")))
        assertEquals(QuizLogic.Onward.Leave, QuizLogic.onward(listOf("a"), "a", setOf("a"), open("a")))
    }

    @Test fun anAnswerNeverLeadsToAQuestionBeingDrawn() {
        val order = listOf("b", "c", "a")
        assertEquals(QuizLogic.Onward.To("c"), QuizLogic.afterAnswer(order, "b", setOf("a"), open("c")))
        assertEquals(QuizLogic.Onward.Leave, QuizLogic.afterAnswer(order, "c", setOf("a"), open()))
        assertEquals(QuizLogic.Onward.To("b"), QuizLogic.afterAnswer(order, "c", setOf("a"), open("b")))
        assertNull(QuizLogic.afterAnswer(order, "c", emptySet(), open("b")))
        assertNull(QuizLogic.afterAnswer(order, "a", setOf("a"), open("b")))
    }

    @Test fun theNextQuizIsTheOneAfterThisOneThatCanBeAnswered() {
        val quizzes = listOf("one", "two", "three")
        assertEquals("three", QuizLogic.nextWaiting(quizzes, { it == "two" }, { true }))
        assertEquals("one", QuizLogic.nextWaiting(quizzes, { it == "three" }, { true }))
        assertEquals("one", QuizLogic.nextWaiting(quizzes, { it == "two" }, { it != "three" }))
        assertNull(QuizLogic.nextWaiting(quizzes, { it == "two" }, { false }))
        assertNull(QuizLogic.nextWaiting(listOf("two"), { it == "two" }, { true }))
        assertEquals("one", QuizLogic.nextWaiting(quizzes, { it == "gone" }, { true }))
    }

    @Test fun aQuizWithOnlyDrawingsLeftIsPassedOver() {
        assertTrue(QuizLogic.onlyDrawings(pages, setOf("a"), open("a")))
        assertFalse(QuizLogic.onlyDrawings(pages, setOf("a"), open("a", "b")))
        assertFalse(QuizLogic.onlyDrawings(pages, emptySet(), open()))
    }

    @Test fun answersOfAQuestionSentToTheBackStay() {
        fun q(id: String) = T3Question(id, id, "Which $id?", null, false, true, emptyList(), null, listOf(T3Option("x", "x", null, false, null)), null, null)
        val quiz = T3Quiz("Two", listOf(q("a"), q("b")), emptyMap(), listOf("a"), true, true, true, true)
        val drafts = mapOf("a" to QDraft(picked = listOf("x")), "b" to QDraft(custom = "mine"))
        val order = QuizLogic.toBack(QuizLogic.order(emptyList(), quiz), "a")
        assertEquals(listOf("b", "a"), QuizLogic.pages(QuizLogic.order(order, quiz), quiz, drafts).map { it.id })
        assertEquals(drafts, QuizLogic.prune(quiz, drafts))
    }
}
