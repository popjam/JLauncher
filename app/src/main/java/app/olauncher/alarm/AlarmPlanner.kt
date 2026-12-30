package app.olauncher.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicBoolean

internal object AlarmPlanner {

    private const val LATE_MS = 30 * 60_000L

    private fun manager(c: Context) = c.getSystemService(AlarmManager::class.java)

    private fun broadcast(c: Context, action: String) = PendingIntent.getBroadcast(c, 0, Intent(c, AlarmReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun plan(c: Context) {
        val now = ZonedDateTime.now()
        val next = AlarmStore.soonest(c, now)
        val fire = broadcast(c, AlarmReceiver.FIRE)
        if (next == null) {
            manager(c).cancel(fire)
            return AlarmStore.writePlan(c, null, emptyList())
        }
        val at = next.second.toInstant().toEpochMilli()
        AlarmStore.writePlan(c, at, AlarmStore.all(c).filter { AlarmTimes.next(it, now)?.toInstant()?.toEpochMilli() == at }.map { it.id })
        val show = PendingIntent.getActivity(c, 0, AlarmActivity.list(c), PendingIntent.FLAG_IMMUTABLE)
        try {
            manager(c).setAlarmClock(AlarmManager.AlarmClockInfo(at, show), fire)
        } catch (e: SecurityException) {
            Log.w("Alarms", "No exact alarms", e)
            manager(c).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire)
        }
    }

    fun check(c: Context, run: AlarmRun?) {
        val tick = broadcast(c, AlarmReceiver.TICK)
        if (run == null || !run.live) return manager(c).cancel(tick)
        runCatching { manager(c).setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, run.nextAt(), tick) }
            .onFailure { runCatching { manager(c).setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, run.nextAt(), tick) } }
    }

    private val started = AtomicBoolean()

    fun started(c: Context) {
        val app = c.applicationContext
        if (started.compareAndSet(false, true)) Thread { restore(app) }.start()
    }

    @Synchronized
    fun due(c: Context) {
        val now = System.currentTimeMillis()
        val (at, ids) = AlarmStore.planned(c) ?: return plan(c)
        if (at > now) return plan(c)
        val rang = AlarmStore.all(c).filter { it.id in ids && it.on }
        AlarmStore.write(c, AlarmStore.all(c).map { if (it in rang) AlarmTimes.rang(it) else it })
        if (rang.isEmpty()) return
        if (now - at > LATE_MS) rang.forEach { AlarmNotices.missed(c, it, at) } else AlarmRunner.begin(c, rang)
    }

    @Synchronized
    fun restore(c: Context) {
        due(c)
        val now = ZonedDateTime.now()
        val passed = AlarmStore.all(c).filter { AlarmTimes.passed(it, now) }
        if (passed.isNotEmpty()) AlarmStore.write(c, AlarmStore.all(c).map { if (it in passed) AlarmTimes.rang(it) else it })
        AlarmRunner.resume(c)
    }
}

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            FIRE -> AlarmPlanner.due(context)
            TICK -> AlarmRunner.resume(context)
            Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> AlarmPlanner.restore(context)
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> AlarmPlanner.due(context)
        }
    }

    internal companion object {
        const val FIRE = "app.olauncher.alarm.FIRE"
        const val TICK = "app.olauncher.alarm.TICK"
    }
}

internal object AlarmRunner {

    private var read = false
    private var now: AlarmRun? = null

    @Synchronized
    fun run(c: Context): AlarmRun? {
        if (!read) {
            now = AlarmStore.readRun(c)?.takeIf { it.live }
            read = true
        }
        return now
    }

    @Synchronized
    private fun set(c: Context, run: AlarmRun?) {
        val before = now
        now = run?.takeIf { it.live }
        read = true
        if (before == now) return
        val minor = before != null && run != null && before.copy(progress = 0, stirred = 0) == run.copy(progress = 0, stirred = 0)
        val often = minor && (run!!.stirred - before!!.stirred in 1 until 10_000L)
        if (often) return
        AlarmStore.writeRun(c, now)
        if (run?.phase == AlarmRun.Phase.MISSED) AlarmNotices.missed(c, run.alarm, System.currentTimeMillis())
        if (!minor || run!!.phase == AlarmRun.Phase.WATCHING) AlarmPlanner.check(c, now)
        AlarmStore.tell()
    }

    fun begin(c: Context, alarms: List<Alarm>) {
        val works: (AlarmTask) -> Boolean = { AlarmPhone.works(c, it) }
        val at = AlarmStore.now()
        var run = run(c)
        alarms.forEach { a ->
            val tasks = AlarmTasks.today(a, works)
            run = run?.takeIf { it.live }?.joined(a, tasks, at) ?: AlarmRun.start(a, AlarmStore.rules(c), AlarmStore.boot(c), tasks, at)
        }
        set(c, run)
        serve(c)
    }

    fun change(c: Context, by: (AlarmRun) -> AlarmRun) {
        val before = run(c) ?: return
        set(c, by(before))
    }

    fun tick(c: Context) = change(c) { it.tick(AlarmStore.now()) }

    fun resume(c: Context) {
        run(c) ?: return
        tick(c)
        if (run(c) != null) serve(c)
    }

    private fun serve(c: Context) {
        runCatching { ContextCompat.startForegroundService(c, Intent(c, AlarmService::class.java)) }
            .onFailure { Log.w("Alarms", "Service refused", it) }
    }
}
