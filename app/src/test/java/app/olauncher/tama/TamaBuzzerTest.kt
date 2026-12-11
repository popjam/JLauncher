package app.olauncher.tama

import org.junit.Assert.assertEquals
import org.junit.Test

class TamaBuzzerTest {

    private val rate = TamaBuzzer.RATE
    private val ring = TamaBuzzer.RING_FRAMES

    @Test
    fun soundCutShortStopsWhereTheCoreGotPlusTheRing() {
        // A 500 ms sound let go after 100 ms: the track plays 100 ms and the ring, not stopping the moment the core does
        val frames = rate / 2 + ring
        assertEquals(rate / 10 + ring, TamaBuzzer.stopFrame(100, frames))
    }

    @Test
    fun soundThatRanItsCoursePlaysOutWhole() {
        // A 30 ms beep the core reports over a frame or two later (output latency) is never cut
        val frames = rate * 30 / 1000 + ring
        assertEquals(frames, TamaBuzzer.stopFrame(30, frames))
        assertEquals(frames, TamaBuzzer.stopFrame(48, frames))
    }

    @Test
    fun neverBeforeTheStart() {
        assertEquals(ring, TamaBuzzer.stopFrame(0, rate))
        assertEquals(0, TamaBuzzer.stopFrame(-5000, rate))
    }
}
