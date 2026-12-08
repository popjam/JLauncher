package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListSearchTest {

    private data class Row(val text: String, val section: Boolean = false)

    private fun filter(rows: List<Row>, query: String) = ListSearch.filter(rows, query, { it.section }) { it.text }

    @Test
    fun onAlwaysShowsOffNever() {
        assertTrue(ListSearch.shows(ListSearch.Mode.ON, autoOn = false, rowCount = 0))
        assertFalse(ListSearch.shows(ListSearch.Mode.OFF, autoOn = true, rowCount = 500))
    }

    @Test
    fun autoShowsOnlyOnLongListsWhileTheSwitchIsOn() {
        assertFalse(ListSearch.shows(ListSearch.Mode.AUTO, autoOn = true, rowCount = 20))
        assertTrue(ListSearch.shows(ListSearch.Mode.AUTO, autoOn = true, rowCount = 21))
        assertFalse(ListSearch.shows(ListSearch.Mode.AUTO, autoOn = false, rowCount = 300))
    }

    @Test
    fun blankQueryKeepsEverything() {
        val rows = listOf(Row("Mon", true), Row("Anna"), Row("Ben"))
        assertEquals(rows, filter(rows, "  "))
    }

    @Test
    fun matchesIgnoringCaseAndKeepsOnlyHeadingsWithAMatch() {
        val rows = listOf(Row("Mon", true), Row("Anna Smith"), Row("Ben"), Row("Tue", true), Row("Carl"), Row("Wed", true), Row("anna B"))
        assertEquals(listOf(Row("Mon", true), Row("Anna Smith"), Row("Wed", true), Row("anna B")), filter(rows, "ANNA"))
    }

    @Test
    fun everyWordMustMatch() {
        val rows = listOf(Row("Anna Smith 0400"), Row("Anna Jones"))
        assertEquals(listOf(Row("Anna Smith 0400")), filter(rows, "smith anna"))
    }

    @Test
    fun rowsBeforeAnyHeadingWork() {
        val rows = listOf(Row("Alpha"), Row("Beta"), Row("H", true), Row("Alpine"))
        assertEquals(listOf(Row("Alpha"), Row("H", true), Row("Alpine")), filter(rows, "alp"))
    }
}
