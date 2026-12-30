package app.olauncher.t3

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import org.json.JSONArray
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

sealed class T3BackupAnswer {
    object Waiting : T3BackupAnswer()
    object Nothing : T3BackupAnswer()
    class Arrived(val message: AssistantMessage) : T3BackupAnswer()

    companion object {
        fun of(chat: List<AssistantMessage>, clientRequestId: String): T3BackupAnswer {
            val at = chat.indexOfFirst { it.fromUser && it.clientRequestId == clientRequestId }
            if (at < 0) return Waiting
            val sent = chat[at]
            if (sent.answer == "failed") return Nothing
            if (sent.answer == "waiting") return Waiting
            val reply = chat.drop(at + 1).lastOrNull { !it.fromUser && !it.id.endsWith(":first") } ?: return Waiting
            return if (reply.read) Nothing else Arrived(reply)
        }
    }
}

object T3BackupAnswers {

    private const val FILE = "t3backup"
    private const val SHOWN = "shown"
    private const val PUSHED = "pushed"
    private const val KEPT = 50
    private const val FIRST_S = 30L
    private const val NEXT_S = 60L
    const val GIVE_UP_MS = 20 * 60_000L

    private val watchers = AtomicInteger()

    fun watching(on: Boolean) { if (on) watchers.incrementAndGet() else watchers.decrementAndGet() }

    val watched get() = watchers.get() > 0

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun ids(context: Context, list: String): List<String> = runCatching {
        val a = JSONArray(prefs(context).getString(list, "[]"))
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    @Synchronized
    private fun add(context: Context, list: String, id: String) {
        prefs(context).edit().putString(list, JSONArray((ids(context, list) - id + id).takeLast(KEPT)).toString()).apply()
    }

    fun shownHere(context: Context, messageId: String) = messageId in ids(context, SHOWN)

    fun pushed(context: Context, messageId: String) = add(context, PUSHED, messageId)

    fun seen(context: Context, messageId: String) = add(context, SHOWN, messageId)

    fun expect(context: Context, clientRequestId: String) =
        enqueue(context, clientRequestId, System.currentTimeMillis(), FIRST_S, ExistingWorkPolicy.KEEP)

    private fun enqueue(context: Context, id: String, sentAt: Long, delayS: Long, policy: ExistingWorkPolicy) {
        val work = OneTimeWorkRequestBuilder<T3BackupWorker>()
            .setInitialDelay(delayS, TimeUnit.SECONDS)
            .setInputData(workDataOf("id" to id, "at" to sentAt))
            .build()
        runCatching { WorkManager.getInstance(context.applicationContext).enqueueUniqueWork("t3-backup-$id", policy, work) }
    }

    fun check(context: Context, id: String, sentAt: Long) {
        val app = context.applicationContext
        if (!T3Store(app).signedIn || System.currentTimeMillis() - sentAt > GIVE_UP_MS) return
        if (!watched && T3AssistantStore.refresh(app) is T3AssistantStore.Result.Fresh) {
            val chat = T3AssistantStore.chat(app) ?: return
            when (val answer = T3BackupAnswer.of(chat.chat, id)) {
                T3BackupAnswer.Nothing -> return
                T3BackupAnswer.Waiting -> {}
                is T3BackupAnswer.Arrived -> return show(app, chat, answer.message)
            }
        }
        enqueue(app, id, sentAt, NEXT_S, ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    private fun show(app: Context, chat: AssistantChat, message: AssistantMessage) {
        if (message.id in ids(app, SHOWN) || message.id in ids(app, PUSHED)) return
        if ((T3Inbox.millis(chat.snoozedUntil) ?: 0) > System.currentTimeMillis()) return
        T3Push.onMessage(app, mapOf(
            "kind" to T3PushMessage.ASSISTANT,
            "title" to T3AssistantStore.name(app),
            "body" to message.text.take(500),
            "messageId" to message.id,
            "messageKind" to message.kind,
            "replyTo" to org.json.JSONArray(message.replyTo).toString(),
            "short" to message.short.orEmpty(),
            "quiet" to (T3Quiet.now(app) == true).toString(),
        ))
        seen(app, message.id)
    }

    fun clear(context: Context) = prefs(context).edit().clear().apply()
}

class T3BackupWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val id = inputData.getString("id") ?: return Result.success()
        T3BackupAnswers.check(applicationContext, id, inputData.getLong("at", 0))
        return Result.success()
    }
}
