package app.olauncher.ui

import android.view.View
import android.view.ViewTreeObserver
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

// Dragging on the home screen: where a widget would land, turning the page at the screen's edges,
// and the other widgets sliding aside as it moves.

/** The pure parts, kept apart so they can be tested */
object HomeDrag {

    /**
     * A row of widgets as it was when the drag started, on screen: its band from [top] to [bottom] and
     * [left] to [right], and the middles of the other widgets in it, left to right.
     */
    data class Row(val top: Float, val bottom: Float, val left: Float, val right: Float, val centres: List<Float>)

    /**
     * Where a widget held at ([x], [y]) would land: the row nearest the finger and its place among
     * that row's others, as (row, place); null when no row is within [reach] of the finger.
     */
    fun target(rows: List<Row>, x: Float, y: Float, reach: Float): Pair<Int, Int>? {
        val near = rows.withIndex().map { (i, row) ->
            val dy = when {
                y < row.top -> row.top - y
                y > row.bottom -> y - row.bottom
                else -> 0f
            }
            val dx = when {
                x < row.left -> row.left - x
                x > row.right -> x - row.right
                else -> 0f
            }
            Triple(i, hypot(dx, dy), abs(y - (row.top + row.bottom) / 2))
        }.filter { it.second <= reach }
        // Inside two bands at once: the one whose middle is nearer
        val best = near.minWithOrNull(compareBy<Triple<Int, Float, Float>> { it.second }.thenBy { it.third }) ?: return null
        val row = rows[best.first]
        return best.first to row.centres.count { it < x }
    }

    /** -1 when [x] is within [edge] of the left of a screen [width] wide, 1 within it of the right, else 0 */
    fun edgeSide(x: Float, width: Float, edge: Float): Int = when {
        width <= 0f -> 0
        x <= edge -> -1
        x >= width - edge -> 1
        else -> 0
    }

    /** The page [step] pages on from [page], wrapping round [pages] */
    fun pageAfter(page: Int, step: Int, pages: Int): Int = if (pages < 1) 0 else ((page + step) % pages + pages) % pages

    /**
     * An app carried onto another page, where [filled] says which of its [shown] slots (1 to [shown])
     * have an app: the slot it goes into (the first empty one), or null when the page is full.
     */
    fun freeSlot(filled: (Int) -> Boolean, shown: Int): Int? = (1..shown).firstOrNull { !filled(it) }

    /**
     * The new order of a page's slots after an app dropped in at [free]: [shownOrder] is the slots as
     * they're shown top to bottom, [free] among them where the app was let go.
     * Slot i + 1 then gets what slot order[i] had (Prefs.reorderHomeSlots); null when nothing moves.
     */
    fun orderAfterDrop(shownOrder: List<Int>): List<Int>? = shownOrder.takeIf { it != it.sorted() }
}

/**
 * Smooths every move of [views] made by layout: each frame, a view that the layout has just moved is
 * drawn where it was and glides to its new place. Runs from [start] until [stop] (after which it lets
 * what's still moving finish).
 */
class Reflow(private val root: View, private val views: () -> List<View>) {

    private val shown = HashMap<View, FloatArray>()
    private var lastFrame = 0L
    private var running = false
    private var stopping = false
    private val at = IntArray(2)

    private val listener = ViewTreeObserver.OnPreDrawListener {
        frame()
        true
    }

    fun start() {
        if (running) return
        running = true
        stopping = false
        lastFrame = 0L
        shown.clear()
        root.viewTreeObserver.addOnPreDrawListener(listener)
        root.postInvalidateOnAnimation()
    }

    /** Stops following once everything has arrived */
    fun stop() {
        if (!running) return
        stopping = true
        root.postInvalidateOnAnimation()
    }

    /** Stops now, everything at its place */
    fun end() {
        if (!running) return
        running = false
        root.viewTreeObserver.removeOnPreDrawListener(listener)
        shown.keys.forEach { it.translationX = 0f; it.translationY = 0f }
        shown.clear()
    }

    private fun frame() {
        val now = System.nanoTime()
        val dt = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1e6f).coerceIn(0f, 64f)
        lastFrame = now
        // About 90% of the way in 120ms, however fast the frames come
        val k = 1f - exp(-dt / 52f)
        var moving = false
        val current = views()
        shown.keys.retainAll(current.toSet())
        current.forEach { view ->
            if (view.visibility != View.VISIBLE || view.width == 0 || !view.isAttachedToWindow) {
                shown.remove(view)
                view.translationX = 0f
                view.translationY = 0f
                return@forEach
            }
            view.getLocationOnScreen(at)
            // Where the layout puts it, without the glide
            val x = at[0] - view.translationX
            val y = at[1] - view.translationY
            val was = shown[view]
            if (was == null) {
                shown[view] = floatArrayOf(x, y)
                return@forEach
            }
            was[0] += (x - was[0]) * k
            was[1] += (y - was[1]) * k
            if (abs(x - was[0]) < 0.5f) was[0] = x
            if (abs(y - was[1]) < 0.5f) was[1] = y
            view.translationX = was[0] - x
            view.translationY = was[1] - y
            if (was[0] != x || was[1] != y) moving = true
        }
        // Every move of the finger draws a frame anyway; only a glide needs frames of its own
        if (moving) root.postInvalidateOnAnimation()
        else if (stopping) end()
    }
}
