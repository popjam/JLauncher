package app.olauncher.ui.t3ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.t3.T3ReplySuggestions

@SuppressLint("ViewConstructor")
internal class ReplySuggestionsView(context: Context, words: List<String>, ink: Int, onTap: (String) -> Unit, onHold: (String) -> Unit,
                                   private val behind: Int = Color.TRANSPARENT) : ViewGroup(context) {

    private val letters = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SP, context.resources.displayMetrics)
    private val high = maxOf(PILL_DP.dpToPx(), (letters * 1.3f).toInt() + 8.dpToPx())
    private val touch = maxOf(TOUCH_DP.dpToPx(), high + 4.dpToPx())
    private val larger = high > PILL_DP.dpToPx()
    private var rows = emptyList<Int>()

    val spare get() = touch - high

    init {
        words.forEach { addView(pill(it, ink, onTap, onHold)) }
    }

    private fun pill(words: String, ink: Int, onTap: (String) -> Unit, onHold: (String) -> Unit) = TextView(context, null, 0, R.style.TextSmall).apply {
        text = words
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(ColorUtils.setAlphaComponent(ink, WORDS_ALPHA))
        setShadowLayer(0f, 0f, 0f, 0)
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
        minimumWidth = LEAST_DP.dpToPx()
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), outline(ink, PRESSED_LINE_ALPHA, ColorUtils.setAlphaComponent(ink, PRESSED_FILL_ALPHA)))
            addState(intArrayOf(), outline(ink, LINE_ALPHA, behind))
        }
        setPadding((HALF_GAP_DP + SIDE_DP).dpToPx(), 0, (HALF_GAP_DP + SIDE_DP).dpToPx(), 0)
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onTap(words)
        }
        setOnLongClickListener {
            onHold(words)
            true
        }
    }

    private fun outline(ink: Int, line: Int, fill: Int): InsetDrawable {
        val shape = GradientDrawable().apply {
            cornerRadius = high.toFloat()
            color = ColorStateList.valueOf(fill)
            setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, line))
        }
        val down = spare / 2
        return InsetDrawable(shape, HALF_GAP_DP.dpToPx(), down, HALF_GAP_DP.dpToPx(), down)
    }

    private fun pills() = (0 until childCount).map { getChildAt(it) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wide = MeasureSpec.getSize(widthMeasureSpec)
        val room = wide + 2 * HALF_GAP_DP.dpToPx()
        val width = MeasureSpec.makeMeasureSpec(if (larger) room else 0, if (larger) MeasureSpec.AT_MOST else MeasureSpec.UNSPECIFIED)
        pills().forEach { it.measure(width, MeasureSpec.makeMeasureSpec(touch, MeasureSpec.EXACTLY)) }
        rows = T3ReplySuggestions.rows(pills().map { it.measuredWidth }, room, if (larger) 2 else 1)
        setMeasuredDimension(wide, rows.size * touch)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val shown = rows.sum()
        pills().forEachIndexed { i, pill ->
            pill.importantForAccessibility = if (i < shown) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_NO
            if (i >= shown) pill.layout(0, 0, 0, 0)
        }
        var next = 0
        rows.forEachIndexed { row, count ->
            var x = -HALF_GAP_DP.dpToPx()
            pills().subList(next, next + count).forEach { pill ->
                pill.layout(x, row * touch, x + pill.measuredWidth, row * touch + pill.measuredHeight)
                x += pill.measuredWidth
            }
            next += count
        }
    }

    companion object {
        private const val TOUCH_DP = 46
        private const val PILL_DP = 28
        private const val HALF_GAP_DP = 3
        private const val SIDE_DP = 8
        private const val LEAST_DP = 68
        private const val TEXT_SP = 11f
        private const val WORDS_ALPHA = 225
        private const val LINE_ALPHA = 110
        private const val PRESSED_LINE_ALPHA = 200
        private const val PRESSED_FILL_ALPHA = 45
    }
}
