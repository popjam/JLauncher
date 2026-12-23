package app.olauncher.t3

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3RequestsTest {

    private val inbox = """
    {"items":[
      {"id":"s1","kind":"secret","threadId":"t1","projectTitle":"Personal Assistant","threadTitle":"Bank sign-in","at":"2026-12-21T10:05:00Z",
       "requestId":"ti-1","label":"Bank password","reason":"I need your **password**.","url":"https://bank.example/login","message":"Opened the page.","key":"k-s1"},
      {"id":"s2","kind":"secret","threadId":"t2","projectTitle":"T3 Mod","threadTitle":"Mac login","at":"2026-12-21T10:00:00Z","requestId":"ti-2",
       "label":"Sign in","fields":[{"name":"email","label":"Email","secret":false},{"name":"password","placeholder":"Password"}],"key":"k-s2"},
      {"id":"y1","kind":"quiz","threadId":"t1","projectTitle":"Personal Assistant","threadTitle":"Bank sign-in","at":"2026-12-21T09:00:00Z","requestId":"r-y",
       "quiz":{"yesNo":true,"detail":"40 **old** newsletters","questions":[{"id":"q","question":"Delete them?","options":[{"id":"no","label":"No"},{"id":"yes","label":"Yes"}]}]},
       "key":"k-y1"},
      {"id":"a1","kind":"approval","threadId":"t3","projectTitle":"Massage","threadTitle":"Vouchers","at":"2026-12-21T08:00:00Z","requestId":"r-a",
       "approvalKind":"command","summary":"npm install","detail":"npm install","canAlwaysAllow":true,"message":"Installing packages.","key":"k-a1"},
      {"id":"s3","kind":"secret","threadId":"t9","at":"x"},
      {"id":"d1","kind":"done","threadId":"t1","turnId":"u1","message":"done","at":"2026-12-21T07:00:00Z"}
    ]}"""

    private val items = T3Models.inbox(inbox)
    private fun byId(id: String) = items.first { it.id == id }

    @Test fun parsesSecretsAndYesNo() {
        assertEquals(listOf("s1", "s2", "y1", "a1", "d1"), items.map { it.id })
        val s1 = byId("s1")
        assertEquals(T3Kind.SECRET, s1.kind)
        assertEquals("Bank password", s1.label)
        assertEquals("https://bank.example/login", s1.url)
        val s2 = byId("s2")
        assertEquals(listOf("email", "password"), s2.fields.map { it.name })
        assertFalse(s2.fields[0].secret)
        assertTrue(s2.fields[1].secret)
        val y = byId("y1")
        assertEquals(T3Kind.YESNO, y.kind)
        assertTrue(y.quiz!!.yesNo)
        assertEquals("Delete them?", T3Requests.question(y))
    }

    @Test fun oldestPendingPerThreadFirst() {
        assertEquals("y1", T3Requests.pendingFor(items, "t1")?.id)
        assertEquals(listOf("y1", "s1"), T3Requests.pending(items, "t1").map { it.id })
        assertNull(T3Requests.pendingFor(items, "nope"))
        assertEquals("a1", T3Requests.pendingFor(items, "t3")?.id)
    }

    @Test fun bodyIsTheRequestsOwnTextElseTheMessage() {
        assertEquals("I need your **password**.", T3Requests.body(byId("s1")))
        assertEquals("40 **old** newsletters", T3Requests.body(byId("y1")))
        assertEquals("Installing packages.", T3Requests.body(byId("a1")))
        assertNull(T3Requests.body(byId("s2")))
    }

    @Test fun placeholdersPreferTheLabel() {
        val s1 = byId("s1")
        assertEquals("Bank password", T3Requests.placeholder(s1, T3Requests.fields(s1)[0]))
        val s2 = byId("s2")
        assertEquals(listOf("Email", "Password"), T3Requests.fields(s2).map { T3Requests.placeholder(s2, it) })
    }

    @Test fun singleSecretBody() {
        val body = T3Requests.secretBody(byId("s1"), listOf("hunter2"), "  first try  ") as T3Requests.SecretBody.Ready
        val o = JSONObject(body.json)
        assertEquals("save", o.getString("answer"))
        assertEquals("hunter2", o.getString("secret"))
        assertEquals("first try", o.getString("note"))
        assertFalse(o.has("values"))
    }

    @Test fun fieldsGoAsValuesAndBlankNoteIsLeftOut() {
        val body = T3Requests.secretBody(byId("s2"), listOf("me@x.com", "pw"), "   ") as T3Requests.SecretBody.Ready
        val o = JSONObject(body.json)
        assertEquals("me@x.com", o.getJSONObject("values").getString("email"))
        assertEquals("pw", o.getJSONObject("values").getString("password"))
        assertFalse(o.has("secret"))
        assertFalse(o.has("note"))
    }

    @Test fun blankFieldsAreRefused() {
        assertEquals(T3Requests.SecretBody.Missing("Bank password"), T3Requests.secretBody(byId("s1"), listOf(" "), null))
        assertEquals(T3Requests.SecretBody.Missing(null), T3Requests.secretBody(byId("s2"), listOf("", "pw"), null))
        assertEquals(T3Requests.SecretBody.Missing(null), T3Requests.secretBody(byId("s2"), listOf("me", ""), null))
    }

    @Test fun noteIsCapped() {
        assertEquals(T3Requests.NOTE_MAX, T3Requests.note("x".repeat(5000))!!.length)
        assertNull(T3Requests.note("  "))
    }

    @Test fun declineBody() {
        assertEquals("decline", JSONObject(T3Requests.declineBody()).getString("answer"))
    }

    @Test fun yesNoAnswers() {
        val y = byId("y1")
        val yes = T3Models.answerJson(T3Requests.yesNoAnswers(y, T3Requests.YES, "go ahead")[0])
        assertEquals("q", yes.getString("questionId"))
        assertEquals("answered", yes.getString("status"))
        assertEquals("yes", yes.getJSONArray("picks").getJSONObject(0).getString("optionId"))
        assertEquals("go ahead", yes.getString("customAnswer"))
        val no = T3Models.answerJson(T3Requests.yesNoAnswers(y, T3Requests.NO, null)[0])
        assertEquals("no", no.getJSONArray("picks").getJSONObject(0).getString("optionId"))
        assertFalse(no.has("customAnswer"))
        val other = T3Models.answerJson(T3Requests.yesNoAnswers(y, null, "only the old ones")[0])
        assertEquals(0, other.getJSONArray("picks").length())
        assertEquals("only the old ones", other.getString("customAnswer"))
    }

    @Test fun approvalBody() {
        val deny = T3Requests.approvalBody("deny", " not now ")
        assertEquals("deny", deny.getString("decision"))
        assertEquals("not now", deny.getString("note"))
        val allow = T3Requests.approvalBody("allow", "")
        assertEquals("allow", allow.getString("decision"))
        assertFalse(allow.has("note"))
    }

    @Test fun outcomeByStatus() {
        assertEquals(T3Requests.Outcome.SENT, T3Requests.outcome(200, null))
        assertEquals(T3Requests.Outcome.ALREADY, T3Requests.outcome(409, "This secret request was already answered."))
        assertEquals(T3Requests.Outcome.ALREADY, T3Requests.outcome(409, "answered"))
        assertEquals(T3Requests.Outcome.STOPPED, T3Requests.outcome(409, "The agent that asked has stopped, so this secret can't be used."))
        assertEquals(T3Requests.Outcome.STOPPED, T3Requests.outcome(410, "agent_stopped"))
        assertEquals(T3Requests.Outcome.GONE, T3Requests.outcome(409, "This secret request no longer exists."))
        assertEquals(T3Requests.Outcome.OFFLINE, T3Requests.outcome(503, "Mac offline"))
        assertEquals(T3Requests.Outcome.OFFLINE, T3Requests.outcome(0, "timeout"))
        assertEquals(T3Requests.Outcome.FAILED, T3Requests.outcome(400, "This request asks for different values."))
        assertEquals(T3Requests.Outcome.FAILED, T3Requests.outcome(404, "Not found"))
    }

    @Test fun outcomeByReason() {
        assertEquals(T3Requests.Outcome.ALREADY, T3Requests.outcome(409, "Done.", "already_answered"))
        assertEquals(T3Requests.Outcome.GONE, T3Requests.outcome(409, "Gone.", "not_found"))
        assertEquals(T3Requests.Outcome.STOPPED, T3Requests.outcome(409, "It ended.", "agent_stopped"))
        assertEquals(T3Requests.Outcome.OUTDATED, T3Requests.outcome(409, "Mac needs a T3 update.", "outdated"))
        assertEquals(T3Requests.Outcome.INSECURE, T3Requests.outcome(403, "Not Tailscale.", "insecure_link"))
        assertEquals(T3Requests.Outcome.FAILED, T3Requests.outcome(400, "Mismatch.", "fields_mismatch"))
        assertEquals(T3Requests.Outcome.OFFLINE, T3Requests.outcome(503, "Mac offline", "agent_stopped"))
        assertTrue(listOf(T3Requests.Outcome.OFFLINE, T3Requests.Outcome.FAILED, T3Requests.Outcome.OUTDATED, T3Requests.Outcome.INSECURE).all { it.keeps })
        assertFalse(T3Requests.Outcome.SENT.keeps || T3Requests.Outcome.ALREADY.keeps || T3Requests.Outcome.GONE.keeps)
    }

    @Test fun reasonReadAndInsecureLinkKeepsSignIn() {
        assertEquals("insecure_link", T3Models.reasonOf("""{"error":"x","reason":"insecure_link"}"""))
        assertNull(T3Models.reasonOf("""{"error":"x"}"""))
        assertNull(T3Models.reasonOf("not json"))
        assertFalse(T3Failure(403, "x", "insecure_link").unauthorized)
        assertFalse(T3Failure(403, "x").unauthorized)
        assertTrue(T3Failure(403, "x").refused)
        assertTrue(T3Failure(401, "x").unauthorized)
        assertFalse(T3Failure(401, "x").refused)
    }

    @Test fun passwordsOnlyOverTailscaleHttpsOrLoopback() {
        listOf("https://pc.example.com", "http://100.64.0.1:3773", "http://100.101.5.9:3773/", "100.127.255.255:3773",
            "http://jomes.tail1234.ts.net:3773", "http://127.0.0.1:8787", "http://localhost:3773", "http://[::1]:3773",
            "http://[fd7a:115c:a1e0::1]:3773").forEach { assertTrue(it, T3Requests.safeForSecrets(it, debug = false)) }
        listOf("http://192.168.1.20:3773", "http://10.0.0.5:3773", "http://100.128.0.1:3773", "http://100.63.255.1:3773",
            "http://evil.ts.net.example.com:3773", "http://10.0.2.2:8787", "ftp://100.64.0.1", "", null)
            .forEach { assertFalse(it.toString(), T3Requests.safeForSecrets(it, debug = false)) }
        assertTrue(T3Requests.safeForSecrets("http://10.0.2.2:8787", debug = true))
    }

    @Test fun hintsAreTheKindWithoutTheMachine() {
        val words = T3HintWords(kind = { it.wire }, offline = { "$it offline" }, offlineAlone = "Offline", snoozed = "Snoozed")
        val machines = listOf("Jomes", "Mac")
        val s = byId("s1").copy(machine = "Mac")
        assertEquals("secret", T3Inbox.hint(s, machines, words))
        assertEquals("yesno", T3Inbox.hint(byId("y1").copy(machine = "Mac"), machines, words))
        assertEquals("approval", T3Inbox.hint(byId("a1").copy(machine = "Mac"), machines, words))
        assertEquals("done · Mac", T3Inbox.hint(byId("d1").copy(machine = "Mac"), machines, words))
        assertEquals("Mac offline", T3Inbox.hint(s.copy(offline = true), machines, words))
    }

    @Test fun duringLockOnlyRequestsShow() {
        val plain = items.map { it.copy(iconId = "x", projectTitle = "Massage") }
        assertEquals(listOf("s1", "s2", "y1", "a1"), T3Inbox.duringLock(plain, true).map { it.id })
        assertEquals(listOf("s1", "s2", "y1", "a1"), T3Inbox.duringLock(plain, false).map { it.id })
        val pa = items.map { it.copy(iconId = "personal-assistant") }
        assertTrue(T3Inbox.duringLock(pa, true).isEmpty())
        assertEquals(pa.filter { T3Requests.isRequest(it) || it.kind == T3Kind.QUIZ || it.kind == T3Kind.WAITING }, T3Inbox.duringLock(pa, false))
    }

    @Test fun passwordsCountOnTheirOwnAndYesNoWithQuizzes() {
        val now = T3Inbox.millis("2026-12-21T12:00:00Z")!!
        assertEquals(T3Kind.SECRET to 2, T3Hints.top(items, now))
        val noSecrets = items.filter { it.kind != T3Kind.SECRET }
        assertEquals(T3Kind.YESNO to 1, T3Hints.top(noSecrets, now))
        assertEquals(T3Kind.APPROVAL to 1, T3Hints.top(noSecrets.filter { it.kind != T3Kind.YESNO }, now))
        assertNull(T3Hints.top(items.filter { it.kind == T3Kind.DONE }, now, requestsOnly = true))
    }

    @Test fun keptItemRoundTripsWithoutValues() {
        for (id in listOf("s1", "s2", "y1", "a1")) {
            val item = byId(id)
            val back = T3Models.item(T3ItemJson.of(item))!!
            assertEquals(id, item.kind, back.kind)
            assertEquals(id, item.requestId, back.requestId)
            assertEquals(id, T3Requests.body(item), T3Requests.body(back))
            assertEquals(id, item.fields, back.fields)
            assertEquals(id, item.label, back.label)
            assertEquals(id, item.url, back.url)
            assertEquals(id, item.canAlwaysAllow, back.canAlwaysAllow)
            assertEquals(id, T3Requests.question(item), T3Requests.question(back))
        }
    }

    @Test fun yesNoPushParsesAsYesNo() {
        val m = T3PushMessage.parse(mapOf("kind" to "quiz", "threadId" to "t1", "yesNo" to "true", "title" to "PA", "body" to "Delete?"))!!
        assertEquals(T3Kind.YESNO, m.itemKind)
        assertEquals(T3Kind.SECRET, T3PushMessage.parse(mapOf("kind" to "secret", "threadId" to "t1"))!!.itemKind)
        assertEquals(T3Kind.QUIZ, T3PushMessage.parse(mapOf("kind" to "quiz", "threadId" to "t1"))!!.itemKind)
    }

    @Test fun requestKinds() {
        assertTrue(T3Requests.isRequest(byId("s1")))
        assertTrue(T3Requests.isRequest(byId("y1")))
        assertTrue(T3Requests.isRequest(byId("a1")))
        assertFalse(T3Requests.isRequest(byId("d1")))
    }
}
