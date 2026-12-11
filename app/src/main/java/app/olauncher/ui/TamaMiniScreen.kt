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
 * Tools' small live game screen (shown when Tools was swiped to from Play): the running game in the theme's
 * colours, outlined so it shows on a black page, in a corner of the page. Dragged, it settles in the nearest
 * corner (kept in [TamaOptions.miniCorner]); tapped, [onTap]. It takes only the touches that land on it.
 * Add it to a FrameLayout covering the page; it places itself with translation.
 */
@SuppressLint("ViewConstructor")
internal class TamaMiniScreen(context: Context) : FrameLayout(context) {
    val screen = TamaScreenView(context)
    var onTap: (() -> Unit)? = null

    /** Hears it settle in a corner, or change size */
    var onPlaced: (() -> Unit)? = null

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

    /** Where its bottom edge sits in its corner */
    val bottomEdge: Int get() = (target(corner).second + height).toInt()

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
        val y = if (corner and TamaOptions.CORNER_BOTTOM != 0) page.height - height - margin - insetBottom else margin + insetTop
        return x.toFloat() to y.toFloat()
    }

    private fun place() {
        val (x, y) = target(corner)
        translationX = x
        translationY = y
        onPlaced?.invoke()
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
                if (!dragging && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                if (dragging) {
                    val page = parent as? View
                    translationX = (startX + dx).coerceIn(0f, ((page?.width ?: 0) - width).toFloat().coerceAtLeast(0f))
                    translationY = (startY + dy).coerceIn(0f, ((page?.height ?: 0) - height).toFloat().coerceAtLeast(0f))
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) {
                    onTap?.invoke()
                    return true
                }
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
    }
}
