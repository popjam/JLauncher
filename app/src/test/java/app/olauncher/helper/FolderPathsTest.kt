package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderPathsTest {

    @Test
    fun parentIsThePathAboveAndProjectsHaveNone() {
        assertEquals("massage/appointments", FolderPaths.parent("massage/appointments/upcoming"))
        assertEquals("massage", FolderPaths.parent("massage/clients"))
        assertNull(FolderPaths.parent("massage"))
    }

    @Test
    fun projectAndName() {
        assertEquals("massage", FolderPaths.project("massage/appointments/past"))
        assertEquals("past", FolderPaths.name("massage/appointments/past"))
        assertEquals("massage", FolderPaths.name("massage"))
        assertTrue(FolderPaths.isProject("meowfia"))
        assertFalse(FolderPaths.isProject("meowfia/lab"))
    }

    @Test
    fun siblingsAreTheParentsListsInItsOrderWithoutHidden() {
        val order = listOf("appointments", "takings", "clients", "vouchers", "website", "availability")
        val lists = setOf("appointments", "clients", "vouchers", "availability")
        assertEquals(listOf("massage/appointments", "massage/vouchers", "massage/availability"),
            FolderPaths.siblings("massage", order, hidden = setOf("clients"), lists = lists, opened = "massage/vouchers"))
    }

    @Test
    fun aHiddenFolderOpenedOnPurposeIsAmongItsSiblings() {
        val order = listOf("a", "b", "c")
        assertEquals(listOf("p/a", "p/b", "p/c"), FolderPaths.siblings("p", order, setOf("b"), order.toSet(), "p/b"))
    }

    @Test
    fun projectsAreSiblingsOfEachOther() {
        assertEquals(listOf("massage", "goosepipe"),
            FolderPaths.siblings(null, listOf("massage", "newsletter", "goosepipe"), setOf("newsletter"), setOf("massage", "newsletter", "goosepipe"), "goosepipe"))
    }

    @Test
    fun settingsFallBackToTheProjectForAPlainFolder() {
        assertEquals("massage", FolderPaths.settingsOf("massage", FolderPaths.Kind.PROJECT, ownRows = true, hiddenChildren = false))
        assertEquals("massage/clients", FolderPaths.settingsOf("massage/clients", FolderPaths.Kind.DATA, ownRows = false, hiddenChildren = false))
        assertEquals("massage", FolderPaths.settingsOf("massage/appointments", FolderPaths.Kind.FOLDER, ownRows = false, hiddenChildren = false))
        assertEquals("massage/appointments", FolderPaths.settingsOf("massage/appointments", FolderPaths.Kind.FOLDER, ownRows = false, hiddenChildren = true))
        assertEquals("newsletter/issues", FolderPaths.settingsOf("newsletter/issues", FolderPaths.Kind.FOLDER, ownRows = true, hiddenChildren = false))
    }

    @Test
    fun hintJumpsOpenEachFolderOnTheWayDown() {
        // From the Projects list: the project, then each folder down to the target
        assertEquals(listOf("massage", "massage/appointments", "massage/appointments/upcoming"),
            FolderPaths.between(null, "massage/appointments/upcoming"))
        assertEquals(listOf("tama", "tama/play"), FolderPaths.between(null, "tama/play"))
        // From a folder page: only the folders below it
        assertEquals(listOf("massage/appointments", "massage/appointments/upcoming"),
            FolderPaths.between("massage", "massage/appointments/upcoming"))
        assertEquals(listOf("goosepipe/updates"), FolderPaths.between("goosepipe", "goosepipe/updates"))
        assertEquals(emptyList<String>(), FolderPaths.between("goosepipe/updates", "goosepipe/updates"))
        // A name that only starts the same isn't below it
        assertEquals(listOf("mass", "mass/age"), FolderPaths.between("massage", "mass/age"))
    }
}
