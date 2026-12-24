package app.olauncher.t3

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AvatarArrivalTest {

    private val arrival = AvatarArrival()

    @Test
    fun nothingIsDueWithoutAnArrival() = assertFalse(arrival.check(1_000, true))

    @Test
    fun anArrivalIsDueOnce() {
        arrival.arrive()
        arrival.arrive()
        assertTrue(arrival.check(1_000, true))
        arrival.played()
        assertFalse(arrival.check(1_100, true))
    }

    @Test
    fun anArrivalWaitsForFocusHoweverLong() {
        arrival.arrive()
        assertTrue(arrival.check(1_000, false))
        assertTrue(arrival.check(900_000, true))
    }

    @Test
    fun aPopupOverHomeStartsTheWaitAgain() {
        arrival.arrive()
        assertTrue(arrival.check(1_000, true))
        assertTrue(arrival.check(1_100, false))
        assertTrue(arrival.check(20_000, true))
    }

    @Test
    fun anArrivalLapsesWhenItCannotPlay() {
        arrival.arrive()
        assertTrue(arrival.check(1_000, true))
        assertTrue(arrival.check(1_000 + AvatarArrival.WAIT_MS, true))
        assertFalse(arrival.check(1_001 + AvatarArrival.WAIT_MS, true))
        arrival.arrive()
        assertTrue(arrival.check(60_000, true))
    }
}
