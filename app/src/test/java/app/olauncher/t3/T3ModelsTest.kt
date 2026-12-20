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
        // Left out = an own answer is allowed (as T3 Mod reads it)
        assertTrue(quiz.questions[1].allowCustomAnswer)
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

    @Test fun projectsAcrossMachines() {
        val list = T3Models.projectList("""{"projects":[{"id":"p1","title":"JLauncher","iconId":"jl","defaultEnvironmentId":"env-pc","machines":[
            {"environmentId":"env-pc","projectId":"p1","machine":"Jomes","local":true,"online":true},
            {"environmentId":"env-mac","projectId":"p9","machine":"Mac","local":false,"online":false},{"projectId":"bad"}]},
            {"id":"old","title":"Old"}],
            "machines":[{"environmentId":"env-pc","name":"Jomes","local":true,"online":true}]}""")
        val p = list.projects[0]
        assertEquals(2, p.machines.size)
        assertEquals("env-pc", p.defaultMachine!!.environmentId)
        assertEquals("p9", p.projectIdOn("env-mac"))
        assertEquals("p1", p.projectIdOn(null))
        assertFalse(p.machines[1].online)
        // An older server: no machines, the id is the PC's
        assertEquals("old", list.projects[1].projectIdOn(null))
        assertNull(list.projects[1].defaultMachine)
        assertEquals("Jomes", list.machines.single().name)
    }

    @Test fun modelsSkillsAttachments() {
        val m = T3Models.models("""{"models":[{"instanceId":"claudeAgent","model":"claude-opus-5-5","label":"Claude Opus 5.5","driver":"claudeAgent"},
            {"instanceId":"codex","model":"x"}],"default":{"instanceId":"claudeAgent","model":"claude-opus-5-5"}}""")
        assertEquals(2, m.models.size)
        assertEquals("Claude Opus 5.5", m.default!!.name)
        assertEquals("x", m.models[1].name)
        assertNull(T3Models.models("""{"models":[],"default":null}""").default)
        val s = T3Models.skills("""{"skills":[{"name":"quiz-me","description":"d"},{"description":"no name"}],"offline":true}""")
        assertEquals(listOf("quiz-me"), s.skills.map { it.name })
        assertTrue(s.offline)
        val a = T3Models.attachment("""{"id":"at1","type":"image","name":"a.jpg","mimeType":"image/jpeg","sizeBytes":123}""")
        assertTrue(a.isImage)
        assertEquals(123L, a.sizeBytes)
    }

    @Test fun updateAndReplyBodies() {
        val u = T3Models.updateJson(T3UpdateRequest("p9", "", T3Size.LONG_RUNNING, "env-mac", T3Model("claudeAgent", "claude-opus-5-5", "Opus"),
            quizFirst = true, skills = listOf("quiz-me"), attachmentIds = listOf("a1", "a2"), clientRequestId = "c1"))
        assertEquals("long-running", u.getString("size"))
        assertEquals("env-mac", u.getString("environmentId"))
        assertEquals("claude-opus-5-5", u.getJSONObject("model").getString("model"))
        assertFalse(u.getJSONObject("model").has("label"))
        assertTrue(u.getBoolean("quizFirst"))
        assertEquals("a2", u.getJSONArray("attachmentIds").getString(1))
        assertEquals("c1", u.getString("clientRequestId"))
        // Only what is set goes
        val plain = T3Models.updateJson("p", "t", T3Size.AUTO)
        assertEquals(setOf("projectId", "text", "size"), plain.keys().asSequence().toSet())
        val r = T3Models.replyJson(T3ReplyRequest("go on", skills = listOf("a")))
        assertEquals(setOf("text", "skills"), r.keys().asSequence().toSet())
        assertEquals(T3Size.AUTO, T3Size.LONG_RUNNING.next)
        assertEquals(T3Size.SMALL, T3Size.AUTO.next)
        assertEquals(T3Started("t1", "env-mac"), T3Models.started("""{"threadId":"t1","environmentId":"env-mac"}"""))
        assertEquals("mockups", T3Models.shuffleJson("q", null, T3PendingShuffle.MOCKUPS).getString("kind"))
        assertFalse(T3Models.shuffleJson("q", null).has("kind"))
    }

    @Test fun newQuizWireAndSummaryFields() {
        val body = """{"items":[{"id":"a","kind":"quiz","threadId":"t","requestId":"r","quiz":{
            "pendingShuffles":[{"questionId":"q1","kind":"mockups"},{"questionId":"q2"}],
            "shuffleHistory":{"q1":[{"set":0,"options":[{"id":"old","label":"Old"}]}]},
            "questions":[{"id":"q1","question":"?","options":[{"id":"new","label":"New"}]},
              {"id":"f1","question":"Which?","parentQuestionId":"q1","parentOptionId":"new","options":[{"id":"x","label":"X"}]}]}},
          {"id":"d","kind":"done","threadId":"t4","message":"## Long","shortMessage":"I did it.","model":{"instanceId":"c","model":"m","label":"Opus"}},
          {"id":"e","kind":"done","threadId":"t5","message":"plain"}]}"""
        val items = T3Models.inbox(body)
        val quiz = items[0].quiz!!
        assertEquals(listOf("q1", "q2"), quiz.pendingShuffles)
        assertTrue(quiz.pendingShuffleKinds[0].isMockups)
        assertFalse(quiz.pendingShuffleKinds[1].isMockups)
        assertEquals(listOf("old", "new"), quiz.allOptions("q1").map { it.id })
        assertTrue(quiz.questions[1].isFollowUp)
        assertEquals("new", quiz.questions[1].parentOptionId)
        assertEquals("I did it.", items[1].summaryText)
        assertEquals("Opus", items[1].model!!.name)
        assertEquals("plain", items[2].summaryText)
        val s = T3Models.quizSettings(org.json.JSONObject("""{"shuffle":"move","mockups":"stay","unfinishedShuffle":"sendRest","followUps":false}"""))
        assertEquals(T3QuizSettings(shuffleStays = false, mockupsStay = true, sendRest = true, followUps = false), s)
        assertEquals(T3QuizSettings(), T3Models.quizSettings(null))
        assertEquals(s, T3Models.quizSettings(T3Models.quizSettingsJson(s)))
    }

    @Test
    fun sharedQuizSettingsNewKeys() {
        val d = T3Models.quizSettings(org.json.JSONObject("{}"))
        assertEquals("screens", d.questionPictures)
        assertEquals(4, d.defaultMockupCount)
        assertEquals("normal", d.mockupEagerness)
        assertEquals(null, d.maxQuestionsPerRound)
        assertEquals("plain", d.optionStyle)
        assertFalse(d.showRecommended)
        assertTrue(d.notes && d.youDecide && d.explanations && d.writeConventionsToAgentsMd && d.forwardChildQuizzes)
        val s = T3Models.quizSettings(org.json.JSONObject("""{"questionPictures":"always","explanations":false,"showRecommended":true,"notes":false,
            "youDecide":false,"defaultMockupCount":7,"mockupEagerness":"high","maxQuestionsPerRound":3,"writeConventionsToAgentsMd":false,
            "forwardChildQuizzes":false,"optionStyle":"boxes"}"""))
        assertEquals(T3QuizSettings(questionPictures = "always", explanations = false, showRecommended = true, notes = false, youDecide = false,
            defaultMockupCount = 7, mockupEagerness = "high", maxQuestionsPerRound = 3, writeConventionsToAgentsMd = false,
            forwardChildQuizzes = false, optionStyle = "boxes"), s)
        assertEquals(s, T3Models.quizSettings(T3Models.quizSettingsJson(s)))
        assertEquals(null, T3Models.quizSettings(org.json.JSONObject("""{"maxQuestionsPerRound":null}""")).maxQuestionsPerRound)
        val odd = T3Models.quizSettings(org.json.JSONObject("""{"questionPictures":"x","optionStyle":"y","defaultMockupCount":40}"""))
        assertEquals("screens", odd.questionPictures)
        assertEquals("plain", odd.optionStyle)
        assertEquals(12, odd.defaultMockupCount)
        val patch = T3InboxPatch.quiz("maxQuestionsPerRound", null)
        assertEquals("""{"quiz":{"maxQuestionsPerRound":null}}""", patch.toString())
        val applied = T3InboxPatch.applied(org.json.JSONObject("""{"settings":{"quiz":{"maxQuestionsPerRound":5,"notes":true}}}"""), patch)
        assertEquals(null, T3Models.quizSettings(applied.getJSONObject("settings").getJSONObject("quiz")).maxQuestionsPerRound)
        assertTrue(applied.getJSONObject("settings").getJSONObject("quiz").getBoolean("notes"))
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

    @Test fun waitingItemsReadAndUnknownKindsAreSkipped() {
        val body = """{"items":[
            {"key":"env-pc/t-9/waiting:ab12","kind":"waiting","threadId":"t-9","environmentId":"env-pc","machine":"PC","projectTitle":"T3 Mod","threadTitle":"Updates","message":"Waiting on you: Approve the push","at":"2026-12-21T01:00:00Z"},
            {"key":"env-pc/t-8/waiting:cd34","kind":"waiting","threadId":"t-8","title":"JLauncher · Usage page","body":"Waiting on you: Pick a colour","at":"2026-12-21T01:00:00Z"},
            {"key":"env-pc/t-7/later","kind":"somethingNew","threadId":"t-7","at":"2026-12-21T01:00:00Z"}
        ]}"""
        val items = T3Models.inbox(body)
        assertEquals(listOf(T3Kind.WAITING, T3Kind.WAITING), items.map { it.kind })
        assertEquals("env-pc/t-9/waiting:ab12", items[0].key)
        assertEquals("T3 Mod · Updates", items[0].title)
        assertEquals("Waiting on you: Approve the push", items[0].summaryText)
        assertEquals("JLauncher · Usage page", items[1].title)
        assertEquals("Waiting on you: Pick a colour", items[1].message)
        assertEquals(T3Kind.WAITING to 2, T3Hints.top(items + items.map { it.copy(kind = T3Kind.DONE) }))
    }
}
