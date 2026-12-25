package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.getColorFromAttr
import kotlin.math.hypot

/**
 * Draws a [Scene] of simple shapes, laid out in code for the view's width by [setScene]'s builder, so
 * each card on a stat page can draw its own chart. Tapping one of the scene's targets outlines it and
 * reports its key to [onPicked]; tapping it again lets go. Taps only, so the page still scrolls.
 */
class StatSceneView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Shapes are drawn in the order added. Sizes are in pixels; [dp] and [sp] convert. */
    class Scene(val context: Context, val width: Float) {
        var height = 0f

        /**
         * The height the card holds for the scene (a taller toggle state's), 0 when only its own: a
         * builder can grow into it (a chart's plot, a list's empty rows, see CardFit); one that doesn't is
         * centred in it.
         */
        var room = 0f
        internal val shapes = mutableListOf<(Canvas, Paint) -> Unit>()
        internal val targets = mutableListOf<Target>()

        private val metrics = context.resources.displayMetrics
        fun dp(value: Float) = value * metrics.density
        fun sp(value: Float) = value * metrics.scaledDensity

        fun rect(left: Float, top: Float, right: Float, bottom: Float, color: Int, corner: Float = 0f) {
            val rect = RectF(left, top, right, bottom)
            shapes.add { canvas, paint ->
                paint.style = Paint.Style.FILL
                paint.color = color
                canvas.drawRoundRect(rect, corner, corner, paint)
            }
        }

        fun outline(left: Float, top: Float, right: Float, bottom: Float, color: Int, corner: Float, width: Float) {
            val half = width / 2
            val rect = RectF(left + half, top + half, right - half, bottom - half)
            shapes.add { canvas, paint ->
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = width
                paint.color = color
                canvas.drawRoundRect(rect, corner, corner, paint)
            }
        }

        fun circle(x: Float, y: Float, radius: Float, color: Int) = shapes.add { canvas, paint ->
            paint.style = Paint.Style.FILL
            paint.color = color
            canvas.drawCircle(x, y, radius, paint)
        }

        fun ring(x: Float, y: Float, radius: Float, color: Int, width: Float) = shapes.add { canvas, paint ->
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = width
            paint.color = color
            canvas.drawCircle(x, y, radius - width / 2, paint)
        }

        fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) = shapes.add { canvas, paint ->
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = width
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = color
            canvas.drawLine(x1, y1, x2, y2, paint)
        }

        /** A line through [points], broken wherever one is null. */
        fun polyline(points: List<PointF?>, color: Int, width: Float) {
            val path = Path()
            var drawing = false
            points.forEach { point ->
                if (point == null) drawing = false
                else {
                    if (drawing) path.lineTo(point.x, point.y) else path.moveTo(point.x, point.y)
                    drawing = true
                }
            }
            shapes.add { canvas, paint ->
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = width
                paint.strokeJoin = Paint.Join.ROUND
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = color
                canvas.drawPath(path, paint)
            }
        }

        /** A stroke along a circle's edge from [startDegrees] (0 is 3 o'clock, going clockwise), flat-ended. */
        fun arc(x: Float, y: Float, radius: Float, startDegrees: Float, sweepDegrees: Float, color: Int, width: Float) {
            val oval = RectF(x - radius, y - radius, x + radius, y + radius)
            shapes.add { canvas, paint ->
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = width
                paint.strokeCap = Paint.Cap.BUTT
                paint.color = color
                canvas.drawArc(oval, startDegrees, sweepDegrees, false, paint)
            }
        }

        /** [path] filled, or stroked [width] wide when given. */
        fun path(path: Path, color: Int, width: Float? = null) = shapes.add { canvas, paint ->
            paint.style = if (width == null) Paint.Style.FILL else Paint.Style.STROKE
            width?.let { paint.strokeWidth = it }
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = color
            canvas.drawPath(path, paint)
        }

        /** For shapes targets can't cover, like a ring: what's at a tapped point, checked before the targets. */
        var hit: ((x: Float, y: Float) -> Any?)? = null

        /** The area between [points] and [baseline], [color] at the top fading to nearly clear at the bottom. */
        fun area(points: List<PointF>, baseline: Float, color: Int) {
            if (points.isEmpty()) return
            val path = Path().apply {
                moveTo(points.first().x, baseline)
                points.forEach { lineTo(it.x, it.y) }
                lineTo(points.last().x, baseline)
                close()
            }
            val top = points.minOf { it.y }
            val shader = LinearGradient(
                0f, top, 0f, baseline, color, ColorUtils.setAlphaComponent(color, Color.alpha(color) / 12), Shader.TileMode.CLAMP
            )
            shapes.add { canvas, paint ->
                paint.style = Paint.Style.FILL
                paint.shader = shader
                canvas.drawPath(path, paint)
                paint.shader = null
            }
        }

        /** [y] is the baseline. */
        fun text(text: String, x: Float, y: Float, color: Int, size: Float, align: Paint.Align = Paint.Align.CENTER, bold: Boolean = false) =
            shapes.add { canvas, paint ->
                paint.style = Paint.Style.FILL
                paint.color = color
                paint.textSize = size
                paint.textAlign = align
                paint.isFakeBoldText = bold
                canvas.drawText(text, x, y, paint)
                paint.isFakeBoldText = false
            }

        fun textWidth(text: String, size: Float): Float {
            measurePaint.textSize = size
            return measurePaint.measureText(text)
        }

        /** One paint for measuring text, not one each time */
        private val measurePaint = Paint()

        /** One of [StatIcons]' icons, [size] square with its top left at [left], [top] */
        fun icon(icon: String, left: Float, top: Float, size: Float, color: Int) =
            shapes.add { canvas, paint -> StatIcons.draw(canvas, icon, left, top, size, color, paint) }

        /** Tapping inside [area] picks [key], outlining [outline]. */
        fun target(key: Any, area: RectF, outline: RectF = area, corner: Float = dp(4f)) {
            targets.add(Target(key, area, outline, corner))
        }
    }

    class Target(val key: Any, val area: RectF, val outline: RectF, val corner: Float)

    private var builder: ((Scene) -> Unit)? = null
    private var scene: Scene? = null

    var picked: Any? = null
        private set
    var onPicked: ((key: Any?) -> Unit)? = null

    /** Holding a target: its key (a day's [java.time.LocalDate] opens that day) */
    var onHeld: ((key: Any) -> Unit)? = null
    private var held = false
    private val hold = Runnable {
        val x = downX - paddingLeft
        val y = downY - paddingTop - (scene?.let(::offsetY) ?: 0f)
        val key = scene?.let { s -> s.hit?.invoke(x, y) ?: s.targets.firstOrNull { it.area.contains(x, y) }?.key } ?: return@Runnable
        held = true
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        onHeld?.invoke(key)
    }

    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * resources.displayMetrics.density
        color = ink
    }
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f

    /**
     * [build] lays the scene out for the width it's given and sets its height. Lets go of the picked
     * target, unless [keepPicked] (to redraw around it, say).
     */
    fun setScene(keepPicked: Boolean = false, build: (Scene) -> Unit) {
        builder = build
        scene = null
        naturalHeight = null
        if (!keepPicked) picked = null
        requestLayout()
        invalidate()
    }

    /** The scene's own height (without room) at a width, kept so a held card doesn't build it twice a measure */
    private var naturalHeight: Pair<Int, Float>? = null

    /** The room the scene was last given (see [Scene.room]) */
    private var room = 0f

    private fun sceneFor(width: Int, room: Float = this.room): Scene? {
        val build = builder ?: return null
        scene?.takeIf { it.width == width.toFloat() && it.room == room }?.let { return it }
        val next = Scene(context, width.toFloat()).also { it.room = room }
        // A card's drawing reads its page (requireContext, getString): drawn again while the page is closing
        // (its exit fade), that page is gone, so keep showing what was drawn last
        try {
            build(next)
        } catch (e: IllegalStateException) {
            return scene
        }
        scene = next
        return next
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val inner = width - paddingLeft - paddingRight
        // Held taller than it is (a card keeping one height across toggles): the scene's told, and may grow
        room = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY)
            (MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom - 1).toFloat().coerceAtLeast(0f) else 0f
        val natural = naturalHeight?.takeIf { it.first == inner }?.second
            ?: (sceneFor(inner, 0f)?.height ?: 0f).also { naturalHeight = inner to it }
        if (room <= natural) room = 0f
        val height = sceneFor(inner)?.height ?: 0f
        setMeasuredDimension(width, resolveSize(height.toInt() + paddingTop + paddingBottom + 1, heightMeasureSpec))
    }

    /** How far down the scene's drawn: centred in room it didn't grow into */
    private fun offsetY(scene: Scene): Float = ((height - paddingTop - paddingBottom - 1) - scene.height).coerceAtLeast(0f) / 2

    override fun onDraw(canvas: Canvas) {
        val scene = sceneFor(width - paddingLeft - paddingRight) ?: return
        canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat() + offsetY(scene))
        scene.shapes.forEach { it(canvas, paint) }
        scene.targets.firstOrNull { it.key == picked }?.let {
            val half = pickPaint.strokeWidth / 2
            val o = it.outline
            canvas.drawRoundRect(o.left + half, o.top + half, o.right - half, o.bottom - half, it.corner, it.corner, pickPaint)
        }
        canvas.restore()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val targets = scene?.targets.orEmpty()
        val customHit = scene?.hit
        if (targets.isEmpty() && customHit == null) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                held = false
                if (onHeld != null) postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (hypot(event.x - downX, event.y - downY) > touchSlop) removeCallbacks(hold)
            MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
            MotionEvent.ACTION_UP -> {
                removeCallbacks(hold)
                if (held) return true
                if (hypot(event.x - downX, event.y - downY) > touchSlop) return true
                val x = event.x - paddingLeft
                val y = event.y - paddingTop - (scene?.let(::offsetY) ?: 0f)
                val hit = customHit?.invoke(x, y) ?: targets.firstOrNull { it.area.contains(x, y) }?.key
                // Tapping the picked one again, or nothing, lets go
                picked = if (hit == picked) null else hit
                invalidate()
                val now = picked
                post { onPicked?.invoke(now) }
            }
        }
        return true
    }
}
