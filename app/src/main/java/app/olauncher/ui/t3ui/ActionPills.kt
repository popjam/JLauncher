package app.olauncher.ui.t3ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.t3.T3ChatPill
import app.olauncher.t3.T3PillStyle
import app.olauncher.ui.QuickIcons
import app.olauncher.ui.StatIcons
import app.olauncher.ui.Style
import app.olauncher.ui.T3PageIcons

@SuppressLint("ViewConstructor")
internal class ActionPills(context: Context, private val onTap: (T3ChatPill) -> Unit) : HorizontalScrollView(context) {

    private val row = LinearLayout(context)
    private var drawn: Any? = null

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        isFillViewport = true
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(FADE_DP.dpToPx())
        visibility = GONE
        addView(row, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private var behind = 0

    fun show(pills: List<T3ChatPill>, style: T3PillStyle, ink: Int, accent: Int, fill: Int = 0) {
        behind = fill
        val sig = listOf(pills, style, ink, accent, fill)
        if (sig == drawn) return
        drawn = sig
        visibility = if (pills.isEmpty()) View.GONE else View.VISIBLE
        row.removeAllViews()
        pills.forEachIndexed { i, pill -> row.addView(viewOf(pill, style, ink, accent), params(style, first = i == 0, few = pills.size < FEW)) }
    }

    private fun params(style: T3PillStyle, first: Boolean, few: Boolean) = when (style) {
        T3PillStyle.COLOUR -> if (few) LinearLayout.LayoutParams(FEW_DP.dpToPx(), TOUCH_DP.dpToPx()) else LinearLayout.LayoutParams(0, TOUCH_DP.dpToPx(), 1f)
        T3PillStyle.OUTLINE -> LinearLayout.LayoutParams(OUTLINE_DP.dpToPx(), TOUCH_DP.dpToPx())
    }.apply { if (!first) marginStart = GAP_DP.dpToPx() }

    private fun viewOf(pill: T3ChatPill, style: T3PillStyle, ink: Int, accent: Int) = ImageView(context).apply {
        val coloured = style == T3PillStyle.COLOUR
        val icon = icon(pill)
        minimumWidth = LEAST_DP.dpToPx()
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = context.getString(label(pill))
        setImageDrawable(StatIcons.drawable(icon, if (coloured) HoldMenu.colorOf(icon) else accent, ICON_DP.dpToPx(), liftDark = coloured))
        val shape = GradientDrawable().apply {
            cornerRadius = TOUCH_DP.dpToPx().toFloat()
            if (coloured) setColor(T3Colors.CIRCLE) else if (behind != 0) setColor(behind)
            setStroke(1.dpToPx(), if (coloured) ColorUtils.setAlphaComponent(Style.INK_ON_DARK, 40) else ColorUtils.setAlphaComponent(ink, 110))
        }
        val inset = (TOUCH_DP - (if (coloured) COLOUR_TALL_DP else OUTLINE_TALL_DP)).dpToPx() / 2
        background = InsetDrawable(shape, 0, inset, 0, inset)
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onTap(pill)
        }
    }

    companion object {
        private const val TOUCH_DP = 36
        private const val COLOUR_TALL_DP = 28
        private const val OUTLINE_TALL_DP = 26
        private const val OUTLINE_DP = 36
        private const val LEAST_DP = 32
        private const val GAP_DP = 5
        private const val FEW = 3
        private const val FEW_DP = 56
        private const val FADE_DP = 12
        private const val ICON_DP = 15

        fun icon(pill: T3ChatPill): String = when (pill) {
            T3ChatPill.SCREEN -> QuickIcons.SCREEN
            T3ChatPill.FILE -> T3PageIcons.PAPERCLIP
            T3ChatPill.PHOTO -> T3PageIcons.CAMERA
            T3ChatPill.IMAGE -> T3PageIcons.IMAGE
            T3ChatPill.SCREENSHOTS -> T3PageIcons.SCREENSHOT
            T3ChatPill.COPY -> T3PageIcons.COPY
        }

        fun label(pill: T3ChatPill): Int = when (pill) {
            T3ChatPill.SCREEN -> R.string.t3s_add_screen
            T3ChatPill.FILE -> R.string.t3p_attach_file
            T3ChatPill.PHOTO -> R.string.t3p_take_photo
            T3ChatPill.IMAGE -> R.string.t3p_attach_image
            T3ChatPill.SCREENSHOTS -> R.string.t3p_screenshots
            T3ChatPill.COPY -> R.string.t3p_copy_all
        }
    }
}
