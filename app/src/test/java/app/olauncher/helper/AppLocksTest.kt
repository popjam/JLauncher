package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLocksTest {

    private val hour = 3_600_000L
    private val now = AppLocks.Now(wall = 1_000_000_000L, elapsed = 50_000L, boot = 3)

    @Test fun lockStartsFromNow() {
        val locks = AppLocks.lock(emptyMap(), "a", hour, now)
        assertEquals(AppLocks.Lock(now.wall + hour, now.elapsed + hour, 3), locks["a"])
        assertEquals(mapOf("a" to now.wall + hour), AppLocks.live(locks, now))
    }

    @Test fun lockAtLeastNeverAddsOnTop() {
        val long = AppLocks.lock(emptyMap(), "a", 12 * hour, now)
        assertEquals(now.wall + 12 * hour, AppLocks.live(AppLocks.lockAtLeast(long, "a", 3 * hour, now), now)["a"])
        assertEquals(now.wall + 72 * hour, AppLocks.live(AppLocks.lockAtLeast(long, "a", 72 * hour, now), now)["a"])
    }

    @Test fun lockAgainAddsToTheEnd() {
        val once = AppLocks.lock(emptyMap(), "a", hour, now)
        val later = now.copy(wall = now.wall + 10 * 60_000L, elapsed = now.elapsed + 10 * 60_000L)
        val twice = AppLocks.lock(once, "a", hour, later)
        assertEquals(now.wall + 2 * hour, AppLocks.live(twice, later)["a"])
    }

    @Test fun lockAfterExpiryStartsFresh() {
        val once = AppLocks.lock(emptyMap(), "a", hour, now)
        val later = now.copy(wall = now.wall + 2 * hour, elapsed = now.elapsed + 2 * hour)
        assertTrue(AppLocks.live(once, later).isEmpty())
        assertEquals(later.wall + hour, AppLocks.live(AppLocks.lock(once, "a", hour, later), later)["a"])
    }

    @Test fun changingTheClockDoesNotEndItEarly() {
        val locks = AppLocks.lock(emptyMap(), "a", hour, now)
        val clockMoved = now.copy(wall = now.wall + 5 * hour, elapsed = now.elapsed + 60_000L)
        assertEquals(hour - 60_000L, AppLocks.msLeft(locks.getValue("a"), clockMoved))
    }

    @Test fun afterRestartTheWallClockCounts() {
        val locks = AppLocks.lock(emptyMap(), "a", hour, now)
        val rebooted = AppLocks.Now(wall = now.wall + 30 * 60_000L, elapsed = 1_000L, boot = 4)
        assertEquals(30 * 60_000L, AppLocks.msLeft(locks.getValue("a"), rebooted))
    }

    @Test fun pruneDropsOnlyExpired() {
        var locks = AppLocks.lock(emptyMap(), "a", hour, now)
        locks = AppLocks.lock(locks, "b", hour, now)
        locks = locks + ("c" to AppLocks.Lock(now.wall - 1, now.elapsed - 1, 3))
        assertEquals(setOf("a", "b"), AppLocks.prune(locks, now).keys)
    }

    @Test fun aLockLockdownCoversIsKeptButNotShown() {
        assertNull(AppLocks.shown(now.wall + hour, takenByLockdown = true))
        assertEquals(now.wall + hour, AppLocks.shown(now.wall + hour, takenByLockdown = false))
        assertNull(AppLocks.shown(null, takenByLockdown = false))
    }

    @Test fun encodeDecodeRoundTrip() {
        val locks = AppLocks.lock(AppLocks.lock(emptyMap(), "a", hour, now), "b.c", 2 * hour, now)
        assertEquals(locks, AppLocks.decode(AppLocks.encode(locks)))
        assertTrue(AppLocks.decode("nonsense").isEmpty())
        assertTrue(AppLocks.decode(null).isEmpty())
    }

    @Test fun siteTakesTheLatestEnd() {
        val live = mapOf("fb" to 100L, "fblite" to 300L, "other" to 900L)
        val sites = mapOf("fb" to listOf("facebook.com"), "fblite" to listOf("facebook.com"), "other" to listOf("x.com"))
        val matches = { host: String, site: String -> host == site || host.endsWith(".$site") }
        assertEquals(300L, AppLocks.siteUntil(live, "m.facebook.com", { sites[it].orEmpty() }, matches))
        assertNull(AppLocks.siteUntil(live, "reddit.com", { sites[it].orEmpty() }, matches))
    }

    @Test fun leftRoundsUpMinutes() {
        assertEquals("1m", AppLocks.left(1_000L))
        assertEquals("58m", AppLocks.left(57 * 60_000L + 1))
        assertEquals("1h", AppLocks.left(hour))
        assertEquals("1h 20m", AppLocks.left(hour + 19 * 60_000L + 30_000L))
    }

    @Test fun nextChangeIsTheNextMinuteOrEnd() {
        assertNull(AppLocks.nextChange(emptyMap(), 0L))
        assertEquals(30_000L, AppLocks.nextChange(mapOf("a" to 10 * 60_000L), 0L))
        assertEquals(5_000L, AppLocks.nextChange(mapOf("a" to 10 * 60_000L + 5_000L), 0L))
        assertEquals(1_000L, AppLocks.nextChange(mapOf("a" to 200L), 0L))
    }

    @Test fun remoteJsonShape() {
        val json = AppLocks.remoteJson(listOf(AppLocks.Remote(5L, null, listOf("b.com", "a.com"), "Netflix")))
        val o = json.getJSONObject(0)
        assertEquals(5L, o.getLong("until"))
        assertTrue(o.isNull("bundle"))
        assertEquals("a.com", o.getJSONArray("sites").getString(0))
        assertEquals("Netflix", o.getString("tv"))
    }

    @Test fun lockingOneYouTubeLocksThemAll() {
        val locks = AppLocks.lock(emptyMap(), "com.google.android.youtube", hour, now)
        val live = AppLocks.live(locks, now)
        assertEquals(now.wall + hour, AppLocks.familyUntil(live, "app.revanced.android.youtube"))
        assertEquals(now.wall + hour, AppLocks.familyUntil(live, "org.smarttube.stable"))
        assertNull(AppLocks.familyUntil(live, "com.google.android.apps.youtube.music"))
        assertNull(AppLocks.familyUntil(live, "com.reddit.frontpage"))
        val again = AppLocks.lock(locks, "app.revanced.android.youtube", hour, now)
        assertEquals(now.wall + 2 * hour, AppLocks.familyUntil(AppLocks.live(again, now), "com.google.android.youtube"))
    }

    @Test fun lockdownOnYouTubeKeepsReVancedsLock() {
        val locks = AppLocks.lock(emptyMap(), "app.revanced.android.youtube", hour, now)
        assertEquals(locks.keys, AppLocks.prune(locks, now).keys)
    }

    @Test fun t3FamilyAlwaysReachesTheMac() {
        val live = mapOf("com.t3tools.t3code" to 5_000L, "com.google.android.youtube" to 9_000L)
        val t3 = AppLocks.t3Remote(live)!!
        assertEquals(5_000L, t3.until)
        assertEquals("com.t3tools.t3mod", t3.bundle)
        assertTrue(t3.sites.isEmpty())
        assertNull(AppLocks.t3Remote(mapOf("com.google.android.youtube" to 9_000L)))
    }

    @Test fun lockAppCommandsRunEvenWithTheMacSwitchedOff() {
        assertTrue(AppLocks.runsFromMac(macOn = false, type = "lockApp"))
        assertTrue(AppLocks.runsFromMac(macOn = true, type = "break"))
        assertTrue(!AppLocks.runsFromMac(macOn = false, type = "break"))
        assertTrue(!AppLocks.runsFromMac(macOn = false, type = "start"))
    }

    @Test fun assistantCommandsRunEvenWithTheMacSwitchedOff() {
        assertTrue(AppLocks.runsFromMac(macOn = false, type = "start", from = "assistant"))
        assertTrue(AppLocks.runsFromMac(macOn = false, type = "set", from = "assistant"))
        assertTrue(!AppLocks.runsFromMac(macOn = false, type = "set", from = "mac"))
        assertTrue(!AppLocks.runsFromMac(macOn = true, type = "start", from = "assistant", assistantOn = false))
        assertTrue(!AppLocks.runsFromMac(macOn = true, type = "lockApp", from = "assistant", assistantOn = false))
        assertTrue(AppLocks.runsFromMac(macOn = true, type = "start", from = "mac", assistantOn = false))
    }

    @Test fun remoteLockRunsUntilItsEnd() {
        assertEquals(2 * hour, AppLocks.remoteMs(at = 0L, ms = 0L, until = now.wall + 2 * hour, wallNow = now.wall))
        assertEquals(hour, AppLocks.remoteMs(at = now.wall - hour, ms = 2 * hour, until = 0L, wallNow = now.wall))
        assertTrue(AppLocks.remoteMs(at = now.wall - 3 * hour, ms = 2 * hour, until = 0L, wallNow = now.wall) < 0L)
        assertTrue(AppLocks.remoteMs(at = 0L, ms = 0L, until = 0L, wallNow = now.wall) < 0L)
    }
}
