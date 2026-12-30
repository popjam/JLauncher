package app.olauncher.alarm

import app.olauncher.alarm.AlarmHold.Errand
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmHoldTest {

    private fun returns(rings: Boolean = true, inFront: Boolean = false, screenOn: Boolean = true, inCall: Boolean = false, onErrand: Boolean = false, app: String? = "com.reddit.frontpage") =
        AlarmHold.returns(rings, inFront, screenOn, inCall, onErrand, app)

    @Test
    fun aRingingAlarmComesBackFromAnyApp() {
        assertTrue(returns())
        assertTrue(returns(app = null))
        assertTrue(returns(app = "app.olauncher"))
        assertTrue(returns(app = "com.android.systemui"))
    }

    @Test
    fun itStaysAwayWhenItShould() {
        assertFalse(returns(rings = false))
        assertFalse(returns(inFront = true))
        assertFalse(returns(screenOn = false))
        assertFalse(returns(inCall = true))
        assertFalse(returns(onErrand = true))
        assertFalse(returns(app = "com.android.phone"))
        assertFalse(AlarmHold.returns(true, false, true, false, false, "app.olauncher", "com.android.phone"))
    }

    @Test
    fun switchingNfcOnMayOnlyOpenSettings() {
        fun nfc(ms: Long = 30_000, done: Boolean = false, app: String? = "com.android.settings") = AlarmHold.errandGoesOn(Errand.NFC, ms, done, app, "app.olauncher")
        assertTrue(nfc())
        assertTrue(nfc(app = null))
        assertFalse(nfc(app = "com.reddit.frontpage"))
        assertFalse(nfc(ms = 0))
        assertFalse(nfc(done = true))
        assertFalse(AlarmHold.errandGoesOn(null, 30_000, false, null, "app.olauncher"))
    }
}
