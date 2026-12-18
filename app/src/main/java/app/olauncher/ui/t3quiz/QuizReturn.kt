package app.olauncher.ui.t3quiz

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import app.olauncher.helper.Launchers

/**
 * Where a quiz opened from its notification goes once it's sent: back to the app that was on screen when the notification
 * was tapped. (Tapped over JLauncher, the quiz sits on top of the page that was showing, so leaving it is enough.)
 */
internal object QuizReturn {

    private class Back(val threadId: String, val requestId: String, val pkg: String)

    private var back: Back? = null

    /** Our own resume caused by the tap itself may already be in the usage events: it is this recent, at most */
    private const val TAP_MS = 5_000L
    private const val LOOK_BACK_MS = 3 * 60 * 60 * 1000L

    /** A notification is opening [threadId]/[requestId] while JLauncher wasn't in front: remembers the app that was */
    fun remember(context: Context, threadId: String, requestId: String?) {
        back = null
        if (requestId == null) return
        back = frontApp(context)?.let { Back(threadId, requestId, it) }
    }

    /** Left without sending: the app isn't opened again later for it */
    fun forget(threadId: String, requestId: String) {
        if (back?.let { it.threadId == threadId && it.requestId == requestId } == true) back = null
    }

    /** Opens the remembered app again if it was remembered for this quiz; true when it did */
    fun goBack(context: Context, threadId: String, requestId: String): Boolean {
        val b = back?.takeIf { it.threadId == threadId && it.requestId == requestId } ?: return false
        back = null
        val app = context.applicationContext
        val open = app.packageManager.getLaunchIntentForPackage(b.pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return false
        return runCatching { app.startActivity(open) }.isSuccess
    }

    /** The app last brought to the front, from the usage events; null when it was JLauncher, a launcher or the system UI */
    private fun frontApp(context: Context): String? = runCatching {
        val usage = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        val events = usage.queryEvents(now - LOOK_BACK_MS, now)
        val e = UsageEvents.Event()
        var front: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
            if (e.packageName == context.packageName && now - e.timeStamp < TAP_MS) continue
            front = e.packageName
        }
        // Not the system's recents or other launchers (Settings also offers a fallback home, so that alone doesn't count)
        front?.takeIf { it != context.packageName && it != "com.android.systemui" && !Launchers.isOther(context, it) &&
            context.packageManager.getLaunchIntentForPackage(it) != null }
    }.getOrNull()
}
