package app.olauncher.t3

import app.olauncher.helper.Lockdown
import app.olauncher.helper.AssistantLockdown
import app.olauncher.ui.T3QueueRows
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import app.olauncher.R
import app.olauncher.helper.showToast
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Updates and replies on their way (T3 Mod spec, resolution 2). A send from a page goes out at once ([send]); when its
 * machine is offline (503) it waits here and shows at the top of T3 › Inbox ("Waiting for Mac"), and is sent again
 * ([drain]) on every inbox refresh, when the app comes to the front and when the network returns. A refusal (a 4xx) stops
 * it ("Not sent"). Its files are uploaded one at a time as they're read, every time it's sent, and deleted once it's sent or
 * cancelled. One send at a time, on one thread.
 */
object T3Outbox {

    private const val FILE = "t3outbox"
    private const val LOCK_WAIT = "lockWait"
    private val lock = Any()
    private val inFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "t3-outbox") }
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var draining = false
    @Volatile private var watching = false

    val sending get() = draining || inFlight.isNotEmpty()

    fun list(context: Context): List<T3Outgoing> = synchronized(lock) {
        T3Outgoing.list(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("list", null))
    }

    private fun save(context: Context, list: List<T3Outgoing>) {
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("list", T3Outgoing.listJson(list)).apply()
        changed()
    }

    fun get(context: Context, id: String): T3Outgoing? = list(context).firstOrNull { it.id == id }

    /** Adds [o], or puts it in place of the one with its id */
    fun put(context: Context, o: T3Outgoing) = synchronized(lock) {
        val now = list(context)
        save(context, if (now.any { it.id == o.id }) now.map { if (it.id == o.id) o else it } else now + o)
        if (o.state == T3OutState.WAITING) T3Restart.wakeForWaiting(context)
        if (o.payload != null && o.state != T3OutState.NOT_SENT && now.none { it.id == o.id && it.state == o.state }) retryLater(context.applicationContext)
    }

    fun claim(id: String) {
        inFlight += id
    }

    fun unclaim(id: String) {
        inFlight -= id
    }

    private fun retryLater(app: Context) {
        val newest = list(app).filter { it.payload != null && it.state != T3OutState.NOT_SENT && !lockedOut(app, it) }.maxOfOrNull { it.at } ?: return
        val wait = T3HeldRules.retryAfterMs(System.currentTimeMillis() - newest)
        main.removeCallbacks(retryNow)
        retryApp = app
        main.postDelayed(retryNow, wait)
        wakeAt(app, System.currentTimeMillis() + wait, RETRY_ALARM)
    }

    private var retryApp: Context? = null
    private val retryNow = Runnable { retryApp?.let { drainSoon(it) } }
    private const val RETRY_ALARM = 0x7f3c0005

    fun keepFailed(context: Context, o: T3Outgoing, failure: T3Failure): String {
        val app = context.applicationContext
        val said = failure.message?.takeIf { failure.status != 0 } ?: app.getString(R.string.t3_cant_reach)
        if (T3Queue.outcome(failure.status, queued = true) == T3SendOutcome.REFUSED) {
            put(app, o.copy(state = T3OutState.NOT_SENT, error = said))
            return app.getString(R.string.t3_not_sent_why, said)
        }
        T3Restart.learn(app, o.environmentId, o.machine, failure)
        put(app, o.copy(state = T3OutState.WAITING))
        return if (failure.unauthorized) said else T3QueueRows.waitingWords(app, o)
    }

    fun dropHeld(context: Context, itemKey: String) =
        list(context).filter { it.payload != null && it.itemKey == itemKey }.forEach { cancel(context, it.id) }

    fun retry(context: Context, id: String) {
        val app = context.applicationContext
        val o = get(app, id) ?: return
        put(app, o.copy(state = T3OutState.WAITING, error = null))
        drainSoon(app)
    }

    /** Takes [id] out of the queue (its files stay: [cancel] deletes them); what was there */
    fun remove(context: Context, id: String): T3Outgoing? = synchronized(lock) {
        val now = list(context)
        val found = now.firstOrNull { it.id == id } ?: return null
        save(context, now.filterNot { it.id == id })
        found
    }

    /** Cancelled: gone, with its files */
    fun cancel(context: Context, id: String) {
        inFlight -= id
        remove(context, id)?.let {
            T3Files.delete(it.draft.files)
            T3Held.forget(it)
        }
    }

    /** Back into its draft (tapped in the Inbox, to change and send again): merged after whatever the draft holds now */
    fun reopen(context: Context, id: String): T3Outgoing? {
        val o = remove(context, id) ?: return null
        T3Drafts.update(context, o.draftKey) { now -> o.draft.merged(now) }
        return o
    }

    fun allPaths(context: Context): Set<String> = list(context).flatMap { o -> o.draft.files.mapNotNull { it.path } }.toSet()

    private fun changed() = main.post { app.olauncher.ui.DataLists.changed() }

    /**
     * Sends [o] now (from its page): the draft has already been moved into it. [done] runs on the main thread with the
     * outcome: SENT (gone), WAIT (its machine is offline: it waits here) or REFUSED (its draft is back, [failure] says why).
     */
    fun send(context: Context, o: T3Outgoing, unreachableWaits: Boolean = false, done: (T3SendOutcome, T3Failure?) -> Unit) {
        val app = context.applicationContext
        if (held(app, o) || waitsForLock(app, o)) {
            put(app, o.copy(state = T3OutState.WAITING))
            main.post { done(T3SendOutcome.WAIT, null) }
            return
        }
        inFlight += o.id
        put(app, o.copy(state = T3OutState.SENDING))
        worker.execute {
            val failure = deliver(app, o)
            val outcome = if (failure != null && T3Block.refused(app, failure)) T3SendOutcome.WAIT
                else T3Queue.outcome(failure?.status, queued = false, unreachableWaits = unreachableWaits, assistant = o.assistant)
            when (outcome) {
                T3SendOutcome.SENT -> remove(app, o.id)?.let { T3Files.delete(it.draft.files) }
                T3SendOutcome.WAIT -> {
                    failure?.let { T3Restart.learn(app, o.environmentId, o.machine, it) }
                    put(app, o.copy(state = T3OutState.WAITING))
                    waitsForLock(app, o)
                }
                T3SendOutcome.REFUSED -> remove(app, o.id)?.let { sent -> T3Drafts.update(app, sent.draftKey) { now -> sent.draft.merged(now) } }
            }
            inFlight -= o.id
            if (failure?.unauthorized == true) T3Sync.signedOut(app)
            main.post { done(outcome, failure) }
        }
    }

    fun forAssistant(o: T3Outgoing) = o.assistant || T3Pa.isPa(o.iconId, o.projectTitle)

    fun lockedOut(context: Context, o: T3Outgoing) = forAssistant(o) && T3Lock.assistantLocked(T3Lock.current(context))

    fun blockedUntil(context: Context, o: T3Outgoing): Long? =
        if (o.assistant && o.payload == null) T3Block.current(context)?.until else null

    fun shutOut(context: Context, o: T3Outgoing) =
        o.assistant && o.payload == null && AssistantLockdown.shut(context) != null

    private fun waitsForLock(app: Context, o: T3Outgoing): Boolean {
        val locked = lockedOut(app, o)
        val block = blockedUntil(app, o)
        val shut = shutOut(app, o)
        if (!locked && block == null && !shut) return false
        if (shut) Lockdown.activeUntil(app)?.let { wakeAt(app, it, 0x7f3c0005) }
        if (locked || shut) app.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(LOCK_WAIT, true).apply()
        listOfNotNull(block, T3Lock.current(app)?.until.takeIf { locked }).maxOrNull()?.let { wakeAt(app, it) }
        return true
    }

    fun unlocked(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(LOCK_WAIT, false)) return
        prefs.edit().remove(LOCK_WAIT).apply()
        changed()
        drainSoon(app)
    }

    private fun wakeAt(app: Context, atMs: Long, alarm: Int = 0x7f3c0004) {
        val pending = PendingIntent.getBroadcast(app, alarm, Intent(app, T3HoldReceiver::class.java).setAction(T3Restart.ACTION_DRAIN),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        runCatching { app.getSystemService(AlarmManager::class.java)?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs + 1_500L, pending) }
    }

    private fun held(app: Context, o: T3Outgoing) =
        !(o.assistant && T3Backup.ref(app) != null) && T3Held.holds(app, o.environmentId)

    /** Something waits for its machine (not refused ones) */
    fun hasWaiting(context: Context): Boolean = list(context).any { it.state == T3OutState.WAITING }

    fun drainSoon(context: Context) {
        T3AssistantStore.sendReadSoon(context)
        startDrain(context.applicationContext)
    }

    fun drainNow(context: Context) {
        runCatching { startDrain(context.applicationContext)?.get(DRAIN_NOW_MS, java.util.concurrent.TimeUnit.MILLISECONDS) }
    }

    private const val DRAIN_NOW_MS = 25_000L

    private fun startDrain(app: Context): java.util.concurrent.Future<*>? {
        if (draining || !T3Store(app).signedIn) return null
        val due = list(app).filter { it.state != T3OutState.NOT_SENT && !waitsForLock(app, it) }
        if (due.isEmpty()) return null
        if (T3Held.holds(app) && (T3Backup.ref(app) == null || due.none { it.assistant })) return null
        draining = true
        return worker.submit {
            try {
                drain(app)
            } catch (e: Exception) {
                android.util.Log.w("T3", "Sending what waits", e)
            } finally {
                draining = false
                retryLater(app)
            }
        }
    }

    private fun drain(app: Context) {
        val offline = HashSet<String?>()
        var unreachable = false
        for (o in T3Queue.due(list(app), inFlight)) {
            val backedUp = o.assistant && T3Backup.ref(app) != null
            if (!backedUp && (unreachable || o.environmentId in offline || held(app, o))) continue
            if (waitsForLock(app, o)) continue
            if (get(app, o.id) == null) continue
            inFlight += o.id
            val failure = deliver(app, o)
            inFlight -= o.id
            if (failure != null && T3Block.refused(app, failure)) {
                get(app, o.id)?.let { put(app, it.copy(state = T3OutState.WAITING)) }
                waitsForLock(app, o)
                continue
            }
            when (T3Queue.outcome(failure?.status, queued = true)) {
                T3SendOutcome.SENT -> {
                    remove(app, o.id)?.let {
                        T3Files.delete(it.draft.files)
                        T3Held.forget(it)
                    }
                    if (o.payload == null) main.post { app.showToast(app.getString(if (o.reply || o.assistant) R.string.t3p_reply_sent else R.string.t3_started)) }
                }
                T3SendOutcome.WAIT -> {
                    if (o.state != T3OutState.WAITING) get(app, o.id)?.let { put(app, it.copy(state = T3OutState.WAITING)) }
                    if (failure?.status == 0) {
                        if (o.assistant || T3Backup.ref(app) == null) break
                        unreachable = true
                        continue
                    }
                    failure?.let { T3Restart.learn(app, o.environmentId, o.machine, it) }
                    offline += o.environmentId
                }
                T3SendOutcome.REFUSED -> get(app, o.id)?.let { put(app, it.copy(state = T3OutState.NOT_SENT, error = failure?.message)) }
            }
        }
        runCatching { T3Files.sweep(app) }
    }

    /** Uploads [o]'s files one at a time (each read as it goes up), then starts the update or sends the reply; the failure */
    private fun deliver(app: Context, o: T3Outgoing): T3Failure? {
        val api = T3Api.from(app) ?: return T3Failure(401, "Not signed in")
        if (o.payload != null) return T3Held.deliver(app, api, o)
        return try {
            val d = o.draft
            if (o.assistant) {
                T3Backup.call(app) { at, onBackup ->
                    T3Failover.uploadThenSend({
                        val home = if (d.files.isEmpty()) null else assistantHome(app, at, onBackup) ?: o.environmentId.takeIf { !onBackup }
                        upload(app, at, o, home)
                    }) { T3Backup.send(app, at, onBackup, d.sentText, o.id, it, o.tapped) }
                }
                return null
            }
            val ids = upload(app, api, o, o.environmentId)
            val thread = if (o.reply) {
                api.reply(o.threadId!!, o.environmentId, T3ReplyRequest(d.text.trim(), d.model, d.quizFirst, d.skills, ids, o.id))
                o.threadId
            } else api.start(T3UpdateRequest(o.projectId!!, d.text.trim(), d.size, o.environmentId, d.model, d.quizFirst, d.skills, ids, o.id)).threadId
            // Sent from the quick sheet: its thread is remembered ("Sent here", the bubble's text)
            if (o.draftKey == T3QuickRules.DRAFT_KEY || o.fromSheet) T3QuickStore.sent(app, thread, d.text.trim())
            null
        } catch (e: T3Failure) {
            e
        } catch (e: org.json.JSONException) {
            T3Failure(0, e.message ?: app.getString(R.string.t3_cant_reach))
        }
    }

    private fun upload(app: Context, api: T3Api, o: T3Outgoing, environmentId: String?): List<String> = o.draft.files.map { a ->
        val file = File(a.path ?: "")
        if (!file.isFile) throw T3Failure(400, app.getString(R.string.t3p_file_gone, a.name))
        api.uploadAttachment(environmentId, a.name, a.mimeType.ifBlank { T3Files.guessMime(a.name) }, file.length()) { out ->
            file.inputStream().use { it.copyTo(out) }
        }.id
    }

    private fun assistantHome(app: Context, api: T3Api, onBackup: Boolean): String? {
        val ask = System.nanoTime()
        val body = api.assistantJson()
        val chat = T3Assistant.parse(body) ?: return null
        if (!onBackup) T3Backup.learn(app, body)
        T3AssistantStore.keep(app, body, if (onBackup) T3Store(app).backup?.url else null, ask)
        return chat.environmentId
    }

    /** Sends what waits whenever the network comes back (registered once per process) */
    fun watchNetwork(context: Context) {
        if (watching) return
        watching = true
        val app = context.applicationContext
        runCatching {
            app.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    main.postDelayed({ drainSoon(app) }, 1500)
                }
            })
        }
    }
}
