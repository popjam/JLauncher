package app.olauncher.ui.t3ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.drawToBitmap
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.t3.HoldOrder
import app.olauncher.ui.QuickIcons
import app.olauncher.ui.StatIcons
import app.olauncher.ui.Style
import app.olauncher.ui.T3Icons
import app.olauncher.ui.T3PageIcons
import kotlin.math.abs
import kotlin.math.hypot

class HoldAction(
    val label: () -> String,
    val icon: String,
    val color: Int = T3Colors.AMBER,
    val keepOpen: Boolean = false,
    val on: () -> Boolean = { false },
    val key: String? = null,
    val run: () -> Unit,
) {
    constructor(label: String, icon: String, color: Int = T3Colors.AMBER, keepOpen: Boolean = false, on: Boolean = false, key: String? = null, run: () -> Unit) :
        this({ label }, icon, color, keepOpen, { on }, key, run)

    val id: String get() = key ?: ("i" + icon.hashCode().toUInt().toString(36))
}

object T3Colors {
    const val AMBER = 0xFFF59E0B.toInt()
    const val RED = 0xFFE53935.toInt()
    const val ON_AMBER = 0xFF111111.toInt()
    const val CIRCLE = 0xFF262626.toInt()
}

class HoldMenu private constructor(private val anchor: View, actions: List<HoldAction>, private val names: Boolean, private val onClosed: () -> Unit) {

    private val context: Context = anchor.context
    private var overlay: FrameLayout? = null
    private var pinned: View? = null
    private var back: OnBackPressedCallback? = null
    private var scroll: ScrollView? = null
    private var grid: Grid? = null
    private var arrowCopy: View? = null
    private var placedAt = Int.MIN_VALUE
    private val follow = android.view.ViewTreeObserver.OnGlobalLayoutListener { place() }
    private val detach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {}
        override fun onViewDetachedFromWindow(v: View) = dismiss()
    }
    private val defaults: List<HoldAction> = actions
    private val ids: List<String> = actions.map { it.id }.let { raw ->
        val seen = HashMap<String, Int>()
        raw.map { k -> val n = seen.merge(k, 1, Int::plus)!!; if (n == 1) k else "$k#$n" }
    }

    val isShowing get() = overlay != null || pinned != null

    companion object {
        private const val POP_MS = 200L
        private const val POP_STAGGER_MS = 35L
        private const val CIRCLE_DP = 52
        private const val COLUMNS = 3
        private const val COL_MAX_DP = 100
        private const val ROW_GAP = 12
        private const val CLOSE_GAP = 8
        private const val DIM = 0xC4000000.toInt()
        private const val PICK_SCALE = 1.2f
        private const val PREFS = "t3holdmenu"
        private const val ORDER = "order"

        private val open = ArrayList<HoldMenu>()
        private val EASE = DecelerateInterpolator()

        private fun View.anim() = animate().setStartDelay(0).setInterpolator(EASE)

        private val COLORS: Map<String, Int> by lazy {
            mapOf(
                StatIcons.LAPTOP to 0xFF94A3B8.toInt(),
                T3PageIcons.AGENT to 0xFFF472B6.toInt(),
                T3PageIcons.SIZE to 0xFFA3E635.toInt(),
                T3PageIcons.SKILL to 0xFFF87171.toInt(),
                T3PageIcons.PAPERCLIP to 0xFF60A5FA.toInt(),
                T3PageIcons.CAMERA to 0xFF34D399.toInt(),
                T3PageIcons.IMAGE to 0xFFC084FC.toInt(),
                T3PageIcons.SCREENSHOT to 0xFF22D3EE.toInt(),
                T3PageIcons.COPY to 0xFFCBD5E1.toInt(),
                QuickIcons.SCREEN to 0xFFFB923C.toInt(),
                QuickIcons.PLUS to 0xFFFFFFFF.toInt(),
                T3Icons.QUESTION to 0xFFFACC15.toInt(),
            )
        }

        fun colorOf(a: HoldAction): Int = if (a.color != T3Colors.AMBER) a.color else colorOf(a.icon)

        fun colorOf(icon: String): Int = COLORS[icon] ?: T3Colors.AMBER

        fun pin(host: FrameLayout, actions: List<HoldAction>, names: Boolean, onClosed: () -> Unit = {}): HoldMenu? {
            if (actions.isEmpty()) return null
            open.firstOrNull { it.anchor === host }?.let { return it }
            val menu = HoldMenu(host, actions, names, onClosed)
            open += menu
            menu.pinTo(host)
            return menu
        }

        fun show(anchor: View, actions: List<HoldAction>, names: Boolean = true, onClosed: () -> Unit = {}): HoldMenu? {
            if (actions.isEmpty() || !anchor.isAttachedToWindow) return null
            open.firstOrNull { it.anchor === anchor }?.let { return it }
            val menu = HoldMenu(anchor, actions, names, onClosed)
            open += menu
            menu.attach()
            return menu
        }

        fun dismissAll() = open.toList().forEach { it.dismiss() }

        fun resetOrder(context: Context) {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(ORDER).apply()
        }

        private fun savedOrder(context: Context): List<String> =
            HoldOrder.parse(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ORDER, null))

        private fun saveOrder(context: Context, ranked: List<String>) {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(ORDER, HoldOrder.write(ranked)).apply()
        }

        private fun activity(c: Context): Activity? {
            var x: Context? = c
            while (x is ContextWrapper) {
                if (x is Activity) return x
                x = x.baseContext
            }
            return null
        }
    }

    private fun columnWidth(room: Int) = if (names) (room / COLUMNS).coerceAtMost(COL_MAX_DP.dpToPx()) else (CIRCLE_DP + CLOSE_GAP).dpToPx()

    private fun gridOf(colW: Int): Grid {
        val arranged = HoldOrder.arrange(ids, savedOrder(context))
        val byId = ids.zip(defaults).toMap()
        return Grid(context, colW, ViewConfiguration.get(context).scaledTouchSlop).apply {
            cells = arranged.map { id -> Cell(context, byId.getValue(id), id) }
        }
    }

    private fun pinTo(host: FrameLayout) {
        val g = gridOf(columnWidth(context.resources.displayMetrics.widthPixels - host.paddingStart - host.paddingEnd))
        grid = g
        pinned = g
        g.draw()
        host.addView(g, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END))
        host.addOnAttachStateChangeListener(detach)
        g.pop()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attach() {
        if (!anchor.isAttachedToWindow) return dismiss()
        val act = activity(context) ?: return dismiss()
        val root = act.findViewById<FrameLayout>(android.R.id.content) ?: return dismiss()
        val layer = FrameLayout(context).apply {
            setBackgroundColor(DIM)
            isClickable = true
            isFocusable = true
            alpha = 0f
            animate().alpha(1f).setDuration(POP_MS).start()
        }
        layer.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) dismiss()
            true
        }
        overlay = layer

        val rootAt = IntArray(2).also { root.getLocationInWindow(it) }
        val at = IntArray(2).also { anchor.getLocationInWindow(it) }
        val ax = at[0] - rootAt[0]
        val ay = at[1] - rootAt[1]
        val top = (ViewCompat.getRootWindowInsets(root)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0) + 8.dpToPx()
        val gap = ROW_GAP.dpToPx()
        val room = (ay - gap - top).coerceAtLeast(0)
        val anchorEdge = (root.width - (ax + anchor.width)).coerceAtLeast(0)
        val colW = columnWidth(root.width - anchorEdge - 8.dpToPx())
        val rightEdge = if (names) anchorEdge else (anchorEdge - (colW - anchor.width) / 2).coerceAtLeast(0)
        val g = gridOf(colW)
        grid = g
        g.draw()
        val sv = GridScroll(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = false
            clipToPadding = false
            addView(g, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        g.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val height = g.measuredHeight.coerceAtMost(room)
        layer.addView(sv, FrameLayout.LayoutParams(g.measuredWidth, height).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = (ay - gap - height).coerceAtLeast(top)
            marginEnd = rightEdge
        })
        scroll = sv
        placedAt = ay
        sv.post { sv.fullScroll(View.FOCUS_DOWN) }

        runCatching { anchor.drawToBitmap() }.getOrNull()?.let { bitmap ->
            layer.addView(ImageView(context).also { arrowCopy = it }.apply {
                setImageBitmap(bitmap)
                isClickable = true
                setOnClickListener { dismiss() }
                contentDescription = anchor.contentDescription
            }, FrameLayout.LayoutParams(anchor.width, anchor.height).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = ax
                topMargin = ay
            })
        }

        root.addView(layer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        anchor.addOnAttachStateChangeListener(detach)
        root.viewTreeObserver.addOnGlobalLayoutListener(follow)
        (act as? ComponentActivity)?.let { ca ->
            back = object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = dismiss()
            }.also { ca.onBackPressedDispatcher.addCallback(it) }
        }
        g.pop()
    }

    private fun place() {
        val layer = overlay ?: return
        val root = layer.parent as? View ?: return
        if (!anchor.isAttachedToWindow) return
        val rootAt = IntArray(2).also { root.getLocationInWindow(it) }
        val at = IntArray(2).also { anchor.getLocationInWindow(it) }
        val ay = at[1] - rootAt[1]
        if (ay == placedAt) return
        placedAt = ay
        val gap = ROW_GAP.dpToPx()
        val top = (ViewCompat.getRootWindowInsets(root)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0) + 8.dpToPx()
        val room = (ay - gap - top).coerceAtLeast(0)
        scroll?.let { s ->
            val content = grid?.measuredHeight ?: s.height
            val height = content.coerceAtMost(room)
            (s.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.height = height
                lp.topMargin = (ay - gap - height).coerceAtLeast(top)
                s.layoutParams = lp
            }
            s.post { s.fullScroll(View.FOCUS_DOWN) }
        }
        arrowCopy?.let { c ->
            (c.layoutParams as? FrameLayout.LayoutParams)?.let { lp -> lp.topMargin = ay; c.layoutParams = lp }
        }
    }

    private fun tap(a: HoldAction) {
        anchor.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        if (a.keepOpen || pinned != null) {
            a.run()
            grid?.draw()
        } else {
            dismiss()
            a.run()
        }
    }

    fun refresh() { grid?.draw() }

    private var picking: Cell? = null
    private var pickX = 0f
    private var pickY = 0f
    private val creep = object : Runnable {
        override fun run() {
            val s = scroll ?: return
            val dy = edgeSpeed(s, pickY)
            if (dy == 0 || !s.canScrollVertically(if (dy < 0) -1 else 1)) return
            s.scrollBy(0, dy)
            light(cellUnder(pickX, pickY))
            s.postOnAnimation(this)
        }
    }

    private fun edgeSpeed(s: ScrollView, rawY: Float): Int {
        val top = IntArray(2).also { s.getLocationOnScreen(it) }[1]
        val bottom = top + s.height
        val edge = 48.dpToPx()
        val over = when {
            rawY < top + edge -> -(top + edge - rawY)
            rawY > bottom - edge && rawY <= bottom + edge -> rawY - (bottom - edge)
            else -> 0f
        }
        if (over == 0f) return 0
        val step = 4.dpToPx() + (abs(over) / 6).toInt()
        return if (over < 0) -step else step
    }

    private fun cellUnder(rawX: Float, rawY: Float): Cell? {
        val g = grid ?: return null
        val s = scroll ?: return null
        val sAt = IntArray(2).also { s.getLocationOnScreen(it) }
        if (rawX < sAt[0] || rawX >= sAt[0] + s.width || rawY < sAt[1] || rawY >= sAt[1] + s.height) return null
        val gAt = IntArray(2).also { g.getLocationOnScreen(it) }
        return g.cellAtCircle(rawX - gAt[0], rawY - gAt[1])
    }

    private fun light(cell: Cell?) {
        if (cell === picking) return
        picking?.highlight(false)
        picking = cell
        if (cell != null) {
            cell.settle()
            cell.highlight(true)
            anchor.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    fun track(rawX: Float, rawY: Float, up: Boolean, cancel: Boolean = false) {
        val s = scroll ?: return
        s.removeCallbacks(creep)
        if (cancel) {
            picking?.highlight(false)
            picking = null
            return
        }
        pickX = rawX
        pickY = rawY
        val cell = cellUnder(rawX, rawY)
        if (up) {
            picking?.highlight(false)
            picking = null
            if (cell != null) tap(cell.action)
            return
        }
        light(cell)
        s.postOnAnimation(creep)
    }

    fun dismiss() {
        if (!open.remove(this)) return
        anchor.removeOnAttachStateChangeListener(detach)
        back?.remove()
        back = null
        scroll?.removeCallbacks(creep)
        (pinned?.parent as? ViewGroup)?.removeView(pinned)
        pinned = null
        val layer = overlay
        overlay = null
        (layer?.parent as? View)?.viewTreeObserver?.removeOnGlobalLayoutListener(follow)
        scroll = null
        grid = null
        arrowCopy = null
        picking = null
        (layer?.parent as? ViewGroup)?.removeView(layer)
        onClosed()
    }

    private inner class Cell(context: Context, val action: HoldAction, val id: String) : LinearLayout(context) {
        val circle = ImageView(context)

        fun settle() {
            animate().cancel()
            alpha = 1f
            scaleX = 1f
            scaleY = 1f
        }

        val word = TextView(context, null, 0, R.style.TextSmall)
        private val size = CIRCLE_DP.dpToPx()
        private var lit = false

        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            circle.scaleType = ImageView.ScaleType.CENTER
            circle.setImageDrawable(StatIcons.drawable(action.icon, colorOf(action), (size * 0.5f).toInt()))
            word.apply {
                textSize = Style.TEXT_SMALL
                setTextColor(Style.INK_ON_DARK)
                setShadowLayer(0f, 0f, 0f, 0)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(2.dpToPx(), 6.dpToPx(), 2.dpToPx(), 0)
            }
            addView(circle, LayoutParams(size, size))
            if (names) addView(word, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            ViewCompat.replaceAccessibilityAction(this, AccessibilityActionCompat.ACTION_CLICK, null) { _, _ ->
                tap(action)
                true
            }
        }

        fun draw() {
            word.text = action.label()
            contentDescription = word.text
            val on = action.on()
            circle.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(T3Colors.CIRCLE)
                when {
                    lit -> setStroke(2.dpToPx(), Style.INK_ON_DARK)
                    on -> setStroke(2.dpToPx(), T3Colors.AMBER)
                    else -> setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(Style.INK_ON_DARK, 40))
                }
            }
            word.setTypeface(null, if (lit) Typeface.BOLD else Typeface.NORMAL)
        }

        fun highlight(on: Boolean) {
            if (lit == on) return
            lit = on
            draw()
            circle.pivotX = circle.width / 2f
            circle.pivotY = circle.height / 2f
            val s = if (on) PICK_SCALE else 1f
            circle.anim().scaleX(s).scaleY(s).setDuration(110).start()
        }

        fun circleHit(x: Float, y: Float): Boolean {
            val cx = translationX + left + circle.left + circle.width / 2f
            val cy = translationY + top + circle.top + circle.height / 2f
            return hypot(x - cx, y - cy) <= circle.width / 2f + 6.dpToPx()
        }
    }

    @SuppressLint("ViewConstructor")
    private inner class Grid(context: Context, private val colW: Int, private val slop: Int) : FrameLayout(context) {
        var cells: List<Cell> = emptyList()
            set(value) {
                field = value
                order = value.toMutableList()
                removeAllViews()
                value.forEach { addView(it) }
            }
        private var order: MutableList<Cell> = ArrayList()
        private var cellH = 0
        private val rowGap = (if (names) ROW_GAP else CLOSE_GAP).dpToPx()
        private val padTop = 8.dpToPx()
        private val rows get() = (order.size + COLUMNS - 1) / COLUMNS

        init {
            clipChildren = false
            clipToPadding = false
        }

        fun draw() = order.forEach { it.draw() }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.makeMeasureSpec(colW, MeasureSpec.EXACTLY)
            val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            cellH = 0
            order.forEach { it.measure(w, free); cellH = maxOf(cellH, it.measuredHeight) }
            val h = MeasureSpec.makeMeasureSpec(cellH, MeasureSpec.EXACTLY)
            order.forEach { it.measure(w, h) }
            setMeasuredDimension(colW * COLUMNS, padTop + rows * cellH + (rows - 1).coerceAtLeast(0) * rowGap)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            order.forEach { it.layout(0, 0, colW, cellH) }
            order.forEachIndexed { i, c -> if (c !== held) place(c, i, false) }
        }

        private fun slotX(i: Int) = ((COLUMNS - 1 - i % COLUMNS) * colW).toFloat()
        private fun slotY(i: Int) = (padTop + (rows - 1 - i / COLUMNS) * (cellH + rowGap)).toFloat()

        private fun place(c: Cell, i: Int, animate: Boolean) {
            if (animate) c.anim().translationX(slotX(i)).translationY(slotY(i)).setDuration(160).start()
            else { c.translationX = slotX(i); c.translationY = slotY(i) }
        }

        fun pop() {
            order.forEachIndexed { i, c ->
                c.alpha = 0f; c.scaleX = 0.4f; c.scaleY = 0.4f
                c.post {
                    c.pivotX = c.width / 2f
                    c.pivotY = c.circle.top + c.circle.height / 2f
                    c.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(i * POP_STAGGER_MS).setDuration(POP_MS)
                        .setInterpolator(OvershootInterpolator(2.2f)).start()
                }
            }
        }

        fun cellAtCircle(x: Float, y: Float): Cell? = order.firstOrNull { it.circleHit(x, y) }

        private fun slotNear(x: Float, y: Float): Int {
            var best = 0
            var bestD = Float.MAX_VALUE
            for (i in order.indices) {
                val d = hypot(x - (slotX(i) + colW / 2f), y - (slotY(i) + cellH / 2f))
                if (d < bestD) { bestD = d; best = i }
            }
            return best
        }

        private var downX = 0f
        private var downY = 0f
        private var downCell: Cell? = null
        private var moved = false
        private var held: Cell? = null
        private var grabDx = 0f
        private var grabDy = 0f
        private val longPress = Runnable { startHold() }
        private var heldRawX = 0f
        private var heldRawY = 0f
        private val heldCreep = object : Runnable {
            override fun run() {
                val s = scroll ?: return
                if (held == null) return
                val dy = edgeSpeed(s, heldRawY)
                if (dy == 0 || !s.canScrollVertically(if (dy < 0) -1 else 1)) return
                s.scrollBy(0, dy)
                val at = IntArray(2).also { getLocationOnScreen(it) }
                dragHeld(heldRawX - at[0], heldRawY - at[1])
                s.postOnAnimation(this)
            }
        }
        val holding get() = held != null

        private fun startHold() {
            val c = downCell ?: return
            held = c
            parent?.requestDisallowInterceptTouchEvent(true)
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            grabDx = downX - c.translationX
            grabDy = downY - c.translationY
            c.bringToFront()
            c.settle()
            c.anim().scaleX(1.12f).scaleY(1.12f).setDuration(120).start()
        }

        private fun dragHeld(x: Float, y: Float) {
            val c = held ?: return
            c.translationX = x - grabDx
            c.translationY = y - grabDy
            val from = order.indexOf(c)
            val to = slotNear(c.translationX + colW / 2f, c.translationY + cellH / 2f)
            if (to == from) return
            order.removeAt(from)
            order.add(to, c)
            order.forEachIndexed { i, other -> if (other !== c) place(other, i, true) }
        }

        private fun dropHeld() {
            val c = held ?: return
            held = null
            val i = order.indexOf(c)
            c.anim().scaleX(1f).scaleY(1f).translationX(slotX(i)).translationY(slotY(i)).setDuration(160).start()
            saveOrder(context, HoldOrder.moved(savedOrder(context), order.map { it.id }, c.id))
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val x = e.x
            val y = e.y
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = x; downY = y; moved = false
                    downCell = order.firstOrNull { it.circleHit(x, y) }
                    if (downCell != null) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    if (held != null) {
                        dragHeld(x, y)
                        heldRawX = e.rawX
                        heldRawY = e.rawY
                        removeCallbacks(heldCreep)
                        scroll?.let { s -> if (edgeSpeed(s, heldRawY) != 0) s.postOnAnimation(heldCreep) }
                    }
                    else if (!moved && (abs(x - downX) > slop || abs(y - downY) > slop)) {
                        moved = true
                        removeCallbacks(longPress)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    removeCallbacks(longPress)
                    scroll?.removeCallbacks(heldCreep)
                    when {
                        held != null -> dropHeld()
                        moved -> {}
                        downCell != null -> downCell?.let { tap(it.action) }
                        pinned == null -> dismiss()
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(longPress)
                    scroll?.removeCallbacks(heldCreep)
                    if (held != null) dropHeld()
                }
            }
            return true
        }
    }

    @SuppressLint("ViewConstructor")
    private inner class GridScroll(context: Context) : ScrollView(context) {
        private var startY = 0f
        private val pull = 48.dpToPx()

        private fun pulledDown(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> startY = e.rawY
                MotionEvent.ACTION_MOVE -> if (grid?.holding != true && !canScrollVertically(-1) && e.rawY - startY > pull) {
                    dismiss()
                    return true
                }
            }
            return false
        }

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            if (pulledDown(e)) return true
            return super.onInterceptTouchEvent(e)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (pulledDown(e)) return true
            return super.onTouchEvent(e)
        }
    }
}
