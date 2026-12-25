package app.olauncher.ui

import android.view.View
import android.view.ViewGroup

internal class DrawnRow(val view: View, val look: Any?)

internal object RowPlan {

    fun stay(drawn: Map<String, Any?>, read: List<Pair<String, Any?>>): Set<String>? {
        if (read.map { it.first }.toSet().size != read.size) return null
        return read.filter { (key, look) -> look != null && key in drawn && drawn[key] == look }.map { it.first }.toSet()
    }

    fun place(into: ViewGroup, views: List<View>) {
        val wanted = views.toSet()
        for (i in into.childCount - 1 downTo 0) if (into.getChildAt(i) !in wanted) into.removeViewAt(i)
        views.forEachIndexed { i, view ->
            if (into.getChildAt(i) === view) return@forEachIndexed
            (view.parent as? ViewGroup)?.removeView(view)
            into.addView(view, i)
        }
    }
}
