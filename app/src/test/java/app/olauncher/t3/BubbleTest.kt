package app.olauncher.t3

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class BubbleTest {

    private val zone = ZoneId.of("Australia/Sydney")
    private val now = Instant.parse("2026-12-25T02:00:00Z").toEpochMilli()
    private val day = 24 * 60 * 60_000L
    private val all = T3ServerSettingsRules.parse(javaClass.getResource("/t3/avatar-settings.json")!!.readText())!!

    private fun avatar(name: String) = AvatarBubble.parse(JSONObject(javaClass.getResource("/t3/bubble-$name.json")!!.readText()).getJSONObject("bubble"))!!

    private fun line(text: String, answer: String? = null, choices: List<BubbleChoice> = emptyList(), source: String? = null) =
        BubbleLine("1", "Avocado", "weird", text, answer, choices, source)

    private fun typed(talk: BubbleTalk) {
        while (!talk.still) talk.step()
    }

    @Test
    fun aLineIsKeptWithAllItsParts() {
        val sent = JSONObject("""{"id":"a","avatar":"Avocado","kind":"news","text":"A squirrel  ate pizza.","source":"UPI","until":"2026-12-26T01:12:57.000Z"}""")
        val line = BubbleLine.parse(sent)!!
        assertEquals("A squirrel ate pizza.", line.text)
        assertEquals("UPI", line.source)
        assertEquals(line, BubbleLine.parse(line.json()))
        assertTrue(line.fresh(now))
        assertFalse(line.fresh(now + day))
        assertTrue(line("Hm.").fresh(now + 400 * day))
        assertNull(BubbleLine.parse(JSONObject("""{"id":"a","avatar":"Avocado"}""")))
        val half = JSONObject("""{"id":"a","avatar":"Avocado","kind":"this-or-that","text":"Tea?","choices":[{"text":"Yes","reply":"Good."}]}""")
        assertTrue(BubbleLine.parse(half)!!.choices.isEmpty())
    }

    @Test
    fun everyCharacterOfALineHasALetter() {
        (('a'..'z') + ('A'..'Z') + ('0'..'9') + " .,'!?:;\"()%&+/=*~-".toList()).filter { it != ' ' }.forEach { assertNotNull("$it", BubbleFont.glyph(it)) }
    }

    @Test
    fun wrappingKeepsEveryWordInItsRoom() {
        val text = "Would you rather by law carry an avocado everywhere, or eat one whole every time you lie?"
        listOf(40, 56, 80, 96).forEach { room ->
            val lines = BubbleFont.wrap(text, room)
            assertEquals(text, lines.joinToString(" "))
            if (room >= 56) assertTrue(lines.all { BubbleFont.width(it) <= room })
        }
    }

    @Test
    fun framesAreReadAndGrowToTheWords() {
        listOf("pip", "tock", "noel", "milo").forEach { name ->
            val bubble = avatar(name)
            val frame = bubble.frame!!
            listOf("Plop.", "Would you rather keep your Christmas tree up until 1 July, or only get it for 1 hour?").forEach { text ->
                val layout = BubbleLayout.of(bubble, line(text), 104)
                assertEquals(0, (layout.width - frame.width) % (frame.across.last - frame.across.first + 1))
                assertEquals(0, (layout.height - frame.height) % (frame.down.last - frame.down.first + 1))
                val drawn = BubbleShape.draw(bubble, layout.width, layout.height, null)
                val before = drawn.cells.pixels.copyOf()
                val talk = BubbleTalk(line(text), typed = false)
                layout.words(drawn.cells, -drawn.left, -drawn.top, talk)
                val changed = before.indices.filter { before[it] != drawn.cells.pixels[it] }
                assertTrue(changed.isNotEmpty())
                assertTrue("$name: words over the edge", changed.all { before[it] == bubble.fill })
            }
        }
    }

    @Test
    fun aBrokenFrameLeavesAPlainBubble() {
        val o = JSONObject("""{"text":"#1B1838","fill":"#F1F3A6","tail":["#356B2C"],"frame":{"colors":["#356B2C"],"rows":["aaa","ab","aaa"],"across":[1,1],"down":[1,1]}}""")
        val bubble = AvatarBubble.parse(o)!!
        assertNull(bubble.frame)
        assertEquals(1, bubble.insets.left)
        assertNull(AvatarBubble.parse(JSONObject("""{"fill":"#F1F3A6"}""")))
    }

    @Test
    fun aPlainBubbleCanBeRead() {
        listOf(listOf(0xFF965F28.toInt(), 0xFFCC8C30.toInt()), listOf(0xFF1B1838.toInt()), emptyList()).forEach {
            val bubble = AvatarBubble.plain(it)
            assertTrue(BubbleColors.contrast(bubble.text, bubble.fill) >= 4.5)
        }
    }

    @Test
    fun aTapEndsMostLinesAtOnce() {
        val talk = BubbleTalk(line("I was a door once."), typed = true)
        talk.step()
        assertEquals(BubbleTalk.Tap.CLOSE, talk.tap(true, null))
    }

    @Test
    fun aTriviaAnswerIsAlwaysSeenBeforeItCloses() {
        val talk = BubbleTalk(line("Which nut is a drupe?", answer = "The almond."), typed = true)
        repeat(3) { talk.step() }
        assertEquals(BubbleTalk.Tap.REDRAW, talk.tap(false, null))
        assertEquals(BubbleTalk.Stage.ANSWER, talk.stage)
        assertEquals(BubbleTalk.Tap.REDRAW, talk.tap(false, null))
        assertTrue(talk.still)
        assertEquals(BubbleTalk.Tap.CLOSE, talk.tap(false, null))
    }

    @Test
    fun aChoiceIsAnswered() {
        val talk = BubbleTalk(line("Better for a parade: a spoon or a hinge?", choices = listOf(BubbleChoice("A spoon", "Hm."), BubbleChoice("A hinge", "Yes."))), typed = true)
        assertEquals(BubbleTalk.Tap.REDRAW, talk.tap(true, null))
        assertEquals(BubbleTalk.Stage.CHOICES, talk.stage)
        assertFalse(talk.arrow)
        assertEquals(BubbleTalk.Tap.REDRAW, talk.tap(true, 1))
        assertEquals(1, talk.picked)
        typed(talk)
        assertTrue(talk.arrow)
        assertEquals(BubbleTalk.Tap.CLOSE, talk.tap(true, null))
        val left = BubbleTalk(talk.line, typed = false)
        assertEquals(BubbleTalk.Tap.CLOSE, left.tap(false, null))
    }

    @Test
    fun itStaysOnThePageAndOffTheAppNames() {
        val bubble = avatar("pip")
        val page = BubbleSpot.Page(160, 284, 12, 270, 4)
        val face = CellBox(120, 20, 32, 32)
        val apps = (0..5).map { CellBox(8, 110 + it * 24, 60, 14) }
        val spot = BubbleSpot.find(page, face, apps, listOf(104, 88, 72, 56).map { BubbleLayout.of(bubble, line("My stone hums on Tuesdays."), it) }, 3)
        assertEquals(0, spot.overlap)
        assertTrue(spot.box.left >= page.edge && spot.box.right <= page.width - page.edge && spot.box.top >= page.top && spot.box.bottom <= page.bottom)
        val tail = BubbleSpot.tail(spot, face, null)
        assertTrue(tail.base in 0..maxOf(spot.box.width, spot.box.height))
    }

    @Test
    fun itSpeaksAboutAsOftenAsSet() {
        assertTrue(BubbleTiming.gap(2, 0.5) in 3 * day..4 * day)
        assertEquals(7 * day, BubbleTiming.gap(2, 1.0))
        val clock = BubbleTiming.set(BubbleClock(), 2, now) { 0.5 }
        assertFalse(BubbleTiming.due(clock, 1, now, zone))
        assertTrue(BubbleTiming.due(clock, 1, clock.next, zone))
        assertEquals(clock, BubbleTiming.set(clock, 2, now + day) { 0.1 })
        assertTrue(BubbleTiming.set(clock, 20, now) { 0.5 }.next < clock.next)
        val spoke = BubbleTiming.spoke(clock, 50, clock.next, zone) { 0.0 }
        assertEquals(1, spoke.today)
        val later = spoke.next + 1
        if (Instant.ofEpochMilli(later).atZone(zone).toLocalDate().toString() == spoke.day) assertFalse(BubbleTiming.due(spoke, 1, later, zone))
        assertTrue(BubbleTiming.due(spoke, 1, later + day, zone))
        assertEquals(spoke, BubbleClock.parse(spoke.json()))
    }

    @Test
    fun askedToSpeakItIsDueOnce() {
        val asked = BubbleClock(next = now + day, perWeek = 2, day = "2026-12-25", today = 1, asked = true)
        assertTrue(BubbleTiming.due(asked, 1, now, zone))
        assertFalse(BubbleTiming.spoke(asked, 2, now, zone) { 0.5 }.asked)
    }

    @Test
    fun quietHoursCrossMidnight() {
        assertTrue(BubbleTiming.quiet(LocalTime.of(23, 30), "23:00", "07:00"))
        assertTrue(BubbleTiming.quiet(LocalTime.of(6, 59), "23:00", "07:00"))
        assertFalse(BubbleTiming.quiet(LocalTime.of(7, 0), "23:00", "07:00"))
        assertFalse(BubbleTiming.quiet(LocalTime.of(12, 0), "12:00", "12:00"))
        assertTrue(BubbleTiming.quiet(LocalTime.of(13, 0), "12:00", "14:00"))
    }

    @Test
    fun theServersSettingsAreUsed() {
        val s = BubbleSettings.of(all, animates = true)
        assertTrue(s.on && s.typing && s.alone && s.wanted)
        assertEquals(listOf(2, 1, 1), listOf(s.perWeek, s.perDay, s.ready))
        assertEquals(BubbleSettings.HOLD_LINE, s.hold)
        assertTrue(listOf("song", "news", "trivia", "this-or-that").all { it in s.kinds!! })
        assertFalse(BubbleSettings.of(null, animates = true).on)
        assertEquals(BubbleSettings.HOLD_ANIMATION, BubbleSettings.of(null, animates = true).hold)
    }

    @Test
    fun aSettingHidesWithWhateverItDependsOn() {
        val off = all.copy(settings = all.settings.map { if (it.id == "assistant.bubble") it.copy(value = false) else it })
        fun applies(id: String, s: T3ServerSettings) = T3ServerSettingsRules.applies(s.get(id)!!, s)
        listOf("assistant.bubbleAlone", "assistant.bubblesPerWeek", "assistant.bubbleKindsOn").forEach {
            assertTrue(it, applies(it, all))
            assertFalse(it, applies(it, off))
        }
    }

    @Test
    fun habitsAreOnlyWhatTheNumbersShow() {
        val today = LocalDate.of(2026, 12, 25)
        fun days(late: Long, before: Long) = (1..14L).associate { today.minusDays(it) to if (it <= 7) late else before }
        val shop = { name: String, kind: String -> List(4) { BubbleHabits.Bought(name, kind, today.minusDays(it.toLong())) } }
        val notes = BubbleHabits.notes(today, days(100, 200), emptyMap(), days(10, 100), shop("McDonald's", "Fast food") + shop("City Pharmacy", "Health"))
        assertTrue(notes.any { "less time on the phone" in it })
        assertTrue(notes.any { "less money" in it })
        assertTrue(notes.any { "McDonald's" in it })
        assertTrue(notes.none { "harmac" in it || it.any { c -> c.isDigit() } })
        assertTrue(BubbleHabits.notes(today, emptyMap(), emptyMap(), emptyMap(), emptyList()).isEmpty())
    }
}
