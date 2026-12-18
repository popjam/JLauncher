package app.olauncher.ui.t3quiz

import app.olauncher.t3.T3Answer
import app.olauncher.t3.T3Drawing
import app.olauncher.t3.T3Fill
import app.olauncher.t3.T3Label
import app.olauncher.t3.T3Option
import app.olauncher.t3.T3Pick
import app.olauncher.t3.T3Question
import app.olauncher.t3.T3Quiz
import app.olauncher.t3.T3Status
import java.util.Base64

// The quiz screens' rules, without views: what has been done to each question (a port of the web app's
// Ultraquiz draft, so a phone answer and a desktop one mean the same), which pages the questions fall on,
// when the answers send and what they say.

/** One finger stroke on a mockup, as 0–1 fractions of its width and height */
class Stroke(val xs: FloatArray, val ys: FloatArray)

/** What was drawn on one option's mockup: strokes and typed labels, and the picture they were drawn on ([png]) */
class DrawingDraft(val mockupId: String?, val strokes: List<Stroke>, val labels: List<T3Label>, val png: ByteArray?) {
    val isEmpty get() = strokes.isEmpty() && labels.isEmpty()
}

/** What has been done to one question; a missing [picked] means the question's preselected options stand */
data class QDraft(
    val picked: List<String>? = null,
    /** The pick a note typed now goes to (multi-select) */
    val activeNote: String? = null,
    val notes: Map<String, String> = emptyMap(),
    /** The own answer, or text typed while nothing was picked */
    val custom: String? = null,
    val youDecide: Boolean = false,
    val skipped: Boolean = false,
    /** An own answer stands in for the picks (kept underneath) */
    val ownReplaces: Boolean = false,
    val fill: T3Fill? = null,
    val drawings: Map<String, DrawingDraft> = emptyMap(),
)

enum class QStatus { OPEN, ANSWERED, YOU_DECIDE, SKIPPED }

/** A page of the quiz: one question, with its options */
data class QPage(val id: String) {
    /** The question ids on this page */
    val questionIds: List<String> get() = listOf(id)
}

object QuizLogic {

    /** The pages for questions in [order]: one each */
    fun pages(order: List<String>, quiz: T3Quiz): List<QPage> {
        val ids = quiz.questions.map { it.id }.toSet()
        return order.filter { it in ids }.map { QPage(it) }
    }

    /** The questions in the order they are answered: [previous] as it was (minus any gone) with new ones at the end */
    fun order(previous: List<String>, quiz: T3Quiz): List<String> {
        val ids = quiz.questions.map { it.id }
        return previous.filter { it in ids } + ids.filter { it !in previous }
    }

    /** [id] moved to the back of [order] (Shuffle: keep answering, it comes round again) */
    fun toBack(order: List<String>, id: String): List<String> = if (id !in order) order else order.filter { it != id } + id

    // --- Picks ---

    fun option(q: T3Question, id: String): T3Option? = q.options.firstOrNull { it.id == id }

    /** The options picked now: what was tapped, else the preselected ones; one unless multi-select */
    fun picks(q: T3Question, d: QDraft): List<String> {
        if (d.ownReplaces) return emptyList()
        val known = (d.picked ?: q.preselectedOptionIds).filter { option(q, it) != null }
        return if (q.multiSelect) known else known.take(1)
    }

    /** The pick a note typed now goes to; null when notes are off or nothing is picked */
    fun noteTarget(q: T3Question, d: QDraft, notesOn: Boolean): String? {
        if (!notesOn) return null
        val p = picks(q, d)
        val active = d.activeNote
        return if (active != null && active in p) active else p.lastOrNull()
    }

    /** The text the Note box starts with: the target pick's note, else the typed text */
    fun noteText(q: T3Question, d: QDraft, notesOn: Boolean): String {
        val target = noteTarget(q, d, notesOn) ?: return d.custom.orEmpty()
        return d.notes[target].orEmpty()
    }

    /** [text] typed in the Note box: the target pick's note, or (nothing picked) text that becomes the next pick's note */
    fun writeNote(q: T3Question, d: QDraft, text: String, notesOn: Boolean): QDraft {
        val typed = text.isNotBlank()
        val base = if (typed) d.copy(youDecide = false, skipped = false, fill = null) else d
        val target = noteTarget(q, d, notesOn)
        if (target != null) return base.copy(notes = base.notes + (target to text))
        return base.copy(custom = text, ownReplaces = if (typed && (!notesOn || d.ownReplaces)) true else false)
    }

    /** An own answer: it stands in for the picks */
    fun ownAnswer(d: QDraft, text: String): QDraft =
        if (text.isBlank()) d.copy(custom = null, ownReplaces = false)
        else d.copy(custom = text, ownReplaces = true, youDecide = false, skipped = false, fill = null, activeNote = null)

    /**
     * What was typed in the question's box, taken when the user moves on (Done, the arrow, a swipe, the send): typed text
     * always goes out. Nothing picked: the own answer. One pick: a note on it. Ticks in a multi-select: a separate own
     * answer next to them. You decide: its note. A blank box lets go of what the box held (the own answer).
     */
    fun commitTyped(q: T3Question, d: QDraft, text: String, notesOn: Boolean): QDraft {
        val t = text.trim()
        if (d.youDecide) return if (t.isEmpty()) d else d.copy(custom = t)
        val p = picks(q, d)
        if (t.isEmpty()) return if (boxHolds(q, d) != null) d.copy(custom = null, ownReplaces = false) else d
        if (p.isEmpty()) return ownAnswer(d, t)
        if (q.multiSelect || !notesOn) return d.copy(custom = t, skipped = false, fill = null)
        val existing = d.notes[p[0]]?.trim().orEmpty()
        return d.copy(notes = d.notes + (p[0] to if (existing.isNotEmpty()) "$existing\n$t" else t), skipped = false, fill = null)
    }

    /** The answer text the box shows when nothing new is typed: the own answer, standing alone or next to the picks */
    fun boxHolds(q: T3Question, d: QDraft): String? = d.custom?.takeIf {
        it.isNotBlank() && !d.youDecide && (d.ownReplaces || picks(q, d).isNotEmpty())
    }

    /** Taps [optionId]: picks it, or (picked already) unpicks it; in a multi-select with notes, a second tap on a pick first moves the note box to it */
    fun toggle(q: T3Question, d: QDraft, optionId: String, notesOn: Boolean): QDraft {
        if (option(q, optionId) == null) return d
        val p = picks(q, d)
        val selected = optionId in p
        val answering = d.copy(youDecide = false, skipped = false, fill = null, ownReplaces = false)
        if (selected && q.multiSelect && notesOn && noteTarget(q, d, notesOn) != optionId) {
            return answering.copy(picked = p, activeNote = optionId)
        }
        if (selected) return answering.copy(picked = p.filter { it != optionId }, activeNote = null)
        // In a multi-select the own answer stays, as its own answer next to the ticks
        if (q.multiSelect) return answering.copy(picked = p + optionId, activeNote = optionId)
        val next = answering.copy(picked = listOf(optionId), activeNote = optionId, custom = null)
        // Text typed before picking becomes that pick's note rather than disappearing
        val typed = d.custom?.trim().orEmpty()
        if (!notesOn || typed.isEmpty()) return next
        val existing = d.notes[optionId]?.trim().orEmpty()
        return next.copy(notes = d.notes + (optionId to if (existing.isNotEmpty()) "$existing\n$typed" else typed))
    }

    /** Sets a note on [optionId] (it is picked too, as a note belongs to a pick) */
    fun noteOn(q: T3Question, d: QDraft, optionId: String, text: String, notesOn: Boolean): QDraft {
        val picked = if (optionId in picks(q, d)) d else toggle(q, d, optionId, notesOn)
        return picked.copy(notes = picked.notes + (optionId to text), activeNote = optionId)
    }

    /** You decide, with the text in the box as a note on it (kept in [QDraft.custom], sent as the custom answer) */
    fun youDecide(d: QDraft, note: String? = null): QDraft =
        d.copy(youDecide = true, skipped = false, fill = null, picked = emptyList(), activeNote = null, ownReplaces = false, custom = note?.trim()?.takeIf { it.isNotEmpty() })

    fun skip(d: QDraft): QDraft = d.copy(skipped = true, youDecide = false, fill = null, picked = emptyList(), activeNote = null, ownReplaces = false, custom = null)

    /** Drawing on [optionId]'s mockup; an empty drawing removes it */
    fun withDrawing(d: QDraft, optionId: String, drawing: DrawingDraft): QDraft =
        d.copy(drawings = if (drawing.isEmpty) d.drawings - optionId else d.drawings + (optionId to drawing), skipped = false, youDecide = false, fill = null)

    /** The question started over (a shuffle: its old options and what was said about them are let go) */
    fun reset(): QDraft = QDraft()

    // --- Status ---

    fun status(q: T3Question, d: QDraft): QStatus = when {
        d.youDecide -> QStatus.YOU_DECIDE
        d.skipped -> QStatus.SKIPPED
        picks(q, d).isNotEmpty() || !d.custom.isNullOrBlank() || d.drawings.isNotEmpty() -> QStatus.ANSWERED
        else -> QStatus.OPEN
    }

    /** The first question (in [order]) still open, or null */
    fun nextOpen(quiz: T3Quiz, drafts: Map<String, QDraft>, order: List<String>): String? {
        val byId = quiz.questions.associateBy { it.id }
        return order.firstOrNull { id -> byId[id]?.let { status(it, drafts[id] ?: QDraft()) } == QStatus.OPEN }
    }

    /**
     * The send rule: every question has an answer (a pick, You decide or Skip), or [skipOpen] (the arrow on the last
     * question) lets open ones go as skipped; and no shuffle is still being made, so the quiz never goes out with options
     * the user hasn't seen.
     */
    fun readyToSend(quiz: T3Quiz, drafts: Map<String, QDraft>, pendingShuffles: Collection<String>, skipOpen: Boolean = false): Boolean =
        quiz.questions.isNotEmpty() && pendingShuffles.isEmpty() &&
            (skipOpen || quiz.questions.all { status(it, drafts[it.id] ?: QDraft()) != QStatus.OPEN })

    /** Where the pages go on to after [id] is answered: the next question, or from the last one the first still open; null to stay */
    fun after(quiz: T3Quiz, drafts: Map<String, QDraft>, order: List<String>, id: String): String? {
        val i = order.indexOf(id)
        if (i < 0) return null
        return order.getOrNull(i + 1) ?: nextOpen(quiz, drafts, order)?.takeIf { it != id }
    }

    /** Fill the rest: every open question gets its recommended options ([T3Fill.RECOMMENDED]; one without ★ stays open) or "you decide" */
    fun fillTheRest(quiz: T3Quiz, drafts: Map<String, QDraft>, mode: T3Fill): Map<String, QDraft> {
        val next = drafts.toMutableMap()
        for (q in quiz.questions) {
            val d = drafts[q.id] ?: QDraft()
            if (status(q, d) != QStatus.OPEN) continue
            val filled = when (mode) {
                T3Fill.YOU_DECIDE -> youDecide(d)
                T3Fill.RECOMMENDED -> {
                    val rec = q.options.filter { it.recommended }.map { it.id }
                    if (rec.isEmpty()) d else d.copy(picked = if (q.multiSelect) rec else rec.take(1), skipped = false, youDecide = false, ownReplaces = false)
                }
            }
            if (filled != d) next[q.id] = filled.copy(fill = mode)
        }
        return next
    }

    // --- The answers ---

    /** What `POST …/answers` carries: every question, in the quiz's order; an open one goes as skipped */
    fun answers(quiz: T3Quiz, drafts: Map<String, QDraft>): List<T3Answer> = quiz.questions.map { q ->
        val d = drafts[q.id] ?: QDraft()
        val drawings = d.drawings.mapNotNull { (optionId, dr) ->
            val png = dr.png ?: return@mapNotNull null
            if (option(q, optionId) == null) return@mapNotNull null
            T3Drawing(optionId, dr.mockupId, Base64.getEncoder().encodeToString(png), dr.labels)
        }
        when (status(q, d)) {
            QStatus.OPEN, QStatus.SKIPPED -> T3Answer(q.id, T3Status.SKIPPED)
            QStatus.YOU_DECIDE -> T3Answer(q.id, T3Status.YOU_DECIDE, customAnswer = d.custom?.trim()?.takeIf { it.isNotEmpty() }, fillTheRest = d.fill)
            QStatus.ANSWERED -> {
                val ids = picks(q, d)
                // Typed text always goes: alone, or next to the picks
                val custom = d.custom?.trim()?.takeIf { it.isNotEmpty() }
                T3Answer(q.id, T3Status.ANSWERED,
                    picks = ids.map { id -> T3Pick(id, d.notes[id]?.trim()?.takeIf { it.isNotEmpty() }) },
                    customAnswer = custom, fillTheRest = d.fill, drawings = drawings)
            }
        }
    }
}
