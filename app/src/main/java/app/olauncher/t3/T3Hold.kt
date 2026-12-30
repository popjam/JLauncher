package app.olauncher.t3

import app.olauncher.helper.AssistantLockdown
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

object T3Hold {

    enum class Route { NORMAL, SILENT, HOLD }

    private val URGENT = setOf(T3Kind.APPROVAL, T3Kind.WAITING, T3Kind.SECRET, T3Kind.YESNO)

    data class Held(val id: Int, val at: Long, val data: Map<String, String>)

    fun route(state: T3Lock.State?, kind: T3Kind?, pa: Boolean): Route {
        val s = state?.settings ?: return Route.NORMAL
        if (pa) return if (T3Lock.assistantLocked(state)) Route.HOLD else Route.NORMAL
        return when (s.notifications) {
            T3Lock.Notify.NORMAL -> Route.NORMAL
            T3Lock.Notify.SILENT -> Route.SILENT
            T3Lock.Notify.HOLD -> Route.HOLD
            T3Lock.Notify.URGENT -> if (kind in URGENT) Route.NORMAL else Route.HOLD
            T3Lock.Notify.BY_TYPE -> of(when (kind) {
                T3Kind.APPROVAL, T3Kind.WAITING, T3Kind.SECRET, T3Kind.YESNO -> s.approvals
                T3Kind.QUIZ -> s.questions
                else -> s.finished
            })
        }
    }

    private fun of(rule: T3Lock.KindRule) = when (rule) {
        T3Lock.KindRule.NORMAL -> Route.NORMAL
        T3Lock.KindRule.SILENT -> Route.SILENT
        T3Lock.KindRule.HOLD -> Route.HOLD
    }

    fun add(queue: List<Held>, item: Held): List<Held> {
        val i = queue.indexOfFirst { it.id == item.id }
        if (i < 0) return queue + item
        return queue.toMutableList().also { it[i] = it[i].copy(data = item.data) }
    }

    fun update(queue: List<Held>, id: Int, data: Map<String, String>): List<Held>? {
        val i = queue.indexOfFirst { it.id == id }
        if (i < 0) return null
        return queue.toMutableList().also { it[i] = it[i].copy(data = data) }
    }

    fun drop(queue: List<Held>, ids: Set<Int>, threadId: String?, requestId: String?): List<Held> = queue.filterNot { h ->
        h.id in ids || (threadId != null && requestId != null && h.data["threadId"] == threadId && h.data["requestId"] == requestId)
    }

    fun dropItem(queue: List<Held>, ids: Set<Int>, threadId: String?, gone: T3ShownRef): List<Held> = queue.filterNot { h ->
        val held = T3ShownRef(h.data["key"], h.data["requestId"], h.data["turnId"])
        (h.id in ids || (threadId != null && gone.requestId != null && h.data["threadId"] == threadId)) && T3NotifyRules.sameItem(held, gone)
    }

    fun releaseOrder(queue: List<Held>) = queue.sortedBy { it.at }

    fun alarmAt(state: T3Lock.State?): Long? = state?.until

    fun encode(queue: List<Held>): String = JSONArray().apply {
        queue.forEach { h ->
            put(JSONObject().put("id", h.id).put("at", h.at).put("data", JSONObject().apply { h.data.forEach { (k, v) -> put(k, v) } }))
        }
    }.toString()

    fun decode(raw: String?): List<Held> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            if (!o.has("id")) return@mapNotNull null
            val d = o.optJSONObject("data") ?: JSONObject()
            Held(o.optInt("id"), o.optLong("at"), d.keys().asSequence().associateWith { d.optString(it) })
        }
    }

    private const val PREFS = "t3hold"
    private const val KEY = "queue"
    const val ACTION_RELEASE = "app.olauncher.t3.HOLD_RELEASE"
    private val LOCK = Any()
    @Volatile private var empty: Boolean? = null
    @Volatile private var scheduledFor: Long? = null
    @Volatile private var stripped: Long? = null

    private fun load(app: Context) = decode(app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    private fun save(app: Context, queue: List<Held>) {
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, encode(queue)).commit()
        empty = queue.isEmpty()
    }

    fun hold(context: Context, id: Int, data: Map<String, String>, state: T3Lock.State) {
        val app = context.applicationContext
        synchronized(LOCK) { save(app, add(load(app), Held(id, System.currentTimeMillis(), data))) }
        schedule(app, state)
    }

    fun updateHeld(context: Context, id: Int, data: Map<String, String>): Boolean {
        if (empty == true) return false
        val app = context.applicationContext
        return synchronized(LOCK) {
            val next = update(load(app), id, data) ?: return@synchronized false
            save(app, next)
            true
        }
    }

    fun drop(context: Context, ids: Set<Int>, threadId: String?, requestId: String?) {
        if (empty == true) return
        val app = context.applicationContext
        synchronized(LOCK) {
            val queue = load(app)
            val next = drop(queue, ids, threadId, requestId)
            if (next.size != queue.size || empty == null) save(app, next)
        }
    }

    fun dropItem(context: Context, ids: Set<Int>, threadId: String?, gone: T3ShownRef) {
        if (empty == true) return
        val app = context.applicationContext
        synchronized(LOCK) {
            val queue = load(app)
            val next = dropItem(queue, ids, threadId, gone)
            if (next.size != queue.size || empty == null) save(app, next)
        }
    }

    fun check(context: Context) {
        val app = context.applicationContext
        val state = T3Lock.current(app)
        val strip = state?.startedAt
        if (strip != stripped) {
            stripped = strip
            if (strip != null) runCatching { T3Push.stripActions(app, T3Lock.assistantLocked(state)) }
        }
        val shut = AssistantLockdown.shut(app) != null
        if (shut) runCatching { T3Push.stripReplies(app) }
        if (!T3Lock.assistantLocked(state) && !shut) runCatching { T3Outbox.unlocked(app) }
        if (empty == true) return
        if (state != null) {
            if (empty == null) empty = load(app).isEmpty()
            if (empty == false) schedule(app, state)
            return
        }
        val due = synchronized(LOCK) {
            val queue = load(app)
            if (queue.isNotEmpty()) save(app, emptyList()) else empty = true
            queue
        }
        cancelAlarm(app)
        releaseOrder(due).forEach { runCatching { T3Push.release(app, it.id, it.data) } }
    }

    private fun schedule(app: Context, state: T3Lock.State) {
        val at = alarmAt(state) ?: return
        if (scheduledFor == at) return
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        val pending = alarm(app)
        val now = System.currentTimeMillis()
        val fireAt = if (at + 500 > now) at + 500 else now + 60_000
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        runCatching {
            if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pending)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pending)
            scheduledFor = at
        }
    }

    private fun cancelAlarm(app: Context) {
        if (scheduledFor == null) return
        app.getSystemService(AlarmManager::class.java)?.cancel(alarm(app))
        scheduledFor = null
    }

    private fun alarm(app: Context) = PendingIntent.getBroadcast(app, 0x7f3c0002,
        Intent(app, T3HoldReceiver::class.java).setAction(ACTION_RELEASE), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    internal fun alarmFired() {
        scheduledFor = null
    }
}

class T3HoldReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            T3Restart.ACTION_DRAIN -> {
                val pending = goAsync()
                kotlin.concurrent.thread(name = "t3-restart-drain") {
                    try {
                        T3Outbox.drainNow(context)
                    } finally {
                        pending.finish()
                    }
                }
            }
            T3Hold.ACTION_RELEASE, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                T3Hold.alarmFired()
                val pending = goAsync()
                kotlin.concurrent.thread(name = "t3-hold") {
                    try {
                        if (intent.action != T3Hold.ACTION_RELEASE) runCatching {
                            T3AutoInstall.noteInstalled(context)
                            T3AutoInstall.schedule(context)
                        }
                        runCatching { T3Hold.check(context) }
                        T3Outbox.drainNow(context)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
