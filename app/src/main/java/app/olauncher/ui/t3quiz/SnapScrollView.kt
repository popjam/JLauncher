package app.olauncher.ui.t3quiz

import android.content.Context
import android.view.MotionEvent
import android.widget.ScrollView

internal class SnapScrollView(context: Context) : ScrollView(context) {

    var cards: (() -> List<IntRange>)? = null

    var gap = 0

    var viewport = 0
        private set

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val next = MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom
            if (next != viewport) {
                viewport = next
                getChildAt(0)?.let { remeasure(it) }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun remeasure(v: android.view.View) {
        v.forceLayout()
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) {
            val c = v.getChildAt(i)
            if (c is android.view.ViewGroup) remeasure(c) else c.forceLayout()
        }
    }

    private var flung = false

    private var start = 0

    private fun page() = height - paddingTop - paddingBottom

    private fun max() = ((getChildAt(0)?.height ?: 0) - page()).coerceAtLeast(0)

    private fun layout(): SnapStops? {
        val list = cards?.invoke()?.takeIf { it.isNotEmpty() } ?: return null
        return SnapStops.of(list, gap, page(), max())
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) { flung = false; start = scrollY }
        val handled = super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (!flung) settle()
        }
        return handled
    }

    override fun fling(velocityY: Int) {
        flung = true
        val stops = layout() ?: return super.fling(velocityY)
        smoothScrollTo(0, stops.flingTarget(start, scrollY, velocityY > 0, page()))
    }

    private fun settle() {
        val stops = layout() ?: return
        val target = stops.settleTarget(scrollY)
        if (target != scrollY) smoothScrollTo(0, target)
    }
}

internal class SnapStops(val points: List<Int>, val free: List<IntRange>) {

    fun inFree(at: Int) = free.any { at > it.first && at < it.last }

    fun flingTarget(start: Int, at: Int, down: Boolean, page: Int): Int {
        val step = (page * 0.85f).toInt().coerceAtLeast(1)
        return if (down) {
            var next = points.firstOrNull { it > start + SLACK } ?: points.last()
            val after = points.firstOrNull { it > next } ?: next
            if (at > (next + after) / 2) next = points.firstOrNull { it > at + SLACK } ?: points.last()
            if (inFree(at)) minOf(next, at + step) else next
        } else {
            var prev = points.lastOrNull { it < start - SLACK } ?: points.first()
            val before = points.lastOrNull { it < prev } ?: prev
            if (at < (prev + before) / 2) prev = points.lastOrNull { it < at - SLACK } ?: points.first()
            if (inFree(at)) maxOf(prev, at - step) else prev
        }
    }

    fun settleTarget(at: Int): Int = if (inFree(at)) at else points.minBy { kotlin.math.abs(it - at) }

    companion object {
        const val SLACK = 8

        fun of(cards: List<IntRange>, gap: Int, page: Int, max: Int): SnapStops {
            val points = sortedSetOf(0, max)
            val free = ArrayList<IntRange>()
            for (card in cards) {
                val top = (card.first - gap).coerceIn(0, max)
                points += top
                val end = (card.last + gap - page).coerceIn(0, max)
                if (end > top + gap * 3) {
                    points += end
                    free += top..end
                }
            }
            return SnapStops(points.toList(), free)
        }
    }
}
