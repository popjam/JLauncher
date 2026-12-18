package app.olauncher.ui.t3quiz

import app.olauncher.t3.T3Fill
import app.olauncher.t3.T3Label
import app.olauncher.t3.T3Option
import app.olauncher.t3.T3OptionSet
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

    private fun q(id: String, vararg options: T3Option, multi: Boolean = false, pre: List<String> = emptyList(), parent: Pair<String, String>? = null) =
        T3Question(id, id, "Which $id?", null, multi, true, pre, null, options.toList(), parent?.first, parent?.second)

    private fun quiz(vararg questions: T3Question, pending: List<String> = emptyList(), history: Map<String, List<T3OptionSet>> = emptyMap()) =
        T3Quiz("Vouchers", questions.toList(), emptyMap(), pending, true, true, true, true, shuffleHistory = history)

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
        val drafts = mapOf("email" to QuizLogic.pick(email, QDraft(), "no"), "layout" to QuizLogic.pick(layout, QDraft(), "big"))
        assertEquals("pay", QuizLogic.after(quiz, drafts, order, "layout"))
        // everything answered: stay
        val all = drafts + ("pay" to QuizLogic.pick(pay, QDraft(), "cash"))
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

    @Test fun theTickMarkTicksAndUnticks() {
        var d = QDraft()
        d = QuizLogic.toggle(pay, d, "stripe")
        assertEquals(listOf("stripe"), QuizLogic.picks(pay, d))
        d = QuizLogic.toggle(pay, d, "cash")
        assertEquals(listOf("cash"), QuizLogic.picks(pay, d))
        d = QuizLogic.toggle(pay, d, "cash")
        assertEquals(QStatus.OPEN, QuizLogic.status(pay, d))
    }

    @Test fun multiSelectTicksToggleEachOption() {
        var d = QuizLogic.toggle(many, QDraft(), "x")
        d = QuizLogic.toggle(many, d, "y")
        assertEquals(listOf("x", "y"), QuizLogic.picks(many, d))
        d = QuizLogic.toggle(many, d, "x")
        assertEquals(listOf("y"), QuizLogic.picks(many, d))
    }

    @Test fun preselectedOptionsCountUntilTheUserTaps() {
        val preset = q("p", opt("a"), opt("b"), pre = listOf("b"))
        assertEquals(QStatus.ANSWERED, QuizLogic.status(preset, QDraft()))
        assertEquals(listOf("b"), QuizLogic.picks(preset, QDraft()))
        assertEquals(listOf("a"), QuizLogic.picks(preset, QuizLogic.pick(preset, QDraft(), "a")))
    }

    // --- Taps and the box (resolution 3) ---

    @Test fun tappingAnUntickedOptionTicksItAndTheBoxStaysOnTheOwnAnswer() {
        val d = QuizLogic.tapText(pay, QDraft(), "cash", notesOn = true)
        assertEquals(listOf("cash"), QuizLogic.picks(pay, d))
        assertNull(QuizLogic.boxTarget(pay, d))
    }

    @Test fun tappingATickedOptionsTextPointsTheBoxAtItsNoteAndAgainBack() {
        var d = QuizLogic.tapText(many, QDraft(), "x", true)
        d = QuizLogic.tapText(many, d, "y", true)
        d = QuizLogic.tapText(many, d, "x", true)
        assertEquals("x", QuizLogic.boxTarget(many, d))
        assertEquals(listOf("x", "y"), QuizLogic.picks(many, d))
        d = QuizLogic.write(many, d, "bigger")
        assertEquals("bigger", d.notes["x"])
        assertEquals("bigger", QuizLogic.boxText(many, d))
        // the other ticked option: the box moves to it
        d = QuizLogic.tapText(many, d, "y", true)
        assertEquals("y", QuizLogic.boxTarget(many, d))
        assertEquals("", QuizLogic.boxText(many, d))
        // again: back to the own answer
        d = QuizLogic.tapText(many, d, "y", true)
        assertNull(QuizLogic.boxTarget(many, d))
        assertEquals(listOf("x", "y"), QuizLogic.picks(many, d))
    }

    @Test fun tappingTheQuestionOrEmptySpacePointsTheBoxBack() {
        var d = QuizLogic.tapText(pay, QuizLogic.tapText(pay, QDraft(), "cash", true), "cash", true)
        assertEquals("cash", QuizLogic.boxTarget(pay, d))
        d = QuizLogic.boxToOwn(d)
        assertNull(QuizLogic.boxTarget(pay, d))
        assertEquals(listOf("cash"), QuizLogic.picks(pay, d))
    }

    @Test fun untickingTheOptionTheBoxWritesPointsItBackAndItsNoteStopsGoingOut() {
        var d = QuizLogic.tapText(pay, QuizLogic.tapText(pay, QDraft(), "cash", true), "cash", true)
        d = QuizLogic.write(pay, d, "Fridays")
        d = QuizLogic.toggle(pay, d, "cash")
        assertNull(QuizLogic.boxTarget(pay, d))
        assertEquals(QStatus.OPEN, QuizLogic.status(pay, d))
        assertEquals(T3Status.SKIPPED, QuizLogic.answers(quiz(pay), mapOf("pay" to d)).single().status)
    }

    @Test fun withoutNotesATapOnATickedOptionUnticksIt() {
        val d = QuizLogic.tapText(pay, QuizLogic.tapText(pay, QDraft(), "cash", false), "cash", false)
        assertEquals(QStatus.OPEN, QuizLogic.status(pay, d))
    }

    @Test fun aSinglePickMovesOnOnlyWhenNewAndTheBoxIsEmpty() {
        val before = QDraft()
        val picked = QuizLogic.tapText(pay, before, "cash", true)
        assertTrue(QuizLogic.advancesOnTap(pay, before, picked))
        // the same pick again (pointing the box at its note) doesn't
        assertFalse(QuizLogic.advancesOnTap(pay, picked, QuizLogic.tapText(pay, picked, "cash", true)))
        // something typed in the box: the user is still answering
        val typed = QuizLogic.write(pay, QDraft(), "PayPal")
        assertFalse(QuizLogic.advancesOnTap(pay, typed, QuizLogic.tapText(pay, typed, "cash", true)))
        // multi-select never does
        assertFalse(QuizLogic.advancesOnTap(many, QDraft(), QuizLogic.tapText(many, QDraft(), "x", true)))
        // unticking never does
        assertFalse(QuizLogic.advancesOnTap(pay, picked, QuizLogic.toggle(pay, picked, "cash")))
    }

    @Test fun textTypedBeforeTickingStaysTheOwnAnswerAndGoesOut() {
        var d = QuizLogic.write(pay, QDraft(), "  PayPal ")
        d = QuizLogic.tapText(pay, d, "cash", true)
        val a = QuizLogic.answers(quiz(pay), mapOf("pay" to d)).single()
        assertEquals(T3Status.ANSWERED, a.status)
        assertEquals("cash", a.picks.single().optionId)
        assertNull(a.picks.single().note)
        assertEquals("PayPal", a.customAnswer)
        // picking another (single-select) keeps it too
        d = QuizLogic.tapText(pay, d, "stripe", true)
        assertEquals("PayPal", QuizLogic.answers(quiz(pay), mapOf("pay" to d)).single().customAnswer)
    }

    @Test fun textTypedWithNothingPickedIsTheOwnAnswer() {
        val d = QuizLogic.write(pay, QDraft(), "PayPal")
        assertEquals(QStatus.ANSWERED, QuizLogic.status(pay, d))
        val a = QuizLogic.answers(quiz(pay), mapOf("pay" to d)).single()
        assertEquals("PayPal", a.customAnswer)
        assertTrue(a.picks.isEmpty())
        assertEquals("PayPal", QuizLogic.boxText(pay, d))
    }

    @Test fun ownAnswerAndNotesGoOutTogether() {
        var d = QuizLogic.tapText(many, QDraft(), "x", true)
        d = QuizLogic.write(many, d, "and z")
        d = QuizLogic.tapText(many, d, "x", true)
        d = QuizLogic.write(many, d, "bigger")
        val a = QuizLogic.answers(quiz(many), mapOf("many" to d)).single()
        assertEquals("and z", a.customAnswer)
        assertEquals("bigger", a.picks.single().note)
    }

    @Test fun clearingTheBoxLetsTheOwnAnswerGo() {
        val d = QuizLogic.write(pay, QDraft(), "PayPal")
        assertEquals(QStatus.OPEN, QuizLogic.status(pay, QuizLogic.write(pay, d, "")))
        // a blank box never touches a pick
        val picked = QuizLogic.pick(pay, QDraft(), "cash")
        assertEquals(listOf("cash"), QuizLogic.picks(pay, QuizLogic.write(pay, picked, "")))
    }

    @Test fun textTypedOnASkippedQuestionAnswersIt() {
        val d = QuizLogic.write(pay, QuizLogic.skip(QDraft()), "PayPal")
        assertEquals(QStatus.ANSWERED, QuizLogic.status(pay, d))
    }

    @Test fun textTypedAfterYouDecideIsItsNote() {
        val d = QuizLogic.write(pay, QuizLogic.youDecide(QDraft()), "cheapest")
        val a = QuizLogic.answers(quiz(pay), mapOf("pay" to d)).single()
        assertEquals(T3Status.YOU_DECIDE, a.status)
        assertEquals("cheapest", a.customAnswer)
    }

    @Test fun youDecideTakesTheBoxsOwnAnswerAsItsNote() {
        val d = QuizLogic.youDecide(QuizLogic.write(pay, QuizLogic.pick(pay, QDraft(), "stripe"), " whatever is cheapest "))
        assertEquals(QStatus.YOU_DECIDE, QuizLogic.status(pay, d))
        val answer = QuizLogic.answers(quiz(pay), mapOf("pay" to d)).single()
        assertEquals(T3Status.YOU_DECIDE, answer.status)
        assertEquals("whatever is cheapest", answer.customAnswer)
        assertNull(QuizLogic.answers(quiz(pay), mapOf("pay" to QuizLogic.youDecide(QDraft()))).single().customAnswer)
    }

    // --- Sending ---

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
        val drafts = mapOf("pay" to QuizLogic.pick(pay, QDraft(), "stripe"), "email" to QuizLogic.pick(email, QDraft(), "no"))
        assertTrue(QuizLogic.readyToSend(quiz, drafts, emptyList()))
        assertFalse(QuizLogic.readyToSend(quiz, drafts, listOf("pay")))
    }

    @Test fun sendRestNowSendsAnUnfinishedShuffleAsSkipped() {
        val quiz = quiz(pay, email)
        val drafts = mapOf("pay" to QuizLogic.pick(pay, QDraft(), "stripe"), "email" to QuizLogic.pick(email, QDraft(), "no"))
        assertTrue(QuizLogic.readyToSend(quiz, drafts, listOf("pay"), skipOpen = true, sendRest = true))
        // the shuffled question counts as dealt with even when nothing was picked on it
        assertTrue(QuizLogic.readyToSend(quiz, mapOf("email" to drafts.getValue("email")), listOf("pay"), sendRest = true))
        val a = QuizLogic.answers(quiz, drafts, deferred = setOf("pay"))
        assertEquals(T3Status.SKIPPED, a[0].status)
        assertTrue(a[0].picks.isEmpty())
        assertEquals(T3Status.ANSWERED, a[1].status)
    }

    @Test fun anOpenQuestionBlocksTheSend() {
        val quiz = quiz(pay, email)
        val drafts = mapOf("pay" to QuizLogic.pick(pay, QDraft(), "stripe"))
        assertFalse(QuizLogic.readyToSend(quiz, drafts, emptyList()))
        assertEquals("email", QuizLogic.nextOpen(quiz, drafts, listOf("email", "pay")))
    }

    @Test fun fillTheRestWithRecommendedLeavesQuestionsWithoutAStarOpen() {
        val quiz = quiz(pay, email)
        val done = QuizLogic.fillTheRest(quiz, mapOf("email" to QuizLogic.pick(email, QDraft(), "no")), T3Fill.RECOMMENDED)
        assertEquals(listOf("stripe"), QuizLogic.picks(pay, done.getValue("pay")))
        assertEquals(T3Fill.RECOMMENDED, done.getValue("pay").fill)
        // answered already: untouched, no fill mark
        assertNull(done.getValue("email").fill)
        val stillOpen = QuizLogic.fillTheRest(quiz(email), emptyMap(), T3Fill.RECOMMENDED)
        assertEquals(QStatus.OPEN, QuizLogic.status(email, stillOpen["email"] ?: QDraft()))
    }

    @Test fun fillTheRestWithYouDecide() {
        val quiz = quiz(pay, email)
        val done = QuizLogic.fillTheRest(quiz, mapOf("pay" to QuizLogic.pick(pay, QDraft(), "cash")), T3Fill.YOU_DECIDE)
        assertEquals(QStatus.ANSWERED, QuizLogic.status(pay, done.getValue("pay")))
        assertEquals(QStatus.YOU_DECIDE, QuizLogic.status(email, done.getValue("email")))
        assertTrue(QuizLogic.readyToSend(quiz, done, emptyList()))
        val a = QuizLogic.answers(quiz, done)
        assertEquals(T3Fill.YOU_DECIDE, a[1].fillTheRest)
        assertNull(a[0].fillTheRest)
    }

    @Test fun answersCarryNotesAndDrawingsInQuizOrder() {
        val quiz = quiz(layout, pay)
        var d = QuizLogic.tapText(layout, QuizLogic.tapText(layout, QDraft(), "big", true), "big", true)
        d = QuizLogic.write(layout, d, "bigger text")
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

    // --- Picks across a shuffle's lists ---

    private val shuffled = q("pay", opt("s1a"), opt("s1b"))
    private val payHistory = mapOf("pay" to listOf(T3OptionSet(0, listOf(opt("stripe"), opt("cash")))))

    @Test fun picksFromAnEarlierListCountAndCarryOver() {
        val quiz = quiz(shuffled, history = payHistory)
        val all = QuizLogic.answerable(quiz, shuffled)
        assertEquals(listOf("stripe", "cash", "s1a", "s1b"), all.options.map { it.id })
        // ticked on the first list, still ticked on the new one's page and sent
        val d = QuizLogic.pick(all, QDraft(), "cash")
        assertEquals(listOf("cash"), QuizLogic.picks(all, d))
        assertEquals(QStatus.ANSWERED, QuizLogic.status(quiz, shuffled, d))
        assertEquals("cash", QuizLogic.answers(quiz, mapOf("pay" to d)).single().picks.single().optionId)
    }

    @Test fun theBoxLeavesANoteWhoseOptionIsNotOnTheListShown() {
        val quiz = quiz(q("pay", opt("s1a"), opt("s1b"), multi = true), history = payHistory)
        val all = QuizLogic.answerable(quiz, quiz.questions.single())
        var d = QuizLogic.pick(all, QDraft(), "cash")
        d = QuizLogic.tapText(all, d, "cash", notesOn = true)
        d = QuizLogic.write(all, d, "at the visit")
        // On the first list it writes the note; on the new list (cash isn't there) the own answer, the note kept
        assertEquals("cash", QuizLogic.boxTargetShown(all, d, listOf("stripe", "cash")))
        assertNull(QuizLogic.boxTargetShown(all, d, listOf("s1a", "s1b")))
        assertEquals("at the visit", QuizLogic.boxToOwn(d).notes["cash"])
        assertNull(QuizLogic.boxTarget(all, QuizLogic.boxToOwn(d)))
    }

    @Test fun singleSelectIsOnePickAcrossEveryList() {
        val quiz = quiz(shuffled, history = payHistory)
        val all = QuizLogic.answerable(quiz, shuffled)
        var d = QuizLogic.pick(all, QDraft(), "cash")
        d = QuizLogic.pick(all, d, "s1b")
        assertEquals(listOf("s1b"), QuizLogic.picks(all, d))
        val multi = q("m", opt("n1"), multi = true)
        val mq = quiz(multi, history = mapOf("m" to listOf(T3OptionSet(0, listOf(opt("o1"))))))
        val mall = QuizLogic.answerable(mq, multi)
        assertEquals(listOf("o1", "n1"), QuizLogic.picks(mall, QuizLogic.pick(mall, QuizLogic.pick(mall, QDraft(), "o1"), "n1")))
    }

    // --- Follow-ups ---

    private val where = q("where", opt("desk"), opt("room"), parent = "pay" to "cash")
    private val card = q("card", opt("visa"), opt("amex"), parent = "pay" to "stripe")

    @Test fun aFollowUpShowsRightAfterItsParentOnlyWhileItsOptionIsTicked() {
        val quiz = quiz(pay, where, email)
        val order = QuizLogic.order(emptyList(), quiz)
        assertEquals(listOf("pay", "email"), order)
        assertEquals(listOf("pay", "email"), QuizLogic.pages(order, quiz).map { it.id })
        val ticked = mapOf("pay" to QuizLogic.pick(pay, QDraft(), "cash"))
        assertEquals(listOf("pay", "where", "email"), QuizLogic.pages(order, quiz, ticked).map { it.id })
        // the pick moves on to it
        assertEquals("where", QuizLogic.after(quiz, ticked, order, "pay"))
        // off: never shown
        assertEquals(listOf("pay", "email"), QuizLogic.pages(order, quiz, ticked, followUps = false).map { it.id })
    }

    @Test fun severalFollowUpsComeInTheParentsOptionOrder() {
        val many = q("pay", opt("stripe"), opt("cash"), multi = true)
        val quiz = quiz(many, where, card, email)
        val both = mapOf("pay" to QuizLogic.pick(many, QuizLogic.pick(many, QDraft(), "cash"), "stripe"))
        assertEquals(listOf("pay", "card", "where", "email"), QuizLogic.pages(QuizLogic.order(emptyList(), quiz), quiz, both).map { it.id })
    }

    @Test fun untickingTheOptionDropsTheFollowUpAndItsAnswer() {
        val quiz = quiz(pay, where, email)
        var drafts = mapOf("pay" to QuizLogic.pick(pay, QDraft(), "cash"), "where" to QuizLogic.pick(where, QDraft(), "desk"))
        assertEquals("desk", QuizLogic.answers(quiz, drafts)[1].picks.single().optionId)
        drafts = QuizLogic.prune(quiz, drafts + ("pay" to QuizLogic.toggle(pay, drafts.getValue("pay"), "cash")))
        assertNull(drafts["where"])
        // a follow-up that doesn't show goes as skipped, and doesn't hold the send
        assertEquals(T3Status.SKIPPED, QuizLogic.answers(quiz, drafts)[1].status)
        val done = drafts + ("pay" to QuizLogic.pick(pay, QDraft(), "stripe")) + ("email" to QuizLogic.pick(email, QDraft(), "no"))
        assertTrue(QuizLogic.readyToSend(quiz, done, emptyList()))
        // shown but open, it does
        val open = done + ("pay" to QuizLogic.pick(pay, QDraft(), "cash"))
        assertFalse(QuizLogic.readyToSend(quiz, open, emptyList()))
    }

    @Test fun aFollowUpOnAnEarlierListsOptionStillShows() {
        val quiz = quiz(shuffled, where, history = payHistory)
        val all = QuizLogic.answerable(quiz, shuffled)
        val drafts = mapOf("pay" to QuizLogic.pick(all, QDraft(), "cash"))
        assertEquals(listOf("pay", "where"), QuizLogic.pages(QuizLogic.order(emptyList(), quiz), quiz, drafts).map { it.id })
    }
}
