package app.olauncher.ui.t3quiz

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import app.olauncher.R
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Fill
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Question
import app.olauncher.t3.T3Quiz
import app.olauncher.t3.T3Sync
import java.util.concurrent.Executors

/** Where a quiz is on its way out */
enum class QuizPhase {
    /** Being answered */
    IDLE,

    SENDING,
    SENT,

    /** Answered on the PC (or another phone) first */
    ANSWERED_ELSEWHERE,

    /** Couldn't be sent; the answers are kept */
    FAILED,
}

/**
 * One quiz being answered on the phone: what has been done to each question, their order (a shuffled question goes to the
 * back), the mockups' pictures, the shuffles waiting for new options, and the send. It lives while the app does, so
 * leaving the page and coming back finds everything as it was, and a send that failed keeps its answers for Retry.
 * Everything here runs on the main thread; the network is used off it.
 */
class QuizSession private constructor(private val app: Context, val threadId: String, val requestId: String, first: T3Item) {

    var item: T3Item = first
        private set
    var quiz: T3Quiz = first.quiz!!
        private set
    var order: List<String> = QuizLogic.order(emptyList(), quiz)
        private set
    var drafts: Map<String, QDraft> = emptyMap()
        private set
    var phase = QuizPhase.IDLE
        private set

    /** The question the pages were last on, so coming back finds it */
    var at: String? = null

    private class Shuffling(val signature: String, val at: Long)

    private val shuffling = LinkedHashMap<String, Shuffling>()
    private val listeners = mutableListOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private var renderer: MockupRenderer? = null

    private val bitmaps = HashMap<String, Bitmap>()
    private val failed = HashSet<String>()
    private val loading = HashSet<String>()

    val key get() = key(threadId, requestId)

    fun addListener(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }
    private fun changed() = listeners.toList().forEach { it() }

    fun question(id: String): T3Question? = quiz.questions.firstOrNull { it.id == id }
    fun draft(id: String): QDraft = drafts[id] ?: QDraft()
    fun pages(): List<QPage> = QuizLogic.pages(order, quiz)

    /** The questions waiting for new options (asked here, or still being made by the agent) */
    fun pendingShuffles(): Set<String> = quiz.pendingShuffles.toSet() + shuffling.keys
    fun isShuffling(id: String) = id in pendingShuffles()

    // --- Answering ---

    /** Changes what has been done to question [id]. Nothing sends by itself: only the arrow on the last question does. */
    fun act(id: String, change: (T3Question, QDraft) -> QDraft) {
        if (phase == QuizPhase.SENDING || phase == QuizPhase.SENT) return
        val q = question(id) ?: return
        drafts = drafts + (id to change(q, draft(id)))
        if (phase == QuizPhase.FAILED) phase = QuizPhase.IDLE
        changed()
    }

    /** What is typed in each question's text box and not yet used (an own answer, or a note for Shuffle and You decide) */
    private val typed = HashMap<String, String>()

    /** The text box's content: what was typed, else the own answer that stands */
    fun boxText(id: String): String = typed[id] ?: question(id)?.let { QuizLogic.boxHolds(it, draft(id)) }.orEmpty()

    fun typing(id: String, text: String) {
        val holds = question(id)?.let { QuizLogic.boxHolds(it, draft(id)) }
        if (text.isEmpty() && holds == null) typed.remove(id) else typed[id] = text
    }

    /** What was typed in [id]'s box becomes part of its answer (typed text always goes out); the box keeps showing an own answer */
    fun commit(id: String) {
        val text = typed.remove(id) ?: return
        act(id) { q, d -> QuizLogic.commitTyped(q, d, text, quiz.notes) }
    }

    /** Every box's typed text, taken into the answers */
    fun commitAll() = typed.keys.toList().forEach { commit(it) }

    /** The typed text taken for a note: trimmed, or null when blank; the box is emptied */
    fun takeNote(id: String): String? = typed.remove(id)?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * The arrow on the last question: what was typed and chosen goes out now, open questions as skipped. Returns false
     * (nothing sent) while a shuffle is still being made, so the quiz never goes out with options the user hasn't seen.
     */
    fun sendNow(): Boolean {
        if (phase == QuizPhase.SENDING || phase == QuizPhase.SENT) return true
        commitAll()
        if (!QuizLogic.readyToSend(quiz, drafts, pendingShuffles(), skipOpen = true)) return false
        send()
        return true
    }

    /** Fill the rest: every open question gets its recommended options or "you decide" */
    fun fillTheRest(mode: T3Fill) {
        if (phase == QuizPhase.SENDING || phase == QuizPhase.SENT) return
        drafts = QuizLogic.fillTheRest(quiz, drafts, mode)
        changed()
    }

    /** Sends again after a failure */
    fun retry() {
        if (phase != QuizPhase.FAILED) return
        phase = QuizPhase.IDLE
        sendNow()
    }

    private fun send() {
        phase = QuizPhase.SENDING
        changed()
        val answers = QuizLogic.answers(quiz, drafts)
        val api = T3Api.from(app)
        val env = item.environmentId
        NET.execute {
            var failure: T3Failure? = null
            val result = try {
                if (api == null) throw T3Failure(0, "Not signed in")
                api.answer(threadId, requestId, answers, env)
                QuizPhase.SENT
            } catch (e: T3Failure) {
                if (e.unauthorized) T3Sync.signedOut(app)
                failure = e
                if (e.answered) QuizPhase.ANSWERED_ELSEWHERE else QuizPhase.FAILED
            }
            main.post { finishSend(result, failure) }
        }
    }

    /** Why the last send failed, when it's worth saying: the item's machine is offline (its name) */
    var offlineMachine: String? = null
        private set

    private fun finishSend(result: QuizPhase, failure: T3Failure? = null) {
        offlineMachine = if (failure?.ownerOffline == true) item.machine.ifBlank { null } ?: "" else null
        phase = result
        if (result == QuizPhase.SENT || result == QuizPhase.ANSWERED_ELSEWHERE) {
            T3Sync.dropRequest(app, threadId, requestId)
            NET.execute { T3Sync.refresh(app, force = true) }
        }
        changed()
        // The quiz page closed when the send started: a failure is told here, and the quiz stays in the Inbox to retry
        // ("Mac offline" when the item's machine can't be reached: the answers are kept for when it's back)
        if (result == QuizPhase.FAILED) {
            val why = offlineMachine?.let { if (it.isBlank()) app.getString(R.string.t3_offline) else app.getString(R.string.t3_machine_offline, it) }
            Toast.makeText(app, why ?: app.getString(R.string.t3q_send_failed), Toast.LENGTH_SHORT).show()
        }
        else close()
    }

    // --- Shuffle ---

    /** Asks for new options for [id]; the question goes to the back and nothing sends until they arrive */
    fun shuffle(id: String, steer: String?) {
        val q = question(id) ?: return
        if (phase == QuizPhase.SENDING || phase == QuizPhase.SENT) return
        drafts = drafts - id
        typed.remove(id)
        order = QuizLogic.toBack(order, id)
        shuffling[id] = Shuffling(signature(q), System.currentTimeMillis())
        // The page moves on to the next question still open; the shuffled one shows as Shuffling until its options arrive
        jumpTo = order.firstOrNull { other ->
            other != id && !isShuffling(other) && question(other)?.let { QuizLogic.status(it, draft(other)) == QStatus.OPEN } == true
        }
        changed()
        startWatching()
        val api = T3Api.from(app)
        NET.execute {
            val failure = try {
                api?.shuffle(threadId, requestId, id, steer, item.environmentId) ?: throw T3Failure(0, "Not signed in")
                null
            } catch (e: T3Failure) {
                if (e.unauthorized) T3Sync.signedOut(app)
                e
            }
            main.post {
                if (failure == null) return@post
                shuffling.remove(id)
                if (failure.answered) { phase = QuizPhase.ANSWERED_ELSEWHERE; T3Sync.dropRequest(app, threadId, requestId); close() }
                else onShuffleFailed?.invoke()
                changed()
            }
        }
    }

    /** The question the page should move to after a shuffle, taken once by [takeJump] */
    private var jumpTo: String? = null

    fun takeJump(): String? = jumpTo.also { jumpTo = null }

    /** Answered or cancelled somewhere else (the PC, another phone): the session ends and its pictures go */
    fun answeredElsewhere() {
        if (phase == QuizPhase.SENDING || phase == QuizPhase.SENT || phase == QuizPhase.ANSWERED_ELSEWHERE) return
        phase = QuizPhase.ANSWERED_ELSEWHERE
        changed()
        close()
    }

    /** Called (main thread) when asking for a shuffle failed; the question stays as it was but without its old answer */
    var onShuffleFailed: (() -> Unit)? = null

    private fun signature(q: T3Question) = q.options.joinToString("|") { it.id }

    private var watching = false
    private val inboxChanged: () -> Unit = {
        T3Sync.cached(app).firstOrNull { it.threadId == threadId && it.requestId == requestId }?.let { update(it) }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (shuffling.isEmpty() && quiz.pendingShuffles.isEmpty()) { stopWatching(); return }
            NET.execute { T3Sync.refresh(app, force = true) }
            main.postDelayed(this, POLL_MS)
        }
    }

    /** While shuffles are being made: the inbox is read now and then (a silent push does it sooner) so the new options drop in */
    private fun startWatching() {
        if (watching) return
        watching = true
        T3Sync.addListener(inboxChanged)
        main.postDelayed(poll, POLL_MS)
    }

    private fun stopWatching() {
        if (!watching) return
        watching = false
        T3Sync.removeListener(inboxChanged)
        main.removeCallbacks(poll)
    }

    /** A newer copy of the quiz from the inbox: new options for shuffled questions, the pending shuffles, the settings */
    fun update(next: T3Item) {
        val newQuiz = next.quiz ?: return
        if (phase == QuizPhase.SENDING || phase == QuizPhase.SENT) return
        item = next
        val old = quiz
        quiz = newQuiz
        order = QuizLogic.order(order, newQuiz)
        // A question whose options changed starts over: the old picks were of options that are gone
        val ids = newQuiz.questions.map { it.id }.toSet()
        drafts = drafts.filter { (id, _) -> id in ids }.filter { (id, _) ->
            val before = old.questions.firstOrNull { it.id == id }
            val after = newQuiz.questions.firstOrNull { it.id == id }
            before == null || after == null || signature(before) == signature(after)
        }
        val now = System.currentTimeMillis()
        shuffling.entries.removeAll { (id, s) ->
            val q = newQuiz.questions.firstOrNull { it.id == id }
            q == null || id !in newQuiz.pendingShuffles && (signature(q) != s.signature || now - s.at > SHUFFLE_GRACE_MS)
        }
        if (shuffling.isEmpty() && newQuiz.pendingShuffles.isEmpty()) stopWatching() else startWatching()
        changed()
    }

    // --- Pictures ---

    fun bitmap(mockupId: String?): Bitmap? = mockupId?.let { bitmaps[it] }

    /** Whether the picture couldn't be had (the option shows without it) */
    fun hasFailed(mockupId: String?) = mockupId != null && mockupId in failed

    /** The picture for [mockupId], fetched from T3 Mod once and drawn on the phone; listeners hear when it's there */
    fun ensureMockup(mockupId: String?) {
        if (mockupId == null || mockupId in bitmaps || mockupId in failed || !loading.add(mockupId)) return
        val meta = quiz.mockups[mockupId]
        val api = T3Api.from(app)
        val env = item.environmentId
        NET.execute {
            val body = try { api?.mockup(threadId, requestId, mockupId, env) } catch (e: T3Failure) { null }
            main.post { picture(mockupId, body?.bytes, body?.contentType.orEmpty(), meta?.isHtml == true, meta?.width, meta?.height) }
        }
    }

    private fun picture(id: String, bytes: ByteArray?, contentType: String, htmlKind: Boolean, width: Int?, height: Int?) {
        if (bytes == null || bytes.isEmpty()) return settled(id, null)
        val type = contentType.substringBefore(';').trim().lowercase()
        val asHtml = htmlKind || type == "text/html" || type == "image/svg+xml"
        if (!asHtml) return settled(id, MockupRenderer.decodeImage(bytes))
        var html = String(bytes, Charsets.UTF_8)
        if (type == "image/svg+xml") html = "<!doctype html><html><body style=\"margin:0\">$html</body></html>"
        val renderer = renderer ?: MockupRenderer(app).also { renderer = it }
        renderer.render(html, width ?: DEFAULT_WIDTH, height ?: DEFAULT_HEIGHT) { settled(id, it) }
    }

    private fun settled(id: String, bitmap: Bitmap?) {
        loading.remove(id)
        if (bitmap == null) failed.add(id) else bitmaps[id] = bitmap
        changed()
    }

    /** The picture's shape (width over height), from its size when it came, else what was asked */
    fun ratio(mockupId: String?): Float {
        bitmap(mockupId)?.let { return it.width.toFloat() / it.height }
        val m = mockupId?.let { quiz.mockups[it] }
        return (m?.width ?: DEFAULT_WIDTH).toFloat() / (m?.height ?: DEFAULT_HEIGHT)
    }

    /** The session is over: its pictures go and the next visit to this quiz starts fresh */
    private fun close() {
        stopWatching()
        sessions.remove(key)
        bitmaps.clear()
        failed.clear()
    }

    companion object {
        private const val POLL_MS = 3_000L
        private const val SHUFFLE_GRACE_MS = 20_000L
        const val DEFAULT_WIDTH = 360
        const val DEFAULT_HEIGHT = 450

        private val NET = Executors.newFixedThreadPool(3)
        private val sessions = HashMap<String, QuizSession>()

        fun key(threadId: String, requestId: String) = "$threadId/$requestId"

        /** The session for the quiz [item] is, kept since it was opened (brought up to date with [item]); null for a non-quiz */
        fun of(context: Context, item: T3Item): QuizSession? {
            val requestId = item.requestId ?: return null
            if (item.quiz == null) return null
            val existing = sessions[key(item.threadId, requestId)]
            if (existing != null) { existing.update(item); return existing }
            return QuizSession(context.applicationContext, item.threadId, requestId, item).also { sessions[it.key] = it }
        }

        /** The kept inbox's copy of the quiz asked for, or the session's own when the inbox no longer has it */
        fun find(context: Context, threadId: String, requestId: String): T3Item? =
            T3Sync.cached(context).firstOrNull { it.threadId == threadId && it.requestId == requestId && it.quiz != null }

        fun existing(threadId: String, requestId: String): QuizSession? = sessions[key(threadId, requestId)]

        /** A fresh inbox read: a session whose quiz the server no longer lists was answered elsewhere. Main thread. */
        fun sweep(items: List<T3Item>) {
            val open = items.filter { it.quiz != null }.map { key(it.threadId, it.requestId.orEmpty()) }.toSet()
            sessions.values.toList().filter { it.key !in open }.forEach { it.answeredElsewhere() }
        }
    }
}
