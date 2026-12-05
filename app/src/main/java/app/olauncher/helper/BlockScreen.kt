package app.olauncher.helper

import app.olauncher.ui.Style
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.ui.Mascot
import app.olauncher.ui.PixelFaceView
import app.olauncher.ui.Sheet

/**
 * Lockdown's sheet, shown by the accessibility service over whatever is on screen: a card at the
 * bottom in the check-in's style, with a pixel face beside a light title, a line or two under it, and
 * a wide Close. Used for blocked apps, sites and settings pages, and for limit notices.
 */
object BlockScreen {

    /**
     * The whole overlay: [shade] over the screen and the card at the bottom. [mood] picks the face
     * ([BLOCKED]: the restrictive mascot; [WARNING]: the worried one). A tap on the shade closes it
     * like Close, unless [dismissable] is false (something that must be finished first).
     */
    fun view(context: Context, title: String, lines: List<String>, mood: Int, shade: Int, actions: List<Pair<String, () -> Unit>> = emptyList(),
             dismissable: Boolean = true, onClose: () -> Unit): View {
        val ink = Color.WHITE
        fun faint(alpha: Int) = ColorUtils.setAlphaComponent(ink, alpha)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = Style.radiusLarge
                setColor(Color.BLACK)
                setStroke((0.8f * context.resources.displayMetrics.density).toInt().coerceAtLeast(1), faint(128))
            }
            setPadding(20.dpToPx(), 20.dpToPx(), 20.dpToPx(), 18.dpToPx())
            // Touches on the card stay on the card
            isClickable = true
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(PixelFaceView(context).apply {
                    when (mood) {
                        BLOCKED -> Mascot.RESTRICTIVE.showOn(this, darkPage = true)
                        WARNING -> Mascot.WARNING.showOn(this, darkPage = true)
                        else -> this.mood = mood
                    }
                }, LinearLayout.LayoutParams(Sheet.FACE.dpToPx(), Sheet.FACE.dpToPx()).apply {
                    marginEnd = 14.dpToPx()
                })
                addView(TextView(context, null, 0, R.style.TextLarge).apply {
                    text = title
                    textSize = Style.TEXT_TITLE
                    setTextColor(ink)
                    setShadowLayer(0f, 0f, 0f, 0)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
            lines.filter { it.isNotBlank() }.forEachIndexed { i, line ->
                addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = line
                    textSize = Style.TEXT_BODY
                    setTextColor(faint(195))
                    setShadowLayer(0f, 0f, 0f, 0)
                    setLineSpacing(0f, 1.15f)
                    setPadding(0, if (i == 0) 12.dpToPx() else 4.dpToPx(), 0, 0)
                })
            }
            fun button(label: String, first: Boolean, onTap: () -> Unit) = addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = label
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                setShadowLayer(0f, 0f, 0f, 0)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    cornerRadius = Style.radiusSmall
                    setStroke(1.dpToPx(), faint(128))
                }
                setPadding(0, 12.dpToPx(), 0, 12.dpToPx())
                setOnClickListener { onTap() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = if (first) 18.dpToPx() else 8.dpToPx()
            })
            actions.forEachIndexed { i, (label, onTap) -> button(label, i == 0, onTap) }
            button(context.getString(R.string.close), actions.isEmpty(), onClose)
        }
        return FrameLayout(context).apply {
            setBackgroundColor(shade)
            // Nothing under the sheet can be tapped; a tap on the shade closes it, as on every sheet
            isClickable = true
            if (dismissable) setOnClickListener { onClose() }
            // The gap is above the navigation bar, which the overlay covers (overlays may get no insets: then the bar's usual height)
            val navBar = context.resources.getIdentifier("navigation_bar_height", "dimen", "android").takeIf { it != 0 }
                ?.let { context.resources.getDimensionPixelSize(it) } ?: 0
            setPadding(0, 0, 0, navBar)
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
                val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, navBar))
                insets
            }
            addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                setMargins(12.dpToPx(), 0, 12.dpToPx(), Sheet.GAP.dpToPx())
            })
        }
    }

    /** The sad red face, for anything blocked */
    const val BLOCKED = MoodStore.SAD

    /** A warning face, for a limit running low */
    const val WARNING = MoodStore.SAD - 1

    /** Over a blocked app: nearly black, so the app doesn't show through */
    const val SHADE_BLOCK = Style.SHADE_BLOCK

    /** Over a settings page or an app with a notice: dimmed */
    const val SHADE_DIM = Style.SHADE_DIM
}
