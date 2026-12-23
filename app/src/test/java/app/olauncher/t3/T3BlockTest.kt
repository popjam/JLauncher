package app.olauncher.t3

import app.olauncher.helper.AppLocks
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class T3BlockTest {

    private val hour = 3_600_000L
    private val t0 = 1_800_000_000_000L
    private fun now(wall: Long = t0, elapsed: Long = 50_000L, boot: Int = 3) = AppLocks.Now(wall, elapsed, boot)
    private fun block(until: Long = t0 + 2 * hour, startedAt: Long = t0) = T3Block.join(null, startedAt, until, now())!!
    private fun until(kept: T3Block.Kept?, now: AppLocks.Now) = T3Block.state(kept, now)?.until

    @Test fun startsAndEnds() {
        val kept = block()
        assertEquals(T3Block.State(t0, t0 + 2 * hour), T3Block.state(kept, now()))
        assertNull(T3Block.state(kept, now(t0 + 2 * hour, 50_000L + 2 * hour)))
    }

    @Test fun ignoresWhatIsOverOrMakesNoSense() {
        assertNull(T3Block.join(null, t0 - 2 * hour, t0 - hour, now()))
        assertNull(T3Block.join(null, t0, t0, now()))
        assertNull(T3Block.join(null, 0L, t0 + hour, now()))
    }

    @Test fun aRepeatChangesNothing() {
        val kept = block()
        assertSame(kept, T3Block.join(kept, t0, t0 + 2 * hour, now(t0 + hour, 50_000L + hour)))
    }

    @Test fun joinsEarliestStartAndLatestEnd() {
        val later = T3Block.join(block(), t0 + hour, t0 + 3 * hour, now(t0 + hour, 50_000L + hour))!!
        assertEquals(t0, later.startedAt)
        assertEquals(t0 + 3 * hour, until(later, now(t0 + hour, 50_000L + hour)))
        val earlier = T3Block.join(later, t0 - hour, t0 + hour, now(t0 + hour, 50_000L + hour))!!
        assertEquals(t0 - hour, earlier.startedAt)
        assertEquals(t0 + 3 * hour, until(earlier, now(t0 + hour, 50_000L + hour)))
    }

    @Test fun movingTheClockDoesNotEndIt() {
        val kept = block()
        val ahead = now(t0 + 5 * hour, 50_000L + hour)
        assertEquals(t0 + 6 * hour, until(kept, ahead))
        val again = T3Block.join(kept, t0, t0 + 2 * hour, ahead)
        assertEquals(t0 + 6 * hour, until(again, ahead))
    }

    @Test fun holdsAfterARestart() {
        val kept = T3Block.decode(T3Block.encode(block()))!!
        val rebooted = now(t0 + hour, 1_000L, 4)
        assertEquals(t0 + 2 * hour, until(kept, rebooted))
        assertNull(until(kept, now(t0 + 3 * hour, 1_000L, 4)))
    }

    @Test fun anEndedBlockStaysEndedButANewOneStarts() {
        val kept = block()
        val after = now(t0 + 3 * hour, 50_000L + 3 * hour)
        assertSame(kept, T3Block.join(kept, t0, t0 + 2 * hour, now(t0 + hour, 50_000L + 3 * hour)))
        val next = T3Block.join(kept, t0 + 3 * hour, t0 + 4 * hour, after)!!
        assertEquals(t0 + 3 * hour, next.startedAt)
        assertEquals(t0 + 4 * hour, until(next, after))
    }

    @Test fun showsOnlyTheAssistantsMessagesSinceItBegan() {
        fun m(id: String, at: Long, fromUser: Boolean) = AssistantMessage(id, at, fromUser, id)
        val chat = listOf(m("old", t0 - 1, false), m("mine", t0 + 1, true), m("first", t0, false), m("new", t0 + 5, false))
        assertEquals(listOf("first", "new"), T3Block.visible(chat, t0).map { it.id })
    }

    @Test fun theLaterEndIsShown() {
        assertEquals(t0 + 2, T3Block.later(t0 + 2, t0 + 1))
        assertEquals(t0 + 2, T3Block.later(t0 + 1, t0 + 2))
        assertEquals(t0 + 1, T3Block.later(null, t0 + 1))
        assertNull(T3Block.later(t0, null))
    }

    @Test fun theQuickSheetLeavesTheAssistantOut() {
        assertEquals(T3Lock.Sheet.NO_ASSISTANT, T3Block.sheet(T3Lock.Sheet.OPEN, true))
        assertEquals(T3Lock.Sheet.LOCKED, T3Block.sheet(T3Lock.Sheet.ASSISTANT_ONLY, true))
        assertEquals(T3Lock.Sheet.LOCKED, T3Block.sheet(T3Lock.Sheet.LOCKED, true))
        assertEquals(T3Lock.Sheet.OPEN, T3Block.sheet(T3Lock.Sheet.OPEN, false))
    }

    @Test fun readsTheServersShapes() {
        assertEquals(t0 to t0 + hour, T3Block.parse(JSONObject().put("startedAt", t0).put("until", t0 + hour)))
        assertNull(T3Block.parse(JSONObject()))
        assertNull(T3Block.parse(null))
        val row = T3Assistant.parseInbox("""{"assistant":{"unread":1,"blocked":{"startedAt":$t0,"until":${t0 + hour}}}}""")!!
        assertEquals(true, row.blocked)
    }
}
