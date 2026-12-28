package app.olauncher.ui.t3ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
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
internal class ReplySuggestionsView(context: Context, words: List<String>, ink: Int, onTap: (String) -> Unit, onHold: (String) -> Unit) : ViewGroup(context) {

    private var fits = 0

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
        includeFontPadding = false
        minimumWidth = LEAST_DP.dpToPx()
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), outline(ink, PRESSED_LINE_ALPHA, ColorUtils.setAlphaComponent(ink, PRESSED_FILL_ALPHA)))
            addState(intArrayOf(), outline(ink, LINE_ALPHA, Color.TRANSPARENT))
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
            cornerRadius = PILL_DP.dpToPx().toFloat()
            color = ColorStateList.valueOf(fill)
            setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, line))
        }
        val down = (TOUCH_DP - PILL_DP).dpToPx() / 2
        return InsetDrawable(shape, HALF_GAP_DP.dpToPx(), down, HALF_GAP_DP.dpToPx(), down)
    }

    private fun pills() = (0 until childCount).map { getChildAt(it) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wide = MeasureSpec.getSize(widthMeasureSpec)
        val tall = TOUCH_DP.dpToPx()
        val any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        pills().forEach { it.measure(any, MeasureSpec.makeMeasureSpec(tall, MeasureSpec.EXACTLY)) }
        fits = T3ReplySuggestions.fit(pills().map { it.measuredWidth }, wide + 2 * HALF_GAP_DP.dpToPx(), 0)
        setMeasuredDimension(wide, if (fits == 0) 0 else tall)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var x = -HALF_GAP_DP.dpToPx()
        pills().forEachIndexed { i, pill ->
            val shown = i < fits
            pill.importantForAccessibility = if (shown) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_NO
            if (shown) {
                pill.layout(x, 0, x + pill.measuredWidth, pill.measuredHeight)
                x += pill.measuredWidth
            } else pill.layout(0, 0, 0, 0)
        }
    }

    companion object {
        const val TOUCH_DP = 46
        const val PILL_DP = 28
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
