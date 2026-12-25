package app.olauncher.ui

import android.app.KeyguardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import app.olauncher.data.Prefs
import app.olauncher.helper.AheadRules
import app.olauncher.helper.Arrangement
import app.olauncher.helper.Lists
import app.olauncher.helper.OnPhone
import app.olauncher.helper.ReadInputs
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal object ReadAhead {

    private const val SETTLE_MS = 1_500L
    private const val CARDS_FRESH_MS = 20_000L
    private const val STATS = 6

    private class Page(val name: String, val readAt: () -> Long?, val read: () -> Unit)

    private val thread = Executors.newSingleThreadExecutor { work ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            work.run()
        }, "read-ahead").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())
    private val reading = AtomicBoolean(false)
    @Volatile private var showing = false
    @Volatile private var routesAt: Long? = null
    private var start: Runnable? = null

    fun home(context: Context) {
        val app = context.applicationContext
        showing = true
        start?.let { main.removeCallbacks(it) }
        start = Runnable { if (showing && reading.compareAndSet(false, true)) thread.execute { read(app) } }
            .also { main.postDelayed(it, if (Lists.on(app)) SETTLE_MS else 0L) }
    }

    fun left() {
        showing = false
        start?.let { main.removeCallbacks(it) }
        start = null
    }

    private fun now(context: Context): AheadRules.Now {
        val power = context.getSystemService(PowerManager::class.java)
        val screenOn = power?.isInteractive != false
        if (!Lists.on(context)) return AheadRules.Now(on = true, showing = showing, locked = false, saving = false, screenOn = screenOn)
        return AheadRules.Now(
            on = Prefs(context).readAhead,
            showing = showing,
            locked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true,
            saving = power?.isPowerSaveMode == true,
            screenOn = screenOn,
        )
    }

    private val inputs = HashMap<String, ReadInputs>()
    private val gaveUp = HashMap<String, Long>()

    private fun read(context: Context) {
        val began = SystemClock.elapsedRealtime()
        var count = 0
        var unchanged = 0
        var slowest = "" to 0L
        var ended = ""
        var looked = began
        fun stops(at: Long): Boolean {
            if (AheadRules.over(began, at)) ended = ", gave up"
            else if (!showing || !AheadRules.reads(now(context))) ended = ", stopped"
            looked = at
            return ended.isNotEmpty()
        }
        val stop = {
            val at = SystemClock.elapsedRealtime()
            !showing || at - looked >= AheadRules.LOOK_MS && stops(at)
        }
        try {
            if (!AheadRules.reads(now(context))) return
            val freshMs = if (Lists.on(context)) AheadRules.everyMs(Prefs(context).readAheadMinutes) else CARDS_FRESH_MS
            val watching = ReadInputs.watching(context)
            for (page in pages(watching)) {
                val at = SystemClock.elapsedRealtime()
                if (stops(at)) break
                if (!AheadRules.due(page.readAt(), at, freshMs) || AheadRules.rests(gaveUp[page.name], at, freshMs)) continue
                if (!AheadRules.again(page.readAt(), at, freshMs) { inputs[page.name]?.changed() != false }) {
                    unchanged++
                    continue
                }
                val noted = ReadInputs()
                inputs.remove(page.name)
                gaveUp.remove(page.name)
                val done = runCatching {
                    noted.read {
                        ReadInputs.note("day") { LocalDate.now() }
                        OnPhone.only(stop, page.read)
                    }
                }.onFailure { if (it !is OnPhone.Stopped) android.util.Log.w("ReadAhead", "Couldn't read ${page.name}", it) }
                val now = SystemClock.elapsedRealtime()
                if (done.exceptionOrNull() is OnPhone.Stopped) {
                    if (AheadRules.over(began, now) && AheadRules.gaveUp(at, now)) gaveUp[page.name] = now
                    if (ended.isEmpty()) ended = ", stopped"
                    break
                }
                if (done.isSuccess) inputs[page.name] = noted
                count++
                if (now - at > slowest.second) slowest = page.name to now - at
            }
        } finally {
            reading.set(false)
            if (count > 0 || ended.isNotEmpty())
                android.util.Log.i("ReadAhead", "$count pages in ${SystemClock.elapsedRealtime() - began} ms, $unchanged unchanged, slowest ${slowest.first} ${slowest.second} ms$ended")
        }
    }

    private fun list(context: Context, page: ListPageFragment): Page =
        Page(page.javaClass.simpleName, { ListPageFragment.readAt(page) }, { ListPageFragment.readAhead(context, page) })

    private fun custom(context: Context, path: String): Page? =
        (ProjectFolders.customPage(path) as? ListPageFragment)?.takeIf { it.loadsOffMain }?.let { list(context, it) }

    private fun data(context: Context, source: String, key: String = ""): Page =
        Page(if (key.isEmpty()) source else "$source/$key", { DataLists.readAt(source, key) }, { DataLists.readAhead(context, source, key) })

    private fun pages(context: Context): Sequence<Page> = sequence {
        yield(list(context, ProjectListFragment()))
        custom(context, ListPages.STATS)?.let { yield(it) }
        yield(Page("routes", { routesAt }) {
            app.olauncher.helper.Routes.fixes(context)
            routesAt = SystemClock.elapsedRealtime()
        })
        if (!Lists.on(context)) return@sequence
        if (Lists.pages(context)) {
            yield(data(context, OverviewRows.SOURCE))
            yield(data(context, DayList.SOURCE, LocalDate.now().toString()))
            val hidden = Arrangement.hidden(context, Arrangement.STATS_LIST)
            StatListFragment.rowIds(context).filter { it !in hidden && StatLists.has(context, it) }.take(STATS)
                .forEach { yield(data(context, StatLists.SOURCE, it)) }
        }
        yield(data(context, DataLists.FOLDER, ListPages.FOLDER))
        ListPages.order(context).mapNotNull { ListPages.path(it) }.forEach { path -> custom(context, path)?.let { yield(it) } }
        if (Lists.pages(context)) yield(data(context, JournalRows.SOURCE))
        yield(data(context, MoneyLists.PURCHASES))
        val off = ListSources.hidden(context, ListPages.PROJECTS)
        ListSources.projects(context).map { it.project.id }
            .filter { it !in off && ProjectFolders.find(it)?.kind is Folder.Kind.Children }
            .forEach { yield(data(context, DataLists.FOLDER, it)) }
    }
}
