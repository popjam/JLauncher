package app.olauncher.ui

import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.Lists
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr

internal fun <V : View> V.holdOpens(from: Fragment, route: () -> NavRoute?): V = apply {
    setOnLongClickListener {
        val to = route() ?: return@setOnLongClickListener false
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        Nav.open(from, to)
        true
    }
}

internal fun Fragment.statsSettings(): NavRoute? = if (Lists.on(requireContext())) Routes.settings(this, SettingsFragment.STATS) else null

internal fun Fragment.settingsAction(route: () -> NavRoute): HoldList.Action? =
    if (!Lists.on(requireContext())) null else HoldList.Action(getString(R.string.settings)) { Nav.open(this, route()) }

internal class SavedWord(header: View) {

    private val word: TextView? = (header as? LinearLayout)?.takeIf { Lists.on(it.context) }?.let { row ->
        TextView(row.context, null, 0, R.style.TextSmall).apply {
            setText(R.string.same_saved)
            textSize = Style.TEXT_BODY
            setTextColor(context.getColorFromAttr(R.attr.primaryColor))
            alpha = 0.55f
            visibility = View.INVISIBLE
            row.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = 12.dpToPx() })
        }
    }

    fun show(saved: Boolean) {
        word?.visibility = if (saved) View.VISIBLE else View.INVISIBLE
    }
}
