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

    fun fitIn(width: Float) {
        measuring.set(paint)
        val words = text.toString()
        val widthAt = { text: String, at: Float ->
            measuring.textSize = at
            ceil(measuring.measureText(text)) + 1f
        }
        val size = TitleFit.value(words, width, full, widthAt)
        if (size != textSize) super.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        val most = if (widthAt(words, size) <= width) Int.MAX_VALUE else width.toInt() + compoundPaddingLeft + compoundPaddingRight
        if (most != maxWidth) maxWidth = most
        if (ellipsize == null) ellipsize = TextUtils.TruncateAt.END
    }
}

internal class FlatRow(context: Context, private val layered: Boolean = false) : LinearLayout(context) {

    private var name: TitleText? = null
    private var fitting = false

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
            if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) fitValue(name, widthMeasureSpec, heightMeasureSpec)
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        } finally {
            fitting = false
        }
    }

    private fun fitValue(name: TitleText, widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val shown = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != View.GONE }
        val value = shown.firstNotNullOfOrNull { v -> (v as? FlatTextView)?.takeIf { it.maxLines == 1 } } ?: return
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
        if (room > 0) value.fitIn(TitleFit.beside(room.toFloat(), name.fullWidth()))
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
