package app.olauncher.helper

import app.olauncher.helper.RowNames.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RowNamesTest {

    private val grid = List(11) { "X.........X" }.joinToString("\n")
    private val key = "dataListFragment|folder/massage/clients"

    @Test
    fun aNewNameIsKeptWithTheOldOne() {
        val all = RowNames.renamed(emptyMap(), key, "Clients", "  Regular \n people ")
        assertEquals(Entry("Regular people", "Clients"), all[key])
    }

    @Test
    fun anEmptyNameOrTheOldOneRestores() {
        val all = RowNames.renamed(emptyMap(), key, "Clients", "People")
        assertTrue(RowNames.renamed(all, key, "Clients", "  ").isEmpty())
        assertTrue(RowNames.renamed(all, key, "Clients", "Clients").isEmpty())
    }

    @Test
    fun nameAndIconAreRestoredApart() {
        val both = RowNames.drawn(RowNames.renamed(emptyMap(), key, "Clients", "People"), key, "Clients", grid)
        assertEquals(Entry("People", "Clients", grid), both[key])
        assertEquals(Entry(null, "Clients", grid), RowNames.renamed(both, key, "Clients", "")[key])
        assertEquals(Entry("People", "Clients"), RowNames.drawn(both, key, "Clients", null)[key])
    }

    @Test
    fun aLongNameIsKept() {
        val name = "The little wooden kiosk behind the old boat shed at the far end of the pier"
        assertTrue(name.length > 40)
        assertEquals(name, RowNames.clean(name))
        assertEquals(RowNames.NAME_MAX, RowNames.clean("a".repeat(300)).length)
    }

    @Test
    fun savedAndReadBack() {
        val all = mapOf(key to Entry("People", "Clients", grid), "statFragment|mood" to Entry(null, "Mood", grid))
        assertEquals(all, RowNames.read(RowNames.write(all)))
        assertTrue(RowNames.read("nonsense").isEmpty())
        assertTrue(RowNames.read(null).isEmpty())
        assertTrue(RowNames.read("""{"a":{"was":"A","grid":"X"}}""").isEmpty())
    }

    @Test
    fun aNewNameShowsOnlyForItsOwnThing() {
        val all = mapOf(key to Entry("People", "Clients"))
        assertEquals("People", RowNames.shown("Clients", all[key]?.name, null))
        assertEquals("Clients", RowNames.shown("Clients", all["dataListFragment|folder/x/clients"]?.name, null))
    }

    @Test
    fun aNewNameInsideALongerTextKeepsTheRest() {
        assertEquals("Corner shop · 3 Dec", RowNames.shown("Shop A · 3 Dec", "Corner shop", "Shop A"))
        assertEquals("Shop A · 3 Dec", RowNames.shown("Shop A · 3 Dec", null, "Shop A"))
    }

    @Test
    fun passingRowsAreNotRenamed() {
        listOf("offline", "add", "2026-12-20", "42", "day/3", "wait:usage", "face3", "group0", "").forEach { assertFalse(it, RowNames.keepsRow("jlauncher.about", it)) }
        assertFalse(RowNames.keepsRow("massage.upcoming", "abc"))
        assertFalse(RowNames.keepsRow("t3.inbox", "abc"))
        assertFalse(RowNames.keepsRow("overview.insight", "list"))
        assertFalse(RowNames.keepsRow("lockdown.stopped", "list"))
        assertFalse(RowNames.keepsRow("money.purchases", "abc"))
        assertTrue(RowNames.keepsRow("jlauncher.about", "build"))
        assertTrue(RowNames.keepsRow("jlauncher.about", "days"))
    }

    @Test
    fun settingsWithoutTheirOwnKeyAreNotRenamed() {
        listOf("", "add", "schedule.0", "trigger.1", "wifi.2", "t3.set.inbox.quiet", "unhideAll", "noApps").forEach { assertFalse(it, RowNames.keepsSetting(it)) }
        assertTrue(RowNames.keepsSetting("clock"))
        assertTrue(RowNames.keepsSetting("section.breaks"))
    }
}
