package app.olauncher.helper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.olauncher.BuildConfig
import app.olauncher.data.Prefs

object Lists {

    const val LISTS = "lists"
    const val CARDS = "cards"
    val STYLES = listOf(LISTS, CARDS)

    private const val READY = false
    private const val TRIAL = "lists_trial"
    private const val ON = "on"

    @Volatile private var trial: Boolean? = null

    fun on(context: Context): Boolean = READY || BuildConfig.DEBUG && (trial
        ?: context.applicationContext.getSharedPreferences(TRIAL, Context.MODE_PRIVATE).getBoolean(ON, false).also { trial = it })

    fun pages(context: Context): Boolean = on(context) && style(context) == LISTS

    fun style(context: Context): String = Prefs(context).pageStyle.takeIf { it in STYLES } ?: LISTS

    fun setStyle(context: Context, style: String) {
        Prefs(context).pageStyle = style
    }

    internal fun tryOut(context: Context, on: Boolean) {
        trial = on
        context.applicationContext.getSharedPreferences(TRIAL, Context.MODE_PRIVATE).edit().putBoolean(ON, on).apply()
    }
}

class ListsTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!BuildConfig.DEBUG) return
        if (intent.hasExtra("on")) Lists.tryOut(context, intent.getBooleanExtra("on", false))
        intent.getStringExtra("style")?.takeIf { it in Lists.STYLES }?.let { Lists.setStyle(context, it) }
        if (intent.getBooleanExtra("unlock", false)) RowLocks.forgetAll(context)
        intent.getStringExtra("lock")?.let { lock(context.applicationContext, it, intent.getIntExtra("inSeconds", 0), intent.getIntExtra("minutes", 2)) }
    }

    private fun lock(context: Context, what: String, inSeconds: Int, minutes: Int) {
        val ms = minutes.coerceIn(1, 60) * 60_000L
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (what == "t3") AppLocks.add(context, app.olauncher.t3.T3Lock.FAMILY, ms)
            else if (RowLocks.allowed(RowLocks.page(what))) RowLocks.lock(context, what, what.substringAfter('|'), ms)
            android.util.Log.i("ListsTest", "Locked $what for $minutes min")
        }, inSeconds.coerceIn(0, 600) * 1000L)
    }
}
