package app.olauncher.ui

import android.content.Context
import android.text.Layout
import android.text.TextPaint
import android.util.AttributeSet
import android.util.TypedValue
import android.widget.TextView
import app.olauncher.helper.TitleFit
import kotlin.math.ceil

class TitleText @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0, defStyleRes: Int = 0) :
    TextView(context, attrs, defStyleAttr, defStyleRes) {

    private var full = 0f
    var least = TitleFit.READABLE
    var fits = true
    private val measuring = TextPaint()
    private var wideFor: List<Any?>? = null
    private var wide = 0f
    private var fitFor: List<Any?>? = null
    private var fit = 0f

    init {
        isSingleLine = false
        maxLines = Int.MAX_VALUE
        ellipsize = null
        breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        full = textSize
    }

    override fun setTextSize(unit: Int, size: Float) {
        super.setTextSize(unit, size)
        full = textSize
    }

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        requestLayout()
    }

    fun fullWidth(): Float {
        val asked = listOf(text.toString(), full, typeface)
        if (asked == wideFor) return wide
        measuring.set(paint)
        measuring.textSize = full
        wideFor = asked
        wide = ceil(measuring.measureText(text.toString())) + 1f
        return wide
    }

    fun linesIn(width: Float): Int {
        measuring.set(paint)
        return TitleFit.wrapped(text.toString(), width, full * least) { words, at ->
            measuring.textSize = at
            measuring.measureText(words)
        }
    }

    val widestLine: Float
        get() = layout?.let { l -> (0 until l.lineCount).maxOf { l.getLineWidth(it) } } ?: 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val room = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
        if (fits && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && room > 0 && full > 0f) {
            val asked = listOf(text.toString(), room, full, least, typeface)
            if (asked != fitFor) {
                measuring.set(paint)
                fit = TitleFit.fit(text.toString(), room - 1f, full, least) { words, at ->
                    measuring.textSize = at
                    ceil(measuring.measureText(words))
                }
                fitFor = asked
            }
            if (fit != textSize) super.setTextSize(TypedValue.COMPLEX_UNIT_PX, fit)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
