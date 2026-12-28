package app.olauncher.ui.t3quiz

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import app.olauncher.ui.Style
import app.olauncher.ui.t3ui.T3Colors
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.T3Label
import java.io.ByteArrayOutputStream
import kotlin.math.abs

internal class DrawView(context: Context, private val bitmap: Bitmap, initial: DrawingDraft?, private val free: Boolean = false, private val onSpot: (Float, Float) -> Unit = { _, _ -> }) : View(context) {

    private class Line(val color: Int) {
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
    }

    private val lines = ArrayList<Line>()
    private val labels = ArrayList<T3Label>()

    private class Note(val text: String, val color: Int, var x: Float, var y: Float)

    private val notes = ArrayList<Note>()
    private var moving: Note? = null
    private var lastX = 0f
    private var lastY = 0f
    private var composing = false

    var color: Int = QuizStyle.AMBER

    private val steps = ArrayList<Boolean>()
    private var current: Line? = null
    private var downX = 0f
    private var downY = 0f
    private var dragged = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val picture = RectF()

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = QuizStyle.AMBER }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = QuizStyle.ON_AMBER
        textSize = 14.dpToPx().toFloat()
        textAlign = Paint.Align.CENTER
    }

    var onChange: (() -> Unit)? = null

    val isEmpty get() = steps.isEmpty()

    init {
        initial?.strokes?.forEach { s ->
            lines += Line(QuizStyle.AMBER).apply { s.xs.forEach { xs.add(it) }; s.ys.forEach { ys.add(it) } }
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
        drawLines(canvas, lines, picture, strokePaint)
        drawNotes(canvas, notes, picture)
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
                lastX = event.x
                lastY = event.y
                moving = if (composing) null else notes.lastOrNull { box(it, picture).apply { inset(-12.dpToPx().toFloat(), -12.dpToPx().toFloat()) }.contains(event.x, event.y) }
                current = if (moving == null && !composing) Line(color) else null
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> moving?.let { note ->
                note.x = (note.x + (event.x - lastX) / picture.width()).coerceIn(0f, 1f)
                note.y = (note.y + (event.y - lastY) / picture.height()).coerceIn(0f, 1f)
                lastX = event.x
                lastY = event.y
                invalidate()
            } ?: current?.let { line ->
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
                } else if (moving == null && !free && picture.contains(event.x, event.y)) {
                    onSpot((event.x - picture.left) / picture.width(), (event.y - picture.top) / picture.height())
                }
                current = null
                moving = null
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragged) lines.remove(current)
                current = null
                moving = null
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

    fun addNote(words: String) {
        if (words.isBlank()) return
        notes += Note(words.trim(), color, 0.5f, 0.5f)
        steps += false
        onChange?.invoke()
        invalidate()
    }

    fun undo() {
        if (steps.isEmpty()) return
        if (steps.removeAt(steps.lastIndex)) lines.removeAt(lines.lastIndex) else if (free) notes.removeAt(notes.lastIndex) else labels.removeAt(labels.lastIndex)
        onChange?.invoke()
        invalidate()
    }

    fun result(mockupId: String?, done: (DrawingDraft) -> Unit) {
        val strokes = lines.map { Stroke(it.xs.toFloatArray(), it.ys.toFloatArray()) }
        val kept = labels.toList()
        if (strokes.isEmpty() && kept.isEmpty()) return done(DrawingDraft(mockupId, emptyList(), emptyList(), null))
        val base = bitmap
        kotlin.concurrent.thread(name = "t3-draw") {
            val png = compose(base, strokes)
            post { done(DrawingDraft(mockupId, strokes, kept, png)) }
        }
    }

    fun picture(done: (ByteArray?) -> Unit) {
        if (isEmpty) return done(null)
        composing = true
        val base = bitmap
        val drawn = lines.toList()
        val said = notes.toList()
        kotlin.concurrent.thread(name = "t3-draw") {
            val bytes = runCatching {
                val out = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(out)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(base, 0f, 0f, null)
                val whole = RectF(0f, 0f, base.width.toFloat(), base.height.toFloat())
                drawLines(canvas, drawn, whole, Paint(strokePaint).apply { strokeWidth = maxOf(4f, whole.width() * 0.012f) })
                drawNotes(canvas, said, whole)
                ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray().also { out.recycle() }
            }.getOrNull()
            post {
                composing = false
                done(bytes)
            }
        }
    }

    private companion object {
        const val MAX_BYTES = 2_000_000
        const val NOTE_SIZE = 0.075f
        const val NOTE_WIDE = 0.9f

        fun drawLines(canvas: Canvas, lines: List<Line>, on: RectF, paint: Paint) = lines.forEach { line ->
            paint.color = line.color
            canvas.drawPath(path(line, on.left, on.top, on.width(), on.height()), paint)
        }

        fun layout(note: Note, wide: Float): StaticLayout {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = note.color
                textSize = wide * NOTE_SIZE
                typeface = Typeface.DEFAULT_BOLD
            }
            val width = minOf(Layout.getDesiredWidth(note.text, paint), wide * NOTE_WIDE).toInt() + 1
            return StaticLayout.Builder.obtain(note.text, 0, note.text.length, paint, width).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        }

        fun box(note: Note, on: RectF): RectF {
            val text = layout(note, on.width())
            val x = on.left + note.x * on.width()
            val y = on.top + note.y * on.height()
            return RectF(x - text.width / 2f, y - text.height / 2f, x + text.width / 2f, y + text.height / 2f)
        }

        fun drawNotes(canvas: Canvas, notes: List<Note>, on: RectF) = notes.forEach { note ->
            val at = box(note, on)
            canvas.save()
            canvas.translate(at.left, at.top)
            layout(note, on.width()).draw(canvas)
            canvas.restore()
        }

        fun path(line: Line, left: Float, top: Float, w: Float, h: Float): Path = Path().apply {
            if (line.xs.isEmpty()) return@apply
            moveTo(left + line.xs[0] * w, top + line.ys[0] * h)
            if (line.xs.size == 1) lineTo(left + line.xs[0] * w + 0.1f, top + line.ys[0] * h)
            for (i in 1 until line.xs.size) lineTo(left + line.xs[i] * w, top + line.ys[i] * h)
        }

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
                    val line = Line(QuizStyle.AMBER).apply { s.xs.forEach { xs.add(it) }; s.ys.forEach { ys.add(it) } }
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

internal class SketchPage(context: Context, bitmap: Bitmap, private val onDone: (ByteArray?) -> Unit) : LinearLayout(context) {

    private val canvas = DrawView(context, bitmap, null, free = true)
    private val dots = ArrayList<Pair<Int, View>>()
    private val undo = button(R.string.undo) { canvas.undo() }
    private var finishing = false

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.BLACK)
        canvas.color = COLORS.first()
        canvas.onChange = { undo.alpha = if (canvas.isEmpty) 0.4f else 1f }
        undo.alpha = 0.4f
        addView(canvas, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            COLORS.forEachIndexed { i, c ->
                val dot = View(context).apply {
                    contentDescription = context.getString(NAMES[i])
                    setOnClickListener { pick(c) }
                }
                dots += c to dot
                addView(dot, LayoutParams(44.dpToPx(), 44.dpToPx()).apply { if (i > 0) marginStart = 4.dpToPx() })
            }
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 6.dpToPx() })
        val buttons = listOf(
            undo,
            button(R.string.t3s_draw_text) {
                QuizSheets.askText(context, context.getString(R.string.t3s_draw_text), "", context.getString(R.string.t3q_add)) { canvas.addNote(it) }
            },
            button(R.string.done, main = true) { finish() },
        )
        addView(LinearLayout(context).apply {
            buttons.forEachIndexed { i, b -> addView(b, LayoutParams(0, 44.dpToPx(), 1f).apply { if (i > 0) marginStart = 8.dpToPx() }) }
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(10.dpToPx(), 6.dpToPx(), 10.dpToPx(), 0) })
        pick(COLORS.first())
    }

    fun finish() {
        if (finishing) return
        finishing = true
        canvas.picture(onDone)
    }

    private fun pick(color: Int) {
        canvas.color = color
        dots.forEach { (c, dot) ->
            val fill = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c); if (c != color) setStroke(1.dpToPx(), 0xFF555555.toInt()) }
            val ring = GradientDrawable().apply { shape = GradientDrawable.OVAL; if (c == color) setStroke(2.dpToPx(), Color.WHITE) }
            dot.background = LayerDrawable(arrayOf(ring, fill)).apply {
                setLayerInset(0, 4.dpToPx(), 4.dpToPx(), 4.dpToPx(), 4.dpToPx())
                setLayerInset(1, 8.dpToPx(), 8.dpToPx(), 8.dpToPx(), 8.dpToPx())
            }
        }
    }

    private fun button(label: Int, main: Boolean = false, onTap: () -> Unit) = TextView(context, null, 0, R.style.TextSmall).apply {
        setText(label)
        textSize = Style.TEXT_BODY
        gravity = Gravity.CENTER
        setShadowLayer(0f, 0f, 0f, 0)
        setTextColor(if (main) T3Colors.ON_AMBER else Style.INK_ON_DARK)
        background = GradientDrawable().apply { cornerRadius = 12.dpToPx().toFloat(); setColor(if (main) T3Colors.AMBER else T3Colors.CIRCLE) }
        setOnClickListener { onTap() }
    }

    private companion object {
        val COLORS = listOf(0xFFE53935.toInt(), 0xFFFFD600.toInt(), 0xFF2979FF.toInt(), Color.WHITE)
        val NAMES = listOf(R.string.t3s_red, R.string.t3s_yellow, R.string.t3s_blue, R.string.t3s_white)
    }
}
