package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedrawGateTest {

    @Test fun drawsAtOnceWithNoFingerOnThePage() {
        assertTrue(RedrawGate().draws())
    }

    @Test fun aRedrawAskedForDuringATouchComesOnceTheFingerIsUp() {
        val gate = RedrawGate()
        gate.touched()
        assertFalse(gate.draws())
        assertFalse(gate.draws())
        assertTrue(gate.letGo())
        assertTrue(gate.draws())
        gate.touched()
        assertFalse(gate.letGo())
    }

    @Test fun aRedrawAskedForWhileDrawingComesAfterIt() {
        val gate = RedrawGate()
        var asked = true
        assertTrue(gate.draw { asked = gate.draws() })
        assertFalse(asked)
        assertFalse(gate.draw {})
    }

    @Test fun oneAskedForWhileDrawingUnderAFingerWaitsForTheFinger() {
        val gate = RedrawGate()
        gate.touched()
        assertFalse(gate.draw { gate.draws() })
        assertTrue(gate.letGo())
    }

    @Test fun aPageThatWentForgetsItsTouch() {
        val gate = RedrawGate()
        gate.touched()
        gate.draws()
        gate.forget()
        assertTrue(gate.draws())
        assertFalse(gate.letGo())
    }

    @Test fun aFailedDrawDoesNotBlockTheNext() {
        val gate = RedrawGate()
        runCatching { gate.draw { error("no") } }
        assertTrue(gate.draws())
    }
}
