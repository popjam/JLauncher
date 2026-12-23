package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T3AssistantLookTest {

    private val dot = listOf("a".padEnd(12, '.')) + List(11) { ".".repeat(12) }
    private val rows = dot.joinToString(",") { "\"$it\"" }
    private val frame = """{"colors":["#FF0000"],"rows":[$rows]}"""

    private fun look(state: String, extra: String = "", frames: String = "$frame,$frame") =
        """{"state":"$state","frames":[$frames]$extra}"""

    private fun chat(body: String) = T3Assistant.parse("""{"enabled":true,"chat":[],$body}""")!!

    @Test fun noStyleGivesTheDefaults() {
        val s = T3AssistantStyles.parse(null)
        assertEquals(T3AssistantStyles.DEFAULT, s)
        assertEquals(104, s.avatar.size)
        assertEquals(58, s.avatar.face)
        assertEquals("edge", s.label.place)
        assertEquals(400, s.working.ms)
        assertEquals(0xFF4F3710.toInt(), s.user.fill)
        assertNull(s.input.fill)
    }

    @Test fun aGivenStyleIsUsedAndUnknownThingsIgnored() {
        val s = T3AssistantStyles.parse("""{"name":"Sea","saved":["Sea","Classic",3,""],"extra":1,"parts":{"nope":{},
            "user":{"fill":"#1F6F68","size":18,"wobble":true},"assistant":{"fill":"none","border":"#FFFFFF"},
            "avatar":{"shape":"none","size":30,"face":30,"place":"left"},"label":{"place":"beside"},
            "working":{"kind":"words","words":"Hmm"},"page":{"fill":"#000000","gap":10}}}""")
        assertEquals("Sea", s.name)
        assertEquals(listOf("Sea", "Classic"), s.saved)
        assertEquals(0xFF1F6F68.toInt(), s.user.fill)
        assertEquals(18, s.user.size)
        assertNull(s.assistant.fill)
        assertEquals(0xFFFFFFFF.toInt(), s.assistant.border)
        assertEquals("none", s.avatar.shape)
        assertEquals("beside", s.label.place)
        assertEquals("Hmm", s.working.words)
        assertEquals(10, s.gap)
    }

    @Test fun wrongTypesAndLimitsFallBack() {
        val s = T3AssistantStyles.parse("""{"parts":{"user":{"size":40,"corner":"3","pad":2,"fill":"red","text":5},
            "page":{"gap":100},"avatar":{"size":500,"face":10,"shown":"no","shape":"star"},"label":{"corner":21},
            "working":{"ms":100,"words":"${"x".repeat(31)}"},"time":{"size":9},"input":"x"}}""")
        val d = T3AssistantStyles.DEFAULT
        assertEquals(d.user, s.user)
        assertEquals(d.gap, s.gap)
        assertEquals(d.avatar, s.avatar)
        assertEquals(d.label, s.label)
        assertEquals(d.working, s.working)
        assertEquals(d.time, s.time)
        assertEquals(d.input, s.input)
    }

    @Test fun theFaceNeverOutgrowsItsBubble() {
        assertEquals(30, T3AssistantStyles.parse("""{"parts":{"avatar":{"size":30}}}""").avatar.face)
        assertEquals(24, T3AssistantStyles.parse("""{"parts":{"avatar":{"size":24,"face":130}}}""").avatar.face)
    }

    @Test fun textColourIsReadable() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val amber = 0xFF4F3710.toInt()
        assertEquals(white, T3AssistantStyles.textOn(null, amber, black))
        assertEquals(black, T3AssistantStyles.textOn(null, white, black))
        assertEquals(black, T3AssistantStyles.textOn(null, null, white))
        assertEquals(white, T3AssistantStyles.textOn(0xFF5A4420.toInt(), amber, black))
        assertEquals(0xFFFFE0A0.toInt(), T3AssistantStyles.textOn(0xFFFFE0A0.toInt(), amber, black))
        assertEquals(white, T3AssistantStyles.accentOn(0xFFF59E0B.toInt(), white, 0xFFF59E0B.toInt(), black))
    }

    @Test fun firstTrueLookInListOrderShows() {
        val c = chat(""""states":[{"name":"b"},{"name":"a"}],"looks":[${look("zz")},${look("a", ""","over":true""")},${look("b")}]""")
        val shown = T3Assistant.lookNow(c, 1000)!!
        assertEquals("a", shown.state)
        assertTrue(shown.over)
    }

    @Test fun passedStatesAndMachineStatesDrop() {
        val c = chat(""""states":[{"name":"replying"},{"name":"working"},{"name":"old","until":"2020-01-01T00:00:00.000Z"},{"name":"new","until":"2030-01-01T00:00:00Z"}],
            "looks":[${look("old")},${look("replying")},${look("working")},${look("new")}]""")
        val now = T3Inbox.millis("2026-01-01T00:00:00.000Z")!!
        assertEquals("replying", T3AssistantLooks.current(c.states, c.looks, now, "online")?.state)
        assertEquals("new", T3AssistantLooks.current(c.states, c.looks, now, "offline")?.state)
        assertEquals("new", T3AssistantLooks.current(c.states, c.looks, now, "restarting")?.state)
        assertNull(T3Assistant.lookNow(c.copy(availability = "online"), T3Inbox.millis("2031-01-01T00:00:00Z")!!, unreachable = true))
        assertEquals(T3Inbox.millis("2030-01-01T00:00:00Z"), T3AssistantLooks.nextChangeAt(c.states, now))
    }

    @Test fun brokenLooksAreIgnored() {
        val five = List(5) { frame }.joinToString(",")
        val badGrid = """{"colors":["#FF0000"],"rows":["a"]}"""
        val noColour = """{"colors":["#FF0000"],"rows":[${rows.replace('a', 'b')}]}"""
        val c = chat(""""looks":[${look("none", frames = "")},${look("five", frames = five)},${look("grid", frames = badGrid)},
            ${look("colour", frames = noColour)},${look("mixed", frames = "$frame,$badGrid")},{"state":"x"},${look("good", ""","ms":250,"loops":3""")}]""")
        assertEquals(listOf("good"), c.looks.map { it.state })
        assertEquals(250L, c.looks.single().ms)
        assertEquals(3, c.looks.single().loops)
    }

    @Test fun framesLoopThenRestOnTheFirst() {
        assertEquals(listOf(0, 1, 0, 1, 0, 0), (0..5).map { T3AssistantLooks.frameAt(it, 2, 2) })
        assertTrue(T3AssistantLooks.finished(4, 2, 2))
        assertFalse(T3AssistantLooks.finished(3, 2, 2))
        assertTrue(T3AssistantLooks.finished(0, 1, 5))
    }

    @Test fun styleStatesAndLooksSurviveTheStoredCopy() {
        val c = chat(""""style":{"name":"Sea","saved":["Sea"],"parts":{"user":{"fill":"#1F6F68"}}},
            "states":[{"name":"a","until":"2030-01-01T00:00:00.000Z"}],"looks":[${look("a", ""","over":true,"ms":300,"loops":2""")}]""")
        val again = T3Assistant.parse(T3Assistant.json(c))!!
        assertEquals(c.states, again.states)
        assertEquals(c.looks, again.looks)
        assertEquals(T3AssistantStyles.parse(c.styleJson), T3AssistantStyles.parse(again.styleJson))
        val old = chat(""""answering":false""")
        assertNull(old.styleJson)
        assertFalse(T3Assistant.json(old).contains("looks"))
    }

    @Test fun headerShrinksOrHidesForTheKeyboard() {
        assertEquals(AssistantHeader.FULL, T3AssistantLooks.header(false, 100, 134))
        assertEquals(AssistantHeader.HALF, T3AssistantLooks.header(true, 200, 134))
        assertEquals(AssistantHeader.HIDDEN, T3AssistantLooks.header(true, 160, 134))
    }

    @Test fun theNameNeverCoversTheFace() {
        listOf("edge", "below").forEach {
            assertTrue(T3AssistantLooks.showsLabel(AssistantHeader.FULL, true, it))
            assertFalse(T3AssistantLooks.showsLabel(AssistantHeader.HALF, true, it))
            assertTrue(T3AssistantLooks.showsLabel(AssistantHeader.HALF, false, it))
        }
        assertTrue(T3AssistantLooks.showsLabel(AssistantHeader.HALF, true, "beside"))
        assertEquals(15, T3AssistantLooks.labelOverlap(30, 104, 58))
        assertEquals(23, T3AssistantLooks.labelOverlap(80, 104, 58))
        assertEquals(0, T3AssistantLooks.labelOverlap(30, 100, 100))
    }

    @Test fun aForgottenMessageClearsItsNotification() {
        val chat = listOf(AssistantMessage("a1", 0, false, "hi", read = false))
        assertTrue(T3Assistant.gone("a2", 10, 20, chat))
        assertFalse(T3Assistant.gone("a1", 10, 20, chat))
        assertFalse(T3Assistant.gone("a2", 30, 20, chat))
        assertFalse(T3Assistant.gone(null, 0, 20, chat))
    }

    @Test fun changesParse() {
        val list = T3AssistantChanges.parse("""{"changes":[{"id":"c2","at":"2026-12-22T08:00:00.000Z","kind":"setting","what":"Morning message","before":"Off","after":"On","undoneAt":null},
            {"id":"c1","at":"2026-12-21T08:00:00.000Z","kind":"rule","what":"Added a rule","before":null,"after":"Quiet on Sunday","undoneAt":"2026-12-22T00:00:00Z"},{"what":"no id"}]}""")!!
        assertEquals(listOf("c2", "c1"), list.map { it.id })
        assertEquals("Off → On", list[0].line)
        assertFalse(list[0].undone)
        assertEquals("→ Quiet on Sunday", list[1].line)
        assertTrue(list[1].undone)
        assertNull(T3AssistantChanges.parse("{}"))
    }
}
