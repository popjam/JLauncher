package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {

    @Test fun theIndexIsReadOnceAndAgainOnlyAfterAChange() {
        val state = SearchIndexState()
        assertFalse(state.ready)
        assertNotNull(state.starts())
        assertNull(state.starts())
        assertFalse(state.done(true))
        assertTrue(state.ready)
        assertNull(state.starts())
        state.changed()
        assertTrue(state.ready)
        assertNotNull(state.starts())
    }

    @Test fun aChangeWhileReadingAsksForAnotherRead() {
        val state = SearchIndexState()
        state.starts()
        state.changed()
        assertTrue(state.done(true))
        assertNotNull(state.starts())
        assertFalse(state.done(true))
    }

    @Test fun aReadThatFailedCanBeTriedAgain() {
        val state = SearchIndexState()
        state.starts()
        assertFalse(state.done(false))
        assertFalse(state.ready)
        assertNotNull(state.starts())
    }

    @Test fun everyWordHasToBeSomewhere() {
        val text = SettingsSearch.text("Screen time", "My screen", "How long the phone was on", "Home screen")
        assertTrue(SettingsSearch.matches(SettingsSearch.words(" Screen  HOME "), text))
        assertFalse(SettingsSearch.matches(SettingsSearch.words("screen weather"), text))
        assertTrue(SettingsSearch.matches(SettingsSearch.words("my"), text))
    }

    @Test fun resultsComeInBatches() {
        assertEquals(0 until 20, SettingsSearch.next(0, 45))
        assertEquals(40 until 45, SettingsSearch.next(40, 45))
        assertNull(SettingsSearch.next(45, 45))
        assertNull(SettingsSearch.next(0, 0))
        assertTrue(SettingsSearch.wantsMore(1000, 0, 800))
        assertFalse(SettingsSearch.wantsMore(2000, 0, 800))
        assertTrue(SettingsSearch.wantsMore(2000, 500, 800))
    }

    @Test fun aSwitchFlipsOnlyWhenItIsStillAsShown() {
        assertEquals(SettingsSearch.Flip.FLIPS, SettingsSearch.flip(shownOn = false, nowOn = false, enabled = true, locked = false))
        assertEquals(SettingsSearch.Flip.STALE, SettingsSearch.flip(shownOn = false, nowOn = true, enabled = true, locked = false))
        assertEquals(SettingsSearch.Flip.STALE, SettingsSearch.flip(shownOn = false, nowOn = false, enabled = true, locked = true))
        assertEquals(SettingsSearch.Flip.STALE, SettingsSearch.flip(shownOn = false, nowOn = false, enabled = false, locked = false))
        assertEquals(SettingsSearch.Flip.STALE, SettingsSearch.flip(shownOn = false, nowOn = null, enabled = true, locked = false))
    }

    @Test fun aLongValueIsLeftOutOfTheResults() {
        assertEquals("30% bigger", SettingsSearch.shortValue("30% bigger"))
        assertNull(SettingsSearch.shortValue("A made up sentence to type"))
        assertNull(SettingsSearch.shortValue(null))
    }
}
