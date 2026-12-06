package app.olauncher.ui

import android.content.Context
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A TextView whose see-through [alpha] fades its text and shadow as they're drawn, rather than drawing
 * it into an off-screen layer first (what a plain TextView with a shadow does). Looks the same, but a
 * list of a hundred faded values no longer makes a hundred layers the first time it's drawn (the Days
 * list cost ~0.4 s of rendering that way).
 */
internal class FlatTextView(context: Context, defStyleRes: Int) : TextView(context, null, 0, defStyleRes) {
    override fun hasOverlappingRendering() = false
}

/** A row whose see-through [alpha] (a faded row) fades each part as it's drawn, without an off-screen layer */
internal class FlatRow(context: Context) : LinearLayout(context) {
    override fun hasOverlappingRendering() = false
}
