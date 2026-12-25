package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class OffPhoneTest {

    private val zone = ZoneId.of("Australia/Sydney")
    private val rules = OffPhoneRules(OffPhoneSettings(), zone)
    private val hour = 60 * 60_000L

    private fun at(text: String) = LocalDateTime.parse("2026-12-$text").atZone(zone).toInstant().toEpochMilli()

    private fun lock(since: String, covered: String? = null, until: String? = null) = Lock(at(since), covered?.let { at(it) } ?: 0L, until?.let { at(it) } ?: 0L)

    private fun now(text: String, boot: Int = 1, moved: Long = 0L) = at(text).let { Moment(it + moved, it - at("20T00:00") + boot, boot) }

    private fun away(from: String, to: String, start: String = from, kept: OffPhone? = OffPhone()): OffPhone =
        rules.inUse(rules.putDown(rules.look(kept, now(from), lock(start)), now(from), lock(start)), now(to), lock(start))

    @Test
    fun everyFullHourOffThePhoneEarnsOneLine() {
        assertEquals(0, away("26T10:00", "26T10:59").lines)
        assertEquals(1, away("26T10:00", "26T11:00").lines)
        assertEquals(3, away("26T10:00", "26T13:20").lines)
    }

    @Test
    fun usingThePhoneStartsTheHourAgain() {
        val run = lock("26T09:00")
        var state = away("26T10:00", "26T10:50", start = "26T09:00")
        state = rules.putDown(state, now("26T10:51"), run)
        state = rules.inUse(state, now("26T11:40"), run)
        assertEquals(0, state.lines)
        state = rules.putDown(state, now("26T11:41"), run)
        assertEquals(1, rules.inUse(state, now("26T12:41"), run).lines)
    }

    @Test
    fun lookingAtTheLockScreenKeepsTheHourGoing() {
        val run = lock("26T10:00")
        var state = rules.putDown(OffPhone(), now("26T10:00"), run)
        state = rules.look(state, now("26T10:30"), run)
        state = rules.putDown(state, now("26T10:31"), run)
        assertEquals(1, rules.inUse(state, now("26T11:00"), run).lines)
    }

    @Test
    fun aLockdownStartsWithNoneAndTakesThemAlong() {
        val put = rules.putDown(OffPhone(), now("26T10:00"), null)
        val on = rules.inUse(put, now("26T13:30"), lock("26T12:00"))
        assertEquals(1, on.lines)
        assertEquals(1, rules.look(on, now("26T14:00"), lock("26T12:00")).lines)
        assertEquals(0, rules.look(on, now("26T14:00"), null).lines)
        assertEquals(0, rules.look(on, now("26T15:00"), lock("26T14:50")).lines)
        assertEquals(0, rules.inUse(put, now("26T13:30"), null).lines)
    }

    @Test
    fun aLockdownThatEndedUnseenTakesItsLinesWithIt() {
        val first = lock("26T09:00", covered = "26T09:00", until = "26T12:00")
        val put = rules.putDown(OffPhone(), now("26T09:30"), first).copy(lines = 2)
        val second = rules.inUse(put, now("26T15:30"), lock("26T09:00", covered = "26T14:00", until = "26T17:00"))
        assertEquals(1, second.lines)
        val joined = rules.inUse(put, now("26T12:40"), lock("26T09:00", covered = "26T12:00", until = "26T17:00"))
        assertEquals(2 + 3, joined.lines)
    }

    @Test
    fun aFirstLookInTheMiddleOfALockdownStartsWithNone() {
        assertEquals(0, rules.look(null, now("26T10:00"), lock("24T10:00")).lines)
    }

    @Test
    fun theNightEarnsNothingAndTheMorningGivesOne() {
        val night = away("26T22:30", "27T06:59", start = "26T20:00")
        assertEquals(0, night.lines)
        assertEquals(1, away("26T22:30", "27T07:00", start = "26T20:00").lines)
        assertEquals(1, away("26T22:30", "27T07:59", start = "26T20:00").lines)
        assertEquals(2, away("26T22:30", "27T08:00", start = "26T20:00").lines)
        assertEquals(1 + 1 + 1, away("26T21:15", "27T08:10", start = "26T20:00").lines)
    }

    @Test
    fun linesFromBeforeTheNightAreKept() {
        val evening = away("26T18:00", "26T20:00", start = "26T17:00")
        assertEquals(2, evening.lines)
        assertEquals(3, rules.look(evening, now("27T07:30"), lock("26T17:00")).lines)
    }

    @Test
    fun theFreeLineComesOncePerMorning() {
        val run = lock("26T20:00")
        var state = rules.look(OffPhone(), now("26T21:00"), run)
        state = rules.look(state, now("27T06:59"), run)
        assertEquals(0, state.lines)
        state = rules.look(state, now("27T07:01"), run)
        assertEquals(1, state.lines)
        state = rules.look(state.copy(lines = 0), now("27T12:00"), run)
        assertEquals(0, state.lines)
        assertEquals(0, rules.look(state, now("27T12:01", boot = 2), run).lines)
        assertEquals(1, rules.look(state, now("28T07:00"), run).lines)
        assertEquals(0, rules.look(OffPhone(), now("27T08:00"), lock("27T07:30")).lines)
    }

    @Test
    fun aRestartOvernightChangesNothing() {
        val run = lock("26T20:00")
        var state = rules.putDown(rules.look(OffPhone(), now("26T21:00"), run), now("26T22:30"), run)
        state = OffPhone.parse(state.json())!!
        state = rules.look(state, now("27T03:00", boot = 2), run)
        state = rules.look(state, now("27T07:10", boot = 2), run)
        assertEquals(1, state.lines)
        assertEquals(2, rules.inUse(state, now("27T08:05", boot = 2), run).lines)
        val day = rules.putDown(OffPhone(), now("26T10:00"), lock("26T09:00"))
        assertEquals(2, rules.inUse(day, now("26T12:10", boot = 2), lock("26T09:00")).lines)
    }

    @Test
    fun movingTheClockHandsOutNothing() {
        val run = lock("26T09:00")
        val put = rules.putDown(OffPhone(), now("26T10:00"), run)
        assertEquals(0, rules.inUse(put, now("26T10:20", moved = 5 * hour), run).lines)
        assertEquals(2, rules.inUse(put, now("26T12:05", moved = -2 * hour), run).lines)
        assertEquals(1, rules.inUse(put, now("26T12:05", moved = -5 * hour), run).lines)
        val morning = rules.look(rules.look(OffPhone(), now("26T10:00"), run), now("27T07:30"), run)
        assertEquals(1, morning.lines)
        listOf(24, 48, 13, -24).forEach { by ->
            val moved = rules.look(morning, now("27T07:40", moved = by * hour), run)
            assertTrue("$by h: ${moved.lines}", moved.lines <= 1)
            assertEquals("$by h and back", 1, rules.look(moved, now("27T07:50"), run).lines)
        }
    }

    @Test
    fun theNightCanBeSetOrLeftOut() {
        val late = OffPhoneRules(OffPhoneSettings(nightFrom = "01:00", nightTo = "09:00", earnMinutes = 30), zone)
        assertTrue(late.night(at("27T08:59")))
        assertFalse(late.night(at("27T00:59")))
        val run = lock("26T20:00")
        val state = late.putDown(late.look(OffPhone(), now("26T21:00"), run), now("27T00:00"), run)
        assertEquals(2 + 1 + 1, late.inUse(state, now("27T09:30"), run).lines)
        val none = OffPhoneRules(OffPhoneSettings(nightFrom = "07:00", nightTo = "07:00"), zone)
        assertFalse(none.night(at("27T03:00")))
        assertEquals(10, none.inUse(none.putDown(OffPhone(), now("26T22:00"), run), now("27T08:00"), run).lines)
    }

    @Test
    fun itTellsWhenTheNextLineComes() {
        val run = lock("26T09:00")
        val state = rules.look(OffPhone(), now("26T10:00"), run)
        assertEquals(at("26T11:00"), rules.next(state, at("26T10:00")))
        assertEquals(at("27T07:00"), rules.next(state, at("26T22:30")))
        assertEquals(at("27T07:00"), rules.next(state, at("27T03:00")))
        val free = rules.look(state, now("27T07:00"), run)
        assertEquals(at("27T08:10"), rules.next(free, at("27T07:10")))
    }

    @Test
    fun hoursOffThePhoneCheerItUpAlwaysButNotAtNight() {
        fun rests(from: String, to: String) = rules.inUse(rules.putDown(OffPhone(), now(from), null), now(to), null).rests
        assertEquals(listOf(Rest(at("26T10:00"), 2)), rests("26T10:00", "26T12:30"))
        assertEquals(emptyList<Rest>(), rests("26T10:00", "26T10:40"))
        assertEquals(emptyList<Rest>(), rests("26T18:00", "27T08:30"))
        assertEquals(listOf(Rest(at("27T00:40"), 1)), rests("27T00:40", "27T08:30"))
        val off = OffPhoneRules(OffPhoneSettings(rest = false), zone)
        assertEquals(emptyList<Rest>(), off.inUse(off.putDown(OffPhone(), now("26T10:00"), null), now("26T12:00"), null).rests)
    }

    @Test
    fun oneHourIsOneStageHappier() {
        val limits = listOf(30, 60, 120, 240)
        fun after(used: Int, times: Int, more: Int = 0, kept: MoodRest = MoodRest("2026-12-26")) = kept.rested(used * 60_000L, times, limits).minutes((used + more) * 60_000L)
        assertEquals(60, after(180, 1))
        assertEquals(120, after(180, 1, more = 60))
        assertEquals(30, after(180, 2))
        assertEquals(0, after(180, 3))
        assertEquals(0, after(180, 9))
        assertEquals(20, after(20, 1))
        assertEquals(0, after(30, 1))
        assertEquals(0, after(59, 1))
        assertEquals(30, after(119, 1))
        assertEquals(30, after(60, 1))
        assertEquals(120, after(700, 1))
        val once = MoodRest("2026-12-26").rested(180 * 60_000L, 1, limits)
        assertEquals(120, once.minutes(240 * 60_000L))
        assertEquals(60, once.rested(240 * 60_000L, 1, limits).minutes(240 * 60_000L))
        assertEquals(60, once.minutes(100 * 60_000L))
        assertEquals(once, MoodRest.parse(once.json()).on(LocalDate.parse("2026-12-26")))
        assertEquals(15, once.on(LocalDate.parse("2026-12-27")).minutes(15 * 60_000L))
    }

    @Test
    fun theStagesAreTheAvatarsOwn() {
        val moods = T3Moods.parse("""[{"name":"level-1","label":"One","when":[{"signal":"screenMinutes","below":30}]},
            {"name":"level-2","label":"Two","when":[{"signal":"screenMinutes","above":30,"below":60}]},
            {"name":"level-3","label":"Three","when":[{"signal":"screenMinutes","above":60}]},
            {"name":"mine","label":"Mine","when":[{"signal":"screenMinutes","above":45}]}]""")
        assertEquals(listOf(30, 60), MoodRest.limits(moods))
        val phone = PhoneNow(600, screenMinutes = 180, moodMinutes = 60)
        assertTrue(T3Moods.holds(MoodCondition("screenMinutes", above = 60.0, below = 120.0), phone))
        val sent = T3Signals.body(0L, phone)
        assertEquals(180, sent.getInt("screenMinutes"))
        assertEquals(60, sent.getInt("moodMinutes"))
    }

    @Test
    fun theStateIsKeptAsItIs() {
        val state = OffPhone(3, 4L, 5L, 6L, 7L, 11L, 8, 9L, listOf(Rest(10L, 2)))
        assertEquals(state, OffPhone.parse(state.json()))
        assertEquals(null, OffPhone.parse("{}"))
        assertEquals(OffPhoneSettings(), OffPhoneSettings.of(null))
    }
}
