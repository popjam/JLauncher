package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.tama.TamaOptions
import app.olauncher.tama.TamaScreenView
import kotlin.math.abs

/**
 * The small live game screen floating over the Tools pages: the running game in the theme's colours, outlined
 * so it shows on a black page, in a corner of the page. Dragged, it settles in the nearest corner (kept in
 * [TamaOptions.miniCorner]); while it's dragged an ✕ circle fades in at the bottom centre, and dropped there it
 * goes ([onDismiss]). Tapped, [onTap]. It takes only the touches that land on it.
 * Add it to a FrameLayout covering the page; it places itself with translation.
 */
@SuppressLint("ViewConstructor")
internal class TamaMiniScreen(context: Context) : FrameLayout(context) {
    val screen = TamaScreenView(context)
    var onTap: (() -> Unit)? = null

    /** Hears it settle in a corner, or change size */
    var onPlaced: (() -> Unit)? = null

    /** Dropped on the ✕ */
    var onDismiss: (() -> Unit)? = null

    /** The ✕ it can be dropped on, shown while it's dragged */
    private var target: View? = null
    private var overTarget = false

    /** Held at the top of its side for a while (a sheet covers the bottom) */
    private var lifted = false

    var corner = TamaOptions.miniCorner(context)
        private set

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val margin = MARGIN_DP.dpToPx()
    private var insetTop = 0
    private var insetBottom = 0
    private var downX = 0f
    private var downY = 0f
    private var startX = 0f
    private var startY = 0f
    private var dragging = false

    init {
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        background = GradientDrawable().apply {
            cornerRadius = RADIUS_DP.dpToPx().toFloat()
            setColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, OUTLINE_ALPHA))
        }
        setPadding(3.dpToPx(), 3.dpToPx(), 3.dpToPx(), 3.dpToPx())
        elevation = ELEVATION_DP.dpToPx().toFloat()
        contentDescription = context.getString(R.string.tama_play)
        addView(screen, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            insetTop = bars.top
            insetBottom = bars.bottom
            place()
            insets
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // About a third of the page across, at most MAX_WIDTH_DP
        val page = (parent as? View)?.width?.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val w = minOf((page * WIDTH_SHARE).toInt(), MAX_WIDTH_DP.dpToPx())
        super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (!dragging) place()
    }

    private fun target(corner: Int): Pair<Float, Float> {
        val page = parent as? View ?: return 0f to 0f
        val x = if (corner and TamaOptions.CORNER_RIGHT != 0) page.width - width - margin else margin
        val y = if (corner and TamaOptions.CORNER_BOTTOM != 0 && !lifted) page.height - height - margin - insetBottom else margin + insetTop
        return x.toFloat() to y.toFloat()
    }

    private fun place() {
        val (x, y) = target(corner)
        translationX = x
        translationY = y
        onPlaced?.invoke()
    }

    /** Moves it to the top of its side while [on] (a bottom sheet is open), without changing its corner */
    fun lift(on: Boolean) {
        if (lifted == on) return
        lifted = on
        val (x, y) = target(corner)
        animate().translationX(x).translationY(y).setDuration(SETTLE_MS).start()
    }

    /** The ✕ circle at the bottom centre of the page, made the first time it's needed */
    private fun dropTarget(): View? {
        target?.let { return it }
        val page = parent as? FrameLayout ?: return null
        val size = TARGET_DP.dpToPx()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val view = View(context).apply {
            background = android.graphics.drawable.LayerDrawable(arrayOf(
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
                    setStroke(2.dpToPx(), ColorUtils.setAlphaComponent(ink, OUTLINE_ALPHA * 2))
                },
                StatIcons.drawable(StatIcons.CROSS, ink, size / 2),
            )).apply {
                val inset = size / 4
                setLayerInset(1, inset, inset, inset, inset)
            }
            alpha = 0f
            elevation = this@TamaMiniScreen.elevation - 1
            contentDescription = context.getString(R.string.tama_close)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        page.addView(view, FrameLayout.LayoutParams(size, size).apply {
            gravity = android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL
            bottomMargin = TARGET_MARGIN_DP.dpToPx() + insetBottom
        })
        target = view
        return view
    }

    private fun showTarget(on: Boolean) {
        val view = if (on) dropTarget() else target
        view?.animate()?.alpha(if (on) 1f else 0f)?.scaleX(1f)?.scaleY(1f)?.setDuration(FADE_MS)?.start()
        if (!on) overTarget = false
    }

    /** Whether the screen's middle is over the ✕ (it grows a little when so) */
    private fun checkTarget() {
        val view = target ?: return
        val cx = translationX + width / 2f
        val cy = translationY + height / 2f
        val tx = view.left + view.width / 2f
        val ty = view.top + view.height / 2f
        val over = kotlin.math.hypot(cx - tx, cy - ty) < (view.width / 2f + height / 3f)
        if (over == overTarget) return
        overTarget = over
        if (over) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        view.animate().scaleX(if (over) TARGET_GROW else 1f).scaleY(if (over) TARGET_GROW else 1f).setDuration(FADE_MS).start()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // The screen keeps the finger: no pull, scroll or page swipe takes it
                parent?.requestDisallowInterceptTouchEvent(true)
                animate().cancel()
                downX = event.rawX
                downY = event.rawY
                startX = translationX
                startY = translationY
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                    dragging = true
                    if (onDismiss != null) showTarget(true)
                }
                if (dragging) {
                    val page = parent as? View
                    translationX = (startX + dx).coerceIn(0f, ((page?.width ?: 0) - width).toFloat().coerceAtLeast(0f))
                    translationY = (startY + dy).coerceIn(0f, ((page?.height ?: 0) - height).toFloat().coerceAtLeast(0f))
                    checkTarget()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) {
                    onTap?.invoke()
                    return true
                }
                if (overTarget) {
                    showTarget(false)
                    animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(FADE_MS).withEndAction {
                        dragging = false
                        alpha = 1f
                        scaleX = 1f
                        scaleY = 1f
                        onDismiss?.invoke()
                    }.start()
                    return true
                }
                showTarget(false)
                val page = parent as? View
                val right = translationX + width / 2f > (page?.width ?: 0) / 2f
                val bottom = translationY + height / 2f > (page?.height ?: 0) / 2f
                corner = (if (right) TamaOptions.CORNER_RIGHT else 0) or (if (bottom) TamaOptions.CORNER_BOTTOM else 0)
                TamaOptions.setMiniCorner(context, corner)
                val (x, y) = target(corner)
                animate().translationX(x).translationY(y).setDuration(SETTLE_MS).withEndAction {
                    dragging = false
                    onPlaced?.invoke()
                }.start()
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                showTarget(false)
                place()
            }
        }
        return true
    }

    private companion object {
        const val WIDTH_SHARE = 0.36f
        const val MAX_WIDTH_DP = 150
        const val MARGIN_DP = 12
        const val RADIUS_DP = 10
        const val ELEVATION_DP = 6
        const val OUTLINE_ALPHA = 90
        const val SETTLE_MS = 160L
        const val FADE_MS = 140L
        const val TARGET_DP = 56
        const val TARGET_MARGIN_DP = 36
        const val TARGET_GROW = 1.2f
    }
}
