package app.olauncher.helper

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/**
 * Other launchers: every installed app that offers to be the home screen, apart from JLauncher and the
 * system's own (the fallback home, Settings). Lockdown's "Changing launcher" lock closes them, so one
 * can't be opened to ask to become the default.
 */
object Launchers {

    private const val KEEP_MS = 30_000L

    private var cached: Set<String> = emptySet()
    private var cachedAt = 0L

    private fun homeIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    /** The other launchers installed, looked at again at most every 30 seconds or when [fresh] */
    fun others(context: Context, fresh: Boolean = false): Set<String> {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!fresh && cachedAt != 0L && now - cachedAt < KEEP_MS) return cached
        val pm = context.packageManager
        cached = runCatching {
            pm.queryIntentActivities(homeIntent(), PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.toSet()
                .filter { it != context.packageName && !isSystem(pm, it) }.toSet()
        }.getOrDefault(emptySet())
        cachedAt = now
        return cached
    }

    /** Whether [pkg] is another launcher */
    fun isOther(context: Context, pkg: String) = pkg != context.packageName && pkg in others(context)

    private fun isSystem(pm: PackageManager, pkg: String) = runCatching {
        pm.getApplicationInfo(pkg, 0).flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }.getOrDefault(false)

    /** The default home app's package; "android" (the chooser) when none is set */
    fun defaultHome(context: Context): String? = runCatching {
        context.packageManager.resolveActivity(homeIntent(), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    }.getOrNull()

    /** Whether JLauncher is the default home app */
    fun isDefault(context: Context) = defaultHome(context) == context.packageName

    /** Opens JLauncher's home screen directly, for when Home would open another launcher */
    fun openJLauncher(context: Context) {
        runCatching {
            context.startActivity(Intent(context, app.olauncher.MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }

    /**
     * Whether JLauncher takes Home back now: lockdown's launcher lock is on, keeping Home is switched on,
     * and another app is the default home app
     */
    fun takesHomeBack(context: Context, prefs: app.olauncher.data.Prefs = app.olauncher.data.Prefs(context)) =
        prefs.lockdownKeepHome && Lockdown.isLocked(context, Lockdown.Lock.LAUNCHER, prefs) && !isDefault(context)
}
