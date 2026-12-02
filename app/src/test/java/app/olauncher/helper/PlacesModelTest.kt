package app.olauncher.helper

import app.olauncher.helper.PlaceMath.OldHome
import app.olauncher.helper.PlaceMath.OldNamed
import app.olauncher.helper.PlaceMath.Place
import app.olauncher.helper.PlaceMath.Spot
import app.olauncher.helper.PlaceMath.Tag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.random.Random

/** The one list of places: matching by range or networks, moving the old homes, work and named places over, colours, nights and visits */
class PlacesModelTest {

    private val minute = 60_000L
    private val hour = 60 * minute
    private val day = 24 * hour

    private val home = -33.9113 to 151.1552
    private val cafe = -33.9118 to 151.1553 // about 55m from home
    private val gym = -33.9104 to 151.1716 // about 1.5km away

    private fun spot(at: Pair<Double, Double>, nets: Set<String> = emptySet()) = Spot(at.first, at.second, nets)

    @Test
    fun insideItsRangeOrSharingNetworks() {
        val place = Place(10, "Gym", "gym", 0, gym.first, gym.second, range = 150.0)
        assertTrue(PlaceMath.inside(place, spot(gym)))
        assertFalse(PlaceMath.inside(place, spot(home)))
        // A bigger range takes it in
        assertTrue(PlaceMath.inside(place.copy(range = 2000.0), spot(home)))
        // Far off, but its networks around
        assertTrue(PlaceMath.inside(place.copy(nets = setOf("a", "b", "c")), spot(home, setOf("b", "c"))))
        // A Wi-Fi place without a location is only found by networks
        assertFalse(PlaceMath.inside(Place(0, "Home", "home", 0, ssids = setOf("HomeWifi")), spot(home)))
    }

    @Test
    fun theNearestPlaceWinsWhenRangesOverlap() {
        val homePlace = Place(0, "Home", "home", 0, home.first, home.second, range = 150.0)
        val cafePlace = Place(11, "Cafe", "cafe", 0, cafe.first, cafe.second, range = 150.0)
        assertEquals(11, PlaceMath.placeAt(listOf(homePlace, cafePlace), spot(cafe))?.id)
        assertEquals(0, PlaceMath.placeAt(listOf(homePlace, cafePlace), spot(home))?.id)
        assertNull(PlaceMath.placeAt(listOf(homePlace, cafePlace), spot(gym)))
    }

    @Test
    fun wifiFindsThePlaceWithThatNetwork() {
        val places = listOf(Place(0, "Home", "home", 0, ssids = setOf("HomeWifi")), Place(2, "Office", "work", 0, ssids = setOf("Staff", "Guest")))
        assertEquals(2, PlaceMath.placeOnWifi(places, "Guest")?.id)
        assertNull(PlaceMath.placeOnWifi(places, "Cafe"))
        assertNull(PlaceMath.placeOnWifi(places, null))
    }

    @Test
    fun oldHomesWorkAndNamedPlacesKeepTheirIds() {
        val places = PlaceMath.migrate(
            homes = listOf(OldHome("AndroidWifi", "Home"), OldHome("Telstra", "Mum's")),
            work = OldHome("Northwind", "Office"),
            learned = mapOf(0 to spot(home, setOf("n1")), 2 to spot(gym)),
            named = listOf(OldNamed(10, "Gym", gym.first, gym.second, setOf("g1"), 77), OldNamed(11, "Cafe", cafe.first, cafe.second, emptySet(), 88)),
            homeColors = listOf(1, 2), workColor = 3,
        )
        assertEquals(listOf(0, 1, 2, 10, 11), places.map { it.id })
        val (homeP, mums, work, gymP) = places
        assertEquals(Tag.HOME, homeP.tag)
        assertEquals(setOf("AndroidWifi"), homeP.ssids)
        assertEquals(home.first, homeP.lat!!, 1e-9)
        assertEquals(setOf("n1"), homeP.nets)
        assertEquals("home", homeP.icon)
        assertEquals(Tag.HOME, mums.tag)
        // Never learned: found by Wi-Fi only
        assertFalse(mums.hasLocation)
        assertEquals(2, mums.color)
        assertEquals(Tag.WORK, work.tag)
        assertEquals(3, work.color)
        assertEquals("work", work.icon)
        assertNull(gymP.tag)
        assertEquals(77, gymP.color)
        assertEquals(setOf("g1"), gymP.nets)
        assertEquals(PlaceMath.DEFAULT_RANGE_M, gymP.range, 0.0)
    }

    @Test
    fun nothingToMoveIsAnEmptyList() {
        assertTrue(PlaceMath.migrate(listOf(null, null), null, emptyMap(), emptyList(), listOf(1, 2), 3).isEmpty())
    }

    @Test
    fun keptAndReadBack() {
        val places = listOf(
            Place(0, "Home", "home", -1, home.first, home.second, 220.0, setOf("A", "B"), setOf("n1"), Tag.HOME),
            Place(12, "Mum's", "family", 5, ssids = setOf("Telstra")),
            Place(2, "Office", "work", 9, gym.first, gym.second, tag = Tag.WORK),
        )
        assertEquals(places, PlaceMath.fromJson(PlaceMath.toJson(places)))
        assertTrue(PlaceMath.fromJson("not json").isEmpty())
    }

    @Test
    fun newIdsComeAfterEveryOneAndFromTen() {
        assertEquals(10, PlaceMath.nextId(emptyList()))
        assertEquals(10, PlaceMath.nextId(listOf(Place(0, "Home", "home", 0), Place(2, "Work", "work", 0))))
        assertEquals(13, PlaceMath.nextId(listOf(Place(0, "Home", "home", 0), Place(12, "Gym", "gym", 0))))
    }

    @Test
    fun aNewColourIsOneNoOtherPlaceHas() {
        val palette = listOf(1, 2, 3, 4)
        repeat(20) { seed ->
            val c = PlaceMath.newColor(palette, used = listOf(1, 2), current = 3, random = Random(seed))
            assertEquals(4, c)
        }
        // All taken: still a different one from now
        repeat(20) { seed -> assertNotEquals(2, PlaceMath.newColor(palette, used = listOf(1, 2, 3, 4), current = 2, random = Random(seed))) }
    }

    @Test
    fun theNightGoesToWhereMostOfItWasSpent() {
        val from = 22 * hour
        val to = 30 * hour
        // Out till midnight, then at Mum's (1) till 7am
        val stretches = listOf(Triple(18 * hour, 24 * hour, Social.OUT), Triple(24 * hour, 31 * hour, 1))
        assertEquals(1, PlaceMath.nightPlace(stretches, from, to))
        // Home till 1am, then the hotel (12) the rest of the night
        assertEquals(12, PlaceMath.nightPlace(listOf(Triple(0L, 25 * hour, 0), Triple(25 * hour, 40 * hour, 12)), from, to))
        // Under two hours at any place: nowhere
        assertNull(PlaceMath.nightPlace(listOf(Triple(0L, 23 * hour, 0), Triple(23 * hour, 40 * hour, Social.UNKNOWN)), from, to))
    }

    @Test
    fun staysJoinOverMidnight() {
        val joined = PlaceMath.joinStays(listOf(22 * hour to 24 * hour, 24 * hour to 31 * hour, 40 * hour to 41 * hour))
        assertEquals(listOf(22 * hour to 31 * hour, 40 * hour to 41 * hour), joined)
    }

    @Test
    fun usualDaysAndArrival() {
        // 2 Dec 2026 is a Wednesday
        val wed = LocalDate.of(2026, 12, 2).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val stays = listOf(0, 7, 14).map { wed + it * day + 18 * hour to wed + it * day + 19 * hour } + (wed + 3 * day to wed + 3 * day + hour)
        assertEquals(listOf(DayOfWeek.WEDNESDAY), PlaceMath.usualDays(stays, ZoneOffset.UTC))
        assertEquals(0, PlaceMath.averageClock(listOf(23 * 3600, 3600)).let { if (it > 43_200) it - 86_400 else it } / 60)
        assertEquals(18 * 3600, PlaceMath.averageClock(listOf(17 * 3600, 19 * 3600)))
    }

    @Test
    fun anyPlaceCanBeAHome() {
        // A home with id 12: time there isn't out; work (id 2) is out and counts as work
        val day = Social.Day(listOf(Social.Stretch(0, 10 * hour, 12), Social.Stretch(10 * hour, 18 * hour, 2), Social.Stretch(18 * hour, 20 * hour, 11)),
            homes = setOf(12), works = setOf(2))
        assertEquals(10 * hour, day.outMs)
        assertEquals(8 * hour, day.workMs)
        assertEquals(12, day.mainHome)
        // The outing is the gym, not work
        assertEquals(listOf(18 * hour to 20 * hour), day.outings.map { it.start to it.end })
    }

    @Test
    fun aFormerHomeStaysHomeForTheDaysBefore() {
        // Mum's (id 1) was a home until day 5; days before still count it as home, not out
        val removed = 5 * day
        val former = mapOf(1 to removed)
        val earlier = PlaceMath.homesOn(setOf(0), former, 2 * day)
        assertEquals(setOf(0, 1), earlier)
        val stretches = listOf(Social.Stretch(2 * day, 2 * day + 10 * hour, 1), Social.Stretch(2 * day + 10 * hour, 2 * day + 12 * hour, Social.OUT))
        assertEquals(2 * hour, Social.Day(stretches, earlier, emptySet()).outMs)
        // From the day it stopped, it's somewhere out like any other place
        assertEquals(setOf(0), PlaceMath.homesOn(setOf(0), former, 5 * day))
        // A new place never takes a former home's id
        assertEquals(12, PlaceMath.nextId(listOf(PlaceMath.Place(10, "Gym", "place", 0, null, null, 100.0, emptySet(), emptySet(), null)), setOf(11)))
    }
}
