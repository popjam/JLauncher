package app.olauncher.ui

import android.content.Context
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.Arrangement
import app.olauncher.helper.Lists
import app.olauncher.helper.showToast

internal fun Fragment.hiddenBar(undo: (Context) -> Unit, redraw: () -> Unit) {
    val context = context ?: return
    if (!Lists.on(context)) return context.showToast(getString(R.string.hidden_turn_on))
    undoHide(1, undo, redraw)
}

internal fun Fragment.undoHide(count: Int, undo: (Context) -> Unit, redraw: () -> Unit) {
    val app = context?.applicationContext ?: return
    if (!Lists.on(app) || count == 0) return
    undoBar(if (count == 1) getString(R.string.settings_hidden) else resources.getQuantityString(R.plurals.hidden_count, count, count)) {
        undo(app)
        redraw()
    }
}

internal fun Fragment.hideRows(name: String, keys: Set<String>, redraw: () -> Unit) {
    val context = context ?: return
    val before = Arrangement.hidden(context, name)
    val new = keys - before
    Arrangement.setHidden(context, name, before + new)
    undoHide(new.size, { app -> Arrangement.setHidden(app, name, Arrangement.hidden(app, name) - new) }) { if (view != null) redraw() }
    if (view != null) redraw()
}
