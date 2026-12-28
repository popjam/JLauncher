package app.olauncher.ui.t3quiz

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import app.olauncher.R
import app.olauncher.ui.DataLists
import app.olauncher.t3.T3Outbox
import app.olauncher.t3.T3Held
import app.olauncher.t3.T3OutState
import app.olauncher.t3.machineWords
import app.olauncher.t3.T3SendOutcome
import app.olauncher.t3.T3Outgoing
import app.olauncher.t3.T3Added
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3AssistantStore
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
import app.olauncher.t3.T3RestartRules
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

    CLOSED,
}

class QuizSession private constructor(private val app: Context, val threadId: String, val requestId: String, first: T3Item, startClosed: Boolean = false) {

    var item: T3Item = first
        private set
    var quiz: T3Quiz = first.quiz!!
        private set
    var order: List<String> = QuizLogic.order(emptyList(), quiz)
        private set
    var drafts: Map<String, QDraft> = QuizDraftStore.load(app, key(threadId, requestId)).filterKeys { id -> quiz.questions.any { it.id == id } }
        private set
    var phase = if (startClosed) QuizPhase.CLOSED else QuizPhase.IDLE
        private set

    private var rawItem: org.json.JSONObject? = if (startClosed) QuizDraftStore.closedItem(app, key(threadId, requestId)) else T3Sync.rawItem(app, threadId, requestId)
    private var meta = QuizDraftStore.meta(app, key(threadId, requestId))
    private var savedSig: String? = null
    private var server: String? = T3AssistantStore.serverFor(app, null, threadId, requestId)

    var ofAssistant = T3AssistantStore.asked(app, first.key, threadId, requestId)
        private set

    private var missingSince = 0L
    private var askedAt = 0L
    private var refusedAt = 0L
    private var asking = false
    private var closedAt = 0L

    val isMissing get() = missingSince != 0L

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

    private val closed get() = phase == QuizPhase.WAITING_VOICE || phase == QuizPhase.SENDING || phase == QuizPhase.SENT || phase == QuizPhase.CLOSED

    private fun api() = T3AssistantStore.apiAt(app, server)

    private val voicePending = HashMap<String, Int>()

    var page: Pair<Int, android.os.Bundle>? = null

    fun hasVoicePending(id: String) = (voicePending[id] ?: 0) > 0

    fun voiceWords(id: String) {
        val q = answerable(id) ?: return
        val target = QuizLogic.boxTarget(q, draft(id))
        voicePending[id] = (voicePending[id] ?: 0) + 1
        T3VoiceSend.words(app) { file, words -> voiceIn(id, target, file, words) }
    }

    fun addWords(id: String, words: String) {
        if (sessions[key] !== this || closed || phase == QuizPhase.ANSWERED_ELSEWHERE) return
        val q = answerable(id) ?: return
        drafts = drafts + (id to QuizLogic.addWords(q, draft(id), QuizLogic.boxTarget(q, draft(id)), words))
        changed()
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
    private val onDrafts: (String) -> Unit = { k ->
        if (k.startsWith("quiz:$threadId/$requestId/")) {
            attachedCache.remove(k.substringAfterLast('/'))
            edited()
        }
    }

    init {
        T3Drafts.addListener(onDrafts)
        if (!startClosed) prefill()
        savedSig = draftsSig()
    }

    private fun prefill() {
        val server = item.progress ?: return
        val serverAt = server.updatedAt?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
        val local = progressNow()
        val sig = T3Models.progressJson(local).toString()
        val same = QuizLogic.progress(quiz, QuizLogic.fromProgress(quiz, server), emptySet(), settings.followUps) == local.map { a -> a.copy(hasDrawing = false, hasFiles = false) }
        if (QuizLogic.useServerProgress(server, serverAt, drafts.isNotEmpty(), meta.editedAt, local.isNotEmpty() && sig != meta.sentSig, same)) {
            drafts = QuizLogic.fromProgress(quiz, server)
            QuizDraftStore.save(app, key, drafts)
            meta = QuizDraftStore.Meta(System.currentTimeMillis(), T3Models.progressJson(progressNow()).toString())
            QuizDraftStore.saveMeta(app, key, meta)
        }
    }

    private fun filesFor(): Set<String> = quiz.questions.filter { attached(it.id).isNotEmpty() }.map { it.id }.toSet()

    private fun progressNow() = QuizLogic.progress(quiz, drafts, filesFor(), settings.followUps)

    fun hasProgress(): Boolean = QuizLogic.hasProgress(drafts, filesFor())

    private fun draftsSig(): String = drafts.entries.sortedBy { it.key }.joinToString("|") { (id, d) ->
        "$id=${QuizDraftStore.toJson(d)}:${d.drawings.keys.sorted()}"
    }

    private val uploadProgress = Runnable { flushProgress() }

    private fun edited() {
        if (closed) return
        meta = QuizDraftStore.Meta(System.currentTimeMillis(), meta.sentSig)
        QuizDraftStore.saveMeta(app, key, meta)
        main.removeCallbacks(uploadProgress)
        main.postDelayed(uploadProgress, PROGRESS_MS)
    }

    fun flushProgress() {
        main.removeCallbacks(uploadProgress)
        if (closed || phase == QuizPhase.ANSWERED_ELSEWHERE) return
        val answers = progressNow()
        val sig = T3Models.progressJson(answers).toString()
        if (sig == meta.sentSig || answers.isEmpty() && meta.sentSig == null) return
        val api = api() ?: return
        val env = item.environmentId
        NET.execute {
            val ok = runCatching { api.progress(threadId, requestId, answers, env) }.isSuccess
            if (ok) main.post {
                meta = QuizDraftStore.Meta(meta.editedAt, sig)
                if (sessions[key] === this) QuizDraftStore.saveMeta(app, key, meta)
            }
        }
    }

    private val askAgain = Runnable { if (isMissing) askServer() }

    fun missing() {
        if (closed || phase == QuizPhase.ANSWERED_ELSEWHERE) return
        val now = System.currentTimeMillis()
        if (missingSince == 0L) {
            missingSince = QuizDraftStore.missingSince(app, key) ?: now
            rawItem?.let { QuizDraftStore.keepMissing(app, key, it, missingSince) }
            DataLists.changed()
        }
        if (QuizPresence.mayAsk(askedAt, now)) askServer()
    }

    private fun askServer() {
        if (asking || closed || phase == QuizPhase.ANSWERED_ELSEWHERE) return
        val api = api() ?: return
        main.removeCallbacks(askAgain)
        asking = true
        askedAt = System.currentTimeMillis()
        val local = progressNow()
        val serverAt = item.progress?.updatedAt?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
        val answers = QuizPresence.answers(local, meta.editedAt, item.progress, serverAt)
        val sig = T3Models.progressJson(answers).toString()
        val env = item.environmentId
        NET.execute {
            var failure: T3Failure? = null
            try { api.progress(threadId, requestId, answers, env) } catch (e: T3Failure) { failure = e }
            main.post {
                asking = false
                if (failure == null && answers == local) meta = QuizDraftStore.Meta(meta.editedAt, sig)
                heard(failure)
            }
        }
    }

    private fun ownersWord(): Boolean {
        val store = T3Store(app)
        val env = item.environmentId
        return server != store.server || env == null || env == T3RestartRules.localEnvironment(store.projectsJson)
    }

    private fun heard(failure: T3Failure?) {
        if (!isMissing || closed || sessions[key] !== this) return
        val now = System.currentTimeMillis()
        when (QuizPresence.verdict(failure?.status, failure?.reason, ownersWord(), refusedAt, missingSince, now)) {
            QuizPresence.Verdict.CLOSED -> answeredElsewhere()
            QuizPresence.Verdict.OPEN -> {
                refusedAt = 0L
                missingSince = now
                rawItem?.let { QuizDraftStore.keepMissing(app, key, it, now) }
            }
            QuizPresence.Verdict.ASK_AGAIN -> {
                if (refusedAt == 0L) refusedAt = now
                main.postDelayed(askAgain, QuizPresence.ASK_AGAIN_MS)
            }
            QuizPresence.Verdict.UNSURE -> if (listeners.isNotEmpty()) main.postDelayed(askAgain, QuizPresence.RETRY_MS)
        }
    }

    private fun listed() {
        main.removeCallbacks(askAgain)
        refusedAt = 0L
        askedAt = 0L
        if (missingSince == 0L) return
        missingSince = 0L
        QuizDraftStore.forgetMissing(app, key)
        DataLists.changed()
    }

    private var readingAgain = false

    private fun reopen(): Boolean {
        val now = System.currentTimeMillis()
        if (!QuizPresence.reopens(closedAt, now)) {
            if (!readingAgain) {
                readingAgain = true
                main.postDelayed({
                    readingAgain = false
                    if (phase == QuizPhase.CLOSED) NET.execute { T3Sync.refresh(app, force = true) }
                }, QuizPresence.RELISTED_MS)
            }
            return false
        }
        phase = QuizPhase.IDLE
        closedAt = 0L
        QuizDraftStore.forgetClosed(app, key)
        return true
    }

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
        saveDrafts()
        listeners.toList().forEach { it() }
    }

    private fun saveDrafts() {
        if (phase == QuizPhase.SENT || phase == QuizPhase.ANSWERED_ELSEWHERE) return
        QuizDraftStore.save(app, key, drafts)
        val sig = draftsSig()
        if (sig != savedSig) {
            savedSig = sig
            edited()
        }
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
        saveDrafts()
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
        if (!quiz.shuffleAvailable) {
            drafts = drafts + (id to QuizLogic.defer(draft(id), kind, steer))
            agentStopped()
            resend = null
            send(pendingShuffles())
            return
        }
        val env = item.environmentId
        var asked = false
        val withShuffle = { deferred: Set<String> ->
            send(deferred + id, stopped = { QuizLogic.answers(quiz, drafts + (id to QuizLogic.defer(draft(id), kind, steer)), deferred, settings.followUps) }) { api ->
                if (!asked) { api.shuffle(threadId, requestId, id, steer, env, kind); asked = true }
            }
        }
        resend = withShuffle
        withShuffle(pendingShuffles())
    }

    private fun agentStopped() = Toast.makeText(app, app.getString(R.string.t3q_agent_stopped), Toast.LENGTH_SHORT).show()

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

    private fun send(deferred: Set<String> = emptySet(), stopped: (() -> List<app.olauncher.t3.T3Answer>)? = null, first: ((T3Api) -> Unit)? = null) {
        if (voicePending.isNotEmpty()) {
            afterVoice = { send(deferred, stopped, first) }
            phase = QuizPhase.WAITING_VOICE
            changed()
            return
        }
        phase = QuizPhase.SENDING
        stopWatching()
        val answers = QuizLogic.answers(quiz, drafts, deferred, settings.followUps)
        val ifStopped = stopped?.invoke()
        val files = quiz.questions.filter { q -> q.id !in deferred && QuizLogic.shows(quiz, drafts, q, settings.followUps) }
            .associate { q -> q.id to attached(q.id) }.filterValues { it.isNotEmpty() }
        if (first == null && T3Held.holds(app, item.environmentId)) return hold(answers, files)
        sentWithFiles = files.isNotEmpty()
        changed()
        val api = api()
        val env = item.environmentId
        val said = answersSoFar()
        NET.execute {
            var failure: T3Failure? = null
            var kept: T3Outgoing? = null
            var toSend = answers
            var asked = first == null
            val result = try {
                if (api == null) throw T3Failure(0, "Not signed in")
                try {
                    first?.invoke(api)
                } catch (e: T3Failure) {
                    if (!e.agentStopped || ifStopped == null) throw e
                    toSend = ifStopped
                    main.post { agentStopped() }
                }
                asked = true
                kept = T3Held.holdAnswers(app, item, toSend, files, said, T3OutState.SENDING)
                val ids = files.mapValues { (_, list) ->
                    list.map { a ->
                        val file = java.io.File(a.path ?: "")
                        if (!file.isFile) throw T3Failure(400, app.getString(R.string.t3p_file_gone, a.name))
                        api.uploadAttachment(env, a.name, a.mimeType.ifBlank { T3Files.guessMime(a.name) }, file.length()) { out ->
                            file.inputStream().use { it.copyTo(out) }
                        }.id
                    }
                }
                api.answer(threadId, requestId, toSend.map { a -> ids[a.questionId]?.let { a.copy(attachmentIds = it) } ?: a }, env)
                QuizPhase.SENT
            } catch (e: T3Failure) {
                if (e.unauthorized) T3Sync.signedOut(app)
                failure = e
                if (e.answered) QuizPhase.ANSWERED_ELSEWHERE else QuizPhase.FAILED
            }
            val waits = kept?.takeIf { failure?.let { e -> T3Held.keeps(app, env, item.machine, e) } == true }
            if (waits == null) kept?.let { T3Held.release(app, it) }
            main.post { if (waits != null) hold(toSend, files, waits) else finishSend(result, failure) }
        }
    }

    private fun hold(answers: List<app.olauncher.t3.T3Answer>, files: Map<String, List<T3Added>>, kept: T3Outgoing? = null) {
        if (kept != null) T3Held.waitFor(app, kept) else T3Held.holdAnswers(app, item, answers, files, answersSoFar())
        QuizDraftStore.save(app, key, drafts)
        held = true
        sentWithFiles = false
        phase = QuizPhase.SENT
        changed()
        if (kept != null) Toast.makeText(app, T3Held.words(app, item.environmentId), Toast.LENGTH_SHORT).show()
        stopWatching()
        main.removeCallbacks(uploadProgress)
        forgetMissing()
        T3Drafts.removeListener(onDrafts)
        if (sessions[key] === this) sessions.remove(key)
    }

    val hasAttached: Boolean get() = quiz.questions.any { attached(it.id).isNotEmpty() }

    var offlineWords: String? = null
        private set

    var sentWithFiles = false
        private set

    var held = false
        private set

    private fun finishSend(result: QuizPhase, failure: T3Failure? = null) {
        offlineWords = failure?.takeIf { it.ownerOffline }?.machineWords(app, item.machine)
        if (result == QuizPhase.ANSWERED_ELSEWHERE && hasProgress()) {
            keepClosed()
            T3Sync.dropRequest(app, threadId, requestId)
            Toast.makeText(app, app.getString(R.string.t3q_closed), Toast.LENGTH_SHORT).show()
            return
        }
        phase = result
        if (result == QuizPhase.SENT || result == QuizPhase.ANSWERED_ELSEWHERE) {
            T3Outbox.dropHeld(app, item.key)
            T3Sync.dropRequest(app, threadId, requestId)
            NET.execute { T3Sync.refresh(app, force = true) }
        }
        changed()
        if (result == QuizPhase.SENT && sentWithFiles) Toast.makeText(app, app.getString(R.string.t3q_sent), Toast.LENGTH_SHORT).show()
        if (result == QuizPhase.FAILED) {
            Toast.makeText(app, offlineWords ?: app.getString(R.string.t3q_send_failed), Toast.LENGTH_SHORT).show()
        }
        else close()
    }

    // --- Shuffle ---

    fun shuffle(id: String, kind: String = T3PendingShuffle.SHUFFLE) {
        val q = question(id) ?: return
        if (closed) return
        val d = draft(id)
        val steer = d.custom?.trim()?.takeIf { it.isNotEmpty() && !d.youDecide }
        if (steer != null) drafts = drafts + (id to d.copy(custom = null))
        if (kind == T3PendingShuffle.SHUFFLE) drafts = drafts.filterKeys { other -> question(other)?.parentQuestionId != id }
        if (!quiz.shuffleAvailable) return deferShuffle(id, kind, steer)
        shuffling[id] = Shuffling(signature(q), System.currentTimeMillis(), kind)
        setShown.remove(id)
        if (movesOn(q, kind)) {
            when (val on = QuizLogic.onward(pages().map { it.id }, id, pendingShuffles(), ::isOpen)) {
                is QuizLogic.Onward.To -> jumpTo = on.id
                QuizLogic.Onward.Leave -> leaves = true
            }
            if (!q.isFollowUp) order = QuizLogic.toBack(order, id)
        }
        changed()
        startWatching()
        val api = api()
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
                when {
                    failure.agentStopped -> {
                        if (closed) return@post changed()
                        val left = away
                        deferShuffle(id, kind, steer)
                        if (left) sendAtOnce()
                        return@post
                    }
                    failure.answered -> { answeredElsewhere(); T3Sync.dropRequest(app, threadId, requestId) }
                    away -> {
                        Toast.makeText(app, app.getString(R.string.t3q_shuffle_failed), Toast.LENGTH_SHORT).show()
                        comeBack(id)
                    }
                    else -> onShuffleFailed?.invoke()
                }
                changed()
            }
        }
    }

    private fun deferShuffle(id: String, kind: String, steer: String?) {
        drafts = drafts + (id to QuizLogic.defer(draft(id), kind, steer))
        shuffling.remove(id)
        if (at == null || at == id) jumpTo = QuizLogic.after(quiz, drafts, order, id, settings.followUps)
        agentStopped()
        changed()
    }

    private var jumpTo: String? = null

    fun takeJump(): String? = jumpTo.also { jumpTo = null }

    private var leaves = false

    fun leavesNow() = leaves

    fun leave() {
        leaves = false
        away = true
    }

    fun mustLeave() { leaves = true }

    var away = false
        private set

    fun shown() { away = false }

    private fun comeBack(id: String) {
        at = id
        away = false
        QuizReturn.ready(this)
    }

    private fun movesOn(q: T3Question, kind: String) =
        if (kind == T3PendingShuffle.MOCKUPS) !settings.mockupsStay else !q.isFollowUp && !settings.shuffleStays

    fun drawing(): Set<String> = pendingShuffles().filter { id -> question(id)?.let { movesOn(it, pendingKind(id) ?: T3PendingShuffle.SHUFFLE) } == true }.toSet()

    private fun isOpen(id: String) = status(id) == QStatus.OPEN

    fun afterAnswer(id: String): QuizLogic.Onward? = QuizLogic.afterAnswer(pages().map { it.id }, id, drawing(), ::isOpen)

    fun onlyDrawings(): Boolean = QuizLogic.onlyDrawings(pages().map { it.id }, pendingShuffles(), ::isOpen)

    fun answeredElsewhere() {
        if (phase == QuizPhase.SENDING || phase == QuizPhase.SENT || phase == QuizPhase.ANSWERED_ELSEWHERE || phase == QuizPhase.CLOSED) return
        if (hasProgress()) return keepClosed()
        phase = QuizPhase.ANSWERED_ELSEWHERE
        changed()
        close()
    }

    private fun forgetMissing() {
        main.removeCallbacks(askAgain)
        missingSince = 0L
        refusedAt = 0L
        QuizDraftStore.forgetMissing(app, key)
    }

    private fun keepClosed() {
        stopWatching()
        forgetMissing()
        closedAt = System.currentTimeMillis()
        away = false
        main.removeCallbacks(uploadProgress)
        shuffling.clear()
        afterVoice = null
        phase = QuizPhase.CLOSED
        QuizDraftStore.save(app, key, drafts)
        rawItem?.let { QuizDraftStore.keepClosed(app, key, it) }
        bitmaps.clear()
        failed.clear()
        listeners.toList().forEach { it() }
        DataLists.changed()
    }

    fun attachedNames(): Map<String, List<String>> = quiz.questions.associate { q -> q.id to attached(q.id).map { it.name } }.filterValues { it.isNotEmpty() }

    fun answersSoFar(): String = QuizLogic.answersSoFar(quiz, drafts, attachedNames(), settings.followUps)

    fun sendAsReply(done: (T3Outgoing, T3SendOutcome, T3Failure?) -> Unit) {
        if (phase != QuizPhase.CLOSED) return
        val text = answersSoFar()
        val files = quiz.questions.flatMap { attached(it.id) }
        val drawn = drafts.flatMap { (qid, d) -> d.drawings.mapNotNull { (oid, dr) -> dr.png?.let { Triple(qid, oid, it) } } }
        val title = item.threadTitle.ifBlank { item.projectTitle }
        val env = item.environmentId
        val machine = item.machine
        val projectTitle = item.projectTitle
        val iconId = item.iconId
        phase = QuizPhase.SENDING
        NET.execute {
            val drawings = drawn.mapNotNull { (qid, oid, png) ->
                runCatching {
                    val f = java.io.File(T3Files.dir(app), "drawing-${System.currentTimeMillis()}-${qid.take(20)}-${oid.take(20)}.png".replace(Regex("[^A-Za-z0-9._-]"), "_"))
                    f.writeBytes(png)
                    T3Added(java.util.UUID.randomUUID().toString(), T3Added.Kind.IMAGE, f.name, f.absolutePath, "image/png", f.length())
                }.getOrNull()
            }
            val all = files + drawings
            val kept = all.take(T3Draft.MAX_FILES)
            T3Files.delete(all.drop(T3Draft.MAX_FILES))
            val out = T3Outgoing(
                id = java.util.UUID.randomUUID().toString(), reply = true, draftKey = T3Drafts.replyKey(threadId), title = title,
                draft = T3Draft(text = text, added = kept), environmentId = env, machine = machine, projectTitle = projectTitle,
                iconId = iconId, threadId = threadId, at = System.currentTimeMillis(),
            )
            main.post {
                T3Outbox.send(app, out) { outcome, failure -> done(out, outcome, failure) }
                quiz.questions.forEach { q -> T3Drafts.update(app, attachKey(q.id)) { T3Draft() } }
                phase = QuizPhase.SENT
                discard()
            }
        }
    }

    fun discard() {
        main.removeCallbacks(uploadProgress)
        if (phase != QuizPhase.SENT) phase = QuizPhase.ANSWERED_ELSEWHERE
        QuizDraftStore.forgetClosed(app, key)
        close()
        listeners.toList().forEach { it() }
    }

    /** Called (main thread) when asking for a shuffle failed; the question stays as it was */
    var onShuffleFailed: (() -> Unit)? = null

    /** What changes when a shuffle lands: the lists so far, the options and their pictures */
    private fun signature(q: T3Question) = "${sets(q.id)}:" + q.options.joinToString("|") { "${it.id}/${it.mockupId}" }

    private var watching = false
    private val inboxChanged: () -> Unit = {
        T3Sync.everyItem(app).firstOrNull { it.threadId == threadId && it.requestId == requestId }?.let { update(it) }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (shuffling.isEmpty() && quiz.pendingShuffles.isEmpty()) { stopWatching(); return }
            if (!away || QuizReturn.inFront) NET.execute { T3Sync.refresh(app, force = true) }
            main.postDelayed(this, if (away) AWAY_POLL_MS else POLL_MS)
        }
    }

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

    fun update(next: T3Item) {
        val newQuiz = next.quiz ?: return
        if (phase == QuizPhase.CLOSED && !reopen()) return
        if (closed) return
        listed()
        item = next
        server = T3AssistantStore.serverFor(app, next.key, threadId, requestId)
        ofAssistant = T3AssistantStore.asked(app, next.key, threadId, requestId)
        T3Sync.rawItem(app, threadId, requestId)?.let { rawItem = it }
        settings = readSettings()
        val old = quiz
        quiz = newQuiz
        order = QuizLogic.order(order, newQuiz)
        // What was said stays through a shuffle (picks from an earlier list still count); a question that got a new list shows it
        val ids = newQuiz.questions.map { it.id }.toSet()
        drafts = QuizLogic.prune(newQuiz, drafts.filterKeys { it in ids }, settings.followUps)
        for (id in ids) if (old.shuffleHistory[id].orEmpty().size != newQuiz.shuffleHistory[id].orEmpty().size) setShown.remove(id)
        val now = System.currentTimeMillis()
        val waited = (shuffling.keys + old.pendingShuffles).toList()
        shuffling.entries.removeAll { (id, s) ->
            val q = newQuiz.questions.firstOrNull { it.id == id }
            q == null || id !in newQuiz.pendingShuffles && (signature(q) != s.signature || now - s.at > SHUFFLE_GRACE_MS)
        }
        if (away) waited.firstOrNull { it in ids && !isShuffling(it) }?.let { comeBack(it) }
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
        val api = api()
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

    private fun close() {
        stopWatching()
        forgetMissing()
        away = false
        main.removeCallbacks(uploadProgress)
        sessions.remove(key)
        QuizDraftStore.forgetClosed(app, key)
        QuizDraftStore.forget(app, key)
        clearAttached()
        T3Drafts.removeListener(onDrafts)
        attachedCache.clear()
        bitmaps.clear()
        failed.clear()
    }

    companion object {
        private const val POLL_MS = 3_000L
        private const val AWAY_POLL_MS = 15_000L
        private const val PROGRESS_MS = 4_000L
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
            val closed = QuizDraftStore.closedItem(context, key(item.threadId, requestId)) != null && T3Sync.everyItem(context).none { it.threadId == item.threadId && it.requestId == requestId }
            return QuizSession(context.applicationContext, item.threadId, requestId, item, closed).also { sessions[it.key] = it }
        }

        fun missingItem(context: Context, threadId: String, requestId: String): T3Item? =
            QuizDraftStore.missingItem(context, key(threadId, requestId))?.let { runCatching { T3Models.item(it) }.getOrNull() }?.takeIf { it.quiz != null }

        fun missingItems(context: Context): List<T3Item> =
            QuizDraftStore.missing(context).mapNotNull { (_, o) -> runCatching { T3Models.item(o) }.getOrNull()?.takeIf { it.quiz != null && it.requestId != null } }

        fun assistants(threadId: String, requestId: String?): Boolean =
            requestId != null && sessions[key(threadId, requestId)]?.let { it.isMissing && it.ofAssistant } == true

        fun awaiting(): Boolean = sessions.values.any { it.away }

        fun onlyDrawings(context: Context, item: T3Item): Boolean {
            val quiz = item.quiz ?: return false
            sessions[key(item.threadId, item.requestId.orEmpty())]?.let { return it.onlyDrawings() }
            val drafts = QuizDraftStore.load(context, key(item.threadId, item.requestId.orEmpty()))
            return QuizLogic.onlyDrawings(QuizLogic.pages(QuizLogic.order(emptyList(), quiz), quiz, drafts).map { it.id }, quiz.pendingShuffles) { id ->
                quiz.questions.firstOrNull { it.id == id }?.let { QuizLogic.status(quiz, it, drafts[id] ?: QDraft()) } == QStatus.OPEN
            }
        }

        fun closedItem(context: Context, threadId: String, requestId: String): T3Item? =
            QuizDraftStore.closedItem(context, key(threadId, requestId))?.let { runCatching { T3Models.item(it) }.getOrNull() }?.takeIf { it.quiz != null }

        fun closedItems(context: Context): List<T3Item> =
            QuizDraftStore.closed(context).mapNotNull { (_, o) -> runCatching { T3Models.item(o) }.getOrNull()?.takeIf { it.quiz != null && it.requestId != null } }

        fun discard(context: Context, threadId: String, requestId: String) {
            val k = key(threadId, requestId)
            sessions[k]?.let { return it.discard() }
            T3Drafts.dropAll(context, "quiz:$k/")
            QuizDraftStore.forgetClosed(context, k)
            QuizDraftStore.forget(context, k)
        }

        fun find(context: Context, threadId: String, requestId: String): T3Item? =
            T3Sync.everyItem(context).firstOrNull { it.threadId == threadId && it.requestId == requestId && it.quiz != null }

        fun existing(threadId: String, requestId: String): QuizSession? = sessions[key(threadId, requestId)]

        fun sweep(context: Context, items: List<T3Item>, before: String?) {
            val listed = items.filter { it.quiz != null }.associateBy { key(it.threadId, it.requestId.orEmpty()) }
            val open = listed.keys
            for ((k, item) in listed) {
                val s = sessions[k]
                if (s != null) {
                    if (s.phase == QuizPhase.CLOSED) s.update(item) else s.listed()
                    continue
                }
                if (QuizDraftStore.closedItem(context, k) != null) QuizDraftStore.forgetClosed(context, k)
                QuizDraftStore.forgetMissing(context, k)
            }
            sessions.values.toList().filter { it.key !in open }.forEach { it.missing() }
            val onTheWay = T3Held.quizzes(context)
            for (k in QuizDraftStore.keys(context)) {
                if (k in open || k in onTheWay || sessions.containsKey(k) || QuizDraftStore.closedItem(context, k) != null) continue
                val thread = k.substringBefore('/')
                val request = k.substringAfter('/')
                val raw = T3Sync.rawItem(context, thread, request, before) ?: QuizDraftStore.missingItem(context, k)
                val withFiles = raw?.optJSONObject("quiz")?.optJSONArray("questions")?.let { qs ->
                    (0 until qs.length()).mapNotNull { qs.optJSONObject(it)?.optString("id") }.filter { T3Drafts.get(context, "quiz:$k/$it").files.isNotEmpty() }
                }.orEmpty()
                if (raw == null) continue
                val item = if (QuizLogic.hasProgress(QuizDraftStore.load(context, k), withFiles)) runCatching { T3Models.item(raw) }.getOrNull() else null
                if (item?.quiz == null) { QuizDraftStore.forget(context, k); continue }
                val s = QuizSession(context.applicationContext, thread, request, item)
                sessions[k] = s
                s.rawItem = raw
                s.missing()
            }
        }
    }
}
