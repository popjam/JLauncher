package app.olauncher.ui

import android.content.Context
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.olauncher.helper.Lists
import app.olauncher.helper.TitleFit
import kotlin.math.ceil

internal class FlatTextView(context: Context, defStyleRes: Int) : TextView(context, null, 0, defStyleRes) {

    private var full = textSize
    private val measuring = TextPaint()

    override fun hasOverlappingRendering() = false

    override fun setTextSize(unit: Int, size: Float) {
        super.setTextSize(unit, size)
        full = textSize
    }

    fun fitIn(width: Float): Boolean {
        measuring.set(paint)
        val words = text.toString()
        val widthAt = { text: String, at: Float ->
            measuring.textSize = at
            ceil(measuring.measureText(text)) + 1f
        }
        val size = TitleFit.value(words, width, full, widthAt)
        if (size != textSize) super.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        val whole = widthAt(words, size) <= width
        val most = if (whole) Int.MAX_VALUE else width.toInt() + compoundPaddingLeft + compoundPaddingRight
        if (most != maxWidth) maxWidth = most
        if (ellipsize == null) ellipsize = TextUtils.TruncateAt.END
        return whole
    }
}

internal class FlatRow(context: Context, private val layered: Boolean = false) : LinearLayout(context) {

    private var name: TitleText? = null
    private var fitting = false
    private var under: TextView? = null
    var stacks = false

    override fun hasOverlappingRendering() = layered

    fun fit(name: TextView) {
        this.name = name as? TitleText ?: return
        isBaselineAligned = false
    }

    override fun requestLayout() {
        if (!fitting) super.requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val name = name ?: return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        fitting = true
        try {
            under = if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) fitValue(name, widthMeasureSpec, heightMeasureSpec) else null
            val value = under
            if (value == null) super.onMeasure(widthMeasureSpec, heightMeasureSpec) else measureUnder(value, widthMeasureSpec, heightMeasureSpec)
        } finally {
            fitting = false
        }
    }

    private fun measureUnder(value: TextView, widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val params = value.layoutParams
        val width = params.width
        params.width = 0
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        params.width = width
        value.measure(MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(measuredWidth, measuredHeight + value.measuredHeight)
    }

    private fun column(name: View): View = generateSequence(name) { v -> (v.parent as? View)?.takeIf { it !== this } }.last()

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val value = under
        val name = name
        if (value == null || name == null) return super.onLayout(changed, l, t, r, b)
        super.onLayout(changed, l, t, r, b - value.measuredHeight)
        val column = column(name)
        val start = column.left + (if (column === name) name.compoundPaddingLeft else column.paddingLeft + name.compoundPaddingLeft) - value.compoundPaddingLeft
        val top = column.bottom - if (column === name) 0 else column.paddingBottom
        value.layout(start, top, start + value.measuredWidth, top + value.measuredHeight)
    }

    private fun fitValue(name: TitleText, widthMeasureSpec: Int, heightMeasureSpec: Int): TextView? {
        val shown = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != View.GONE }
        val value = shown.firstNotNullOfOrNull { v -> (v as? FlatTextView)?.takeIf { it.maxLines == 1 } } ?: return null
        var room = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        shown.forEach { v ->
            val params = v.layoutParams as MarginLayoutParams
            room -= params.leftMargin + params.rightMargin
            room -= when {
                v === value -> value.compoundPaddingLeft + value.compoundPaddingRight
                v === name -> name.compoundPaddingLeft + name.compoundPaddingRight
                v === name.parent -> v.paddingLeft + v.paddingRight + name.compoundPaddingLeft + name.compoundPaddingRight
                params.width >= 0 -> params.width
                else -> {
                    measureChildWithMargins(v, widthMeasureSpec, 0, heightMeasureSpec, 0)
                    v.measuredWidth
                }
            }
        }
        if (room <= 0) return null
        val whole = value.fitIn(TitleFit.beside(room.toFloat(), name.fullWidth()))
        if (!stacks || value.text.isEmpty() || value !== shown.last()) return null
        val besideIt = room - value.paint.measureText(value.text.toString())
        if (whole && (!name.fits || name.linesIn(besideIt) <= TitleFit.BESIDE_LINES)) return null
        value.fitIn(room.toFloat())
        return value
    }
}

internal fun rowName(context: Context, defStyleRes: Int, lines: Int = 1): TextView =
    if (Lists.on(context)) TitleText(context, null, 0, defStyleRes).apply { least = TitleFit.ROW_READABLE }
    else TextView(context, null, 0, defStyleRes).apply {
        if (lines == 1) isSingleLine = true else maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
    }

private const val PREVIEW = 160

internal fun TextView.wrapped() {
    isSingleLine = false
    (this as? TitleText)?.fits = false
    maxLines = if (this is TitleText && text.length <= PREVIEW) Int.MAX_VALUE else 4
    ellipsize = TextUtils.TruncateAt.END
}
