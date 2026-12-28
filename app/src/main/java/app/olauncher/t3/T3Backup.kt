package app.olauncher.t3

import android.content.Context
import app.olauncher.helper.Reach
import org.json.JSONObject

data class T3BackupRef(val url: String, val machine: String) {
    companion object {
        fun parse(body: String?): T3BackupRef? {
            val o = runCatching { JSONObject(body ?: return null).optJSONObject("backup") }.getOrNull() ?: return null
            val url = o.optString("url").takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return null
            return T3BackupRef(url, o.optString("machine"))
        }
    }
}

class T3Failover(private val clock: () -> Long = System::currentTimeMillis) {

    @Volatile private var primaryFailedAt: Long? = null

    fun backupFirst(): Boolean = primaryFailedAt?.let { clock() - it < RETRY_PRIMARY_MS } == true

    fun primaryAnswered() { primaryFailedAt = null }

    fun primaryFailed(failure: T3Failure) {
        if (unreachable(failure)) primaryFailedAt = clock() else primaryAnswered()
    }

    fun <T> run(primary: () -> T, backup: (() -> T)?): T {
        if (backup == null) return primary()
        var backupTried = false
        if (backupFirst()) {
            backupTried = true
            try {
                return backup()
            } catch (_: T3Failure) {
            }
        }
        return try {
            primary().also { primaryAnswered() }
        } catch (e: T3Failure) {
            primaryFailed(e)
            if (backupTried || !unreachable(e)) throw e
            try {
                backup()
            } catch (_: T3Failure) {
                throw e
            }
        }
    }

    companion object {
        const val RETRY_PRIMARY_MS = 25_000L

        fun unreachable(failure: T3Failure): Boolean = failure.status == 0 || failure.status in 502..504

        fun <T> uploadThenSend(upload: () -> List<String>, send: (List<String>) -> T): T {
            val ids = upload()
            return try {
                send(ids)
            } catch (e: T3Failure) {
                if (ids.isEmpty() || e.status != 400 || e.message?.startsWith("An attached file is gone") != true) throw e
                send(upload())
            }
        }
    }
}

object T3Backup {

    private const val CONNECT_MS = 3_000

    val failover = T3Failover()

    fun ref(context: Context): T3BackupRef? = T3Store(context).backup

    fun learn(context: Context, body: String) {
        if (runCatching { JSONObject(body) }.isFailure) return
        val store = T3Store(context)
        val next = T3BackupRef.parse(body)
        if (next != store.backup) store.backup = next
    }

    fun <T> call(context: Context, counts: Boolean = true, block: (api: T3Api, onBackup: Boolean) -> T): T {
        val store = T3Store(context)
        val server = store.server
        val token = store.token
        if (server == null || token == null) throw T3Failure(0, "Not signed in")
        val backup = store.backup
        val primary = if (backup == null) T3Api(server, token, answered = Reach::serverAnswered) else T3Api(server, token, CONNECT_MS, Reach::serverAnswered)
        return try {
            failover.run({ block(primary, false) }, backup?.let { b -> { block(T3Api(b.url, token), true) } }).also { if (counts) Reach.answered() }
        } catch (e: T3Failure) {
            if (counts) Reach.failed(context, e)
            throw e
        }
    }

    fun send(context: Context, api: T3Api, onBackup: Boolean, text: String, clientRequestId: String, attachmentIds: List<String>, tapped: String? = null) {
        val body = api.assistantSend(text, clientRequestId, attachmentIds, tapped)
        T3AssistantStore.sent(context, T3AssistantSend.messageOf(body, clientRequestId, text))
        if (onBackup) T3BackupAnswers.expect(context, clientRequestId)
    }
}
