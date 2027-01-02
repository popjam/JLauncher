package app.olauncher.t3

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.olauncher.helper.Reach
import org.json.JSONObject
import kotlin.concurrent.thread

object T3AssistantStore {

    private const val FILE = "t3assistant"
    private const val TIMES = "t3assistant_at"
    private const val RECHECK_MS = 10 * 60_000L
    private const val KEPT_QUIZZES = 10
    private const val KEPT_READ = 200

    private val main = Handler(Looper.getMainLooper())
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    private val lock = Any()
    private val readLock = Any()
    @Volatile private var refreshing = false
    private var keptAsk = Long.MIN_VALUE
    @Volatile private var sendingRead = false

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
        times(context).edit().clear().apply()
        T3Avatars.clear(context)
        AlmanacStore.clear(context)
        AssistantListsStore.clear(context)
        parsed = null
        T3CardMemory.clear()
        changed()
    }

    private fun times(context: Context) = context.applicationContext.getSharedPreferences(TIMES, Context.MODE_PRIVATE)

    private fun timeOf(context: Context, key: String): Long = times(context).getLong(key, 0).takeIf { it != 0L } ?: prefs(context).getLong(key, 0)

    fun chatAt(context: Context): Long = timeOf(context, "chatAt")

    fun readAt(context: Context): Long = timeOf(context, "readAt")

    private fun changedAt(context: Context, read: Boolean = false) {
        val now = System.currentTimeMillis()
        times(context).edit().putLong("chatAt", now).apply { if (read) putLong("readAt", now) }.apply()
    }

    @Volatile private var parsedRow: Pair<String?, AssistantInboxRow?>? = null

    fun inboxRow(context: Context): AssistantInboxRow? {
        val json = T3Store(context).inboxJson
        parsedRow?.let { (j, r) -> if (j == json) return r }
        return T3Assistant.parseInbox(json).also { parsedRow = json to it }
    }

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

    fun statesRead(context: Context): StatesRead =
        T3Moods.statesRead(chat(context), readAt(context), inboxRow(context), T3Store(context).inboxAt)

    fun waits(context: Context): Boolean = T3Moods.waits(statesRead(context), chat(context)?.moods.orEmpty())

    fun states(context: Context, now: Long): List<AssistantState> =
        T3Moods.settled(statesRead(context), chat(context)?.moods.orEmpty(), now)

    fun look(context: Context): AssistantLook? = System.currentTimeMillis().let { now ->
        T3Assistant.lookNow(chat(context), now, Reach.away(context) != null, states(context, now))
    }

    fun style(context: Context): AssistantStyle? = chat(context)?.styleJson?.let { T3AssistantStyles.parse(it) }

    fun nextStateAt(context: Context, now: Long): Long? = listOfNotNull(
        T3AssistantLooks.nextChangeAt(states(context, now), now),
        T3Moods.waitEndsAt(statesRead(context), chat(context)?.moods.orEmpty())?.takeIf { it > now },
    ).minOrNull()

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

    fun unread(context: Context): Int {
        val chat = chat(context)
        val row = inboxRow(context)
        val fresher = chatFresher(context)
        val block = T3Block.current(context) ?: return T3Assistant.unreadNow(chat, row, fresher)
        val inChat = T3Block.visible(chat?.chat.orEmpty(), block.startedAt).count { !it.read }
        val own = row?.takeIf { !fresher && it.blocked }?.let { T3Assistant.fewer(it.unread, it.at, inChat, chat?.chat) } ?: inChat
        return own + T3Assistant.requestsNow(chat, row, fresher)
    }

    fun keep(context: Context, json: String, from: String? = null, ask: Long = System.nanoTime()): Boolean {
        runCatching { T3Block.learn(context, JSONObject(json).optJSONObject("blocked")) }
        runCatching { AssistantListsStore.noteStamp(context, AssistantListsRules.stampOf(JSONObject(json))) }
        synchronized(lock) {
            if (ask < keptAsk) return false
            keptAsk = ask
            val p = prefs(context)
            val now = T3Assistant.withRead(json, readHere(context).toSet())
            if (now == p.getString("chat", null) && from == p.getString("chatFrom", null) && !p.contains("unsupportedAt")) {
                changedAt(context, read = true)
                val keys = chat(context)?.requests.orEmpty().map { it.key }.toSet()
                T3CardMemory.keep(keys)
                T3CardMemory.listed(keys, ask)
                return true
            }
            val edit = p.edit().putString("chat", now).putString("chatFrom", from).remove("unsupportedAt")
            changedAt(context, read = true)
            val requests = T3Assistant.parse(json)?.requests.orEmpty()
            val keys = requests.map { it.key }.toSet()
            T3CardMemory.keep(keys)
            T3CardMemory.listed(keys, ask)
            val quizzes = JSONObject(prefs(context).getString("quizzes", null) ?: "{}")
            runCatching { JSONObject(json).optJSONArray("requests") }.getOrNull()?.let { a ->
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    if (o.optJSONObject("quiz") != null) quizzes.put("${o.optString("threadId")}/${o.optString("requestId")}", o)
                }
            }
            while (quizzes.length() > KEPT_QUIZZES) quizzes.remove(quizzes.keys().next())
            edit.putString("quizzes", quizzes.toString()).apply()
        }
        return true
    }

    fun requests(context: Context): List<T3Item> {
        val now = System.currentTimeMillis()
        return allRequests(context).filterNot { T3Inbox.snoozed(it, now) }
    }

    fun allRequests(context: Context): List<T3Item> {
        val all = chat(context)?.requests.orEmpty()
        if (all.isEmpty()) return all
        return T3ChatRequests.shown(all, T3CardMemory.gone() + T3Held.waitingKeys(context))
    }

    fun waitingToSend(context: Context): List<T3Item> {
        val all = chat(context)?.requests.orEmpty()
        if (all.isEmpty()) return all
        val waiting = T3Held.waitingKeys(context)
        return T3ChatRequests.shown(all, T3CardMemory.gone()).filter { it.key in waiting }
    }

    fun asked(context: Context, key: String?, threadId: String?, requestId: String?): Boolean =
        chat(context)?.requests.orEmpty().any { T3ChatRequests.matches(it, key, threadId, requestId) }

    fun rawRequest(context: Context, threadId: String, requestId: String): JSONObject? =
        runCatching { JSONObject(prefs(context).getString("quizzes", null) ?: "{}").optJSONObject("$threadId/$requestId") }.getOrNull()

    private fun from(context: Context, key: String?, threadId: String?, requestId: String?): String? =
        prefs(context).getString("chatFrom", null)?.takeIf { _ -> chat(context)?.requests.orEmpty().any { T3ChatRequests.matches(it, key, threadId, requestId) } }

    fun serverFor(context: Context, key: String? = null, threadId: String? = null, requestId: String? = null): String? =
        from(context, key, threadId, requestId) ?: T3Store(context).server

    fun apiFor(context: Context, key: String? = null, threadId: String? = null, requestId: String? = null): T3Api? =
        apiAt(context, serverFor(context, key, threadId, requestId))

    fun apiAt(context: Context, server: String?): T3Api? {
        val token = T3Store(context).token ?: return null
        return server?.let { if (it == T3Store(context).server) T3Api.from(context) else T3Api(it, token) }
    }

    fun dropRequest(context: Context, key: String?, threadId: String? = null, requestId: String? = null) {
        val app = context.applicationContext
        synchronized(lock) {
            var json = prefs(app).getString("chat", null) ?: return
            val gone = chat(app)?.requests.orEmpty().filter { T3ChatRequests.matches(it, key, threadId, requestId) }
            if (gone.isEmpty()) return
            gone.forEach {
                T3CardMemory.finished(it.key)
                json = T3ChatRequests.without(json, it.key) ?: json
            }
            prefs(app).edit().putString("chat", json).apply()
            changedAt(app)
        }
        changed()
    }

    fun snoozeRequest(context: Context, key: String, until: String) {
        val app = context.applicationContext
        synchronized(lock) {
            val json = prefs(app).getString("chat", null) ?: return
            val next = T3Assistant.withSnooze(json, key, until) ?: return
            prefs(app).edit().putString("chat", next).apply()
            changedAt(app)
        }
        changed()
    }

    fun redraw() { changed() }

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
        val ask = System.nanoTime()
        return try {
            var backedUp = false
            val body = T3Backup.call(app) { api, onBackup -> api.assistantJson().also { backedUp = onBackup; if (!onBackup) T3Backup.learn(app, it) } }
            val chat = T3Assistant.parse(body) ?: return Result.Unreachable
            if (!keep(app, body, if (backedUp) T3Store(app).backup?.url else null, ask)) return Result.Fresh(chat(app) ?: chat)
            if (!backedUp) dropGone(app, chat, askedAt)
            if (!backedUp) AlmanacSync.heard(app, chat.almanac)
            T3Assistant.machineState(chat)?.let { T3Restart.learn(app, listOf(it)) }
            if (chat.availability == T3Availability.ONLINE.wire) T3Outbox.drainSoon(app)
            changed()
            if (T3Avatars.sync(app, chat)) changed()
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

    private fun readHere(context: Context): List<String> =
        prefs(context).getString("readHere", null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()

    fun wasRead(context: Context, messageId: String): Boolean = messageId in readHere(context)

    private fun waitingRead(context: Context): String? = prefs(context).getString("readWaiting", null)

    fun sendReadSoon(context: Context) {
        val app = context.applicationContext
        if (sendingRead || waitingRead(app) == null || !T3Store(app).signedIn) return
        sendingRead = true
        thread(name = "t3-assistant-read") {
            try {
                sendRead(app)
            } finally {
                sendingRead = false
            }
        }
    }

    private fun sendRead(app: Context): T3Failure? = synchronized(readLock) {
        val upTo = waitingRead(app) ?: return null
        val failure = try {
            T3Backup.call(app) { api, _ -> api.assistantRead(upTo) }
            null
        } catch (e: T3Failure) {
            e
        }
        if (failure == null || failure.status == 400 || failure.status == 404) synchronized(lock) {
            if (waitingRead(app) == upTo) prefs(app).edit().remove("readWaiting").apply()
        }
        if (failure?.unauthorized == true) T3Sync.signedOut(app)
        failure
    }

    fun markRead(context: Context, upTo: String): T3Failure? {
        val app = context.applicationContext
        synchronized(lock) {
            val ids = T3Assistant.readWith(chat(app)?.chat.orEmpty(), upTo)
            prefs(app).edit().putString("readHere", (readHere(app) - ids.toSet() + ids.distinct()).takeLast(KEPT_READ).joinToString("\n"))
                .putString("readWaiting", upTo).apply()
            chat(app)?.takeIf { c -> c.chat.any { it.id == upTo } }?.let {
                keepChat(app, T3Assistant.readUpTo(it, upTo))
                changedAt(app)
            }
        }
        T3AssistantNotify.cancel(app)
        changed()
        return sendRead(app)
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
