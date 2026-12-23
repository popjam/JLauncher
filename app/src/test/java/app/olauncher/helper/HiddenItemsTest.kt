package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class HiddenItemsTest {

    @Test
    fun hiddenByNameReadsOnlyNonEmptyHiddenEntries() {
        val prefs = mapOf<String, Any?>(
            "statsHome.order" to "daily,trends",
            "statsHome.hidden" to "trends,compare",
            "statPage.SLEEP.hidden" to "",
            "statPage.MOOD.hidden" to "Over time",
            "statsHome.bubble" to 2,
        )
        assertEquals(
            mapOf("statsHome" to setOf("trends", "compare"), "statPage.MOOD" to setOf("Over time")),
            Arrangement.hiddenByName(prefs),
        )
    }

    @Test
    fun groupsPutOverviewFirstThenStatPagesInListOrderThenOthers() {
        val hidden = mapOf(
            "page.shop" to setOf("Visits"),
            Arrangement.statPage("SLEEP") to setOf("Bedtimes"),
            Arrangement.STATS_HOME to setOf(Arrangement.COMPARE, Arrangement.DAILY),
            Arrangement.SUPPLEMENTS_PAGE to setOf("Days"),
            Arrangement.statPage("MOOD") to setOf("Over time", "Trends"),
            Arrangement.HOME to setOf(Arrangement.WEATHER),
            Arrangement.STATS_LIST to setOf("mood"),
            Arrangement.LISTS_FOLDER to setOf("people"),
        )
        val groups = HiddenItems.cardGroups(hidden, listOf("MOOD", "SUPPLEMENTS", "SLEEP"), Arrangement.STATS_HOME_CARDS)
        assertEquals(
            listOf(Arrangement.STATS_HOME, Arrangement.statPage("MOOD"), Arrangement.SUPPLEMENTS_PAGE, Arrangement.statPage("SLEEP"), "page.shop"),
            groups.map { it.name },
        )
        // Overview's in its own order, others as hidden
        assertEquals(listOf(Arrangement.DAILY, Arrangement.COMPARE), groups.first().keys)
        assertEquals(listOf("Over time", "Trends"), groups[1].keys)
    }

    @Test
    fun statPageOfAKindNoLongerListedGoesAfterTheListedOnes() {
        val hidden = mapOf(Arrangement.statPage("COFFEE") to setOf("A"), Arrangement.statPage("MOOD") to setOf("B"))
        assertEquals(listOf(Arrangement.statPage("MOOD"), Arrangement.statPage("COFFEE")),
            HiddenItems.cardGroups(hidden, listOf("MOOD"), emptyList()).map { it.name })
    }

    @Test
    fun sectionsFollowTheListsOrder() {
        assertEquals(listOf("b", "d"), HiddenItems.sections(setOf("d", "b", "gone"), listOf("a", "b", "c", "d")))
    }

    @Test
    fun hiddenPagesAreSkippedUnlessOpened() {
        val order = listOf("mood", "sleep", "supplements", "coffee")
        assertEquals(listOf("mood", "coffee"), HiddenItems.visiblePages(order, setOf("sleep", "supplements")))
        assertEquals(listOf("mood", "sleep", "coffee"), HiddenItems.visiblePages(order, setOf("sleep", "supplements"), keep = "sleep"))
    }

    @Test
    fun reorderingKeepsHiddenRowsNearWhereTheyWere() {
        // The list shows a, c, d (b hidden); d dragged to the top
        assertEquals(listOf("d", "a", "b", "c"), Arrangement.merge(listOf("a", "b", "c", "d"), listOf("d", "a", "c")))
    }
}
