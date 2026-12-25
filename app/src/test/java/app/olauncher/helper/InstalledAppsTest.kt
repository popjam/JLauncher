package app.olauncher.helper

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstalledAppsTest {

    @Test
    fun aListIsKeptAMinuteUnlessAnAppChanged() {
        assertTrue(InstalledApps.fresh(1_000, 2, 60_999, 2))
        assertFalse(InstalledApps.fresh(1_000, 2, 61_000, 2))
        assertFalse(InstalledApps.fresh(1_000, 2, 2_000, 3))
    }
}
