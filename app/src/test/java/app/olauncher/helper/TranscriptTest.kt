package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptTest {

    private fun raw(vararg segments: String) = Transcript.raw(segments.toList())

    @Test
    fun spokenNotesKeepTheWordsAsHeard() {
        // Nothing tidied: fillers, repeats, capitals and missing punctuation all stay
        assertEquals("um I went to the the shops", raw("um I went to the the shops"))
        assertEquals("so I went to the Shop and then home", raw("so I went to the", "Shop and then", "home"))
        assertEquals("Today was long. Then I went home!", raw("Today was long.", "Then I went home!"))
    }

    @Test
    fun spokenNotesOnlyLoseExtraSpace() {
        assertEquals("one two three", raw("  one ", "two\nthree  "))
        assertEquals("a b", raw("a\t\t b"))
    }

    @Test
    fun nothingHeardIsEmpty() {
        assertEquals("", raw())
        assertEquals("", raw(" ", "...", ""))
        assertEquals("um", raw("um"))
    }

    @Test
    fun summariesAreShort() {
        assertTrue(Transcript.acceptSummary("Felt better and calmer."))
        assertFalse(Transcript.acceptSummary("word ".repeat(100)))
        // About three lines of the Journal list at most
        assertTrue(Transcript.acceptSummary("word ".repeat(30)))
        assertFalse(Transcript.acceptSummary("word ".repeat(31)))
        assertFalse(Transcript.acceptSummary(" "))
    }

    @Test
    fun claudesReplyIsReadFromItsTags() {
        assertEquals("I felt better today.", AiTidy.tagged("<entry>\nI felt better today.\n</entry>", "entry"))
        assertEquals("Felt better.", AiTidy.tagged("Here it is: <summary>Felt better.</summary>", "summary"))
        assertEquals(null, AiTidy.tagged("Just text", "entry"))
        assertEquals(null, AiTidy.tagged("<entry> </entry>", "entry"))
    }

    private val mumbled = "so um yeah I went to the I went to the shops this morning like and um got some bread " +
        "and then uh came home and you know made a sandwich for for lunch with the the bread and I felt " +
        "kind of tired after because I didn't sleep well last night I mean I slept like five hours"

    @Test
    fun cleanUpCanLoseTheRambleButNotTheNote() {
        val cleaned = "I went to the shops this morning and got some bread, then came home and made a sandwich " +
            "for lunch with it. I felt tired afterwards because I didn't sleep well last night: about five hours."
        assertTrue(Transcript.acceptCleanUp(mumbled, cleaned))
        // Summarised away
        assertFalse(Transcript.acceptCleanUp(mumbled, "Went shopping, made lunch, tired."))
        // Padded out with things that weren't said
        assertFalse(Transcript.acceptCleanUp(mumbled, "$mumbled $mumbled"))
        assertFalse(Transcript.acceptCleanUp(mumbled, ""))
        assertFalse(Transcript.acceptCleanUp(mumbled, null))
        assertFalse(Transcript.acceptCleanUp("", "Something."))
        // A short note can gain a few words of punctuation-free joins
        assertTrue(Transcript.acceptCleanUp("tired", "I was tired."))
    }

    @Test
    fun cleanUpSendsTheNoteInTags() {
        assertEquals("<entry>\nI went out.\n\nThen home.\n</entry>", AiTidy.cleanUpMessage("  I went out.\n\nThen home.\n"))
    }

    @Test
    fun cleanUpReplyIsReadAndChecked() {
        val cleaned = "I went to the shops this morning and got some bread, then came home and made a sandwich " +
            "for lunch with it.\n\nI felt tired afterwards because I didn't sleep well last night: about five hours."
        assertEquals(cleaned, AiTidy.readCleanUp(mumbled, "<entry>\n$cleaned\n</entry>"))
        // Text around the tags is ignored
        assertEquals(cleaned, AiTidy.readCleanUp(mumbled, "Here you go:\n<entry>$cleaned</entry>\nDone."))
        // Extra blank lines and trailing spaces go
        assertEquals(cleaned, AiTidy.readCleanUp(mumbled, "<entry>" + cleaned.replace("\n\n", "  \n\n\n\n") + "</entry>"))
        assertNull(AiTidy.readCleanUp(mumbled, cleaned))
        assertNull(AiTidy.readCleanUp(mumbled, "<entry>Went shopping.</entry>"))
        assertNull(AiTidy.readCleanUp(mumbled, "<entry>  </entry>"))
    }
}
