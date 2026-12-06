package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PullGestureTest {

    private val slop = 16f

    private fun start(dx: Float, dy: Float, step: Float, up: Boolean = false, down: Boolean = false, downOn: Boolean = true, upOn: Boolean = true) =
        PullGesture.start(dx, dy, step, slop, canScrollUp = up, canScrollDown = down, downOn = downOn, upOn = upOn)

    @Test fun smallOrSidewaysMovesDontPull() {
        assertEquals(PullGesture.NONE, start(0f, 10f, 5f))
        assertEquals(PullGesture.NONE, start(0f, -16f, -5f))
        assertEquals(PullGesture.NONE, start(30f, 40f, 5f))
        assertEquals(PullGesture.NONE, start(-30f, -40f, -5f))
    }

    @Test fun pullsDownAtTheTopAndUpAtTheBottom() {
        assertEquals(PullGesture.DOWN, start(2f, 30f, 4f))
        assertEquals(PullGesture.UP, start(2f, -30f, -4f))
    }

    @Test fun waitsWhileThePageCanStillScrollThatWay() {
        assertEquals(PullGesture.NONE, start(0f, 30f, 4f, up = true))
        assertEquals(PullGesture.NONE, start(0f, -30f, -4f, down = true))
        // The other way scrolling doesn't matter
        assertEquals(PullGesture.UP, start(0f, -30f, -4f, up = true))
        assertEquals(PullGesture.DOWN, start(0f, 30f, 4f, down = true))
    }

    @Test fun carriesOnFromAScrollThatReachedTheEnd() {
        // 300px up since the finger went down, the page now at its bottom, the finger still going up
        assertEquals(PullGesture.UP, start(10f, -300f, -6f))
        // Reached it but the finger is turning back: not yet
        assertEquals(PullGesture.NONE, start(10f, -300f, 3f))
        assertEquals(PullGesture.NONE, start(10f, 300f, -3f))
    }

    @Test fun onlyThePullsTurnedOn() {
        assertEquals(PullGesture.NONE, start(0f, 30f, 4f, downOn = false))
        assertEquals(PullGesture.NONE, start(0f, -30f, -4f, upOn = false))
    }

    @Test fun sameRulesToLetGoBothWays() {
        val threshold = 300f
        val minFling = 400f
        assertTrue(PullGesture.counts(301f, 0f, threshold, slop, minFling))
        assertFalse(PullGesture.counts(200f, 0f, threshold, slop, minFling))
        // A fling counts once it moved past the slop
        assertTrue(PullGesture.counts(40f, 900f, threshold, slop, minFling))
        assertFalse(PullGesture.counts(10f, 900f, threshold, slop, minFling))
        // Flung back the other way doesn't
        assertFalse(PullGesture.counts(40f, -900f, threshold, slop, minFling))
    }

    @Test fun aFlickThatOnlyReachedTheEndDoesntLeave() {
        val threshold = 300f
        val minFling = 400f
        // Carried on from a scroll: only the distance counts
        assertFalse(PullGesture.counts(40f, 900f, threshold, slop, minFling, continued = true))
        assertTrue(PullGesture.counts(301f, 900f, threshold, slop, minFling, continued = true))
        assertTrue(PullGesture.continued(-300f, slop))
        assertFalse(PullGesture.continued(-20f, slop))
    }

    @Test fun scrollingPagesLetThePullsTakeOverOthersKeepTheGesture() {
        assertTrue(PullGesture.scrollerClaim(2f, 20f, slop, verticalScroller = true))
        // A sideways swipe, a hold (no move), a drag on something that doesn't scroll
        assertFalse(PullGesture.scrollerClaim(30f, 10f, slop, verticalScroller = true))
        assertFalse(PullGesture.scrollerClaim(0f, 0f, slop, verticalScroller = true))
        assertFalse(PullGesture.scrollerClaim(0f, 30f, slop, verticalScroller = false))
    }
}
