package app.olauncher.helper

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MacWatchTest {

    private val min = 60_000L
    private val t0 = 1_800_000_000_000L

    private fun seen(beat: Long, sleep: Long = 0L, alive: List<Pair<Long, Long>> = emptyList()) = MacWatch.Seen(beat, sleep, alive)

    @Test
    fun stoppedOnlyDuringLockdownAfterTenMinutes() {
        assertFalse(MacWatch.stopped(seen(t0), macLocked = true, now = t0 + 10 * min))
        assertTrue(MacWatch.stopped(seen(t0), macLocked = true, now = t0 + 11 * min))
        assertFalse(MacWatch.stopped(seen(t0), macLocked = false, now = t0 + 60 * min))
        // Never seen: nothing to say
        assertFalse(MacWatch.stopped(seen(0L), macLocked = true, now = t0))
        // Said it went to sleep (or shut down) after its last heartbeat
        assertFalse(MacWatch.stopped(seen(t0, sleep = t0 + 1), macLocked = true, now = t0 + 60 * min))
        // An old sleep, then heartbeats again, then nothing
        assertTrue(MacWatch.stopped(seen(t0, sleep = t0 - 30 * min), macLocked = true, now = t0 + 60 * min))
    }

    @Test
    fun aStretchOpensOnceAndEndsWhenTheMacIsBack() {
        var (log, started) = MacWatch.step(emptyList(), seen(t0), true, t0 + 11 * min)
        assertTrue(started)
        assertEquals(listOf(MacWatch.Outage(t0, 0L)), log)
        // Looked at again: the same stretch, not a new one
        MacWatch.step(log, seen(t0), true, t0 + 20 * min).let { (l, s) -> log = l; started = s }
        assertFalse(started)
        assertEquals(1, log.size)
        assertTrue(log.single().open)
        // Back at t0+30: ended where its heartbeats came back
        MacWatch.step(log, seen(t0 + 32 * min, alive = listOf(t0 - 60 * min to t0, t0 + 30 * min to t0 + 32 * min)), true, t0 + 33 * min)
            .let { (l, s) -> log = l; started = s }
        assertFalse(started)
        assertEquals(listOf(MacWatch.Outage(t0, t0 + 30 * min)), log)
        // Lockdown ended while it was away, with no heartbeat since: ended now
        val (ended, _) = MacWatch.step(listOf(MacWatch.Outage(t0, 0L)), seen(t0), false, t0 + 40 * min)
        assertEquals(t0 + 40 * min, ended.single().end)
    }

    @Test
    fun backAndGoneAgainIsANewStretch() {
        val (log, started) = MacWatch.step(listOf(MacWatch.Outage(t0, 0L)), seen(t0 + 30 * min, alive = listOf(t0 + 20 * min to t0 + 30 * min)), true, t0 + 45 * min)
        assertTrue(started)
        assertEquals(listOf(MacWatch.Outage(t0, t0 + 20 * min), MacWatch.Outage(t0 + 30 * min, 0L)), log)
    }

    @Test
    fun logRoundTrips() {
        val log = listOf(MacWatch.Outage(t0, t0 + min, unclean = true), MacWatch.Outage(t0 + 5 * min, 0L))
        assertEquals(log, MacWatch.decode(MacWatch.encode(log)))
        assertEquals(emptyList<MacWatch.Outage>(), MacWatch.decode("nonsense"))
    }

    @Test
    fun uncleanExitsAreLoggedOnce() {
        val events = MacWatch.events(JSONObject()
            .put("-b", JSONObject().put("id", "u2").put("type", "unclean").put("since", t0).put("at", t0 + 5 * min).put("locked", true))
            .put("-a", JSONObject().put("id", "x").put("type", "other")))
        assertEquals(listOf("u2"), events.map { it.id })
        val e = events.single()
        // Not noticed by the phone: added
        val (log, added) = MacWatch.addUnclean(emptyList(), e)
        assertTrue(added)
        assertEquals(listOf(MacWatch.Outage(t0, t0 + 5 * min, unclean = true)), log)
        // Noticed already: marked, not added again
        val (marked, again) = MacWatch.addUnclean(listOf(MacWatch.Outage(t0 + min, 0L)), e)
        assertFalse(again)
        assertTrue(marked.single().unclean)
        // Lockdown wasn't on: nothing
        assertFalse(MacWatch.addUnclean(emptyList(), e.copy(locked = false)).second)
        assertNull(MacWatch.decode(null).firstOrNull())
    }
}
