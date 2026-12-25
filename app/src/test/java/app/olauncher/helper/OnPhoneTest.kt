package app.olauncher.helper

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnPhoneTest {

    @Test
    fun aReadWithNothingKeptIsShort() {
        OnPhone.only {
            assertFalse(OnPhone.short)
            OnPhone.nothingKept()
            assertTrue(OnPhone.short)
        }
        assertFalse(OnPhone.short)
    }

    @Test
    fun theNextReadStartsAfresh() {
        OnPhone.only { OnPhone.nothingKept() }
        OnPhone.only { assertFalse(OnPhone.short) }
    }

    @Test
    fun outsideAReadItMeansNothing() {
        OnPhone.nothingKept()
        assertFalse(OnPhone.short)
    }
}
