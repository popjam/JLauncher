package app.olauncher.ui.t3ui

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import app.olauncher.helper.Launchers
import app.olauncher.helper.RecentsCardRule
import app.olauncher.helper.ReturnWatch

internal object BackToApp {

    private val watch = ReturnWatch()

    private const val TAP_MS = 5_000L
    private const val LOOK_BACK_MS = 3 * 60 * 60 * 1000L

    fun arm(pkg: String?) = watch.arm(pkg)

    fun clear() = watch.clear()

    fun onPage(context: Context, home: Boolean, resumed: Boolean) {
        val pkg = watch.onPage(home, resumed) ?: return
        val app = context.applicationContext
        val open = app.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
        runCatching { app.startActivity(open) }
    }

    fun frontApp(context: Context): String? = runCatching {
        val usage = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        val events = usage.queryEvents(now - LOOK_BACK_MS, now)
        val e = UsageEvents.Event()
        var front: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType != UsageEvents.Event.ACTIVITY_RESUMED || RecentsCardRule.isCard(e.className)) continue
            if (e.packageName == context.packageName && now - e.timeStamp < TAP_MS) continue
            front = e.packageName
        }
        front?.takeIf { it != context.packageName && it != "com.android.systemui" && !Launchers.isOther(context, it) &&
            context.packageManager.getLaunchIntentForPackage(it) != null }
    }.getOrNull()
}
