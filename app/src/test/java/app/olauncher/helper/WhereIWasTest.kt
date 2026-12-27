package app.olauncher.helper

import app.olauncher.helper.WhereIWas.Action
import app.olauncher.helper.WhereIWas.Choice
import app.olauncher.helper.WhereIWas.Edge
import app.olauncher.helper.WhereIWas.Keep
import app.olauncher.helper.WhereIWas.Page
import app.olauncher.ui.SettingsFragment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhereIWasTest {

    @Test
    fun oldSwitchMigrates() {
        assertEquals(Choice.RECENTS, WhereIWas.choice(null, true))
        assertEquals(Choice.WHERE_I_WAS, WhereIWas.choice(null, false))
        assertEquals(Choice.WHERE_I_WAS, WhereIWas.choice(null, null))
    }

    @Test
    fun newSettingWinsOverTheOldSwitch() {
        assertEquals(Choice.NOTHING, WhereIWas.choice(Choice.NOTHING.code, true))
        assertEquals(Choice.WHERE_I_WAS, WhereIWas.choice(Choice.WHERE_I_WAS.code, true))
        assertEquals(Choice.RECENTS, WhereIWas.choice(Choice.RECENTS.code, false))
        // An unknown code (a newer build's) falls back as if never set
        assertEquals(Choice.RECENTS, WhereIWas.choice(9, true))
    }

    @Test
    fun onlyAHomePressOnHomeDoesAnything() {
        for (choice in Choice.values()) assertEquals(Action.NONE, WhereIWas.action(choice, alreadyHome = false, service = true, remembered = true))
    }

    @Test
    fun restoreChoice() {
        assertEquals(Action.RESTORE, WhereIWas.action(Choice.WHERE_I_WAS, true, service = false, remembered = true))
        assertEquals(Action.NONE, WhereIWas.action(Choice.WHERE_I_WAS, true, service = true, remembered = false))
        assertEquals(Action.RECENTS, WhereIWas.action(Choice.RECENTS, true, service = true, remembered = true))
        // Recent apps needs the accessibility service
        assertEquals(Action.NONE, WhereIWas.action(Choice.RECENTS, true, service = false, remembered = true))
        assertEquals(Action.NONE, WhereIWas.action(Choice.NOTHING, true, service = true, remembered = true))
    }

    private val list = 1
    private val stat = 2
    private val pause = 3
    private val quiz = 4
    private val appList = 5
    private val settings = 6

    @Test
    fun `an app just opened from JLauncher means the next Home press only goes Home`() {
        assertEquals(true, WhereIWas.onHome(homeShown = true, resumed = true, leftForAnother = false, sentHome = false))
        assertEquals(false, WhereIWas.onHome(homeShown = true, resumed = true, leftForAnother = true, sentHome = false))
        assertEquals(false, WhereIWas.onHome(homeShown = true, resumed = false, leftForAnother = false, sentHome = false))
        assertEquals(false, WhereIWas.onHome(homeShown = false, resumed = true, leftForAnother = false, sentHome = false))
    }

    @Test
    fun `closing a block message only goes Home`() {
        assertEquals(false, WhereIWas.onHome(homeShown = true, resumed = true, leftForAnother = false, sentHome = true))
        assertEquals(false, WhereIWas.sentHome(null, 10_000))
        assertEquals(true, WhereIWas.sentHome(10_000, 10_000))
        assertEquals(true, WhereIWas.sentHome(10_000, 12_000))
        assertEquals(false, WhereIWas.sentHome(10_000, 12_001))
    }

    @Test
    fun pagesComeBackInOrder() {
        val pages = listOf(Page(list, "stats"), Page(stat, "mood"))
        assertEquals(pages, WhereIWas.pagesToRestore(pages) { Keep.YES })
    }

    @Test
    fun pauseAndSentQuizzesAreLeftOutAlone() {
        val pages = listOf(Page(list, "t3"), Page(pause, ""), Page(stat, "mood"), Page(quiz, "sent"))
        val kept = WhereIWas.pagesToRestore(pages) { if (it.destination == pause || it.destination == quiz) Keep.SKIP else Keep.YES }
        assertEquals(listOf(Page(list, "t3"), Page(stat, "mood")), kept)
    }

    @Test
    fun aLockedPageCutsEverythingOpenedFromIt() {
        val pages = listOf(Page(list, "stats"), Page(appList, ""), Page(settings, "apps"))
        val kept = WhereIWas.pagesToRestore(pages) { if (it.destination == appList) Keep.CUT else Keep.YES }
        assertEquals(listOf(Page(list, "stats")), kept)
    }

    @Test
    fun nothingLeftIsEmpty() {
        assertTrue(WhereIWas.pagesToRestore(listOf(Page(pause, ""))) { Keep.SKIP }.isEmpty())
    }

    @Test
    fun comesBackFromTheSideItWasSwipedFrom() {
        // A swipe left on Home brings the lists in from the right (SWIPE_BACK = 1)
        assertEquals(Edge.RIGHT, WhereIWas.edge(1))
        assertEquals(Edge.LEFT, WhereIWas.edge(-1))
        assertEquals(Edge.UP, WhereIWas.edge(0))
        assertEquals(Edge.UP, WhereIWas.edge(null))
    }

    @Test
    fun scrollWaitsForRowsToLoad() {
        assertFalse(WhereIWas.offsetReady(800, contentHeight = 500, viewHeight = 400, waitedMs = 100, maxWaitMs = 1500))
        assertTrue(WhereIWas.offsetReady(800, contentHeight = 1300, viewHeight = 400, waitedMs = 100, maxWaitMs = 1500))
        // Gives up waiting and goes as far as it can
        assertTrue(WhereIWas.offsetReady(800, contentHeight = 500, viewHeight = 400, waitedMs = 1500, maxWaitMs = 1500))
        assertTrue(WhereIWas.offsetReady(0, 0, 400, 0, 1500))
        assertFalse(WhereIWas.rowReady(30, itemCount = 0, waitedMs = 10, maxWaitMs = 1500))
        assertTrue(WhereIWas.rowReady(30, itemCount = 31, waitedMs = 10, maxWaitMs = 1500))
    }

    @Test
    fun textGoesOnlyIntoAnEmptyBox() {
        assertEquals("half a note", WhereIWas.textToRestore("half a note", ""))
        // The page put its own draft back
        assertNull(WhereIWas.textToRestore("half a note", "half a note"))
        assertNull(WhereIWas.textToRestore("", ""))
        assertNull(WhereIWas.textToRestore(null, ""))
    }

    @Test
    fun oneLockedPageLocksTheOpenStack() {
        val open = listOf(WhereIWas.Page(1, "settings"), WhereIWas.Page(2, "hidden"), WhereIWas.Page(3, "above"))
        assertTrue(WhereIWas.anyCut(open) { if (it.args == "hidden") WhereIWas.Keep.CUT else WhereIWas.Keep.YES })
        assertFalse(WhereIWas.anyCut(open) { if (it.args == "hidden") WhereIWas.Keep.SKIP else WhereIWas.Keep.YES })
        assertFalse(WhereIWas.anyCut(emptyList<WhereIWas.Page<String>>()) { WhereIWas.Keep.CUT })
    }

    @Test
    fun hiddenAppsIsKnownAsAPageOfSettings() {
        assertTrue(WhereIWas.isHiddenApps(page = SettingsFragment.HIDDEN_APPS, open = null))
        assertTrue(WhereIWas.isHiddenApps(page = null, open = SettingsFragment.HIDDEN_APPS))
        assertFalse(WhereIWas.isHiddenApps(page = "apps", open = SettingsFragment.HIDDEN_APPS))
        assertFalse(WhereIWas.isHiddenApps(page = null, open = null))
    }
}
