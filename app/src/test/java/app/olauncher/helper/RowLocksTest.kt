package app.olauncher.helper

import app.olauncher.helper.AppLocks.Now
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RowLocksTest {

    private val hour = 3_600_000L
    private val now = Now(wall = 1_000_000_000_000L, elapsed = 50_000_000L, boot = 7)
    private val place = RowLocks.key("placePageFragment", "4")

    @Test
    fun aLockedT3FolderShowsOnlyTheWayToTheWaitingRequests() {
        val children = listOf("assistant", "inbox", "old", "updates", "stats", "usage")
        assertEquals(listOf("inbox"), RowLocks.behindLock("t3", true, children))
        assertEquals(children, RowLocks.behindLock("t3", false, children))
        assertEquals(children, RowLocks.behindLock("massage", true, children))
    }

    @Test
    fun eachPressAddsTheSameAgain() {
        val once = RowLocks.add(emptyMap(), place, hour, now)
        assertEquals(now.wall + hour, RowLocks.until(once, place, now))
        val twice = RowLocks.add(once, place, hour, now)
        assertEquals(now.wall + 2 * hour, RowLocks.until(twice, place, now))
        val later = now.copy(wall = now.wall + hour, elapsed = now.elapsed + hour)
        assertEquals(later.wall + 2 * hour, RowLocks.until(RowLocks.add(twice, place, hour, later), place, later))
    }

    @Test
    fun aPressAfterItEndedStartsAgain() {
        val once = RowLocks.add(emptyMap(), place, hour, now)
        val later = now.copy(wall = now.wall + 5 * hour, elapsed = now.elapsed + 5 * hour)
        assertNull(RowLocks.until(once, place, later))
        assertEquals(later.wall + hour, RowLocks.until(RowLocks.add(once, place, hour, later), place, later))
    }

    @Test
    fun nothingShortensALock() {
        val once = RowLocks.add(emptyMap(), place, hour, now)
        assertEquals(once, RowLocks.add(once, place, 0L, now))
        assertEquals(once, RowLocks.add(once, place, -hour, now))
    }

    @Test
    fun changingTheClockDoesNotEndIt() {
        val once = RowLocks.add(emptyMap(), place, hour, now)
        val forward = Now(now.wall + 48 * hour, now.elapsed + 60_000L, now.boot)
        assertEquals(forward.wall + hour - 60_000L, RowLocks.until(once, place, forward))
        val back = Now(now.wall - 48 * hour, now.elapsed + 60_000L, now.boot)
        assertEquals(back.wall + hour - 60_000L, RowLocks.until(once, place, back))
    }

    @Test
    fun aRestartKeepsItToTheSameTime() {
        val once = RowLocks.add(emptyMap(), place, hour, now)
        val restarted = Now(now.wall + 600_000L, 30_000L, now.boot + 1)
        assertEquals(now.wall + hour, RowLocks.until(once, place, restarted))
        assertNull(RowLocks.until(once, place, Now(now.wall + hour, 30_000L, now.boot + 1)))
    }

    @Test
    fun itIsStillThereAfterBeingWrittenAndRead() {
        val once = RowLocks.add(emptyMap(), place, hour, now)
        assertEquals(once, AppLocks.decode(AppLocks.encode(once)))
    }

    @Test
    fun onlyThatThingIsLocked() {
        val locks = RowLocks.add(emptyMap(), place, hour, now)
        assertNull(RowLocks.until(locks, RowLocks.key("placePageFragment", "5"), now))
        assertNull(RowLocks.until(locks, RowLocks.key("dataListFragment", "4"), now))
    }

    @Test
    fun settingsLockdownAndMassageNeverLock() {
        listOf("settingsFragment", "lockdownFragment", "lockdownSetupFragment", "lockdownPageFragment", "newsletterSettingsFragment", "hiddenFragment",
            "massageAppointmentFragment", "massageClientFragment", "massageVoucherFragment", "massageNewVoucherFragment", "massageTakingsFragment", "massageNotesFragment")
            .forEach { assertFalse(it, RowLocks.allowed(it)) }
        assertFalse(RowLocks.allowed("dataListFragment", "massage.clients", ""))
        assertFalse(RowLocks.allowed("rowPageFragment", "massage.client", "12"))
        assertFalse(RowLocks.allowed("dataListFragment", "lockdown.stopped"))
        listOf("massage", "massage/clients", "massage/appointments/upcoming", "MassageClientPageFragment/3/Visits")
            .forEach { assertFalse(it, RowLocks.allowed("dataListFragment", "folder", it)) }
    }

    @Test
    fun theWayToThemNeverLocks() {
        assertFalse(RowLocks.allowed("mainFragment"))
        assertFalse(RowLocks.allowed("projectListFragment"))
        assertFalse(RowLocks.allowed("dataListFragment", "folder", "jlauncher"))
    }

    @Test
    fun aRequestNeverLocks() = assertFalse(RowLocks.allowed("t3RequestFragment"))

    @Test
    fun otherThingsLock() {
        listOf("statFragment", "placePageFragment", "assistantFragment", "t3SummaryFragment", "dayFragment", "newsletterReaderFragment")
            .forEach { assertTrue(it, RowLocks.allowed(it)) }
        assertTrue(RowLocks.allowed("dataListFragment", "folder", "t3/inbox"))
        assertTrue(RowLocks.allowed("dataListFragment", "folder", "jlauncher/use"))
        assertTrue(RowLocks.allowed("dataListFragment", "folder", "stats/lists/places"))
    }

    @Test
    fun pagersLeaveLockedPagesOut() {
        val locked = setOf("b", "d")
        assertEquals(listOf("a", "c"), RowLocks.unlocked(listOf("a", "b", "c", "d"), "a") { it in locked })
        assertEquals(listOf("a", "b", "c"), RowLocks.unlocked(listOf("a", "b", "c", "d"), "b") { it in locked })
    }

    @Test
    fun whereIWasStopsAtALockedPage() {
        val pages = listOf("stats", "sleep", "day").map { WhereIWas.Page(1, it) }
        val locks = RowLocks.add(emptyMap(), RowLocks.key("statFragment", "sleep"), hour, now)
        val kept = WhereIWas.pagesToRestore(pages) { page ->
            if (RowLocks.until(locks, RowLocks.key("statFragment", page.args), now) != null) WhereIWas.Keep.CUT else WhereIWas.Keep.YES
        }
        assertEquals(listOf("stats"), kept.map { it.args })
    }

    @Test
    fun whileLockedOnlyLockAndUnhideWork() {
        listOf("hide", "delete", "remove", "rename", "select", "icon", "edit", "merge").forEach { assertFalse(it, it in RowLocks.WHILE_LOCKED) }
        assertTrue("lock" in RowLocks.WHILE_LOCKED)
        assertTrue("unhide" in RowLocks.WHILE_LOCKED)
    }

    @Test
    fun aLockCoversWhatIsUnderIt() {
        assertEquals(listOf("t3", "t3/inbox"), RowLocks.over("t3SummaryFragment"))
        assertEquals(listOf("t3", "t3/old"), RowLocks.over("t3SummaryFragment", old = true))
        assertEquals(listOf("t3", "t3/updates"), RowLocks.over("goosepipeUpdateFragment"))
        assertEquals(listOf("t3", "t3/stats"), RowLocks.over("dataListFragment", "t3.stats.program"))
        assertEquals(listOf("newsletter", "newsletter/issues"), RowLocks.over("newsletterReaderFragment"))
    }

    @Test
    fun aReplyOpenedFromAnotherPageIsOnlyUnderT3() {
        assertEquals(listOf("t3"), RowLocks.over("t3SummaryFragment", elsewhere = true))
    }

    @Test
    fun aLockedListLeavesItsThingsOpen() {
        assertTrue(RowLocks.over("dataListFragment", "folder", "stats/lists/places").isEmpty())
        assertTrue(RowLocks.over("placePageFragment").isEmpty())
        assertTrue(RowLocks.over("statFragment").isEmpty())
    }

    @Test
    fun aRequestIsUnderNoLock() = assertTrue(RowLocks.over("t3RequestFragment").isEmpty())

    @Test
    fun aLockedCardIsFoundByItsPage() {
        val key = RowLocks.key("rowPageFragment", "money.overview//This week")
        assertEquals("money.overview/", RowLocks.host(key, "This week"))
        assertNull(RowLocks.host(key, "week"))
        assertNull(RowLocks.host(place, "4"))
    }
}
