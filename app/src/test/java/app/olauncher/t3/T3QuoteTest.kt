package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class T3QuoteTest {

    @Test
    fun `a message goes into an empty box as one quoted line`() {
        assertEquals("> First line second line\n\n", T3Quote.into("", "First line\n\nsecond   line\n"))
    }

    @Test
    fun `text already typed stays, above the quote`() {
        assertEquals("Half a thought\n\n> Hello\n\n", T3Quote.into("Half a thought ", "Hello"))
    }

    @Test
    fun `a long message is cut without splitting a character`() {
        val quote = T3Quote.into("", "a".repeat(199) + "😀" + "b".repeat(50))
        assertEquals("> " + "a".repeat(199) + "…\n\n", quote)
        assertTrue(T3Quote.into("", "word ".repeat(100)).length < 210)
    }

    @Test
    fun `nothing to quote leaves the box alone`() {
        assertEquals("typed", T3Quote.into("typed", "  \n "))
    }
}
