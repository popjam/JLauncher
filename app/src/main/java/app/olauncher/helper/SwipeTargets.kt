package app.olauncher.helper

import android.content.Context

object SwipeTargets {

    enum class Target(val saved: String) { APP("APP"), PROJECTS("PROJECTS"), STATS("STATS_PROJECT"), STATS_HOME("STATS_HOME") }

    const val SWIPE_BACK = "swipeBack"

    private const val ROW_OF_LISTS = "STATS"

    fun parse(saved: String?, left: Boolean): Target =
        if (saved == ROW_OF_LISTS) Target.PROJECTS
        else Target.entries.firstOrNull { it.saved == saved } ?: if (left) Target.PROJECTS else Target.APP

    fun get(context: Context, left: Boolean): Target = parse(prefs(context).getString(key(left), null), left)

    fun set(context: Context, left: Boolean, target: Target) = prefs(context).edit().putString(key(left), target.saved).apply()

    private fun key(left: Boolean) = if (left) "left" else "right"

    private fun prefs(context: Context) = context.getSharedPreferences("swipe_targets", Context.MODE_PRIVATE)
}
