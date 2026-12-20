package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3PushIdsTest {
    private fun push(vararg pairs: Pair<String, String>) = T3PushMessage.parse(mapOf(*pairs))!!

    @Test fun readsThePushId() {
        assertEquals("p-1", push("kind" to "quiz", "threadId" to "t", "pushId" to "p-1").pushId)
        assertNull(push("kind" to "quiz", "threadId" to "t").pushId)
    }

    @Test fun aRepeatedPushIsNotShownAgain() {
        val once = T3PushIds.remember(emptyList(), "a")
        assertEquals(listOf("a"), once)
        assertNull(T3PushIds.remember(once!!, "a"))
    }

    @Test fun keepsOnlyTheNewestIds() {
        var seen = emptyList<String>()
        repeat(T3PushIds.KEEP + 5) { seen = T3PushIds.remember(seen, "id$it")!! }
        assertEquals(T3PushIds.KEEP, seen.size)
        assertEquals("id5", seen.first())
        assertEquals("id${T3PushIds.KEEP + 4}", seen.last())
    }

    @Test fun aFinishedRunAlreadyOpenedHereDoesNotAlert() {
        val read = setOf("t/turn-1")
        assertTrue(T3PushIds.alreadyRead(push("kind" to "done", "threadId" to "t", "turnId" to "turn-1"), read))
        assertTrue(T3PushIds.alreadyRead(push("kind" to "stopped", "threadId" to "t", "turnId" to "turn-1"), read))
        assertFalse(T3PushIds.alreadyRead(push("kind" to "done", "threadId" to "t", "turnId" to "turn-2"), read))
        assertFalse(T3PushIds.alreadyRead(push("kind" to "quiz", "threadId" to "t", "turnId" to "turn-1"), read))
    }
}
