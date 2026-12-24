package app.olauncher.t3

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.olauncher.helper.Reach
import app.olauncher.ui.t3quiz.QuizSession

/**
 * What the phone knows of T3 Mod's inbox: read from the server ([refresh]) and kept ([T3Store]) so lists draw
 * at once, even offline. Pages ask for the kept copy ([cached]) and are told when it changed ([addListener]).
 * [refresh] blocks: call it off the main thread.
 */
object T3Sync {

    /** A refresh of the same inbox is skipped when the kept copy is younger than this (a list shown again) */
    const val FRESH_MS = 10_000L
    private const val CHAT_FRESH_MS = 2_000L

    private val main = Handler(Looper.getMainLooper())
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    private val lock = Any()

    /** Guards the kept inbox, so a drop never lands between a refresh reading it and writing it (not held across the network) */
    private val storeLock = Any()

    /** Called on the main thread after the kept inbox or the online state changed */
    fun addListener(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }

    private fun changed() = main.post {
        listeners.forEach { it() }
        app.olauncher.ui.DataLists.changed()
    }

    /** The kept inbox, newest first, without done and stopped turns already opened here */
    fun cached(context: Context): List<T3Item> {
        val store = T3Store(context)
        val json = store.inboxJson ?: return emptyList()
        val read = store.readTurns()
        return runCatching { T3Models.inbox(json) }.getOrDefault(emptyList())
            .filterNot { it.turnId != null && "${it.threadId}/${it.turnId}" in read }
    }

    /** The kept inbox's extras: the machines, the snooze choices and the icon set (read once per copy) */
    fun meta(context: Context): T3InboxMeta {
        val json = T3Store(context).inboxJson
        lastMeta?.let { (j, m) -> if (j == json) return m }
        return T3Inbox.meta(json).also { lastMeta = json to it }
    }

    @Volatile private var lastMeta: Pair<String?, T3InboxMeta>? = null

    @Volatile private var lastCards: Pair<String?, T3CardList?>? = null

    fun cardList(context: Context): T3CardList? {
        val json = T3Store(context).inboxJson
        lastCards?.let { (j, c) -> if (j == json) return c }
        return T3Cards.parse(json).also { lastCards = json to it }
    }

    fun cards(context: Context): List<T3Card>? {
        val store = T3Store(context)
        val list = cardList(context) ?: return null
        val items = runCatching { T3Models.inbox(store.inboxJson ?: return null) }.getOrDefault(emptyList())
        return T3Cards.visible(list.cards, items, store.readTurns())
    }

    fun rawItems(context: Context): List<T3Item> =
        runCatching { T3Models.inbox(T3Store(context).inboxJson ?: return emptyList()) }.getOrDefault(emptyList())

    /** The item [key] in the kept inbox */
    fun byKey(context: Context, key: String): T3Item? = cached(context).firstOrNull { it.key == key }

    /**
     * Snoozes the item [key] for [minutes] (null wakes it) on its owner: its notification goes here (and, through the server,
     * everywhere). Blocks; the failure, or null when it went through.
     */
    fun snooze(context: Context, key: String, minutes: Int?): T3Failure? {
        val app = context.applicationContext
        val api = T3AssistantStore.apiFor(app, key) ?: return T3Failure(0, "Not signed in")
        return try {
            api.snooze(key, minutes)
            if (minutes != null) T3Push.cancel(app, null, null, null, key)
            refresh(app, force = true)
            null
        } catch (e: T3Failure) {
            if (e.unauthorized) signedOut(app)
            e
        }
    }

    fun dismiss(context: Context, item: T3Item): T3Failure? {
        val app = context.applicationContext
        val api = T3AssistantStore.apiFor(app, item.key) ?: return T3Failure(0, "Not signed in")
        return try {
            api.dismiss(item.key)
            item.requestId?.let { dropRequest(app, item.threadId, it, discard = true) }
            refresh(app, force = true)
            null
        } catch (e: T3Failure) {
            if (e.unauthorized) signedOut(app)
            if (e.answered) {
                item.requestId?.let { dropRequest(app, item.threadId, it, discard = true) }
                return null
            }
            e
        }
    }

    fun clearAll(context: Context): List<Pair<T3Item, T3Failure>> {
        val app = context.applicationContext
        val waiting = T3Outbox.list(app)
        waiting.filter { T3Queue.clearedWithInbox(it) }.forEach { T3Outbox.cancel(app, it.id) }
        val answered = waiting.filter { it.payload != null && it.state != T3OutState.NOT_SENT }.mapNotNull { it.itemKey }.toSet()
        val api = T3Api.from(app) ?: return emptyList()
        val failures = mutableListOf<Pair<T3Item, T3Failure>>()
        for (item in cached(app)) {
            if (item.kind == T3Kind.SECRET || item.key in answered) continue
            val requestId = item.requestId
            if (requestId == null && item.kind != T3Kind.WAITING) {
                markRead(app, item.threadId, item.turnId, item.environmentId, item.key)
                continue
            }
            try {
                api.dismiss(item.key)
                requestId?.let { dropRequest(app, item.threadId, it, discard = true) }
            } catch (e: T3Failure) {
                if (e.unauthorized) {
                    signedOut(app)
                    return failures + (item to e)
                }
                if (e.answered) requestId?.let { dropRequest(app, item.threadId, it, discard = true) } else failures += item to e
            }
        }
        refresh(app, force = true)
        return failures
    }

    /** Whether T3 Mod answered last time; null when never asked or not signed in */
    fun online(context: Context): Boolean? = T3Store(context).takeIf { it.signedIn }?.online

    /**
     * Reads the inbox from the server and keeps it; the items, or null when it can't be reached (the kept copy stays and
     * [online] turns false). A copy younger than [FRESH_MS] is used as it is unless [force]. A 401 signs the phone out.
     */
    fun refresh(context: Context, force: Boolean = false): List<T3Item>? {
        val app = context.applicationContext
        val store = T3Store(app)
        val api = T3Api.from(app) ?: return null
        synchronized(lock) {
            if (!force && System.currentTimeMillis() - store.inboxAt < FRESH_MS && store.online == true) return cached(app)
            return try {
                val json = api.inboxJson()
                val wasOnline = store.online
                val before = synchronized(storeLock) {
                    store.inboxJson.also {
                        store.inboxJson = json
                        store.online = true
                    }
                }
                T3Backup.learn(app, json)
                runCatching { T3Block.learn(app, org.json.JSONObject(json).optJSONObject("assistant")?.optJSONObject("blocked")) }
                T3Backup.failover.primaryAnswered()
                Reach.answered()
                T3Cards.parse(json)?.let { T3Restart.learn(app, it.machines) }
                val asked = refreshRequests(app, json)
                if (before != json || wasOnline != true || asked) changed()
                val items = cached(app)
                val every = items + T3AssistantStore.requests(app)
                SecretMemory.keepRequests(every)
                // Quizzes the server no longer holds were answered or cancelled elsewhere
                main.post { QuizSession.sweep(app, every, before) }
                if (store.fcmSent == null) T3Push.register(app)
                // Updates and replies waiting for their machine are tried again with each refresh
                T3Outbox.drainSoon(app)
                if (T3Lock.settingsDirty(app)) kotlin.concurrent.thread(name = "t3-lock-settings") { T3LockSync.push(app) }
                if (T3Settings.stale(app)) kotlin.concurrent.thread(name = "t3-settings-stale") { T3Settings.refresh(app) }
                if (store.localOptionStyle != null) kotlin.concurrent.thread(name = "t3-option-style") { T3OptionStyleMigration.run(app) }
                items
            } catch (e: T3Failure) {
                T3Backup.failover.primaryFailed(e)
                if (T3Backup.ref(app) == null) Reach.failed(app, e)
                if (e.unauthorized) {
                    signedOut(app)
                } else if (store.online != false) {
                    store.online = false
                    changed()
                }
                null
            }
        }
    }

    private fun refreshRequests(app: Context, inboxJson: String): Boolean {
        val before = T3AssistantStore.chat(app)?.requestsJson
        val counted = T3Assistant.parseInbox(inboxJson)?.requests ?: 0
        if (counted == 0 && T3AssistantStore.chat(app)?.requests.isNullOrEmpty()) return false
        if (System.currentTimeMillis() - T3AssistantStore.chatAt(app) > CHAT_FRESH_MS) T3AssistantStore.refresh(app)
        return T3AssistantStore.chat(app)?.requestsJson != before
    }

    fun everyItem(context: Context): List<T3Item> = cached(context) + T3AssistantStore.requests(context)

    /** Asks whether T3 Mod answers (cheap: no inbox); keeps and returns the answer */
    fun ping(context: Context): Boolean {
        val app = context.applicationContext
        val store = T3Store(app)
        val api = T3Api.from(app) ?: return false
        val ok = try {
            api.status()
        } catch (e: T3Failure) {
            if (e.unauthorized) signedOut(app)
            false
        }
        if (store.online != ok) {
            store.online = ok
            changed()
        }
        return ok
    }

    /** The server no longer knows this phone's token (it was removed there): sign out here too */
    fun signedOut(context: Context) {
        T3Store(context).signOut()
        changed()
    }

    /**
     * Takes [threadId]/[turnId] out of the inbox here and tells the item's machine ([env]) (done and stopped items drop out
     * once opened)
     */
    fun markRead(context: Context, threadId: String, turnId: String?, env: String? = null, key: String? = null) {
        val app = context.applicationContext
        if (turnId == null) return
        T3Store(app).markReadHere(threadId, turnId)
        T3Push.cancel(app, threadId, null, turnId, key)
        changed()
        runCatching { T3Api.from(app)?.markRead(threadId, turnId, env) }
    }

    fun rawItem(context: Context, threadId: String, requestId: String, json: String? = T3Store(context.applicationContext).inboxJson): org.json.JSONObject? =
        inboxItem(threadId, requestId, json) ?: T3AssistantStore.rawRequest(context, threadId, requestId)

    private fun inboxItem(threadId: String, requestId: String, json: String?): org.json.JSONObject? {
        json ?: return null
        return runCatching {
            val items = org.json.JSONObject(json).optJSONArray("items") ?: return null
            (0 until items.length()).mapNotNull { items.optJSONObject(it) }.firstOrNull { it.optString("threadId") == threadId && it.optString("requestId") == requestId }
        }.getOrNull()
    }

    /** Takes the answered item out of the kept inbox at once (the server's next copy confirms it) */
    fun dropRequest(context: Context, threadId: String, requestId: String, discard: Boolean = false) {
        val app = context.applicationContext
        SecretMemory.drop(SecretMemory.key(threadId, requestId))
        val key = everyItem(app).firstOrNull { it.threadId == threadId && it.requestId == requestId }?.key
        T3Push.cancel(app, threadId, requestId, null, key)
        T3AssistantStore.dropRequest(app, key, threadId, requestId)
        main.post { if (discard) QuizSession.discard(app, threadId, requestId) else QuizSession.existing(threadId, requestId)?.answeredElsewhere() }
        val store = T3Store(app)
        synchronized(storeLock) {
            val json = store.inboxJson ?: return
            val kept = runCatching {
                val root = org.json.JSONObject(json)
                val items = root.optJSONArray("items") ?: return
                val next = org.json.JSONArray()
                for (i in 0 until items.length()) {
                    val o = items.optJSONObject(i) ?: continue
                    if (o.optString("threadId") == threadId && o.optString("requestId") == requestId) continue
                    next.put(o)
                }
                root.put("items", next).toString()
            }.getOrNull() ?: return
            store.editInbox(kept)
        }
        changed()
    }
}

object T3Hints {

    private val URGENCY = listOf(T3Kind.SECRET, T3Kind.QUIZ, T3Kind.APPROVAL, T3Kind.WAITING, T3Kind.STOPPED, T3Kind.DONE)

    private fun counted(kind: T3Kind) = if (kind == T3Kind.YESNO) T3Kind.QUIZ else kind

    fun top(items: List<T3Item>, now: Long = System.currentTimeMillis(), requestsOnly: Boolean = false): Pair<T3Kind, Int>? {
        val waiting = items.filterNot { T3Inbox.snoozed(it, now) }.filter { !requestsOnly || T3Requests.isRequest(it) }
        val (kind, count) = URGENCY.firstNotNullOfOrNull { kind -> waiting.count { counted(it.kind) == kind }.takeIf { it > 0 }?.let { kind to it } } ?: return null
        val onlyYesNo = kind == T3Kind.QUIZ && waiting.none { it.kind == T3Kind.QUIZ }
        return (if (onlyYesNo) T3Kind.YESNO else kind) to count
    }
}
