package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import androidx.appcompat.widget.AppCompatTextView
import kotlin.math.roundToInt

class HomeAppView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : AppCompatTextView(context, attrs) {

    companion object {
        fun lockedName(name: String, until: Long): CharSequence =
            android.text.SpannableString(name + "  " + app.olauncher.helper.AppLocks.left(until - System.currentTimeMillis())).apply {
                setSpan(android.text.style.RelativeSizeSpan(0.55f), name.length, length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
    }

    data class Row(val icon: String?, val iconColor: Int, val textColor: Int?, val count: String?, val iconScale: Float, val textScale: Float, val tapWhole: Boolean,
                   val indent: Boolean = false)

    var row: Row? = null
        set(value) {
            if (field == value) return
            field = value
            built = null
            requestLayout()
            invalidate()
        }
    var lock: android.graphics.drawable.Drawable? = null
        set(value) {
            if (field == value) return
            field = value
            built = null
            invalidate()
        }
    var side = Gravity.START
        set(value) {
            if (field == value) return
            field = value
            built = null
            invalidate()
        }

    private class Built(val label: Layout, val labelWidth: Float, val textSize: Float, val icon: Float, val gap: Float, val lock: Float, val lockGap: Float,
                        val count: Float, val left: Float, val content: Float)

    private var built: Built? = null
    private val small = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pixels = Paint()

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        built = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (row == null) return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        built = null
        val high = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) ownHeight(row!!) else MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), high)
    }

    private fun ownHeight(row: Row): Int {
        val icon = px(TypedValue.COMPLEX_UNIT_DIP, StatListFragment.ROW_ICON_DP.toFloat()) * row.iconScale
        val text = px(TypedValue.COMPLEX_UNIT_SP, Style.TEXT_TITLE) * row.textScale * 1.2f
        return ceilInt(maxOf(maxOf(icon, text) + 2 * px(TypedValue.COMPLEX_UNIT_DIP, StatListFragment.ROW_PAD_DP.toFloat()), px(TypedValue.COMPLEX_UNIT_DIP, 44f)))
    }

    private fun px(unit: Int, value: Float) = TypedValue.applyDimension(unit, value, resources.displayMetrics)

    fun lockSize(): Int = (textFor(row!!) * 0.8f).toInt()

    private fun textFor(row: Row): Float {
        val wanted = px(TypedValue.COMPLEX_UNIT_SP, Style.TEXT_TITLE) * row.textScale
        val room = height.takeIf { it > 0 } ?: measuredHeight
        return if (room <= 0) wanted else minOf(wanted, (room - px(TypedValue.COMPLEX_UNIT_DIP, 6f)) / 1.2f).coerceAtLeast(1f)
    }

    private fun build(row: Row): Built {
        val size = textFor(row)
        val icon = if (row.icon == null && !row.indent) 0f else minOf(px(TypedValue.COMPLEX_UNIT_DIP, StatListFragment.ROW_ICON_DP.toFloat()) * row.iconScale,
            height - px(TypedValue.COMPLEX_UNIT_DIP, 6f)).coerceAtLeast(0f)
        val gap = if (icon == 0f) 0f else px(TypedValue.COMPLEX_UNIT_DIP, StatListFragment.ROW_GAP_DP.toFloat())
        val lockWide = if (lock == null) 0f else size * 0.8f
        val lockGap = lockWide * 0.6f
        small.textSize = size * Style.TEXT_BODY / Style.TEXT_TITLE
        small.typeface = android.graphics.Typeface.DEFAULT
        val count = row.count?.let { small.measureText(it) + px(TypedValue.COMPLEX_UNIT_DIP, 12f) } ?: 0f
        val edge = px(TypedValue.COMPLEX_UNIT_DIP, StatListFragment.ROW_SIDE_DP.toFloat())
        val shown = text?.takeIf { it.isNotEmpty() } ?: hint ?: ""
        paint.textSize = size
        val room = (width - 2 * edge - icon - gap - lockWide - lockGap - count).coerceAtLeast(1f)
        val label = StaticLayout.Builder.obtain(shown, 0, shown.length, paint, ceilInt(room)).setMaxLines(1).setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false).build()
        val wide = if (label.lineCount == 0) 0f else label.getLineWidth(0)
        val content = icon + gap + lockWide + lockGap + wide
        val left = when (side) {
            Gravity.END -> width - edge - content
            Gravity.CENTER -> minOf((width - content) / 2, width - edge - count - content).coerceAtLeast(edge)
            else -> edge
        }
        return Built(label, wide, size, icon, gap, lockWide, lockGap, count, left, content)
    }

    private fun ceilInt(v: Float) = kotlin.math.ceil(v.toDouble()).toInt()

    private fun ready(row: Row): Built = built ?: build(row).also { built = it }

    override fun onDraw(canvas: Canvas) {
        val row = row ?: return super.onDraw(canvas)
        if (width == 0 || height == 0) return
        val b = ready(row)
        val middle = height / 2f
        val flipped = side == Gravity.END
        val iconLeft = if (flipped) b.left + b.content - b.icon else b.left
        row.icon?.let {
            val cell = b.icon / StatIcons.SIZE
            val wide = (if (cell >= 1.5f) cell.roundToInt().toFloat() else cell) * StatIcons.SIZE
            StatIcons.draw(canvas, it, (iconLeft + (b.icon - wide) / 2).roundToInt().toFloat(), (middle - wide / 2).roundToInt().toFloat(), wide, row.iconColor, pixels, false)
        }
        var x = if (flipped) b.left else b.left + b.icon + b.gap
        lock?.takeIf { !flipped }?.let {
            it.setBounds(x.toInt(), (middle - b.lock / 2).toInt(), (x + b.lock).toInt(), (middle + b.lock / 2).toInt())
            it.draw(canvas)
            x += b.lock + b.lockGap
        }
        val empty = text.isNullOrEmpty()
        paint.textSize = b.textSize
        paint.color = if (empty) currentHintTextColor else ink(row)
        canvas.save()
        canvas.translate(x, middle + b.textSize * 0.355f - b.label.getLineBaseline(0))
        b.label.draw(canvas)
        canvas.restore()
        lock?.takeIf { flipped }?.let {
            val at = x + b.labelWidth + b.lockGap
            it.setBounds(at.toInt(), (middle - b.lock / 2).toInt(), (at + b.lock).toInt(), (middle + b.lock / 2).toInt())
            it.draw(canvas)
        }
        row.count?.let {
            small.textSize = b.textSize * Style.TEXT_BODY / Style.TEXT_TITLE
            small.color = androidx.core.graphics.ColorUtils.setAlphaComponent(ink(row), 140)
            val wide = small.measureText(it)
            val edge = px(TypedValue.COMPLEX_UNIT_DIP, StatListFragment.ROW_SIDE_DP.toFloat())
            val at = if (flipped) edge else width - edge - wide
            canvas.drawText(it, at, middle + small.textSize * 0.355f, small)
        }
    }

    fun inkBoxes(): List<android.graphics.Rect> {
        val row = row ?: return listOf(android.graphics.Rect(paddingLeft, paddingTop, width - paddingRight, height - paddingBottom))
        if (width == 0 || height == 0) return emptyList()
        val b = ready(row)
        val half = maxOf(b.icon, b.textSize) / 2f
        fun box(from: Float, to: Float) = android.graphics.Rect(from.toInt(), (height / 2f - half).toInt(), ceilInt(to), ceilInt(height / 2f + half))
        val edge = px(TypedValue.COMPLEX_UNIT_DIP, StatListFragment.ROW_SIDE_DP.toFloat())
        val count = if (b.count == 0f) null else if (side == Gravity.END) box(edge, edge + b.count) else box(width - edge - b.count, width - edge)
        return listOfNotNull(box(b.left, b.left + b.content), count)
    }

    fun nameSpan(): Pair<Int, Int>? {
        val row = row ?: return null
        if (width == 0 || height == 0) return null
        val b = ready(row)
        val edge = px(TypedValue.COMPLEX_UNIT_DIP, StatListFragment.ROW_SIDE_DP.toFloat())
        return if (side == Gravity.END) edge.toInt() to ceilInt(b.left + b.content - b.icon - b.gap) else (b.left + b.icon + b.gap).toInt() to ceilInt(width - edge)
    }

    fun nameSize(): Float = row?.let { textFor(it) } ?: textSize

    fun ink(row: Row): Int = row.textColor ?: currentTextColor

    private fun onLabel(x: Float): Boolean {
        val row = row ?: return true
        if (width == 0) return true
        val b = ready(row)
        val slack = px(TypedValue.COMPLEX_UNIT_DIP, 14f)
        val from = if (side == Gravity.CENTER) b.left - slack else 0f
        return if (side == Gravity.END) x >= b.left - slack else x in from..(b.left + b.content + slack)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && row?.tapWhole == false && !onLabel(event.x)) return false
        return super.dispatchTouchEvent(event)
    }
}
