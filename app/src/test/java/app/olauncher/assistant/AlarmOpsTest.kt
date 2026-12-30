package app.olauncher.assistant

import app.olauncher.alarm.Alarm
import app.olauncher.alarm.AlarmCheck
import app.olauncher.alarm.AlarmLook
import app.olauncher.alarm.AlarmTask
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

class AlarmOpsTest {

    private val now = ZonedDateTime.of(2026, 12, 30, 22, 0, 0, 0, ZoneId.of("Australia/Sydney"))
    private val alarm = Alarm("a", 420, date = now.toLocalDate().plusDays(1).toEpochDay())
    private fun edit(json: String, a: Alarm = alarm) = AlarmOps.edited(null, a, JSONObject(json), now)

    @Test
    fun changesWhatIsAsked() {
        val out = edit("""{"tasks": ["sums", "steps"], "steps": 60, "sumsLevel": "hard", "snoozes": 0, "check": "still", "screen": "red", "louder": "off", "name": " Work "}""")
        assertEquals(alarm.copy(tasks = listOf(AlarmTask.SUMS, AlarmTask.STEPS), steps = 60, hard = 2, snoozes = 0, check = AlarmCheck.STILL, look = AlarmLook.RED, louder = false, name = "Work"), out)
    }

    @Test
    fun aNewTimeOrDaysKeepTheRest() {
        val out = edit("""{"time": "06:30", "days": ["sat", "sun"]}""", alarm.copy(steps = 80))
        assertEquals(390, out.minute)
        assertEquals(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), out.days)
        assertEquals(80, out.steps)
    }

    @Test
    fun refusesWhatDoesNotFit() {
        listOf("""{"steps": 100000}""", """{"tasks": []}""", """{"tasks": ["nap"]}""", """{"tasks": ["scan"]}""", """{"tasks": ["tag"]}""", """{"sound": "x"}""",
            """{"check": "never"}""", """{"time": "25:00"}""", """{"louder": "maybe"}""").forEach {
            assertThrows(it, Exception::class.java) { edit(it) }
        }
    }
}
