package app.olauncher.ui.t3ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.ui.StatIcons
import app.olauncher.ui.Style

@SuppressLint("ViewConstructor")
internal class QuoteStrip(context: Context, lines: Int, onRemove: (() -> Unit)? = null) : LinearLayout(context) {

    private val bar = View(context)
    private val words = TextView(context, null, 0, R.style.TextSmall)
    private val remove = onRemove?.let { ImageView(context) }
    private var look: Pair<Int, Int>? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        words.apply {
            textSize = Style.TEXT_SMALL
            maxLines = lines
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(0f, 0f, 0f, 0)
            setPadding(10.dpToPx(), 0, 0, 0)
        }
        addView(bar, LayoutParams(3.dpToPx(), ViewGroup.LayoutParams.MATCH_PARENT).apply {
            if (onRemove != null) setMargins(0, 10.dpToPx(), 0, 10.dpToPx())
        })
        addView(words, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        remove?.let { x ->
            x.contentDescription = context.getString(R.string.remove)
            x.scaleType = ImageView.ScaleType.CENTER
            x.setOnClickListener { onRemove?.invoke() }
            addView(x, LayoutParams(TOUCH_DP.dpToPx(), TOUCH_DP.dpToPx()))
        }
    }

    fun dress(ink: Int, accent: Int) {
        if (look == ink to accent) return
        look = ink to accent
        bar.background = GradientDrawable().apply {
            cornerRadius = 2.dpToPx().toFloat()
            setColor(accent)
        }
        words.setTextColor(ColorUtils.setAlphaComponent(ink, 190))
        remove?.setImageDrawable(StatIcons.drawable(ComposeBar.CLEAR, ColorUtils.setAlphaComponent(ink, 170), 14.dpToPx(), liftDark = false))
    }

    fun show(quote: String) {
        if (words.text.toString() != quote) words.text = quote
        visibility = if (quote.isBlank()) View.GONE else View.VISIBLE
    }

    private companion object {
        const val TOUCH_DP = 40
    }
}
