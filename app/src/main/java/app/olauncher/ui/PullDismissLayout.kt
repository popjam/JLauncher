package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.fragment.app.Fragment
import app.olauncher.helper.PullGesture
import kotlin.math.abs

/**
 * The pulls every page has. Pulling down on a page at its top drags it down after the finger, fading;
 * let go far or fast enough and it slides away and [onDismiss] runs (back), otherwise it springs back.
 * Pulling up on a page at its bottom is the mirror: the page follows the finger up and [onPullUp] runs
 * (the page's parent, by [Nav.open]). Same distance and fling rules both ways ([PullGesture]).
 *
 * The pulls watch the whole gesture, so a finger scrolling a page to its end carries straight on into
 * the pull without lifting. Only clearly vertical drags pull; sideways swipes (between pages) and taps
 * reach what's inside, and anything inside with a drag of its own (a slider, a map, a row being moved)
 * keeps its gesture. A page short enough to be at its top and bottom at once does both. [locked] stops
 * every pull (a list in select mode).
 */
class PullDismissLayout @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {

    var onDismiss: (() -> Unit)? = null

    /** Whether pulling down dismisses */
    var pullDown = true

    /** Dragging sideways dismisses too: 1 to the right, -1 to the left, 0 not at all */
    var sideDismiss = 0

    /** What pulling up from the bottom does (opens the parent); null for nothing */
    var onPullUp: (() -> Unit)? = null

    /** No pulls at all while set */
    var locked = false

    /** Sets pulling up to open [route] from [from] (nothing when null) */
    fun pullUpTo(from: Fragment, route: NavRoute?) {
        onPullUp = route?.let { r -> { if (from.isAdded) Nav.open(from, r) } }
    }

    /** Sets pulling up to open what [route] gives when it happens (a pager's parent follows the page shown) */
    fun pullUpTo(from: Fragment, route: () -> NavRoute?) {
        onPullUp = { if (from.isAdded) Nav.open(from, route()) }
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4f
    private val threshold = 110 * resources.displayMetrics.density

    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var startX = 0f
    private var startY = 0f
    private var x = 0f
    private var y = 0f

    /** The pull under way: [PullGesture.DOWN], [PullGesture.UP], or [SIDE]; [PullGesture.NONE] while none */
    private var pulling = PullGesture.NONE

    /** Something inside took this gesture for a drag of its own: no pull until the finger lifts */
    private var claimed = false

    /** [claimed] before the finger moved past the slop: let go again if the claimant releases the touch */
    private var claimedEarly = false
    private var tracking = false
    private var velocity: VelocityTracker? = null
    private var dismissing = false

    /** The pull under way carried on from a scroll in the same gesture (only its distance counts, not a flick) */
    private var continued = false

    private val content: View? get() = if (childCount > 0) getChildAt(0) else null

    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        // A scrolling page taking the touch still lets the pulls take over at its end; anything else keeps it.
        // A claim made before the finger moved (a sideways strip holding its pager still on the way down) is
        // given back when it lets go again mid-gesture: the drag turned out to be the page's.
        if (tracking && pulling == PullGesture.NONE) {
            if (disallowIntercept && !PullGesture.scrollerClaim(x - downX, y - downY, touchSlop, scrollsVerticallyAt(this, downX, downY))) {
                claimed = true
                claimedEarly = abs(x - downX) <= touchSlop && abs(y - downY) <= touchSlop
            } else if (!disallowIntercept && claimed && claimedEarly) {
                claimed = false
                claimedEarly = false
            }
        }
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }

    var onTouching: ((Boolean) -> Unit)? = null

    var onTap: ((Float, Float) -> Unit)? = null

    var tapAway: ((Float, Float) -> Boolean)? = null

    private val taps = app.olauncher.helper.TapWatch(touchSlop)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) onTouching?.invoke(true)
        val tapped = taps.follow(event.actionMasked, event.x, event.y)
        val caught = tapped && event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout() && tapAway?.invoke(event.x, event.y) == true
        val handled = if (caught) cancelled(event) else follow(event)
        if (tapped && !caught) onTap?.invoke(event.x, event.y)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) onTouching?.invoke(false)
        return handled
    }

    fun covers(view: View, x: Float, y: Float): Boolean {
        val here = IntArray(2).also { getLocationInWindow(it) }
        val there = IntArray(2).also { view.getLocationInWindow(it) }
        val left = there[0] - here[0]
        val top = there[1] - here[1]
        return x >= left && x < left + view.width && y >= top && y < top + view.height
    }

    private fun cancelled(event: MotionEvent): Boolean {
        val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
        follow(cancel)
        cancel.recycle()
        return true
    }

    private fun follow(event: MotionEvent): Boolean {
        if (dismissing) return true
        if (pulling != PullGesture.NONE) return drag(event)
        x = event.x
        y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastY = event.y
                claimed = false
                claimedEarly = false
                tracking = true
                velocity?.recycle()
                velocity = VelocityTracker.obtain().apply { addMovement(event) }
            }
            MotionEvent.ACTION_MOVE -> if (tracking) {
                velocity?.addMovement(event)
                val step = event.y - lastY
                lastY = event.y
                if (!locked && !claimed && event.pointerCount == 1) {
                    val way = startWay(event, step)
                    if (way != PullGesture.NONE) {
                        begin(way, event)
                        return true
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracking = false
                velocity?.recycle()
                velocity = null
            }
        }
        val handled = super.dispatchTouchEvent(event)
        // Kept for the rest of the gesture even when nothing inside wanted it, so a pull can still start
        return handled || event.actionMasked == MotionEvent.ACTION_DOWN
    }

    /** Which pull the finger at [event], last moving by [step], starts now, if any */
    private fun startWay(event: MotionEvent, step: Float): Int {
        val dx = event.x - downX
        val dy = event.y - downY
        if (sideDismiss != 0 && dx * sideDismiss > touchSlop && abs(dx) > abs(dy) * PullGesture.STEEP &&
            !canScrollSidewaysAt(this, event.x, event.y, -sideDismiss)) return SIDE
        val upOn = onPullUp != null
        if (!pullDown && !upOn) return PullGesture.NONE
        // What's under the finger is only looked through once the drag could be a pull
        return PullGesture.start(dx, dy, step, touchSlop,
            canScrollUp = { canScrollAt(this, event.x, event.y, -1) },
            canScrollDown = { canScrollAt(this, event.x, event.y, 1) },
            downOn = pullDown, upOn = upOn)
    }

    /** Takes the gesture over from what's inside, the pull starting from where the finger is now (so the page doesn't jump) */
    private fun begin(way: Int, event: MotionEvent) {
        pulling = way
        continued = PullGesture.continued(event.y - downY, touchSlop)
        startX = event.x
        startY = event.y
        parent?.requestDisallowInterceptTouchEvent(true)
        val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    /** The page following the finger during a pull, and what happens when it's let go */
    private fun drag(event: MotionEvent): Boolean {
        velocity?.addMovement(event)
        val view = content ?: return true.also { if (event.actionMasked != MotionEvent.ACTION_MOVE) pulling = PullGesture.NONE }
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> when (pulling) {
                SIDE -> {
                    val dx = ((event.x - startX) * sideDismiss).coerceAtLeast(0f)
                    view.translationX = dx * sideDismiss
                    view.alpha = 1f - (dx / (width * 1.2f)).coerceIn(0f, 0.6f)
                }
                else -> {
                    // Some give, so it feels held back a little
                    val moved = ((event.y - startY) * pulling).coerceAtLeast(0f) * 0.75f
                    view.translationY = moved * pulling
                    view.alpha = 1f - (moved / (height * 0.9f)).coerceIn(0f, 0.7f)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocity?.computeCurrentVelocity(1000)
                val way = pulling
                pulling = PullGesture.NONE
                tracking = false
                val up = event.actionMasked == MotionEvent.ACTION_UP
                if (way == SIDE) {
                    val speed = (velocity?.xVelocity ?: 0f) * sideDismiss
                    val moved = view.translationX * sideDismiss
                    if (up && (moved > width / 3f || speed > minFling && moved > touchSlop)) leave(view, 0f, width.toFloat() * sideDismiss, 140, onDismiss)
                    else settle(view)
                } else {
                    val speed = (velocity?.yVelocity ?: 0f) * way
                    val moved = view.translationY * way
                    val action = if (way == PullGesture.DOWN) onDismiss else onPullUp
                    if (up && PullGesture.counts(moved, speed, threshold, touchSlop, minFling, continued)) {
                        if (way == PullGesture.DOWN) leave(view, height.toFloat(), 0f, 180, action)
                        else leave(view, -height * 0.25f, 0f, 160, action)
                    } else settle(view)
                }
                velocity?.recycle()
                velocity = null
            }
        }
        return true
    }

    /** Slides the page off by ([toY], [toX]) and runs [then]; if the page is still here afterwards (it went nowhere) it comes back */
    private fun leave(view: View, toY: Float, toX: Float, ms: Long, then: (() -> Unit)?) {
        dismissing = true
        view.animate().translationY(toY).translationX(toX).alpha(0f).setDuration(ms).setInterpolator(DecelerateInterpolator()).withEndAction {
            then?.invoke()
            // Put back after the page change's fade, so the page doesn't flash back as it goes
            postDelayed({
                dismissing = false
                view.translationX = 0f
                view.translationY = 0f
                view.alpha = 1f
            }, 400)
        }.start()
    }

    private fun settle(view: View) {
        view.animate().translationY(0f).translationX(0f).alpha(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = super.onTouchEvent(event)

    override fun onDetachedFromWindow() {
        velocity?.recycle()
        velocity = null
        pulling = PullGesture.NONE
        tracking = false
        super.onDetachedFromWindow()
    }

    private companion object {
        /** A sideways pull ([sideDismiss]) */
        const val SIDE = 2
    }

    /** The children of [group] under ([x], [y]), with the point in each one's coordinates */
    private inline fun under(group: ViewGroup, x: Float, y: Float, check: (View, Float, Float) -> Boolean): Boolean {
        for (i in group.childCount - 1 downTo 0) {
            val child = group.getChildAt(i)
            if (child.visibility != VISIBLE) continue
            val cx = x - child.left + group.scrollX - child.translationX
            val cy = y - child.top + group.scrollY - child.translationY
            if (cx < 0 || cy < 0 || cx > child.width || cy > child.height) continue
            if (check(child, cx, cy)) return true
        }
        return false
    }

    /** Whether something under ([x], [y]) can still scroll vertically in [direction] (1 = towards the bottom) */
    private fun canScrollAt(group: ViewGroup, x: Float, y: Float, direction: Int): Boolean = under(group, x, y) { child, cx, cy ->
        child.canScrollVertically(direction) || child is ViewGroup && canScrollAt(child, cx, cy, direction)
    }

    /** Whether something under ([x], [y]) scrolls vertically at all */
    private fun scrollsVerticallyAt(group: ViewGroup, x: Float, y: Float): Boolean = under(group, x, y) { child, cx, cy ->
        child.canScrollVertically(1) || child.canScrollVertically(-1) || child is ViewGroup && scrollsVerticallyAt(child, cx, cy)
    }

    /** Whether something under ([x], [y]) can still scroll sideways in [direction] (1 = towards the right) */
    private fun canScrollSidewaysAt(group: ViewGroup, x: Float, y: Float, direction: Int): Boolean = under(group, x, y) { child, cx, cy ->
        child.canScrollHorizontally(direction) || child is ViewGroup && canScrollSidewaysAt(child, cx, cy, direction)
    }
}
