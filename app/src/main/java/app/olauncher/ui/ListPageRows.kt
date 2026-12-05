package app.olauncher.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr

// Rows the list pages share beyond [ListPageFragment.row]

/** A row whose icon is from the place icon set ([PlaceIcons]: places, shops, categories) rather than a pixel one */
internal fun ListPageFragment.placeIconRow(name: String, icon: String, color: Int, value: String?): View =
    row(name, StatIcons.DIAMOND, color, value).also { row ->
        (row as? ViewGroup)?.getChildAt(0)?.background = PlaceIcons.drawable(icon, color, 22.dpToPx())
    }

/** The one line a list shows when it has nothing in it */
internal fun ListPageFragment.emptyRow(text: String): View = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
    this.text = text
    textSize = Style.TEXT_BODY
    setTextColor(context.getColorFromAttr(R.attr.primaryColor))
    alpha = 0.55f
    gravity = Gravity.CENTER_VERTICAL
    setPadding(24.dpToPx(), 13.dpToPx(), 24.dpToPx(), 13.dpToPx())
}

/** The "+" of a list's Add row */
internal val ADD_ICON = listOf(
    "...........",
    ".....X.....",
    ".....X.....",
    ".....X.....",
    ".....X.....",
    ".XXXXXXXXX.",
    ".....X.....",
    ".....X.....",
    ".....X.....",
    ".....X.....",
    "...........",
).joinToString("\n")

/** Hides the rows [keys] of list [list] at once (Select › Hide) */
internal fun ListPageFragment.hideAll(list: String, keys: Set<String>) {
    val context = context ?: return
    val name = ListSources.arrangeName(list)
    app.olauncher.helper.Arrangement.setHidden(context, name, app.olauncher.helper.Arrangement.hidden(context, name) + keys)
    if (view != null) rebuild()
}
