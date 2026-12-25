package app.olauncher.helper

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import app.olauncher.R
import app.olauncher.data.AppModel
import app.olauncher.data.Prefs
import app.olauncher.ui.AppIcons
import app.olauncher.ui.AppLooks
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object IconRequests {

    private const val FILE = "icon_requests"
    private const val ASKS = "asks"
    private const val AUTO = "auto"
    private const val PC = "pc"
    private const val WORK = "icon-requests"
    private const val QUICK_MS = 4_000L
    private const val QUICK_FOR_MS = 2 * 60_000L
    private const val SLOW_MS = 30_000L

    private val main = Handler(Looper.getMainLooper())
    private val net = Executors.newSingleThreadExecutor()
    private val watchers = LinkedHashMap<Any, () -> Unit>()
    private var quickFrom = 0L
    @Volatile private var kept: Pair<String?, List<IconRules.Ask>>? = null

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun all(c: Context): List<IconRules.Ask> {
        val saved = prefs(c).getString(ASKS, null)
        kept?.let { if (it.first == saved) return it.second }
        return IconRules.read(saved).also { kept = saved to it }
    }

    @Synchronized
    private fun change(c: Context, by: (List<IconRules.Ask>) -> List<IconRules.Ask>) {
        val next = by(all(c))
        prefs(c).edit().apply { if (next.isEmpty()) remove(ASKS) else putString(ASKS, IconRules.write(next)) }.apply()
    }

    fun of(c: Context, key: String): IconRules.Ask? = IconRules.of(all(c), key)

    fun machine(c: Context): String? = prefs(c).getString(PC, null)?.ifEmpty { null }

    fun note(c: Context, key: String): String? {
        val asks = all(c)
        if (asks.isEmpty()) return null
        val ask = IconRules.of(asks, key) ?: return null
        return c.getString(when (IconRules.state(ask, System.currentTimeMillis())) {
            IconRules.State.SENDING -> R.string.icon_sending
            IconRules.State.WAITING -> R.string.icon_waiting
            IconRules.State.DRAWING -> R.string.icon_drawing
            IconRules.State.FAILED -> R.string.icon_failed
        })
    }

    fun ask(c: Context, pkg: String, user: String, label: String, words: String): Boolean {
        if (!LockdownSync.linked(c)) return false
        val app = c.applicationContext
        val key = HomeLooks.appKey(pkg, user)
        val look = HomeLooks.apps(app)[key]
        val built = AppIcons.named(look?.icon) ?: AppIcons.builtIn(pkg, label)
        change(app) {
            IconRules.add(it, IconRules.Ask(UUID.randomUUID().toString(), pkg, key.substringAfter('|', ""), label, words.trim().take(IconRules.WORDS_MAX),
                look?.grid ?: built?.grid, IconRules.signature(look), System.currentTimeMillis()))
        }
        started(app)
        return true
    }

    fun askRow(c: Context, key: String, words: String): Boolean {
        if (!LockdownSync.linked(c) || words.isBlank()) return false
        val app = c.applicationContext
        val pkg = RowNames.packageOf(app, key)
        change(app) {
            IconRules.add(it, IconRules.rowAsk(UUID.randomUUID().toString(), pkg, key, words, RowNames.of(app, key)?.grid, System.currentTimeMillis()))
        }
        started(app)
        return true
    }

    fun retry(c: Context, key: String) {
        val ask = of(c, key) ?: return
        if (ask.thing.isNotEmpty()) {
            askRow(c, ask.thing, ask.label)
            return
        }
        ask(c, ask.pkg, ask.user, ask.label, ask.words)
    }

    fun cancel(c: Context, key: String) {
        val app = c.applicationContext
        change(app) { IconRules.cancel(it, key).filterNot { a -> a.key == key && a.error != null } }
        started(app)
    }

    private fun started(app: Context) {
        quickFrom = SystemClock.elapsedRealtime()
        changed()
        if (all(app).isEmpty()) return
        work(app)
        net.execute { check(app) }
        main.post { tick(app) }
    }

    private fun changed() = main.post { watchers.values.toList().forEach { it() } }

    fun watch(c: Context, owner: Any, onChange: () -> Unit) {
        val app = c.applicationContext
        watchers[owner] = onChange
        if (!busy(app)) return
        quickFrom = SystemClock.elapsedRealtime()
        net.execute { check(app) }
        tick(app)
    }

    fun unwatch(owner: Any) {
        watchers.remove(owner)
        if (watchers.isEmpty()) main.removeCallbacksAndMessages(TICK)
    }

    private val TICK = Any()

    private fun busy(c: Context) = all(c).any { it.open || it.cancelled }

    private fun tick(app: Context) {
        main.removeCallbacksAndMessages(TICK)
        if (watchers.isEmpty() || !busy(app)) return
        val wait = if (SystemClock.elapsedRealtime() - quickFrom < QUICK_FOR_MS) QUICK_MS else SLOW_MS
        main.postAtTime({
            net.execute {
                check(app)
                main.post { tick(app) }
            }
        }, TICK, SystemClock.uptimeMillis() + wait)
    }

    private val checking = Any()

    fun check(app: Context): Boolean = synchronized(checking) {
        if (!busy(app)) return true
        if (!LockdownSync.linked(app)) return false
        val before = all(app)
        val notes = before.map { it.id to IconRules.state(it, System.currentTimeMillis()) }
        runCatching {
            val base = "${LockdownSync.url(app)}/lockdown/${LockdownSync.key(app)}/assistant/icons"
            before.filter { it.cancelled }.forEach { ask ->
                LockdownSync.request(app, "DELETE", "$base/requests/${ask.id}.json", null)
                LockdownSync.request(app, "DELETE", "$base/results/${ask.id}.json", null)
                change(app) { asks -> asks.filter { it.id != ask.id } }
            }
            before.filter { it.open && !it.sent }.forEach { ask ->
                LockdownSync.request(app, "PUT", "$base/requests/${ask.id}.json", IconRules.payload(ask).toString())
                change(app) { asks -> asks.map { if (it.id == ask.id) it.copy(sent = true) else it } }
            }
            val sent = all(app).filter { it.sent }.map { it.id }.toSet()
            if (sent.isEmpty()) return@runCatching
            val live = runCatching { JSONObject(LockdownSync.request(app, "GET", "$base.json", null)) }.getOrElse { e ->
                if (e is org.json.JSONException) JSONObject() else throw e
            }
            live.optJSONObject("worker")?.optString("name")?.ifEmpty { null }?.let { if (it != machine(app)) prefs(app).edit().putString(PC, it).apply() }
            var done = emptyList<IconRules.Done>()
            var drop = emptyList<String>()
            change(app) { asks ->
                val (asked, later) = asks.partition { it.id in sent }
                val step = IconRules.step(asked, live.optJSONObject("requests"), live.optJSONObject("results"), System.currentTimeMillis(), app.getString(R.string.icon_not_drawn))
                done = step.done
                drop = step.drop
                step.asks + later
            }
            done.forEach { put(app, it) }
            drop.forEach { id -> runCatching { LockdownSync.request(app, "DELETE", "$base/results/$id.json", null) } }
        }
        val after = all(app)
        if (after.map { it.id to IconRules.state(it, System.currentTimeMillis()) } != notes) changed()
        !busy(app)
    }

    private fun put(app: Context, done: IconRules.Done) {
        if (done.ask.thing.isNotEmpty()) return RowNames.remember(app, done.ask.thing, done.drawing)
        val key = done.ask.key
        HomeLooks.remember(app, key, done.drawing)
        val look = HomeLooks.apps(app)[key]
        if (IconRules.fits(done.ask, look)) HomeLooks.setApp(app, key, IconRules.drawn(look, done.drawing))
    }

    fun drawNew(c: Context, apps: List<AppModel>) {
        val since = Prefs(c).autoDrawSince
        if (since == 0L || !LockdownSync.linked(c)) return
        val app = c.applicationContext
        net.execute {
            val asked = runCatching { JSONArray(prefs(app).getString(AUTO, "[]")).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
            val looks = HomeLooks.apps(app)
            val fresh = apps.filterIsInstance<AppModel.App>().filter { it.appPackage.isNotEmpty() && it.appPackage != app.packageName }.filter {
                val look = looks[HomeLooks.appKey(it.appPackage, it.user.toString())]
                val has = AppLooks.hasIcon(look, it.appPackage, it.appLabel)
                !has && it.appPackage !in asked && IconRules.wantsAuto(it.appPackage, installed(app, it.appPackage), since, has, asked)
            }.distinctBy { it.appPackage }
            if (fresh.isEmpty()) return@execute
            prefs(app).edit().putString(AUTO, JSONArray(IconRules.autoKept(asked + fresh.map { it.appPackage })).toString()).apply()
            fresh.forEach { ask(app, it.appPackage, it.user.toString(), it.appLabel, "") }
        }
    }

    private fun installed(c: Context, pkg: String): Long = runCatching { c.packageManager.getPackageInfo(pkg, 0).firstInstallTime }.getOrDefault(0L)

    private fun work(app: Context) {
        val work = OneTimeWorkRequestBuilder<IconWorker>()
            .setInitialDelay(1, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 1, TimeUnit.MINUTES)
            .build()
        runCatching { WorkManager.getInstance(app).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, work) }
    }
}

class IconWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result = if (IconRequests.check(applicationContext)) Result.success() else Result.retry()
}
