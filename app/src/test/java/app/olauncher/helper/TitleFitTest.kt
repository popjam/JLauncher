package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleFitTest {

    private val width: (String, Float) -> Float = { text, size -> text.length * size * 0.5f }

    private fun fit(text: String, room: Float, full: Float = 52f) = TitleFit.fit(text, room, full, widthAt = width)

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

    private fun row(text: String, room: Float, full: Float = 30f) = TitleFit.fit(text, room, full, TitleFit.ROW_READABLE, width)

    @Test fun aRowNameShrinksALittleBeforeItWraps() {
        assertEquals(30f, row("Battery", 200f), 0f)
        val size = row("Time by app", 150f)
        assertTrue(size < 30f && size >= 25.5f)
        assertTrue(width("Time by app", size) <= 150f)
    }

    @Test fun aLongerRowNameTakesTwoLinesAtFullSize() {
        assertEquals(30f, row("Bed and wake times", 170f), 0f)
        assertEquals(2, lines("Bed and wake times", 170f, 30f))
    }

    @Test fun aRowNameOnMoreLinesStaysReadable() = assertEquals(25.5f, row("word ".repeat(20).trim(), 170f), 0.001f)

    @Test fun aLongWordInARowNameIsNotBroken() {
        val size = row("Notifications", 130f)
        assertTrue(size < 25.5f && width("Notifications", size) <= 130f)
    }

    @Test fun aValueHasHalfTheRowOrWhatTheNameLeaves() {
        assertEquals(150f, TitleFit.beside(300f, 250f), 0f)
        assertEquals(240f, TitleFit.beside(300f, 60f), 0f)
        assertEquals(150f, TitleFit.beside(300f, 900f), 0f)
    }

    @Test fun aValueKeepsItsSizeUntilItNeedsMoreThanItsShare() {
        assertEquals(22f, TitleFit.value("8h 20m", 100f, 22f, width), 0f)
        val size = TitleFit.value("10:30 pm–7 am", 120f, 22f, width)
        assertTrue(size < 22f && width("10:30 pm–7 am", size) <= 120f)
        assertEquals(22f * TitleFit.READABLE, TitleFit.value("a".repeat(80), 100f, 22f, width), 0.001f)
        assertEquals(22f, TitleFit.value("", 100f, 22f, width), 0f)
    }

    @Test fun noRoomOrNoTextKeepsFullSize() {
        assertEquals(52f, fit("Battery", 0f), 0f)
        assertEquals(52f, fit("", 300f), 0f)
    }

    @Test
    fun aNarrowNameTakesManyLines() {
        val each = { words: String, size: Float -> words.length * size }
        assertEquals(1, TitleFit.wrapped("one two three", 130f, 10f, each))
        assertEquals(3, TitleFit.wrapped("one two three", 50f, 10f, each))
        assertEquals(Int.MAX_VALUE, TitleFit.wrapped("one two three", 40f, 10f, each))
    }
}
