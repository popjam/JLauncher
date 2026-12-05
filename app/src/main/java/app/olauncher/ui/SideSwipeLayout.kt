package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.SeekBar
import kotlin.math.abs

/**
 * Swiping sideways on a page that's one of a row of pages (settings categories, a stat's settings):
 * the page follows the finger; let go far or fast enough and [onSwipe] is asked to go that way (1 = to
 * the next, swiping left; -1 = to the one before, swiping right). It returns whether there was one to
 * go to: the page then slides out and back in from the other side, built again by the caller; if not it
 * springs back. Only clearly sideways drags are taken, so scrolling, taps, holds and the pulls of a
 * [PullDismissLayout] around it still work; a slider or text box under the finger keeps its drag.
 */
class SideSwipeLayout(context: Context) : FrameLayout(context) {

    /** Asked to go to the next (1) or previous (-1) page; true when it went (and rebuilt the page) */
    var onSwipe: ((Int) -> Boolean)? = null

    /** No swipes while this says so (a list in select mode) */
    var locked: () -> Boolean = { false }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var blocked = false
    private var velocity: VelocityTracker? = null

    private val content: View? get() = if (childCount > 0) getChildAt(0) else null

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (onSwipe == null || locked()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragging = false
                blocked = keepsDrag(this, event.x, event.y)
                velocity?.recycle()
                velocity = VelocityTracker.obtain().apply { addMovement(event) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (blocked) return false
                velocity?.addMovement(event)
                val dx = event.x - downX
                val dy = event.y - downY
                if (abs(dx) > touchSlop * 1.5f && abs(dx) > abs(dy) * 1.8f) {
                    dragging = true
                    downX = event.x
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(event)
        velocity?.addMovement(event)
        val view = content ?: return true
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                view.translationX = dx
                view.alpha = 1f - (abs(dx) / (width * 1.2f)).coerceIn(0f, 0.6f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocity?.computeCurrentVelocity(1000)
                val speed = velocity?.xVelocity ?: 0f
                val moved = view.translationX
                dragging = false
                // Swiping left (moved < 0) goes to the next page
                val direction = if (moved < 0) 1 else -1
                val far = abs(moved) > width / 4f || abs(speed) > minFling && abs(moved) > touchSlop && speed * moved > 0
                if (event.actionMasked == MotionEvent.ACTION_UP && far) {
                    view.animate().translationX(-direction * width.toFloat()).alpha(0f).setDuration(120)
                        .setInterpolator(DecelerateInterpolator()).withEndAction {
                            if (onSwipe?.invoke(direction) == true) {
                                // The new page comes in from the side the finger came from
                                view.translationX = direction * width * 0.4f
                                view.alpha = 0f
                            }
                            view.animate().translationX(0f).alpha(1f).setDuration(160).setInterpolator(DecelerateInterpolator()).start()
                        }.start()
                } else {
                    view.animate().translationX(0f).alpha(1f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
                }
                velocity?.recycle()
                velocity = null
            }
        }
        return true
    }

    /** Whether what's under ([x], [y]) has a sideways drag of its own: a slider, a text box, something scrolling sideways */
    private fun keepsDrag(group: ViewGroup, x: Float, y: Float): Boolean {
        for (i in group.childCount - 1 downTo 0) {
            val child = group.getChildAt(i)
            if (child.visibility != VISIBLE) continue
            val cx = x - child.left + group.scrollX - child.translationX
            val cy = y - child.top + group.scrollY - child.translationY
            if (cx < 0 || cy < 0 || cx > child.width || cy > child.height) continue
            if (child is SeekBar || child is EditText || child is ColorWheelView || child is WheelPicker) return true
            if (child.canScrollHorizontally(1) || child.canScrollHorizontally(-1)) return true
            if (child is ViewGroup && keepsDrag(child, cx, cy)) return true
        }
        return false
    }
}
