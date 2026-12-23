package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class T3ChatRequestsTest {

    private val secret = """{"kind":"secret","key":"env-pc/t1/r1","threadId":"t1","requestId":"r1","label":"Password for AGL","reason":"To check what you owe","threadTitle":"Bill","projectTitle":"Personal Assistant"}"""
    private val yesNo = """{"kind":"quiz","key":"env-pc/t2/r2","threadId":"t2","requestId":"r2","quiz":{"yesNo":true,"detail":"To check what you owe","questions":[{"id":"q","question":"Sign in to AGL?","options":[{"id":"yes","label":"Yes"},{"id":"no","label":"No"}]}]}}"""
    private val approval = """{"kind":"approval","key":"env-pc/t3/r3","threadId":"t3","requestId":"r3","summary":"rm -rf build","canAlwaysAllow":true}"""
    private val waiting = """{"kind":"waiting","key":"env-pc/t4/u4","threadId":"t4","turnId":"u4","threadTitle":"Router","reason":"Restart the router"}"""
    private val quiz = """{"kind":"quiz","key":"env-pc/t5/r5","threadId":"t5","requestId":"r5","projectTitle":"Massage","threadTitle":"Vouchers","quiz":{"title":"Voucher design","questions":[{"id":"a","question":"Which colour?","options":[{"id":"1","label":"Red"}]}]}}"""

    private fun chat(vararg requests: String) = """{"enabled":true,"chat":[],"unread":2,"requests":[${requests.joinToString(",")}]}"""

    private fun item(json: String) = T3Assistant.parse(chat(json))!!.requests.single()

    @Before fun clean() = T3CardMemory.clear()

    @Test fun olderServerHasNoCards() {
        val parsed = T3Assistant.parse("""{"enabled":true,"chat":[]}""")!!
        assertTrue(parsed.requests.isEmpty())
        assertNull(parsed.requestsJson)
    }

    @Test fun requestsSurviveTheKeptCopy() {
        val parsed = T3Assistant.parse(chat(secret, approval))!!
        val again = T3Assistant.parse(T3Assistant.json(parsed))!!
        assertEquals(listOf("env-pc/t1/r1", "env-pc/t3/r3"), again.requests.map { it.key })
    }

    @Test fun cardsByKind() {
        val s = T3ChatRequests.card(item(secret))
        assertEquals("Password for AGL", s.title)
        assertEquals("To check what you owe", s.line)
        assertEquals(listOf(listOf(T3CardAct.DECLINE, T3CardAct.SEND)), s.rows)
        assertEquals(1, s.fields.size)
        val y = T3ChatRequests.card(item(yesNo))
        assertEquals("Sign in to AGL?", y.title)
        assertEquals(listOf(listOf(T3CardAct.NO, T3CardAct.YES)), y.rows)
        val a = T3ChatRequests.card(item(approval))
        assertNull(a.title)
        assertTrue(a.command)
        assertEquals("rm -rf build", a.line)
        assertEquals(listOf(listOf(T3CardAct.DENY, T3CardAct.ALLOW), listOf(T3CardAct.ALWAYS)), a.rows)
        val w = T3ChatRequests.card(item(waiting))
        assertEquals("Router", w.title)
        assertEquals("Restart the router", w.line)
        assertEquals(listOf(listOf(T3CardAct.DONE, T3CardAct.OPEN)), w.rows)
        val q = T3ChatRequests.card(item(quiz))
        assertEquals("Voucher design", q.title)
        assertEquals("Which colour?", q.line)
        assertEquals(listOf("Red"), q.options.map { it.label })
        assertEquals(listOf(listOf(T3CardAct.OPEN)), q.rows)
        val two = T3ChatRequests.card(item(quiz.replace("\"questions\":[", "\"questions\":[{\"id\":\"b\",\"question\":\"Which size?\",\"options\":[{\"id\":\"1\",\"label\":\"A4\"}]},")))
        assertEquals(listOf(listOf(T3CardAct.ANSWER)), two.rows)
        assertTrue(two.options.isEmpty())
    }

    @Test fun quizInTheChatCountsAsTheAssistants() {
        val mine = item(quiz)
        val chat = listOf(mine)
        assertTrue(T3ChatRequests.assistants(mine, chat))
        assertFalse(T3ChatRequests.assistants(mine, emptyList()))
        assertFalse(T3ChatRequests.assistants(item(waiting), listOf(item(waiting))))
        val off = T3Lock.State(null, false, T3Lock.Settings(paReplies = false), 0L)
        val on = T3Lock.State(null, false, T3Lock.Settings(paReplies = true), 0L)
        assertFalse(T3Lock.locks(off, T3Lock.Surface.QUIZ, T3ChatRequests.assistants(mine, chat)))
        assertTrue(T3Lock.locks(off, T3Lock.Surface.QUIZ, T3ChatRequests.assistants(mine, emptyList())))
        assertTrue(T3Lock.locks(on, T3Lock.Surface.QUIZ, T3ChatRequests.assistants(mine, chat)))
    }

    @Test fun whatAnAlertSaysOnTheBlockPage() {
        assertEquals("Restart the router", T3ChatRequests.said(item(waiting)))
        assertEquals("Which colour?", T3ChatRequests.said(item(quiz)))
        assertNull(T3ChatRequests.said(item(secret)))
        assertNull(T3ChatRequests.said(item(approval)))
        assertEquals(240, T3ChatRequests.said(item(waiting.replace("Restart the router", "x".repeat(500))))!!.length)
    }

    @Test fun waitingCardDropsOpenWhenItsPageIsLocked() {
        assertEquals(listOf(listOf(T3CardAct.DONE)), T3ChatRequests.card(item(waiting), canOpen = false).rows)
    }

    @Test fun signInLinkIsItsOwnButton() {
        val s = T3ChatRequests.card(item(secret.dropLast(1) + ""","url":"https://example.com/login"}"""))
        assertEquals(listOf(T3CardAct.LINK), s.rows.first())
    }

    @Test fun whatRemovesACard() {
        assertTrue(T3ChatRequests.removes(404, null))
        assertTrue(T3ChatRequests.removes(409, "already_answered"))
        assertTrue(T3ChatRequests.removes(409, "not_found"))
        assertTrue(T3ChatRequests.removes(409, null))
        assertTrue(T3ChatRequests.removes(409, "agent_stopped"))
        assertFalse(T3ChatRequests.removes(409, "outdated"))
        assertFalse(T3ChatRequests.removes(403, "link_not_private"))
        assertFalse(T3ChatRequests.removes(400, "insecure_link"))
        assertFalse(T3ChatRequests.removes(503, null))
        assertFalse(T3ChatRequests.removes(0, null))
    }

    @Test fun emptyOptionalFieldsAreLeftOut() {
        val s = item(secret.dropLast(1) + ""","fields":[{"name":"user","secret":false},{"name":"code","optional":true}]}""")
        val body = T3Requests.secretBody(s, listOf("me", ""), null) as T3Requests.SecretBody.Ready
        val values = org.json.JSONObject(body.json).getJSONObject("values")
        assertEquals("me", values.getString("user"))
        assertFalse(values.has("code"))
        assertTrue(T3Requests.secretBody(s, listOf("", "1"), null) is T3Requests.SecretBody.Missing)
    }

    @Test fun onlyPasswordsYesNoAndApprovalsShowWhileLocked() {
        val all = T3Assistant.parse(chat(quiz, secret, waiting, yesNo, approval))!!.requests
        assertEquals(listOf("env-pc/t1/r1", "env-pc/t2/r2", "env-pc/t3/r3"), T3ChatRequests.locked(all).map { it.key })
    }

    @Test fun droppingOneLeavesTheRest() {
        val json = chat(secret, approval)
        val next = T3ChatRequests.without(json, "env-pc/t1/r1")
        assertNotNull(next)
        assertEquals(listOf("env-pc/t3/r3"), T3Assistant.parse(next)!!.requests.map { it.key })
        assertNull(T3ChatRequests.without(json, "nothing"))
    }

    @Test fun matchesByKeyOrThreadAndRequest() {
        val s = item(secret)
        assertTrue(T3ChatRequests.matches(s, "env-pc/t1/r1", null, null))
        assertTrue(T3ChatRequests.matches(s, null, "t1", "r1"))
        assertFalse(T3ChatRequests.matches(s, null, "t1", null))
        assertFalse(T3ChatRequests.matches(s, "other", "t9", "r1"))
    }

    @Test fun typedTextStaysUntilTheCardGoes() {
        T3CardMemory.type("a", 0, "dummy")
        assertTrue(T3CardMemory.start("a"))
        assertFalse(T3CardMemory.start("a"))
        T3CardMemory.failed("a", "Mac is offline.")
        assertEquals("dummy", T3CardMemory.typed("a", 0))
        assertEquals("Mac is offline.", T3CardMemory.error("a"))
        T3CardMemory.keep(setOf("a"))
        assertEquals("dummy", T3CardMemory.typed("a", 0))
        T3CardMemory.keep(emptySet())
        assertEquals("", T3CardMemory.typed("a", 0))
        T3CardMemory.type("b", 0, "dummy")
        T3CardMemory.finished("b")
        assertEquals("", T3CardMemory.typed("b", 0))
        assertTrue("b" in T3CardMemory.gone())
    }

    @Test fun rowAndBadgeCountTheCards() {
        val inbox = T3Assistant.parseInbox("""{"items":[],"assistant":{"name":"Pip","unread":1,"requests":2}}""")!!
        assertEquals(2, inbox.requests)
        assertEquals(3, T3Assistant.unreadNow(null, inbox, false))
        val kept = T3Assistant.parse(chat(secret))!!
        assertEquals(3, T3Assistant.unreadNow(kept, inbox, true))
        assertEquals(3, T3Assistant.unreadNow(kept, inbox, false))
    }

    private fun push(vararg extra: Pair<String, String>) = T3PushMessage.parse(mapOf(*extra))

    @Test fun assistantPushes() {
        val card = push("kind" to "secret", "assistant" to "true", "threadId" to "t1", "requestId" to "r1", "key" to "env-pc/t1/r1", "title" to "Bandit")!!
        assertTrue(card.card)
        assertFalse(card.assistant)
        val gone = push("kind" to "resolved", "assistant" to "true", "key" to "env-pc/t4/u4")!!
        assertTrue(gone.card)
        val message = push("kind" to "assistant", "assistant" to "true", "key" to "assistant")!!
        assertTrue(message.assistant)
        assertFalse(message.card)
        val own = push("kind" to "secret", "threadId" to "t1", "requestId" to "r1", "key" to "env-pc/t1/r1")!!
        assertFalse(own.card)
        assertNull(push("kind" to "resolved", "key" to "env-pc/t4/u4"))
    }
}
