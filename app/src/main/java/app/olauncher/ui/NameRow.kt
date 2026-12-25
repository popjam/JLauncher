package app.olauncher.ui

import android.content.Context
import android.widget.TextView
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr

internal fun nameRow(context: Context, full: String, side: Int = 24): TextView = TextView(context, null, 0, R.style.TextSmall).apply {
    text = context.getString(R.string.titles_name_row, full)
    textSize = Style.TEXT_BODY
    setTextColor(context.getColorFromAttr(R.attr.primaryColor))
    setPadding(side.dpToPx(), 4.dpToPx(), side.dpToPx(), 12.dpToPx())
}
