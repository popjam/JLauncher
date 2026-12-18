package app.olauncher.ui.t3quiz

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.widget.ScrollView

/**
 * The question page's scroll. With [stops] set (questions with mockups) it settles a card at a time: a fling moves to the
 * next or the previous stop, a slow drag settles on the nearest. A card taller than the page scrolls freely inside itself.
 */
internal class SnapScrollView(context: Context) : ScrollView(context) {

    /** The scroll offsets to settle on (the top of the page and each card's top), or null for plain scrolling */
    var stops: (() -> List<Int>)? = null

    private var flung = false

    private fun max() = ((getChildAt(0)?.height ?: 0) - (height - paddingTop - paddingBottom)).coerceAtLeast(0)

    private fun points(): List<Int>? {
        val m = max()
        return stops?.invoke()?.map { it.coerceIn(0, m) }?.plus(m)?.distinct()?.sorted()?.takeIf { it.size > 1 }
    }

    /** Inside a card taller than the page, between its first and last full screen */
    private fun inTallCard(at: Int, points: List<Int>): Boolean {
        val before = points.lastOrNull { it <= at } ?: return false
        val after = points.firstOrNull { it > before } ?: return false
        return after - before > height && at < after - height + SLACK
    }

    override fun fling(velocityY: Int) {
        flung = true
        val points = points()
        if (points == null || inTallCard(scrollY, points)) return super.fling(velocityY)
        val target = if (velocityY > 0) points.firstOrNull { it > scrollY + SLACK } ?: points.last()
        else points.lastOrNull { it < scrollY - SLACK } ?: points.first()
        smoothScrollTo(0, target)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) flung = false
        val handled = super.onTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (!flung) settle()
        }
        return handled
    }

    private fun settle() {
        val points = points() ?: return
        if (inTallCard(scrollY, points)) return
        val nearest = points.minBy { kotlin.math.abs(it - scrollY) }
        if (nearest != scrollY) smoothScrollTo(0, nearest)
    }

    private companion object {
        const val SLACK = 8
    }
}
