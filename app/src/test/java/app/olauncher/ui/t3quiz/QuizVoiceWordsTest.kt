package app.olauncher.ui.t3quiz

import app.olauncher.t3.T3Fill
import app.olauncher.t3.T3Option
import app.olauncher.t3.T3Question
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class QuizVoiceWordsTest {

    private fun opt(id: String) = T3Option(id, id, null, false, null)
    private val q = T3Question("pay", "pay", "Which pay?", null, false, true, emptyList(), null, listOf(opt("stripe"), opt("cash")), null, null)

    @Test fun wordsGoToTheOwnAnswerAfterWhatWasTyped() {
        val d = QuizLogic.addWords(q, QDraft(custom = "Typed "), null, " then said ")
        assertEquals("Typed then said", d.custom)
    }

    @Test fun wordsAnswerASkippedQuestion() {
        val d = QuizLogic.addWords(q, QDraft(skipped = true, fill = T3Fill.RECOMMENDED), null, "hello")
        assertEquals("hello", d.custom)
        assertFalse(d.skipped)
        assertNull(d.fill)
    }

    @Test fun wordsGoToTheTickedOptionsNoteTheBoxPointedAt() {
        val picked = QuizLogic.pick(q, QDraft(), "cash")
        val d = QuizLogic.addWords(q, picked.copy(notes = mapOf("cash" to "only")), "cash", "on fridays")
        assertEquals("only on fridays", d.notes["cash"])
        assertNull(d.custom)
    }

    @Test fun anOptionUntickedSinceSendsTheWordsToTheOwnAnswer() {
        val d = QuizLogic.addWords(q, QDraft(), "cash", "on fridays")
        assertEquals("on fridays", d.custom)
        assertEquals(emptyMap<String, String>(), d.notes)
    }

    @Test fun noWordsChangeNothing() {
        val d = QDraft(skipped = true)
        assertEquals(d, QuizLogic.addWords(q, d, null, "  "))
    }
}
