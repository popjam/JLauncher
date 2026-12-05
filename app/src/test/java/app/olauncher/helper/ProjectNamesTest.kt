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

    @Test
    fun genericNeedsTwoHoursAndARealName() {
        val twoHours = 2 * 60 * 60 * 1000L
        assertTrue(ProjectNames.generic("Budget", twoHours))
        assertFalse(ProjectNames.generic("Budget", twoHours - 1))
        assertFalse(ProjectNames.generic("Scratch", twoHours * 10))
        assertFalse(ProjectNames.generic("tmp", twoHours * 10))
    }
}
