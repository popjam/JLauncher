package app.olauncher.helper

import android.os.SystemClock
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import app.olauncher.QuickSheetActivity
import app.olauncher.data.Prefs
import app.olauncher.t3.AvatarBubble
import app.olauncher.t3.BubbleLayout
import app.olauncher.t3.BubbleLine
import app.olauncher.t3.BubbleShape
import app.olauncher.t3.BubbleSize
import app.olauncher.t3.BubbleTalk
import app.olauncher.t3.Cell
import app.olauncher.t3.ReplyBubbleRules
import app.olauncher.t3.ReplyBubbleStore
import app.olauncher.t3.AssistantFace
import app.olauncher.t3.T3AssistantNotify
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Block
import app.olauncher.t3.T3Lock
import app.olauncher.t3.T3Moods
import app.olauncher.ui.AssistantPageFragment
import app.olauncher.ui.AvatarNow
import app.olauncher.ui.HomeBubble
import app.olauncher.ui.RowGate
import app.olauncher.ui.T3Gate
import app.olauncher.ui.t3ui.AssistantFaceDraw
import app.olauncher.ui.t3ui.ReplyDragLayer
import app.olauncher.t3.ReplyDragRules
import app.olauncher.ui.t3ui.ReplyFaceView
import app.olauncher.ui.t3ui.ReplyOverlay
import app.olauncher.ui.t3ui.ReplyWordsView
import kotlin.concurrent.thread
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@SuppressLint("StaticFieldLeak")
object ReplyBubble {

    const val EXTRA_BUBBLE = "app.olauncher.quick.BUBBLE"
    private const val FACE_DP = 56
    private const val ZONE_DP = 60
    private const val PICTURE_MS = 80L
    private const val HOME_SETTLE_MS = 300L
    private const val RETIRE_MS = 100L
    private const val DRAW_MS = 150L
    private const val LEAVE_MS = 3_000L
    private const val READY_MS = 400L

    class Arrived(val id: String, val body: String, val short: String?, val shortPending: Boolean, val kind: String?,
                  val replyTo: List<String>, val face: String?, val quiet: Boolean)

    private class Message(val id: String, val body: String, var short: String?, var pending: Boolean, val face: String?) {
        var whole = false
        var home = false
    }

    private val main = Handler(Looper.getMainLooper())
    private var service: AccessibilityService? = null
    private var message: Message? = null
    private var waiting = false
    @Volatile private var faceView: ReplyFaceView? = null
    private var faceParams: WindowManager.LayoutParams? = null
    @Volatile private var wordsView: ReplyWordsView? = null
    @Volatile private var removedAt = 0L
    private var layer: ReplyDragLayer? = null
    private var touched: View? = null
    private var layerParams: WindowManager.LayoutParams? = null
    private val undrawn = mutableSetOf<View>()
    private val retiring = mutableListOf<ReplyWordsView>()
    private var opening = false
    @Volatile private var leaving = false
    private var dragging = false
    private var picture = false
    private var sideWindows = 0
    private var watched = false
    private var listening = false

    private fun windows(context: Context) = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    fun attach(service: AccessibilityService) {
        this.service = service
        watch(service.application)
        if (!listening) {
            listening = true
            T3AssistantStore.addListener(changed)
        }
        refresh()
    }

    fun detach() {
        removeViews()
        service = null
    }

    private fun watch(app: Application) {
        if (watched) return
        watched = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (activity !is QuickSheetActivity) return
                sideWindows++
                refresh()
            }

            override fun onActivityStopped(activity: Activity) {
                if (activity !is QuickSheetActivity) return
                sideWindows = (sideWindows - 1).coerceAtLeast(0)
                refresh()
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    fun assistantLocked(context: Context): Boolean =
        T3Lock.assistantLocked(T3Lock.current(context)) || T3Block.on(context) || T3Gate.cardsOnly(context) || RowGate.assistantLocked(context)

    private fun screenUsable(context: Context) = context.getSystemService(PowerManager::class.java).isInteractive &&
        !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun chatShown() = sideWindows > 0 || AssistantPageFragment.front != null

    private fun covered() = (service as? MyAccessibilityService)?.coversScreen == true

    private fun appWindows(): List<AccessibilityWindowInfo> = runCatching { service?.windows }.getOrNull().orEmpty()

    private fun keyboardTop(windows: List<AccessibilityWindowInfo>): Int? = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        ?.let { w -> Rect().also { w.getBoundsInScreen(it) }.top }?.takeIf { it > 0 }

    private fun fullscreen(windows: List<AccessibilityWindowInfo>): Boolean = windows.isNotEmpty() && windows.none { w ->
        w.type == AccessibilityWindowInfo.TYPE_SYSTEM && Rect().also { w.getBoundsInScreen(it) }.let { it.top == 0 && it.height() < (service?.resources?.displayMetrics?.heightPixels ?: 0) / 4 }
    }

    fun arrived(context: Context, arrived: Arrived) = main.post {
        CrashLog.guard { take(context.applicationContext, arrived) }
    }

    private fun take(app: Context, a: Arrived) {
        if (leaving) landed()
        val mode = ReplyBubbleStore.mode(app)
        val home = HomeBubble.current
        val windows = appWindows()
        val locked = assistantLocked(app)
        val scene = ReplyBubbleRules.Scene(
            on = mode != ReplyBubbleRules.Mode.OFF,
            counts = ReplyBubbleRules.counts(mode, a.kind, a.replyTo, ReplyBubbleStore.sent(app)),
            appNews = a.id.startsWith(ReplyBubbleRules.APP_NEWS),
            locked = locked,
            screen = screenUsable(app),
            service = service != null,
            chatShown = chatShown(),
            blockScreen = covered(),
            call = app.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL,
            bedtime = Bedtime.on(),
            quiet = a.quiet,
            fullscreen = fullscreen(windows),
            sideways = app.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
            keyboard = keyboardTop(windows) != null,
            home = home != null,
            homeOn = ReplyBubbleStore.home(app),
            homeAvatar = home?.canSay() == true,
        )
        val next = Message(a.id, a.body, a.short, a.shortPending && a.short == null, a.face)
        val arrival = ReplyBubbleRules.arrival(scene)
        if (arrival == ReplyBubbleRules.Arrival.NONE) {
            val pinned = ReplyBubbleStore.pinned(app) && scene.on && scene.counts && !scene.appNews && !locked && !scene.chatShown
            if (pinned) {
                forget()
                message = next
                refresh()
            }
            return
        }
        forget()
        message = next
        next.home = arrival == ReplyBubbleRules.Arrival.HOME
        if (arrival == ReplyBubbleRules.Arrival.FACE) return refresh()
        if (next.pending) {
            waiting = true
            refresh()
            main.postDelayed(waited, ReplyBubbleRules.SHORT_WAIT_MS)
        } else speak()
    }

    private val waited = Runnable { CrashLog.guard { if (waiting) speak() } }

    private fun speak() {
        val m = message ?: return
        waiting = false
        main.removeCallbacks(waited)
        val context = service ?: HomeBubble.current?.context ?: return
        if (!screenUsable(context) || assistantLocked(context) || chatShown() || covered()) return refresh()
        if (m.home) sayAtHome(m) else openWords(m)
    }

    private fun sayAtHome(m: Message) {
        val home = HomeBubble.current ?: return
        val words = ReplyBubbleRules.words(m.body, m.short) { home.fits(it) } ?: return
        m.whole = words.whole && !m.pending
        home.say(words.text, ReplyBubbleRules.shrinkMs(ReplyBubbleStore.shrink(home.context))) { tapped ->
            if (message !== m) return@say
            if (tapped) read(home.context.applicationContext, m)
            forget()
            refresh()
        }
        refresh()
    }

    fun short(context: Context, id: String, short: String) = main.post {
        CrashLog.guard {
            val m = message?.takeIf { it.id == id && it.short == null } ?: return@guard
            m.short = short
            m.pending = false
            if (waiting) speak()
            else if (m.home) HomeBubble.current?.takeIf { it.saying }?.let { sayAtHome(m) }
            else if (wordsView != null) openWords(m)
        }
    }

    fun resolved(context: Context, id: String?) = main.post {
        CrashLog.guard {
            if (leaving || !ReplyBubbleRules.goneFor(message?.id, id)) return@guard
            gone()
        }
    }

    private fun gone() {
        if (message?.home == true) HomeBubble.current?.unsay()
        forget()
        refresh()
    }

    private val changed: () -> Unit = {
        CrashLog.guard {
            val m = message
            val context = service
            val read = m != null && context != null &&
                (T3AssistantStore.wasRead(context, m.id) || T3AssistantStore.chat(context)?.chat?.firstOrNull { it.id == m.id }?.read == true)
            if (read && !leaving) gone() else refresh()
        }
    }

    private fun forget() {
        waiting = false
        main.removeCallbacks(waited)
        closeWords()
        message = null
    }

    fun cameHome() = main.postDelayed({
        CrashLog.guard {
            val m = message
            val home = HomeBubble.current
            if (m != null && home != null && !m.home) {
                if (wordsView != null && ReplyBubbleStore.home(home.context) && home.canSay()) {
                    closeWords()
                    m.home = true
                    sayAtHome(m)
                } else if (!ReplyBubbleStore.pinned(home.context)) forget()
            }
            refresh()
        }
    }, HOME_SETTLE_MS)

    fun leftHome() = main.post {
        CrashLog.guard {
            if (message?.home == true && !waiting) forget()
            else message?.home = false
            refresh()
        }
    }

    fun screenOff() {
        CrashLog.guard {
            if (message?.home == true) HomeBubble.current?.unsay()
            if (waiting) {
                waiting = false
                main.removeCallbacks(waited)
            }
            closeWords()
            removeViews()
        }
    }

    fun refresh() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { refresh() }
            return
        }
        CrashLog.guard { show() }
    }

    private fun show() {
        val context = service ?: return
        if (dragging) {
            if (!ReplyDragRules.ends(ReplyBubbleStore.mode(context) != ReplyBubbleRules.Mode.OFF, assistantLocked(context), covered(), screenUsable(context))) return
            endDrag()
        }
        val pinned = ReplyBubbleStore.pinned(context)
        if (message == null && !pinned) return removeViews()
        if (ReplyBubbleStore.mode(context) == ReplyBubbleRules.Mode.OFF) {
            forget()
            return removeViews()
        }
        val locked = assistantLocked(context)
        val blocked = covered()
        if (leaving) {
            if (!locked && !blocked) return
            leaving = false
        }
        if (locked || blocked && !pinned) {
            if (message?.home == true) HomeBubble.current?.unsay()
            forget()
        }
        val home = HomeBubble.current
        val shows = ReplyBubbleRules.faceShows(ReplyBubbleRules.Faces(
            pinned = pinned,
            message = message != null && message?.home != true,
            locked = locked,
            screen = screenUsable(context),
            chatShown = chatShown(),
            blockScreen = blocked,
            picture = picture,
            homeAvatar = home?.faceThere() == true,
        ))
        if (!shows) {
            closeWords()
            return removeViews()
        }
        showFace(context, pinned, locked)
    }

    private fun screen(context: Context): ReplyBubbleRules.Screen {
        val manager = windows(context)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            val metrics = manager.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            return ReplyBubbleRules.Screen(metrics.bounds.width(), metrics.bounds.height(), insets.top, insets.bottom)
        }
        val shown = context.resources.displayMetrics
        val bar = (24 * shown.density).roundToInt()
        return ReplyBubbleRules.Screen(shown.widthPixels, shown.heightPixels, bar, 2 * bar)
    }

    private fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).roundToInt()

    private fun params(width: Int, height: Int, x: Int, y: Int, touch: Boolean) = WindowManager.LayoutParams(
        width, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            if (touch) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        this.x = x
        this.y = y
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) fitInsetsTypes = 0
    }

    private fun showFace(context: AccessibilityService, pinned: Boolean, locked: Boolean) {
        val size = dp(context, FACE_DP)
        val screen = screen(context)
        val spot = ReplyBubbleStore.spot(context)
        val x = ReplyBubbleRules.faceX(screen, spot, size, dp(context, 8))
        val y = ReplyBubbleRules.faceY(screen, spot, size, keyboardTop(appWindows()))
        val unread = message != null && wordsView == null && !opening
        val view = faceView
        if (view == null) {
            val made = ReplyFaceView(context)
            face(context, made)
            made.unread = unread
            made.locked = pinned
            made.faded = locked
            made.contentDescription = T3AssistantStore.name(context)
            made.setOnTouchListener(Touch())
            made.setOnClickListener { tapped() }
            beatBack(made, size, size)
            val lp = params(size, size, x, y, true)
            if (runCatching { windows(context).addView(made, lp) }.isFailure) return
            faceView = made
            faceParams = lp
            whenDrawn(made)
            return getReady()
        }
        getReady()
        val lp = faceParams ?: return
        if (undrawn.isEmpty() && !opening && (view.unread != unread || view.locked != pinned || view.faded != locked)) {
            view.unread = unread
            view.locked = pinned
            view.faded = locked
            view.invalidate()
        }
        if (lp.x != x || lp.y != y) {
            lp.x = x
            lp.y = y
            runCatching { windows(context).updateViewLayout(view, lp) }
        }
    }

    private fun beatBack(view: View, width: Int, height: Int) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) view.systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
    }

    private fun face(context: Context, view: ReplyFaceView) {
        view.drawing = AvatarNow.avatar(context)?.drawing(T3Moods.NORMAL)
        if (view.drawing != null) return
        val face = AssistantFace.parseText(message?.face) ?: T3AssistantStore.face(context) ?: AssistantFace.DEFAULT
        view.fallback = AssistantFaceDraw.bitmap(face, dp(context, FACE_DP), null, 0f)
    }

    private fun bubble(context: Context): AvatarBubble = AvatarNow.avatar(context)?.bubble
        ?: AvatarBubble.plain(AssistantFace.orDefault(T3AssistantStore.face(context)).colors)

    private class Fit(val cell: Int, val layout: BubbleLayout)

    private fun measure(context: Context, bubble: AvatarBubble, text: String, screen: ReplyBubbleRules.Screen, cell: Int): Fit {
        val most = screen.width / cell - 8
        return Fit(cell, BubbleLayout.of(bubble, BubbleLine("", "", "", text), most))
    }

    private fun openWords(m: Message) {
        if (dragging) return
        main.removeCallbacks(shrink)
        opening = true
        val old = wordsView
        var put = false
        CrashLog.guard { put = putWords(m) }
        opening = false
        if (put && old != null) retiring += old
        if (!put && old != null && wordsView === old) closeWords()
        if (undrawn.isEmpty()) settle()
    }

    private fun whenDrawn(view: ReplyOverlay) {
        undrawn += view
        val drawn = Runnable { CrashLog.guard { if (undrawn.remove(view) && undrawn.isEmpty()) settle() } }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) view.viewTreeObserver.registerFrameCommitCallback { main.post(drawn) }
        main.postDelayed(drawn, DRAW_MS)
    }

    private fun settle() {
        if (!dragging) {
            faceView?.blank = false
            wordsView?.blank = false
        }
        retiring.forEach(::retire)
        retiring.clear()
        refresh()
    }

    private fun retire(view: ReplyWordsView) {
        if (view === touched) endDrag()
        view.blank = true
        view.setOnTouchListener(null)
        view.isClickable = false
        main.postDelayed({ remove(view) }, RETIRE_MS)
    }

    private fun remove(view: View) {
        undrawn.remove(view)
        service?.let { runCatching { windows(it).removeViewImmediate(view) } }
    }

    private fun putWords(m: Message): Boolean {
        val context = service ?: return false
        refresh()
        if (faceView == null) return false
        val screen = screen(context)
        val bubble = bubble(context)
        val usual = BubbleSize.cell(min(screen.width, screen.height), Prefs(context).bubbleSize)
        val least = (usual - 1).coerceAtLeast(2).coerceAtMost(usual)
        val tallest = screen.height / ReplyBubbleRules.TALLEST
        fun fits(text: String, cell: Int) = measure(context, bubble, text, screen, cell).layout.height * cell <= tallest
        val whole = ReplyBubbleRules.clean(m.short ?: m.body)
        val cell = (usual downTo least).firstOrNull { fits(whole, it) } ?: least
        val words = ReplyBubbleRules.words(m.body, m.short) { fits(it, cell) } ?: return false
        m.whole = words.whole && !m.pending
        val fit = measure(context, bubble, words.text, screen, cell)
        val layout = fit.layout
        val lp = faceParams ?: return false
        val size = dp(context, FACE_DP)
        val below = ReplyBubbleRules.below(screen, lp.y, size)
        val tail = 6
        val gap = dp(context, 4)
        val across = screen.width / cell
        val centre = (lp.x + size / 2) / cell
        val left = (centre - layout.width / 2).coerceIn(2, (across - layout.width - 2).coerceAtLeast(2))
        val base = (centre - left).coerceIn(8, (layout.width - 8).coerceAtLeast(8))
        val top = if (below) (lp.y + size + gap) / cell + tail else (lp.y - gap) / cell - tail - layout.height
        val side = if (below) BubbleShape.Side.TOP else BubbleShape.Side.BOTTOM
        val tip = Cell((centre - left).coerceIn(2, layout.width - 3), if (below) -tail else layout.height - 1 + tail)
        val shell = BubbleShape.draw(layout.bubble, layout.width, layout.height, BubbleShape.Tail(side, tip, base))
        val cells = shell.cells
        layout.words(cells, -shell.left, -shell.top, BubbleTalk(BubbleLine("", "", "", words.text), false))
        val bitmap = Bitmap.createBitmap(cells.width, cells.height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(cells.pixels, 0, cells.width, 0, 0, cells.width, cells.height)
        val view = ReplyWordsView(context, bitmap, cell, words.text)
        view.setOnTouchListener(Touch())
        view.setOnClickListener { tapped() }
        beatBack(view, cells.width * cell, cells.height * cell)
        val at = params(cells.width * cell, cells.height * cell, (left + shell.left) * cell, (top + shell.top) * cell, true)
        if (runCatching { windows(context).addView(view, at) }.isFailure) return false
        wordsView = view
        whenDrawn(view)
        view.announceForAccessibility(words.text)
        ReplyBubbleRules.shrinkMs(ReplyBubbleStore.shrink(context))?.let { main.postDelayed(shrink, it) }
        return true
    }

    private val shrink = Runnable {
        CrashLog.guard {
            closeWords()
            refresh()
        }
    }

    private fun closeWords() {
        main.removeCallbacks(shrink)
        val view = wordsView ?: return
        wordsView = null
        undrawn.remove(view)
        retire(view)
        if (undrawn.isEmpty() && !dragging) faceView?.blank = false
        removedAt = SystemClock.uptimeMillis()
    }

    private fun removeViews() {
        leaving = false
        main.removeCallbacks(shrink)
        val context = service ?: return
        removeLayer()
        (retiring + listOfNotNull(wordsView)).forEach(::remove)
        if (wordsView != null) removedAt = SystemClock.uptimeMillis()
        retiring.clear()
        wordsView = null
        undrawn.clear()
        faceView?.let {
            runCatching { windows(context).removeViewImmediate(it) }
            removedAt = SystemClock.uptimeMillis()
        }
        faceView = null
        faceParams = null
    }

    private fun read(app: Context, m: Message) {
        if (!ReplyBubbleRules.marksRead(m.whole, m.id, T3AssistantStore.chat(app)?.chat.orEmpty())) return
        T3AssistantNotify.cancel(app)
        thread(name = "t3-bubble-read") { T3AssistantStore.markRead(app, m.id) }
    }

    private fun dismiss() {
        val context = service ?: return
        val m = message
        if (wordsView == null && ReplyBubbleStore.pinned(context)) return
        if (m != null && wordsView != null) read(context.applicationContext, m)
        forget()
        refresh()
    }

    private fun tapped() {
        val context = service ?: return
        if (leaving) return
        leaving = true
        waiting = false
        main.removeCallbacks(waited)
        main.removeCallbacks(shrink)
        open(context)
        main.postDelayed(late, LEAVE_MS)
    }

    private val late = Runnable { landed() }

    fun landed() {
        main.removeCallbacks(late)
        if (!leaving) return
        CrashLog.guard {
            leaving = false
            forget()
            faceView?.blank = true
            main.postDelayed({ refresh() }, RETIRE_MS)
        }
    }

    fun boxes(): List<Rect> = if (!leaving) emptyList() else listOfNotNull(faceView, wordsView).filterNot { it.blank }.map { v ->
        val at = IntArray(2).also { v.getLocationOnScreen(it) }
        Rect(at[0], at[1], at[0] + v.width, at[1] + v.height)
    }

    fun open(context: Context) {
        CrashLog.guard {
            context.startActivity(QuickSheetActivity.fromBubble(context, ReplyBubbleStore.opens(context).wire == "glass"))
        }
    }

    private val ready = Runnable { CrashLog.guard { prepare() } }

    private fun getReady() {
        main.removeCallbacks(ready)
        if (layer == null) main.postDelayed(ready, READY_MS)
    }

    private fun prepare() {
        val context = service ?: return
        if (layer != null || faceView == null || picture) return
        val screen = screen(context)
        val made = ReplyDragLayer(context, screen, dp(context, FACE_DP), dp(context, ZONE_DP), ReplyFaceView(context), ::turned)
        val lp = params(screen.width, screen.height, 0, 0, false).apply { alpha = 0f }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        if (runCatching { windows(context).addView(made, lp) }.isFailure) return
        layer = made
        layerParams = lp
        faceView?.let(made::wear)
        afterFrame(made) {
            made.drawn = true
            rest(made)
        }
    }

    private fun wake() {
        prepare()
        val over = layer ?: return
        if (over.drawn) faceView?.let(over::wear)
        over.empty()
        see(over, 1f)
    }

    private fun rest(over: ReplyDragLayer) {
        if (layer !== over || touched != null || dragging) return
        over.empty()
        see(over, 0f)
    }

    private fun see(over: ReplyDragLayer, alpha: Float) {
        val lp = layerParams ?: return
        if (lp.alpha == alpha) return
        lp.alpha = alpha
        service?.let { runCatching { windows(it).updateViewLayout(over, lp) } }
    }

    private fun turned() {
        endDrag()
        removeLayer()
        refresh()
    }

    private fun startDrag(): Boolean {
        val over = layer ?: return false
        dragging = true
        main.removeCallbacks(shrink)
        over.pickUp()
        if (over.drawn) lift(over) else afterFrame(over) { lift(over) }
        return true
    }

    private fun lift(over: ReplyDragLayer) {
        if (!dragging || layer !== over) return
        faceView?.blank = true
        wordsView?.blank = true
    }

    private fun afterFrame(view: View, then: () -> Unit) {
        var done = false
        val once = Runnable {
            if (done) return@Runnable
            done = true
            CrashLog.guard(then)
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) view.viewTreeObserver.registerFrameCommitCallback { main.post(once) }
        view.invalidate()
        main.postDelayed(once, DRAW_MS)
    }

    private fun drop(context: AccessibilityService, zone: ReplyBubbleRules.Zone?, flicked: Boolean) {
        val over = layer
        if (!dragging || over == null) return endDrag()
        dragging = false
        touched = null
        when (zone) {
            ReplyBubbleRules.Zone.DISMISS -> {
                ReplyBubbleStore.setPinned(context, false)
                if (flicked) dismiss() else forget()
            }
            ReplyBubbleRules.Zone.LOCK -> ReplyBubbleStore.setPinned(context, true)
            null -> if (flicked) dismiss() else ReplyBubbleStore.setSpot(context, ReplyBubbleRules.dropped(screen(context), dp(context, FACE_DP), over.atX, over.atY))
        }
        closeWords()
        refresh()
        land(over)
    }

    private fun land(over: ReplyDragLayer) {
        if (layer !== over) return
        val face = faceView
        val lp = faceParams
        if (face == null || lp == null) return rest(over)
        over.dropZones()
        over.place(lp.x, lp.y)
        face.blank = false
        afterFrame(face) { rest(over) }
    }

    private fun removeLayer() {
        main.removeCallbacks(ready)
        dragging = false
        touched = null
        layer?.let(::remove)
        layer = null
        layerParams = null
    }

    private fun endDrag() {
        val was = dragging
        dragging = false
        touched = null
        if (was) {
            faceView?.blank = false
            wordsView?.blank = false
        }
        layer?.let(::rest)
    }

    private class Touch : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var gapX = 0f
        private var gapY = 0f
        private var catchUp = false
        private var travel = 0f
        private var size = 0
        private var slop = 0
        private var picked = false
        private var speed: VelocityTracker? = null
        private var held: Runnable? = null

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            CrashLog.guard { handle(v, event) }
            return true
        }

        private fun pick(v: View): Boolean {
            if (picked || touched !== v || !startDrag()) return false
            held?.let { main.removeCallbacks(it) }
            picked = true
            return true
        }

        private fun follow(x: Float, y: Float) {
            travel = max(travel, hypot(x - downX, y - downY))
            val left = if (catchUp) ReplyDragRules.gapLeft(travel, size) else 1f
            layer?.moveTo((x - size / 2f + gapX * left).roundToInt(), (y - size / 2f + gapY * left).roundToInt())
        }

        private fun handle(v: View, event: MotionEvent) {
            val context = service ?: return
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    endDrag()
                    touched = v
                    picked = false
                    travel = 0f
                    downX = event.rawX
                    downY = event.rawY
                    size = dp(context, FACE_DP)
                    slop = ViewConfiguration.get(context).scaledTouchSlop
                    catchUp = v !== faceView
                    gapX = (faceParams?.x ?: 0) + size / 2f - downX
                    gapY = (faceParams?.y ?: 0) + size / 2f - downY
                    speed?.recycle()
                    speed = VelocityTracker.obtain().apply { addMovement(event) }
                    held = Runnable {
                        CrashLog.guard {
                            if (pick(v)) {
                                follow(downX, downY)
                                layer?.buzz()
                            }
                        }
                    }.also { main.postDelayed(it, ViewConfiguration.getLongPressTimeout().toLong()) }
                    wake()
                }
                MotionEvent.ACTION_MOVE -> {
                    speed?.addMovement(event)
                    if (!picked && ReplyDragRules.starts(event.rawX - downX, event.rawY - downY, slop)) pick(v)
                    if (picked && touched === v) follow(event.rawX, event.rawY)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    held?.let { main.removeCallbacks(it) }
                    val up = event.actionMasked == MotionEvent.ACTION_UP
                    val mine = touched === v
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    speed?.addMovement(event)
                    speed?.computeCurrentVelocity(1_000)
                    val speedX = speed?.xVelocity ?: 0f
                    speed?.recycle()
                    speed = null
                    when {
                        !mine -> Unit
                        picked -> drop(context, if (up) layer?.zone else null, up && ReplyDragRules.flicked(dx, dy, event.eventTime - event.downTime, speedX, size))
                        else -> {
                            endDrag()
                            if (up && !ReplyDragRules.starts(dx, dy, slop)) v.performClick()
                        }
                    }
                }
            }
        }
    }

    fun stepAside() = removeViews()

    fun aroundPicture(take: (done: () -> Unit) -> Unit) {
        if (faceView == null && wordsView == null) {
            val left = removedAt + PICTURE_MS - SystemClock.uptimeMillis()
            if (left <= 0) take {} else main.postDelayed({ take {} }, left)
            return
        }
        main.post {
            picture = true
            faceView?.visibility = View.INVISIBLE
            wordsView?.visibility = View.INVISIBLE
            if ((layerParams?.alpha ?: 0f) > 0f) layer?.visibility = View.INVISIBLE
            main.postDelayed({
                take {
                    picture = false
                    faceView?.visibility = View.VISIBLE
                    wordsView?.visibility = View.VISIBLE
                    layer?.visibility = View.VISIBLE
                    refresh()
                }
            }, PICTURE_MS)
        }
    }
}
