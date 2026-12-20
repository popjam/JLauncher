package app.olauncher.t3

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3WatchdogTest {

    private fun settings(watchdog: String?) =
        T3InboxSettings(JSONObject("""{"settings":{${watchdog?.let { "\"watchdog\":$it" } ?: ""}}}"""))

    @Test fun noWatchdogObjectMeansAnOlderT3Mod() {
        assertNull(settings(null).watchdog)
    }

    @Test fun missingKeysTakeTheContractDefaults() {
        val w = settings("{}").watchdog!!
        assertTrue(w.enabled)
        assertTrue(T3WatchdogSettings.CHECKS.all { w.checkOn(it) })
        assertFalse(w.quietEnabled)
        assertEquals("23:00", w.quietStart)
        assertEquals("07:00", w.quietEnd)
        assertTrue(w.digestEnabled)
        assertEquals("08:00", w.digestTime)
    }

    @Test fun readsSetValuesAndIgnoresBadOnes() {
        val w = settings("""{"enabled":false,"checks":{"usage":{"enabled":false},"errors":{"afterMinutes":5},"outages":{"enabled":"no"}},
            "quietHours":{"enabled":true,"start":"22:30","end":"25:00"},"digest":{"enabled":false,"time":"09:15"}}""").watchdog!!
        assertFalse(w.enabled)
        assertFalse(w.checkOn("usage"))
        assertTrue(w.checkOn("errors"))
        assertTrue(w.checkOn("outages"))
        assertTrue(w.quietEnabled)
        assertEquals("22:30", w.quietStart)
        assertEquals("07:00", w.quietEnd)
        assertFalse(w.digestEnabled)
        assertEquals("09:15", w.digestTime)
    }

    @Test fun patchesSendOnlyWhatChanged() {
        assertEquals("""{"watchdog":{"enabled":false}}""", T3InboxPatch.watchdog(enabled = false).toString())
        assertEquals("""{"watchdog":{"checks":{"noProgress":{"enabled":false}}}}""",
            T3InboxPatch.watchdog(check = "noProgress", checkOn = false).toString())
        assertEquals("""{"watchdog":{"quietHours":{"start":"21:00"}}}""", T3InboxPatch.watchdog(quietStart = "21:00").toString())
        assertEquals("""{"watchdog":{"quietHours":{"enabled":true}}}""", T3InboxPatch.watchdog(quietEnabled = true).toString())
        assertEquals("""{"watchdog":{"digest":{"time":"06:45"}}}""", T3InboxPatch.watchdog(digestTime = "06:45").toString())
        assertEquals("""{"watchdog":{"digest":{"enabled":false}}}""", T3InboxPatch.watchdog(digestEnabled = false).toString())
    }

    @Test fun patchAppliedLocallyKeepsTheRest() {
        val reply = JSONObject("""{"settings":{"watchdog":{"everyMinutes":5,"checks":{"usage":{"enabled":true,"lowPercent":10}},"quietHours":{"enabled":true,"start":"22:00"}}}}""")
        val one = T3InboxPatch.applied(reply, T3InboxPatch.watchdog(check = "usage", checkOn = false))
        val two = T3InboxPatch.applied(one, T3InboxPatch.watchdog(quietEnd = "06:00"))
        val wd = two.getJSONObject("settings").getJSONObject("watchdog")
        assertEquals(10, wd.getJSONObject("checks").getJSONObject("usage").getInt("lowPercent"))
        assertEquals(5, wd.getInt("everyMinutes"))
        val w = T3InboxSettings(two).watchdog!!
        assertFalse(w.checkOn("usage"))
        assertEquals("22:00", w.quietStart)
        assertEquals("06:00", w.quietEnd)
    }
}
