package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class T3VoiceSendTest {

    private fun file(id: String) = T3Added(id, T3Added.Kind.FILE, "$id.txt", "/x/$id.txt", "text/plain", 10)

    @Test fun wordsGoAfterTheTypedText() {
        assertEquals("Fix the bar please", T3VoiceSend.join("Fix the bar  ", " please "))
        assertEquals("please", T3VoiceSend.join("", "please"))
        assertEquals("typed", T3VoiceSend.join("typed", ""))
    }

    @Test fun aFailedSendComesBackBeforeAnythingTypedSince() {
        val before = T3Draft(text = "first", added = listOf(file("a")))
        val since = T3Draft(text = "second", added = listOf(file("b")))
        val back = T3VoiceSend.restored(before, since)
        assertEquals("first\n\nsecond", back.text)
        assertEquals(listOf("a", "b"), back.added.map { it.id })
        assertEquals(before, T3VoiceSend.restored(before, T3Draft()))
    }

    @Test fun eachPageHasItsOwnNotification() {
        assertEquals(7, T3VoiceSend.notificationId(7, ""))
        assertNotEquals(7, T3VoiceSend.notificationId(7, "reply:t-1"))
        assertNotEquals(T3VoiceSend.notificationId(7, "reply:t-1"), T3VoiceSend.notificationId(7, "proj-1"))
    }
}
