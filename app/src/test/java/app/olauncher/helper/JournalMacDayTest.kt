package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

/** A day's note started or added to on the Mac (its journal's "Add to today") */
class JournalMacDayTest {

    @Test
    fun aDayStartedOnTheMac() {
        // The phone had no note: the Mac's goes in
        assertEquals("Started on the Mac", JournalSync.merge("", "", "Started on the Mac"))
        // The phone wrote one meanwhile: both, the phone's first
        assertEquals("From the phone\n\nStarted on the Mac", JournalSync.merge("From the phone", "", "Started on the Mac"))
    }

    @Test
    fun addedToOnTheMac() {
        // Added to the end of the note as the Mac saw it
        assertEquals("Walked\n\nRead", JournalSync.merge("Walked", "Walked", "Walked\n\nRead"))
        // The phone added to the end meanwhile: the Mac's, then the phone's addition
        assertEquals("Walked\n\nRead\n\nCooked", JournalSync.merge("Walked\n\nCooked", "Walked", "Walked\n\nRead"))
    }
}
