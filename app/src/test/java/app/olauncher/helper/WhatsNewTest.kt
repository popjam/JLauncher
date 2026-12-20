package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class WhatsNewTest {

    private val file = """
        # 2026-12-20
        - Update ready sits under the date.
        - New things show after an update.

        # 2026-12-18
        - Old mail keeps past replies.
        not a point
        -
        # 2026-12-17
    """.trimIndent()

    @Test
    fun readsDatedPointsNewestFirstAndSkipsJunk() {
        val entries = WhatsNew.parse(file)
        assertEquals(listOf("2026-12-20", "2026-12-18"), entries.map { it.date })
        assertEquals(listOf("Old mail keeps past replies."), entries[1].points)
    }

    @Test
    fun nothingSeenYetShowsOnlyTheNewestDate() {
        assertEquals(listOf("Update ready sits under the date.", "New things show after an update."),
            WhatsNew.toShow(WhatsNew.parse(file), null))
    }

    @Test
    fun showsEveryPointNotSeenBeforeIncludingLaterOnesOnTheSameDay() {
        val seen = setOf("2026-12-20|Update ready sits under the date.", "2026-12-18|Old mail keeps past replies.")
        assertEquals(listOf("New things show after an update."), WhatsNew.toShow(WhatsNew.parse(file), seen))
    }

    @Test
    fun allSeenShowsNothing() {
        val entries = WhatsNew.parse(file)
        assertEquals(emptyList<String>(), WhatsNew.toShow(entries, WhatsNew.allKeys(entries)))
    }

    @Test
    fun keepsToTheLimit() {
        val many = "# d\n" + (1..10).joinToString("\n") { "- p$it" }
        assertEquals((1..3).map { "p$it" }, WhatsNew.toShow(WhatsNew.parse(many), emptySet(), max = 3))
    }
}
