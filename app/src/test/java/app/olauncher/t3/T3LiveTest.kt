package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3LiveTest {

    private val live = AssistantLive("m2", "Half an ans", null)

    private fun chat(vararg ids: String) = T3Assistant.parse(
        """{"enabled":true,"chat":[${ids.joinToString(",") { """{"id":"$it","at":"2026-12-24T10:00:00Z","from":"assistant","text":"Hi","read":false}""" }}]}"""
    )!!.chat

    @Test
    fun parsesTheEvents() {
        assertEquals(T3LiveEvent.Changed, T3Live.parse("""data: {"type":"changed"}"""))
        assertEquals(T3LiveEvent.Live(null), T3Live.parse("""data: {"type":"live","live":null}"""))
        assertEquals(T3LiveEvent.Live(AssistantLive("m1", "", "Checking your calendar")),
            T3Live.parse("""data: {"type":"live","live":{"id":"m1","text":"","doing":"Checking your calendar"}}"""))
        assertEquals(T3LiveEvent.Live(AssistantLive("m1", "Hello", null)),
            T3Live.parse("""data:{"type":"live","live":{"id":"m1","text":"Hello"}}"""))
        listOf("", ": ping", "event: live", "data: nonsense", """data: {"type":"other"}""", """data: {"type":"live","live":{"text":"x"}}""")
            .forEach { assertNull(it, T3Live.parse(it)) }
    }

    @Test
    fun reconnectGapsGrowAndStop() {
        assertEquals(listOf(2_000L, 5_000L, 15_000L, 30_000L, 30_000L), (0..4).map(T3Live::gap))
    }

    @Test
    fun redrawsAreSpacedOut() {
        assertEquals(0, T3Live.drawIn(0, 10_000))
        assertEquals(400, T3Live.drawIn(10_000, 10_100))
        assertEquals(0, T3Live.drawIn(10_000, 10_500))
    }

    @Test
    fun onlyARealAnswerCountsAsNotSupported() {
        listOf(200, 401, 404, 423, 500).forEach { assertTrue(T3Live.unsupported(it)) }
        listOf(0, 502, 503, 504).forEach { assertFalse(T3Live.unsupported(it)) }
        assertTrue(T3Live.eventStream("text/event-stream; charset=utf-8"))
        assertFalse(T3Live.eventStream("application/json"))
        assertFalse(T3Live.eventStream(null))
    }

    @Test
    fun aTakenBackAnswerStaysForAMoment() {
        val kept = T3Live.next(null, live, 0)
        val going = T3Live.next(kept, null, 100)!!
        assertEquals(100 + T3Live.HOLD_MS, going.endsAt)
        assertEquals(going, T3Live.next(going, null, 900))
        assertEquals(going, T3Live.current(going, emptyList(), false, 1_000))
        assertNull(T3Live.current(going, emptyList(), false, 100 + T3Live.HOLD_MS))
        assertNull(T3Live.current(going, emptyList(), true, 200))
        assertEquals(kept, T3Live.current(kept, emptyList(), true, 200))
        assertNull(T3Live.next(T3Live.next(null, AssistantLive("m2", "", "Looking"), 0), null, 1))
    }

    @Test
    fun theFinishedMessageReplacesTheLiveOne() {
        val kept = T3Live.next(null, live, 0)
        assertEquals(kept, T3Live.current(kept, chat("m1"), false, 1))
        assertNull(T3Live.current(kept, chat("m1", "m2"), false, 1))
    }

    @Test
    fun aFinishedAnswerNeverComesBack() {
        val kept = T3Live.next(null, live, 0)
        assertEquals("m2", T3Live.finished(kept, chat("m2")))
        assertNull(T3Live.finished(kept, chat("m1")))
        assertNull(T3Live.next(null, live, 5, setOf("m2")))
        val other = T3Live.next(null, live.copy(id = "m3"), 5, setOf("m2"))
        assertEquals("m3", other!!.live.id)
    }

    @Test
    fun leavingMidAnswerLeavesTheFinishedMessageUnread() {
        val rows = listOf(T3Assistant.messageIn(T3Assistant.messageRow("m1")) to 0, T3Assistant.messageIn(T3Live.ROW) to 200)
        val reached = T3Assistant.reached(rows, 1_000)
        assertEquals("m1", reached)
        val read = T3Assistant.readWith(chat("m1"), reached!!).toSet()
        val finished = T3Assistant.parse(T3Assistant.withRead(
            """{"enabled":true,"chat":[{"id":"m1","at":"2026-12-24T10:00:00Z","from":"assistant","text":"Hi","read":false},{"id":"m2","at":"2026-12-24T10:01:00Z","from":"assistant","text":"Whole answer","read":false}]}""", read))!!
        assertEquals(listOf("m2"), T3Assistant.unreadIds(finished.chat).toList())
    }
}
