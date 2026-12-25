package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3HistoryTest {

    private val heat = """{"measure":"heat","unit":"celsius","recording":true,"hotAt":95,"from":"2030-01-01T09:00:00.000Z",
        "to":"2030-01-02T09:00:00.000Z","stepSeconds":600,"points":[
        {"at":"2030-01-02T08:00:00.000Z","average":60,"highest":70,"program":"WSL VM"},
        {"at":"2030-01-02T08:10:00.000Z","average":90,"highest":97,"hot":true},
        {"at":"2030-01-02T08:50:00.000Z","average":72,"highest":75}],"unavailable":null,"reason":null}"""

    @Test
    fun theLineBreaksWhereNothingWasRecorded() {
        val h = T3History.parse(heat)
        assertEquals(listOf(2, 1), T3History.segments(h.points, h.stepMs).map { it.size })
        assertEquals("WSL VM", h.points.first().program)
        assertNull(h.points.last().program)
        assertEquals(97f, h.extreme()!!.highest)
        assertEquals(74f, h.usual()!!, 0.01f)
        assertEquals(100f, T3History.top(h))
        assertNull(h.unavailable)
    }

    @Test
    fun aDiskIsShownAsFreeSpace() {
        val h = T3History.parse("""{"measure":"disk","unit":"percent","disk":{"name":"C:","totalBytes":1000},
            "points":[{"at":"2030-01-02T08:00:00.000Z","average":75,"highest":80}]}""")
        assertTrue(h.free)
        assertEquals(250f, h.now()!!)
        assertEquals(1000f, T3History.top(h))
    }

    @Test
    fun anOfflineMachineHasNoPoints() {
        val h = T3History.parse("""{"measure":"cpu","unit":"percent","points":[],"unavailable":"offline","reason":"Mac is offline."}""")
        assertEquals("offline", h.unavailable)
        assertNull(h.now())
        assertEquals("Mac is offline.", h.reason)
    }

    @Test
    fun onlyMeterRowsHaveAHistory() {
        assertEquals("memory", T3History.measureOf("mem:env-pc"))
        assertEquals("disk", T3History.measureOf("disk:env-pc:C:"))
        assertNull(T3History.measureOf("wsl:env-pc"))
        assertNull(T3History.measureOf("app:env-pc:0"))
    }

    @Test
    fun theTopRoundsUp() {
        fun top(degrees: Int) = T3History.top(T3History.parse("""{"measure":"heat","unit":"celsius","points":[{"at":"2030-01-02T08:00:00.000Z","average":$degrees,"highest":$degrees}]}"""))
        assertEquals(100f, top(94))
        assertEquals(90f, top(90))
    }

    @Test
    fun theLeastFreeSpaceIsAtTheFullestMoment() {
        val h = T3History.parse("""{"measure":"disk","unit":"percent","disk":{"name":"C:","totalBytes":1000},
            "points":[{"at":"2030-01-02T08:00:00.000Z","average":75,"highest":80},{"at":"2030-01-02T08:10:00.000Z","average":76,"highest":77}]}""")
        assertEquals(200f, h.least()!!, 0.01f)
    }
}
