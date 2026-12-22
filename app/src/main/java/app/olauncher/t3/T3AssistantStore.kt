package app.olauncher.t3

import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlin.concurrent.thread

object T3AssistantStore {

    private const val FILE = "t3assistant"
    private const val RECHECK_MS = 10 * 60_000L

    private val main = Handler(Looper.getMainLooper())
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    private val lock = Any()
    @Volatile private var refreshing = false

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    private fun changed() = main.post { listeners.forEach { it() } }

    @Volatile private var parsed: Pair<String?, AssistantChat?>? = null

    fun chat(context: Context): AssistantChat? {
        val json = prefs(context).getString("chat", null)
        parsed?.let { (j, c) -> if (j == json) return c }
        return T3Assistant.parse(json).also { parsed = json to it }
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
        parsed = null
        changed()
    }

    fun chatAt(context: Context): Long = prefs(context).getLong("chatAt", 0)

    @Volatile private var parsedRow: Pair<String?, AssistantInboxRow?>? = null

    fun inboxRow(context: Context): AssistantInboxRow? {
        val json = T3Store(context).inboxJson
        parsedRow?.let { (j, r) -> if (j == json) return r }
        return T3Assistant.parseInbox(json).also { parsedRow = json to it }
    }

    fun keptAt(context: Context): Long = maxOf(chatAt(context), T3Store(context).inboxAt)

    private fun chatFresher(context: Context): Boolean = T3Assistant.chatFresher(chatAt(context), T3Store(context).inboxAt)

    private fun unsupportedAt(context: Context): Long = prefs(context).getLong("unsupportedAt", 0)

    fun unsupported(context: Context): Boolean = System.currentTimeMillis() - unsupportedAt(context) < RECHECK_MS && unsupportedAt(context) != 0L

    fun usable(context: Context): Boolean {
        if (!T3Store(context).signedIn) return false
        if (inboxRow(context) != null) return true
        return !unsupported(context) && chat(context) != null
    }

    fun name(context: Context): String = T3Assistant.nameOf(chat(context), inboxRow(context), chatFresher(context))

    fun face(context: Context): AssistantFace? = T3Assistant.faceNow(chat(context), inboxRow(context), chatFresher(context))

    fun nextFaceAt(context: Context, now: Long): Long? = T3Assistant.nextFaceAt(chat(context), inboxRow(context), now)

    fun look(context: Context): AssistantLook? = T3Assistant.lookNow(chat(context), System.currentTimeMillis())

    fun style(context: Context): AssistantStyle? = chat(context)?.styleJson?.let { T3AssistantStyles.parse(it) }

    fun nextStateAt(context: Context, now: Long): Long? = chat(context)?.let { T3AssistantLooks.nextChangeAt(it.states, now) }

    fun notified(context: Context, messageId: String?) {
        messageId ?: return
        prefs(context).edit().putString("notified", messageId).putLong("notifiedAt", System.currentTimeMillis()).apply()
    }

    private fun dropGone(context: Context, chat: AssistantChat, askedAt: Long) {
        val p = prefs(context)
        if (!T3Assistant.gone(p.getString("notified", null), p.getLong("notifiedAt", 0), askedAt, chat.chat)) return
        p.edit().remove("notified").remove("notifiedAt").apply()
        T3AssistantNotify.cancel(context)
    }

    fun unread(context: Context): Int = T3Assistant.unreadNow(chat(context), inboxRow(context), chatFresher(context))

    fun keep(context: Context, json: String) {
        prefs(context).edit().putString("chat", json).putLong("chatAt", System.currentTimeMillis()).remove("unsupportedAt").apply()
    }

    private fun keepChat(context: Context, chat: AssistantChat) {
        prefs(context).edit().putString("chat", T3Assistant.json(chat)).apply()
    }

    sealed class Result {
        class Fresh(val chat: AssistantChat) : Result()
        object Unsupported : Result()
        object Unreachable : Result()
    }

    fun refresh(context: Context): Result {
        val app = context.applicationContext
        if (!T3Store(app).signedIn) return Result.Unreachable
        val askedAt = System.currentTimeMillis()
        return try {
            var backedUp = false
            val body = T3Backup.call(app) { api, onBackup -> api.assistantJson().also { backedUp = onBackup; if (!onBackup) T3Backup.learn(app, it) } }
            val chat = T3Assistant.parse(body) ?: return Result.Unreachable
            keep(app, body)
            if (!backedUp) dropGone(app, chat, askedAt)
            T3Assistant.machineState(chat)?.let { T3Restart.learn(app, listOf(it)) }
            if (chat.availability == T3Availability.ONLINE.wire) T3Outbox.drainSoon(app)
            changed()
            Result.Fresh(chat)
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Sync.signedOut(app)
            if (e.status == 404 && e.reason == null && !e.ownerOffline) {
                prefs(app).edit().putLong("unsupportedAt", System.currentTimeMillis()).remove("chat").apply()
                changed()
                Result.Unsupported
            } else Result.Unreachable
        }
    }

    fun refreshSoon(context: Context) {
        val app = context.applicationContext
        if (refreshing) return
        refreshing = true
        thread(name = "t3-assistant") {
            try {
                refresh(app)
            } finally {
                refreshing = false
            }
        }
    }

    fun markRead(context: Context, upTo: String): T3Failure? {
        val app = context.applicationContext
        synchronized(lock) {
            chat(app)?.takeIf { c -> c.chat.any { it.id == upTo } }?.let {
                keepChat(app, T3Assistant.readUpTo(it, upTo))
                prefs(app).edit().putLong("chatAt", System.currentTimeMillis()).apply()
            }
        }
        T3AssistantNotify.cancel(app)
        changed()
        return try {
            T3Backup.call(app) { api, _ -> api.assistantRead(upTo) }
            null
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Sync.signedOut(app)
            e
        }
    }

    fun snooze(context: Context, minutes: Int?): T3Failure? {
        val app = context.applicationContext
        return try {
            T3Backup.call(app) { api, _ -> api.assistantSnooze(minutes) }
            if (minutes != null) T3AssistantNotify.cancel(app)
            null
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Sync.signedOut(app)
            e
        }
    }

    fun sent(context: Context, message: AssistantMessage) {
        val app = context.applicationContext
        synchronized(lock) { chat(app)?.let { keepChat(app, T3Assistant.withAnswer(it, message)) } }
        changed()
    }
}
