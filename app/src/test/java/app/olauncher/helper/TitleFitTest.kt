package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleFitTest {

    private val width: (String, Float) -> Float = { text, size -> text.length * size * 0.5f }

    private fun fit(text: String, room: Float, full: Float = 52f) = TitleFit.fit(text, room, full, width)

    private fun lines(text: String, room: Float, size: Float) = TitleFit.lines(text.split(Regex("(?<= )")), room, size, width)

    @Test fun shortTitleKeepsFullSize() = assertEquals(52f, fit("Battery", 320f), 0f)

    @Test fun aLittleTooLongGetsSmallerOnOneLine() {
        val size = fit("Screen time today", 400f)
        assertTrue(size < 52f && size >= 52f * 0.72f)
        assertTrue(width("Screen time today", size) <= 400f)
    }

    @Test fun longTitleTakesTwoLines() {
        val title = "Every page as a list with one menu"
        val size = fit(title, 400f)
        assertEquals(2, lines(title, 400f, size))
        assertTrue(size >= 52f * 0.72f)
    }

    @Test fun veryLongTitleStaysReadableOnMoreLines() {
        val title = "word ".repeat(40).trim()
        assertEquals(52f * 0.72f, fit(title, 300f), 0.001f)
    }

    @Test fun oneLongWordShrinksUntilItFits() {
        val word = "Donaudampfschifffahrt"
        val size = fit(word, 320f)
        assertTrue(width(word, size) <= 320f)
    }

    @Test fun aWordTooLongForAnySizeStaysAtTheReadableSize() = assertEquals(52f * 0.72f, fit("a".repeat(200), 300f), 0.001f)

    @Test fun noRoomOrNoTextKeepsFullSize() {
        assertEquals(52f, fit("Battery", 0f), 0f)
        assertEquals(52f, fit("", 300f), 0f)
    }
}
