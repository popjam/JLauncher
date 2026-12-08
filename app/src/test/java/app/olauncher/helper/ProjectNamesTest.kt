package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectNamesTest {

    private val projects = listOf(
        ProjectNames.Names("newsletter", setOf("Newsletter", "Reddit-Newsletter")),
        ProjectNames.Names("meowfia", setOf("Meowfia", "Mafia")),
    )

    @Test
    fun matchesAnyNameIgnoringCase() {
        assertEquals("newsletter", ProjectNames.match("reddit-newsletter", projects))
        assertEquals("meowfia", ProjectNames.match(" MAFIA ", projects))
        assertEquals("meowfia", ProjectNames.match("meowfia", projects))
        assertNull(ProjectNames.match("goosepipe", projects))
        assertNull(ProjectNames.match("", projects))
    }
}
