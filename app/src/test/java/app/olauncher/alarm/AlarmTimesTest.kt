package app.olauncher.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class AlarmTimesTest {

    private val zone = ZoneId.of("Australia/Sydney")
    private fun at(day: Int, hour: Int, minute: Int = 0, month: Int = 12) = ZonedDateTime.of(LocalDateTime.of(2026, month, day, hour, minute), zone)
    private val seven = 7 * 60
    private val weekdays = AlarmTimes.of(AlarmTimes.Days.WEEKDAYS)

    @Test
    fun onceRingsAtTheNextSuchTime() {
        val evening = AlarmTimes.turnedOn(Alarm("a", seven), at(30, 22))
        assertEquals(at(31, 7), AlarmTimes.next(evening, at(30, 22)))
        val early = AlarmTimes.turnedOn(Alarm("a", seven), at(30, 6))
        assertEquals(at(30, 7), AlarmTimes.next(early, at(30, 6)))
        assertNull(AlarmTimes.next(early, at(30, 7)))
        assertTrue(AlarmTimes.passed(early, at(30, 8)))
        assertFalse(AlarmTimes.rang(early).on)
    }

    @Test
    fun repeatingRingsOnItsDays() {
        val a = Alarm("a", seven, days = weekdays)
        assertEquals(at(31, 7), AlarmTimes.next(a, at(30, 9)))
        val friday = ZonedDateTime.of(2027, 1, 1, 9, 0, 0, 0, zone)
        assertEquals(ZonedDateTime.of(2027, 1, 4, 7, 0, 0, 0, zone), AlarmTimes.next(a, friday))
        assertTrue(AlarmTimes.rang(a).on)
        assertFalse(AlarmTimes.passed(a, friday))
        assertNull(AlarmTimes.next(a.copy(on = false), friday))
    }

    @Test
    fun skippingLeavesOutOneMorning() {
        val a = AlarmTimes.skipNext(Alarm("a", seven, days = DayOfWeek.entries.toSet()), at(30, 9))
        assertTrue(AlarmTimes.skips(a, at(30, 9)))
        assertEquals(2, AlarmTimes.next(a, at(30, 9))!!.toLocalDate().toEpochDay() - LocalDate.of(2026, 12, 30).toEpochDay())
        assertFalse(AlarmTimes.skips(a, at(31, 8)))
        assertNull(AlarmTimes.turnedOn(a, at(30, 9)).skip)
        assertNull(AlarmTimes.timed(a, 480, a.days, at(30, 9)).skip)
    }

    @Test
    fun daylightSavingKeepsTheClockTime() {
        val a = Alarm("a", 2 * 60 + 30, days = DayOfWeek.entries.toSet())
        val next = AlarmTimes.next(a, at(3, 22, month = 10))!!
        assertEquals(LocalDate.of(2026, 10, 4), next.toLocalDate())
        assertEquals(3, next.hour)
    }

    @Test
    fun orderAndSoonest() {
        val now = at(30, 22)
        val late = Alarm("late", 9 * 60, days = weekdays)
        val early = Alarm("early", 6 * 60, days = weekdays)
        val off = Alarm("off", 60, on = false)
        assertEquals(listOf("early", "late", "off"), AlarmTimes.ordered(listOf(off, late, early), now).map { it.id })
        assertEquals("early", AlarmTimes.soonest(listOf(off, late, early), now)!!.first.id)
    }

    @Test
    fun quickButtonsAreTheMostUsedTimes() {
        assertEquals(listOf(420, 450, 480), AlarmTimes.quick(emptyMap()))
        assertEquals(listOf(390, 420, 450), AlarmTimes.quick(mapOf(390 to 3)))
        assertEquals(listOf(390, 405, 480), AlarmTimes.quick(mapOf(390 to 3, 405 to 1, 480 to 2)))
        assertEquals(6 * 60, AlarmTimes.inHours(8, at(30, 22)))
    }

    @Test
    fun homeShowsItFromTheEveningBefore() {
        assertFalse(AlarmTimes.shows(at(31, 7), at(30, 12)))
        assertTrue(AlarmTimes.shows(at(31, 7), at(30, 18)))
        assertTrue(AlarmTimes.shows(at(31, 7), at(31, 1)))
        assertFalse(AlarmTimes.shows(at(31, 7), at(31, 8)))
        assertFalse(AlarmTimes.shows(null, at(31, 8)))
    }

    @Test
    fun daysHaveKinds() {
        AlarmTimes.Days.entries.filter { it != AlarmTimes.Days.SOME }.forEach { assertEquals(it, AlarmTimes.kind(AlarmTimes.of(it))) }
        assertEquals(AlarmTimes.Days.SOME, AlarmTimes.kind(setOf(DayOfWeek.MONDAY)))
    }

    @Test
    fun alarmsSurviveBeingWritten() {
        val a = Alarm("a", 415, days = weekdays, skip = 20817, name = "Work", tasks = listOf(AlarmTask.SCAN, AlarmTask.TYPE), surprise = true, code = "93", photo = "x",
            tag = "0a", snoozes = 0, check = AlarmCheck.STILL, sound = "file:x", soundName = "Song", volume = 60, louder = false, vibrate = false, look = AlarmLook.RED)
        assertEquals(listOf(a, Alarm("b", 0)), Alarm.read(Alarm.write(listOf(a, Alarm("b", 0)))))
        assertEquals(emptyList<Alarm>(), Alarm.read("nonsense"))
        assertEquals(emptyList<Alarm>(), Alarm.read("""[{"id":"a","minute":2000}]"""))
        assertEquals(500, Alarm.read("""[{"id":"a","minute":5,"steps":9999}]""").single().steps)
    }
}
