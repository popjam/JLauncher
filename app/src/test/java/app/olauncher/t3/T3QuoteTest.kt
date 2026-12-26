package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class T3QuoteTest {

    @Test
    fun `a message becomes one plain line`() {
        assertEquals("First line second line", T3Quote.of("**First** line\n\nsecond   line\n"))
    }

    @Test
    fun `a long message is cut without splitting a character`() {
        assertEquals("a".repeat(199) + "…", T3Quote.of("a".repeat(199) + "😀" + "b".repeat(50)))
        assertTrue(T3Quote.of("word ".repeat(100)).length <= 201)
    }

    @Test
    fun `replying to a reply quotes its own words`() {
        assertEquals("Yes, do it", T3Quote.of("> Shall I?\n\nYes, do it"))
        assertEquals("Shall I?", T3Quote.of("> Shall I?"))
    }

    @Test
    fun `the quote goes before the words sent, and comes apart again`() {
        val sent = T3Quote.sent("Shall I?", " Yes\n\nplease ")
        assertEquals("> Shall I?\n\nYes\n\nplease", sent)
        assertEquals("Shall I?" to "Yes\n\nplease", T3Quote.split(sent))
        assertEquals("> Shall I?", T3Quote.sent("Shall I?", " "))
        assertEquals("Yes", T3Quote.sent("", " Yes "))
    }

    @Test
    fun `other text is left whole`() {
        assertEquals("" to "Hello\n\n> there", T3Quote.split("Hello\n\n> there"))
        assertEquals("" to "> one\n> two\n\nHello", T3Quote.split("> one\n> two\n\nHello"))
    }

    @Test
    fun `sending a refused reply again puts its quote back above the box`() {
        assertEquals(T3Draft("Yes", quote = "Shall I?"), T3Quote.again(T3Draft(), "> Shall I?\n\nYes"))
        val other = T3Quote.again(T3Draft("Hi", quote = "Other"), "> Shall I?\n\nYes")
        assertEquals("Other", other.quote)
        assertEquals("Hi > Shall I?\n\nYes", other.text)
    }

    @Test
    fun `a draft keeps its quote, which alone is not enough to send`() {
        val d = T3Draft("Yes", quote = "Shall I?")
        assertEquals(d, T3Draft.of(d.json()))
        assertEquals("> Shall I?\n\nYes", d.sentText)
        assertFalse(T3Draft(quote = "Shall I?").isEmpty)
        assertFalse(T3Draft(quote = "Shall I?").canSend)
    }

    @Test
    fun `a refused draft comes back with its quote and loses no other`() {
        val sent = T3Draft("Yes", quote = "Shall I?")
        assertEquals(sent, sent.merged(T3Draft()))
        assertEquals("Shall I?", T3Draft("Hi").merged(sent).quote)
        val both = sent.merged(T3Draft("No", quote = "Other"))
        assertEquals("Shall I?", both.quote)
        assertEquals("Yes\n\n> Other\n\nNo", both.text)
    }
}
