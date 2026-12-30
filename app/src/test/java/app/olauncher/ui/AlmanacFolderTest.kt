package app.olauncher.ui

import app.olauncher.helper.Arrangement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlmanacFolderTest {

    private val project = jlauncherFolders()
    private val row = project.children.first { it.name == "almanac" }

    @Test fun theRowIsInTheJLauncherProjectRightAfterSettings() {
        assertEquals(ProjectRegistry.JLAUNCHER, project.name)
        assertEquals(listOf("workout", "settings", "almanac"), project.children.take(3).map { it.name })
        assertEquals(1, project.children.count { it.name == "almanac" })
    }

    @Test fun aProjectArrangedBeforeStillGetsTheRowAfterSettings() {
        assertEquals(listOf("workout", "use", "settings", "almanac", "alarms", "changes"), Arrangement.merge(project.children.map { it.name }, listOf("use", "settings", "changes")))
    }

    @Test fun theRowOpensTheGridAndTheGridHasItsOwnSettings() {
        assertTrue((row.kind as Folder.Kind.Custom).make() is AlmanacFragment)
        assertNotNull(row.settings)
        assertEquals(StatIcons.BOOK, row.icon)
        assertEquals("${project.name}/${row.name}", AlmanacPages.PATH)
    }

    @Test fun everyAlmanacPageWaitsForTheFingerBeforeDrawingAgain() {
        listOf(AlmanacFragment(), AlmanacCharacterPage(), AlmanacMoodsFragment()).forEach { assertTrue(it.drawsAfterTouch) }
    }
}
