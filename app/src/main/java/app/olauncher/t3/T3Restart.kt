package app.olauncher.t3

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class T3Notice(val environmentId: String, val machine: String, val untilMs: Long)

object T3RestartRules {

    fun add(notices: List<T3Notice>, notice: T3Notice): List<T3Notice> = notices.filterNot { it.environmentId == notice.environmentId } + notice

    fun clear(notices: List<T3Notice>, environmentId: String): List<T3Notice> = notices.filterNot { it.environmentId == environmentId }

    fun live(notices: List<T3Notice>, now: Long): List<T3Notice> = notices.filter { it.untilMs > now }

    fun holds(notices: List<T3Notice>, localEnv: String?, now: Long, env: String? = null): Boolean =
        live(notices, now).any { localEnv == null || it.environmentId == localEnv || it.environmentId == env }

    fun untilOf(until: String?, now: Long): Long = (T3Inbox.millis(until) ?: (now + UNKNOWN_MS)).coerceAtLeast(now + SOONEST_MS)

    const val UNKNOWN_MS = 60_000L
    const val SOONEST_MS = 5_000L

    fun fromStates(notices: List<T3Notice>, states: List<T3MachineState>): List<T3Notice> {
        var next = notices
        for (s in states) {
            when (s.availability) {
                T3Availability.RESTARTING -> {
                    val until = T3Inbox.millis(s.restartingUntil) ?: continue
                    next = add(next, T3Notice(s.environmentId, s.name, until))
                }
                T3Availability.ONLINE -> next = clear(next, s.environmentId)
                T3Availability.OFFLINE -> Unit
            }
        }
        return next
    }

    fun localEnvironment(projectsJson: String?): String? = runCatching {
        val machines = JSONObject(projectsJson ?: return null).optJSONArray("machines") ?: return null
        (0 until machines.length()).mapNotNull { machines.optJSONObject(it) }.firstOrNull { it.optBoolean("local", false) }
            ?.optString("environmentId")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun encode(notices: List<T3Notice>): String = JSONArray(notices.map {
        JSONObject().put("env", it.environmentId).put("machine", it.machine).put("until", it.untilMs)
    }).toString()

    fun decode(raw: String?): List<T3Notice> = runCatching {
        val a = JSONArray(raw ?: return emptyList())
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
            val env = o.optString("env").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            T3Notice(env, o.optString("machine"), o.optLong("until"))
        }
    }.getOrDefault(emptyList())
}

object T3Restart {

    private const val PREFS = "t3restart"
    private val lock = Any()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun notices(context: Context): List<T3Notice> = synchronized(lock) { T3RestartRules.decode(prefs(context).getString("notices", null)) }

    private fun save(context: Context, notices: List<T3Notice>) =
        prefs(context).edit().putString("notices", T3RestartRules.encode(notices)).apply()

    fun note(context: Context, environmentId: String, machine: String, untilMs: Long) {
        val ctx = context.applicationContext
        synchronized(lock) { save(ctx, T3RestartRules.add(notices(ctx), T3Notice(environmentId, machine, untilMs))) }
        schedule(ctx, untilMs)
        android.os.Handler(android.os.Looper.getMainLooper()).post { app.olauncher.ui.DataLists.changed() }
    }

    fun learn(context: Context, environmentId: String?, machine: String?, failure: T3Failure): Boolean {
        if (!failure.restarting) return false
        val env = environmentId?.takeIf { it.isNotBlank() } ?: T3RestartRules.localEnvironment(T3Store(context).projectsJson) ?: return false
        note(context, env, machine.orEmpty(), T3RestartRules.untilOf(failure.until, System.currentTimeMillis()))
        return true
    }

    private fun schedule(ctx: Context, untilMs: Long) {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ T3Outbox.drainSoon(ctx) }, (untilMs - System.currentTimeMillis()).coerceAtLeast(0) + AFTER_MS)
        if (T3Outbox.hasWaiting(ctx)) wake(ctx, untilMs)
    }

    fun wakeForWaiting(context: Context) {
        val now = System.currentTimeMillis()
        T3RestartRules.live(notices(context), now).minOfOrNull { it.untilMs }?.let { wake(context.applicationContext, it) }
    }

    private fun wake(ctx: Context, untilMs: Long) {
        val pending = android.app.PendingIntent.getBroadcast(ctx, 0x7f3c0003,
            android.content.Intent(ctx, T3HoldReceiver::class.java).setAction(ACTION_DRAIN),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            ctx.getSystemService(android.app.AlarmManager::class.java)
                ?.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, untilMs + AFTER_MS, pending)
        }
    }

    const val ACTION_DRAIN = "app.olauncher.t3.RESTART_DRAIN"
    private const val AFTER_MS = 1_500L

    fun forget(context: Context) = synchronized(lock) { prefs(context).edit().clear().apply() }

    fun clear(context: Context, environmentId: String) = synchronized(lock) {
        save(context, T3RestartRules.clear(notices(context), environmentId))
    }

    fun learn(context: Context, states: List<T3MachineState>) = synchronized(lock) {
        val before = notices(context)
        val after = T3RestartRules.fromStates(before, states)
        if (after != before) save(context, after)
    }

    fun holds(context: Context, environmentId: String? = null, now: Long = System.currentTimeMillis()): Boolean =
        T3RestartRules.holds(notices(context), T3RestartRules.localEnvironment(T3Store(context).projectsJson), now, environmentId)

    fun endsAt(context: Context, now: Long = System.currentTimeMillis()): Long? =
        T3RestartRules.live(notices(context), now).maxOfOrNull { it.untilMs }
}
