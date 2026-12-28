package app.olauncher.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivatePagesTest {

    @Test
    fun lockdownAndHiddenAppsSettingsArePrivate() {
        assertTrue(PrivatePages.settings("lockdown", null))
        assertTrue(PrivatePages.settings(null, "lockdown"))
        assertTrue(PrivatePages.settings("hiddenApps", null))
    }

    @Test
    fun otherSettingsAreNot() {
        assertFalse(PrivatePages.settings(null, null))
        assertFalse(PrivatePages.settings("home", null))
        assertFalse(PrivatePages.settings("newsletter", "lockdown"))
    }
}
