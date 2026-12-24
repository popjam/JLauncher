package app.olauncher.ui.t3ui

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import app.olauncher.t3.AvatarArrival
import app.olauncher.t3.AvatarFrame
import app.olauncher.t3.Portrait
import app.olauncher.t3.T3Moods

class AvatarMotion(private val view: View) {

    private var portrait: Portrait? = null
    private var frames: List<AvatarFrame> = emptyList()
    private var moves = T3Moods.MOVES_OFF
    private var everyMs = 20_000L
    private var inSaver = true
    private var held = false
    private var asked = false
    private var waiting = false
    private val arrival = AvatarArrival()

    var frame = -1
        private set

    var running = false
        set(value) {
            if (field == value) return
            field = value
            when {
                value -> {
                    cancel()
                    if (frame < 0) arrival.arrive()
                    refresh()
                }
                playingArrival() -> {
                    cancel()
                    post(CARRY_ON_MS)
                }
                else -> stop()
            }
        }

    private val tick = Runnable {
        waiting = false
        if (!asked && !allowed()) {
            rest()
            schedule()
            return@Runnable
        }
        frame++
        arrival.played()
        if (frame >= frames.size) {
            frame = -1
            if (!held) asked = false
        }
        view.invalidate()
        schedule()
    }

    private val start = Runnable { view.postDelayed(tick, START_MS) }

    fun set(next: Portrait?) {
        val same = portrait != null && portrait?.drawing == next?.drawing && portrait?.sign == next?.sign
        portrait = next
        if (same || next == null && frames.isEmpty()) return
        val again = running && playingArrival()
        frames = next?.moves.orEmpty()
        stop()
        if (again) arrival.arrive()
        view.invalidate()
        refresh()
    }

    fun setMoves(mode: String, everySeconds: Int, batterySaver: Boolean) {
        inSaver = batterySaver
        val ms = everySeconds.coerceAtLeast(1) * 1000L
        if (moves == mode && everyMs == ms) return
        moves = mode
        everyMs = ms
        cancel()
        refresh()
    }

    fun arrive() {
        if (!running && playingArrival()) {
            cancel()
            post(HOME_PRESS_MS)
        }
        if (moves != T3Moods.MOVES_HOME || asked || frame >= 0 || arrival.pending && waiting) return
        arrival.arrive()
        refresh()
    }

    fun press(): Boolean {
        if (frames.isEmpty()) return false
        arrival.played()
        held = true
        asked = true
        if (frame < 0) {
            cancel()
            frame = 0
            view.invalidate()
            post(frames[0].ms)
        }
        return true
    }

    fun release() {
        held = false
        if (frame >= 0 || !asked) return
        asked = false
        cancel()
        refresh()
    }

    fun refresh() {
        if (asked) return
        arrival.check(SystemClock.uptimeMillis(), view.hasWindowFocus())
        if (!running && waiting && playingArrival()) return
        if (!allowed() && !(automatic() && touching)) {
            cancel()
            rest()
            return
        }
        if (!waiting) schedule()
    }

    fun stop() {
        cancel()
        held = false
        asked = false
        rest()
    }

    private fun rest() {
        if (frame < 0) return
        frame = -1
        view.invalidate()
    }

    private fun cancel() {
        view.removeCallbacks(start)
        view.removeCallbacks(tick)
        waiting = false
    }

    private fun post(ms: Long) {
        waiting = true
        view.postDelayed(tick, ms)
    }

    private fun playingArrival() = moves == T3Moods.MOVES_HOME && frame >= 0 && !asked

    private fun automatic() = running && frames.isNotEmpty() && moves != T3Moods.MOVES_OFF && view.isAttachedToWindow && view.hasWindowFocus()

    private fun allowed() = automatic() && !touching && T3Moods.paused(moves, portrait, batterySaver(view.context), inSaver) == null

    private fun schedule() {
        cancel()
        if (frames.isEmpty()) return
        when {
            frame >= 0 -> post(frames[frame].ms)
            asked -> post(frames.last().ms)
            moves == T3Moods.MOVES_HOME -> if (arrival.check(SystemClock.uptimeMillis(), view.hasWindowFocus())) {
                if (automatic() && touching) post(ARRIVAL_RECHECK_MS)
                else if (allowed()) {
                    waiting = true
                    view.postOnAnimation(start)
                }
            }
            automatic() && touching -> post(TOUCH_RECHECK_MS)
            allowed() -> post(if (moves == T3Moods.MOVES_ALWAYS) frames.last().ms else everyMs)
        }
    }

    companion object {
        private const val TOUCH_RECHECK_MS = 1000L
        private const val ARRIVAL_RECHECK_MS = 250L
        private const val START_MS = 300L
        private const val CARRY_ON_MS = 300L
        private const val HOME_PRESS_MS = 1500L
        var touching = false

        fun batterySaver(context: Context) = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    }
}
