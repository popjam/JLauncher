package app.olauncher.t3

import app.olauncher.t3.SheetRules.Keys
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetRulesTest {

    @Test fun keyboardComesOnlyWhenTyping() {
        assertEquals(Keys.BRING, SheetRules.keys(typing = true, up = false))
        assertEquals(Keys.PASS, SheetRules.keys(typing = true, up = true))
        assertEquals(Keys.BENEATH, SheetRules.keys(typing = false, up = true))
        assertEquals(Keys.NONE, SheetRules.keys(typing = false, up = false))
    }

    @Test fun withoutAPictureTheKeyboardWaitsForATap() {
        assertEquals(Keys.NONE, SheetRules.plain(up = false))
        assertEquals(Keys.BENEATH, SheetRules.plain(up = true))
    }

    @Test fun theCoverStaysUntilTheAppHasItsKeyboardBack() {
        val swapped = SheetRules.Back(0, 120)
        assertFalse(swapped.lifts(0, up = true))
        assertFalse(swapped.lifts(600, up = false))
        assertFalse(swapped.lifts(1_000, up = true))
        assertTrue(swapped.lifts(1_120, up = true))
        val kept = SheetRules.Back(0, 120)
        assertFalse(kept.lifts(899, up = true))
        assertTrue(kept.lifts(900, up = true))
        val gone = SheetRules.Back(0, 120)
        assertFalse(gone.lifts(100, up = false))
        assertTrue(gone.lifts(1_000, up = false))
    }

    @Test fun picturesCoverOnlyAnAppThatWouldResize() {
        assertTrue(SheetRules.covers(Keys.BRING, picture = true, home = false))
        assertFalse(SheetRules.covers(Keys.BRING, picture = false, home = false))
        assertFalse(SheetRules.covers(Keys.BRING, picture = true, home = true))
        assertTrue(SheetRules.covers(Keys.PASS, picture = true, home = false))
        assertFalse(SheetRules.covers(Keys.BENEATH, picture = true, home = false))
    }

    @Test fun theAppKeepsItsKeyboardOnClosing() {
        assertFalse(SheetRules.keysGoWithPage(up = true, keys = Keys.PASS))
        assertTrue(SheetRules.keysGoWithPage(up = true, keys = Keys.BRING))
        assertTrue(SheetRules.keysGoWithPage(up = true, keys = Keys.NONE))
        assertFalse(SheetRules.keysGoWithPage(up = false, keys = Keys.BRING))
    }

    @Test fun anOfferedScreenshotStaysWhileShown() {
        assertEquals(300_000L, SheetRules.freshFor(300_000L, null, 5_000L))
        assertEquals(302_000L, SheetRules.freshFor(300_000L, 3_000L, 5_000L))
        assertEquals(300_000L, SheetRules.freshFor(300_000L, 9_000L, 5_000L))
    }

    @Test fun aPatchTakesTheColoursBesideIt() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val row = intArrayOf(black, white, white, black)
        SheetRules.patch(row, 4, 1, 1, 0, 3, 1)
        assertArrayEquals(IntArray(4) { black }, row)
        val edge = intArrayOf(white, white, black, black)
        SheetRules.patch(edge, 4, 1, -5, -5, 2, 9)
        assertArrayEquals(IntArray(4) { black }, edge)
        val all = intArrayOf(white, black)
        SheetRules.patch(all, 2, 1, 0, 0, 2, 1)
        assertArrayEquals(intArrayOf(white, black), all)
    }

    @Test
    fun theSwitchIsCoveredOnlyWhenTyping() {
        assertTrue(SheetRules.covered(Keys.PASS))
        assertTrue(SheetRules.covered(Keys.BRING))
        assertFalse(SheetRules.covered(Keys.BENEATH))
        assertFalse(SheetRules.covered(Keys.NONE))
    }
}
