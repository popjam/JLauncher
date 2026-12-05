package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsPagesTest {

    private val categories = listOf("lockdown", "home", "gestures", "stats", "about")

    @Test
    fun swipingLeftGoesToTheNextCategory() {
        assertEquals("gestures", SettingsPages.neighbour(categories, "home", 1))
        assertEquals("lockdown", SettingsPages.neighbour(categories, "home", -1))
    }

    @Test
    fun theEndsGoNowhere() {
        assertNull(SettingsPages.neighbour(categories, "lockdown", -1))
        assertNull(SettingsPages.neighbour(categories, "about", 1))
    }

    @Test
    fun aPageNotInTheRowGoesNowhere() {
        assertNull(SettingsPages.neighbour(categories, "hiddenApps", 1))
        assertNull(SettingsPages.neighbour(categories, null, 1))
        assertNull(SettingsPages.neighbour(emptyList(), "home", 1))
    }

    @Test
    fun statsSwipeInTheirOrder() {
        val stats = listOf("mood", "usage", "supplements", "s1")
        assertEquals("supplements", SettingsPages.neighbour(stats, "usage", 1))
        assertEquals("mood", SettingsPages.neighbour(stats, "usage", -1))
    }

    private sealed class Item {
        data class Label(val text: String) : Item()
        data class Row(val key: String) : Item()
    }

    private fun groups(vararg items: Item) = SettingsPages.groups(items.toList()) { (it as? Item.Label)?.text }
        .map { (label, rows) -> label to rows.map { (it as Item.Row).key } }

    @Test
    fun rowsSplitIntoBubblesAtLabels() {
        assertEquals(
            listOf(null to listOf("a", "b"), "Rules" to listOf("c"), "More" to listOf("d", "e")),
            groups(Item.Row("a"), Item.Row("b"), Item.Label("Rules"), Item.Row("c"), Item.Label("More"), Item.Row("d"), Item.Row("e")),
        )
    }

    @Test
    fun aPageStartingWithALabelHasNoUntitledBubble() {
        assertEquals(listOf("Rules" to listOf("a")), groups(Item.Label("Rules"), Item.Row("a")))
    }

    @Test
    fun anEmptyLabelStillMakesABubble() {
        assertEquals(listOf(null to listOf("a"), "Hidden" to emptyList(), "" to listOf("b")),
            groups(Item.Row("a"), Item.Label("Hidden"), Item.Label(""), Item.Row("b")))
    }

    @Test
    fun nothingMakesNoBubbles() {
        assertEquals(emptyList<Pair<String?, List<String>>>(), groups())
    }

    @Test
    fun listsKeepTheirHiddenRowsByName() {
        assertEquals(Arrangement.STATS_LIST, SettingsPages.listArrangement("stats"))
        assertEquals("list.places", SettingsPages.listArrangement("places"))
        assertEquals("list.categories", SettingsPages.listArrangement("categories"))
    }
}
