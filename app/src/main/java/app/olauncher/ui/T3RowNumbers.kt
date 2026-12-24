package app.olauncher.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3PhoneSettings
import app.olauncher.t3.T3Stats
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Usage
import org.json.JSONObject
import java.util.concurrent.Executors

internal object RowNumberRules {
    const val SAVING_MS = 15 * 60_000L
    const val RETRY_MS = 60_000L

    enum class From { HOME, OPENED, STAYING }

    fun waitMs(minutes: Int, saving: Boolean): Long? = when {
        minutes <= 0 -> null
        saving -> maxOf(minutes * 60_000L, SAVING_MS)
        else -> minutes * 60_000L
    }

    fun leftMs(age: Long?, waitMs: Long, failed: Boolean, from: From): Long {
        if (age == null) return 0
        val wait = when {
            !failed || from == From.HOME -> waitMs
            from == From.OPENED -> 0
            else -> minOf(waitMs, RETRY_MS)
        }
        return (wait - age).coerceAtLeast(0)
    }
}

internal object T3RowNumbers {
    private const val STATS_PATH = "t3/stats"

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "t3-row-numbers").apply { isDaemon = true } }

    private var reading = false
    private var readAt: Long? = null
    private var failed = false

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
                val next = check(app, from)
                from = RowNumberRules.From.STAYING
                next?.let { main.postDelayed(this, it.coerceAtLeast(1_000L)) }
            }
        }
        f.viewLifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onPause(owner: LifecycleOwner) {
                main.removeCallbacks(tick)
                owner.lifecycle.removeObserver(this)
            }
        })
        main.post(tick)
        if (T3Store(app).signedIn && DataLists.cached(DataLists.FOLDER, STATS_PATH) == null) DataLists.preload(app, DataLists.FOLDER, STATS_PATH)
    }

    private fun check(app: Context, from: RowNumberRules.From): Long? {
        val saving = app.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        val wait = RowNumberRules.waitMs(T3PhoneSettings.rowMinutes(app), saving) ?: return null
        if (reading) return RowNumberRules.RETRY_MS
        val left = RowNumberRules.leftMs(readAt?.let { SystemClock.elapsedRealtime() - it }, wait, failed, from)
        if (left > 0) return left
        reading = true
        worker.execute {
            val ok = read(app, wait / 1_000)
            main.post {
                reading = false
                readAt = SystemClock.elapsedRealtime()
                failed = !ok
            }
        }
        return minOf(wait, RowNumberRules.RETRY_MS)
    }

    private fun read(app: Context, maxAgeSeconds: Long): Boolean {
        val api = T3Api.from(app) ?: return false
        return try {
            val answer = JSONObject(api.numbersJson(maxAgeSeconds))
            answer.optJSONObject("stats")?.let { T3StatsPeak.save(app, T3Stats.peak(T3Stats.parse(it.toString()))) }
            answer.optJSONObject("usage")?.let { usage ->
                if (T3Usage.take(app, usage.toString())) DataLists.changed(DataLists.FOLDER)
            }
            true
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Store(app).signOut()
            false
        } catch (e: Exception) {
            false
        }
    }
}
