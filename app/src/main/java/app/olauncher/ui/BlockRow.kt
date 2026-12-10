package app.olauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.olauncher.R
import app.olauncher.helper.BlockItems
import app.olauncher.helper.Lockdown
import app.olauncher.helper.dpToPx

// A row on Apps and websites: the app's icon, its name and use, and a button for each device (phone,
// Mac, TV) that's off, blocked (the accent) or hardcore (red, blocked even on breaks). A device the app
// isn't on, or that isn't paired, keeps a greyed button so the columns line up.

/** A device's button on an Apps and websites row */
internal class BlockButton(val device: Lockdown.Device, val state: BlockItems.State, val usable: Boolean,
                           val onTap: () -> Unit, val onHold: () -> Unit)

internal const val BLOCK_BUTTON_DP = 40
internal const val BLOCK_BUTTON_GAP_DP = 6

/** A phone, laptop or TV drawn in outline */
internal class DeviceGlyph(context: Context, private val device: Lockdown.Device, private val color: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        this.color = this@DeviceGlyph.color
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height / 2f
        when (device) {
            Lockdown.Device.PHONE -> canvas.drawRoundRect(RectF(cx - 5 * d, cy - 8 * d, cx + 5 * d, cy + 8 * d), 2 * d, 2 * d, paint)
            Lockdown.Device.MAC -> {
                canvas.drawRoundRect(RectF(cx - 8 * d, cy - 6 * d, cx + 8 * d, cy + 4 * d), 1.5f * d, 1.5f * d, paint)
                canvas.drawLine(cx - 10 * d, cy + 7 * d, cx + 10 * d, cy + 7 * d, paint)
            }
            Lockdown.Device.TV -> {
                canvas.drawRoundRect(RectF(cx - 9 * d, cy - 7 * d, cx + 9 * d, cy + 4 * d), 1.5f * d, 1.5f * d, paint)
                canvas.drawLine(cx - 4 * d, cy + 8 * d, cx + 4 * d, cy + 8 * d, paint)
            }
        }
    }
}

/** A device's button: outlined when off, the accent when blocked, red when hardcore, greyed when it can't be used */
internal fun CardPageFragment.blockButton(button: BlockButton): View {
    val context = requireContext()
    val accent = Style.accent(darkPage)
    val fill = when (button.state) {
        BlockItems.State.OFF -> null
        BlockItems.State.ON -> accent
        BlockItems.State.HARD -> Style.DANGER
    }
    val glyphColor = when {
        button.state == BlockItems.State.HARD -> 0xFFFFFFFF.toInt()
        fill != null -> Style.inkOn(darkPage)
        else -> faint(200)
    }
    return FrameLayout(context).apply {
        background = GradientDrawable().apply {
            cornerRadius = Style.radiusSmall
            if (fill != null) setColor(fill) else setStroke(1.dpToPx(), faint(110))
        }
        addView(DeviceGlyph(context, button.device, glyphColor), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val name = LockdownGate.deviceName(context, button.device.bit)
        contentDescription = name + ", " + getString(when (button.state) {
            BlockItems.State.OFF -> R.string.lockdown_state_off
            BlockItems.State.ON -> R.string.lockdown_state_on
            BlockItems.State.HARD -> R.string.lockdown_state_hard
        })
        if (button.usable) {
            setOnClickListener { button.onTap() }
            setOnLongClickListener {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                button.onHold()
                true
            }
        } else {
            alpha = 0.28f
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }
}

/** The small labels over the device buttons' columns */
internal fun CardPageFragment.blockColumnsHeader(): View {
    val context = requireContext()
    return LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        setPadding(4.dpToPx(), 0, 4.dpToPx(), 6.dpToPx())
        Lockdown.Device.values().forEach { device ->
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = LockdownGate.deviceName(context, device.bit)
                textSize = Style.TEXT_SMALL - 2
                gravity = Gravity.CENTER
                maxLines = 1
                setTextColor(faint(140))
            }, LinearLayout.LayoutParams(BLOCK_BUTTON_DP.dpToPx(), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = BLOCK_BUTTON_GAP_DP.dpToPx() })
        }
    }
}

/** What goes first on a row: the app's icon, a site's icon, or a tile with the name's first letter */
internal sealed class RowIcon {
    class Image(val drawable: Drawable) : RowIcon()
    class Letter(val text: String) : RowIcon()
    /** An app's icon still being read: its place, filled in by [setRowIcon] */
    object Blank : RowIcon()
}

/** Puts [drawable] where [row]'s icon goes (a row made by [blockRow]), in place of what was there */
internal fun setRowIcon(row: View, drawable: Drawable) {
    val layout = row as? LinearLayout ?: return
    val old = layout.getChildAt(0) ?: return
    if (old is ImageView) return old.setImageDrawable(drawable)
    val params = old.layoutParams
    layout.removeViewAt(0)
    layout.addView(ImageView(row.context).apply {
        setImageDrawable(drawable)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }, 0, params)
}

/** An Apps and websites row: icon, name, a line under it, and the device buttons */
internal fun CardPageFragment.blockRow(icon: RowIcon, name: String, note: String?, buttons: List<BlockButton>, onTap: (() -> Unit)? = null): View {
    val context = requireContext()
    return LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(4.dpToPx(), 8.dpToPx(), 4.dpToPx(), 8.dpToPx())
        minimumHeight = 56.dpToPx()
        if (onTap != null) {
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { onTap() }
        }
        val size = 30.dpToPx()
        addView(when (icon) {
            is RowIcon.Image -> ImageView(context).apply {
                setImageDrawable(icon.drawable)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            RowIcon.Blank -> ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            is RowIcon.Letter -> TextView(context, null, 0, R.style.TextSmall).apply {
                text = icon.text
                gravity = Gravity.CENTER
                textSize = Style.TEXT_BODY
                setTextColor(faint(190))
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                background = GradientDrawable().apply {
                    cornerRadius = 8.dpToPx().toFloat()
                    setColor(faint(30))
                }
            }
        }, LinearLayout.LayoutParams(size, size).apply { marginEnd = 12.dpToPx() })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = name
                textSize = Style.TEXT_BODY
                setTextColor(faint(255))
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            if (!note.isNullOrEmpty()) addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = note
                textSize = Style.TEXT_SMALL
                setTextColor(faint(150))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        buttons.forEach { button ->
            addView(blockButton(button), LinearLayout.LayoutParams(BLOCK_BUTTON_DP.dpToPx(), 32.dpToPx()).apply { marginStart = BLOCK_BUTTON_GAP_DP.dpToPx() })
        }
    }
}
