package app.olauncher.t3

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3OldMailTest {

    private val body = """
    {"machines":["Jomes","Mac"],"icons":[],
     "unavailable":[{"name":"Mac","reason":"outdated"},{"name":"Jomes","reason":"offline"},"Old"],
     "items":[
       {"key":"env-pc/t-1/turn:u-1","kind":"done","environmentId":"env-pc","machine":"Jomes","threadId":"t-1","turnId":"u-1",
        "projectId":"p","projectTitle":"Massage","threadTitle":"Booking notice","at":"2026-12-18T10:00:00Z","message":"Full reply"},
       {"key":"env-mac/t-2/turn:u-2","kind":"stopped","environmentId":"env-mac","machine":"Mac","threadId":"t-2","turnId":"u-2",
        "projectId":"p","projectTitle":"JLauncher","threadTitle":"Stats","at":"2026-12-19T10:00:00Z","message":"","reason":"Usage limit"},
       {"key":"env-pc/t-3/r-3","kind":"quiz","environmentId":"env-pc","threadId":"t-3","requestId":"r-3",
        "projectId":"p","projectTitle":"T3","threadTitle":"Quiz","at":"2026-12-20T10:00:00Z"}]}
    """.trimIndent()

    @Test
    fun keepsOnlyFinishedAndStoppedNewestFirst() {
        val list = T3OldMail.parse(body)!!
        assertEquals(listOf("t-2", "t-1"), list.items.map { it.threadId })
        assertEquals(2, T3OldMail.count(body))
    }

    @Test
    fun readsUnavailableMachinesWithTheirReason() {
        val list = T3OldMail.parse(body)!!
        assertEquals(listOf("Mac", "Jomes", "Old"), list.unavailable.map { it.name })
        assertTrue(list.unavailable[0].outdated)
        assertFalse(list.unavailable[1].outdated)
        assertFalse(list.unavailable[2].outdated)
    }

    @Test
    fun hidesThreadsJustRepliedTo() {
        assertEquals(listOf("t-1"), T3OldMail.parse(body, hidden = setOf("t-2"))!!.items.map { it.threadId })
    }

    @Test
    fun withoutDropsOneReplyOrAWholeThread() {
        val one = T3OldMail.without(body, "t-1", "u-1")
        assertEquals(listOf("t-2"), T3OldMail.parse(one)!!.items.map { it.threadId })
        val other = T3OldMail.without(body, "t-1", "u-9")
        assertEquals(2, T3OldMail.count(other))
        val thread = T3OldMail.without(body, "t-2", null)
        assertEquals(listOf("t-1"), T3OldMail.parse(thread)!!.items.map { it.threadId })
        assertEquals(3, JSONObject(thread!!).getJSONArray("unavailable").length())
    }

    @Test
    fun copyFallsBackToTheStoppedReason() {
        val items = T3OldMail.parse(body)!!.items
        assertEquals("Usage limit", T3OldMail.copyText(items.first { it.threadId == "t-2" }))
        assertEquals("Full reply", T3OldMail.copyText(items.first { it.threadId == "t-1" }))
    }

    @Test
    fun badBodiesGiveNothing() {
        assertNull(T3OldMail.parse(null))
        assertNull(T3OldMail.parse("<html>"))
        assertEquals(0, T3OldMail.count("""{"items":[]}"""))
    }
}
