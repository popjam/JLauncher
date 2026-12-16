package app.olauncher.ui

import android.app.Activity
import android.content.Context
import android.util.Log
import android.view.Choreographer
import android.view.WindowManager
import app.olauncher.tama.TamaBuzzer
import app.olauncher.tama.TamaCore
import app.olauncher.tama.TamaEdits
import app.olauncher.tama.TamaNative
import app.olauncher.tama.TamaOptions
import app.olauncher.tama.TamaScreenView
import app.olauncher.tama.TamaSession

/**
 * The live game on a page (Play, and its tools pages with their small screen): while [start]ed, a
 * Choreographer loop steps the core each frame, saves when it asks, follows its sound and keeps the screen
 * awake while a minigame or the Pond runs; [screen] redraws only when the frame changes. Only one page runs
 * it at a time: each starts it on resume and stops it on pause.
 */
internal class TamaRunner(private val context: () -> Context?, private val activity: () -> Activity?) {

    var screen: TamaScreenView? = null

    /** Called after every frame's step (a page's readout following the pet) */
    var onFrame: (() -> Unit)? = null

    private val bits by lazy { ByteArray(TamaNative.frameBytes()) }
    private var running = false
    private var lastFrame = 0L
    private var keepingAwake = false

    private val loop = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            val seconds = if (lastFrame == 0L) 0.0 else (frameTimeNanos - lastFrame) / 1e9
            lastFrame = frameTimeNanos
            frame(seconds.coerceAtLeast(0.0))
            if (running) Choreographer.getInstance().postFrameCallback(this)
        }
    }

    val isRunning get() = running

    init {
        TamaBuzzer.prepare()
    }

    fun start() {
        if (running || TamaSession.blocked != null) return
        // One loop steps the pet: two would run it at double speed, and the second's screen would miss frames
        // (a render hands out each new frame once). A page starting before the last one paused takes over.
        active?.takeIf { it !== this }?.let {
            Log.w(TAG, "a second runner started while one was running; stopping the first")
            it.stop()
        }
        active = this
        // The Editor's edits show on the pet (once per process; nothing to read when there are none)
        // The editor's edits are the main pet's: the experimental process never applies them
        if (TamaCore.isMain) context()?.let { TamaEdits.apply(it) }
        running = true
        lastFrame = 0L
        TamaBuzzer.pageStarted()
        Choreographer.getInstance().postFrameCallback(loop)
    }

    /** Stops the loop and the sound and lets go of every button; the screen may sleep again */
    fun stop() {
        if (active === this) active = null
        running = false
        Choreographer.getInstance().removeFrameCallback(loop)
        TamaNative.inputClear()
        TamaBuzzer.pageStopped()
        // frame() turns it back on when a minigame is still showing
        keepAwake(false)
    }

    /** The page stopped (the shared sound player is kept for the next page) */
    fun release() {
        stop()
    }

    /** One frame of real time: the game moves on, sound follows it, the screen redraws if it changed */
    private fun frame(seconds: Double) {
        val context = context() ?: return
        val flags = TamaNative.step(seconds, true)
        if (flags and TamaNative.STEP_SAVE != 0) TamaSession.save(context)
        TamaSession.tick(context, seconds)
        TamaBuzzer.update(true)
        keepAwake(flags and TamaNative.STEP_KEEP_AWAKE != 0)
        elapsed += seconds
        renderNow()
        onFrame?.invoke()
    }

    /** The buttons down now (bit n: button n); a sound a press starts plays at once */
    fun buttons(down: Int) {
        val context = context() ?: return
        if (!running) return
        val flags = TamaNative.buttons(down)
        TamaBuzzer.update(true)
        if (flags and TamaNative.STEP_SAVE != 0) TamaSession.save(context)
        renderNow()
    }

    fun renderNow() {
        val context = context() ?: return
        if (TamaSession.blocked != null) return
        if (TamaNative.render(TamaOptions.detailed(context), elapsed, bits)) screen?.show(bits)
    }

    /** Draws the current frame even when it hasn't changed (a new screen view to fill) */
    fun redraw() {
        TamaNative.invalidateFrame()
        renderNow()
    }

    /** The screen stays on only while a minigame or the Pond runs */
    private fun keepAwake(on: Boolean) {
        if (on == keepingAwake) return
        keepingAwake = on
        val window = activity()?.window ?: return
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private companion object {
        /** Seconds of UI time shown (the detailed icons' flicker), carried from page to page */
        var elapsed = 0.0

        /** The runner stepping the pet now */
        var active: TamaRunner? = null
        const val TAG = "TamaRunner"
    }
}
