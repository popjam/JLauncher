package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import kotlin.math.roundToInt

/**
 * One line per stat over points [first] to [last] (weeks or months), stretched to fill the width, with
 * values from [min] to [max]. Highlighted lines are drawn in their colour over the rest, which are grey.
 * Tapping picks a point, marked with a line, and reports it to [onPointSelected].
 */
class StatChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Points missing from [values] are gaps in the line. */
    class Series(val color: Int, val values: Map<Int, Float>, val highlighted: Boolean)

    private var series = emptyList<Series>()
    private var first = 1
    private var last = 1
    private var min = 1
    private var max = 5
    private var partial: Int? = null
    private var label: (Int) -> String = { it.toString() }

    var selected: Int? = null
        private set
    var onPointSelected: ((point: Int?) -> Unit)? = null

    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private val grey = ColorUtils.setAlphaComponent(ink, 60)
    private val gridPaint = Paint().apply { strokeWidth = 1f; color = ColorUtils.setAlphaComponent(ink, 30) }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(ink, 140)
        textSize = 10f * resources.displayMetrics.scaledDensity
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
    }
    private val selectPaint = Paint().apply { strokeWidth = 1f * resources.displayMetrics.density; color = ColorUtils.setAlphaComponent(ink, 160) }
    private val path = Path()

    private val left get() = 26.dpToPx().toFloat()
    private val right get() = width - 12.dpToPx().toFloat()
    private val top get() = 8.dpToPx().toFloat()
    private val bottom get() = height - 20.dpToPx().toFloat()

    /**
     * Grid lines at each whole value, [label] names points along the bottom. [partial] is a point still
     * in progress, drawn hollow. The picked point is kept unless [clearSelection] or the range changed.
     */
    fun setData(
        series: List<Series>,
        first: Int,
        last: Int,
        min: Int,
        max: Int,
        partial: Int?,
        label: (Int) -> String,
        clearSelection: Boolean = false,
    ) {
        if (clearSelection || first != this.first || last != this.last) selected = null
        this.series = series
        this.first = first
        this.last = last
        this.min = min
        this.max = max
        this.partial = partial
        this.label = label
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(300.dpToPx(), widthMeasureSpec),
            resolveSize(200.dpToPx(), heightMeasureSpec)
        )
    }

    private fun x(point: Int): Float =
        if (last == first) (left + right) / 2
        else left + (point - first) * (right - left) / (last - first)

    private fun y(value: Float): Float = top + (1 - (value - min) / (max - min)) * (bottom - top)

    override fun onDraw(canvas: Canvas) {
        textPaint.textAlign = Paint.Align.RIGHT
        for (value in min..max) {
            val y = y(value.toFloat())
            canvas.drawLine(left, y, right, y, gridPaint)
            canvas.drawText(value.toString(), left - 8.dpToPx(), y + textPaint.textSize / 3, textPaint)
        }

        // Up to about five labels, always including the first and last
        val span = last - first
        val step = maxOf(1, (span + 4) / 5)
        val labels = (first..last step step).toMutableList()
        if (labels.last() != last) {
            if (last - labels.last() < step / 2.0 && labels.size > 1) labels.removeAt(labels.lastIndex)
            labels.add(last)
        }
        val labelY = height - 5.dpToPx().toFloat()
        labels.forEach { point ->
            textPaint.textAlign = when {
                span == 0 -> Paint.Align.CENTER
                point == first -> Paint.Align.LEFT
                point == last -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            canvas.drawText(label(point), x(point), labelY, textPaint)
        }

        selected?.let { canvas.drawLine(x(it), top, x(it), bottom, selectPaint) }

        // Grey lines first, so the highlighted ones sit on top
        series.filter { !it.highlighted }.forEach { drawSeries(canvas, it, grey, 1.2f) }
        series.filter { it.highlighted }.forEach { drawSeries(canvas, it, it.color, 2.5f) }
    }

    private fun drawSeries(canvas: Canvas, s: Series, color: Int, widthDp: Float) {
        val density = resources.displayMetrics.density
        linePaint.color = color
        linePaint.strokeWidth = widthDp * density
        dotPaint.color = color
        path.reset()
        var drawing = false
        for (point in first..last) {
            val value = s.values[point]
            if (value == null) {
                drawing = false
                continue
            }
            if (drawing) path.lineTo(x(point), y(value)) else path.moveTo(x(point), y(value))
            drawing = true
        }
        canvas.drawPath(path, linePaint)

        val radius = (if (s.highlighted) 3.5f else 2f) * density
        // Every point while there are few enough to tell apart, otherwise the lone ones a line can't show
        val allDots = s.highlighted && last - first <= 12
        for (point in first..last) {
            val value = s.values[point] ?: continue
            val lone = s.values[point - 1] == null && s.values[point + 1] == null
            val isPartial = point == partial && s.highlighted
            if (!allDots && !lone && !isPartial && point != selected) continue
            if (point == selected && !s.highlighted) continue
            // A ring while it's still in progress
            if (isPartial) canvas.drawCircle(x(point), y(value), radius + 1f * density, ringPaint.apply { this.color = color })
            else canvas.drawCircle(x(point), y(value), radius, dotPaint)
        }
    }

    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f

    /** Whether the finger is dragging along the chart (it's taken the gesture), or is still to be told from a scroll or a tap */
    private var way = ChartTouch.Way.UNDECIDED

    /** Drags along the chart are its own, so a sideways swipe that would close the page leaves it be */
    override fun canScrollHorizontally(direction: Int) = last > first

    private fun pointAt(x: Float) = if (last == first) first
        else (first + (x - left) / (right - left) * (last - first)).roundToInt().coerceIn(first, last)

    private fun pick(point: Int) {
        if (point == selected) return
        selected = point
        onPointSelected?.invoke(point)
        invalidate()
    }

    // The page scrolls under a finger moving up or down over the chart; only a drag mostly along it, past the
    // touch slop, picks points as it goes. A tap picks the point under it, or lets go of it if it was picked.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                way = ChartTouch.Way.UNDECIDED
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (way == ChartTouch.Way.UNDECIDED) {
                    way = ChartTouch.decide(event.x - downX, event.y - downY, touchSlop.toFloat())
                    if (way == ChartTouch.Way.ALONG) parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (way == ChartTouch.Way.ALONG) pick(pointAt(event.x))
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (way == ChartTouch.Way.UNDECIDED) {
                    // A tap: picks the point, or lets go of it when it's the one picked
                    val point = pointAt(event.x)
                    if (point == selected) {
                        selected = null
                        onPointSelected?.invoke(null)
                        invalidate()
                    } else pick(point)
                }
                way = ChartTouch.Way.UNDECIDED
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                way = ChartTouch.Way.UNDECIDED
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}

/** How a finger on the chart is taken: still to be decided, dragging along it, or scrolling the page */
internal object ChartTouch {
    enum class Way { UNDECIDED, ALONG, ACROSS }

    /**
     * From how far the finger has moved since it went down ([dx], [dy]): once past [slop] it's a drag along
     * the chart if it went more sideways than up or down, else the page's scroll
     */
    fun decide(dx: Float, dy: Float, slop: Float): Way {
        val ax = kotlin.math.abs(dx)
        val ay = kotlin.math.abs(dy)
        return when {
            ax > slop && ax > ay -> Way.ALONG
            ay > slop -> Way.ACROSS
            else -> Way.UNDECIDED
        }
    }
}
