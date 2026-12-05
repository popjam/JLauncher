package app.olauncher.helper

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

class NewsletterScheduleTest {

    private val zone = ZoneId.of("Australia/Sydney")

    /** Sat 5 Dec 2026, 10:00 */
    private val now = ZonedDateTime.of(2026, 12, 5, 10, 0, 0, 0, zone)

    private fun at(day: Int, hour: Int, minute: Int = 0) = ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone)

    @Test
    fun readsWhatThePhoneWrites() {
        val s = NewsletterSchedule.parse(JSONObject("""{"repeat": "weekly", "weekday": 6, "time": "07:30", "updatedAt": 5,
            "once": {"-Nabc": 1765000000000, "-Ndef": {"at": 1765100000000, "send": false}, "-Nbad": "x"}}"""))
        assertEquals(NewsletterSchedule.Repeat.WEEKLY, s.repeat)
        assertEquals(DayOfWeek.SATURDAY, s.weekday)
        assertEquals(7 * 60 + 30, s.minutes)
        assertEquals(mapOf("-Nabc" to 1765000000000L, "-Ndef" to 1765100000000L), s.once)
    }

    @Test
    fun nothingOrRubbishIsOff() {
        assertEquals(NewsletterSchedule(), NewsletterSchedule.parse(null))
        val s = NewsletterSchedule.parse(JSONObject("""{"repeat": "hourly", "weekday": 9, "time": "25:00"}"""))
        assertEquals(NewsletterSchedule.Repeat.OFF, s.repeat)
        assertEquals(DayOfWeek.SATURDAY, s.weekday)
        assertEquals(7 * 60, s.minutes)
        assertNull(s.next(now))
    }

    @Test
    fun writesTheRepeatTheBridgeReads() {
        val json = NewsletterSchedule(NewsletterSchedule.Repeat.DAILY, DayOfWeek.MONDAY, 21 * 60 + 5).repeatJson(42)
        assertEquals("daily", json.getString("repeat"))
        assertEquals(1, json.getInt("weekday"))
        assertEquals("21:05", json.getString("time"))
        assertEquals(42L, json.getLong("updatedAt"))
        // Round trip
        assertEquals(NewsletterSchedule.Repeat.DAILY, NewsletterSchedule.parse(json).repeat)
        assertEquals(21 * 60 + 5, NewsletterSchedule.parse(json).minutes)
    }

    @Test
    fun dailyRunsLaterTodayOrTomorrow() {
        val later = NewsletterSchedule(NewsletterSchedule.Repeat.DAILY, minutes = 21 * 60)
        assertEquals(at(5, 21), later.nextRepeat(now))
        val earlier = NewsletterSchedule(NewsletterSchedule.Repeat.DAILY, minutes = 7 * 60)
        assertEquals(at(6, 7), earlier.nextRepeat(now))
        // Exactly now has just gone
        assertEquals(at(6, 10), NewsletterSchedule(NewsletterSchedule.Repeat.DAILY, minutes = 10 * 60).nextRepeat(now))
    }

    @Test
    fun weeklyRunsOnItsDay() {
        // Saturday later today, Saturday earlier today (a week on), and a Monday
        assertEquals(at(5, 18), NewsletterSchedule(NewsletterSchedule.Repeat.WEEKLY, DayOfWeek.SATURDAY, 18 * 60).nextRepeat(now))
        assertEquals(at(12, 7), NewsletterSchedule(NewsletterSchedule.Repeat.WEEKLY, DayOfWeek.SATURDAY, 7 * 60).nextRepeat(now))
        assertEquals(at(7, 7), NewsletterSchedule(NewsletterSchedule.Repeat.WEEKLY, DayOfWeek.MONDAY, 7 * 60).nextRepeat(now))
    }

    @Test
    fun nextIsTheSoonestOfRepeatAndOneOffs() {
        val ms = { t: ZonedDateTime -> t.toInstant().toEpochMilli() }
        val s = NewsletterSchedule(NewsletterSchedule.Repeat.DAILY, minutes = 21 * 60,
            once = mapOf("past" to ms(at(5, 9)), "soon" to ms(at(5, 12)), "later" to ms(at(8, 9))))
        assertEquals(listOf("soon", "later"), s.upcoming(now).map { it.first })
        assertEquals(at(5, 12), s.next(now))
        val onlyRepeat = s.copy(once = mapOf("later" to ms(at(8, 9))))
        assertEquals(at(5, 21), onlyRepeat.next(now))
        assertEquals(at(8, 9), s.copy(repeat = NewsletterSchedule.Repeat.OFF, once = mapOf("later" to ms(at(8, 9)))).next(now))
    }

    @Test
    fun daylightSavingKeepsTheClockTime() {
        // Sydney's clocks went forward on Sun 4 Oct 2026
        val before = ZonedDateTime.of(2026, 10, 3, 22, 0, 0, 0, zone)
        val next = NewsletterSchedule(NewsletterSchedule.Repeat.DAILY, minutes = 7 * 60).nextRepeat(before)!!
        assertEquals(7, next.hour)
        assertEquals(4, next.dayOfMonth)
    }
}
