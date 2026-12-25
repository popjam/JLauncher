package app.olauncher.helper

import app.olauncher.helper.AppHabits.Event
import app.olauncher.helper.AppHabits.Kind
import app.olauncher.helper.DayTimeline.Block
import app.olauncher.helper.DayTimeline.Span
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class DayTimelineTest {

    private val m = 60_000L
    private val day = 24 * 60 * m

    private fun on(at: Long, pkg: String) = Event(at * m, Kind.RESUMED, pkg)
    private fun off(at: Long, pkg: String) = Event(at * m, Kind.PAUSED, pkg)

    @Test fun staysJoinShortGapsAndDropShortOnes() {
        val stays = DayTimeline.stays(listOf(Span(0, 20 * m, 1), Span(23 * m, 40 * m, 1), Span(50 * m, 52 * m, 2), Span(60 * m, 90 * m, 1)), 0, day)
        assertEquals(listOf(Span(0, 40 * m, 1), Span(60 * m, 90 * m, 1)), stays)
    }

    @Test fun staysAreClippedAtMidnight() {
        assertEquals(listOf(Span(0, 30 * m, 1), Span(day - 10 * m, day, 2)),
            DayTimeline.stays(listOf(Span(-60 * m, 30 * m, 1), Span(day - 10 * m, day + 60 * m, 2)), 0, day))
    }

    @Test fun sessionsNeedFifteenMinutesAndJoinBriefLeaves() {
        val events = listOf(on(0, "a"), off(8, "a"), on(9, "a"), off(20, "a"), on(30, "b"), off(44, "b"))
        assertEquals(listOf(DayTimeline.Session("a", 0, 20 * m)), DayTimeline.sessions(events, 0, day))
    }

    @Test fun anotherAppBetweenKeepsSessionsApart() {
        val events = listOf(on(0, "a"), on(10, "b"), on(11, "a"), off(21, "a"))
        assertEquals(emptyList<DayTimeline.Session>(), DayTimeline.sessions(events, 0, day))
    }

    @Test fun sessionsAcrossMidnightAreClipped() {
        val start = day
        val events = listOf(on(1440 - 30, "a"), Event(day + 20 * m, Kind.SCREEN_OFF))
        assertEquals(listOf(DayTimeline.Session("a", start, day + 20 * m)), DayTimeline.sessions(events, start, 2 * day))
        assertEquals(listOf(DayTimeline.Session("a", day - 30 * m, day)), DayTimeline.sessions(events, 0, day))
    }

    @Test fun skippedAppsAreLeftOut() {
        assertEquals(emptyList<DayTimeline.Session>(), DayTimeline.sessions(listOf(on(0, "home"), off(60, "home")), 0, day) { it == "home" })
    }

    @Test fun walksAreSteadyStepsForTenMinutes() {
        val walking = (0..12).map { (100 + it) * m to 1000L + it * 100 }
        val pottering = (0..20).map { (300 + it) * m to 3000L + it * 10 }
        assertEquals(listOf(DayTimeline.Walk(100 * m, 112 * m, 1200)), DayTimeline.walks(walking + pottering, 0, day))
    }

    @Test fun aPauseSplitsAWalkAndARestartedCounterCountsNothing() {
        val first = (0..11).map { it * m to it * 100L }
        val second = (0..11).map { (30 + it) * m to it * 100L }
        assertEquals(listOf(1100L, 1100L), DayTimeline.walks(first + second, 0, day).map { it.steps })
    }

    @Test fun musicHoursInARowAreOneBlock() {
        val hours = MutableList(24) { 0L }.apply { this[8] = 10 * m; this[9] = 20 * m; this[11] = 2 * m; this[20] = 30 * m }
        assertEquals(listOf(Block(8, 30 * m), Block(20, 30 * m)), DayTimeline.music(hours))
    }

    @Test fun hoursFollowTheClockOverDaylightSaving() {
        val zone = ZoneId.of("Australia/Melbourne")
        val spring = LocalDate.of(2026, 10, 4)
        assertEquals(Instant.parse("2026-10-03T16:00:00Z").toEpochMilli(), DayTimeline.hourStart(spring, 2, zone))
        assertEquals(Instant.parse("2026-10-03T16:00:00Z").toEpochMilli(), DayTimeline.hourStart(spring, 3, zone))
        val length = DayTimeline.hourStart(spring.plusDays(1), 0, zone) - DayTimeline.hourStart(spring, 0, zone)
        assertEquals(23 * 60 * m, length)
    }

    @Test fun orderIsByTimeWithUntimedLastAndTiesAsGiven() {
        val items = listOf("x" to null, "c" to 3L, "a" to 1L, "b" to 3L)
        assertEquals(listOf("a", "c", "b", "x"), DayTimeline.ordered(items) { it.second }.map { it.first })
    }

    @Test fun aLongNoteWithoutASummaryIsCutAndAShortOneIsKept() {
        val short = "Walked to the lake and back"
        assertEquals(short, DayTimeline.shortNote(short, 150))
        val long = (1..200).joinToString(" ") { "word$it" }
        assertEquals((1..30).joinToString(" ") { "word$it" } + "…", DayTimeline.shortNote(long, 150))
        assertEquals(long, DayTimeline.shortNote(long, 300))
    }
}
