package app.olauncher.ui.t3quiz

import app.olauncher.t3.T3Fill
import app.olauncher.t3.T3Label
import app.olauncher.t3.T3Option
import app.olauncher.t3.T3Question
import app.olauncher.t3.T3Quiz
import app.olauncher.t3.T3Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizLogicTest {

    private fun opt(id: String, label: String = id, rec: Boolean = false, mockup: String? = null) = T3Option(id, label, null, rec, mockup)

    private fun q(id: String, vararg options: T3Option, multi: Boolean = false, pre: List<String> = emptyList()) =
        T3Question(id, id, "Which $id?", null, multi, true, pre, null, options.toList())

    private fun quiz(vararg questions: T3Question, pending: List<String> = emptyList()) =
        T3Quiz("Vouchers", questions.toList(), emptyMap(), pending, true, true, true, true)

    private val pay = q("pay", opt("stripe", rec = true), opt("cash"))
    private val email = q("email", opt("yes"), opt("no"))
    private val layout = q("layout", opt("big", mockup = "m1"), opt("small", mockup = "m2"))
    private val long = q("long", opt("a", "An option label that is far too long for a row"), opt("b"))
    private val many = q("many", opt("x"), opt("y"), multi = true)

    @Test fun everyQuestionHasItsOwnPage() {
        val quiz = quiz(pay, email, layout, long, many)
        val pages = QuizLogic.pages(listOf("pay", "email", "layout", "long", "many"), quiz)
        assertEquals(listOf("pay", "email", "layout", "long", "many").map { QPage(it) }, pages)
    }

    @Test fun shuffleMovesTheQuestionToTheBack() {
        val quiz = quiz(pay, email, layout)
        val order = QuizLogic.toBack(listOf("pay", "email", "layout"), "pay")
        assertEquals(listOf("email", "layout", "pay"), order)
        assertEquals(listOf(QPage("email"), QPage("layout"), QPage("pay")), QuizLogic.pages(order, quiz))
    }

    @Test fun afterAnAnswerThePagesGoToTheNextQuestionOrFromTheLastToTheFirstOpen() {
        val quiz = quiz(pay, email, layout)
        val order = listOf("pay", "email", "layout")
        val open = emptyMap<String, QDraft>()
        assertEquals("email", QuizLogic.after(quiz, open, order, "pay"))
        // the last one answered while the first is still open: back to it
        val drafts = mapOf("email" to QuizLogic.toggle(email, QDraft(), "no", true), "layout" to QuizLogic.toggle(layout, QDraft(), "big", true))
        assertEquals("pay", QuizLogic.after(quiz, drafts, order, "layout"))
        // everything answered: stay
        val all = drafts + ("pay" to QuizLogic.toggle(pay, QDraft(), "cash", true))
        assertNull(QuizLogic.after(quiz, all, order, "layout"))
        // the last question still open itself: stay too
        assertNull(QuizLogic.after(quiz, open, listOf("pay"), "pay"))
    }

    @Test fun anOwnAnswerOnAnyQuestionCountsAsAnswered() {
        val d = QuizLogic.ownAnswer(QDraft(), "PayPal")
        assertEquals(QStatus.ANSWERED, QuizLogic.status(many, d))
        assertEquals(emptyList<String>(), QuizLogic.picks(many, d))
    }

    @Test fun orderKeepsWhatIsKnownAndAppendsNewQuestions() {
        val quiz = quiz(pay, email, layout)
        assertEquals(listOf("email", "pay", "layout"), QuizLogic.order(listOf("email", "gone", "pay"), quiz))
    }

    @Test fun tappingPicksOneAndTappingAgainUnpicks() {
        var d = QDraft()
        d = QuizLogic.toggle(pay, d, "stripe", true)
        assertEquals(listOf("stripe"), QuizLogic.picks(pay, d))
        d = QuizLogic.toggle(pay, d, "cash", true)
        assertEquals(listOf("cash"), QuizLogic.picks(pay, d))
        d = QuizLogic.toggle(pay, d, "cash", true)
        assertEquals(QStatus.OPEN, QuizLogic.status(pay, d))
    }

    @Test fun multiSelectTapsToggleEachOption() {
        var d = QuizLogic.toggle(many, QDraft(), "x", false)
        d = QuizLogic.toggle(many, d, "y", false)
        assertEquals(listOf("x", "y"), QuizLogic.picks(many, d))
        d = QuizLogic.toggle(many, d, "x", false)
        assertEquals(listOf("y"), QuizLogic.picks(many, d))
    }

    @Test fun preselectedOptionsCountUntilTheUserTaps() {
        val preset = q("p", opt("a"), opt("b"), pre = listOf("b"))
        assertEquals(QStatus.ANSWERED, QuizLogic.status(preset, QDraft()))
        assertEquals(listOf("b"), QuizLogic.picks(preset, QDraft()))
        assertEquals(listOf("a"), QuizLogic.picks(preset, QuizLogic.toggle(preset, QDraft(), "a", true)))
    }

    @Test fun aNoteBelongsToThePickAndTextTypedFirstBecomesItsNote() {
        var d = QuizLogic.writeNote(pay, QDraft(), "cash only on Fridays", true)
        assertEquals(QStatus.ANSWERED, QuizLogic.status(pay, d))
        d = QuizLogic.toggle(pay, d, "cash", true)
        assertNull(d.custom)
        assertEquals("cash only on Fridays", d.notes["cash"])
        d = QuizLogic.writeNote(pay, d, "changed", true)
        assertEquals("changed", d.notes["cash"])
    }

    @Test fun anOwnAnswerReplacesThePicksAndClearingItBringsThemBack() {
        var d = QuizLogic.toggle(pay, QDraft(), "stripe", true)
        d = QuizLogic.ownAnswer(d, "PayPal")
        assertEquals(emptyList<String>(), QuizLogic.picks(pay, d))
        val a = QuizLogic.answers(quiz(pay), mapOf("pay" to d)).single()
        assertEquals(T3Status.ANSWERED, a.status)
        assertEquals("PayPal", a.customAnswer)
        assertTrue(a.picks.isEmpty())
        d = QuizLogic.ownAnswer(d, "")
        assertEquals(listOf("stripe"), QuizLogic.picks(pay, d))
    }

    @Test fun youDecideAndSkipAreAnswers() {
        val quiz = quiz(pay, email)
        var drafts = mapOf("pay" to QuizLogic.youDecide(QDraft()))
        assertFalse(QuizLogic.readyToSend(quiz, drafts, emptyList()))
        // Ending the round past the last question sends the open one as skipped, but never mid-shuffle.
        assertTrue(QuizLogic.readyToSend(quiz, drafts, emptyList(), skipOpen = true))
        assertFalse(QuizLogic.readyToSend(quiz, drafts, listOf("pay"), skipOpen = true))
        assertEquals(T3Status.SKIPPED, QuizLogic.answers(quiz, drafts)[1].status)
        drafts = drafts + ("email" to QuizLogic.skip(QDraft()))
        assertTrue(QuizLogic.readyToSend(quiz, drafts, emptyList()))
        val a = QuizLogic.answers(quiz, drafts)
        assertEquals(listOf(T3Status.YOU_DECIDE, T3Status.SKIPPED), a.map { it.status })
    }

    @Test fun nothingSendsWhileAShuffleIsStillBeingMade() {
        val quiz = quiz(pay, email)
        val drafts = mapOf("pay" to QuizLogic.toggle(pay, QDraft(), "stripe", true), "email" to QuizLogic.toggle(email, QDraft(), "no", true))
        assertTrue(QuizLogic.readyToSend(quiz, drafts, emptyList()))
        assertFalse(QuizLogic.readyToSend(quiz, drafts, listOf("pay")))
    }

    @Test fun anOpenQuestionBlocksTheSend() {
        val quiz = quiz(pay, email)
        val drafts = mapOf("pay" to QuizLogic.toggle(pay, QDraft(), "stripe", true))
        assertFalse(QuizLogic.readyToSend(quiz, drafts, emptyList()))
        assertEquals("email", QuizLogic.nextOpen(quiz, drafts, listOf("email", "pay")))
    }

    @Test fun fillTheRestWithRecommendedLeavesQuestionsWithoutAStarOpen() {
        val quiz = quiz(pay, email)
        val done = QuizLogic.fillTheRest(quiz, mapOf("email" to QuizLogic.toggle(email, QDraft(), "no", true)), T3Fill.RECOMMENDED)
        assertEquals(listOf("stripe"), QuizLogic.picks(pay, done.getValue("pay")))
        assertEquals(T3Fill.RECOMMENDED, done.getValue("pay").fill)
        // answered already: untouched, no fill mark
        assertNull(done.getValue("email").fill)
        val stillOpen = QuizLogic.fillTheRest(quiz(email), emptyMap(), T3Fill.RECOMMENDED)
        assertEquals(QStatus.OPEN, QuizLogic.status(email, stillOpen["email"] ?: QDraft()))
    }

    @Test fun fillTheRestWithYouDecide() {
        val quiz = quiz(pay, email)
        val done = QuizLogic.fillTheRest(quiz, mapOf("pay" to QuizLogic.toggle(pay, QDraft(), "cash", true)), T3Fill.YOU_DECIDE)
        assertEquals(QStatus.ANSWERED, QuizLogic.status(pay, done.getValue("pay")))
        assertEquals(QStatus.YOU_DECIDE, QuizLogic.status(email, done.getValue("email")))
        assertTrue(QuizLogic.readyToSend(quiz, done, emptyList()))
        val a = QuizLogic.answers(quiz, done)
        assertEquals(T3Fill.YOU_DECIDE, a[1].fillTheRest)
        assertNull(a[0].fillTheRest)
    }

    @Test fun answersCarryNotesAndDrawingsInQuizOrder() {
        val quiz = quiz(layout, pay)
        var d = QuizLogic.noteOn(layout, QDraft(), "big", "bigger text", true)
        d = QuizLogic.withDrawing(d, "big", DrawingDraft("m1", listOf(Stroke(floatArrayOf(0.1f, 0.5f), floatArrayOf(0.1f, 0.5f))), listOf(T3Label(0.25, 0.75, "here")), byteArrayOf(1, 2, 3)))
        val a = QuizLogic.answers(quiz, mapOf("pay" to QuizLogic.skip(QDraft()), "layout" to d))
        assertEquals(listOf("layout", "pay"), a.map { it.questionId })
        val first = a[0]
        assertEquals("big", first.picks.single().optionId)
        assertEquals("bigger text", first.picks.single().note)
        val drawing = first.drawings.single()
        assertEquals("m1", drawing.mockupId)
        assertEquals("AQID", drawing.png)
        assertEquals(0.25, drawing.labels.single().x, 0.0)
    }

    @Test fun anEmptyDrawingIsRemoved() {
        val d = QuizLogic.withDrawing(QDraft(), "big", DrawingDraft("m1", listOf(Stroke(floatArrayOf(0f), floatArrayOf(0f))), emptyList(), byteArrayOf(1)))
        assertEquals(QStatus.ANSWERED, QuizLogic.status(layout, d))
        val cleared = QuizLogic.withDrawing(d, "big", DrawingDraft("m1", emptyList(), emptyList(), null))
        assertEquals(QStatus.OPEN, QuizLogic.status(layout, cleared))
    }

    @Test fun anOpenQuestionGoesOutAsSkipped() {
        val a = QuizLogic.answers(quiz(pay), emptyMap()).single()
        assertEquals(T3Status.SKIPPED, a.status)
        assertTrue(a.picks.isEmpty())
    }

    @Test fun youDecideWithATextCarriesItAsTheCustomAnswer() {
        val d = QuizLogic.youDecide(QuizLogic.toggle(pay, QDraft(), "stripe", true), "  whatever is cheapest ")
        assertEquals(QStatus.YOU_DECIDE, QuizLogic.status(pay, d))
        val answer = QuizLogic.answers(quiz(pay), mapOf("pay" to d)).single()
        assertEquals(T3Status.YOU_DECIDE, answer.status)
        assertEquals("whatever is cheapest", answer.customAnswer)
        assertNull(QuizLogic.answers(quiz(pay), mapOf("pay" to QuizLogic.youDecide(QDraft()))).single().customAnswer)
    }

    // --- Typed text always goes out ---

    @Test fun textTypedWithNothingPickedIsTheOwnAnswer() {
        val d = QuizLogic.commitTyped(pay, QDraft(), "  PayPal ", true)
        assertEquals(QStatus.ANSWERED, QuizLogic.status(pay, d))
        val a = QuizLogic.answers(quiz(pay), mapOf("pay" to d)).single()
        assertEquals("PayPal", a.customAnswer)
        assertTrue(a.picks.isEmpty())
        assertEquals("PayPal", QuizLogic.boxHolds(pay, d))
    }

    @Test fun textTypedWithOnePickIsItsNote() {
        var d = QuizLogic.toggle(pay, QDraft(), "cash", true)
        d = QuizLogic.commitTyped(pay, d, "only on Fridays", true)
        val a = QuizLogic.answers(quiz(pay), mapOf("pay" to d)).single()
        assertEquals("cash", a.picks.single().optionId)
        assertEquals("only on Fridays", a.picks.single().note)
        assertNull(a.customAnswer)
        // more text later is added to the note, not lost
        d = QuizLogic.commitTyped(pay, d, "and Saturdays", true)
        assertEquals("only on Fridays\nand Saturdays", d.notes["cash"])
    }

    @Test fun textTypedWithTicksInAMultiSelectGoesAsItsOwnAnswerNextToThem() {
        var d = QuizLogic.toggle(many, QDraft(), "x", true)
        d = QuizLogic.toggle(many, d, "y", true)
        d = QuizLogic.commitTyped(many, d, "and z", true)
        val a = QuizLogic.answers(quiz(many), mapOf("many" to d)).single()
        assertEquals(listOf("x", "y"), a.picks.map { it.optionId })
        assertTrue(a.picks.all { it.note == null })
        assertEquals("and z", a.customAnswer)
        assertEquals("and z", QuizLogic.boxHolds(many, d))
        // ticking another keeps it
        d = QuizLogic.toggle(many, QuizLogic.toggle(many, d, "x", true), "x", true)
        assertEquals("and z", QuizLogic.answers(quiz(many), mapOf("many" to d)).single().customAnswer)
        // an own answer typed before ticking stays separate too
        val first = QuizLogic.toggle(many, QuizLogic.commitTyped(many, QDraft(), "mine", true), "x", true)
        assertEquals(listOf("x"), QuizLogic.picks(many, first))
        assertEquals("mine", QuizLogic.answers(quiz(many), mapOf("many" to first)).single().customAnswer)
    }

    @Test fun clearingTheBoxLetsTheOwnAnswerGo() {
        val d = QuizLogic.commitTyped(pay, QDraft(), "PayPal", true)
        val cleared = QuizLogic.commitTyped(pay, d, "", true)
        assertEquals(QStatus.OPEN, QuizLogic.status(pay, cleared))
        // a blank box never touches a pick
        val picked = QuizLogic.toggle(pay, QDraft(), "cash", true)
        assertEquals(picked, QuizLogic.commitTyped(pay, picked, "  ", true))
    }

    @Test fun textTypedOnASkippedQuestionAnswersIt() {
        val d = QuizLogic.commitTyped(pay, QuizLogic.skip(QDraft()), "PayPal", true)
        assertEquals(QStatus.ANSWERED, QuizLogic.status(pay, d))
    }

    @Test fun textTypedAfterYouDecideIsItsNote() {
        val d = QuizLogic.commitTyped(pay, QuizLogic.youDecide(QDraft()), "cheapest", true)
        val a = QuizLogic.answers(quiz(pay), mapOf("pay" to d)).single()
        assertEquals(T3Status.YOU_DECIDE, a.status)
        assertEquals("cheapest", a.customAnswer)
    }
}
