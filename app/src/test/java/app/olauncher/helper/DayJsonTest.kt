package app.olauncher.helper

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class DayJsonTest {

    private val date = LocalDate.of(2026, 3, 4)

    @Test fun oneDayReadsAsItDoesFromTheWholeText() {
        val all = JSONObject()
        (1..9).forEach { day ->
            all.put("2026-03-0$day", JSONObject().put("ms", day).put("tracks", JSONObject().put("Say \"2026-03-04\": {now} \\", day)).put("last", "2026-03-04"))
        }
        listOf(all.toString(), all.toString(2), JSONObject().put("days", all).toString()).forEach { text ->
            (1..9).forEach { day -> assertEquals(all.getJSONObject("2026-03-0$day").toString(), DayJson.of(text, LocalDate.of(2026, 3, day)).toString()) }
        }
    }

    @Test fun aDayThatIsNotThereIsNothing() {
        assertNull(DayJson.of("{}", date))
        assertNull(DayJson.of("""{"2026-03-03":{"last":"2026-03-04"}}""", date))
        assertNull(DayJson.of("""{"2026-03-04":5}""", date))
        assertNull(DayJson.of("""{"2026-03-04":{"ms":5""", date))
    }
}
