package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * A wheel of [values] showing three rows, the chosen one in the middle between two thin lines; dragged
 * or flung up and down, it settles on a row, and tapping the row above or below steps to it. Numbers
 * are drawn with even-width digits so they don't jiggle. [wraps] goes round (minutes, hours). Used by
 * [Sheet.pickTime] and [Sheet.pickDate].
 */
@SuppressLint("ViewConstructor")
class WheelPicker(context: Context, values: List<String>, selected: Int = 0, private val wraps: Boolean = false,
                  private val onChange: ((Int) -> Unit)? = null) : View(context) {

    var values: List<String> = values
        set(value) {
            field = value
            offset = selected.coerceIn(0, (value.size - 1).coerceAtLeast(0)) * rowHeight.toFloat()
            requestLayout()
            invalidate()
        }

    private val rowHeight = 44.dpToPx()
    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = Style.TEXT_TITLE * resources.displayMetrics.scaledDensity
        fontFeatureSettings = "tnum"
        typeface = android.widget.TextView(context, null, 0, R.style.TextLarge).typeface
    }
    private val line = Paint().apply {
        color = ColorUtils.setAlphaComponent(ink, 128)
        strokeWidth = 1f
    }

    /** How far the wheel is turned, in pixels from the first row */
    private var offset = selected * rowHeight.toFloat()
    private val scroller = OverScroller(context)
    private var velocity: VelocityTracker? = null
    private var lastY = 0f
    private var downY = 0f
    private var moved = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity

    /** The row in the middle */
    val selected: Int get() = index((offset / rowHeight).roundToInt())

    /** Turns to [index] at once */
    fun select(index: Int) {
        scroller.forceFinished(true)
        offset = index.coerceIn(0, (values.size - 1).coerceAtLeast(0)) * rowHeight.toFloat()
        invalidate()
    }

    private fun index(row: Int): Int = if (values.isEmpty()) 0 else if (wraps) Math.floorMod(row, values.size) else row.coerceIn(0, values.size - 1)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widest = values.maxOfOrNull { paint.measureText(it) } ?: 0f
        setMeasuredDimension(resolveSize(widest.toInt() + 32.dpToPx(), widthMeasureSpec), resolveSize(rowHeight * 3, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        if (values.isEmpty()) return
        val middle = height / 2f
        val first = floor(offset / rowHeight).toInt() - 1
        for (row in first..first + 3) {
            if (!wraps && (row < 0 || row >= values.size)) continue
            val y = middle + row * rowHeight - offset
            val away = (abs(y - middle) / rowHeight).coerceIn(0f, 1.5f)
            paint.color = ColorUtils.setAlphaComponent(ink, (255 * (1f - away * 0.6f)).toInt().coerceIn(40, 255))
            canvas.drawText(values[index(row)], width / 2f, y - (paint.descent() + paint.ascent()) / 2, paint)
        }
        canvas.drawLine(0f, middle - rowHeight / 2f, width.toFloat(), middle - rowHeight / 2f, line)
        canvas.drawLine(0f, middle + rowHeight / 2f, width.toFloat(), middle + rowHeight / 2f, line)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (velocity == null) velocity = VelocityTracker.obtain()
        velocity?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                lastY = event.y
                downY = event.y
                moved = false
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.y - downY) > slop) moved = true
                if (moved) {
                    turnBy(lastY - event.y)
                    lastY = event.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocity?.computeCurrentVelocity(1000)
                val speed = velocity?.yVelocity ?: 0f
                velocity?.recycle()
                velocity = null
                when {
                    !moved && event.actionMasked == MotionEvent.ACTION_UP -> {
                        // A tap on the row above or below steps to it
                        val step = ((event.y - height / 2f) / rowHeight).roundToInt()
                        settleOn((offset / rowHeight).roundToInt() + step)
                    }
                    abs(speed) > minFling -> {
                        val (min, max) = bounds()
                        scroller.fling(0, offset.toInt(), 0, -speed.toInt(), 0, 0, min, max)
                        // Where it'll stop, rounded to a row
                        val end = (scroller.finalY / rowHeight.toFloat()).roundToInt()
                        scroller.forceFinished(true)
                        settleOn(end)
                    }
                    else -> settleOn((offset / rowHeight).roundToInt())
                }
            }
        }
        return true
    }

    private fun bounds(): Pair<Int, Int> =
        if (wraps) Int.MIN_VALUE / 2 to Int.MAX_VALUE / 2 else 0 to (values.size - 1).coerceAtLeast(0) * rowHeight

    private fun turnBy(dy: Float) {
        val (min, max) = bounds()
        offset = (offset + dy).coerceIn(min.toFloat(), max.toFloat())
        invalidate()
    }

    private fun settleOn(row: Int) {
        val target = (if (wraps) row else row.coerceIn(0, (values.size - 1).coerceAtLeast(0))) * rowHeight
        scroller.startScroll(0, offset.roundToInt(), 0, target - offset.roundToInt(), 260)
        postInvalidateOnAnimation()
    }

    private var reported = -1

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            offset = scroller.currY.toFloat()
            postInvalidateOnAnimation()
        } else if (!moved || velocity == null) {
            val now = selected
            if (now != reported) {
                reported = now
                contentDescription = values.getOrNull(now)
                onChange?.invoke(now)
            }
        }
    }
}
