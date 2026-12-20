package app.olauncher.ui.t3quiz

import app.olauncher.t3.T3Label
import app.olauncher.t3.T3Models
import app.olauncher.t3.T3Option
import app.olauncher.t3.T3PendingShuffle
import app.olauncher.t3.T3Pick
import app.olauncher.t3.T3Progress
import app.olauncher.t3.T3ProgressAnswer
import app.olauncher.t3.T3Question
import app.olauncher.t3.T3Quiz
import app.olauncher.t3.T3Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizKeepAnswersTest {

    private fun opt(id: String, label: String = id) = T3Option(id, label, null, false, null)

    private fun q(id: String, vararg options: T3Option, header: String = id, parent: Pair<String, String>? = null) =
        T3Question(id, header, "Which $id?", null, false, true, emptyList(), null, options.toList(), parent?.first, parent?.second)

    private fun quiz(vararg questions: T3Question) = T3Quiz("Vouchers", questions.toList(), emptyMap(), emptyList(), true, true, true, true)

    private val pay = q("pay", opt("stripe", "Stripe"), opt("cash", "Cash"), header = "Payment")
    private val email = q("email", opt("yes", "Yes"), opt("no", "No"), header = "Email")
    private val layout = q("layout", opt("big", "Big"), opt("small", "Small"), header = "Layout")
    private val till = q("till", opt("front"), opt("back"), header = "Till", parent = "pay" to "cash")

    @Test fun deferMarksTheQuestionSkippedAndTheSendCarriesTheMark() {
        val quiz = quiz(pay, email)
        val d = QuizLogic.defer(QDraft(), T3PendingShuffle.MOCKUPS, " bolder ")
        assertEquals(QStatus.SKIPPED, QuizLogic.status(pay, d))
        val answer = QuizLogic.answers(quiz, mapOf("pay" to d)).first { it.questionId == "pay" }
        assertEquals(T3Status.SKIPPED, answer.status)
        assertTrue(answer.deferredShuffle)
        assertEquals("mockups", answer.deferredKind)
        assertEquals("bolder", answer.deferredSteer)
        val json = T3Models.answerJson(answer)
        assertTrue(json.getBoolean("deferredShuffle"))
        assertEquals("mockups", json.getString("deferredKind"))
        assertEquals("bolder", json.getString("deferredSteer"))
    }

    @Test fun aDeferredQuestionInTheSendRestSetGoesAsPlainSkipped() {
        val quiz = quiz(pay)
        val d = QuizLogic.defer(QDraft(), T3PendingShuffle.SHUFFLE, null)
        val answer = QuizLogic.answers(quiz, mapOf("pay" to d), deferred = setOf("pay")).single()
        assertFalse(answer.deferredShuffle)
        assertFalse(T3Models.answerJson(answer).has("deferredShuffle"))
    }

    @Test fun answeringADeferredQuestionClearsTheMark() {
        val deferred = QuizLogic.defer(QDraft(), T3PendingShuffle.SHUFFLE, "x")
        assertNull(QuizLogic.pick(pay, deferred, "cash").deferred)
        assertNull(QuizLogic.write(pay, deferred, "my own").deferred)
        assertNull(QuizLogic.youDecide(deferred).deferred)
        assertNull(QuizLogic.addWords(pay, deferred, null, "said").deferred)
        assertEquals("x", QuizLogic.write(pay, deferred, "  ").deferredSteer)
        val picked = QuizLogic.pick(pay, deferred, "cash")
        assertEquals(QStatus.ANSWERED, QuizLogic.status(pay, picked))
        assertFalse(QuizLogic.answers(quiz(pay), mapOf("pay" to picked)).single().deferredShuffle)
    }

    @Test fun theDeferredMarkSurvivesTheDraftStore() {
        val d = QuizLogic.defer(QDraft(), T3PendingShuffle.MOCKUPS, "bolder")
        val back = QuizDraftStore.fromJson(QuizDraftStore.toJson(d)!!)
        assertEquals("mockups", back.deferred)
        assertEquals("bolder", back.deferredSteer)
    }

    @Test fun whatCountsAsProgress() {
        assertFalse(QuizLogic.hasProgress(emptyMap()))
        assertFalse(QuizLogic.hasProgress(mapOf("pay" to QuizLogic.skip(QDraft()))))
        assertFalse(QuizLogic.hasProgress(mapOf("pay" to QDraft(picked = emptyList()))))
        assertTrue(QuizLogic.hasProgress(mapOf("pay" to QuizLogic.pick(pay, QDraft(), "cash"))))
        assertTrue(QuizLogic.hasProgress(mapOf("pay" to QuizLogic.write(pay, QDraft(), "later"))))
        assertTrue(QuizLogic.hasProgress(mapOf("pay" to QDraft(notes = mapOf("cash" to "only coins")))))
        assertTrue(QuizLogic.hasProgress(mapOf("pay" to QuizLogic.youDecide(QDraft()))))
        assertTrue(QuizLogic.hasProgress(mapOf("pay" to QDraft(drawings = mapOf("big" to DrawingDraft("m1", emptyList(), listOf(T3Label(0.1, 0.1, "x")), null))))))
        assertTrue(QuizLogic.hasProgress(mapOf("pay" to QuizLogic.defer(QDraft(), T3PendingShuffle.SHUFFLE, null))))
        assertTrue(QuizLogic.hasProgress(emptyMap(), withFiles = setOf("pay")))
    }

    @Test fun progressListsWhatWasDoneWithoutPicturesOrFiles() {
        val quiz = quiz(pay, email, layout)
        val drafts = mapOf(
            "pay" to QuizLogic.write(pay, QuizLogic.pick(pay, QDraft(), "cash"), "coins"),
            "email" to QuizLogic.youDecide(QDraft()),
            "layout" to QuizLogic.withDrawing(QuizLogic.pick(layout, QDraft(), "big"), "big", DrawingDraft("m1", emptyList(), listOf(T3Label(0.5, 0.5, "here")), byteArrayOf(1))),
        )
        val p = QuizLogic.progress(quiz, drafts, withFiles = setOf("email"))
        assertEquals(listOf(
            T3ProgressAnswer("pay", T3Status.ANSWERED, listOf(T3Pick("cash")), "coins"),
            T3ProgressAnswer("email", T3Status.YOU_DECIDE, hasFiles = true),
            T3ProgressAnswer("layout", T3Status.ANSWERED, listOf(T3Pick("big")), hasDrawing = true),
        ), p)
        val json = T3Models.progressJson(p).toString()
        assertFalse(json.contains("png"))
        assertTrue(json.contains("\"hasDrawing\":true"))
        assertEquals(p, T3Models.progress(org.json.JSONObject(json)).answers)
    }

    @Test fun openQuestionsAreLeftOutOfProgressUnlessTheyHaveFiles() {
        val quiz = quiz(pay, email)
        assertEquals(emptyList<T3ProgressAnswer>(), QuizLogic.progress(quiz, emptyMap()))
        assertEquals(listOf(T3ProgressAnswer("pay", T3Status.SKIPPED, hasFiles = true)), QuizLogic.progress(quiz, emptyMap(), withFiles = setOf("pay")))
    }

    @Test fun progressComesBackAsDrafts() {
        val quiz = quiz(pay, email, layout)
        val server = T3Progress("2026-12-20T10:00:00Z", listOf(
            T3ProgressAnswer("pay", T3Status.ANSWERED, listOf(T3Pick("cash", "coins"), T3Pick("gone")), "later"),
            T3ProgressAnswer("email", T3Status.YOU_DECIDE, customAnswer = "pick one"),
            T3ProgressAnswer("layout", T3Status.SKIPPED),
            T3ProgressAnswer("nope", T3Status.SKIPPED),
        ))
        val drafts = QuizLogic.fromProgress(quiz, server)
        assertEquals(listOf("cash"), drafts["pay"]!!.picked)
        assertEquals(mapOf("cash" to "coins"), drafts["pay"]!!.notes)
        assertEquals("later", drafts["pay"]!!.custom)
        assertTrue(drafts["email"]!!.youDecide)
        assertEquals("pick one", drafts["email"]!!.custom)
        assertTrue(drafts["layout"]!!.skipped)
        assertFalse("nope" in drafts)
    }

    @Test fun prefillRule() {
        val some = T3Progress("2026-12-20T10:00:00Z", listOf(T3ProgressAnswer("pay", T3Status.SKIPPED)))
        val empty = T3Progress("2026-12-20T10:00:00Z", emptyList())
        assertFalse(QuizLogic.useServerProgress(null, null, hasLocal = false, localEditedAt = 0, localUnsent = false, sameAsLocal = false))
        assertFalse(QuizLogic.useServerProgress(empty, 10, hasLocal = false, localEditedAt = 0, localUnsent = false, sameAsLocal = false))
        assertTrue(QuizLogic.useServerProgress(some, null, hasLocal = false, localEditedAt = 0, localUnsent = false, sameAsLocal = false))
        assertTrue(QuizLogic.useServerProgress(some, 20, hasLocal = true, localEditedAt = 10, localUnsent = false, sameAsLocal = false))
        assertFalse(QuizLogic.useServerProgress(some, 20, hasLocal = true, localEditedAt = 10, localUnsent = true, sameAsLocal = false))
        assertFalse(QuizLogic.useServerProgress(some, 5, hasLocal = true, localEditedAt = 10, localUnsent = false, sameAsLocal = false))
        assertFalse(QuizLogic.useServerProgress(some, null, hasLocal = true, localEditedAt = 10, localUnsent = false, sameAsLocal = false))
        assertFalse(QuizLogic.useServerProgress(some, 20, hasLocal = true, localEditedAt = 10, localUnsent = false, sameAsLocal = true))
    }

    @Test fun answersSoFarText() {
        val quiz = quiz(pay, till, email, layout)
        val drafts = mapOf(
            "pay" to QuizLogic.write(pay, QuizLogic.tapText(pay, QuizLogic.pick(pay, QDraft(), "cash"), "cash", true), "only coins"),
            "till" to QuizLogic.youDecide(QDraft()),
            "layout" to QuizLogic.defer(QDraft(), T3PendingShuffle.MOCKUPS, "bolder"),
        )
        val text = QuizLogic.answersSoFar(quiz, drafts, files = mapOf("email" to listOf("menu.pdf")))
        assertEquals(listOf(
            "Answers to \"Vouchers\" so far:",
            "Payment: Cash [only coins]",
            "Till (after \"Cash\"): You decide",
            "Email: Attached: menu.pdf",
            "Layout: ask it again in a new quiz with the same options and new mockups (note: \"bolder\")",
        ).joinToString("\n"), text)
    }

    @Test fun answersSoFarSaysWhatIsOpenSkippedOrDrawn() {
        val quiz = quiz(pay, email, layout)
        val drafts = mapOf(
            "email" to QuizLogic.skip(QDraft()),
            "layout" to QuizLogic.withDrawing(QuizLogic.pick(layout, QDraft(), "big"), "big", DrawingDraft("m1", emptyList(), listOf(T3Label(0.5, 0.5, "here")), null)),
        )
        val lines = QuizLogic.answersSoFar(quiz, drafts).lines()
        assertEquals("Payment: not answered", lines[1])
        assertEquals("Email: skipped", lines[2])
        assertEquals("Layout: Big (drawing attached: here)", lines[3])
    }
}
