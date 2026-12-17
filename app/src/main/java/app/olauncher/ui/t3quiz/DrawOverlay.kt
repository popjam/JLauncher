package app.olauncher.ui.t3quiz

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.T3Label
import java.io.ByteArrayOutputStream
import kotlin.math.abs

/**
 * The mockup full screen to draw on: a finger drags strokes in the page colour, a tap on a spot asks for a label to
 * put there. Positions are kept as 0–1 fractions of the picture, so they mean the same on any size.
 */
internal class DrawView(context: Context, private val bitmap: Bitmap, initial: DrawingDraft?, private val onSpot: (Float, Float) -> Unit) : View(context) {

    private class Line {
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
    }

    private val lines = ArrayList<Line>()
    private val labels = ArrayList<T3Label>()

    /** What was added, in order, so Undo takes the last thing off: true a stroke, false a label */
    private val steps = ArrayList<Boolean>()
    private var current: Line? = null
    private var downX = 0f
    private var downY = 0f
    private var dragged = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val picture = RectF()

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = QuizStyle.AMBER
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = QuizStyle.AMBER }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = QuizStyle.ON_AMBER
        textSize = 14.dpToPx().toFloat()
        textAlign = Paint.Align.CENTER
    }

    /** Called when something is added or taken off */
    var onChange: (() -> Unit)? = null

    val isEmpty get() = steps.isEmpty()

    init {
        initial?.strokes?.forEach { s ->
            lines += Line().apply { s.xs.forEach { xs.add(it) }; s.ys.forEach { ys.add(it) } }
            steps += true
        }
        initial?.labels?.forEach { labels += it; steps += false }
    }

    private fun fit() {
        val scale = minOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        picture.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
    }

    override fun onDraw(canvas: Canvas) {
        fit()
        canvas.drawBitmap(bitmap, null, picture, null)
        strokePaint.strokeWidth = maxOf(3.dpToPx().toFloat(), picture.width() * 0.008f)
        lines.forEach { line -> canvas.drawPath(path(line, picture.left, picture.top, picture.width(), picture.height()), strokePaint) }
        labels.forEach { l ->
            val cx = picture.left + l.x.toFloat() * picture.width()
            val cy = picture.top + l.y.toFloat() * picture.height()
            val w = text.measureText(l.text) + 20.dpToPx()
            val h = 28.dpToPx().toFloat()
            val box = RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
            canvas.drawRoundRect(box, h / 2, h / 2, pill)
            canvas.drawText(l.text, cx, cy - (text.ascent() + text.descent()) / 2, text)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragged = false
                current = Line()
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> current?.let { line ->
                if (!dragged && (abs(event.x - downX) > slop || abs(event.y - downY) > slop)) {
                    dragged = true
                    add(line, downX, downY)
                    lines += line
                }
                if (dragged) { add(line, event.x, event.y); invalidate() }
            }
            MotionEvent.ACTION_UP -> {
                if (dragged) {
                    steps += true
                    onChange?.invoke()
                } else if (picture.contains(event.x, event.y)) {
                    onSpot((event.x - picture.left) / picture.width(), (event.y - picture.top) / picture.height())
                }
                current = null
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragged) lines.remove(current)
                current = null
                invalidate()
            }
        }
        return true
    }

    private fun add(line: Line, x: Float, y: Float) {
        line.xs.add(((x - picture.left) / picture.width()).coerceIn(0f, 1f))
        line.ys.add(((y - picture.top) / picture.height()).coerceIn(0f, 1f))
    }

    fun addLabel(x: Float, y: Float, label: String) {
        if (label.isBlank()) return
        labels += T3Label(x.toDouble().coerceIn(0.0, 1.0), y.toDouble().coerceIn(0.0, 1.0), label.trim())
        steps += false
        onChange?.invoke()
        invalidate()
    }

    fun undo() {
        if (steps.isEmpty()) return
        if (steps.removeAt(steps.lastIndex)) lines.removeAt(lines.lastIndex) else labels.removeAt(labels.lastIndex)
        onChange?.invoke()
        invalidate()
    }

    /** What was drawn, with the picture it was drawn on ([mockupId]): the strokes on a copy of it as a PNG under the 2 MB the server takes */
    fun result(mockupId: String?, done: (DrawingDraft) -> Unit) {
        val strokes = lines.map { Stroke(it.xs.toFloatArray(), it.ys.toFloatArray()) }
        val kept = labels.toList()
        if (strokes.isEmpty() && kept.isEmpty()) return done(DrawingDraft(mockupId, emptyList(), emptyList(), null))
        // Encoding a large picture takes a while: off the main thread, then back
        val base = bitmap
        kotlin.concurrent.thread(name = "t3-draw") {
            val png = compose(base, strokes)
            post { done(DrawingDraft(mockupId, strokes, kept, png)) }
        }
    }

    private companion object {
        const val MAX_BYTES = 2_000_000

        fun path(line: Line, left: Float, top: Float, w: Float, h: Float): Path = Path().apply {
            if (line.xs.isEmpty()) return@apply
            moveTo(left + line.xs[0] * w, top + line.ys[0] * h)
            if (line.xs.size == 1) lineTo(left + line.xs[0] * w + 0.1f, top + line.ys[0] * h)
            for (i in 1 until line.xs.size) lineTo(left + line.xs[i] * w, top + line.ys[i] * h)
        }

        /** [base] with [strokes] drawn on, as PNG bytes; made smaller until it fits what can be sent */
        fun compose(base: Bitmap, strokes: List<Stroke>): ByteArray {
            var scale = 1f
            while (true) {
                val w = (base.width * scale).toInt().coerceAtLeast(1)
                val h = (base.height * scale).toInt().coerceAtLeast(1)
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(out)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(base, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = QuizStyle.AMBER
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    strokeWidth = maxOf(4f, w * 0.008f)
                }
                strokes.forEach { s ->
                    val line = Line().apply { s.xs.forEach { xs.add(it) }; s.ys.forEach { ys.add(it) } }
                    canvas.drawPath(path(line, 0f, 0f, w.toFloat(), h.toFloat()), paint)
                }
                val bytes = ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                out.recycle()
                if (bytes.size <= MAX_BYTES || w <= 64) return bytes
                scale *= 0.75f
            }
        }
    }
}

/** The drawing page: the mockup to draw on, and tiles under it for Undo and Done */
internal class DrawOverlay(
    context: Context,
    bitmap: Bitmap,
    initial: DrawingDraft?,
    private val mockupId: String?,
    private val onDone: (DrawingDraft) -> Unit,
) : LinearLayout(context) {

    private lateinit var canvas: DrawView
    private lateinit var grid: TileGrid
    private var finishing = false

    init {
        orientation = VERTICAL
        setBackgroundColor(context.getColorFromAttr(R.attr.primaryInverseColor))
        isClickable = true
        isFocusable = true
        canvas = DrawView(context, bitmap, initial) { x, y ->
            QuizSheets.askText(context, context.getString(R.string.t3q_label), "", context.getString(R.string.t3q_add)) { canvas.addLabel(x, y, it) }
        }
        grid = TileGrid(context, listOf(
            Tile(context.getString(R.string.undo), keepOpen = true, faded = { canvas.isEmpty }) { canvas.undo() },
            Tile(context.getString(R.string.done), selected = { true }) {
                if (!finishing) {
                    finishing = true
                    canvas.result(mockupId) { onDone(it) }
                }
            },
        )) { }
        canvas.onChange = { grid.refresh() }
        addView(canvas, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(grid, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(12.dpToPx(), 8.dpToPx(), 12.dpToPx(), 30.dpToPx())
        })
    }
}
