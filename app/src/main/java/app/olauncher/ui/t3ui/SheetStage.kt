package app.olauncher.ui.t3ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowInsetsAnimationControlListener
import android.view.WindowInsetsAnimationController
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.annotation.RequiresApi
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.olauncher.data.Prefs
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.ScreenSight
import app.olauncher.t3.SheetRules
import app.olauncher.t3.SheetRules.Keys

internal class SheetStage(private val activity: Activity, private val service: () -> MyAccessibilityService?, private val revealed: () -> Unit) {

    private val window get() = activity.window
    private val decor get() = activity.window.decorView
    private val main = Handler(Looper.getMainLooper())
    private val cover = SheetCover()
    private var show: (() -> Unit)? = null
    private var after: (() -> Unit)? = null
    private var up = false
    private var run = 0

    var keys = Keys.NONE
        private set
    var waiting = false
        private set
    var closing = false
        private set

    private var covered = false
    private var pictureMinute = 0L
    var picture: Bitmap? = null
        set(value) {
            field = value
            if (value != null) pictureMinute = minute()
        }

    private fun minute() = System.currentTimeMillis() / 60_000L

    val still get() = waiting || closing || covered

    fun keysFor(typing: Boolean) = SheetRules.keys(typing, up)

    private fun flags(flags: Int) = window.setFlags(flags,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)

    private fun mode(state: Int) {
        @Suppress("DEPRECATION")
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or state)
    }

    fun hold() {
        val mine = ++run
        waiting = true
        up = service()?.keyboardUp() == true
        picture = null
        decor.alpha = 0f
        flags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        mode(WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED)
        if (ScreenSight.launcher?.invoke() != null && !Prefs(activity).showStatusBar) hideBars(true, false)
        main.postDelayed({ if (waiting && mine == run && show == null) go(false, null, {}, {}) }, LOST_MS)
    }

    fun go(typing: Boolean, box: View?, shown: () -> Unit, seen: () -> Unit) {
        if (!waiting) {
            shown()
            revealed()
            return seen()
        }
        show = shown
        after = seen
        val mine = run
        laidOut { if (waiting && mine == run) focus(typing, box) }
    }

    private fun laidOut(then: () -> Unit) {
        if (decor.isLaidOut && ViewCompat.getRootWindowInsets(decor) != null) return then()
        decor.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                decor.viewTreeObserver.removeOnPreDrawListener(this)
                main.post(then)
                return true
            }
        })
        decor.invalidate()
    }

    private fun focus(typing: Boolean, box: View?) {
        keys = SheetRules.keys(typing && box != null, up)
        sameBars()
        when (keys) {
            Keys.NONE -> {
                mode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                flags(0)
                reveal()
            }
            Keys.BENEATH -> {
                flags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
                reveal()
            }
            Keys.PASS, Keys.BRING -> {
                if (underCover(box!!)) return
                val mine = run
                val pass = keys == Keys.PASS
                mode(if (pass) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE else WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED)
                flags(0)
                box.requestFocus()
                main.postDelayed({ if (mine == run) reveal() }, KEYS_MS)
                focused {
                    if (mine != run || !waiting) return@focused
                    if (!pass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) bring(box, mine)
                    else {
                        whenKeysUp(mine)
                        ask(box)
                    }
                }
            }
        }
    }

    private fun sameBars() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val insets = decor.rootWindowInsets ?: return
        hideBars(!insets.isVisible(WindowInsets.Type.statusBars()), !insets.isVisible(WindowInsets.Type.navigationBars()))
    }

    private fun hideBars(status: Boolean, navigation: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !status && !navigation) return
        val controller = window.insetsController ?: return
        controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide((if (status) WindowInsets.Type.statusBars() else 0) or (if (navigation) WindowInsets.Type.navigationBars() else 0))
    }

    private fun focused(then: () -> Unit) {
        if (decor.hasWindowFocus()) return main.post(then).let {}
        decor.viewTreeObserver.addOnWindowFocusChangeListener(object : ViewTreeObserver.OnWindowFocusChangeListener {
            override fun onWindowFocusChanged(has: Boolean) {
                if (!has) return
                decor.viewTreeObserver.removeOnWindowFocusChangeListener(this)
                main.post(then)
            }
        })
    }

    private fun ask(box: View) {
        (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(box, 0)
    }

    private fun keysShown() = ViewCompat.getRootWindowInsets(decor)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    private fun whenKeysUp(mine: Int) {
        if (keysShown()) return reveal()
        decor.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (waiting && mine == run && !keysShown()) return true
                decor.viewTreeObserver.removeOnPreDrawListener(this)
                if (mine == run) reveal()
                return true
            }
        })
    }

    private fun reveal() {
        if (!waiting) return
        waiting = false
        val now = show
        show = null
        decor.alpha = 1f
        now?.invoke()
        if (!covered) seen()
    }

    private fun seen() {
        revealed()
        val now = after
        after = null
        now?.invoke()
    }

    private fun underCover(box: View): Boolean {
        val shot = picture ?: return false
        val service = service() ?: return false
        val mine = run
        return cover.put(service, shot, 0) {
            if (mine != run || !waiting) return@put
            covered = true
            reveal()
            mode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            flags(0)
            box.requestFocus()
            main.postDelayed({ if (mine == run) uncover() }, COVER_MS)
            focused {
                if (mine != run || !covered) return@focused
                ask(box)
                steady(mine, 0)
            }
        }
    }

    private fun steady(mine: Int, frames: Int) {
        if (mine != run || !covered) return
        if (frames >= STEADY_FRAMES) return whenOnScreen(decor) { if (mine == run) uncover() }
        decor.invalidate()
        decor.postOnAnimation { main.post { steady(mine, if (keysShown() && !decor.isLayoutRequested) frames + 1 else 0) } }
    }

    private fun uncover() {
        if (!covered) return
        covered = false
        if (keys != Keys.PASS) picture = null
        cover.lift()
        seen()
    }

    fun drop() {
        if (closing) return
        run++
        covered = false
        picture = null
        cover.lift()
    }

    private fun leaveUnderCover(finish: () -> Unit): Boolean {
        if (waiting || keys != Keys.PASS) return false
        val shot = picture?.takeIf { it.width == decor.width && it.height == decor.height } ?: return false
        val service = service() ?: return false
        val top = if (minute() == pictureMinute) 0 else ViewCompat.getRootWindowInsets(decor)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
        val put = cover.put(service, shot, top) {
            decor.alpha = 0f
            finish()
            cover.liftWhen(LEAVE_LEAST_MS, LEAVE_MOST_MS) { service.keyboardUp() }
        }
        if (put) {
            closing = true
            run++
            picture = null
        }
        return put
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun bring(box: View, mine: Int) = control(
        ready = { c ->
            if (mine == run) reveal()
            c.setInsetsAndAlpha(c.shownStateInsets, 1f, 1f)
            c.finish(true)
        },
        lost = {
            if (mine == run && waiting) {
                whenKeysUp(mine)
                ask(box)
            }
        },
    )

    @RequiresApi(Build.VERSION_CODES.R)
    private fun control(ready: (WindowInsetsAnimationController) -> Unit, lost: () -> Unit) {
        val controller = window.insetsController ?: return lost()
        controller.controlWindowInsetsAnimation(WindowInsets.Type.ime(), -1, null, CancellationSignal(), object : WindowInsetsAnimationControlListener {
            private var done = false

            override fun onReady(c: WindowInsetsAnimationController, types: Int) {
                done = true
                ready(c)
            }

            override fun onFinished(c: WindowInsetsAnimationController) {}

            override fun onCancelled(c: WindowInsetsAnimationController?) {
                if (!done) lost()
                done = true
            }
        })
    }

    fun takeKeys() {
        if (keys != Keys.BENEATH || waiting) return
        keys = Keys.PASS
        mode(WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED)
        flags(0)
    }

    fun hideKeys(layOut: () -> Unit): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || still || !keysShown()) return false
        layOut()
        control(ready = { hide(it) }, lost = { window.insetsController?.hide(WindowInsets.Type.ime()) })
        return true
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun hide(c: WindowInsetsAnimationController) {
        c.setInsetsAndAlpha(c.hiddenStateInsets, 0f, 1f)
        c.finish(false)
    }

    private fun noScrims() = listOf(android.R.id.statusBarBackground, android.R.id.navigationBarBackground).forEach { window.findViewById<View>(it)?.alpha = 0f }

    fun leave(covered: Boolean, vanish: () -> Unit, finish: () -> Unit) {
        if (closing) return
        if (covered) uncover()
        if (leaveUnderCover(finish)) return
        if (waiting || Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !SheetRules.keysGoWithPage(keysShown(), keys)) {
            decor.alpha = 0f
            return finish()
        }
        closing = true
        run++
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        var left = false
        val end = {
            if (!left) {
                left = true
                finish()
            }
        }
        main.postDelayed(end, LEAVE_MS)
        control(
            ready = {
                vanish()
                noScrims()
                hide(it)
                main.postDelayed(end, if (covered) SETTLE_MS else 0L)
            },
            lost = end,
        )
    }

    companion object {
        private const val LOST_MS = 4_000L
        private const val KEYS_MS = 700L
        private const val COVER_MS = 2_500L
        private const val STEADY_FRAMES = 1
        private const val LEAVE_LEAST_MS = 250L
        private const val LEAVE_MOST_MS = 900L
        private const val LEAVE_MS = 450L
        private const val SETTLE_MS = 160L
    }
}

private fun whenOnScreen(view: View, then: () -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return then()
    view.viewTreeObserver.registerFrameCommitCallback { view.post { view.postOnAnimation { view.postOnAnimation(then) } } }
    view.invalidate()
}

internal class SheetCover {

    private val main = Handler(Looper.getMainLooper())
    private var view: StillView? = null
    private var manager: WindowManager? = null

    fun put(service: MyAccessibilityService, picture: Bitmap, top: Int, then: () -> Unit): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        lift()
        val made = StillView(service).apply {
            set(picture)
            bars(top, 0)
        }
        val windows = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val params = WindowManager.LayoutParams(picture.width, picture.height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            fitInsetsTypes = 0
            windowAnimations = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        if (runCatching { windows.addView(made, params) }.isFailure) return false
        view = made
        manager = windows
        var ran = false
        val go = {
            if (!ran) {
                ran = true
                then()
            }
        }
        whenOnScreen(made, go)
        main.postDelayed(go, DRAWN_MS)
        return true
    }

    fun liftWhen(least: Long, most: Long, ready: () -> Boolean) {
        val mine = view ?: return
        val from = SystemClock.uptimeMillis()
        lateinit var look: () -> Unit
        look = {
            val passed = SystemClock.uptimeMillis() - from
            if (view === mine) {
                if (passed >= most || passed >= least && ready()) lift() else main.postDelayed(look, 16L)
            }
        }
        main.postDelayed(look, least)
    }

    fun lift() {
        val gone = view ?: return
        view = null
        runCatching { manager?.removeViewImmediate(gone) }
        manager = null
        gone.drop()
    }

    private companion object {
        const val DRAWN_MS = 200L
    }
}

internal class StillView(context: Context) : View(context) {

    private var picture: Bitmap? = null
    private var top0 = 0
    private var bottom0 = 0

    val there get() = picture != null

    fun set(next: Bitmap?) {
        picture = next
        invalidate()
    }

    fun bars(top: Int, bottom: Int) {
        if (top0 == top && bottom0 == bottom) return
        top0 = top
        bottom0 = bottom
        invalidate()
    }

    fun drop() {
        picture = null
        invalidate()
    }

    fun fits(width: Int, height: Int) = picture?.let { it.width == width && it.height == height } ?: true

    override fun onDraw(canvas: Canvas) {
        val now = picture ?: return
        canvas.clipRect(0, top0, width, height - bottom0)
        canvas.drawBitmap(now, 0f, 0f, null)
    }
}
