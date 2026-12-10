package app.olauncher.helper

import kotlin.math.abs

/**
 * The pure rules of a page's pulls ([app.olauncher.ui.PullDismissLayout]): pulling down from the top
 * goes back, pulling up from the bottom goes to the page's parent, and both work the same way. A pull
 * starts as soon as the finger is moving that way and nothing under it can scroll further that way, so
 * the gesture that scrolls a page to its end carries straight on into the pull; it counts once it's
 * dragged far enough, or flung.
 */
object PullGesture {

    /** Which pull a moving finger starts: [DOWN] (back), [UP] (parent) or [NONE] */
    const val NONE = 0
    const val DOWN = 1
    const val UP = -1

    /** How much more vertical than sideways a drag must be to pull */
    const val STEEP = 1.6f

    /**
     * Whether a finger now at ([dx], [dy]) from where it went down, last moving by [stepDy], starts a
     * pull: past the touch [slop], clearly vertical, still moving that way, and with nothing under it
     * able to scroll further that way ([canScrollUp] / [canScrollDown]: content above / below).
     */
    fun start(dx: Float, dy: Float, stepDy: Float, slop: Float, canScrollUp: Boolean, canScrollDown: Boolean,
              downOn: Boolean, upOn: Boolean): Int =
        start(dx, dy, stepDy, slop, { canScrollUp }, { canScrollDown }, downOn, upOn)

    /**
     * [start], asking what's under the finger ([canScrollUp] / [canScrollDown], a walk through the views)
     * only once the drag is past the slop, steep enough and moving that way: not on every move.
     */
    inline fun start(dx: Float, dy: Float, stepDy: Float, slop: Float, canScrollUp: () -> Boolean, canScrollDown: () -> Boolean,
                     downOn: Boolean, upOn: Boolean): Int {
        if (abs(dy) <= slop || abs(dy) <= abs(dx) * STEEP) return NONE
        if (downOn && dy > 0 && stepDy > 0 && !canScrollUp()) return DOWN
        if (upOn && dy < 0 && stepDy < 0 && !canScrollDown()) return UP
        return NONE
    }

    /**
     * Whether a pull let go at [offset] (how far the page moved the pull's way, ≥ 0) with [velocity]
     * (px/s the pull's way) counts: past [threshold], or flung faster than [minFling] once it moved
     * more than [slop]. The same for both ways. A pull [continued] from a scroll that reached the end
     * in the same gesture only counts past [threshold]: a quick flick to get to the end of a page
     * mustn't also leave it.
     */
    fun counts(offset: Float, velocity: Float, threshold: Float, slop: Float, minFling: Float, continued: Boolean = false): Boolean =
        offset > threshold || !continued && velocity > minFling && offset > slop

    /** Whether a pull starting [moved] px from where the finger went down carries on from a scroll ([counts]) */
    fun continued(moved: Float, slop: Float): Boolean = kotlin.math.abs(moved) > slop * 3

    /**
     * Whether something inside taking the touch ([android.view.ViewParent.requestDisallowInterceptTouchEvent])
     * after the finger moved ([dx], [dy]) is a page scrolling up or down (the pulls may still take over
     * once it reaches its end) rather than something with a drag of its own (a slider, a map, a row
     * being moved, a sideways swipe), which keeps the whole gesture. [verticalScroller]: whether
     * something under the finger scrolls up or down at all.
     */
    fun scrollerClaim(dx: Float, dy: Float, slop: Float, verticalScroller: Boolean): Boolean =
        verticalScroller && abs(dy) > slop / 2 && abs(dy) > abs(dx)
}
