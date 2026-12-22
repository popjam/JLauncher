package app.olauncher.ui

import app.olauncher.t3.T3PhoneSettings
import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.helper.BreakBubble
import app.olauncher.helper.CrashLog
import app.olauncher.helper.dpToPx
import app.olauncher.t3.T3Lock

internal class T3Grace(
    private val activity: Activity,
    private val watched: () -> Boolean,
    private val topLocked: () -> T3Lock.State?,
    private val close: (T3Lock.State) -> Unit,
) {

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var counting = false
    private var bubble: TextView? = null

    private val tick = object : Runnable {
        override fun run() {
            var watching = false
            CrashLog.guard { watching = check() }
            if (running && watching) handler.postDelayed(this, if (counting) 1_000L else 5_000L)
        }
    }

    fun start() {
        running = true
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    fun stop() {
        running = false
        counting = false
        handler.removeCallbacks(tick)
        hide()
    }

    fun recheck() {
        if (!running) return
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private fun check(): Boolean {
        if (!watched()) {
            counting = false
            hide()
            return false
        }
        val lock = T3Lock.current(activity)
        val window = lock?.let { T3Lock.grace(T3Lock.graceWindow, it, System.currentTimeMillis(), SystemClock.elapsedRealtime(), T3PhoneSettings.graceMs(activity)) }
        T3Lock.graceWindow = window
        val state = if (lock == null) null else topLocked()
        if (state == null || window == null) {
            counting = false
            hide()
            return true
        }
        val left = T3Lock.graceLeft(window, SystemClock.elapsedRealtime())
        if (left > 0L) {
            counting = true
            show(left)
            return true
        }
        counting = false
        hide()
        close(state)
        return true
    }

    private fun show(left: Long) {
        val view = bubble ?: BreakBubble.look(activity, Prefs(activity).lockdownBreakBubbleSize).also { b ->
            val decor = activity.window.decorView as? ViewGroup ?: return
            b.elevation = 24.dpToPx().toFloat()
            decor.addView(b, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                topMargin = 48.dpToPx()
                marginEnd = 12.dpToPx()
            })
            bubble = b
        }
        view.text = LockdownGate.clockText(left)
    }

    private fun hide() {
        val view = bubble ?: return
        bubble = null
        (view.parent as? ViewGroup)?.removeView(view)
    }

    companion object {
        fun forNav(activity: FragmentActivity, nav: NavController): T3Grace {
            fun top(): Pair<Int, android.os.Bundle?>? {
                val entry = nav.currentBackStackEntry ?: return null
                val host = activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
                val args = host?.childFragmentManager?.findFragmentByTag(entry.id)?.arguments ?: entry.arguments
                return entry.destination.id to args
            }
            fun topLocked(): T3Lock.State? = top()?.let { (destination, args) -> T3Gate.lockedPage(activity, destination, args) }
            fun watched(): Boolean = nav.currentDestination?.id.let { it != null && it != R.id.mainFragment }
            return T3Grace(activity, ::watched, ::topLocked) { state ->
                var guard = 0
                while (guard++ < 32 && nav.currentDestination?.id != R.id.mainFragment && topLocked() != null) {
                    if (!nav.popBackStack()) break
                }
                T3Gate.showBlock(activity, state)
            }
        }
    }
}
