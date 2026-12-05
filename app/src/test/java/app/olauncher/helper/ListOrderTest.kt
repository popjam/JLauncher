package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class ListOrderTest {

    private val known = listOf("stats", "places", "people", "projects", "shops", "categories")

    @Test
    fun defaultOrderWithNothingSaved() {
        assertEquals(known, ListOrder.arranged(emptyList(), known))
    }

    @Test
    fun savedOrderKeptAndNewListsLandNearTheirDefaultPlace() {
        // Saved before People and Projects existed: each goes in after the list it follows by default
        val saved = listOf("places", "stats", "shops", "categories")
        assertEquals(listOf("places", "people", "projects", "stats", "shops", "categories"), ListOrder.arranged(saved, known))
    }

    @Test
    fun unknownSavedIdsAreDropped() {
        assertEquals(known, ListOrder.arranged(listOf("gone") + known, known))
    }

    @Test
    fun shownSkipsOffAndUnbuiltButNeverStats() {
        val shown = ListOrder.shown(listOf("places", "stats"), off = setOf("stats", "people"), known = known,
            available = setOf("stats", "places", "people", "shops"), alwaysOn = "stats")
        assertEquals(listOf("places", "shops", "stats"), shown)
    }
}
