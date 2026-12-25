package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class TookTest {

    @Test fun saysHowLongEachStepTookAndLeavesOutTheQuickOnes() {
        var time = 0L
        val took = Took("day read") { time }
        took.step("places") { time += 30_000_000 }
        took.step("calls") { time += 200_000 }
        assertEquals("day read 30 ms · places 30", took.words())
    }
}
