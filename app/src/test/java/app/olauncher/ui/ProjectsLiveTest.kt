package app.olauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectsLiveTest {

    @Test fun keepsTheSetTimeWithinItsLimits() {
        assertEquals(0, ProjectsLiveRules.seconds(0))
        assertEquals(0, ProjectsLiveRules.seconds(-3))
        assertEquals(5, ProjectsLiveRules.seconds(1))
        assertEquals(30, ProjectsLiveRules.seconds(30))
        assertEquals(600, ProjectsLiveRules.seconds(9_000))
    }

    @Test fun newsletterIsReadOftenOnlyWhileOneIsMade() {
        assertTrue(ProjectsLiveRules.newsletterDue(null, 5, running = false))
        assertTrue(ProjectsLiveRules.newsletterDue(0, 30_000, running = true))
        assertFalse(ProjectsLiveRules.newsletterDue(0, 5_000, running = true))
        assertFalse(ProjectsLiveRules.newsletterDue(0, 59_000, running = false))
        assertTrue(ProjectsLiveRules.newsletterDue(0, 60_000, running = false))
    }

    @Test fun othersWaitTheirOwnTime() {
        assertTrue(ProjectsLiveRules.due(null, 0, ProjectsLiveRules.MASSAGE_MS))
        assertFalse(ProjectsLiveRules.due(0, 119_999, ProjectsLiveRules.MASSAGE_MS))
        assertTrue(ProjectsLiveRules.due(0, 120_000, ProjectsLiveRules.MASSAGE_MS))
    }
}
