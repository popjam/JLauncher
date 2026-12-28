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
import app.olauncher.scene.SceneStore
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3PhoneSettings
import app.olauncher.t3.T3Stats
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Usage
import app.olauncher.t3.T3UsageData
import app.olauncher.t3.T3UsageRules
import app.olauncher.t3.T3UsageStatus
import org.json.JSONObject
import java.util.concurrent.Executors

internal object RowNumberRules {
    const val SAVING_MS = 15 * 60_000L
    const val RETRY_MS = 60_000L
    const val PENDING_MS = 10_000L
    const val HOME_TRIES = 3

    enum class From { HOME, OPENED, STAYING }

    enum class Result { READ, PENDING, FAILED }

    fun waitMs(minutes: Int, saving: Boolean): Long? = when {
        minutes <= 0 -> null
        saving -> maxOf(minutes * 60_000L, SAVING_MS)
        else -> minutes * 60_000L
    }

    fun leftMs(age: Long?, waitMs: Long, from: From, last: Result = Result.READ, fails: Int = 0, pastReset: Boolean = false): Long {
        if (age == null) return 0
        val wait = when {
            last == Result.FAILED && from == From.HOME && fails >= HOME_TRIES -> waitMs
            last != Result.READ && from == From.OPENED -> 0
            last == Result.PENDING -> minOf(waitMs, PENDING_MS)
            last == Result.FAILED || pastReset -> minOf(waitMs, RETRY_MS)
            else -> waitMs
        }
        return (wait - age).coerceAtLeast(0)
    }

    fun result(usage: T3UsageData?, now: Long, waitMs: Long): Result {
        val main = usage?.let { it.provider(it.main) } ?: return Result.READ
        val checkable = main.status == T3UsageStatus.OK || main.status == T3UsageStatus.COLD
        val old = main.checkedAt == null || now - main.checkedAt > waitMs + RETRY_MS || T3UsageRules.resetPassed(main, now)
        return if (checkable && old) Result.PENDING else Result.READ
    }
}

internal object T3RowNumbers {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "t3-row-numbers").apply { isDaemon = true } }

    private var reading = false
    private var readAt: Long? = null
    private var last = RowNumberRules.Result.READ
    private var fails = 0
    private var resetsAt: Long? = null

    fun home(context: Context) {
        val app = context.applicationContext
        Looper.myQueue().addIdleHandler {
            check(app, RowNumberRules.From.HOME)
            false
        }
    }

    fun shown(f: Fragment) {
        val app = f.context?.applicationContext ?: return
        if (f.view == null) return
        val tick = object : Runnable {
            var from = RowNumberRules.From.OPENED
            override fun run() {
                if (!f.isResumed) return
                val waiting = reading
                val next = check(app, from) ?: return
                if (!waiting) from = RowNumberRules.From.STAYING
                main.postDelayed(this, next.coerceAtLeast(1_000L))
            }
        }
        f.viewLifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onPause(owner: LifecycleOwner) {
                main.removeCallbacks(tick)
                owner.lifecycle.removeObserver(this)
            }
        })
        main.post(tick)
        if (T3Store(app).signedIn) T3StatsLists.seed(app)
    }

    private fun check(app: Context, from: RowNumberRules.From): Long? {
        if (reading) return 1_000L
        val saving = app.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        val wait = RowNumberRules.waitMs(T3PhoneSettings.rowMinutes(app), saving) ?: return null
        val left = RowNumberRules.leftMs(readAt?.let { SystemClock.elapsedRealtime() - it }, wait, from, last, fails,
            pastReset = resetsAt?.let { it <= System.currentTimeMillis() } == true)
        if (left > 0) return left
        if (app.getSystemService(ConnectivityManager::class.java)?.activeNetwork == null) return RowNumberRules.PENDING_MS
        reading = true
        worker.execute {
            val result = read(app, wait)
            val usage = T3Usage.kept(app)
            val reset = usage?.provider(usage.main)?.let { T3UsageRules.nextReset(it, System.currentTimeMillis()) }
            main.post {
                reading = false
                readAt = SystemClock.elapsedRealtime()
                last = result
                fails = if (result == RowNumberRules.Result.FAILED) fails + 1 else 0
                resetsAt = reset
            }
        }
        return 1_000L
    }

    private fun read(app: Context, waitMs: Long): RowNumberRules.Result {
        val api = T3Api.from(app) ?: return RowNumberRules.Result.FAILED
        return try {
            val answer = JSONObject(api.numbersJson(waitMs / 1_000))
            answer.optJSONObject("stats")?.let { T3ComputerStore.takeAll(app, T3Stats.parse(it.toString())) }
            answer.optJSONArray("creatures")?.let { found -> main.post { SceneStore.take(app, found) } }
            val usage = answer.optJSONObject("usage")?.toString()
            if (usage != null && T3Usage.take(app, usage)) {
                ProjectFolders.redoRows(app, ProjectRegistry.T3)
                DataLists.changed(DataLists.FOLDER)
            }
            RowNumberRules.result(T3UsageRules.parse(usage), System.currentTimeMillis(), waitMs)
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Store(app).signOut() else T3ComputerStore.failed(app, e)
            RowNumberRules.Result.FAILED
        } catch (e: Exception) {
            RowNumberRules.Result.FAILED
        }
    }
}
