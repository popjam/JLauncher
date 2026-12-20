package app.olauncher.ui.t3quiz

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import app.olauncher.R
import app.olauncher.t3.T3Added
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Draft
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Files
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Fill
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Models
import app.olauncher.t3.T3Option
import app.olauncher.t3.T3PendingShuffle
import app.olauncher.t3.T3Question
import app.olauncher.t3.T3Quiz
import app.olauncher.t3.T3QuizSettings
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Sync
import app.olauncher.t3.T3Push
import app.olauncher.t3.T3VoiceSend
import java.util.concurrent.Executors

/** Where a quiz is on its way out */
enum class QuizPhase {
    /** Being answered */
    IDLE,

    WAITING_VOICE,

    SENDING,
    SENT,

    /** Answered on the PC (or another phone) first */
    ANSWERED_ELSEWHERE,

    /** Couldn't be sent; the answers are kept */
    FAILED,
}

/**
 * One quiz being answered on the phone: what has been done to each question, their order (a shuffle that moves on sends
 * its question to the back), which of a question's lists is shown, the mockups' pictures, the shuffles waiting for new
 * options, and the send. It lives while the app does, so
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
    var drafts: Map<String, QDraft> = QuizDraftStore.load(app, key(threadId, requestId)).filterKeys { id -> quiz.questions.any { it.id == id } }
        private set
    var phase = QuizPhase.IDLE
        private set

    /** The question the pages were last on, so coming back finds it */
    var at: String? = null

    /** The shared quiz settings (shuffle stay/move, Mock it up, Unfinished shuffle, Follow-ups), from the kept inbox */
    var settings: T3QuizSettings = readSettings()
        private set

    private fun readSettings(): T3QuizSettings = T3Store(app).inboxJson?.let { T3Models.inboxQuizSettings(it) } ?: T3QuizSettings()

    private class Shuffling(val signature: String, val at: Long, val kind: String)

    private val shuffling = LinkedHashMap<String, Shuffling>()
    private val listeners = mutableListOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private var renderer: MockupRenderer? = null
    private var renderHostRef: java.lang.ref.WeakReference<android.view.ViewGroup>? = null

    fun setRenderHost(host: android.view.ViewGroup?) {
        renderHostRef = host?.let { java.lang.ref.WeakReference(it) }
        renderer?.host = host
    }

    private val bitmaps = HashMap<String, Bitmap>()
    private val failed = HashSet<String>()
    private val loading = HashSet<String>()
    private val attempts = HashMap<String, Int>()

    val key get() = key(threadId, requestId)

    private val closed get() = phase == QuizPhase.WAITING_VOICE || phase == QuizPhase.SENDING || phase == QuizPhase.SENT

    private val voicePending = HashMap<String, Int>()

    var page: Pair<Int, android.os.Bundle>? = null

    fun hasVoicePending(id: String) = (voicePending[id] ?: 0) > 0

    fun voiceWords(id: String) {
        val q = answerable(id) ?: return
        val target = QuizLogic.boxTarget(q, draft(id))
        voicePending[id] = (voicePending[id] ?: 0) + 1
        T3VoiceSend.words(app) { file, words -> voiceIn(id, target, file, words) }
    }

    private fun voiceIn(id: String, target: String?, file: java.io.File?, words: String?) {
        val left = (voicePending[id] ?: 1) - 1
        if (left > 0) voicePending[id] = left else voicePending.remove(id)
        if (sessions[key] !== this || phase == QuizPhase.SENDING || phase == QuizPhase.SENT || phase == QuizPhase.ANSWERED_ELSEWHERE) return
        if (words != null) answerable(id)?.let { q -> drafts = drafts + (id to QuizLogic.addWords(q, draft(id), target, words)) }
        if (phase == QuizPhase.WAITING_VOICE) {
            if (words == null) {
                phase = QuizPhase.IDLE
                afterVoice = null
                changed()
                T3Push.voiceNotSent(app, file?.exists() == true, page, "quiz:$key")
                return
            }
            if (voicePending.isEmpty()) {
                val go = afterVoice ?: { send(pendingShuffles()) }
                afterVoice = null
                phase = QuizPhase.IDLE
                return go()
            }
        }
        changed()
    }

    fun attachKey(questionId: String) = "quiz:$threadId/$requestId/$questionId"

    private val attachedCache = HashMap<String, List<T3Added>>()
    private val onDrafts: (String) -> Unit = { k -> if (k.startsWith("quiz:$threadId/$requestId/")) attachedCache.remove(k.substringAfterLast('/')) }

    init { T3Drafts.addListener(onDrafts) }

    fun attached(questionId: String): List<T3Added> =
        attachedCache.getOrPut(questionId) { T3Drafts.get(app, attachKey(questionId)).files }

    private fun clearAttached() {
        quiz.questions.forEach { q ->
            val k = attachKey(q.id)
            val files = T3Drafts.get(app, k).files
            if (files.isEmpty()) return@forEach
            T3Files.delete(files)
            T3Drafts.update(app, k) { T3Draft() }
        }
    }

    fun addListener(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }
    private fun changed() {
        QuizDraftStore.save(app, key, drafts)
        listeners.toList().forEach { it() }
    }

    fun question(id: String): T3Question? = quiz.questions.firstOrNull { it.id == id }

    /** [id] with every option it has had, for the rules (a pick may be from an earlier list) */
    fun answerable(id: String): T3Question? = question(id)?.let { QuizLogic.answerable(quiz, it) }
    fun draft(id: String): QDraft = drafts[id] ?: QDraft()
    fun pages(): List<QPage> = QuizLogic.pages(order, quiz, drafts, settings.followUps)
    fun status(id: String): QStatus? = answerable(id)?.let { QuizLogic.status(it, draft(id)) }

    /** The questions waiting for new options (asked here, or still being made by the agent) */
    fun pendingShuffles(): Set<String> = quiz.pendingShuffles.toSet() + shuffling.keys
    fun isShuffling(id: String) = id in pendingShuffles()

    /** What [id] waits for: [T3PendingShuffle.SHUFFLE] (new options) or [T3PendingShuffle.MOCKUPS]; null when nothing */
    fun pendingKind(id: String): String? = shuffling[id]?.kind ?: quiz.pendingShuffleKinds.firstOrNull { it.questionId == id }?.kind

    // --- A question's lists (a shuffle keeps the earlier ones: "‹ 2 of 3 ›") ---

    private val setShown = HashMap<String, Int>()

    /** How many lists [id] has had, the current one included */
    fun sets(id: String): Int = quiz.shuffleHistory[id].orEmpty().size + 1

    /** The list shown for [id] (0 = the first); the newest unless the user paged back */
    fun shownSet(id: String): Int = (setShown[id] ?: Int.MAX_VALUE).coerceIn(0, sets(id) - 1)

    fun showSet(id: String, set: Int) {
        setShown[id] = set.coerceIn(0, sets(id) - 1)
        changed()
    }

    /** The options of the list shown for [id], in the order they're shown */
    fun shownOptions(id: String): List<T3Option> {
        val q = question(id) ?: return emptyList()
        return quiz.shuffleHistory[id]?.getOrNull(shownSet(id))?.options ?: q.ordered
    }

    // --- Answering ---

    /** Changes what has been done to question [id]. Nothing sends by itself: only the arrow on the last question does. */
    fun act(id: String, change: (T3Question, QDraft) -> QDraft) {
        if (closed) return
        val q = answerable(id) ?: return
        // A follow-up whose option was unticked goes, with what was said about it
        drafts = QuizLogic.prune(quiz, drafts + (id to change(q, draft(id))), settings.followUps)
        if (phase == QuizPhase.FAILED) phase = QuizPhase.IDLE
        changed()
    }

    /** What the bottom box of [id] shows: the targeted option's note, else the own answer */
    fun boxText(id: String): String = answerable(id)?.let { QuizLogic.boxText(it, draft(id)) }.orEmpty()

    /**
     * Text typed in [id]'s box, written into its answer at once (so it always goes out, whatever is tapped next). Quiet:
     * the page draws the note line itself, so typing doesn't redraw every page.
     */
    fun write(id: String, text: String) {
        if (closed) return
        val q = answerable(id) ?: return
        drafts = drafts + (id to QuizLogic.write(q, draft(id), text))
        if (phase == QuizPhase.FAILED) phase = QuizPhase.IDLE
    }

    /**
     * The arrow on the last question: what was typed and chosen goes out now, open questions as skipped. Returns false
     * (nothing sent) while a shuffle is still being made, so the quiz never goes out with options the user hasn't seen.
     */
    fun sendNow(): Boolean {
        if (closed) return true
        // Unfinished shuffle: Wait holds the send; Send rest now sends those questions as skipped (asked again later)
        val pending = pendingShuffles()
        if (!QuizLogic.readyToSend(quiz, drafts, pending, skipOpen = true, sendRest = settings.sendRest, order = order, followUps = settings.followUps)) return false
        send(pending)
        return true
    }

    /**
     * On the last question You decide sends at once: questions still waiting for a shuffle go as skipped, whatever the
     * Unfinished shuffle setting says
     */
    fun sendAtOnce() {
        if (closed) return
        send(pendingShuffles())
    }

    /**
     * On the last question Shuffle and Mock it up send at once: the shuffle is asked for first, then the answers go with
     * [id] skipped, and the server asks it again later as a new quiz. The steer is what was typed as the own answer.
     */
    fun shuffleAndSend(id: String, kind: String = T3PendingShuffle.SHUFFLE) {
        if (closed) return
        question(id) ?: return
        val d = draft(id)
        val steer = d.custom?.trim()?.takeIf { it.isNotEmpty() && !d.youDecide }
        if (steer != null) drafts = drafts + (id to d.copy(custom = null))
        if (kind == T3PendingShuffle.SHUFFLE) drafts = drafts.filterKeys { other -> question(other)?.parentQuestionId != id }
        val env = item.environmentId
        var asked = false
        val withShuffle = { deferred: Set<String> ->
            send(deferred + id) { api -> if (!asked) { api.shuffle(threadId, requestId, id, steer, env, kind); asked = true } }
        }
        resend = withShuffle
        withShuffle(pendingShuffles())
    }

    /** How a failed send is tried again when it wasn't a plain send (a shuffle first) */
    private var resend: ((Set<String>) -> Unit)? = null

    /** Fill the rest: every open question gets its recommended options or "you decide" */
    fun fillTheRest(mode: T3Fill) {
        if (closed) return
        drafts = QuizLogic.fillTheRest(quiz, drafts, mode, order, settings.followUps)
        changed()
    }

    /** Sends again after a failure */
    fun retry() {
        if (phase != QuizPhase.FAILED) return
        phase = QuizPhase.IDLE
        resend?.let { it(pendingShuffles()) } ?: sendNow()
    }

    /** Sends the answers, [deferred] as skipped; [first] runs on the same thread just before (a shuffle to ask for) */
    private var afterVoice: (() -> Unit)? = null

    private fun send(deferred: Set<String> = emptySet(), first: ((T3Api) -> Unit)? = null) {
        if (voicePending.isNotEmpty()) {
            afterVoice = { send(deferred, first) }
            phase = QuizPhase.WAITING_VOICE
            changed()
            return
        }
        phase = QuizPhase.SENDING
        stopWatching()
        changed()
        val answers = QuizLogic.answers(quiz, drafts, deferred, settings.followUps)
        sentWithFiles = hasAttached
        val files = quiz.questions.filter { q -> q.id !in deferred && QuizLogic.shows(quiz, drafts, q, settings.followUps) }
            .associate { q -> q.id to attached(q.id) }.filterValues { it.isNotEmpty() }
        val api = T3Api.from(app)
        val env = item.environmentId
        NET.execute {
            var failure: T3Failure? = null
            val result = try {
                if (api == null) throw T3Failure(0, "Not signed in")
                first?.invoke(api)
                val ids = files.mapValues { (_, list) ->
                    list.map { a ->
                        val file = java.io.File(a.path ?: "")
                        if (!file.isFile) throw T3Failure(400, app.getString(R.string.t3p_file_gone, a.name))
                        api.uploadAttachment(env, a.name, a.mimeType.ifBlank { T3Files.guessMime(a.name) }, file.length()) { out ->
                            file.inputStream().use { it.copyTo(out) }
                        }.id
                    }
                }
                api.answer(threadId, requestId, answers.map { a -> ids[a.questionId]?.let { a.copy(attachmentIds = it) } ?: a }, env)
                QuizPhase.SENT
            } catch (e: T3Failure) {
                if (e.unauthorized) T3Sync.signedOut(app)
                failure = e
                if (e.answered) QuizPhase.ANSWERED_ELSEWHERE else QuizPhase.FAILED
            }
            main.post { finishSend(result, failure) }
        }
    }

    val hasAttached: Boolean get() = quiz.questions.any { attached(it.id).isNotEmpty() }

    /** Why the last send failed, when it's worth saying: the item's machine is offline (its name) */
    var offlineMachine: String? = null
        private set

    var sentWithFiles = false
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
        if (result == QuizPhase.SENT && sentWithFiles) Toast.makeText(app, app.getString(R.string.t3q_sent), Toast.LENGTH_SHORT).show()
        if (result == QuizPhase.FAILED) {
            val why = offlineMachine?.let { if (it.isBlank()) app.getString(R.string.t3_offline) else app.getString(R.string.t3_machine_offline, it) }
            Toast.makeText(app, why ?: app.getString(R.string.t3q_send_failed), Toast.LENGTH_SHORT).show()
        }
        else close()
    }

    // --- Shuffle ---

    /**
     * Asks for new options for [id] ([T3PendingShuffle.SHUFFLE]), or new mockups of the same ones ([T3PendingShuffle.MOCKUPS]:
     * Mock it up, New mockups). The own answer in the box goes along as the steer. What was picked and typed stays (picks of
     * the old list still count); a shuffle lets the question's follow-ups go. Per the shared settings the question stays and
     * waits, or moves to the back and the pages go on; nothing sends until the new list is in (unless Send rest now).
     */
    fun shuffle(id: String, kind: String = T3PendingShuffle.SHUFFLE) {
        val q = question(id) ?: return
        if (closed) return
        val d = draft(id)
        val steer = d.custom?.trim()?.takeIf { it.isNotEmpty() && !d.youDecide }
        if (steer != null) drafts = drafts + (id to d.copy(custom = null))
        if (kind == T3PendingShuffle.SHUFFLE) drafts = drafts.filterKeys { other -> question(other)?.parentQuestionId != id }
        val stays = q.isFollowUp || if (kind == T3PendingShuffle.MOCKUPS) settings.mockupsStay else settings.shuffleStays
        shuffling[id] = Shuffling(signature(q), System.currentTimeMillis(), kind)
        setShown.remove(id)
        if (!stays) {
            val before = pages().map { it.id }
            order = QuizLogic.toBack(order, id)
            // The page moves on to the next question still open (else the one after it); the shuffled one comes round again
            val after = pages().map { it.id }.filter { it != id }
            jumpTo = after.firstOrNull { other -> !isShuffling(other) && status(other) == QStatus.OPEN }
                ?: before.getOrNull(before.indexOf(id) + 1)?.takeIf { it != id }
        }
        changed()
        startWatching()
        val api = T3Api.from(app)
        NET.execute {
            val failure = try {
                api?.shuffle(threadId, requestId, id, steer, item.environmentId, kind) ?: throw T3Failure(0, "Not signed in")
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

    /** Called (main thread) when asking for a shuffle failed; the question stays as it was */
    var onShuffleFailed: (() -> Unit)? = null

    /** What changes when a shuffle lands: the lists so far, the options and their pictures */
    private fun signature(q: T3Question) = "${sets(q.id)}:" + q.options.joinToString("|") { "${it.id}/${it.mockupId}" }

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
        if (closed) return
        item = next
        settings = readSettings()
        val old = quiz
        quiz = newQuiz
        order = QuizLogic.order(order, newQuiz)
        // What was said stays through a shuffle (picks from an earlier list still count); a question that got a new list shows it
        val ids = newQuiz.questions.map { it.id }.toSet()
        drafts = QuizLogic.prune(newQuiz, drafts.filterKeys { it in ids }, settings.followUps)
        for (id in ids) if (old.shuffleHistory[id].orEmpty().size != newQuiz.shuffleHistory[id].orEmpty().size) setShown.remove(id)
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
        renderer.host = renderHostRef?.get()
        renderer.render(html, width ?: DEFAULT_WIDTH, height ?: DEFAULT_HEIGHT) { settled(id, it) }
    }

    private fun settled(id: String, bitmap: Bitmap?) {
        loading.remove(id)
        if (bitmap == null) {
            val n = (attempts[id] ?: 0) + 1
            attempts[id] = n
            if (n < RENDER_TRIES) {
                main.postDelayed({ if (sessions[key] === this) ensureMockup(id) }, RETRY_MS)
                return
            }
            failed.add(id)
        } else bitmaps[id] = bitmap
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
        QuizDraftStore.forget(app, key)
        clearAttached()
        T3Drafts.removeListener(onDrafts)
        attachedCache.clear()
        bitmaps.clear()
        failed.clear()
    }

    companion object {
        private const val POLL_MS = 3_000L
        private const val SHUFFLE_GRACE_MS = 20_000L
        private const val RENDER_TRIES = 3
        private const val RETRY_MS = 700L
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
