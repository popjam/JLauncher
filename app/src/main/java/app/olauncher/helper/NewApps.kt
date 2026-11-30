package app.olauncher.helper

import android.content.Context
import android.content.Intent
import app.olauncher.data.Prefs
import java.util.concurrent.ConcurrentHashMap

/**
 * New phone apps start blocked: while [Prefs.lockdownBlockNew] is on, an app first installed after it was
 * switched on is blocked on the phone the first time it's seen (opened, or listed on Apps and websites).
 * Updates keep their install time, so they don't count. Each app is blocked this way once, so unblocking
 * one sticks.
 *
 * Also where the allow list, taken out, is turned into the same lockdown: every app it didn't allow is
 * blocked, and new apps start blocked.
 */
object NewApps {

    /** Packages already looked at since JLauncher started, so opening an app doesn't read its install time each time */
    private val checked = ConcurrentHashMap.newKeySet<String>()

    /** Blocks [pkg] on the phone if it's new; true when it did */
    fun check(context: Context, pkg: String, prefs: Prefs = Prefs(context)): Boolean {
        if (!prefs.lockdownBlockNew || pkg in checked) return false
        val installed = runCatching { context.packageManager.getPackageInfo(pkg, 0).firstInstallTime }.getOrNull() ?: return false
        checked += pkg
        if (!isNew(installed, prefs.lockdownBlockNewSince, pkg, prefs.lockdownNewSeen) || !Lockdown.canBlock(context, pkg)) return false
        prefs.lockdownBlockedApps = prefs.lockdownBlockedApps + pkg
        prefs.lockdownNewSeen = prefs.lockdownNewSeen + pkg
        return true
    }

    /** Whether an app installed at [installed] is new: after the switch went on at [since], and not blocked this way before */
    fun isNew(installed: Long, since: Long, pkg: String, seen: Set<String>) = since > 0 && installed > since && pkg !in seen

    /** Looks at every app with an icon, for when the list is shown */
    fun checkAll(context: Context, prefs: Prefs = Prefs(context)) {
        if (!prefs.lockdownBlockNew) return
        launchable(context).forEach { check(context, it, prefs) }
    }

    /** Switches new apps starting blocked on or off; from now on when on */
    fun setOn(prefs: Prefs, on: Boolean) {
        if (on && !prefs.lockdownBlockNew) prefs.lockdownBlockNewSince = System.currentTimeMillis()
        prefs.lockdownBlockNew = on
        checked.clear()
    }

    private fun launchable(context: Context): Set<String> = runCatching {
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }.toSet()
    }.getOrDefault(emptySet())

    /**
     * The allow list, from before it was taken out, as the same lockdown: each app it didn't allow is
     * blocked on the phone, and new apps start blocked. Done once.
     */
    fun migrateAllowList(context: Context, prefs: Prefs = Prefs(context)) {
        if (prefs.lockdownAppMode != Lockdown.ALLOW) return
        val allowed = prefs.lockdownAllowedApps + prefs.lockdownEssentials
        val blocked = launchable(context).filter { it !in allowed && Lockdown.canBlock(context, it) }
        prefs.lockdownBlockedApps = prefs.lockdownBlockedApps + blocked
        prefs.lockdownAppMode = 0
        setOn(prefs, true)
    }
}
