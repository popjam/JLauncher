package app.olauncher.helper

import app.olauncher.helper.Defensive.Fix
import app.olauncher.helper.Defensive.Habit
import app.olauncher.helper.Defensive.Strictness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class DefensiveTest {

    private val hour = Defensive.HOUR
    private val today = LocalDate.of(2026, 12, 20)
    private val now = 1_000_000_000_000L
    private val all = Habit.values().toSet()

    private fun days(vararg ms: Long) = ms.mapIndexed { i, v -> today.minusDays(i.toLong()) to v }.toMap()

    @Test fun screenNeedsThreeOfFourDays() {
        val two = Defensive.Signals(today, totals = days(7 * hour, 7 * hour, 1 * hour, 1 * hour))
        assertNull(Defensive.screen(two, Strictness.STANDARD, null))
        val three = Defensive.Signals(today, totals = days(7 * hour, 7 * hour, 1 * hour, 7 * hour))
        val s = Defensive.screen(three, Strictness.STANDARD, null)!!
        assertEquals(3, s.days)
        assertEquals(listOf(Fix.Lockdown(hour), Fix.Lockdown(2 * hour), Fix.Lockdown(4 * hour)), s.options)
    }

    @Test fun strictnessMovesTheLine() {
        val signals = Defensive.Signals(today, totals = days(5 * hour, 5 * hour, 5 * hour, 0))
        assertNull(Defensive.screen(signals, Strictness.STANDARD, null))
        val firm = Defensive.screen(signals, Strictness.FIRM, null)!!
        assertEquals(Fix.Lockdown(4 * hour), firm.options[1])
        assertNull(Defensive.screen(Defensive.Signals(today, totals = days(7 * hour, 7 * hour, 7 * hour)), Strictness.GENTLE, null))
    }

    @Test fun furtherOverMeansLonger() {
        val s = Defensive.screen(Defensive.Signals(today, totals = days(9 * hour, 9 * hour, 9 * hour)), Strictness.STANDARD, null)!!
        assertEquals(Fix.Lockdown(4 * hour), s.options[1])
    }

    @Test fun countFromIgnoresOlderDays() {
        val signals = Defensive.Signals(today, totals = days(7 * hour, 7 * hour, 7 * hour, 7 * hour))
        assertNull(Defensive.screen(signals, Strictness.STANDARD, today.minusDays(1)))
    }

    @Test fun oneAppCountsCombinedNameAndLocksItsPackages() {
        val apps = (0..3).associate { today.minusDays(it.toLong()) to mapOf("YouTube" to 3 * hour, "Phone" to 5 * hour) }
        val signals = Defensive.Signals(today, apps = apps, lockable = mapOf("YouTube" to listOf("com.google.android.youtube", "com.teamsmart.videomanager.tv")))
        val list = Defensive.apps(signals, Strictness.STANDARD) { null }
        assertEquals(1, list.size)
        val s = list.first()
        assertEquals("app:YouTube", s.key)
        assertEquals(listOf(1, 3, 6), s.options.map { (it as Fix.Lock).days })
        assertEquals(2, (s.options.first() as Fix.Lock).pkgs.size)
    }

    @Test fun lateNightsUseUsualTimes() {
        val nights = (0..6).associate { i ->
            val d = today.minusDays(i.toLong())
            d to Defensive.Night(d.minusDays(1).atTime(23, 50), d.atTime(7, 10), if (i < 3) 40 * 60_000L else 0, 0)
        }
        val s = Defensive.late(Defensive.Signals(today, nights = nights), Strictness.STANDARD, null)!!
        val fix = s.options[1] as Fix.Nightly
        assertEquals(LocalTime.of(23, 0), fix.start)
        assertEquals(LocalTime.of(7, 15), fix.end)
        assertEquals(7, fix.nights)
    }

    @Test fun earlyBedtimeStartsEarlier() {
        val nights = (0..6).associate { i ->
            val d = today.minusDays(i.toLong())
            d to Defensive.Night(d.minusDays(1).atTime(22, 30), d.atTime(6, 30), if (i < 3) 40 * 60_000L else 0, 0)
        }
        assertEquals(LocalTime.of(22, 30), (Defensive.late(Defensive.Signals(today, nights = nights), Strictness.STANDARD, null)!!.options[0] as Fix.Nightly).start)
    }

    @Test fun usualTimeAcrossMidnight() {
        assertEquals(LocalTime.of(0, 0), Defensive.usual(listOf(LocalTime.of(23, 30), LocalTime.of(0, 30))))
    }

    @Test fun morningsEndAfterUsualWake() {
        val nights = (0..6).associate { i ->
            val d = today.minusDays(i.toLong())
            d to Defensive.Night(d.minusDays(1).atTime(23, 0), d.atTime(6, 40), 0, if (i < 3) 30 * 60_000L else 0)
        }
        val s = Defensive.morning(Defensive.Signals(today, nights = nights), Strictness.STANDARD, null)!!
        assertEquals(listOf(LocalTime.of(7, 30), LocalTime.of(8, 0), LocalTime.of(8, 30)), s.options.map { (it as Fix.Mornings).end })
        assertEquals(LocalTime.of(6, 30), (s.options.first() as Fix.Mornings).start)
    }

    @Test fun spendingNeedsALimitAndARun() {
        val limit = 700_00L
        val run = Defensive.Signals(today, spend = days(150_00, 150_00, 150_00), weekLimitCents = limit, shopApps = listOf("uber"))
        assertEquals(3, Defensive.spend(run, Strictness.STANDARD, null)!!.days)
        val spread = Defensive.Signals(today, spend = days(150_00, 0, 150_00, 0, 150_00), weekLimitCents = limit, shopApps = listOf("uber"))
        assertNull(Defensive.spend(spread, Strictness.STANDARD, null))
        assertNull(Defensive.spend(run.copy(weekLimitCents = 0), Strictness.STANDARD, null))
        val week = Defensive.Signals(today, spend = days(800_00), weekLimitCents = limit, shopApps = listOf("uber"))
        assertTrue(Defensive.spend(week, Strictness.STANDARD, null) != null)
    }

    @Test fun declineSnoozesByStrictnessAcceptQuietens() {
        val signals = Defensive.Signals(today, totals = days(7 * hour, 7 * hour, 7 * hour))
        val declined = Defensive.declined(emptyMap(), "screen", Strictness.FIRM, now)
        assertTrue(Defensive.due(signals, Strictness.STANDARD, all, declined, now + 2 * hour).isEmpty())
        assertEquals(1, Defensive.due(signals, Strictness.STANDARD, all, declined, now + 3 * hour).size)
        val accepted = Defensive.accepted(emptyMap(), "screen", now + 2 * hour, today)
        assertTrue(Defensive.due(signals, Strictness.STANDARD, all, accepted, now + 30 * hour).isEmpty())
        assertTrue(Defensive.due(signals, Strictness.STANDARD, all, accepted, now + 27 * hour).isEmpty())
    }

    @Test fun switchedOffHabitsAreSkipped() {
        val signals = Defensive.Signals(today, totals = days(7 * hour, 7 * hour, 7 * hour))
        assertTrue(Defensive.due(signals, Strictness.STANDARD, all - Habit.SCREEN, emptyMap(), now).isEmpty())
    }

    @Test fun worstFirst() {
        val apps = (0..3).associate { today.minusDays(it.toLong()) to mapOf("A" to 3 * hour, "B" to 5 * hour) }
        val signals = Defensive.Signals(today, apps = apps, lockable = mapOf("A" to listOf("a"), "B" to listOf("b")))
        assertEquals(listOf("B", "A"), Defensive.due(signals, Strictness.STANDARD, all, emptyMap(), now).map { it.subject })
    }

    @Test fun nightlyWindowsStartTonight() {
        val at = LocalDateTime.of(2026, 12, 20, 21, 0)
        val w = Defensive.windows(Fix.Nightly(LocalTime.of(23, 30), LocalTime.of(7, 0), 3), at)
        assertEquals(3, w.size)
        assertEquals(LocalDateTime.of(2026, 12, 20, 23, 30), w.first().start)
        assertEquals(LocalDateTime.of(2026, 12, 23, 7, 0), w.last().end)
    }

    @Test fun nightlyAfterMidnightKeepsTonight() {
        val at = LocalDateTime.of(2026, 12, 21, 1, 0)
        val w = Defensive.windows(Fix.Nightly(LocalTime.of(23, 30), LocalTime.of(7, 0), 2), at)
        assertEquals(LocalDateTime.of(2026, 12, 20, 23, 30), w.first().start)
    }

    @Test fun morningWindowsSkipPastOnes() {
        val at = LocalDateTime.of(2026, 12, 20, 9, 0)
        val w = Defensive.windows(Fix.Mornings(LocalTime.of(6, 30), LocalTime.of(8, 0), 7), at)
        assertEquals(7, w.size)
        assertEquals(LocalDateTime.of(2026, 12, 21, 6, 30), w.first().start)
    }

    @Test fun trioStaysDistinct() {
        assertEquals(listOf(1L, 2L, 4L), Defensive.trio(1, 1, 30, 1))
        assertEquals(listOf(1L, 3L, 6L), Defensive.trio(3, 1, 30, 1))
        assertEquals(listOf(14L, 29L, 30L), Defensive.trio(40, 1, 30, 1))
    }

    @Test fun stateRoundTrips() {
        val state = mapOf("screen" to Defensive.RuleState(1, 2, today), "app:YouTube" to Defensive.RuleState(3, 0, null))
        assertEquals(state, Defensive.decode(Defensive.encode(state)))
        assertEquals(setOf(Habit.LATE, Habit.APP), Defensive.decodeHabits(Defensive.encodeHabits(setOf(Habit.LATE, Habit.APP))))
    }

    @Test fun neverSuggestsLockingT3() {
        val apps = (0..3).associate { today.minusDays(it.toLong()) to mapOf("T3 Code" to 5 * hour, "YouTube" to 3 * hour) }
        val signals = Defensive.Signals(today, apps = apps, lockable = mapOf("T3 Code" to listOf("com.t3tools.t3code"), "YouTube" to listOf("com.google.android.youtube")))
        assertEquals(listOf("app:YouTube"), Defensive.apps(signals, Strictness.STANDARD) { null }.map { it.key })
        assertTrue(Defensive.neverLocked("com.t3tools.t3code"))
        assertTrue(!Defensive.neverLocked("com.google.android.youtube"))
    }
}
