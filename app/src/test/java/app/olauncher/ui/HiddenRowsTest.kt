package app.olauncher.ui

import app.olauncher.helper.Arrangement
import org.junit.Assert.assertEquals
import org.junit.Test

class HiddenRowsTest {

    private fun row(list: String, key: String) = HiddenRow(list, key, key, list, null, null)

    @Test
    fun onlyScreenTimeOfHomeIsKept() = assertEquals(
        mapOf(Arrangement.HOME to setOf(Arrangement.SCREEN_TIME), "list.places" to setOf("7")),
        HiddenRows.kept(mapOf(Arrangement.HOME to setOf(Arrangement.SCREEN_TIME, Arrangement.WEATHER), "list.places" to setOf("7"), "list.shops" to emptySet())),
    )

    @Test
    fun homeWithNothingShownGoes() = assertEquals(emptyMap<String, Set<String>>(), HiddenRows.kept(mapOf(Arrangement.HOME to setOf(Arrangement.MONEY))))

    @Test
    fun unhidingLeavesTheRestHidden() = assertEquals(
        mapOf("list.places" to setOf("8"), "statsHome" to emptySet()),
        HiddenRows.without(mapOf("list.places" to setOf("7", "8"), "statsHome" to setOf("trends"), "list.shops" to setOf("Shop")), listOf(row("list.places", "7"), row("statsHome", "trends"))),
    )

    @Test
    fun aFolderIsNamedByItself() = assertEquals("Appointments", HiddenRows.pageName("Massage › Appointments"))
}
