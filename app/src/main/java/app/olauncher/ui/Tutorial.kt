package app.olauncher.ui

import android.app.Activity
import android.content.DialogInterface
import android.graphics.Typeface
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr

/**
 * A short look round on first open, told by the mascot (happy) in one sheet whose pages turn: Home,
 * the lists, holding for a page, moving back and up, and settings. Skippable at any point, and shown
 * again from Settings.
 */
object Tutorial {

    val PAGES = listOf(
        R.string.tutorial_home_title to R.string.tutorial_home,
        R.string.tutorial_lists_title to R.string.tutorial_lists,
        R.string.tutorial_hold_title to R.string.tutorial_hold,
        R.string.tutorial_moving_title to R.string.tutorial_moving,
        R.string.tutorial_settings_title to R.string.tutorial_settings,
    )

    fun show(activity: Activity) {
        val ink = activity.getColorFromAttr(R.attr.primaryColor)
        var page = 0
        val title = TextView(activity, null, 0, R.style.TextLarge).apply {
            textSize = Style.TEXT_TITLE
            setTextColor(ink)
            setTypeface(typeface, Typeface.BOLD)
            setShadowLayer(0f, 0f, 0f, 0)
        }
        val body = TextView(activity, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            alpha = 0.75f
            setShadowLayer(0f, 0f, 0f, 0)
            setLineSpacing(0f, 1.2f)
        }
        val step = TextView(activity, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_SMALL
            setTextColor(ink)
            alpha = 0.5f
            setShadowLayer(0f, 0f, 0f, 0)
            setPadding(0, 12.dpToPx(), 0, 0)
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(body)
            addView(step)
        }
        val sheet = Sheet(activity)
            .setMascot(Mascot.SUCCESS)
            .setCustomTitle(title)
            .setView(content)
            .setNegativeButton(R.string.tutorial_skip, null)
            .setPositiveButton(R.string.next, null)
            .show()
        val next = sheet.getButton(DialogInterface.BUTTON_POSITIVE)
        val skip = sheet.getButton(DialogInterface.BUTTON_NEGATIVE)
        fun draw() {
            title.setText(PAGES[page].first)
            body.setText(PAGES[page].second)
            step.text = activity.getString(R.string.n_of, page + 1, PAGES.size)
            next?.setText(if (page == PAGES.lastIndex) R.string.okay else R.string.next)
            skip?.visibility = if (page == PAGES.lastIndex) View.GONE else View.VISIBLE
        }
        // Next turns the page rather than closing, until the last
        next?.setOnClickListener {
            if (page == PAGES.lastIndex) sheet.dismiss() else {
                page++
                draw()
            }
        }
        draw()
    }
}
