package app.olauncher.t3

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3ModelsTest {

    private val inbox = """
    {"items":[
      {"id":"a","kind":"quiz","threadId":"t1","projectId":"p","projectTitle":"Massage","threadTitle":"Vouchers","at":"2026-12-17T03:00:00Z","requestId":"r1",
       "quiz":{"title":"Vouchers","pendingShuffles":["q2"],"shuffleAvailable":true,"showRecommended":false,"notes":true,"youDecide":false,
         "mockups":{"m1":{"kind":"html","mime":"text/html","bytes":120,"width":320,"height":290,"alt":"Tiles"},"m2":{"kind":"image","mime":"image/png","bytes":900}},
         "questions":[
           {"id":"q1","header":"Layout","question":"How?","multiSelect":true,"allowCustomAnswer":true,"preselectedOptionIds":["o2"],"displayOrder":["o2","o1","gone"],
            "options":[{"id":"o1","label":"One","mockupId":"m1","recommended":true},{"id":"o2","label":"Two","description":"d"},{"id":"o3","label":"Three"}]},
           {"id":"q2","header":"Pay","question":"Pay?","options":[{"id":"x","label":"X"}]}]}},
      {"id":"b","kind":"approval","threadId":"t2","projectId":"p","projectTitle":"Massage","threadTitle":"Vouchers","at":"2026-12-17T02:00:00Z","requestId":"r2",
       "approvalKind":"command","summary":"npx supabase db push","canAlwaysAllow":true},
      {"id":"c","kind":"stopped","threadId":"t3","projectId":"p","projectTitle":"Tama","threadTitle":"Places","at":"x","turnId":"u3","message":"msg","needsYou":"- a","reason":"why"},
      {"id":"d","kind":"done","threadId":"t4","projectTitle":"JLauncher","threadTitle":"Notice","turnId":"u4","message":"ok"},
      {"id":"e","kind":"weird","threadId":"t5"},
      {"id":"f","kind":"quiz","threadId":"t6"}
    ]}"""

    @Test fun inboxReadsEveryKindAndSkipsWhatItCannotRead() {
        val items = T3Models.inbox(inbox)
        assertEquals(listOf("a", "b", "c", "d"), items.map { it.id })
        assertEquals(listOf(T3Kind.QUIZ, T3Kind.APPROVAL, T3Kind.STOPPED, T3Kind.DONE), items.map { it.kind })
    }

    @Test fun quizFields() {
        val quiz = T3Models.inbox(inbox)[0].quiz!!
        assertEquals("Vouchers", quiz.title)
        assertEquals(listOf("q2"), quiz.pendingShuffles)
        assertTrue(quiz.shuffleAvailable)
        assertFalse(quiz.showRecommended)
        assertFalse(quiz.youDecide)
        assertEquals(2, quiz.questions.size)
        assertEquals(setOf("m1", "m2"), quiz.mockups.keys)
        assertTrue(quiz.mockups.getValue("m1").isHtml)
        assertEquals(320, quiz.mockups.getValue("m1").width)
        assertNull(quiz.mockups.getValue("m2").width)
        val q = quiz.questions[0]
        assertTrue(q.multiSelect)
        assertTrue(q.allowCustomAnswer)
        assertTrue(q.hasMockups)
        assertFalse(quiz.questions[1].hasMockups)
        assertEquals(listOf("o2"), q.preselectedOptionIds)
        assertTrue(q.options[0].recommended)
        assertEquals("m1", q.options[0].mockupId)
        assertEquals("d", q.options[1].description)
    }

    @Test fun displayOrderFirstThenTheOptionsItLeftOut() {
        val q = T3Models.inbox(inbox)[0].quiz!!.questions[0]
        assertEquals(listOf("o2", "o1", "o3"), q.ordered.map { it.id })
        assertEquals(listOf("x"), T3Models.inbox(inbox)[0].quiz!!.questions[1].ordered.map { it.id })
    }

    @Test fun approvalAndTurnItems() {
        val items = T3Models.inbox(inbox)
        assertEquals("r2", items[1].requestId)
        assertEquals("npx supabase db push", items[1].summary)
        assertTrue(items[1].canAlwaysAllow)
        assertEquals("u3", items[2].turnId)
        assertEquals("- a", items[2].needsYou)
        assertEquals("why", items[2].reason)
        assertEquals("Tama · Places", items[2].title)
        assertEquals("JLauncher · Notice", items[3].title)
        assertEquals("", items[3].projectId)
    }

    @Test fun answersGoOutAsTheWireWants() {
        val answers = listOf(
            T3Answer("q1", T3Status.ANSWERED, listOf(T3Pick("o1", "my note"), T3Pick("o2")), customAnswer = "mine"),
            T3Answer("q2", T3Status.YOU_DECIDE, fillTheRest = T3Fill.RECOMMENDED),
            T3Answer("q3", T3Status.SKIPPED),
            T3Answer("q4", T3Status.ANSWERED, listOf(T3Pick("o1")), drawings = listOf(T3Drawing("o1", "m1", "AAAA", listOf(T3Label(0.25, 0.5, "here")))))
        )
        val json = T3Models.answersJson(answers).getJSONArray("answers")
        assertEquals(4, json.length())
        val a = json.getJSONObject(0)
        assertEquals("answered", a.getString("status"))
        assertEquals("my note", a.getJSONArray("picks").getJSONObject(0).getString("note"))
        assertFalse(a.getJSONArray("picks").getJSONObject(1).has("note"))
        assertEquals("mine", a.getString("customAnswer"))
        assertFalse(a.has("drawings"))
        assertEquals("you_decide", json.getJSONObject(1).getString("status"))
        assertEquals("recommended", json.getJSONObject(1).getString("fillTheRest"))
        assertEquals(0, json.getJSONObject(2).getJSONArray("picks").length())
        val d = json.getJSONObject(3).getJSONArray("drawings").getJSONObject(0)
        assertEquals("AAAA", d.getString("png"))
        assertEquals("m1", d.getString("mockupId"))
        assertEquals(0.25, d.getJSONArray("labels").getJSONObject(0).getDouble("x"), 0.0)
        assertEquals("here", d.getJSONArray("labels").getJSONObject(0).getString("text"))
    }

    @Test fun shuffleAndUpdateBodies() {
        assertEquals("q1", T3Models.shuffleJson("q1", null).getString("questionId"))
        assertFalse(T3Models.shuffleJson("q1", " ").has("steer"))
        assertEquals("cheaper", T3Models.shuffleJson("q1", "cheaper").getString("steer"))
        val u = T3Models.updateJson("p", "Add a page", T3Size.MODERATE)
        assertEquals("moderate", u.getString("size"))
        assertEquals("Add a page", u.getString("text"))
    }

    @Test fun projectsAndErrors() {
        val projects = T3Models.projects("""{"projects":[{"id":"a","title":"Massage"},{"id":"b"},{"title":"no id"}]}""")
        assertEquals(listOf("a" to "Massage", "b" to "b"), projects.map { it.id to it.title })
        assertEquals("answered", T3Models.errorOf("""{"error":"answered"}"""))
        assertNull(T3Models.errorOf("not json"))
        assertNull(T3Models.errorOf(null))
    }

    @Test fun pushMessages() {
        val m = T3PushMessage.parse(mapOf("kind" to "quiz", "threadId" to "t1", "requestId" to "r1", "title" to "Massage · Vouchers", "body" to "How? (+2)", "silent" to "true"))!!
        assertEquals(T3Kind.QUIZ, m.itemKind)
        assertTrue(m.silent)
        assertEquals("r1", m.requestId)
        assertFalse(m.resolved)
        assertTrue(T3PushMessage.parse(mapOf("kind" to "resolved", "threadId" to "t1"))!!.resolved)
        assertNull(T3PushMessage.parse(mapOf("kind" to "other", "threadId" to "t1")))
        assertNull(T3PushMessage.parse(mapOf("kind" to "quiz")))
    }

    @Test fun pairingText() {
        assertEquals("http://100.64.0.1:3773" to "AB12", T3Api.parsePairing("t3jl://pair?url=http%3A%2F%2F100.64.0.1%3A3773&code=AB12"))
        assertEquals("http://x:1" to "c", T3Api.parsePairing("  t3jl://pair?url=http://x:1&code=c "))
        assertNull(T3Api.parsePairing("https://example.com"))
        assertNull(T3Api.parsePairing("t3jl://pair?url=http://x"))
        assertEquals("http://h:1/api/mods/jlauncher-quiz", T3Api.base("http://h:1/"))
        assertEquals("http://h:1/api/mods/jlauncher-quiz", T3Api.base("h:1"))
        assertEquals("https://h/api/mods/jlauncher-quiz", T3Api.base("https://h/api/mods/jlauncher-quiz/"))
    }
}
