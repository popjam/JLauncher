package app.olauncher.helper

import app.olauncher.helper.SwipeTargets.Target
import org.junit.Assert.assertEquals
import org.junit.Test

class SwipeTargetsTest {

    @Test
    fun theOldRowOfListsOpensProjects() {
        assertEquals(Target.PROJECTS, SwipeTargets.parse("STATS", true))
        assertEquals(Target.PROJECTS, SwipeTargets.parse("STATS", false))
    }

    @Test
    fun everyChoiceComesBackAsSaved() {
        Target.entries.forEach { assertEquals(it, SwipeTargets.parse(it.saved, false)) }
    }

    @Test
    fun nothingSavedIsProjectsOnTheLeftAndAnAppOnTheRight() {
        assertEquals(Target.PROJECTS, SwipeTargets.parse(null, true))
        assertEquals(Target.APP, SwipeTargets.parse(null, false))
    }
}
