package app.olauncher.helper

import app.olauncher.helper.AppHabits.Event
import app.olauncher.helper.AppHabits.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class AppHabitsTest {

    private val min = 60_000L
    private val hour = 60 * min

    @Test
    fun countsOpensAndMinutesPerHour() {
        val events = listOf(
            // 9:50-10:10 in Chat, across the hour
            Event(9 * hour + 50 * min, Kind.RESUMED, "chat"),
            // Another of Chat's screens isn't another open
            Event(9 * hour + 55 * min, Kind.PAUSED, "chat"),
            Event(9 * hour + 55 * min, Kind.RESUMED, "chat"),
            Event(10 * hour + 10 * min, Kind.PAUSED, "chat"),
            Event(10 * hour + 10 * min, Kind.RESUMED, "reels"),
            Event(10 * hour + 40 * min, Kind.SCREEN_OFF),
            // Back to Reels after the screen was off is an open
            Event(12 * hour, Kind.RESUMED, "reels"),
            Event(12 * hour + 5 * min, Kind.PAUSED, "reels"),
        )
        val days = AppHabits.fromEvents(events, 0L, 24 * hour)
        val chat = days.getValue("chat")
        assertEquals(1, chat.opens)
        assertEquals(10, chat.hours[9])
        assertEquals(10, chat.hours[10])
        val reels = days.getValue("reels")
        assertEquals(2, reels.opens)
        assertEquals(30, reels.hours[10])
        assertEquals(5, reels.hours[12])
    }

    @Test
    fun stillOpenAtTheEndCountsUpToIt() {
        val days = AppHabits.fromEvents(listOf(Event(23 * hour + 30 * min, Kind.RESUMED, "news")), 0L, 24 * hour)
        assertEquals(30, days.getValue("news").hours[23])
    }

    @Test
    fun byLabelAddsPackagesWithTheSameName() {
        val days = mapOf("a.one" to AppHabits.Day(2, IntArray(24) { if (it == 8) 5 else 0 }), "a.two" to AppHabits.Day(1, IntArray(24) { if (it == 8) 3 else 0 }))
        val named = AppHabits.byLabel(days) { "App" }
        assertEquals(3, named.getValue("App").opens)
        assertEquals(8, named.getValue("App").hours[8])
    }
}
