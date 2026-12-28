package app.olauncher.ui.t3ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.t3.CardArt
import app.olauncher.ui.Style

internal object CardStrip {

    private const val HIGH_DP = 30
    const val TOUCH_DP = 44
    const val RADIUS_DP = 16

    fun high(context: Context): Int {
        val letters = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, Style.TEXT_SMALL, context.resources.displayMetrics)
        return maxOf(HIGH_DP.dpToPx(), (letters * 1.35f).toInt() + 4.dpToPx())
    }

    fun box(context: Context, fill: Int): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = RADIUS_DP.dpToPx().toFloat()
            setColor(fill)
        }
        clipToOutline = true
    }

    fun words(context: Context, value: CharSequence, size: Float, color: Int, bold: Boolean = false) = TextView(context, null, 0, R.style.TextSmall).apply {
        text = value
        textSize = size
        setTextColor(color)
        setShadowLayer(0f, 0f, 0f, 0)
        if (bold) typeface = Typeface.create(typeface, Typeface.BOLD)
    }

    class Strip(val view: FrameLayout, val count: TextView)

    fun strip(context: Context, art: CardArt, icon: String, word: String, ink: Int, fill: Int, done: Int = 0, doneFill: Int = Color.TRANSPARENT, arrow: Boolean = false): Strip {
        val view = FrameLayout(context).apply { setBackgroundColor(fill) }
        if (done > 0) view.addView(LinearLayout(context).apply {
            weightSum = 100f
            addView(View(context).apply { setBackgroundColor(doneFill) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, done.coerceAtMost(100).toFloat()))
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12.dpToPx(), 0, 12.dpToPx(), 0)
        }
        val side = 11.dpToPx()
        row.addView(CardPixels.icon(context, art, icon, ink), LinearLayout.LayoutParams(side, side))
        row.addView(words(context, word, Style.TEXT_SMALL, ink, bold = true).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 8.dpToPx() })
        val count = words(context, "", Style.TEXT_SMALL, ink, bold = true)
        row.addView(count, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = 8.dpToPx() })
        if (arrow) row.addView(CardPixels.icon(context, art, "fold", ink), LinearLayout.LayoutParams(side, side).apply { marginStart = 8.dpToPx() })
        view.addView(row, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return Strip(view, count)
    }
}
