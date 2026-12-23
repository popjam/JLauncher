package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class PageParentsTest {

    @Test fun settingsListGoesToJLauncher() {
        assertEquals(PageParents.JLAUNCHER, PageParents.settings(null, null))
        assertEquals(PageParents.JLAUNCHER, PageParents.settings("", null))
    }

    @Test fun categoriesGoToTheSettingsList() {
        assertEquals(PageParents.SETTINGS_LIST, PageParents.settings("stats", null))
        assertEquals(PageParents.SETTINGS_LIST, PageParents.settings("lockdown", ""))
    }

    @Test fun oneThingsPageGoesToItsCategory() {
        assertEquals("stats", PageParents.settings("stats", "steps"))
        assertEquals("places", PageParents.settings("places", "3"))
    }

    @Test fun hiddenAppsGoToApps() {
        assertEquals("apps", PageParents.settings("hiddenApps", null))
    }
}
