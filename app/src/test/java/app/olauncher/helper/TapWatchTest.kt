package app.olauncher.helper

import android.view.MotionEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapWatchTest {

    private val watch = TapWatch(10f)

    @Test
    fun aStillFingerIsATap() {
        assertFalse(watch.follow(MotionEvent.ACTION_DOWN, 50f, 50f))
        assertFalse(watch.follow(MotionEvent.ACTION_MOVE, 55f, 45f))
        assertTrue(watch.follow(MotionEvent.ACTION_UP, 55f, 45f))
    }

    @Test
    fun aScrollThatComesBackIsNot() {
        watch.follow(MotionEvent.ACTION_DOWN, 50f, 50f)
        watch.follow(MotionEvent.ACTION_MOVE, 50f, 90f)
        assertFalse(watch.follow(MotionEvent.ACTION_UP, 50f, 50f))
    }

    @Test
    fun neitherIsACancelOrASecondFinger() {
        watch.follow(MotionEvent.ACTION_DOWN, 50f, 50f)
        assertFalse(watch.follow(MotionEvent.ACTION_CANCEL, 50f, 50f))
        watch.follow(MotionEvent.ACTION_DOWN, 50f, 50f)
        watch.follow(MotionEvent.ACTION_POINTER_DOWN, 50f, 50f)
        assertFalse(watch.follow(MotionEvent.ACTION_UP, 50f, 50f))
    }
}
