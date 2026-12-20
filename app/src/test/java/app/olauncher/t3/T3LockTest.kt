package app.olauncher.t3

import app.olauncher.helper.AppLocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3LockTest {

    private val now = 1_000_000_000L
    private val min = 60_000L
    private val quiet = T3Lock.Settings(quickSheet = false, notifications = T3Lock.Notify.SILENT)

    @Test fun notLockedWithoutAppLockOrLockdown() {
        val (state, snap) = T3Lock.resolve(null, false, null, T3Lock.Settings(), null, now)
        assertNull(state)
        assertNull(snap)
        assertNull(T3Lock.resolve(now - 1, false, null, T3Lock.Settings(), null, now).first)
    }

    @Test fun appLockGivesItsEnd() {
        val state = T3Lock.resolve(now + 30 * min, false, null, quiet, null, now).first!!
        assertEquals(now + 30 * min, state.until)
        assertFalse(state.byLockdown)
        assertEquals(quiet, state.settings)
        assertEquals(now, state.startedAt)
    }

    @Test fun lockdownWithNoEndAndNoAppLockHasNoUntil() {
        val state = T3Lock.resolve(null, true, null, T3Lock.Settings(), null, now).first!!
        assertNull(state.until)
        assertTrue(state.byLockdown)
    }

    @Test fun lockdownAndAppLockTakeTheLaterEnd() {
        assertEquals(now + 90 * min, T3Lock.resolve(now + 30 * min, true, now + 90 * min, quiet, null, now).first!!.until)
        assertEquals(now + 30 * min, T3Lock.resolve(now + 30 * min, true, now + 10 * min, quiet, null, now).first!!.until)
        assertEquals(now + 30 * min, T3Lock.resolve(now + 30 * min, true, null, quiet, null, now).first!!.until)
    }

    @Test fun addingTimeKeepsTheSnapshot() {
        val (_, snap) = T3Lock.resolve(now + 30 * min, false, null, quiet, null, now)
        val later = now + 10 * min
        val (state, snap2) = T3Lock.resolve(now + 60 * min, false, null, T3Lock.Settings(), snap, later)
        assertEquals(quiet, state!!.settings)
        assertEquals(now, state.startedAt)
        assertEquals(now + 60 * min, snap2!!.end)
    }

    @Test fun editsMidLockApplyAfterTheEndAndANewLockTakesAFreshSnapshot() {
        val (_, snap) = T3Lock.resolve(now + 30 * min, false, null, quiet, null, now)
        val during = T3Lock.resolve(now + 30 * min, false, null, T3Lock.Settings(), snap, now + 5 * min)
        assertEquals(quiet, during.first!!.settings)
        val after = now + 31 * min
        assertNull(T3Lock.resolve(now + 30 * min, false, null, T3Lock.Settings(), during.second, after).first)
        val fresh = T3Lock.resolve(after + 30 * min, false, null, T3Lock.Settings(), during.second, after).first!!
        assertEquals(T3Lock.Settings(), fresh.settings)
        assertEquals(after, fresh.startedAt)
    }

    @Test fun openEndedLockdownKeepsItsSnapshot() {
        val (_, snap) = T3Lock.resolve(null, true, null, quiet, null, now)
        assertNull(snap!!.end)
        assertEquals(quiet, T3Lock.resolve(null, true, null, T3Lock.Settings(), snap, now + 600 * min).first!!.settings)
    }

    @Test fun snapRoundTrips() {
        val snap = T3Lock.Snap(now, quiet, null)
        assertEquals(snap, T3Lock.Snap.of(snap.json().toString()))
        val ended = T3Lock.Snap(now, T3Lock.Settings(), now + min)
        assertEquals(ended, T3Lock.Snap.of(ended.json().toString()))
        assertNull(T3Lock.Snap.of("nope"))
    }

    @Test fun settingsReadDefaultsAndRoundTrip() {
        assertEquals(T3Lock.Settings(), T3Lock.Settings.of(null))
        assertEquals(T3Lock.Notify.URGENT, T3Lock.Settings.of(org.json.JSONObject()).notifications)
        val s = T3Lock.Settings(false, false, false, false, T3Lock.Notify.BY_TYPE, T3Lock.KindRule.NORMAL, T3Lock.KindRule.SILENT, T3Lock.KindRule.HOLD)
        assertEquals(s, T3Lock.Settings.of(s.json()))
        assertEquals(quiet, T3Lock.mergedSettings(null, quiet))
        assertEquals(T3Lock.Settings(), T3Lock.mergedSettings(null, null))
        assertEquals(s, T3Lock.mergedSettings(s.json(), quiet))
    }

    @Test fun whichSurfacesLock() {
        val state = T3Lock.State(now + min, false, T3Lock.Settings(quickSheet = false, paReplies = false), now)
        listOf(T3Lock.Surface.INBOX, T3Lock.Surface.OLD_MAIL, T3Lock.Surface.NEW_UPDATE, T3Lock.Surface.QUIZ, T3Lock.Surface.REPLY,
            T3Lock.Surface.APPROVAL, T3Lock.Surface.QUEUE, T3Lock.Surface.ADDED).forEach { assertTrue(it.name, T3Lock.locks(state, it)) }
        listOf(T3Lock.Surface.UPDATES, T3Lock.Surface.STATS, T3Lock.Surface.SETTINGS, T3Lock.Surface.QUICK_SHEET).forEach { assertFalse(it.name, T3Lock.locks(state, it)) }
        assertFalse(T3Lock.locks(state, T3Lock.Surface.QUIZ, pa = true))
        assertFalse(T3Lock.locks(state, T3Lock.Surface.REPLY, pa = true))
        val all = state.copy(settings = T3Lock.Settings())
        assertTrue(T3Lock.locks(all, T3Lock.Surface.QUICK_SHEET))
        assertTrue(T3Lock.locks(all, T3Lock.Surface.QUIZ, pa = true))
        assertTrue(T3Lock.locks(all, T3Lock.Surface.INBOX, pa = true))
        assertFalse(T3Lock.locks(null, T3Lock.Surface.INBOX))
    }

    @Test fun graceIsOneMinuteFromWhenItIsSeen() {
        assertEquals(now + 60_000L, T3Lock.graceEnd(now))
    }

    @Test fun agentsLine() {
        assertEquals(3, T3Lock.agentsWorking(3, offline = false))
        assertEquals(1, T3Lock.agentsWorking(1, offline = false))
        assertNull(T3Lock.agentsWorking(0, offline = false))
        assertNull(T3Lock.agentsWorking(null, offline = false))
        assertNull(T3Lock.agentsWorking(3, offline = true))
    }

    @Test fun hostPortIsExact() {
        assertEquals("192.168.1.5:3773", T3Lock.hostPort("http://192.168.1.5:3773/inbox?x=1"))
        assertEquals("192.168.1.5:3773", T3Lock.hostPort("192.168.1.5:3773"))
        assertEquals("localhost:3773", T3Lock.hostPort("LocalHost:3773/"))
        assertEquals("mac.tail.ts.net:3773", T3Lock.hostPort("https://mac.tail.ts.net.:3773"))
        assertNull(T3Lock.hostPort("192.168.1.5"))
        assertNull(T3Lock.hostPort("reddit.com/r/x"))
        assertNull(T3Lock.hostPort(""))
        assertNull(T3Lock.hostPort(null))
        assertNull(T3Lock.hostPort("host:99999"))
    }

    @Test fun onlyTheListedHostAndPortAreBlocked() {
        val hosts = listOf("192.168.1.5:3773", "100.64.0.3:3773")
        assertTrue(T3Lock.blocksAddress("http://192.168.1.5:3773/", hosts))
        assertTrue(T3Lock.blocksAddress("100.64.0.3:3773/thread/1", hosts))
        assertFalse(T3Lock.blocksAddress("http://192.168.1.5:8080/", hosts))
        assertFalse(T3Lock.blocksAddress("http://192.168.1.5/", hosts))
        assertFalse(T3Lock.blocksAddress("http://192.168.1.50:3773/", hosts))
        assertFalse(T3Lock.blocksAddress("http://192.168.1.5:3773/", emptyList()))
    }

    @Test fun macLockCountsFromItsTimeOrTheCurrentEnd() {
        val n = AppLocks.Now(now, 50_000L, 3)
        val fresh = T3Lock.applyLockCommand(emptyMap(), now - 5 * min, 30 * min, n)
        assertEquals(now + 25 * min, AppLocks.familyUntil(AppLocks.live(fresh, n), T3Lock.FAMILY))
        val twice = T3Lock.applyLockCommand(fresh, now - 4 * min, 30 * min, n)
        assertEquals(now + 55 * min, AppLocks.familyUntil(AppLocks.live(twice, n), T3Lock.FAMILY))
        val stale = T3Lock.applyLockCommand(emptyMap(), now - 60 * min, 30 * min, n)
        assertTrue(stale.isEmpty())
        val zero = T3Lock.applyLockCommand(fresh, now, 0L, n)
        assertEquals(fresh, zero)
    }
}
