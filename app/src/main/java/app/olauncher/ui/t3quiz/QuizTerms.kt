package app.olauncher.ui.t3quiz

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Outline
import android.graphics.Paint
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.t3.T3Explain
import app.olauncher.t3.T3Explanation
import kotlin.math.abs
import kotlin.math.ceil

internal object QuizTerms {

    class TermSpan(val explanation: T3Explanation)

    fun mark(text: CharSequence, explanations: List<T3Explanation>): CharSequence {
        if (explanations.isEmpty() || text.isEmpty()) return text
        val parts = T3Explain.split(text.toString(), explanations)
        if (parts.none { it is T3Explain.Part.Term }) return text
        val out = SpannableStringBuilder(text)
        var at = 0
        for (p in parts) {
            if (p is T3Explain.Part.Term) out.setSpan(TermSpan(p.explanation), at, at + p.text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            at += p.text.length
        }
        return out
    }

    private fun spans(text: CharSequence): Array<TermSpan> =
        (text as? Spanned)?.getSpans(0, text.length, TermSpan::class.java) ?: emptyArray()

    private fun visibleEnd(layout: Layout, line: Int): Int {
        val ellipsis = layout.getEllipsisCount(line)
        return if (ellipsis > 0) layout.getLineStart(line) + layout.getEllipsisStart(line) else layout.getLineEnd(line)
    }

    private inline fun eachPiece(layout: Layout, text: CharSequence, block: (TermSpan, Int, Float, Float) -> Unit) {
        val s = text as? Spanned ?: return
        for (span in spans(text)) {
            val start = s.getSpanStart(span)
            val end = s.getSpanEnd(span)
            val first = layout.getLineForOffset(start)
            val last = layout.getLineForOffset(end)
            for (line in first..last) {
                if (line >= layout.lineCount) break
                val from = maxOf(start, layout.getLineStart(line))
                val to = minOf(end, visibleEnd(layout, line))
                if (to <= from) continue
                val x1 = layout.getPrimaryHorizontal(from)
                val x2 = if (to >= layout.getLineEnd(line)) layout.getLineRight(line) else layout.getPrimaryHorizontal(to)
                block(span, line, minOf(x1, x2), maxOf(x1, x2))
            }
        }
    }

    fun underlinePaint(context: Context, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * context.resources.displayMetrics.density
        val d = context.resources.displayMetrics.density
        pathEffect = DashPathEffect(floatArrayOf(2f * d, 2.5f * d), 0f)
        this.color = color
    }

    fun drawUnderlines(canvas: Canvas, layout: Layout, text: CharSequence, paint: Paint, gap: Float) {
        eachPiece(layout, text) { _, line, x1, x2 ->
            val y = layout.getLineBaseline(line) + gap
            canvas.drawLine(x1, y, x2, y, paint)
        }
    }

    fun termAt(layout: Layout, text: CharSequence, x: Float, y: Float, slop: Float): T3Explanation? {
        if (y < 0 || y > layout.height) return null
        val line = layout.getLineForVertical(y.toInt())
        var hit: T3Explanation? = null
        eachPiece(layout, text) { span, l, x1, x2 ->
            if (hit == null && l == line && x >= x1 - slop && x <= x2 + slop) hit = span.explanation
        }
        return hit
    }

    class TermTouch(context: Context) {
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private val tapSlop = 4.dpToPx().toFloat()
        private var pressed: T3Explanation? = null
        private var downX = 0f
        private var downY = 0f

        fun onTouch(event: MotionEvent, find: (Float, Float, Float) -> T3Explanation?, onTerm: ((T3Explanation) -> Unit)?): Boolean {
            if (onTerm == null) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressed = find(event.x, event.y, tapSlop)
                    downX = event.x
                    downY = event.y
                    return pressed != null
                }
                MotionEvent.ACTION_MOVE -> {
                    if (pressed == null) return false
                    if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) pressed = null
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val term = pressed ?: return false
                    pressed = null
                    onTerm(term)
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    val had = pressed != null
                    pressed = null
                    return had
                }
            }
            return pressed != null
        }
    }
}

@SuppressLint("ViewConstructor")
internal class TermTextView(context: Context, styleRes: Int) : TextView(context, null, 0, styleRes) {
    var onTerm: ((T3Explanation) -> Unit)? = null
    private val touch = QuizTerms.TermTouch(context)
    private var line: Paint? = null
    private var lineColor = 0

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val l = layout ?: return
        val t = text ?: return
        if (t !is Spanned) return
        val color = currentTextColor
        val p = line?.takeIf { lineColor == color } ?: QuizTerms.underlinePaint(context, color).also { line = it; lineColor = color }
        canvas.save()
        canvas.translate(totalPaddingLeft.toFloat(), totalPaddingTop.toFloat())
        QuizTerms.drawUnderlines(canvas, l, t, p, 3f * resources.displayMetrics.density)
        canvas.restore()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val find = { x: Float, y: Float, slop: Float ->
            layout?.let { QuizTerms.termAt(it, text, x - totalPaddingLeft + scrollX, y - totalPaddingTop + scrollY, slop) }
        }
        if (touch.onTouch(event, find, onTerm)) return true
        return super.onTouchEvent(event)
    }
}

internal class QuestionText(context: Context) : FrameLayout(context) {
    var onTerm: ((T3Explanation) -> Unit)? = null
    var onPicture: (() -> Unit)? = null

    private val paint = TextPaint(TextView(context, null, 0, R.style.TextSmall).paint).apply { isAntiAlias = true }
    private val thumb = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, 6.dpToPx().toFloat())
        }
        visibility = GONE
        setOnClickListener { onPicture?.invoke() }
    }
    private val touch = QuizTerms.TermTouch(context)
    private var line: Paint? = null
    private var lineColor = 0
    private var bitmap: Bitmap? = null
    private var built: StaticLayout? = null
    private var builtFor = -1

    var text: CharSequence = ""
        set(value) {
            if (field === value) return
            field = value
            contentDescription = value.toString()
            rebuild()
        }

    var maxLines = Int.MAX_VALUE
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }

    val layout: Layout? get() = built

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = true
        addView(thumb, LayoutParams(0, 0))
    }

    fun setTextSize(sp: Float) {
        paint.textSize = sp * resources.displayMetrics.scaledDensity
        rebuild()
    }

    fun setTextColor(color: Int) {
        paint.color = color
        invalidate()
    }

    fun setPicture(b: Bitmap?) {
        if (b === bitmap) return
        bitmap = b
        thumb.setImageBitmap(b)
        thumb.visibility = if (b == null) GONE else VISIBLE
        rebuild()
    }

    private fun rebuild() {
        built = null
        builtFor = -1
        requestLayout()
        invalidate()
    }

    private fun thumbSize(): Pair<Int, Int> {
        val b = bitmap ?: return 0 to 0
        val ratio = (b.width.toFloat() / b.height).takeIf { it > 0f && it.isFinite() } ?: 1f
        var w = THUMB_W.dpToPx().toFloat()
        var h = w / ratio
        val cap = THUMB_MAX_H.dpToPx().toFloat()
        if (h > cap) { h = cap; w = h * ratio }
        return w.toInt().coerceAtLeast(1) to h.toInt().coerceAtLeast(1)
    }

    private fun build(width: Int, cutW: Int, cutH: Int): StaticLayout {
        val t = text
        fun make(lines: Int): StaticLayout {
            val right = if (lines > 0) IntArray(lines + 1) { if (it < lines) cutW else 0 } else null
            return StaticLayout.Builder.obtain(t, 0, t.length, paint, width.coerceAtLeast(1))
                .setIncludePad(true)
                .setMaxLines(maxLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setIndents(null, right)
                .build()
        }
        if (cutW == 0) return make(0)
        val fm = paint.getFontMetricsInt(null).coerceAtLeast(1)
        var n = ceil(cutH.toFloat() / fm).toInt().coerceAtLeast(1)
        var l = make(n)
        repeat(4) {
            if (n >= l.lineCount) return l
            val top = l.getLineTop(n)
            when {
                top < cutH -> { n++; l = make(n) }
                n > 1 && l.getLineTop(n - 1) >= cutH -> { n--; l = make(n) }
                else -> return l
            }
        }
        return l
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val inner = width - paddingLeft - paddingRight
        val (tw, th) = thumbSize()
        val gap = GAP.dpToPx()
        val cutW = if (tw > 0) tw + gap else 0
        val cutH = if (th > 0) th + 4.dpToPx() else 0
        if (built == null || builtFor != inner) {
            built = build(inner, cutW, cutH)
            builtFor = inner
        }
        val lp = thumb.layoutParams as LayoutParams
        if (lp.width != tw || lp.height != th) { lp.width = tw; lp.height = th }
        thumb.measure(MeasureSpec.makeMeasureSpec(tw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(th, MeasureSpec.EXACTLY))
        val textH = built?.height ?: 0
        val h = paddingTop + maxOf(textH, if (th > 0) th + THUMB_TOP.dpToPx() else 0) + paddingBottom
        setMeasuredDimension(width, resolveSize(h, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (thumb.visibility == GONE) return
        val x = right - left - paddingRight - thumb.measuredWidth
        val y = paddingTop + THUMB_TOP.dpToPx()
        thumb.layout(x, y, x + thumb.measuredWidth, y + thumb.measuredHeight)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val l = built ?: return
        canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        l.draw(canvas)
        val t = text
        if (t is Spanned) {
            val p = line?.takeIf { lineColor == paint.color } ?: QuizTerms.underlinePaint(context, paint.color).also { line = it; lineColor = paint.color }
            QuizTerms.drawUnderlines(canvas, l, t, p, 3f * resources.displayMetrics.density)
        }
        canvas.restore()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val find = { x: Float, y: Float, slop: Float ->
            built?.let { QuizTerms.termAt(it, text, x - paddingLeft, y - paddingTop, slop) }
        }
        if (touch.onTouch(event, find, onTerm)) return true
        return super.onTouchEvent(event)
    }

    private companion object {
        const val THUMB_W = 60
        const val THUMB_MAX_H = 100
        const val THUMB_TOP = 4
        const val GAP = 10
    }
}
