package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListOrderTest {

    private val lists = Arrangement.LISTS

    @Test
    fun nothingSavedMovesNothing() {
        assertNull(ListOrder.moved(null, null, lists))
    }

    @Test
    fun orderKeptWithoutStatsAndProjects() {
        assertEquals(listOf("places", "shops", "people", "categories", "days") to emptySet<String>(),
            ListOrder.moved("projects,stats,places,shops,people,categories,days", "", lists))
    }

    @Test
    fun switchedOffListsStayHidden() {
        assertEquals(lists to setOf("people", "days"), ListOrder.moved(null, "people,projects,days,gone", lists))
    }

    @Test
    fun aListMissingFromTheOldOrderLandsNearItsDefaultPlace() {
        assertEquals(listOf("days", "shops", "categories", "places", "people"), ListOrder.moved("shops,places", null, lists)!!.first)
    }
}
