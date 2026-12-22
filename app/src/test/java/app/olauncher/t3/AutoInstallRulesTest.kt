package app.olauncher.t3

import app.olauncher.t3.AutoInstallRules.Blocker
import app.olauncher.t3.AutoInstallRules.Chat
import app.olauncher.t3.AutoInstallRules.Offer
import app.olauncher.t3.AutoInstallRules.Phone
import app.olauncher.t3.AutoInstallRules.Settings
import app.olauncher.t3.AutoInstallRules.Sheet
import app.olauncher.t3.AutoInstallRules.Tries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoInstallRulesTest {

    private val on = Settings()
    private val old = "2026-12-22T10:00:00+11:00"
    private val new = "2026-12-23T10:00:00+11:00"
    private fun info(tested: Boolean = true, at: String? = new) = T3AppInfo("b", 10, tested, at)

    @Test
    fun aQuietPhoneInstalls() {
        assertNull(AutoInstallRules.blocker(on, Phone()))
    }

    @Test
    fun everythingInUseBlocks() {
        val cases = listOf(
            Phone(allowed = false) to Blocker.NOT_ALLOWED,
            Phone(screenOn = true) to Blocker.IN_USE,
            Phone(screenOffMs = null) to Blocker.IN_USE,
            Phone(screenOffMs = 15 * 60_000L - 1) to Blocker.IN_USE,
            Phone(battery = 29) to Blocker.BATTERY,
            Phone(online = false) to Blocker.NETWORK,
            Phone(metered = true) to Blocker.NETWORK,
            Phone(inCall = true) to Blocker.CALL,
            Phone(recording = true) to Blocker.RECORDING,
            Phone(alarmSounding = true) to Blocker.ALARM,
            Phone(nextAlarmInMs = 5 * 60_000L) to Blocker.ALARM,
            Phone(clockRunning = true) to Blocker.CLOCK,
            Phone(sending = true) to Blocker.SENDING,
            Phone(unsentText = true) to Blocker.WRITING,
        )
        cases.forEach { (phone, blocker) -> assertEquals(blocker, AutoInstallRules.blocker(on, phone)) }
        assertEquals(Blocker.OFF, AutoInstallRules.blocker(Settings(on = false), Phone()))
    }

    @Test
    fun limitsFollowTheSettings() {
        assertNull(AutoInstallRules.blocker(on, Phone(screenOffMs = 15 * 60_000L, battery = 30, nextAlarmInMs = 8 * 3_600_000L)))
        assertNull(AutoInstallRules.blocker(on, Phone(battery = 5, charging = true)))
        assertNull(AutoInstallRules.blocker(Settings(wifiOnly = false), Phone(metered = true)))
        assertEquals(Blocker.IN_USE, AutoInstallRules.blocker(Settings(idleMinutes = 60), Phone(screenOffMs = 30 * 60_000L)))
        assertEquals(Blocker.BATTERY, AutoInstallRules.blocker(Settings(battery = 80), Phone(battery = 79)))
    }

    @Test
    fun missingSettingsUseTheDefaults() {
        val s = AutoInstallRules.settings(null)
        assertTrue(s.on && s.wifiOnly)
        assertEquals(15 to 30, s.idleMinutes to s.battery)
    }

    @Test
    fun onlyNewerTestedBuildsAreOffered() {
        assertEquals(Offer.INSTALL, AutoInstallRules.offer(info(), "a", old, Tries()))
        assertEquals(Offer.INSTALL, AutoInstallRules.offer(info(), "a", null, Tries()))
        assertEquals(Offer.INSTALL, AutoInstallRules.offer(info(at = old), "a", old, Tries()))
        assertEquals(Offer.NONE, AutoInstallRules.offer(null, "a", old, Tries()))
        assertEquals(Offer.NONE, AutoInstallRules.offer(info(), "b", old, Tries()))
        assertEquals(Offer.UNTESTED, AutoInstallRules.offer(info(tested = false), "a", old, Tries()))
        assertEquals(Offer.OLDER, AutoInstallRules.offer(info(at = old), "a", new, Tries()))
        assertEquals(Offer.OLDER, AutoInstallRules.offer(info(at = null), "a", old, Tries()))
    }

    @Test
    fun aBuildThatFailsIsLeftAlone() {
        assertEquals(Offer.GAVE_UP, AutoInstallRules.offer(info(), "a", old, Tries("b", refused = true)))
        assertEquals(Offer.INSTALL, AutoInstallRules.offer(info(), "a", old, Tries("b", downloads = 2, commits = 1)))
        assertEquals(Offer.GAVE_UP, AutoInstallRules.offer(info(), "a", old, Tries("b", downloads = 3)))
        assertEquals(Offer.GAVE_UP, AutoInstallRules.offer(info(), "a", old, Tries("b", commits = 2)))
        assertEquals(Offer.INSTALL, AutoInstallRules.offer(info(), "a", old, Tries("c", downloads = 3, commits = 2, refused = true)))
    }

    @Test
    fun olderComparesInstantsNotText() {
        assertFalse(AutoInstallRules.isOlder("2026-12-23T01:00:00+01:00", "2026-12-23T09:00:00+11:00"))
        assertTrue(AutoInstallRules.isOlder("2026-12-23T09:00:00+11:00", "2026-12-23T00:00:00Z"))
    }

    @Test
    fun theChatIsAskedAgainOnlyWhenItCouldWork() {
        assertEquals(Chat.TOLD, AutoInstallRules.chatAfter(null))
        listOf(0, 408, 429, 500, 503).forEach { assertEquals(Chat.WAITING, AutoInstallRules.chatAfter(it)) }
        listOf(400, 401, 404, 409).forEach { assertEquals(Chat.FAILED, AutoInstallRules.chatAfter(it)) }
    }

    @Test
    fun whatsNewShowsInOnePlace() {
        assertEquals(Sheet.SHOW, AutoInstallRules.sheet(false, Chat.TOLD, 0))
        assertEquals(Sheet.SKIP, AutoInstallRules.sheet(true, Chat.TOLD, 0))
        assertEquals(Sheet.LATER, AutoInstallRules.sheet(true, Chat.WAITING, 1_000))
        assertEquals(Sheet.SHOW, AutoInstallRules.sheet(true, Chat.WAITING, AutoInstallRules.CHAT_WAIT_MS))
        assertEquals(Sheet.SHOW, AutoInstallRules.sheet(true, Chat.FAILED, 1_000))
    }

    @Test fun clockNotifications() {
        assertTrue(AutoInstallRules.timing(false, false, null, "Timers"))
        assertTrue(AutoInstallRules.timing(false, false, null, "Stopwatch"))
        assertTrue(AutoInstallRules.timing(true, false, null, null))
        assertTrue(AutoInstallRules.timing(false, true, null, null))
        assertFalse(AutoInstallRules.timing(false, false, null, "Upcoming alarm"))
        assertFalse(AutoInstallRules.timing(false, false, null, null))
    }
}
