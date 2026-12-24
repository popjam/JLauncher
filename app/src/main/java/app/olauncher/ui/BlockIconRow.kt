package app.olauncher.ui

import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.olauncher.R
import app.olauncher.helper.BlockItems
import app.olauncher.helper.Lockdown
import app.olauncher.helper.dpToPx

private const val DEVICE_WIDTH_DP = 34
private const val OFF_ALPHA = 0.22f

internal fun CardPageFragment.blockIconRow(icon: String, iconColor: Int, name: String, about: String?, buttons: List<BlockButton>): View {
    val context = requireContext()
    val size = StatListFragment.ROW_ICON_DP.dpToPx()
    return LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = 48.dpToPx()
        val side = 4.dpToPx()
        setPadding(side, 0, 0, 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            val margin = StatListFragment.ROW_SIDE_DP.dpToPx() - side
            setMargins(margin, 0, margin, 0)
        }
        addView(View(context).apply { background = StatIcons.drawable(icon, iconColor, size) },
            LinearLayout.LayoutParams(size, size).apply { marginEnd = StatListFragment.ROW_GAP_DP.dpToPx() })
        addView(TextView(context, null, 0, R.style.TextLarge).apply {
            text = name
            textSize = Style.TEXT_TITLE
            setTextColor(ink)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, StatListFragment.ROW_PAD_DP.dpToPx(), 0, StatListFragment.ROW_PAD_DP.dpToPx())
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        buttons.forEach { addView(blockIcon(it), LinearLayout.LayoutParams(DEVICE_WIDTH_DP.dpToPx(), 48.dpToPx())) }
        if (!about.isNullOrBlank()) setOnLongClickListener { explainSetting(this, name, about); true }
    }
}

private fun CardPageFragment.blockIcon(button: BlockButton): View {
    val context = requireContext()
    if (!button.usable && button.state == BlockItems.State.OFF) return View(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    val icon = when (button.device) {
        Lockdown.Device.PHONE -> StatIcons.PHONE
        Lockdown.Device.MAC -> StatIcons.LAPTOP
        Lockdown.Device.TV -> StatIcons.TV
    }
    val color = when (button.state) {
        BlockItems.State.OFF -> ink
        BlockItems.State.ON -> cardColor()
        BlockItems.State.HARD -> Style.DANGER
    }
    val size = 22.dpToPx()
    return FrameLayout(context).apply {
        addView(View(context).apply {
            background = StatIcons.drawable(icon, color, size)
            alpha = if (button.state == BlockItems.State.OFF) OFF_ALPHA else 1f
        }, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        contentDescription = LockdownGate.deviceName(context, button.device.bit) + ", " + getString(when (button.state) {
            BlockItems.State.OFF -> R.string.lockdown_state_off
            BlockItems.State.ON -> R.string.lockdown_state_on
            BlockItems.State.HARD -> R.string.lockdown_state_hard
        })
        if (!button.usable) {
            alpha = 0.4f
            return@apply
        }
        setOnClickListener { button.onTap() }
        setOnLongClickListener {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            button.onHold()
            true
        }
    }
}
