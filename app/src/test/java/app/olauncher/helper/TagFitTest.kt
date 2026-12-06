package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class TagFitTest {

    // One px per character, so widths are easy to read
    private val chars: (String) -> Float = { it.length.toFloat() }

    @Test
    fun widestFitsTheLongestLabelPlusPadding() {
        val labels = listOf("This week", "Last week", "3 Nov – 9 Nov", "Week")
        assertEquals(13 + 10, TagFit.widest(labels, padding = 10, measure = chars))
    }

    @Test
    fun widestRoundsUpFractions() {
        assertEquals(4, TagFit.widest(listOf("x"), measure = { 3.2f }))
    }

    @Test
    fun widestNeverShrinksBelowWhatWasKept() {
        assertEquals(40, TagFit.widest(listOf("Week"), padding = 4, kept = 40, measure = chars))
        assertEquals(50, TagFit.widest(listOf("a".repeat(46)), padding = 4, kept = 40, measure = chars))
    }

    @Test
    fun widestOfNothingIsWhatWasKept() {
        assertEquals(0, TagFit.widest(emptyList(), padding = 8, measure = chars))
        assertEquals(12, TagFit.widest(emptyList(), padding = 8, kept = 12, measure = chars))
    }

    @Test
    fun spreadFillsTheWholeWidthEvenly() {
        val widths = TagFit.spread(total = 300, count = 3, gap = 6)
        assertEquals(listOf(96, 96, 96), widths)
        assertEquals(300, widths.sum() + 6 * 2)
    }

    @Test
    fun spreadGivesOddPixelsToTheFirstTags() {
        val widths = TagFit.spread(total = 101, count = 3, gap = 4)
        assertEquals(listOf(31, 31, 31), widths)
        assertEquals(listOf(32, 31, 31), TagFit.spread(total = 102, count = 3, gap = 4))
        assertEquals(102, TagFit.spread(total = 102, count = 3, gap = 4).sum() + 8)
    }

    @Test
    fun spreadOfOneOrNone() {
        assertEquals(listOf(200), TagFit.spread(200, 1, 6))
        assertEquals(emptyList<Int>(), TagFit.spread(200, 0, 6))
        assertEquals(listOf(0, 0), TagFit.spread(4, 2, 6))
    }

    @Test
    fun spacingOnlyForUntaggedCardsOnPagesWithTags() {
        assertEquals(16, TagFit.extraBelow(pageHasTags = true, cardHasTags = false, gap = 16))
        assertEquals(0, TagFit.extraBelow(pageHasTags = true, cardHasTags = true, gap = 16))
        assertEquals(0, TagFit.extraBelow(pageHasTags = false, cardHasTags = false, gap = 16))
    }
}
