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
    private val quiet = T3Lock.Settings(quickSheet = false, paReplies = false, notifications = T3Lock.Notify.SILENT)

    private fun at(wall: Long, elapsed: Long = wall - now + 5_000L, boot: Int = 2) = AppLocks.Now(wall, elapsed, boot)

    private fun r(appUntil: Long?, lockdown: Boolean, lockdownUntil: Long?, current: T3Lock.Settings, prev: T3Lock.Snap?, wall: Long) =
        T3Lock.resolve(appUntil, lockdown, lockdownUntil, { current }, prev, at(wall))

    @Test fun notLockedWithoutAppLockOrLockdown() {
        val (state, snap) = r(null, false, null, T3Lock.Settings(), null, now)
        assertNull(state)
        assertNull(snap)
        assertNull(r(now - 1, false, null, T3Lock.Settings(), null, now).first)
    }

    @Test fun appLockGivesItsEnd() {
        val state = r(now + 30 * min, false, null, quiet, null, now).first!!
        assertEquals(now + 30 * min, state.until)
        assertFalse(state.byLockdown)
        assertEquals(quiet, state.settings)
        assertEquals(now, state.startedAt)
    }

    @Test fun lockdownWithNoEndAndNoAppLockHasNoUntil() {
        val state = r(null, true, null, T3Lock.Settings(), null, now).first!!
        assertNull(state.until)
        assertTrue(state.byLockdown)
    }

    @Test fun lockdownAndAppLockTakeTheLaterEnd() {
        assertEquals(now + 90 * min, r(now + 30 * min, true, now + 90 * min, quiet, null, now).first!!.until)
        assertEquals(now + 30 * min, r(now + 30 * min, true, now + 10 * min, quiet, null, now).first!!.until)
        assertNull(r(now + 30 * min, true, null, quiet, null, now).first!!.until)
    }

    @Test fun addingTimeKeepsTheSnapshot() {
        val (_, snap) = r(now + 30 * min, false, null, quiet, null, now)
        val later = now + 10 * min
        val (state, snap2) = r(now + 60 * min, false, null, T3Lock.Settings(), snap, later)
        assertEquals(quiet, state!!.settings)
        assertEquals(now, state.startedAt)
        assertEquals(now + 60 * min, snap2!!.end)
    }

    @Test fun editsMidLockApplyAfterTheEndAndANewLockTakesAFreshSnapshot() {
        val (_, snap) = r(now + 30 * min, false, null, quiet, null, now)
        val during = r(now + 30 * min, false, null, T3Lock.Settings(), snap, now + 5 * min)
        assertEquals(quiet, during.first!!.settings)
        val after = now + 31 * min
        assertNull(r(now + 30 * min, false, null, T3Lock.Settings(), during.second, after).first)
        val fresh = r(after + 30 * min, false, null, T3Lock.Settings(), during.second, after).first!!
        assertEquals(T3Lock.Settings(paReplies = false), fresh.settings)
        assertEquals(after, fresh.startedAt)
    }

    @Test fun openEndedLockdownKeepsItsSnapshot() {
        val (_, snap) = r(null, true, null, quiet, null, now)
        assertNull(snap!!.end)
        assertEquals(quiet, r(null, true, null, T3Lock.Settings(), snap, now + 600 * min).first!!.settings)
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
        listOf(T3Lock.Surface.UPDATES, T3Lock.Surface.STATS, T3Lock.Surface.SETTINGS, T3Lock.Surface.QUICK_SHEET, T3Lock.Surface.REQUEST).forEach { assertFalse(it.name, T3Lock.locks(state, it)) }
        assertFalse(T3Lock.locks(state, T3Lock.Surface.QUIZ, pa = true))
        assertFalse(T3Lock.locks(state, T3Lock.Surface.REPLY, pa = true))
        val all = state.copy(settings = T3Lock.Settings())
        assertTrue(T3Lock.locks(all, T3Lock.Surface.QUICK_SHEET))
        assertTrue(T3Lock.locks(all, T3Lock.Surface.REQUEST, pa = true))
        assertTrue(T3Lock.locks(all, T3Lock.Surface.QUIZ, pa = true))
        assertTrue(T3Lock.locks(all, T3Lock.Surface.INBOX, pa = true))
        assertFalse(T3Lock.locks(null, T3Lock.Surface.INBOX))
    }

    @Test fun theAssistantSwitchAloneDecidesEveryAssistantPlace() {
        val places = listOf(T3Lock.Surface.REPLY, T3Lock.Surface.QUIZ, T3Lock.Surface.APPROVAL, T3Lock.Surface.REQUEST,
            T3Lock.Surface.QUICK_SHEET, T3Lock.Surface.QUEUE, T3Lock.Surface.ADDED)
        listOf(true, false).forEach { quick ->
            val on = T3Lock.State(now + min, false, T3Lock.Settings(quickSheet = quick, paReplies = true), now)
            val off = T3Lock.State(now + min, false, T3Lock.Settings(quickSheet = quick, paReplies = false), now)
            places.forEach {
                assertTrue("${it.name} $quick", T3Lock.locks(on, it, pa = true))
                assertFalse("${it.name} $quick", T3Lock.locks(off, it, pa = true))
                assertFalse("${it.name} $quick", T3Lock.locks(null, it, pa = true))
            }
            assertTrue(T3Lock.assistantLocked(on))
            assertFalse(T3Lock.assistantLocked(off))
            assertFalse(T3Lock.locks(on, T3Lock.Surface.REQUEST))
            assertFalse(T3Lock.locks(off, T3Lock.Surface.REQUEST))
            assertTrue(T3Lock.locks(off, T3Lock.Surface.REPLY))
        }
        assertFalse(T3Lock.assistantLocked(null))
    }

    @Test fun whatTheQuickSheetAllows() {
        fun s(quick: Boolean, pa: Boolean) = T3Lock.State(now + min, false, T3Lock.Settings(quickSheet = quick, paReplies = pa), now)
        assertEquals(T3Lock.Sheet.OPEN, T3Lock.sheet(null, true))
        assertEquals(T3Lock.Sheet.OPEN, T3Lock.sheet(s(false, false), true))
        assertEquals(T3Lock.Sheet.NO_ASSISTANT, T3Lock.sheet(s(false, true), true))
        assertEquals(T3Lock.Sheet.ASSISTANT_ONLY, T3Lock.sheet(s(true, false), true))
        assertEquals(T3Lock.Sheet.LOCKED, T3Lock.sheet(s(true, false), false))
        assertEquals(T3Lock.Sheet.LOCKED, T3Lock.sheet(s(true, true), true))
    }

    @Test fun assistantOnlySheetHasNoUpdateChoices() {
        assertEquals(setOf(T3QuickItem.ATTACH_FILE, T3QuickItem.TAKE_PHOTO, T3QuickItem.ATTACH_IMAGE, T3QuickItem.SCREENSHOTS, T3QuickItem.ADD_SCREEN),
            T3QuickRules.menu(T3QuickMode.NEW, true, assistantOnly = true))
    }

    @Test fun graceIsOneMinutePerLock() {
        val state = T3Lock.State(now + 30 * min, false, quiet, now)
        val g = T3Lock.grace(null, state, now, 1_000L)
        assertEquals(61_000L, g.endsAt)
        assertEquals(30_000L, T3Lock.graceLeft(g, 31_000L))
        assertEquals(g, T3Lock.grace(g, state, now + 10 * min, 999_000L))
        assertEquals(0L, T3Lock.graceLeft(g, 999_000L))
        val late = T3Lock.grace(null, state, now + 20_000L, 1_000L)
        assertEquals(41_000L, late.endsAt)
        val longAfter = T3Lock.grace(null, state, now + 10 * min, 1_000L)
        assertEquals(0L, T3Lock.graceLeft(longAfter, 1_000L))
        val clockBack = T3Lock.grace(null, state, now - 5 * min, 1_000L)
        assertEquals(61_000L, clockBack.endsAt)
        val next = T3Lock.grace(g, state.copy(startedAt = now + 40 * min), now + 40 * min, 5_000_000L)
        assertEquals(5_060_000L, next.endsAt)
    }

    @Test fun untimedLockdownHasNoUntilEvenWithAnAppLock() {
        val state = r(now + 30 * min, true, null, quiet, null, now).first!!
        assertNull(state.until)
        assertTrue(state.byLockdown)
    }

    @Test fun snapshotFollowsTheLockNotTheWallClock() {
        val (_, snap) = T3Lock.resolve(now + 30 * min, false, null, { quiet }, null, AppLocks.Now(now, 10_000L, 4))
        val clockJumped = AppLocks.Now(now + 120 * min, 20_000L, 4)
        val kept = T3Lock.resolve(now + 150 * min, false, null, { T3Lock.Settings() }, snap, clockJumped).first!!
        assertEquals(quiet, kept.settings)
        assertEquals(now, kept.startedAt)
        val afterReboot = AppLocks.Now(now + 40 * min, 1_000L, 5)
        val fresh = T3Lock.resolve(now + 70 * min, false, null, { T3Lock.Settings() }, snap, afterReboot).first!!
        assertEquals(T3Lock.Settings(paReplies = false), fresh.settings)
    }

    @Test fun settingsAreReadOnlyForANewSnapshot() {
        var reads = 0
        val read = { reads++; quiet }
        val (_, snap) = T3Lock.resolve(now + 30 * min, false, null, read, null, at(now))
        T3Lock.resolve(now + 30 * min, false, null, read, snap, at(now + min))
        assertEquals(1, reads)
        T3Lock.resolve(null, false, null, read, snap, at(now + min))
        assertEquals(1, reads)
    }

    @Test fun serverSettingsComeFromTheInboxSettings() {
        val json = org.json.JSONObject().put("settings", org.json.JSONObject().put("t3Lock", quiet.json()).put("icons", org.json.JSONArray())).toString()
        assertEquals(quiet, T3Lock.Settings.of(T3Lock.serverSettings(json)))
        assertNull(T3Lock.serverSettings("{}"))
        assertNull(T3Lock.serverSettings(null))
        assertNull(T3Lock.serverSettings("nope"))
    }

    @Test fun refusedInlineReplyIsKeptInTheDraft() {
        assertEquals("hi", T3Lock.keptReply("", "hi"))
        assertEquals("a\nhi", T3Lock.keptReply("a \n", "hi"))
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
        assertEquals("[::1]:3773", T3Lock.hostPort("http://[::1]:3773/"))
        assertEquals("192.168.1.5:3773", T3Lock.hostPort("http://user@192.168.1.5:3773"))
        assertNull(T3Lock.hostPort(""))
        assertNull(T3Lock.hostPort(null))
        assertNull(T3Lock.hostPort("host:99999"))
        assertNull(T3Lock.hostPort("a:b:c"))
        assertNull(T3Lock.hostPort("ftp://host"))
    }

    @Test fun hostPortDefaultsToTheSchemesPort() {
        assertEquals("192.168.1.5:80", T3Lock.hostPort("192.168.1.5"))
        assertEquals("192.168.1.5:80", T3Lock.hostPort("http://192.168.1.5/x"))
        assertEquals("mac.local:443", T3Lock.hostPort("https://mac.local"))
        assertEquals("reddit.com:80", T3Lock.hostPort("reddit.com/r/x"))
        assertEquals("[::1]:443", T3Lock.hostPort("https://[::1]/"))
        assertTrue(T3Lock.blocksAddress("https://mac.local/", listOf("mac.local:443")))
        assertTrue(T3Lock.blocksAddress("mac.local", listOf("http://mac.local")))
        assertFalse(T3Lock.blocksAddress("https://mac.local/", listOf("mac.local:80")))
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

    @Test fun lockRunningAtInstallIsHeldUntilNothingRuns() {
        assertTrue(T3Lock.hold(null, true))
        assertFalse(T3Lock.hold(null, false))
        assertTrue(T3Lock.hold(true, true))
        assertFalse(T3Lock.hold(true, false))
        assertFalse(T3Lock.hold(false, true))
    }

    @Test fun heldLockKeepsAssistantAsLockedAsBefore() {
        val open = T3Lock.State(null, true, T3Lock.Settings(quickSheet = true, paReplies = false), 1L, held = true)
        assertTrue(T3Lock.locks(open, T3Lock.Surface.QUICK_SHEET, pa = true))
        assertTrue(T3Lock.locks(open, T3Lock.Surface.APPROVAL, pa = true))
        assertTrue(T3Lock.locks(open, T3Lock.Surface.ADDED, pa = true))
        assertTrue(T3Lock.locks(open, T3Lock.Surface.QUEUE, pa = true))
        assertFalse(T3Lock.locks(open, T3Lock.Surface.REPLY, pa = true))
        assertFalse(T3Lock.locks(open, T3Lock.Surface.QUIZ, pa = true))
        assertFalse(T3Lock.assistantLocked(open))
        assertEquals(T3Lock.Sheet.LOCKED, T3Lock.sheet(open, true))
        val loose = open.copy(settings = T3Lock.Settings(quickSheet = false, paReplies = false))
        assertFalse(T3Lock.locks(loose, T3Lock.Surface.QUICK_SHEET, pa = true))
        val shut = open.copy(settings = T3Lock.Settings(quickSheet = false, paReplies = true))
        assertTrue(T3Lock.locks(shut, T3Lock.Surface.QUICK_SHEET, pa = true))
        assertTrue(T3Lock.assistantLocked(shut))
    }

    @Test fun aNewLockNeverLocksTheAssistantByItself() {
        val (first, _) = T3Lock.resolve(now + min, false, null, { T3Lock.Settings(paReplies = true) }, null, app.olauncher.helper.AppLocks.Now(now, 5_000L, 1))
        assertFalse(first!!.settings.paReplies)
    }
}
