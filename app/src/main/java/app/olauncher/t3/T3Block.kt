package app.olauncher.t3

import android.content.Context
import app.olauncher.R
import app.olauncher.ui.DataLists
import app.olauncher.helper.AppLocks
import app.olauncher.ui.LockdownGate
import org.json.JSONObject

object T3Block {

    const val PUSH = "assistant-block"
    const val REASON = "blocked"

    data class Kept(val startedAt: Long, val asked: Long, val lock: AppLocks.Lock)

    data class State(val startedAt: Long, val until: Long)

    fun join(kept: Kept?, startedAt: Long, until: Long, now: AppLocks.Now): Kept? {
        if (startedAt <= 0L || until <= startedAt) return kept
        val kLeft = kept?.let { AppLocks.msLeft(it.lock, now) } ?: 0L
        val left = until - now.wall
        if (kept == null || kLeft <= 0L) {
            if (left <= 0L || (kept != null && until <= kept.asked)) return kept
            return Kept(startedAt, until, AppLocks.Lock(until, now.elapsed + left, now.boot))
        }
        val start = minOf(kept.startedAt, startedAt)
        if (until <= kept.asked) return if (start == kept.startedAt) kept else kept.copy(startedAt = start)
        val total = maxOf(kLeft, left)
        return Kept(start, until, AppLocks.Lock(now.wall + total, now.elapsed + total, now.boot))
    }

    fun state(kept: Kept?, now: AppLocks.Now): State? {
        val left = kept?.let { AppLocks.msLeft(it.lock, now) } ?: return null
        return if (left > 0L) State(kept.startedAt, now.wall + left) else null
    }

    fun visible(chat: List<AssistantMessage>, startedAt: Long): List<AssistantMessage> =
        chat.filter { !it.fromUser && it.at >= startedAt }

    fun later(blockUntil: Long?, otherUntil: Long?): Long? =
        if (blockUntil == null || otherUntil == null) otherUntil else maxOf(blockUntil, otherUntil)

    fun sheet(sheet: T3Lock.Sheet, blocked: Boolean): T3Lock.Sheet = if (!blocked) sheet else when (sheet) {
        T3Lock.Sheet.OPEN -> T3Lock.Sheet.NO_ASSISTANT
        T3Lock.Sheet.ASSISTANT_ONLY -> T3Lock.Sheet.LOCKED
        else -> sheet
    }

    fun parse(o: JSONObject?): Pair<Long, Long>? {
        o ?: return null
        val startedAt = o.optLong("startedAt", 0L)
        val until = o.optLong("until", 0L)
        return if (startedAt > 0L && until > startedAt) startedAt to until else null
    }

    fun encode(kept: Kept): String = JSONObject().put("s", kept.startedAt).put("a", kept.asked)
        .put("w", kept.lock.wall).put("e", kept.lock.elapsed).put("b", kept.lock.boot).toString()

    fun decode(text: String?): Kept? = runCatching {
        val o = JSONObject(text ?: return null)
        Kept(o.getLong("s"), o.getLong("a"), AppLocks.Lock(o.getLong("w"), o.getLong("e"), o.optInt("b", -1)))
    }.getOrNull()

    private const val FILE = "t3block"
    private const val KEY = "block"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Volatile private var cache: Pair<String?, Kept?>? = null

    private fun kept(context: Context): Kept? {
        val text = prefs(context).getString(KEY, null)
        cache?.let { if (it.first == text) return it.second }
        return decode(text).also { cache = text to it }
    }

    fun current(context: Context): State? {
        val kept = kept(context) ?: return null
        return state(kept, AppLocks.now(context))
    }

    fun on(context: Context) = current(context) != null

    fun learn(context: Context, startedAt: Long, until: Long) {
        val app = context.applicationContext
        synchronized(this) {
            val before = kept(app)
            val after = join(before, startedAt, until, AppLocks.now(app))
            if (after == null || after == before) return
            prefs(app).edit().putString(KEY, encode(after)).apply()
        }
        T3AssistantStore.redraw()
        android.os.Handler(android.os.Looper.getMainLooper()).post { DataLists.changed() }
        if (on(app)) runCatching { T3Push.stripAssistantReply(app) }
    }

    fun learn(context: Context, o: JSONObject?) {
        val (startedAt, until) = parse(o) ?: return
        learn(context, startedAt, until)
    }

    fun refused(context: Context, failure: T3Failure): Boolean {
        if (failure.status != 423 || failure.reason != REASON) return false
        val until = T3Inbox.millis(failure.until) ?: return false
        learn(context, current(context)?.startedAt ?: System.currentTimeMillis(), until)
        return on(context)
    }

    fun words(context: Context, until: Long?): String {
        val name = T3AssistantStore.name(context)
        return if (until == null) context.getString(R.string.t3_blocked, name)
        else context.getString(R.string.t3_blocked_until, name, LockdownGate.time(context, until))
    }
}
