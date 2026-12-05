package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import app.olauncher.helper.getColorFromAttr
import kotlin.math.abs

/**
 * Pulling down on a page already scrolled to its top drags it down after the finger, fading; let go
 * far or fast enough and it slides away and [onDismiss] runs, otherwise it springs back. Only vertical
 * pulls are taken, so sideways swipes (between stat pages) and taps still reach what's inside.
 *
 * The mirror, when [onPullUp] is set: pushing up on a page that can't scroll further down drags it up,
 * with "↑ [pullUpLabel]" showing at the bottom; let go past the same threshold and [onPullUp] runs (the
 * page's parent list, by [Nav.open]). A page short enough to be at its top and bottom at once does both.
 * [locked] stops every pull (a list in select mode).
 */
class PullDismissLayout @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {

    var onDismiss: (() -> Unit)? = null

    /** Whether pulling down dismisses */
    var pullDown = true

    /** Dragging sideways dismisses too: 1 to the right, -1 to the left, 0 not at all */
    var sideDismiss = 0

    /** What pulling up from the bottom does (opens the parent list); null for nothing */
    var onPullUp: (() -> Unit)? = null

    /** Where pulling up goes, shown at the bottom while pulling ("Places") */
    var pullUpLabel: String? = null

    /** No pulls at all while set */
    var locked = false

    /** Sets pulling up to open [route] from [from] (nothing when null) */
    fun pullUpTo(from: androidx.fragment.app.Fragment, route: NavRoute?) {
        pullUpLabel = route?.label
        onPullUp = route?.let { r -> { if (from.isAdded) Nav.open(from, r) } }
    }

    private var upward = false
    private var atBottom = false

    /** When anything in the window last scrolled: a pull up only starts from a page that's been still at its end a moment */
    private var lastScroll = 0L
    private val scrolled = android.view.ViewTreeObserver.OnScrollChangedListener { lastScroll = android.os.SystemClock.uptimeMillis() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnScrollChangedListener(scrolled)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnScrollChangedListener(scrolled)
        super.onDetachedFromWindow()
    }
    private var cue: android.widget.TextView? = null

    private var sideways = false

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4
    private val threshold = 110 * resources.displayMetrics.density
    private var downX = 0f
    private var downY = 0f
    private var atTop = false
    private var dragging = false
    private var velocity: VelocityTracker? = null
    private var dismissing = false

    private val content: View? get() = if (childCount > 0) getChildAt(0) else null

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (dismissing) return true
        if (locked) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragging = false
                sideways = false
                upward = false
                atTop = !canScrollUpAt(this, event.x, event.y)
                // Not while flicking down to the end: only once the page has rested there
                atBottom = onPullUp != null && android.os.SystemClock.uptimeMillis() - lastScroll > SETTLE_MS && !canScrollDownAt(this, event.x, event.y)
                velocity?.recycle()
                velocity = VelocityTracker.obtain().apply { addMovement(event) }
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(event)
                val dy = event.y - downY
                val dx = event.x - downX
                if (sideDismiss != 0 && dx * sideDismiss > touchSlop && abs(dx) > abs(dy) * 1.6f &&
                    !canScrollSidewaysAt(this, event.x, event.y, -sideDismiss)) {
                    dragging = true
                    sideways = true
                    downX = event.x
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                if (pullDown && atTop && dy > touchSlop && dy > abs(dx) * 1.6f) {
                    dragging = true
                    // Starts from where the pull was recognised, so the page doesn't jump
                    downY = event.y
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                if (atBottom && -dy > touchSlop && -dy > abs(dx) * 1.6f) {
                    dragging = true
                    upward = true
                    downY = event.y
                    parent?.requestDisallowInterceptTouchEvent(true)
                    showCue()
                    return true
                }
            }
        }
        return false
    }

    /** The "↑ Places" under the page while it's pulled up */
    private fun showCue() {
        val label = pullUpLabel ?: return
        val text = cue ?: android.widget.TextView(context, null, 0, app.olauncher.R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            setTextColor(context.getColorFromAttr(app.olauncher.R.attr.primaryColor))
            gravity = android.view.Gravity.CENTER
            setPadding(0, 0, 0, (40 * resources.displayMetrics.density).toInt())
            addView(this, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM))
            cue = this
        }
        text.text = "↑ " + label
        text.alpha = 0f
        text.visibility = VISIBLE
    }

    private fun hideCue() {
        cue?.visibility = GONE
    }

    /** Pulled up: the page follows the finger up, fading, and the cue shows more the further it goes */
    private fun upTouch(event: MotionEvent, view: View): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dy = (event.y - downY).coerceAtMost(0f)
                view.translationY = dy * 0.75f
                view.alpha = 1f - (-view.translationY / (height * 0.9f)).coerceIn(0f, 0.7f)
                cue?.alpha = (-view.translationY / threshold).coerceIn(0f, 1f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                upward = false
                // Only a pull past the threshold: a flick at the end (flicking down to reach it) mustn't leave the page
                if (event.actionMasked == MotionEvent.ACTION_UP && -view.translationY > threshold) {
                    dismissing = true
                    view.animate().translationY(-height * 0.25f).alpha(0f).setDuration(160)
                        .setInterpolator(DecelerateInterpolator()).withEndAction {
                            hideCue()
                            onPullUp?.invoke()
                            // Still showing after the page change (it went nowhere): put it back. Done
                            // after the change's fade, so the page doesn't flash back as it goes
                            postDelayed({
                                dismissing = false
                                view.translationY = 0f
                                view.alpha = 1f
                            }, 400)
                        }.start()
                } else {
                    hideCue()
                    view.animate().translationY(0f).alpha(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
                }
                velocity?.recycle()
                velocity = null
            }
        }
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(event)
        velocity?.addMovement(event)
        val view = content ?: return true
        if (sideways) return sideTouch(event, view)
        if (upward) return upTouch(event, view)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dy = (event.y - downY).coerceAtLeast(0f)
                // Some give, so it feels held back a little
                view.translationY = dy * 0.75f
                view.alpha = 1f - (view.translationY / (height * 0.9f)).coerceIn(0f, 0.7f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocity?.computeCurrentVelocity(1000)
                val speed = velocity?.yVelocity ?: 0f
                dragging = false
                if (event.actionMasked == MotionEvent.ACTION_UP && (view.translationY > threshold || speed > minFling && view.translationY > touchSlop)) {
                    dismissing = true
                    view.animate().translationY(height.toFloat()).alpha(0f).setDuration(180)
                        .setInterpolator(DecelerateInterpolator()).withEndAction { onDismiss?.invoke() }.start()
                } else {
                    view.animate().translationY(0f).alpha(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
                }
                velocity?.recycle()
                velocity = null
            }
        }
        return true
    }

    /** Like a pull down, but sideways in [sideDismiss]'s direction, following the finger exactly */
    private fun sideTouch(event: MotionEvent, view: View): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dx = ((event.x - downX) * sideDismiss).coerceAtLeast(0f)
                view.translationX = dx * sideDismiss
                view.alpha = 1f - (dx / (width * 1.2f)).coerceIn(0f, 0.6f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocity?.computeCurrentVelocity(1000)
                val speed = (velocity?.xVelocity ?: 0f) * sideDismiss
                val moved = view.translationX * sideDismiss
                dragging = false
                sideways = false
                if (event.actionMasked == MotionEvent.ACTION_UP && (moved > width / 3f || speed > minFling && moved > touchSlop)) {
                    dismissing = true
                    view.animate().translationX(width.toFloat() * sideDismiss).alpha(0f).setDuration(140)
                        .setInterpolator(DecelerateInterpolator()).withEndAction { onDismiss?.invoke() }.start()
                } else {
                    view.animate().translationX(0f).alpha(1f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
                }
                velocity?.recycle()
                velocity = null
            }
        }
        return true
    }

    /** Whether something under ([x], [y]) can still scroll sideways in [direction] (1 = towards the right). */
    private fun canScrollSidewaysAt(group: ViewGroup, x: Float, y: Float, direction: Int): Boolean {
        for (i in group.childCount - 1 downTo 0) {
            val child = group.getChildAt(i)
            if (child.visibility != VISIBLE) continue
            val cx = x - child.left + group.scrollX - child.translationX
            val cy = y - child.top + group.scrollY - child.translationY
            if (cx < 0 || cy < 0 || cx > child.width || cy > child.height) continue
            if (child.canScrollHorizontally(direction)) return true
            if (child is ViewGroup && canScrollSidewaysAt(child, cx, cy, direction)) return true
        }
        return false
    }

    private companion object {
        /** How long a page must have been still at its end before a pull up counts */
        const val SETTLE_MS = 600L
    }

    /** Whether something scrollable under ([x], [y]) in [group]'s coordinates can still scroll down. */
    private fun canScrollDownAt(group: ViewGroup, x: Float, y: Float): Boolean {
        for (i in group.childCount - 1 downTo 0) {
            val child = group.getChildAt(i)
            if (child.visibility != VISIBLE) continue
            val cx = x - child.left + group.scrollX - child.translationX
            val cy = y - child.top + group.scrollY - child.translationY
            if (cx < 0 || cy < 0 || cx > child.width || cy > child.height) continue
            if (child.canScrollVertically(1)) return true
            if (child is ViewGroup && canScrollDownAt(child, cx, cy)) return true
        }
        return false
    }

    /** Whether something scrollable under ([x], [y]) in [group]'s coordinates can still scroll up. */
    private fun canScrollUpAt(group: ViewGroup, x: Float, y: Float): Boolean {
        for (i in group.childCount - 1 downTo 0) {
            val child = group.getChildAt(i)
            if (child.visibility != VISIBLE) continue
            val cx = x - child.left + group.scrollX - child.translationX
            val cy = y - child.top + group.scrollY - child.translationY
            if (cx < 0 || cy < 0 || cx > child.width || cy > child.height) continue
            if (child.canScrollVertically(-1)) return true
            if (child is ViewGroup && canScrollUpAt(child, cx, cy)) return true
        }
        return false
    }
}
