package app.olauncher.helper

import android.content.Context
import android.content.pm.LauncherApps
import android.os.SystemClock

/**
 * The phone's apps with a launcher icon (for this user), read in one call and kept a minute, so pages
 * that ask about many apps (Lockdown's lists) don't ask the system once per app. Read again sooner
 * when an app is installed or removed ([invalidate]).
 */
object InstalledApps {

    private class Read(val at: Long, val packages: Set<String>)

    @Volatile private var read: Read? = null

    /** Every launchable package; read now if what's kept is over a minute old */
    fun packages(context: Context): Set<String> {
        val now = SystemClock.elapsedRealtime()
        read?.let { if (now - it.at < KEEP_MS) return it.packages }
        val packages = runCatching {
            val launcher = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
            launcher.getActivityList(null, android.os.Process.myUserHandle()).mapTo(HashSet()) { it.applicationInfo.packageName }
        }.getOrNull() ?: return emptySet()
        read = Read(now, packages)
        return packages
    }

    /** Whether [pkg] has a launcher icon: [isPackageInstalled], from the list kept */
    fun has(context: Context, pkg: String) = pkg in packages(context)

    fun invalidate() {
        read = null
    }

    private const val KEEP_MS = 60_000L
}
