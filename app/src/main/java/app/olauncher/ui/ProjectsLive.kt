package app.olauncher.ui

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.olauncher.data.Prefs
import app.olauncher.helper.GoosepipeUpdates
import app.olauncher.helper.MassageSync
import app.olauncher.helper.NewsletterSync
import app.olauncher.helper.OneAtATime
import app.olauncher.helper.Reach
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Sync
import java.util.concurrent.CopyOnWriteArrayList

internal object ProjectsLiveRules {
    const val EVERY = 30
    const val EVERY_MAX = 600
    const val FRESH_MS = 10_000L
    const val NEWSLETTER_MS = 60_000L
    const val MASSAGE_MS = 2 * 60_000L
    const val MEOWFIA_MS = 5 * 60_000L
    private const val LEAST = 5

    fun seconds(value: Int): Int = if (value <= 0) 0 else value.coerceIn(LEAST, EVERY_MAX)

    fun newsletterDue(readAt: Long?, now: Long, running: Boolean): Boolean =
        due(readAt, now, if (running) FRESH_MS else NEWSLETTER_MS)

    fun due(readAt: Long?, now: Long, everyMs: Long): Boolean = readAt == null || now - readAt >= everyMs
}

internal object ProjectsLive {

    private val main = Handler(Looper.getMainLooper())
    private val watchers = CopyOnWriteArrayList<() -> Unit>()
    private val t3 = OneAtATime()
    private val web = OneAtATime()

    @Volatile private var newsletterAt: Long? = null
    @Volatile private var massageAt: Long? = null
    @Volatile private var meowfiaAt: Long? = null

    fun shown(f: Fragment, projects: Set<String>, onTick: () -> Unit = {}, changed: () -> Unit) {
        val app = f.context?.applicationContext ?: return
        if (f.view == null) return
        val tick = object : Runnable {
            var first = true
            override fun run() {
                if (!f.isResumed) return
                val opening = first
                first = false
                if (!opening) onTick()
                read(app, projects)
                val saving = app.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
                LiveList.waitMs(Prefs(app).projectsSeconds, saving, failing = !opening && Reach.serverFailing())?.let { main.postDelayed(this, it) }
            }
        }
        watchers += changed
        f.viewLifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onPause(owner: LifecycleOwner) {
                main.removeCallbacks(tick)
                watchers -= changed
                owner.lifecycle.removeObserver(this)
            }
        })
        main.post(tick)
    }

    private fun tell() = main.post { watchers.forEach { it() } }

    private fun read(app: Context, projects: Set<String>) {
        if (app.getSystemService(ConnectivityManager::class.java)?.activeNetwork == null) return
        if (ProjectRegistry.T3 in projects && T3Store(app).signedIn) t3.run("projects-t3") { readT3(app) }
        if (projects.any { it in WEB }) web.run("projects-web") { readWeb(app, projects) }
    }

    private fun readT3(app: Context) {
        runCatching { T3Sync.refresh(app) }.getOrNull() ?: return
        val before = GoosepipeUpdates.cached(app).text
        val after = runCatching { GoosepipeUpdates.fetch(app, minMs = ProjectsLiveRules.FRESH_MS) }.getOrNull()?.text
        if (after == null || after == before) return
        ProjectFolders.redoRows(app, ProjectRegistry.T3)
        tell()
    }

    private fun readWeb(app: Context, projects: Set<String>) {
        val now = SystemClock.elapsedRealtime()
        if (ProjectRegistry.NEWSLETTER in projects && NewsletterSync.paired(app) &&
            ProjectsLiveRules.newsletterDue(newsletterAt, now, NewsletterSync.cached(app)?.status?.running == true)) {
            newsletterAt = now
            if (runCatching { NewsletterSync.fetch(app) }.isSuccess) tell()
        }
        if (ProjectRegistry.MASSAGE in projects && MassageSync.signedIn(app) && ProjectsLiveRules.due(massageAt, now, ProjectsLiveRules.MASSAGE_MS)) {
            massageAt = now
            if (runCatching { MassageSync.fetch(app) }.isSuccess) tell()
        }
        if (ProjectRegistry.MEOWFIA in projects && ProjectsLiveRules.due(meowfiaAt, now, ProjectsLiveRules.MEOWFIA_MS)) {
            meowfiaAt = now
            if (runCatching { MeowfiaWeb.health(app, fetch = true, minMs = ProjectsLiveRules.MEOWFIA_MS) }.isSuccess) tell()
        }
    }

    private val WEB = setOf(ProjectRegistry.NEWSLETTER, ProjectRegistry.MASSAGE, ProjectRegistry.MEOWFIA)
}
