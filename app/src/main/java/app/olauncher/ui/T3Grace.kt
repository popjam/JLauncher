package app.olauncher.ui

import android.os.Handler
import android.os.Looper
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

internal class T3Grace(private val activity: FragmentActivity, private val nav: NavController) {

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var graceEnd = 0L
    private var bubble: TextView? = null

    private val tick = object : Runnable {
        override fun run() {
            CrashLog.guard { check() }
            if (running) handler.postDelayed(this, if (graceEnd > 0L) 1_000L else 5_000L)
        }
    }

    fun start() {
        running = true
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(tick)
        hide()
    }

    fun recheck() {
        if (!running) return
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private fun host() = activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment

    private fun topLocked(): T3Lock.State? {
        val entry = nav.currentBackStackEntry ?: return null
        val args = host()?.childFragmentManager?.findFragmentByTag(entry.id)?.arguments ?: entry.arguments
        return T3Gate.lockedPage(activity, entry.destination.id, args)
    }

    private fun check() {
        val state = topLocked()
        if (state == null) {
            graceEnd = 0L
            hide()
            return
        }
        val now = System.currentTimeMillis()
        if (graceEnd == 0L) graceEnd = T3Lock.graceEnd(now)
        val left = graceEnd - now
        if (left > 0L) return show(left)
        graceEnd = 0L
        hide()
        close(state)
    }

    private fun close(state: T3Lock.State) {
        var guard = 0
        while (guard++ < 32 && nav.currentDestination?.id != R.id.mainFragment && topLocked() != null) {
            if (!nav.popBackStack()) break
        }
        T3Gate.showBlock(activity, state)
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
}
