package app.olauncher.helper

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

object InstalledApps {

    private class Read(val at: Long, val change: Int, val packages: Set<String>)

    @Volatile private var read: Read? = null
    private val changes = AtomicInteger()
    private val reading = AtomicBoolean(false)
    private val waiting = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>()

    fun packages(context: Context): Set<String> {
        val last = read
        if (last != null && fresh(last.at, last.change, SystemClock.elapsedRealtime(), changes.get())) return last.packages
        if (last != null && Looper.myLooper() == Looper.getMainLooper()) {
            readLater(context)
            return last.packages
        }
        return readNow(context) ?: last?.packages ?: emptySet()
    }

    internal fun fresh(at: Long, change: Int, now: Long, changed: Int) = change == changed && now - at < KEEP_MS

    fun isRead() = read != null

    fun readLater(context: Context, then: (() -> Unit)? = null) {
        then?.let { waiting += it }
        if (!reading.compareAndSet(false, true)) return
        val app = context.applicationContext
        thread(name = "installed-apps") {
            val done = try { readNow(app) != null } finally { reading.set(false) }
            val told = generateSequence { waiting.poll() }.toList()
            if (done) Handler(Looper.getMainLooper()).post { told.forEach { it() } }
        }
    }

    private fun readNow(context: Context): Set<String>? {
        val change = changes.get()
        val at = SystemClock.elapsedRealtime()
        val packages = runCatching {
            val launcher = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
            launcher.getActivityList(null, android.os.Process.myUserHandle()).mapTo(HashSet()) { it.applicationInfo.packageName }
        }.getOrNull() ?: return null
        read = Read(at, change, packages)
        return packages
    }

    fun has(context: Context, pkg: String) = pkg in packages(context)

    fun invalidate() {
        changes.incrementAndGet()
    }

    private const val KEEP_MS = 60_000L
}
