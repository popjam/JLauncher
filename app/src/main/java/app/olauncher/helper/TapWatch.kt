package app.olauncher.helper

import android.view.MotionEvent
import kotlin.math.abs

internal class TapWatch(private val slop: Float) {

    private var downX = 0f
    private var downY = 0f
    private var still = false

    fun follow(action: Int, x: Float, y: Float): Boolean {
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                downX = x
                downY = y
                still = true
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> still = false
            else -> if (abs(x - downX) > slop || abs(y - downY) > slop) still = false
        }
        return action == MotionEvent.ACTION_UP && still
    }
}
