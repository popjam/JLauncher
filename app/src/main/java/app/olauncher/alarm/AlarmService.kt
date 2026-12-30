package app.olauncher.alarm

import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import app.olauncher.alarm.AlarmRun.Phase
import app.olauncher.helper.MyAccessibilityService

class AlarmService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var sound: AlarmSound
    private var wake: PowerManager.WakeLock? = null
    private var shown: Phase? = null
    private var loud = false
    private var called = false
    private var moves: AlarmMoves? = null
    private var movesFor: Any? = null
    private var filterBefore: Int? = null
    private var warned = false
    private var awaySince = 0L

    private val changed: () -> Unit = { apply() }
    private val beat = Runnable { apply() }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (AlarmRunner.run(c)?.phase in LOUD && !AlarmPhone.inCall(c)) front()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        sound = AlarmSound(this)
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jlauncher:alarm").apply { setReferenceCounted(false) }
        AlarmStore.listen(changed)
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val run = AlarmRunner.run(this)
        shown = null
        post(run)
        apply()
        return START_STICKY
    }

    private fun post(run: AlarmRun?) {
        loud = noisy(run)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0
        val notice = AlarmNotices.ongoing(this, run, loud)
        runCatching { ServiceCompat.startForeground(this, AlarmNotices.ID, notice, type) }.onFailure {
            Log.w("Alarms", "Foreground refused", it)
            getSystemService(NotificationManager::class.java).notify(AlarmNotices.ID, notice)
        }
    }

    private fun noisy(run: AlarmRun?) = run?.phase in LOUD && !AlarmActivity.inFront

    private fun front() {
        val intent = AlarmActivity.intent(this)
        val service = MyAccessibilityService.service
        runCatching { (service ?: this).startActivity(intent) }.onFailure { Log.w("Alarms", "Screen refused", it) }
    }

    private fun apply() {
        main.removeCallbacks(beat)
        AlarmRunner.tick(this)
        val run = AlarmRunner.run(this)
        if (run == null) return end()
        wake?.acquire(maxOf(run.until - AlarmStore.now(), 0L) + 60_000L)
        if (shown != run.phase) {
            if (shown != null) post(run)
            entered(run)
            shown = run.phase
        } else if (noisy(run) != loud && (loud || getSystemService(PowerManager::class.java).isInteractive)) post(run)
        listen(run)
        if (run.rings) ring(run) else quiet()
        if (run.phase == Phase.WATCHING) warn(run)
        val settling = held(run)
        main.postDelayed(beat, if (settling > 0) settling else if (run.rings || run.phase == Phase.ASKING || run.phase == Phase.WATCHING) BEAT_MS else (run.nextAt() - AlarmStore.now()).coerceIn(BEAT_MS, SLOW_MS))
    }

    private fun held(run: AlarmRun): Long {
        if (!AlarmHold.due(this, run)) {
            awaySince = 0L
            return 0L
        }
        val now = SystemClock.elapsedRealtime()
        if (awaySince == 0L) awaySince = now
        val left = SETTLE_MS - (now - awaySince)
        if (left > 0) return left
        awaySince = now
        front()
        return 0L
    }

    private fun entered(run: AlarmRun) {
        warned = false
        when (run.phase) {
            Phase.RINGING -> {
                called = false
                if (!AlarmPhone.inCall(this)) front()
            }
            Phase.ASKING -> if (!AlarmPhone.inCall(this)) {
                sound.ask()
                front()
            }
            else -> Unit
        }
    }

    private fun ring(run: AlarmRun) {
        if (AlarmPhone.inCall(this)) {
            if (!called) sound.apply { stop(); buzzOnce() }
            called = true
            return
        }
        if (called) {
            called = false
            front()
        }
        hear()
        sound.play(run.alarm, AlarmStore.number(this, AlarmStore.LOUDER_SECONDS) * 1000L)
    }

    private fun hear() {
        val manager = getSystemService(NotificationManager::class.java)
        val filter = manager.currentInterruptionFilter
        if (filter != NotificationManager.INTERRUPTION_FILTER_NONE || !manager.isNotificationPolicyAccessGranted) return
        if (filterBefore == null) filterBefore = filter
        runCatching { manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS) }
    }

    private fun quiet() {
        sound.stop()
        filterBefore?.let { runCatching { getSystemService(NotificationManager::class.java).setInterruptionFilter(it) } }
        filterBefore = null
    }

    private fun warn(run: AlarmRun) {
        val close = run.stillLeft(AlarmStore.now()) <= WARN_MS
        if (close && !warned && !AlarmPhone.inCall(this)) {
            sound.ask()
            front()
        }
        warned = close
    }

    private fun listen(run: AlarmRun) {
        val kind = when {
            run.rings && run.up && run.task == AlarmTask.STEPS -> AlarmMoves.Kind.STEPS
            run.rings && run.up && run.task == AlarmTask.SHAKE -> AlarmMoves.Kind.SHAKES
            run.phase == Phase.WALKING -> AlarmMoves.Kind.STEPS
            run.phase == Phase.WATCHING -> AlarmMoves.Kind.STILL
            else -> null
        }
        val key = kind?.let { listOf(it, run.phase, run.done) }
        if (key == movesFor) return
        moves?.stop()
        moves = null
        movesFor = key
        if (kind == null) return
        val from = run.progress
        val made = AlarmMoves(this, kind) { n -> counted(kind, from + n) }
        moves = made
        if (made.start()) return
        when (kind) {
            AlarmMoves.Kind.STILL -> AlarmRunner.change(this) { it.copy(phase = Phase.OVER) }
            else -> if (run.rings) AlarmRunner.change(this) { it.replaced(run.task!!, AlarmTask.SUMS) } else AlarmRunner.change(this) { it.copy(phase = Phase.OVER) }
        }
    }

    private fun counted(kind: AlarmMoves.Kind, n: Int) {
        val now = AlarmStore.now()
        AlarmRunner.change(this) { run ->
            when {
                kind == AlarmMoves.Kind.STILL -> run.moved(now)
                run.phase == Phase.WALKING -> run.walked(n, now)
                run.rings -> if (n >= AlarmGoal.of(run)) run.taskDone(now) else run.progressed(n)
                else -> run
            }
        }
    }

    private fun end() {
        quiet()
        moves?.stop()
        moves = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        AlarmStore.unlisten(changed)
        runCatching { unregisterReceiver(screen) }
        moves?.stop()
        quiet()
        runCatching { wake?.release() }
        super.onDestroy()
    }

    private companion object {
        val LOUD = setOf(Phase.RINGING, Phase.ASKING)
        const val BEAT_MS = 1_000L
        const val SLOW_MS = 60_000L
        const val SETTLE_MS = 1_500L
        const val WARN_MS = 20_000L
    }
}

object AlarmGoal {
    fun of(run: AlarmRun): Int = when (run.task) {
        AlarmTask.STEPS -> if (run.fallback) AlarmTasks.FALLBACK_STEPS else run.alarm.steps
        AlarmTask.SHAKE -> run.alarm.shakes
        AlarmTask.SUMS -> run.alarm.sums
        else -> 1
    }
}
