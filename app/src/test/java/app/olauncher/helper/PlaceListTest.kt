package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PlaceListTest {

    private val minute = 60_000L
    private val hour = 60 * minute
    private val today = LocalDate.of(2026, 11, 30)

    @Test
    fun agoSaysTodayYesterdayDaysThenTheDate() {
        assertEquals(PlaceList.Ago.Today, PlaceList.ago(today, today))
        assertEquals(PlaceList.Ago.Yesterday, PlaceList.ago(today.minusDays(1), today))
        assertEquals(PlaceList.Ago.Days(3), PlaceList.ago(today.minusDays(3), today))
        assertEquals(PlaceList.Ago.Days(6), PlaceList.ago(today.minusDays(6), today))
        assertEquals(PlaceList.Ago.On(LocalDate.of(2026, 11, 14), false), PlaceList.ago(LocalDate.of(2026, 11, 14), today))
        assertEquals(PlaceList.Ago.On(LocalDate.of(2025, 12, 20), true), PlaceList.ago(LocalDate.of(2025, 12, 20), today))
    }

    @Test
    fun aVisitInTheFutureCountsAsToday() {
        assertEquals(PlaceList.Ago.Today, PlaceList.ago(today.plusDays(1), today))
    }

    @Test
    fun lastVisitIsTheEndOfTheLatestLongEnoughStay() {
        val stays = listOf(0L to 2 * hour, 10 * hour to 10 * hour + 5 * minute, 5 * hour to 6 * hour)
        assertEquals(6 * hour, PlaceList.lastVisit(stays))
    }

    @Test
    fun shortStretchesCloseTogetherJoinIntoOneVisit() {
        // Two 10-minute stretches a minute apart make a 21-minute visit
        val stays = listOf(0L to 10 * minute, 11 * minute to 21 * minute)
        assertEquals(21 * minute, PlaceList.lastVisit(stays))
    }

    @Test
    fun neverVisitedHasNoLastVisit() {
        assertNull(PlaceList.lastVisit(emptyList()))
        assertNull(PlaceList.lastVisit(listOf(0L to 5 * minute)))
    }

    @Test
    fun byRecentPutsTheNewestFirstAndNeverVisitedLastByName() {
        val last = mapOf("Gym" to 3L, "home" to 9L, "Office" to null, "cafe" to null, "Mum's" to 5L)
        val sorted = PlaceList.byRecent(last.keys.toList(), { last[it] }, { it })
        assertEquals(listOf("home", "Mum's", "Gym", "cafe", "Office"), sorted)
    }

    @Test
    fun theOldSuggestedCardLeavesTheOrderAndHiddenCards() {
        val (order, hidden) = PlaceList.withoutOldSuggested(
            listOf("Today", "Places", "Suggested places", "Time split"), setOf("Suggested places", "Routes"))
        assertEquals(listOf("Today", "Places", "Time split"), order)
        assertEquals(setOf("Routes"), hidden)
    }

    @Test
    fun placesStaysHiddenOnlyIfItWasHidden() {
        assertEquals(setOf("Places"), PlaceList.withoutOldSuggested(listOf("Places"), setOf("Places", "Suggested places")).second)
        assertEquals(emptySet<String>(), PlaceList.withoutOldSuggested(listOf("Places"), setOf("Suggested places")).second)
    }

    @Test
    fun spanCutsAStretchToTheLine() {
        val from = 7 * hour
        val to = 24 * hour
        val length = (to - from).toFloat()
        // 1am to 9am: only 7am to 9am shows
        val (a, b) = PlaceList.span(1 * hour, 9 * hour, from, to)!!
        assertEquals(0f, a, 0.0001f)
        assertEquals(2 * hour / length, b, 0.0001f)
        // 10pm to 2am the next day: 10pm to midnight
        val (c, d) = PlaceList.span(22 * hour, 26 * hour, from, to)!!
        assertEquals(15 * hour / length, c, 0.0001f)
        assertEquals(1f, d, 0.0001f)
        // All before 7am: nothing
        assertNull(PlaceList.span(0L, 6 * hour, from, to))
        assertNull(PlaceList.span(0L, 7 * hour, from, to))
    }

    @Test
    fun hourLabelsRunFromSevenToMidnight() {
        assertEquals(listOf(7, 12, 18, 24), PlaceList.HOUR_LABELS)
        assertEquals(0f, PlaceList.hourAt(7), 0.0001f)
        assertEquals(5f / 17f, PlaceList.hourAt(12), 0.0001f)
        assertEquals(11f / 17f, PlaceList.hourAt(18), 0.0001f)
        assertEquals(1f, PlaceList.hourAt(24), 0.0001f)
    }
}
