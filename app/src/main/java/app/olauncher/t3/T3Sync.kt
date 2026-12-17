package app.olauncher.t3

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.olauncher.ui.t3quiz.QuizSession

/**
 * What the phone knows of T3 Mod's inbox: read from the server ([refresh]) and kept ([T3Store]) so lists draw
 * at once, even offline. Pages ask for the kept copy ([cached]) and are told when it changed ([addListener]).
 * [refresh] blocks: call it off the main thread.
 */
object T3Sync {

    /** A refresh of the same inbox is skipped when the kept copy is younger than this (a list shown again) */
    const val FRESH_MS = 10_000L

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
                if (before != json || wasOnline != true) changed()
                val items = cached(app)
                // Quizzes the server no longer holds were answered or cancelled elsewhere
                main.post { QuizSession.sweep(items) }
                if (store.fcmSent == null) T3Push.register(app)
                items
            } catch (e: T3Failure) {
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

    /** Takes [threadId]/[turnId] out of the inbox here and tells the server (done and stopped items drop out once opened) */
    fun markRead(context: Context, threadId: String, turnId: String?) {
        val app = context.applicationContext
        if (turnId == null) return
        T3Store(app).markReadHere(threadId, turnId)
        T3Push.cancel(app, threadId, null, turnId)
        changed()
        runCatching { T3Api.from(app)?.markRead(threadId, turnId) }
    }

    /** Takes the answered item out of the kept inbox at once (the server's next copy confirms it) */
    fun dropRequest(context: Context, threadId: String, requestId: String) {
        val app = context.applicationContext
        T3Push.cancel(app, threadId, requestId)
        main.post { QuizSession.existing(threadId, requestId)?.answeredElsewhere() }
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
            store.inboxJson = kept
        }
        changed()
    }
}

/** The Projects list's and the folders' hints, as pure rules over what [T3Sync] kept */
object T3Hints {

    /** Most urgent first */
    private val URGENCY = listOf(T3Kind.QUIZ, T3Kind.APPROVAL, T3Kind.STOPPED, T3Kind.DONE)

    /** The most urgent kind in [items] and how many of it there are; null for an empty inbox */
    fun top(items: List<T3Item>): Pair<T3Kind, Int>? =
        URGENCY.firstNotNullOfOrNull { kind -> items.count { it.kind == kind }.takeIf { it > 0 }?.let { kind to it } }
}
