package app.olauncher.ui.t3ui

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowInsetsAnimationControlListener
import android.view.WindowInsetsAnimationController
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.annotation.RequiresApi
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import app.olauncher.data.Prefs
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.ScreenSight
import app.olauncher.t3.SheetRules
import app.olauncher.t3.SheetRules.Keys
import java.util.concurrent.atomic.AtomicBoolean

internal class SheetStage(private val activity: Activity, private val service: () -> MyAccessibilityService?, private val revealed: () -> Unit) {

    private val window get() = activity.window
    private val decor get() = activity.window.decorView
    private val main = Handler(Looper.getMainLooper())
    private val cover = SheetCover()
    private var show: (() -> Unit)? = null
    private var after: (() -> Unit)? = null
    private var up = false
    @Volatile private var run = 0

    var keys = Keys.NONE
        private set
    @Volatile var waiting = false
        private set
    var closing = false
        private set

    private var covered = false
    private var box: View? = null
    @Volatile private var blank: View? = null
    private var veiled: View? = null
    private var page: (() -> Unit)? = null
    private var laid: (() -> Unit)? = null
    @Volatile private var given: Bitmap? = null
    private var ready = false
    private var gaveUp = false
    private var told = false
    private var typing = false
    private var waitedOn = false
    private var sliding = false
    private var pictureMinute = 0L
    var picture: Bitmap? = null
        set(value) {
            field = value
            if (value != null) pictureMinute = minute()
        }

    private fun minute() = System.currentTimeMillis() / 60_000L

    val still get() = waiting || closing || covered && !parted

    private var expected = 0
    private var parted = false
    private val sizes by lazy { activity.applicationContext.getSharedPreferences("sheet_keys", Context.MODE_PRIVATE) }
    private val sizeKey get() = activity.resources.displayMetrics.let { "${it.widthPixels}x${it.heightPixels}" }

    val knowsKeys get() = expected > 0

    fun keysHeight(real: Int): Int {
        if (real <= 0) return if (waiting || covered) expected else 0
        if (!closing && real != sizes.getInt(sizeKey, 0)) sizes.edit().putInt(sizeKey, real).apply()
        return real
    }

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
        box = null
        blank = null
        veiled = null
        page = null
        laid = null
        given = null
        ready = false
        gaveUp = false
        told = false
        typing = false
        expected = 0
        parted = false
        waitedOn = false
        sliding = false
        keys = Keys.NONE
        decor.alpha = 0f
        flags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        mode(WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED)
        if (ScreenSight.launcher?.invoke() != null && !Prefs(activity).showStatusBar) hideBars(true, false)
        main.postDelayed({ if (waiting && mine == run && show == null) go(false, null, {}, {}) }, LOST_MS)
    }

    fun prepare(box: View, laid: () -> Unit) {
        if (!waiting) return
        this.box = box
        this.laid = laid
        if (veiled == null) keys = SheetRules.keys(true, up)
    }

    private fun makePage() {
        val make = page ?: return
        page = null
        make()
        veiled?.visibility = View.INVISIBLE
        drawBeneath()
    }

    private fun drawBeneath() {
        if (!covered || gaveUp || !waiting || page != null || veiled == null) return
        unveil()
        decor.alpha = 1f
    }

    fun blankFirst(page: () -> Unit) {
        this.page = page
        keys = SheetRules.keys(true, up)
        expected = sizes.getInt(sizeKey, 0)
        veil()
        main.post { makePage() }
        if (keys == Keys.PASS || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val bars = activity.windowManager.currentWindowMetrics.windowInsets
        hideBars(!bars.isVisible(WindowInsets.Type.statusBars()), !bars.isVisible(WindowInsets.Type.navigationBars()))
        flags(0)
        blank?.requestFocus()
    }

    private fun veil() {
        val content = window.findViewById<ViewGroup>(android.R.id.content)
        veiled = content.getChildAt(0)?.apply { visibility = View.GONE }
        blank = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = null
            alpha = 0f
            isSaveEnabled = false
            content.addView(this, 1, 1)
        }
    }

    private fun unveil() {
        val host = veiled ?: return
        veiled = null
        host.visibility = View.VISIBLE
        box?.requestFocus()
        decor.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                decor.viewTreeObserver.removeOnPreDrawListener(this)
                if (box?.isFocused == false) box?.requestFocus()
                (blank?.parent as? ViewGroup)?.removeView(blank)
                blank = null
                return true
            }
        })
    }

    fun cover(shot: Bitmap) {
        val service = service() ?: return
        if (blank == null || given === shot || !waiting || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        given = shot
        val mine = run
        main.postAtFrontOfQueue { if (mine == run && waiting) picture = shot }
        cover.put(service, shot, 0, settled = keys == Keys.PASS) { put ->
            if (mine != run || !waiting || covered) return@put
            if (!put) {
                picture = null
                box = null
                makePage()
                if (ready) laidOut { if (waiting && mine == run) plain() }
                return@put
            }
            covered = true
            drawBeneath()
            main.postDelayed({ if (mine == run) giveUp(mine) }, COVER_MS)
            told = true
            if (keys != Keys.PASS) type(mine)
            open(mine)
        }
    }

    private val field get() = if (veiled == null) box else blank

    private fun type(mine: Int) {
        if (keys == Keys.PASS) {
            sameBars()
            flags(0)
            field?.requestFocus()
        }
        focused {
            if (mine != run || !covered || gaveUp) return@focused
            ask(field ?: return@focused, mine)
            typing = true
        }
    }

    private fun open(mine: Int) {
        if (mine != run || !covered || !told || !ready || !waiting) return
        reveal()
        whenOnScreen(decor, settled = false) {
            if (mine != run) return@whenOnScreen
            part()
            if (keys == Keys.PASS && !typing) type(mine)
        }
        steady(mine, 0)
    }

    private fun part() {
        if (!covered || parted || gaveUp || !knowsKeys) return
        parted = true
        cover.part(if (keys == Keys.PASS) decor.height - expected else decor.height)
        seen()
    }

    private fun giveUp(mine: Int) {
        if (!covered || gaveUp) return
        if ((parted || typing || !ready) && !waitedOn) {
            waitedOn = true
            main.postDelayed({ if (mine == run) giveUp(mine) }, COVER_MS)
            return
        }
        gaveUp = true
        expected = 0
        ViewCompat.requestApplyInsets(decor)
        mode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) window.insetsController?.hide(WindowInsets.Type.ime())
        told = true
        makePage()
        if (waiting) open(mine) else steady(mine, 0)
        main.postDelayed({ if (mine == run) letGo() }, LET_GO_MS)
    }

    private fun letGo() {
        if (!covered) return
        if (!waiting) return uncover()
        covered = false
        picture = null
        box = null
        if (!ready) decor.alpha = 0f
        cover.lift()
        if (ready) reveal()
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
        if (this.box != null) {
            ready = true
            if (covered) return open(mine)
            if (picture != null) return
            this.box = null
            return laidOut { if (waiting && mine == run) plain() }
        }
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
                val mine = run
                val pass = keys == Keys.PASS
                mode(if (pass) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE else WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED)
                flags(0)
                box!!.requestFocus()
                main.postDelayed({ if (mine == run) reveal() }, KEYS_MS)
                focused {
                    if (mine != run || !waiting) return@focused
                    if (!pass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) bring(box, mine)
                    else {
                        whenKeysUp(mine)
                        showKeys(box)
                    }
                }
            }
        }
    }

    private fun plain() {
        if (knowsKeys) {
            expected = 0
            ViewCompat.requestApplyInsets(decor)
        }
        cover.lift()
        picture = null
        keys = SheetRules.plain(up)
        sameBars()
        if (keys == Keys.NONE) {
            mode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            flags(0)
        } else flags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
        reveal()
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
        if (decor.hasWindowFocus()) return then()
        decor.viewTreeObserver.addOnWindowFocusChangeListener(object : ViewTreeObserver.OnWindowFocusChangeListener {
            override fun onWindowFocusChanged(has: Boolean) {
                if (!has) return
                decor.viewTreeObserver.removeOnWindowFocusChangeListener(this)
                main.post(then)
            }
        })
    }

    private fun ask(box: View, mine: Int) {
        ViewCompat.setWindowInsetsAnimationCallback(decor, object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            override fun onPrepare(animation: WindowInsetsAnimationCompat) { sliding = true }
            override fun onProgress(insets: WindowInsetsCompat, running: List<WindowInsetsAnimationCompat>) = insets
            override fun onEnd(animation: WindowInsetsAnimationCompat) { sliding = false }
        })
        showKeys(box)
        main.postDelayed({ if (mine == run && covered && !gaveUp && !keysShown()) this.box?.let { showKeys(it) } }, KEYS_MS)
    }

    private fun showKeys(box: View) {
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
        unveil()
        laid?.invoke()
        laid = null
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

    private fun steady(mine: Int, frames: Int) {
        if (mine != run || !covered) return
        if (frames >= STEADY_FRAMES) return whenOnScreen(decor) { if (mine == run) uncover() }
        decor.invalidate()
        decor.postOnAnimation { main.post { steady(mine, if (settled()) frames + 1 else 0) } }
    }

    private fun settled(): Boolean = !sliding && !decor.isLayoutRequested &&
        if (gaveUp) !keysShown() else typing && keysShown() && (keys != Keys.PASS || service()?.keyboardUp() == true)

    private fun uncover() {
        if (!covered) return
        covered = false
        if (keys != Keys.PASS) picture = null
        cover.lift()
        if (!parted) seen()
    }

    fun drop() {
        if (closing) return
        run++
        if (waiting) decor.alpha = 0f
        page = null
        covered = false
        picture = null
        cover.lift()
    }

    private fun leaveUnderCover(finish: () -> Unit): Boolean {
        if (waiting || keys != Keys.PASS) return false
        val shot = picture?.takeIf { it.width == decor.width && it.height == decor.height } ?: return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val service = service() ?: return false
        val top = if (minute() == pictureMinute) 0 else ViewCompat.getRootWindowInsets(decor)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
        cover.put(service, shot, top) {
            decor.alpha = 0f
            finish()
            cover.liftWhenBack { service.keyboardUp() }
        }
        closing = true
        run++
        picture = null
        return true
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
                showKeys(box)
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
        private const val COVER_MS = 2_000L
        private const val LET_GO_MS = 500L
        private const val STEADY_FRAMES = 1
        private const val LEAVE_MS = 450L
        private const val SETTLE_MS = 160L
    }
}

private fun whenOnScreen(view: View, settled: Boolean = true, then: () -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return then()
    view.viewTreeObserver.registerFrameCommitCallback { view.post { if (settled) view.postOnAnimation { view.postOnAnimation(then) } else then() } }
    view.invalidate()
}

internal class SheetCover {

    private val main = Handler(Looper.getMainLooper())
    private var view: StillView? = null
    private var manager: WindowManager? = null
    @Volatile private var turn = 0

    @RequiresApi(Build.VERSION_CODES.R)
    @Synchronized
    fun put(service: MyAccessibilityService, picture: Bitmap, top: Int, settled: Boolean = true, then: (put: Boolean) -> Unit) {
        val mine = ++turn
        val ran = AtomicBoolean()
        fun tell(put: Boolean) {
            if (ran.compareAndSet(false, true)) main.postAtFrontOfQueue { then(put) }
        }
        own.post {
            remove()
            if (mine != turn) return@post
            val made = StillView(service).apply {
                set(picture)
                bars(top, 0)
            }
            val windows = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            if (runCatching { windows.addView(made, params(picture)) }.isFailure) return@post tell(false)
            view = made
            manager = windows
            whenOnScreen(made, settled) { tell(true) }
            own.postDelayed({ tell(true) }, DRAWN_MS)
            own.postDelayed({ if (view === made) remove() }, MOST_MS)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun params(picture: Bitmap) = WindowManager.LayoutParams(picture.width, picture.height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.START
        fitInsetsTypes = 0
        windowAnimations = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }

    fun liftWhenBack(up: () -> Boolean) {
        val mine = turn
        val back = SheetRules.Back(SystemClock.uptimeMillis(), if (ValueAnimator.areAnimatorsEnabled()) SLID_MS else UP_MS)
        lateinit var look: () -> Unit
        look = {
            if (mine == turn) {
                if (back.lifts(SystemClock.uptimeMillis(), up())) lift() else main.postDelayed(look, 16L)
            }
        }
        look()
    }

    fun part(top: Int) {
        own.post { view?.bars(top, 0) }
    }

    @Synchronized
    fun lift() {
        turn++
        own.post { remove() }
    }

    private fun remove() {
        val gone = view ?: return
        view = null
        runCatching { manager?.removeViewImmediate(gone) }
        manager = null
        gone.drop()
    }

    private companion object {
        const val DRAWN_MS = 200L
        const val MOST_MS = 7_000L
        const val UP_MS = 120L
        const val SLID_MS = 420L
        val own by lazy { Handler(HandlerThread("sheet-cover", Process.THREAD_PRIORITY_DISPLAY).apply { start() }.looper) }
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
