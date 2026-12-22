package app.olauncher.t3

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class T3Notice(val environmentId: String, val machine: String, val untilMs: Long)

object T3RestartRules {

    fun add(notices: List<T3Notice>, notice: T3Notice): List<T3Notice> = notices.filterNot { it.environmentId == notice.environmentId } + notice

    fun clear(notices: List<T3Notice>, environmentId: String): List<T3Notice> = notices.filterNot { it.environmentId == environmentId }

    fun live(notices: List<T3Notice>, now: Long): List<T3Notice> = notices.filter { it.untilMs > now }

    fun holds(notices: List<T3Notice>, localEnv: String?, now: Long): Boolean =
        live(notices, now).any { localEnv == null || it.environmentId == localEnv }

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

    private fun schedule(ctx: Context, untilMs: Long) {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ T3Outbox.drainSoon(ctx) }, (untilMs - System.currentTimeMillis()).coerceAtLeast(0) + 1_500)
    }

    fun clear(context: Context, environmentId: String) = synchronized(lock) {
        save(context, T3RestartRules.clear(notices(context), environmentId))
    }

    fun learn(context: Context, states: List<T3MachineState>) = synchronized(lock) {
        val before = notices(context)
        val after = T3RestartRules.fromStates(before, states)
        if (after != before) save(context, after)
    }

    fun holds(context: Context, now: Long = System.currentTimeMillis()): Boolean =
        T3RestartRules.holds(notices(context), T3RestartRules.localEnvironment(T3Store(context).projectsJson), now)

    fun endsAt(context: Context, now: Long = System.currentTimeMillis()): Long? =
        T3RestartRules.live(notices(context), now).maxOfOrNull { it.untilMs }
}
