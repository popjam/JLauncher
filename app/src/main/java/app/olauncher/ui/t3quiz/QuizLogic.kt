package app.olauncher.ui.t3quiz

import app.olauncher.t3.T3Answer
import app.olauncher.t3.T3Drawing
import app.olauncher.t3.T3Fill
import app.olauncher.t3.T3Label
import app.olauncher.t3.T3Option
import app.olauncher.t3.T3Pick
import app.olauncher.t3.T3Progress
import app.olauncher.t3.T3ProgressAnswer
import app.olauncher.t3.T3Question
import app.olauncher.t3.T3Quiz
import app.olauncher.t3.T3Status
import java.util.Base64

// The quiz screens' rules, without views: what has been done to each question (a port of the web app's
// Ultraquiz draft, so a phone answer and a desktop one mean the same), what the bottom box writes, which pages the
// questions fall on (follow-ups right after their parent while their option is ticked), when the answers send and
// what they say.

/** One finger stroke on a mockup, as 0–1 fractions of its width and height */
class Stroke(val xs: FloatArray, val ys: FloatArray)

/** What was drawn on one option's mockup: strokes and typed labels, and the picture they were drawn on ([png]) */
class DrawingDraft(val mockupId: String?, val strokes: List<Stroke>, val labels: List<T3Label>, val png: ByteArray?) {
    val isEmpty get() = strokes.isEmpty() && labels.isEmpty()
}

/**
 * What has been done to one question. A missing [picked] means the question's preselected options stand. Picks may be
 * options of any of the question's lists (a shuffle keeps the earlier ones), one at most unless multi-select.
 */
data class QDraft(
    val picked: List<String>? = null,
    /** The ticked option whose note the bottom box writes; null = the box writes the own answer */
    val boxOn: String? = null,
    val notes: Map<String, String> = emptyMap(),
    /** The own answer (with You decide: its note) */
    val custom: String? = null,
    val youDecide: Boolean = false,
    val skipped: Boolean = false,
    val fill: T3Fill? = null,
    val drawings: Map<String, DrawingDraft> = emptyMap(),
    val deferred: String? = null,
    val deferredSteer: String? = null,
)

enum class QStatus { OPEN, ANSWERED, YOU_DECIDE, SKIPPED }

/** A page of the quiz: one question, with its options */
data class QPage(val id: String) {
    /** The question ids on this page */
    val questionIds: List<String> get() = listOf(id)
}

object QuizLogic {

    // --- Pages and order ---

    /**
     * The pages: the questions in [order], each followed by its follow-ups that show now (their option is ticked, in any
     * list, and [followUps] is on), in the order of the parent's options.
     */
    fun pages(order: List<String>, quiz: T3Quiz, drafts: Map<String, QDraft> = emptyMap(), followUps: Boolean = true): List<QPage> {
        val byId = quiz.questions.associateBy { it.id }
        val out = ArrayList<QPage>()
        for (id in order) {
            val q = byId[id] ?: continue
            if (q.isFollowUp) continue
            out += QPage(id)
            if (!followUps) continue
            val optionOrder = quiz.allOptions(id).map { it.id }
            quiz.questions.withIndex()
                .filter { (_, f) -> f.parentQuestionId == id && shows(quiz, drafts, f, followUps) }
                .sortedWith(compareBy({ (_, f) -> optionOrder.indexOf(f.parentOptionId).let { if (it < 0) Int.MAX_VALUE else it } }, { it.index }))
                .forEach { (_, f) -> out += QPage(f.id) }
        }
        return out
    }

    /** Whether [q] is asked now: always, unless it is a follow-up whose option isn't ticked (or follow-ups are off) */
    fun shows(quiz: T3Quiz, drafts: Map<String, QDraft>, q: T3Question, followUps: Boolean = true): Boolean {
        if (!q.isFollowUp) return true
        if (!followUps) return false
        val parent = quiz.questions.firstOrNull { it.id == q.parentQuestionId } ?: return false
        val d = drafts[parent.id] ?: QDraft()
        return !d.youDecide && !d.skipped && q.parentOptionId in picks(answerable(quiz, parent), d)
    }

    /** The questions shown now, in page order */
    fun shown(quiz: T3Quiz, drafts: Map<String, QDraft>, order: List<String>, followUps: Boolean = true): List<T3Question> {
        val byId = quiz.questions.associateBy { it.id }
        return pages(order, quiz, drafts, followUps).mapNotNull { byId[it.id] }
    }

    /** What is said about follow-ups that no longer show (their option unticked) goes */
    fun prune(quiz: T3Quiz, drafts: Map<String, QDraft>, followUps: Boolean = true): Map<String, QDraft> =
        drafts.filter { (id, _) -> quiz.questions.firstOrNull { it.id == id }?.let { shows(quiz, drafts, it, followUps) } ?: true }

    /** The questions in the order they are answered: [previous] as it was (minus any gone) with new ones at the end; follow-ups ride on their parent */
    fun order(previous: List<String>, quiz: T3Quiz): List<String> {
        val ids = quiz.questions.filter { !it.isFollowUp }.map { it.id }
        return previous.filter { it in ids } + ids.filter { it !in previous }
    }

    /** [id] moved to the back of [order] (a shuffle that moves on: it comes round again) */
    fun toBack(order: List<String>, id: String): List<String> = if (id !in order) order else order.filter { it != id } + id

    // --- Picks ---

    /** [q] with every option it has had (earlier lists first), so picks from any list count; show [T3Question.ordered] instead */
    fun answerable(quiz: T3Quiz, q: T3Question): T3Question {
        if (quiz.shuffleHistory[q.id].isNullOrEmpty()) return q
        return q.copy(options = quiz.allOptions(q.id).distinctBy { it.id }, displayOrder = null)
    }

    fun option(q: T3Question, id: String): T3Option? = q.options.firstOrNull { it.id == id }

    /** The options picked now: what was tapped, else the preselected ones; one unless multi-select */
    fun picks(q: T3Question, d: QDraft): List<String> {
        val known = (d.picked ?: q.preselectedOptionIds).filter { option(q, it) != null }
        return if (q.multiSelect) known else known.take(1)
    }

    private fun answering(d: QDraft) = d.copy(youDecide = false, skipped = false, fill = null, deferred = null, deferredSteer = null)

    /** Ticks [optionId] (one pick across every list unless multi-select); the box goes back to the own answer */
    fun pick(q: T3Question, d: QDraft, optionId: String): QDraft {
        if (option(q, optionId) == null) return d
        val p = picks(q, d)
        if (optionId in p) return d
        return answering(d).copy(picked = if (q.multiSelect) p + optionId else listOf(optionId), boxOn = null)
    }

    /** Unticks [optionId]; a box writing its note goes back to the own answer */
    fun unpick(q: T3Question, d: QDraft, optionId: String): QDraft {
        val p = picks(q, d)
        if (optionId !in p) return d
        return d.copy(picked = p - optionId, boxOn = d.boxOn.takeIf { it != optionId }, fill = null)
    }

    /** The tick mark (and a tile in the question's sheet): ticks or unticks */
    fun toggle(q: T3Question, d: QDraft, optionId: String): QDraft =
        if (optionId in picks(q, d)) unpick(q, d, optionId) else pick(q, d, optionId)

    /**
     * A tap on an option's text: an unticked one is ticked (the box stays on the own answer); a ticked one points the box at
     * its note, and a second tap points it back at the own answer. Without notes a tap on a ticked option unticks it.
     */
    fun tapText(q: T3Question, d: QDraft, optionId: String, notesOn: Boolean): QDraft {
        if (option(q, optionId) == null) return d
        if (optionId !in picks(q, d)) return pick(q, d, optionId)
        if (!notesOn) return unpick(q, d, optionId)
        return d.copy(boxOn = if (boxTarget(q, d) == optionId) null else optionId)
    }

    /** A tap on the question or on empty space: the box writes the own answer again */
    fun boxToOwn(d: QDraft): QDraft = if (d.boxOn == null) d else d.copy(boxOn = null)

    /** The ticked option whose note the box writes, or null for the own answer */
    fun boxTarget(q: T3Question, d: QDraft): String? = d.boxOn?.takeIf { !d.youDecide && it in picks(q, d) }

    /**
     * The box's target as the page shows it: only an option on the list shown ([shown], ids); one that left it with a shuffle
     * (or paging to another list) puts the box back on the own answer, its note kept
     */
    fun boxTargetShown(q: T3Question, d: QDraft, shown: Collection<String>): String? = boxTarget(q, d)?.takeIf { it in shown }

    /** What the box shows: the targeted option's note, else the own answer (You decide's note) */
    fun boxText(q: T3Question, d: QDraft): String {
        val target = boxTarget(q, d) ?: return d.custom.orEmpty()
        return d.notes[target].orEmpty()
    }

    /** [text] typed in the box, written where it points: an option's note, or the own answer. Typed text always goes out. */
    fun write(q: T3Question, d: QDraft, text: String): QDraft {
        val target = boxTarget(q, d)
        if (target != null) return d.copy(notes = if (text.isEmpty()) d.notes - target else d.notes + (target to text))
        val own = text.takeIf { it.isNotEmpty() }
        // Typing answers a skipped question; with You decide it is You decide's note
        return if (text.isBlank()) d.copy(custom = own) else d.copy(custom = own, skipped = false, fill = null, deferred = null, deferredSteer = null)
    }

    fun addWords(q: T3Question, d: QDraft, target: String?, words: String): QDraft {
        val said = words.trim()
        if (said.isEmpty()) return d
        fun joined(now: String?) = listOf(now.orEmpty().trimEnd(), said).filter { it.isNotEmpty() }.joinToString(" ")
        if (target != null && target in picks(q, d)) return d.copy(notes = d.notes + (target to joined(d.notes[target])))
        return d.copy(custom = joined(d.custom), skipped = false, fill = null, deferred = null, deferredSteer = null)
    }

    /** Whether a tap that turned [before] into [after] moves the pages on: a new single pick made while the box was empty */
    fun advancesOnTap(q: T3Question, before: QDraft, after: QDraft): Boolean {
        if (q.multiSelect) return false
        val now = picks(q, after)
        return now.isNotEmpty() && now != picks(q, before) && boxText(q, before).isBlank()
    }

    /** The own answer, set outright (the question sheet's Own answer); blank lets it go */
    fun ownAnswer(d: QDraft, text: String): QDraft =
        if (text.isBlank()) d.copy(custom = null) else answering(d).copy(custom = text, boxOn = null)

    /** You decide, with [note] (by default what the box holds as the own answer) as its note */
    fun youDecide(d: QDraft, note: String? = d.custom): QDraft =
        d.copy(youDecide = true, skipped = false, fill = null, picked = emptyList(), boxOn = null, custom = note?.trim()?.takeIf { it.isNotEmpty() },
            deferred = null, deferredSteer = null)

    fun skip(d: QDraft): QDraft = d.copy(skipped = true, youDecide = false, fill = null, picked = emptyList(), boxOn = null, custom = null, deferred = null, deferredSteer = null)

    fun defer(d: QDraft, kind: String, steer: String?): QDraft =
        d.copy(deferred = kind, deferredSteer = steer?.trim()?.takeIf { it.isNotEmpty() }, skipped = false, youDecide = false, fill = null, boxOn = null)

    /** Drawing on [optionId]'s mockup; an empty drawing removes it */
    fun withDrawing(d: QDraft, optionId: String, drawing: DrawingDraft): QDraft =
        d.copy(drawings = if (drawing.isEmpty) d.drawings - optionId else d.drawings + (optionId to drawing), skipped = false, youDecide = false, fill = null,
            deferred = null, deferredSteer = null)

    // --- Status ---

    fun status(q: T3Question, d: QDraft): QStatus = when {
        d.youDecide -> QStatus.YOU_DECIDE
        d.skipped || d.deferred != null -> QStatus.SKIPPED
        picks(q, d).isNotEmpty() || !d.custom.isNullOrBlank() || d.drawings.isNotEmpty() -> QStatus.ANSWERED
        else -> QStatus.OPEN
    }

    fun status(quiz: T3Quiz, q: T3Question, d: QDraft): QStatus = status(answerable(quiz, q), d)

    /** The first question (in [order], follow-ups included) still open, or null */
    fun nextOpen(quiz: T3Quiz, drafts: Map<String, QDraft>, order: List<String>, followUps: Boolean = true): String? =
        shown(quiz, drafts, order, followUps).firstOrNull { status(quiz, it, drafts[it.id] ?: QDraft()) == QStatus.OPEN }?.id

    /**
     * The send rule: every question shown has an answer (a pick, You decide or Skip), or [skipOpen] (the arrow on the last
     * question) lets open ones go as skipped; and no shuffle is still being made unless [sendRest] (Unfinished shuffle =
     * Send rest now: those go as skipped, to be asked again), so the quiz never goes out with options the user hasn't seen.
     */
    fun readyToSend(
        quiz: T3Quiz, drafts: Map<String, QDraft>, pendingShuffles: Collection<String>, skipOpen: Boolean = false,
        sendRest: Boolean = false, order: List<String> = QuizLogic.order(emptyList(), quiz), followUps: Boolean = true,
    ): Boolean {
        if (quiz.questions.isEmpty() || pendingShuffles.isNotEmpty() && !sendRest) return false
        return skipOpen || shown(quiz, drafts, order, followUps).all { it.id in pendingShuffles || status(quiz, it, drafts[it.id] ?: QDraft()) != QStatus.OPEN }
    }

    sealed class Onward {
        data class To(val id: String) : Onward()
        object Leave : Onward()
    }

    fun onward(pages: List<String>, id: String, drawing: Collection<String>, open: (String) -> Boolean): Onward {
        val at = pages.indexOf(id)
        val round = if (at < 0) pages else pages.drop(at + 1) + pages.take(at)
        return round.firstOrNull { it !in drawing && open(it) }?.let { Onward.To(it) } ?: Onward.Leave
    }

    fun afterAnswer(pages: List<String>, id: String, drawing: Collection<String>, open: (String) -> Boolean): Onward? {
        if (drawing.isEmpty() || id in drawing) return null
        return pages.drop(pages.indexOf(id) + 1).firstOrNull { it !in drawing }?.let { Onward.To(it) } ?: onward(pages, id, drawing, open)
    }

    fun onlyDrawings(pages: List<String>, drawing: Collection<String>, open: (String) -> Boolean): Boolean =
        pages.any { it in drawing } && pages.none { it !in drawing && open(it) }

    fun <T> nextWaiting(items: List<T>, current: (T) -> Boolean, usable: (T) -> Boolean): T? {
        val at = items.indexOfFirst(current)
        return (items.drop(at + 1) + items.take(at.coerceAtLeast(0))).firstOrNull { !current(it) && usable(it) }
    }

    /** Where the pages go on to after [id] is answered: the next page, or from the last one the first still open; null to stay */
    fun after(quiz: T3Quiz, drafts: Map<String, QDraft>, order: List<String>, id: String, followUps: Boolean = true): String? {
        val pages = pages(order, quiz, drafts, followUps).map { it.id }
        val i = pages.indexOf(id)
        if (i < 0) return null
        return pages.getOrNull(i + 1) ?: nextOpen(quiz, drafts, order, followUps)?.takeIf { it != id }
    }

    /** Fill the rest: every open question gets its recommended options ([T3Fill.RECOMMENDED]; one without ★ stays open) or "you decide" */
    fun fillTheRest(quiz: T3Quiz, drafts: Map<String, QDraft>, mode: T3Fill, order: List<String> = QuizLogic.order(emptyList(), quiz), followUps: Boolean = true): Map<String, QDraft> {
        val next = drafts.toMutableMap()
        for (q in shown(quiz, drafts, order, followUps)) {
            val d = drafts[q.id] ?: QDraft()
            if (status(quiz, q, d) != QStatus.OPEN) continue
            val filled = when (mode) {
                T3Fill.YOU_DECIDE -> youDecide(d)
                T3Fill.RECOMMENDED -> {
                    val rec = q.options.filter { it.recommended }.map { it.id }
                    if (rec.isEmpty()) d else d.copy(picked = if (q.multiSelect) rec else rec.take(1), skipped = false, youDecide = false)
                }
            }
            if (filled != d) next[q.id] = filled.copy(fill = mode)
        }
        return next
    }

    // --- The answers ---

    /**
     * What `POST …/answers` carries: every question, in the quiz's order. An open one, one in [deferred] (a shuffle not ready,
     * sent with Send rest now) and a follow-up that doesn't show go as skipped. Typed text always goes: the own answer next to
     * the picks, notes on their picks.
     */
    fun answers(quiz: T3Quiz, drafts: Map<String, QDraft>, deferred: Collection<String> = emptySet(), followUps: Boolean = true): List<T3Answer> =
        quiz.questions.map { question ->
            val q = answerable(quiz, question)
            val d = drafts[q.id] ?: QDraft()
            if (q.id in deferred || !shows(quiz, drafts, q, followUps)) return@map T3Answer(q.id, T3Status.SKIPPED)
            if (d.deferred != null) return@map T3Answer(q.id, T3Status.SKIPPED, deferredShuffle = true, deferredKind = d.deferred, deferredSteer = d.deferredSteer)
            val drawings = d.drawings.mapNotNull { (optionId, dr) ->
                val png = dr.png ?: return@mapNotNull null
                if (option(q, optionId) == null) return@mapNotNull null
                T3Drawing(optionId, dr.mockupId, Base64.getEncoder().encodeToString(png), dr.labels)
            }
            val custom = d.custom?.trim()?.takeIf { it.isNotEmpty() }
            when (status(q, d)) {
                QStatus.OPEN, QStatus.SKIPPED -> T3Answer(q.id, T3Status.SKIPPED)
                QStatus.YOU_DECIDE -> T3Answer(q.id, T3Status.YOU_DECIDE, customAnswer = custom, fillTheRest = d.fill)
                QStatus.ANSWERED -> T3Answer(q.id, T3Status.ANSWERED,
                    picks = picks(q, d).map { id -> T3Pick(id, d.notes[id]?.trim()?.takeIf { it.isNotEmpty() }) },
                    customAnswer = custom, fillTheRest = d.fill, drawings = drawings)
            }
        }

    fun hasWork(d: QDraft): Boolean =
        !d.picked.isNullOrEmpty() || !d.custom.isNullOrBlank() || d.notes.values.any { it.isNotBlank() } || d.drawings.isNotEmpty() ||
            d.youDecide || d.deferred != null

    fun hasProgress(drafts: Map<String, QDraft>, withFiles: Collection<String> = emptySet()): Boolean =
        withFiles.isNotEmpty() || drafts.values.any { hasWork(it) }

    fun progress(quiz: T3Quiz, drafts: Map<String, QDraft>, withFiles: Collection<String> = emptySet(), followUps: Boolean = true): List<T3ProgressAnswer> =
        quiz.questions.mapNotNull { question ->
            if (!shows(quiz, drafts, question, followUps)) return@mapNotNull null
            val q = answerable(quiz, question)
            val d = drafts[q.id] ?: QDraft()
            val files = q.id in withFiles
            val custom = d.custom?.trim()?.takeIf { it.isNotEmpty() }
            when (status(q, d)) {
                QStatus.OPEN -> if (files) T3ProgressAnswer(q.id, T3Status.SKIPPED, hasFiles = true) else null
                QStatus.SKIPPED -> T3ProgressAnswer(q.id, T3Status.SKIPPED, hasFiles = files)
                QStatus.YOU_DECIDE -> T3ProgressAnswer(q.id, T3Status.YOU_DECIDE, customAnswer = custom, hasFiles = files)
                QStatus.ANSWERED -> T3ProgressAnswer(q.id, T3Status.ANSWERED,
                    picks = picks(q, d).map { id -> T3Pick(id, d.notes[id]?.trim()?.takeIf { it.isNotEmpty() }) },
                    customAnswer = custom, hasDrawing = d.drawings.isNotEmpty(), hasFiles = files)
            }
        }

    fun fromProgress(quiz: T3Quiz, progress: T3Progress): Map<String, QDraft> =
        progress.answers.mapNotNull { a ->
            val question = quiz.questions.firstOrNull { it.id == a.questionId } ?: return@mapNotNull null
            val q = answerable(quiz, question)
            val custom = a.customAnswer?.takeIf { it.isNotBlank() }
            val d = when (a.status) {
                T3Status.ANSWERED -> {
                    val known = a.picks.filter { option(q, it.optionId) != null }
                    QDraft(picked = known.map { it.optionId }, notes = known.mapNotNull { p -> p.note?.takeIf { it.isNotBlank() }?.let { p.optionId to it } }.toMap(),
                        custom = custom)
                }
                T3Status.YOU_DECIDE -> QDraft(youDecide = true, custom = custom, picked = emptyList())
                T3Status.SKIPPED -> if (a.hasFiles) return@mapNotNull null else QDraft(skipped = true, picked = emptyList())
            }
            q.id to d
        }.toMap()

    fun useServerProgress(server: T3Progress?, serverAt: Long?, hasLocal: Boolean, localEditedAt: Long, localUnsent: Boolean, sameAsLocal: Boolean): Boolean {
        if (server == null || server.answers.isEmpty()) return false
        if (!hasLocal) return true
        return !localUnsent && !sameAsLocal && serverAt != null && serverAt > localEditedAt
    }

    fun answersSoFar(quiz: T3Quiz, drafts: Map<String, QDraft>, files: Map<String, List<String>> = emptyMap(), followUps: Boolean = true): String {
        val lines = quiz.questions.mapNotNull { question ->
            if (!shows(quiz, drafts, question, followUps)) return@mapNotNull null
            val q = answerable(quiz, question)
            val d = drafts[q.id] ?: QDraft()
            val parent = question.parentQuestionId?.let { pid -> quiz.questions.firstOrNull { it.id == pid } }
                ?.let { p -> answerable(quiz, p).options.firstOrNull { it.id == question.parentOptionId } }
            val header = question.header.ifBlank { question.question.ifBlank { q.id } } + (parent?.let { " (after \"${it.label}\")" } ?: "")
            val custom = d.custom?.trim()?.takeIf { it.isNotEmpty() }
            val attached = files[q.id].orEmpty().takeIf { it.isNotEmpty() }?.let { "Attached: ${it.joinToString(", ")}" }
            val text = when (status(q, d)) {
                QStatus.OPEN -> attached ?: "not answered"
                QStatus.SKIPPED -> when {
                    d.deferred == app.olauncher.t3.T3PendingShuffle.MOCKUPS -> "ask it again in a new quiz with the same options and new mockups"
                    d.deferred != null -> "ask it again in a new quiz with new options"
                    else -> "skipped"
                }.let { t -> (t + (d.deferredSteer?.let { " (note: \"$it\")" } ?: "")).let { listOfNotNull(it, attached).joinToString(", ") } }
                QStatus.YOU_DECIDE -> listOfNotNull("You decide", custom, attached).joinToString(", ")
                QStatus.ANSWERED -> {
                    val picks = picks(q, d).mapNotNull { id ->
                        val label = option(q, id)?.label ?: return@mapNotNull null
                        d.notes[id]?.trim()?.takeIf { it.isNotEmpty() }?.let { "$label [$it]" } ?: label
                    }
                    val labels = d.drawings.values.flatMap { dr -> dr.labels.map { it.text }.filter { it.isNotBlank() } }
                    val drawing = if (d.drawings.isEmpty()) null else "(drawing attached${if (labels.isEmpty()) "" else ": ${labels.joinToString("; ")}"})"
                    listOfNotNull((picks + listOfNotNull(custom, attached)).joinToString(", ").takeIf { it.isNotEmpty() }, drawing).joinToString(" ")
                }
            }
            "$header: $text"
        }
        return (listOf("Answers to ${quiz.title?.takeIf { it.isNotBlank() }?.let { "\"$it\"" } ?: "your questions"} so far:") + lines).joinToString("\n")
    }
}
