package app.olauncher.t3

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.olauncher.BuildConfig
import app.olauncher.R
import app.olauncher.helper.showToast
import kotlin.concurrent.thread

object T3ChatAct {

    private val main = Handler(Looper.getMainLooper())

    fun run(context: Context, item: T3Item, act: T3CardAct, values: List<String>) {
        val app = context.applicationContext
        val key = item.key
        if (!T3CardMemory.start(key)) return
        val server = T3AssistantStore.serverFor(app, key)
        var secret: String? = null
        if (act == T3CardAct.SEND && item.kind == T3Kind.SECRET) {
            if (!T3Requests.safeForSecrets(server, BuildConfig.DEBUG)) return fail(key, app.getString(R.string.t3r_tailscale))
            when (val body = T3Requests.secretBody(item, values, null)) {
                is T3Requests.SecretBody.Missing -> return fail(key, body.label?.let { app.getString(R.string.t3r_enter, it) } ?: app.getString(R.string.t3r_fill_all))
                is T3Requests.SecretBody.Ready -> secret = body.json
            }
        }
        val answers = when (act) {
            T3CardAct.YES -> T3Requests.yesNoAnswers(item, T3Requests.YES, null)
            T3CardAct.NO -> T3Requests.yesNoAnswers(item, T3Requests.NO, null)
            T3CardAct.PICK -> picked(item, values)
            T3CardAct.SEND -> if (item.kind == T3Kind.QUIZ) picked(item, values) else null
            else -> null
        }
        val decision = when (act) {
            T3CardAct.ALLOW -> "allow"
            T3CardAct.DENY -> "deny"
            T3CardAct.ALWAYS -> "always"
            else -> null
        }
        val hold: ((T3OutState) -> T3Outgoing)? = when {
            answers != null -> { { T3Held.holdAnswers(app, item, answers, emptyMap(), state = it) } }
            decision != null -> { { T3Held.holdApproval(app, item, decision, null, it) } }
            else -> null
        }
        if (hold != null && T3Held.holds(app, item.environmentId)) return held(app, item) { hold(T3OutState.WAITING) }
        val api = T3AssistantStore.apiFor(app, key) ?: return fail(key, app.getString(R.string.t3_cant_reach))
        T3AssistantStore.redraw()
        thread(name = "t3-card") {
            val request = item.requestId.orEmpty()
            val kept = hold?.invoke(T3OutState.SENDING)
            val failure = try {
                when {
                    act == T3CardAct.SEND && answers == null -> api.answerSecret(item.threadId, request, secret.orEmpty(), item.environmentId)
                    act == T3CardAct.DECLINE -> api.answerSecret(item.threadId, request, T3Requests.declineBody(), item.environmentId)
                    answers != null -> api.answer(item.threadId, request, answers, item.environmentId)
                    decision != null -> api.approve(item.threadId, request, decision, item.environmentId)
                    else -> api.dismiss(key)
                }
                null
            } catch (e: T3Failure) {
                e
            } finally {
                secret = null
            }
            if (failure == null) return@thread done(app, item)
            if (kept != null && T3Held.keeps(app, item.environmentId, item.machine, failure)) return@thread main.post { held(app, item) { T3Held.waitFor(app, kept) } }.let {}
            kept?.let { T3Held.release(app, it) }
            if (failure.unauthorized) return@thread main.post { T3Sync.signedOut(app) }.let {}
            if (T3ChatRequests.removes(failure.status, failure.reason)) {
                main.post { app.showToast(app.getString(when (failure.reason) { "already_answered" -> R.string.t3_already_answered; "agent_stopped" -> R.string.t3r_agent_stopped; else -> R.string.t3_item_gone })) }
                return@thread done(app, item)
            }
            fail(key, failure.message?.takeIf { failure.status != 0 && it.isNotBlank() } ?: app.getString(R.string.t3_cant_reach))
        }
    }

    fun drop(context: Context, item: T3Item) {
        val app = context.applicationContext
        val key = item.key
        if (!T3CardMemory.start(key)) return
        val api = T3AssistantStore.apiFor(app, key) ?: return refused(app, key, app.getString(R.string.t3_cant_reach))
        T3AssistantStore.redraw()
        thread(name = "t3-card-drop") {
            try {
                api.drop(key)
            } catch (failure: T3Failure) {
                if (failure.unauthorized) {
                    T3CardMemory.released(key)
                    main.post { T3Sync.signedOut(app) }
                    return@thread
                }
                if (failure.status != 404 && T3ChatRequests.removes(failure.status, failure.reason)) {
                    main.post { app.showToast(app.getString(if (failure.reason == "already_answered") R.string.t3_already_answered else R.string.t3_item_gone)) }
                    return@thread dropped(app, item)
                }
                main.post {
                    refused(app, key, when {
                        failure.status == 404 -> app.getString(R.string.t3j_update, item.machine)
                        failure.status != 0 && !failure.message.isNullOrBlank() -> failure.message!!
                        else -> app.getString(R.string.t3_cant_reach)
                    })
                }
                return@thread
            }
            dropped(app, item)
        }
    }

    private fun dropped(app: Context, item: T3Item) {
        item.requestId?.let { T3Sync.dropRequest(app, item.threadId, it, discard = true) }
        done(app, item)
    }

    private fun refused(app: Context, key: String, words: String) {
        T3CardMemory.released(key)
        app.showToast(words)
        T3AssistantStore.redraw()
    }

    fun snooze(context: Context, items: List<T3Item>, atMs: Long) {
        val app = context.applicationContext
        val minutes = T3ChatCards.snoozeMinutes(atMs, System.currentTimeMillis())
        thread(name = "t3-card-snooze") {
            items.forEach { item ->
                val failure = T3Sync.snooze(app, item.key, minutes)
                if (failure == null) T3AssistantStore.snoozeRequest(app, item.key, T3Assistant.iso(System.currentTimeMillis() + minutes * 60_000L))
                else main.post { app.showToast(failure.message?.takeIf { failure.status != 0 && it.isNotBlank() } ?: app.getString(R.string.t3_cant_reach)) }
            }
            T3AssistantStore.refresh(app)
            T3AssistantStore.redraw()
        }
    }

    private fun picked(item: T3Item, ids: List<String>): List<T3Answer>? {
        val q = T3ChatRequests.single(item) ?: return null
        return listOf(T3Answer(q.id, T3Status.ANSWERED, picks = ids.map { T3Pick(it) }))
    }

    private fun fail(key: String, words: String) {
        T3CardMemory.failed(key, words)
        T3AssistantStore.redraw()
    }

    private fun held(app: Context, item: T3Item, hold: () -> Unit) {
        hold()
        T3CardMemory.released(item.key)
        T3Push.cancel(app, null, null, null, item.key)
        app.showToast(T3Held.words(app, item.environmentId))
        T3AssistantStore.redraw()
    }

    private fun done(app: Context, item: T3Item) {
        T3Outbox.dropHeld(app, item.key)
        T3Push.cancel(app, null, null, null, item.key)
        T3AssistantStore.dropRequest(app, item.key)
        T3CardMemory.finished(item.key)
        item.requestId?.let { T3Sync.dropRequest(app, item.threadId, it) }
        T3AssistantStore.redraw()
        T3AssistantStore.refresh(app)
        T3Sync.refresh(app, force = true)
    }
}
