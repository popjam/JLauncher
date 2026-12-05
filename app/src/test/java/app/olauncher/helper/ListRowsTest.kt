package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ListRowsTest {

    @Test
    fun recentFirstPutsNewestFirstThenByName() {
        val last = mapOf("b" to 10L, "a" to 10L, "c" to 30L, "never" to Long.MIN_VALUE)
        assertEquals(listOf("c", "a", "b", "never"), ListRows.recentFirst(last))
    }

    @Test
    fun pagerFollowsTheListSkippingHidden() {
        assertEquals(listOf("a", "c"), ListRows.pagerOrder(listOf("a", "b", "c"), setOf("b"), "a"))
    }

    @Test
    fun pagerKeepsAHiddenPageOpenedOnPurpose() {
        assertEquals(listOf("a", "b", "c"), ListRows.pagerOrder(listOf("a", "b", "c"), setOf("b"), "b"))
    }

    @Test
    fun pagerPutsAPageNotOnTheListFirst() {
        assertEquals(listOf("x", "a", "b"), ListRows.pagerOrder(listOf("a", "b"), emptySet(), "x"))
    }

    @Test
    fun pagerFollowsADraggedOrder() {
        // The list's order as Arrangement merges a drag into the natural order
        val order = Arrangement.merge(listOf("a", "b", "c", "d"), listOf("c", "a"))
        assertEquals(order.filter { it != "d" }, ListRows.pagerOrder(order, setOf("d"), "a"))
        assertTrue(order.indexOf("c") < order.indexOf("a"))
    }

    @Test
    fun agoSaysTodayYesterdayDaysThenDate() {
        val today = LocalDate.of(2026, 11, 30)
        assertEquals(ListRows.Ago.Today, ListRows.ago(today, today))
        assertEquals(ListRows.Ago.Yesterday, ListRows.ago(today.minusDays(1), today))
        assertEquals(3, (ListRows.ago(today.minusDays(3), today) as ListRows.Ago.Days).n)
        assertEquals(6, (ListRows.ago(today.minusDays(6), today) as ListRows.Ago.Days).n)
        val week = ListRows.ago(today.minusDays(7), today) as ListRows.Ago.Date
        assertEquals(LocalDate.of(2026, 11, 23), week.date)
        assertEquals(false, week.withYear)
        assertEquals(true, (ListRows.ago(LocalDate.of(2025, 12, 1), today) as ListRows.Ago.Date).withYear)
    }

    @Test
    fun aFutureDayCountsAsToday() {
        val today = LocalDate.of(2026, 11, 30)
        assertEquals(ListRows.Ago.Today, ListRows.ago(today.plusDays(1), today))
    }
}
