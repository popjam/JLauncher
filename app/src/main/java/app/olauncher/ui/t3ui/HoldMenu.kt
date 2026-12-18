package app.olauncher.ui.t3ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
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
import androidx.core.view.drawToBitmap
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.ui.StatIcons
import app.olauncher.ui.Style

/**
 * One action of a [HoldMenu]: its word, then its pixel [icon] (in [color]) in a dark circle. [label] is read each time the
 * menu draws, so it can show a current value ("Size: Auto"). [keepOpen]: tapping it runs it and leaves the menu open with the
 * words redrawn (cycling Size, a toggle); otherwise the menu closes first. [on] rings the circle in the page's colour.
 */
class HoldAction(
    val label: () -> String,
    val icon: String,
    val color: Int = T3Colors.AMBER,
    val keepOpen: Boolean = false,
    val on: () -> Boolean = { false },
    val run: () -> Unit,
) {
    constructor(label: String, icon: String, color: Int = T3Colors.AMBER, keepOpen: Boolean = false, on: Boolean = false, run: () -> Unit) :
        this({ label }, icon, color, keepOpen, { on }, run)
}

/** T3's page colours */
object T3Colors {
    const val AMBER = 0xFFF59E0B.toInt()
    const val RED = 0xFFE53935.toInt()
    const val ON_AMBER = 0xFF111111.toInt()
    const val CIRCLE = 0xFF262626.toInt()
}

/**
 * The hold menu of the T3 pages (the red arrow's actions): a dimmed overlay over the whole page with each action stacked
 * straight above the arrow, its word on the dim then its icon in a dark circle the arrow's size, popping up from the
 * bottom one after another. A tap on the dim (or on the arrow, drawn again on top of the dim), Back or leaving the page closes
 * it. When the stack doesn't fit above the arrow the circles shrink to ~40 dp, and then it scrolls (the lowest in view).
 * The keyboard stays up: the stack sits above the arrow where it is, and follows it if the keyboard then goes.
 */
class HoldMenu private constructor(private val anchor: View, private val actions: List<HoldAction>, private val onClosed: () -> Unit) {

    private val context: Context = anchor.context
    private var overlay: FrameLayout? = null
    private val rows = ArrayList<Pair<HoldAction, Pair<TextView, ImageView>>>()
    private var back: OnBackPressedCallback? = null
    private var stack: View? = null
    private var arrowCopy: View? = null
    private var placedAt = Int.MIN_VALUE
    private val follow = android.view.ViewTreeObserver.OnGlobalLayoutListener { place() }
    private val detach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {}
        override fun onViewDetachedFromWindow(v: View) = dismiss()
    }

    val isShowing get() = overlay != null

    companion object {
        private const val POP_MS = 200L
        private const val POP_STAGGER_MS = 45L
        private const val SMALL_CIRCLE = 40
        private const val ROW_GAP = 10
        private const val DIM = 0xC4000000.toInt()

        private val open = ArrayList<HoldMenu>()

        /**
         * Shows [actions] above [anchor] (the red arrow), over the keyboard if it's up. Returns the menu, or null when
         * there's nothing to show.
         */
        fun show(anchor: View, actions: List<HoldAction>, onClosed: () -> Unit = {}): HoldMenu? {
            if (actions.isEmpty() || !anchor.isAttachedToWindow) return null
            open.firstOrNull { it.anchor === anchor }?.let { return it }
            val menu = HoldMenu(anchor, actions, onClosed)
            open += menu
            menu.attach()
            return menu
        }

        /** Closes every open menu (the Home button) */
        fun dismissAll() = open.toList().forEach { it.dismiss() }

        private fun activity(c: Context): Activity? {
            var x: Context? = c
            while (x is ContextWrapper) {
                if (x is Activity) return x
                x = x.baseContext
            }
            return null
        }
    }

    private fun attach() {
        if (!anchor.isAttachedToWindow) return dismiss()
        val act = activity(context) ?: return dismiss()
        val root = act.findViewById<FrameLayout>(android.R.id.content) ?: return dismiss()
        val ink = Style.INK_ON_DARK
        val layer = FrameLayout(context).apply {
            setBackgroundColor(DIM)
            isClickable = true
            isFocusable = true
            setOnClickListener { dismiss() }
            alpha = 0f
            animate().alpha(1f).setDuration(POP_MS).start()
        }
        overlay = layer

        val rootAt = IntArray(2).also { root.getLocationInWindow(it) }
        val at = IntArray(2).also { anchor.getLocationInWindow(it) }
        val ax = at[0] - rootAt[0]
        val ay = at[1] - rootAt[1]
        val big = anchor.width.coerceAtLeast(SMALL_CIRCLE.dpToPx())
        val top = (ViewCompat.getRootWindowInsets(root)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0) + 8.dpToPx()
        val room = (ay - ROW_GAP.dpToPx() - top).coerceAtLeast(0)
        val gap = ROW_GAP.dpToPx()
        // The arrow's size when the stack fits; smaller circles when not; then it scrolls
        val size = if (actions.size * (big + gap) <= room) big else SMALL_CIRCLE.dpToPx()
        val rightEdge = root.width - (ax + anchor.width / 2 + size / 2)

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            setPadding(0, 6.dpToPx(), 0, 0)
            // A tap between the rows is a tap on the dim
            setOnClickListener { dismiss() }
        }
        actions.forEach { a ->
            val word = TextView(context, null, 0, R.style.TextSmall).apply {
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                setShadowLayer(0f, 0f, 0f, 0)
                maxLines = 2
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }
            val circle = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(StatIcons.drawable(a.icon, a.color, (size * 0.46f).toInt()))
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL or Gravity.END
                isClickable = true
                setOnClickListener { tap(a) }
                addView(word, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = 14.dpToPx() })
                addView(circle, LinearLayout.LayoutParams(size, size))
                contentDescription = a.label()
            }
            column.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.END
                topMargin = gap
            })
            rows += a to (word to circle)
        }
        draw()
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = false
            clipToPadding = false
            addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        column.measure(View.MeasureSpec.makeMeasureSpec(root.width - rightEdge - 16.dpToPx(), View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val height = column.measuredHeight.coerceAtMost(room)
        // Only as wide as the stack: the dim beside it stays a tap that closes the menu
        layer.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, height).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = (ay - gap - height).coerceAtLeast(top)
            marginEnd = rightEdge
            marginStart = 16.dpToPx()
        })
        stack = scroll
        placedAt = ay
        // The lowest actions (nearest the arrow) in view when it scrolls
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }

        // The arrow stays bright above the dim; tapping it closes the menu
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
        pop(column)
    }

    /** Moves the stack and the arrow's copy to where the arrow is now (the keyboard went or came) */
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
        stack?.let { s ->
            val content = (s as? ScrollView)?.getChildAt(0)?.measuredHeight ?: s.height
            val height = content.coerceAtMost(room)
            (s.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.height = height
                lp.topMargin = (ay - gap - height).coerceAtLeast(top)
                s.layoutParams = lp
            }
        }
        arrowCopy?.let { c ->
            (c.layoutParams as? FrameLayout.LayoutParams)?.let { lp -> lp.topMargin = ay; c.layoutParams = lp }
        }
    }

    private fun tap(a: HoldAction) {
        anchor.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        if (a.keepOpen) {
            a.run()
            draw()
        } else {
            dismiss()
            a.run()
        }
    }

    /** Draws the words and rings again (after a keep-open action, or when what they show changed) */
    fun refresh() = draw()

    private fun draw() {
        rows.forEach { (a, views) ->
            val (word, circle) = views
            word.text = a.label()
            val on = a.on()
            circle.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(T3Colors.CIRCLE)
                setStroke((if (on) 2 else 1).dpToPx(), if (on) T3Colors.AMBER else ColorUtils.setAlphaComponent(Style.INK_ON_DARK, 40))
            }
        }
    }

    /** Each row grows out of its bottom-right (the arrow's side) with a small overshoot, the lowest first */
    private fun pop(column: LinearLayout) {
        val n = column.childCount
        for (i in 0 until n) column.getChildAt(i).apply { alpha = 0f; scaleX = 0.4f; scaleY = 0.4f }
        // Once laid out, so each grows from its own corner
        column.post {
            for (i in 0 until n) {
                val row = column.getChildAt(i)
                row.pivotX = row.width.toFloat()
                row.pivotY = row.height.toFloat()
                row.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay((n - 1 - i) * POP_STAGGER_MS).setDuration(POP_MS)
                    .setInterpolator(OvershootInterpolator(2.2f)).start()
            }
        }
    }

    fun dismiss() {
        if (!open.remove(this)) return
        anchor.removeOnAttachStateChangeListener(detach)
        back?.remove()
        back = null
        val layer = overlay
        overlay = null
        (layer?.parent as? View)?.viewTreeObserver?.removeOnGlobalLayoutListener(follow)
        stack = null
        arrowCopy = null
        rows.clear()
        (layer?.parent as? ViewGroup)?.removeView(layer)
        onClosed()
    }
}
