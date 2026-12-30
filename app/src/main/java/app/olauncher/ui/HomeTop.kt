package app.olauncher.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.graphics.RectF
import android.text.format.DateFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import app.olauncher.R
import app.olauncher.alarm.AlarmStore
import app.olauncher.data.Constants
import app.olauncher.data.Prefs
import app.olauncher.helper.HomeColors
import app.olauncher.helper.HomeLayout
import app.olauncher.helper.HomeLook
import app.olauncher.helper.HomeLook.Part
import app.olauncher.helper.HomeLook.Zone
import app.olauncher.helper.HomeLooks
import app.olauncher.helper.Sky
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.scene.SceneRules
import app.olauncher.t3.AssistantFace
import app.olauncher.t3.AvatarMixStore
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Moods
import app.olauncher.t3.T3Sync
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HomeTop(private val main: FrameLayout, private val appsLayout: LinearLayout, private val apps: List<HomeAppView>, private val dots: View,
              private val notices: List<View>, private val floating: View, private val host: Host, private val sceneHost: HomeScene.Host) {

    class Shown(val icon: String, val color: Int, val text: String, val more: String?, val label: String, val alpha: Float = 1f)

    interface Host {
        fun battery(): Int
        fun widget(part: Part): Shown?
        fun sky(): Sky?
        fun glass(): Boolean
        fun touch(view: HomePartView): View.OnTouchListener
    }

    private val context = main.context
    private val prefs = Prefs(context)
    private val header = HomeHeader(context, ::page, ::placed)
    private var resumed = false
    private var scene: HomeScene? = null
    private var made: HomeScene? = null
    private var room = 0 to 0
    private val changed: () -> Unit = { refresh() }
    private val turn = Runnable { refresh() }
    private val watch = AvatarWatch(context) { refresh() }
    private val answer = AnswerWatch(header)
    private var rowHeight = 0
    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private var paper = HomeLooks.page(context)

    private val ticks = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = refresh()
    }

    private val sized = View.OnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
        if (room != (r - l) to (b - t)) {
            room = (r - l) to (b - t)
            if (prefs.homeScene) header.post { if (header.isAttachedToWindow) refresh() }
        }
    }

    init {
        main.addView(header, main.indexOfChild(appsLayout), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        main.addOnLayoutChangeListener(sized)
        header.onAdded = { it.setOnTouchListener(host.touch(it)) }
        ViewCompat.setOnApplyWindowInsetsListener(header) { _, insets ->
            header.requestLayout()
            if (scene != null) header.post { if (header.isAttachedToWindow) refresh() }
            insets
        }
    }

    val sceneShown get() = scene != null

    fun sceneLock(): Rect? = scene?.let { s -> s.lockRect()?.apply { offset(s.view.left, s.view.top) } }

    fun press() = scene?.press() ?: (header.view(Part.FACE)?.press() == true)

    fun release() {
        scene?.release()
        header.view(Part.FACE)?.release()
    }

    fun box(part: Part): Rect? = scene?.let { s -> if (part == Part.FACE) s.faceRect()?.apply { offset(s.view.left, s.view.top) } else null }
        ?: header.box(part)?.apply { offset(header.left, header.top) }

    fun boxes(widgets: Boolean): List<Rect> = scene?.let { s -> if (widgets) emptyList() else s.keep().onEach { it.offset(s.view.left, s.view.top) } }
        ?: Part.entries.filter { it != Part.FACE && it != Part.NAME && (it != Part.CLOCK && it != Part.DATE && it != Part.BATTERY) == widgets }.mapNotNull { box(it) }

    fun remove() {
        pause()
        dropScene()
        made?.listen(false)
        main.removeOnLayoutChangeListener(sized)
        main.removeView(header)
    }

    fun resume() {
        if (resumed) return
        resumed = true
        header.running = true
        scene?.running = true
        runCatching {
            ContextCompat.registerReceiver(context, ticks, IntentFilter(Intent.ACTION_TIME_TICK).apply {
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        AlarmStore.listen(changed)
        T3AssistantStore.addListener(changed)
        T3Sync.addListener(changed)
        AvatarMixStore.addListener(changed)
        refresh()
        if (faceShown() || nameShown()) HomeDrawing.refreshIfStale(context)
        if (faceShown()) answer.resume()
    }

    fun arrive() {
        scene?.arrived()
        header.view(Part.FACE)?.arrive()
    }

    fun pause() {
        if (!resumed) return
        resumed = false
        answer.pause()
        header.running = false
        scene?.running = false
        watch.on(false)
        runCatching { context.unregisterReceiver(ticks) }
        header.removeCallbacks(turn)
        AlarmStore.unlisten(changed)
        T3AssistantStore.removeListener(changed)
        T3Sync.removeListener(changed)
        AvatarMixStore.removeListener(changed)
    }

    private fun faceShown() = prefs.assistantDrawing && HomeDrawing.available(context)

    private fun nameShown() = HomeLooks.showsName(context) && HomeDrawing.available(context)

    var held = false

    fun refresh() {
        if (held) return
        paper = HomeLooks.page(context)
        val look = HomeLooks.look(context)
        val seen = showScene(look)
        val pieces = if (seen) emptyMap() else pieces(look)
        header.show(pieces)
        header.view(Part.FACE)?.refreshMotion()
        watch.on(resumed && (seen || (pieces[Part.FACE] as? HomePiece.Face)?.portrait != null))
        if (faceShown()) answer.changed() else answer.pause()
        header.removeCallbacks(turn)
        val now = System.currentTimeMillis()
        if (resumed && faceShown()) listOfNotNull(T3AssistantStore.nextFaceAt(context, now), T3AssistantStore.nextStateAt(context, now), AvatarMixStore.endsAt(context)).minOrNull()?.let { header.postDelayed(turn, it - now + 500) }
    }

    fun relayout() = header.requestLayout()

    private fun showScene(look: HomeLook.Look): Boolean {
        val screen = context.resources.displayMetrics
        val wide = main.width.takeIf { it > 0 } ?: screen.widthPixels
        val high = main.height.takeIf { it > 0 } ?: screen.heightPixels
        val cell = if (prefs.homeScene && faceShown() && look.layout == HomeLook.Layout.FACE_RIGHT) SceneRules.cell(wide, high) else null
        val next = if (cell == null) null else (made ?: HomeScene(context, sceneHost).also { it.onStored = { refresh() }; it.listen(true); made = it }).takeIf { it.ready() }
        if (cell == null || next == null) {
            dropScene()
            return false
        }
        if (scene == null) {
            scene = next
            main.addView(next.view, main.indexOfChild(header), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val before = next.view.high
        next.view.place(cell, wide, inset())
        if (before != next.view.high) header.requestLayout()
        next.running = resumed
        next.refresh()
        return true
    }

    private fun dropScene() {
        val old = scene ?: return
        scene = null
        old.running = false
        main.removeView(old.view)
        header.requestLayout()
    }

    private fun inset(): Int {
        val insets = ViewCompat.getRootWindowInsets(main)
        val status = if (prefs.showStatusBar) insets?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0 else 0
        return maxOf(status, insets?.displayCutout?.safeInsetTop ?: 0)
    }

    private fun pieces(look: HomeLook.Look): Map<Part, HomePiece> {
        val clock = Constants.DateTime.isTimeVisible(prefs.dateTimeVisibility)
        val date = Constants.DateTime.isDateVisible(prefs.dateTimeVisibility)
        val battery = host.battery()
        val widgets = HashMap<Part, Shown>()
        val order = look.order.filter { part ->
            when (part) {
                Part.CLOCK -> clock
                Part.DATE -> date
                Part.BATTERY -> battery > 0 && look.battery == HomeLook.BATTERY_OWN
                Part.FACE -> faceShown()
                Part.NAME -> nameShown()
                else -> host.widget(part)?.also { widgets[part] = it } != null
            }
        }
        val middle = look.layout == HomeLook.Layout.FACE_MIDDLE
        val now = Date()
        fun color(part: Part, auto: Int) = HomeColors.drawn(look.part(part).color, paper, auto)
        val out = LinkedHashMap<Part, HomePiece>()
        order.forEach { part ->
            val own = look.part(part)
            val zone = own.zone
            val size = own.size / 100f
            out[part] = when (part) {
                Part.CLOCK -> {
                    val time = SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", Locale.getDefault()).format(now)
                    HomePiece.Words(zone, size, time, time, if (!zone.top) 24f else if (middle) 33.3f else 48f, color(part, ink), thin = true)
                }
                Part.DATE -> {
                    var text = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(now)
                    if (battery > 0 && look.battery == HomeLook.BATTERY_DATE) text = context.getString(R.string.day_battery, text, battery)
                    text = text.replace(".,", ",")
                    val next = AlarmPages.homeLine(context)?.second
                    HomePiece.Words(zone, size, listOfNotNull(text, next?.let { context.getString(R.string.alarm_next, it) }).joinToString(", "), text, if (!zone.top) 12f else if (middle) 11.3f else 12.7f, color(part, ink), under = next)
                }
                Part.BATTERY -> "$battery%".let {
                    HomePiece.Words(zone, size, context.getString(R.string.battery) + " " + it, it, if (!zone.top) 12f else if (middle) 11.3f else 12.7f, color(part, ink))
                }
                Part.FACE -> {
                    val unread = T3AssistantStore.unread(context)
                    val name = T3AssistantStore.name(context)
                    val chat = T3AssistantStore.chat(context)
                    HomePiece.Face(zone, size, if (unread > 0) context.getString(R.string.drawing_unread, name, unread) else name,
                        if (!zone.top) 42.7f else if (middle) 114.7f else 93.3f, ColorUtils.blendARGB(paper, ink, 0.12f), color(part, ink),
                        T3AssistantStore.face(context) ?: AssistantFace.DEFAULT, unread, prefs.assistantDrawingBadge, T3AssistantStore.look(context),
                        AvatarNow.onHome(context), chat?.avatarMoves ?: T3Moods.MOVES_OFF, chat?.avatarEverySeconds ?: 20, chat?.avatarBatterySaver ?: true, host.sky(), host.glass())
                }
                Part.NAME -> {
                    val near = order.filter { look.part(it).zone == zone }
                    val across = zone.top && Part.FACE in near && kotlin.math.abs(near.indexOf(Part.FACE) - near.indexOf(part)) == 1
                    val name = T3AssistantStore.name(context)
                    val tint = color(part, NAME_AMBER)
                    HomePiece.Name(zone, size, name, name, 14.7f, if (across) ink else color(part, ink), if (across) ColorUtils.blendARGB(paper, tint, 0.31f) else null, paper)
                }
                else -> {
                    val w = widgets.getValue(part)
                    HomePiece.Widget(zone, size, w.label, w.icon, color(part, HomeLooks.fitted(w.color, paper)), w.text, w.more.takeIf { HomeLooks.details(context) },
                        if (zone.top) 18.7f else 16f, if (zone.top) 11.3f else 12f, ink, w.alpha)
                }
            }
        }
        return out
    }

    private fun page(width: Int, height: Int, unit: Float): HomeLayout.Page {
        val dp = context.resources.displayMetrics.density
        val insets = ViewCompat.getRootWindowInsets(main)
        val top = scene?.let { it.view.high - HomeLayout.TOP * dp + SCENE_GAP * dp } ?: inset().toFloat()
        val nav = insets?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        val dotsMargin = dotsMargin(nav, dp)
        var bottom = if (prefs.homePages > 1) dotsMargin + 5 * dp + 9 * dp else maxOf(18 * dp, nav + 4 * dp)
        notices.filter { it.isVisible }.forEach {
            val params = it.layoutParams as ViewGroup.MarginLayoutParams
            it.measure(View.MeasureSpec.makeMeasureSpec(width - params.leftMargin - params.rightMargin, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST))
            bottom = maxOf(bottom, minOf(params.bottomMargin + it.measuredHeight + 8 * dp, height * 0.35f))
        }
        val title = Style.TEXT_TITLE * dp * context.resources.configuration.fontScale * HomeLooks.look(context).apps.textSize / 100f * 1.33f
        val rowMost = maxOf(StatListFragment.ROW_ICON_DP * dp, title) + 2 * StatListFragment.ROW_PAD_DP * dp
        return HomeLayout.Page(width.toFloat(), height.toFloat(), top, bottom, StatListFragment.ROW_SIDE_DP * dp, dp, unit,
            prefs.homeAppsNum.coerceIn(0, 8), rowMost)
    }

    private fun dotsMargin(nav: Int, dp: Float) = maxOf(14 * dp, nav + 4 * dp)

    private fun placed(plan: HomeLayout.Plan) {
        val dp = context.resources.displayMetrics.density
        val nav = ViewCompat.getRootWindowInsets(main)?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        val margin = dotsMargin(nav, dp).toInt()
        (dots.layoutParams as FrameLayout.LayoutParams).let { if (it.bottomMargin != margin) { it.bottomMargin = margin; dots.layoutParams = it } }
        float((header.measuredHeight - plan.rowsBottom).toInt().coerceAtLeast(margin))
        val top = plan.rowsTop.toInt()
        val bottom = (header.measuredHeight - plan.rowsBottom).toInt().coerceAtLeast(0)
        if (appsLayout.paddingTop != top || appsLayout.paddingBottom != bottom || appsLayout.paddingLeft != 0) appsLayout.setPadding(0, top, 0, bottom)
        val high = plan.rowHeight.toInt()
        rowHeight = high
        apps.forEach { app ->
            val params = app.layoutParams as LinearLayout.LayoutParams
            if (params.height != high || params.width != LinearLayout.LayoutParams.MATCH_PARENT) {
                params.height = high
                params.width = LinearLayout.LayoutParams.MATCH_PARENT
                app.layoutParams = params
            }
        }
    }

    private fun float(bottom: Int) {
        val params = floating.layoutParams as FrameLayout.LayoutParams
        val gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        val side = StatListFragment.ROW_SIDE_DP.dpToPx()
        if (params.bottomMargin == bottom && params.gravity == gravity && params.leftMargin == side && params.rightMargin == side) return
        params.gravity = gravity
        params.setMargins(side, 0, side, bottom)
        params.marginStart = side
        params.marginEnd = side
        floating.layoutParams = params
    }

    fun startDrag(view: HomePartView, x: Float, y: Float, onHide: () -> Unit): DragSession? {
        val plan = header.plan ?: return null
        val at = IntArray(2).also { header.getLocationOnScreen(it) }
        val dp = context.resources.displayMetrics.density
        val side = StatListFragment.ROW_SIDE_DP * dp
        val wide = header.width - 2 * side
        val tops = listOf(Zone.LEFT, Zone.MIDDLE, Zone.RIGHT).mapNotNull { plan.zones[it] }
        val top = tops.minOfOrNull { it.top } ?: (18.7f * dp)
        val high = maxOf((tops.maxOfOrNull { it.bottom } ?: 0f) - top, 64 * dp)
        val gap = 8 * dp
        val third = (wide - 2 * gap) / 3
        fun slot(zone: Zone, l: Float, t: Float, w: Float, h: Float) = DragSession.Slot(zone, RectF(at[0] + l, at[1] + t, at[0] + l + w, at[1] + t + h))
        val line = plan.zones[Zone.LINE]
        val below = plan.zones[Zone.BELOW]
        val stripHigh = 30 * dp
        val lineTop = line?.let { it.top + it.height / 2 - stripHigh / 2 } ?: (top + high + 6 * dp)
        val belowTop = below?.let { it.top + it.height / 2 - stripHigh / 2 } ?: (plan.rowsBottom - stripHigh)
        val slots = listOf(
            slot(Zone.LEFT, side, top, third, minOf(high, lineTop - top - 4 * dp)),
            slot(Zone.MIDDLE, side + third + gap, top, third, minOf(high, lineTop - top - 4 * dp)),
            slot(Zone.RIGHT, side + 2 * (third + gap), top, third, minOf(high, lineTop - top - 4 * dp)),
            slot(Zone.LINE, side, lineTop, wide, stripHigh),
            slot(Zone.BELOW, side, belowTop, wide, stripHigh))
        return DragSession(view, x, y, zones = listOf(DragSession.Zone(HomeFragment.HIDE, context.getString(R.string.hide), Gravity.CENTER)),
            slots = slots, byEdge = true) { key ->
            when (key) {
                HomeFragment.HIDE -> onHide()
                is Zone -> {
                    val look = HomeLooks.look(context)
                    val from = look.part(view.part).zone
                    val pair = setOf(Part.FACE, Part.NAME)
                    val along = if (view.part in pair && from.top && key.top && header.shows(Part.FACE) && header.shows(Part.NAME) &&
                        look.part(Part.FACE).zone == look.part(Part.NAME).zone) pair else setOf(view.part)
                    HomeLooks.save(context, along.fold(look) { now, part -> HomeLook.set(now, HomeLook.key(part, HomeLook.PLACE), key.id) ?: now })
                }
            }
            refresh()
        }
    }

    companion object {
        val NAME_AMBER = 0xFFFFB300.toInt()
        private const val SCENE_GAP = 4f

        fun onIcon(view: HomePartView, event: MotionEvent): Boolean {
            (view.piece as? HomePiece.Words)?.let { return it.under != null && event.y > view.height * 0.45f }
            val stacked = view.piece?.zone?.top != false
            return if (stacked) event.y < view.height * 0.6f else event.x < view.width * 0.4f
        }
    }
}
