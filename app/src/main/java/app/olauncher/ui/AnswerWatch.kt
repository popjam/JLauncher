package app.olauncher.ui

import android.view.View
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Moods

class AnswerWatch(private val view: View) {

    private val context = view.context
    private val look = Runnable { ask() }
    private var on = false
    private var due = false
    private var tries = 0

    fun resume() {
        on = true
        tries = 0
        if (!T3AssistantStore.waits(context)) return stop()
        if (System.currentTimeMillis() - T3AssistantStore.statesRead(context).at > T3Moods.WAIT_RECHECK_MS) ask() else next()
    }

    fun pause() {
        on = false
        stop()
    }

    fun changed() {
        if (!on) return
        if (T3AssistantStore.waits(context)) next() else {
            tries = 0
            stop()
        }
    }

    private fun stop() {
        due = false
        view.removeCallbacks(look)
    }

    private fun ask() {
        stop()
        if (!on || !T3AssistantStore.waits(context)) return
        T3AssistantStore.refreshSoon(context)
        next()
    }

    private fun next() {
        if (due) return
        val delay = T3Moods.lookAgainIn(tries) ?: return
        tries++
        due = true
        view.postDelayed(look, delay)
    }
}
