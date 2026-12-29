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
        listOf(60, 80, 96).forEach { room ->
            val lines = BubbleFont.wrap(text, room)
            assertEquals(text, lines.joinToString(" "))
            assertTrue(lines.all { BubbleFont.width(it) <= room || ' ' !in it })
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
        val layouts = listOf(104, 88, 72, 56).map { BubbleLayout.of(bubble, line("My stone hums on Tuesdays."), it) }
        val spot = BubbleSpot.find(page, BubbleSpot.Around(face, clear = apps), layouts, 3)
        assertEquals(0, spot.overlap)
        assertTrue(spot.box.left >= page.edge && spot.box.right <= page.width - page.edge && spot.box.top >= page.top && spot.box.bottom <= page.bottom)
        assertTrue(spot.tail.base in 0..maxOf(spot.box.width, spot.box.height))
    }

    private val phone = BubbleSpot.Page(160, 284, 1, 283, 4)

    private fun px(left: Int, top: Int, right: Int, bottom: Int) = CellBox(left / 3, top / 3, (right - left) / 3, (bottom - top) / 3)

    private val home = BubbleSpot.Around(px(311, 22, 451, 162), px(338, 143, 425, 180), listOf(px(28, 55, 178, 118), px(28, 137, 181, 158)) + listOf(198, 200, 145, 148, 143, 162, 196, 149)
        .mapIndexed { k, right -> px(30, 305 + k * 67, right, 332 + k * 67) }, listOf(px(28, 207, 86, 232), px(130, 207, 208, 232), px(252, 207, 321, 232), px(366, 207, 450, 232)))

    private fun spot(text: String, around: BubbleSpot.Around, who: String = "noel") =
        BubbleSpot.find(phone, around, (104 downTo 56 step 4).map { BubbleLayout.of(avatar(who), line(text), it) }, 6)

    @Test
    fun itSitsWideUnderTheNameAndNeverBesideTheClock() {
        listOf("Plop.", "Geese respect ladders.", "Can anyone shiver on purpose and make it look real?", "A squirrel ate a whole pizza on a balcony.",
            "Would you rather keep your Christmas tree up until 1 July, or only get it for 1 hour?").forEach { text ->
            listOf("noel", "pip", "tock", "milo").forEach { who ->
                val spot = spot(text, home, who)
                assertEquals("$who: $text", BubbleShape.Side.TOP, spot.side)
                assertEquals("$who: $text", 0, spot.overlap)
                assertTrue("$who: $text at ${spot.box}", spot.box.top - home.name!!.bottom <= 3)
                if (text.length < 60) assertTrue("$who: $text at ${spot.box}", spot.box.width * 10 >= spot.box.height * 9)
            }
        }
    }

    private fun filled(layout: BubbleLayout, talk: BubbleTalk): IntRange {
        val cells = Cells(layout.width, layout.height).also { layout.words(it, 0, 0, talk) }
        val rows = (0 until cells.height).filter { y -> (0 until cells.width).any { cells.get(it, y) != 0 } }
        return rows.first()..rows.last()
    }

    @Test
    fun theBubbleFitsWhatItShowsAndGrowsFromItsTop() {
        val puzzle = "On day n of the 12 days of Christmas I eat 2n% of the cake left. Which day do I eat most?"
        val long = "Day 7. The share still grows, but from there on so little cake is left that every later piece is smaller, even though the percentage keeps going up."
        val tea = listOf(BubbleChoice("Tea", "Tea it is."), BubbleChoice("Coffee with a very long name", "Then stay awake until the whole orchard has gone to sleep, one tree at a time."))
        val lines = listOf(line(puzzle, long), line(puzzle, "Day 7."), line("Plop?", long), line("Plop?", "Plop."), line("Tea or coffee?", choices = tea), line(puzzle, choices = tea))
        val low = home.copy(face = px(20, 700, 116, 796), name = null, clear = home.clear.take(2))
        listOf("noel", "pip", "tock", "milo").forEach { who ->
            val bubble = avatar(who)
            listOf(home, low).forEach { around ->
                lines.forEach { line ->
                    val spot = BubbleSpot.find(phone, around, (104 downTo 56 step 4).map { BubbleLayout.of(bubble, line, it) }, 6)
                    val whole = spot.box
                    val stages = listOf(BubbleTalk.Stage.TEXT to 0) + (if (line.answer != null) listOf(BubbleTalk.Stage.ANSWER to 0)
                        else listOf(BubbleTalk.Stage.CHOICES to 0, BubbleTalk.Stage.REPLY to 0, BubbleTalk.Stage.REPLY to 1))
                    val first = spot.at(BubbleTalk.Stage.TEXT, 0)
                    val step = bubble.frame!!.down.let { it.last - it.first + 1 }
                    val across = bubble.frame.across.let { it.last - it.first + 1 }
                    stages.forEach { (stage, picked) ->
                        val fit = spot.at(stage, picked)
                        val what = "$who ${spot.side} $stage: ${line.text}"
                        assertTrue(what, fit.box.left >= whole.left && fit.box.right <= whole.right && fit.box.top >= whole.top && fit.box.bottom <= whole.bottom)
                        assertEquals(what, fit.box.width to fit.box.height, fit.layout.width to fit.layout.height)
                        assertEquals(what, spot.tail.tip.x + whole.left, fit.tail.tip.x + fit.box.left)
                        assertEquals(what, spot.tail.tip.y + whole.top, fit.tail.tip.y + fit.box.top)
                        if (spot.side == BubbleShape.Side.TOP) assertEquals(what, first.box.top, fit.box.top)
                        if (spot.side == BubbleShape.Side.BOTTOM) assertEquals(what, whole.bottom, fit.box.bottom)
                        assertTrue(what, fit.tail.base in 0..if (spot.side == BubbleShape.Side.TOP || spot.side == BubbleShape.Side.BOTTOM) fit.box.width else fit.box.height)
                        val talk = BubbleTalk(line, typed = false)
                        when (stage) {
                            BubbleTalk.Stage.ANSWER -> talk.tap(true, null)
                            BubbleTalk.Stage.REPLY -> talk.tap(true, picked)
                            else -> Unit
                        }
                        if (stage == BubbleTalk.Stage.TEXT && line.choices.isNotEmpty()) return@forEach
                        val rows = filled(fit.layout, talk)
                        val blank = fit.box.height - bubble.insets.bottom - 1 - rows.last
                        assertTrue("$what: $blank blank", blank in 0..BubbleLayout.PAD + step + BubbleFont.DEEP - BubbleFont.CAPS)
                        assertTrue(what, rows.first >= bubble.insets.top)
                    }
                    if (stages.size == 2 && line.answer == long) assertTrue(first.box.height < spot.at(BubbleTalk.Stage.ANSWER, 0).box.height)
                    if (line.text == "Plop?" && spot.side == BubbleShape.Side.TOP) assertTrue("$who: ${first.box}", first.box.width <= 60 + across)
                }
            }
        }
    }

    @Test
    fun aMovedAvatarStillGetsARoomyBubble() {
        val low = home.copy(face = px(330, 640, 426, 736), name = null)
        val above = spot("Can anyone shiver on purpose and make it look real?", low)
        assertEquals(0, above.overlap)
        assertTrue(above.box.bottom <= phone.bottom && above.box.width > above.box.height)
        val corner = home.copy(face = px(20, 700, 116, 796), name = null, clear = home.clear.take(2))
        assertEquals(BubbleShape.Side.BOTTOM, spot("Geese respect ladders.", corner).side)
    }

    @Test
    fun theTailKeepsOffWhatItWouldCross() {
        val row = home.copy(clear = home.clear + home.brief + px(260, 190, 470, 206), brief = emptyList())
        val spot = spot("Geese respect ladders.", row)
        val tip = spot.tail.tip.x + spot.box.left
        assertTrue(tip < row.name!!.left || tip >= row.name.right)
    }

    @Test
    fun aWordWiderThanItsRowIsSplit() {
        val word = "Incomprehensibilities"
        val lines = BubbleFont.wrap("$word + tea", 50)
        assertTrue(lines.all { BubbleFont.width(it) <= 50 })
        assertEquals("$word+tea", lines.joinToString("").replace("-", "").replace(" ", ""))
        assertTrue(BubbleFont.splits(word, 50))
        assertFalse(BubbleFont.splits(word, 140))
        val bubble = avatar("pip")
        val narrow = BubbleLayout.of(bubble, line(word), 56)
        assertTrue(narrow.split)
        fun dots(layout: BubbleLayout, talk: BubbleTalk) = Cells(layout.width, layout.height).also { layout.words(it, 0, 0, talk) }.pixels.count { it != 0 }
        val typed = BubbleTalk(line(word), typed = true).also { typed(it) }
        assertEquals(dots(narrow, BubbleTalk(line(word), typed = false)), dots(narrow, typed))
        val wide = spot("Extraordinarily", home, "pip")
        assertFalse(wide.layout.split)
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
        listOf("assistant.bubbleAlone", "assistant.bubblesPerWeek", "assistant.bubbleLevels").forEach {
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

    @Test
    fun appsAndNotificationsAreNamedWithoutNumbers() {
        val today = LocalDate.of(2026, 12, 25)
        val hour = 60 * 60_000L
        val used = (1..14L).associate { d ->
            today.minusDays(d) to if (d <= 7) mapOf("Reddit" to 2 * hour, "Chess" to hour, "CommBank" to 5 * hour) else mapOf("Reddit" to 2 * hour, "Maps" to hour)
        }
        val apps = BubbleHabits.apps(today, used)
        assertTrue(apps.any { "used Reddit more than any other app" in it })
        assertTrue(apps.any { "started using Chess" in it })
        assertTrue(apps.any { "Maps much less" in it })
        assertTrue(apps.none { "Bank" in it || it.any { c -> c.isDigit() } })
        assertTrue(BubbleHabits.apps(today, used.filterKeys { it > today.minusDays(4) }).isEmpty())
        val noise = BubbleHabits.noise(listOf(BubbleHabits.Noise("Gmail", 60, 30, 20), BubbleHabits.Noise("Shop", 25, 0, 22), BubbleHabits.Noise("Tinder", 90, 0, 90)))
        assertEquals(2, noise.size)
        assertTrue("Gmail" in noise[0] && "Shop" in noise[1])
        assertTrue(BubbleHabits.noise(listOf(BubbleHabits.Noise("Gmail", 5, 0, 5))).isEmpty())
    }

    @Test
    fun aKindShownOnceIsOutUntilTheNextDay() {
        val today = LocalDate.of(2026, 12, 25)
        val fact = BubbleLine("1", "Pip", "did-you-know", "A fact.", once = true, item = "fact one")
        val memory = LineMemory.parse(LineMemory().shown(fact, today).json())
        assertEquals(setOf("did-you-know"), memory.onceOn(today))
        assertTrue(memory.onceOn(today.plusDays(1)).isEmpty())
        val news = memory.shown(BubbleLine("2", "Pip", "news", "News.", item = "a story"), today.plusDays(1))
        assertTrue(news.onceOn(today.plusDays(1)).isEmpty())
        assertEquals(setOf("fact one", "a story"), news.items.keys)
        assertEquals(setOf("a story"), LineMemory(items = news.items).shown(BubbleLine("3", "Pip", "joke", "Ha."), today.plusDays(7)).items.keys)
        var many = LineMemory()
        repeat(130) { many = many.shown(BubbleLine("$it", "Pip", "news", "n", item = "s$it"), today) }
        assertEquals(LineMemory.MOST, many.items.size)
        assertTrue("s129" in many.items && "s0" !in many.items)
        assertEquals(LineMemory(), LineMemory.parse("broken"))
    }

    @Test
    fun aMemoryStartsFromOneOldJournalEntryAndOnlyWhenThatIsOn() {
        val today = LocalDate.of(2026, 12, 25)
        val long = "We built a raft out of old doors. ".repeat(4)
        val notes = mapOf("2026-11-02" to long, "2026-11-03" to "Short.", "2026-11-04" to null, "2026-12-24" to long, "nonsense" to long)
        val found = LineAsk.oldNote(notes, today) { it - 1 }
        assertEquals(LocalDate.of(2026, 11, 2) to long, found)
        assertEquals(null, LineAsk.oldNote(notes - "2026-11-02", today) { 0 })
        val ask = LineAsk("Pip", emptyList(), emptySet(), emptySet(), today, ZoneId.of("UTC"), null, found).json()
        assertEquals("2026-11-02", ask.getJSONObject("journal").getString("day"))
        assertTrue(BubbleSettings(on = true).remembers(BubbleSettings.JOURNAL))
        assertFalse(BubbleSettings(on = true, sources = setOf("chat")).remembers(BubbleSettings.JOURNAL))
        assertFalse(BubbleSettings(on = true, kinds = setOf("personal")).remembers(BubbleSettings.JOURNAL))
    }

    @Test
    fun anAskSaysTheDayAndOnlyRoughlyWhere() {
        val zone = ZoneId.of("Australia/Sydney")
        val ask = LineAsk("Pip", emptyList(), setOf("on-this-day"), setOf("x"), LocalDate.of(2026, 12, 25), zone, LineAsk.rough(-33.8688f, 151.2093f)).json()
        assertEquals("2026-12-25", ask.getString("day"))
        assertEquals("2026-12-25T13:00:00Z", ask.getString("dayEnds"))
        assertEquals(-33.8, ask.getJSONObject("near").getDouble("lat"), 1e-9)
        assertEquals(151.2, ask.getJSONObject("near").getDouble("lon"), 1e-9)
        assertFalse(ask.has("habits"))
        assertEquals(null, LineAsk.rough(Float.NaN, 1f))
        val line = BubbleLine("1", "Pip", "news", "News.", once = true, item = "a story")
        assertEquals(line, BubbleLine.parse(line.json()))
    }

    @Test
    fun aSliderMovesOneKindAndTheRestKeepTheirShare() {
        val row = all.get("assistant.bubbleLevels")!!
        assertTrue(T3ServerSettingsRules.editable(row))
        assertEquals("All Normal", row.valueLabel)
        assertEquals(listOf("off", "very-rare", "rare", "normal", "often", "very-often"), row.type.levels.map { it.value })
        fun after(vararg edits: T3SettingEdit) = T3SettingEdits.overlay(all, edits.toList())
        val off = after(T3SettingEdit.Level(row.id, "joke", "off"), T3SettingEdit.Level(row.id, "trivia", "often"))
        val moved = off.get(row.id)!!
        assertEquals("Jokes Disabled, Trivia Often", moved.valueLabel)
        val levels = T3ServerSettingsRules.levelsOf(moved)
        assertEquals("Disabled", T3ServerSettingsRules.levelWords(row.type, levels, "joke"))
        assertEquals("Often · ${Math.round(2000.0 / (10 * levels.size))}%", T3ServerSettingsRules.levelWords(row.type, levels, "trivia"))
        val s = BubbleSettings.of(off, animates = true)
        assertFalse("joke" in s.kinds!!)
        assertTrue("trivia" in s.kinds!!)
        assertFalse(BubbleSettings.of(after(T3SettingEdit.Level(row.id, null, "off")), animates = true).wanted)
        assertEquals(row.value, after(T3SettingEdit.Level(row.id, "joke", "off"), T3SettingEdit.Level(row.id, null, "normal")).get(row.id)!!.value)
    }

    @Test
    fun aLineThatWasWaitedForStaysWhenTheNextOneArrives() {
        val wait = LineWait()
        val shown = ArrayList<String>()
        val ready = ArrayDeque(listOf("first", "second", "third"))
        fun present(text: String) {
            shown += text
            if (ready.isNotEmpty()) wait.answer(true)
        }
        wait.start { present(ready.removeFirst()) }
        wait.answer(true)
        wait.answer(true)
        assertEquals(listOf("first"), shown)
        wait.start { shown += if (it) "a line" else "nothing yet" }
        wait.stop()
        wait.answer(false)
        assertEquals(listOf("first"), shown)
    }

    @Test
    fun theBubbleIsAsBigAsOnTheMockUpWhateverTheDensity() {
        assertEquals(listOf(2, 3, 4), BubbleSize.ALL.map { BubbleSize.cell(480, it) })
        assertEquals(listOf(5, 7, 9), BubbleSize.ALL.map { BubbleSize.cell(1080, it) })
        assertEquals(1, BubbleSize.cell(100, BubbleSize.SMALL))
    }

    @Test
    fun theTailOfADraggedAvatarIsNeverAFlatLine() {
        val names = listOf(px(26, 295, 110, 335), px(26, 360, 162, 400), px(26, 425, 80, 465), px(26, 490, 100, 530), px(26, 555, 106, 595), px(26, 620, 130, 660))
        listOf(px(0, 665, 100, 740), px(380, 665, 480, 740), px(190, 665, 290, 740), px(380, 330, 480, 405)).forEach { face ->
            listOf("Plop.", "Can anyone shiver on purpose and make it look real?").forEach { words ->
                val spot = spot(words, BubbleSpot.Around(face, clear = names + px(28, 100, 178, 215)))
                assertTrue("$words $face ${spot.box} ${spot.side} ${spot.tail}", BubbleSpot.flat(spot.box, spot.side, spot.tail) <= 4)
            }
        }
    }

    @Test
    fun aTallNarrowBubbleIsToldFromAWideOne() {
        assertTrue(BubbleSize.narrow(CellBox(0, 0, 52, 110)))
        assertFalse(BubbleSize.narrow(CellBox(0, 0, 52, 45)))
        assertFalse(BubbleSize.narrow(CellBox(0, 0, 104, 44)))
    }

    private val riddle = BubbleLine("1", "Avocado", BubbleLine.PUZZLE, "Ann, Ben, Cat, Dan and Eve each have one avocado, either ripe or hard. Those with a ripe one always tell the truth, and the " +
        "others always lie. Ann says, \"Ben's and Cat's are both hard.\" Ben says, \"Exactly one of Dan's and Eve's is ripe.\" Cat says, \"Ann's is hard.\" Dan says, \"An odd number of the five " +
        "are ripe.\" Eve says, \"Ann's and Cat's are both ripe or both hard.\" Whose avocados are ripe?",
        "Ben's, Cat's and Dan's. True or false, Dan's words make the others' ripe total even, and Eve's make it odd for Ann, Cat and Eve. So Ben's is ripe, Ann lies, Cat is truthful, and Eve lies.", long = true)

    private fun large(line: BubbleLine, cell: Int, who: String): BubbleSpot.Spot {
        fun CellBox.at() = CellBox(left * 3 / cell, top * 3 / cell, width * 3 / cell, height * 3 / cell)
        val page = BubbleSpot.Page(480 / cell, 854 / cell, 1, 854 / cell - 1, 4)
        val around = BubbleSpot.Around(home.face.at(), home.name!!.at(), emptyList(), (home.clear + home.brief).map { it.at() })
        val most = page.width - 8
        return BubbleSpot.find(page, around, (most downTo minOf(most, 104) step 8).map { BubbleLayout.of(avatar(who), line, it, BubbleSpot.tall(page, around, 6)) }, 6).also {
            assertTrue("$who $cell ${it.box}", it.box.left >= page.edge && it.box.right <= page.width - page.edge && it.box.top >= page.top && it.box.bottom <= page.bottom)
        }
    }

    @Test
    fun aLongPuzzleShowsEveryWordAtEverySize() {
        val longest = riddle.copy(text = (riddle.text + " " + riddle.text + " " + riddle.text).take(800).trim(), answer = (riddle.answer + " " + riddle.answer + " " + riddle.answer).take(400).trim())
        val short = riddle.copy(text = "What gets wetter the more it dries?", answer = "A towel. It takes up the water.")
        listOf(riddle, longest, short).forEach { line ->
            listOf(2, 3, 4).forEach { cell ->
                listOf("noel", "pip", "tock", "milo").forEach { who ->
                    val what = "$who $cell ${line.text.length}"
                    val spot = large(line, cell, who)
                    if (spot.layout.unseen > 0) assertTrue("$what ${spot.box}", spot.box.width * 10 >= (480 / cell - 8) * 9)
                    val talk = BubbleTalk(line, typed = true)
                    var top = 0
                    val seen = LinkedHashMap<Pair<BubbleTalk.Stage, Int>, String>()
                    fun look() {
                        val layout = spot.at(talk.stage, 0).layout
                        assertTrue(what, layout.width <= spot.box.width && layout.height <= spot.box.height)
                        top = layout.followed(top, talk)
                        val rows = layout.rows(talk)
                        (0 until (layout.window ?: rows.size)).forEach { k -> rows.getOrNull(top + k)?.let { seen[talk.stage to top + k] = it.first } }
                        val cells = Cells(layout.width, layout.height).also { layout.words(it, 0, 0, talk, top) }
                        val inside = layout.bubble.insets
                        for (y in 0 until cells.height) for (x in 0 until cells.width) if (cells.get(x, y) != 0)
                            assertTrue("$what at $x $y", x in inside.left until cells.width - inside.right && y in inside.top until cells.height - inside.bottom)
                    }
                    while (!talk.still) { talk.step(); look() }
                    assertEquals(what, line.text, seen.filterKeys { it.first == BubbleTalk.Stage.TEXT }.toSortedMap(compareBy { it.second }).values.joinToString(" "))
                    talk.tap(true, null)
                    look()
                    while (!talk.still) { talk.step(); look() }
                    val asked = spot.at(BubbleTalk.Stage.TEXT, 0).layout.lines.size
                    assertEquals(what, line.answer, seen.filterKeys { it.first == BubbleTalk.Stage.ANSWER && it.second > asked }.toSortedMap(compareBy { it.second }).values.joinToString(" "))
                    val layout = spot.at(BubbleTalk.Stage.ANSWER, 0).layout
                    if (layout.window != null) {
                        assertEquals(what, 0, layout.scrolled(-5, talk))
                        assertEquals(what, layout.rows(talk).size, layout.scrolled(500, talk) + layout.window!!)
                    }
                }
            }
        }
        assertNull(large(riddle, 2, "pip").at(BubbleTalk.Stage.ANSWER, 0).layout.window)
        assertTrue(large(short, 3, "pip").let { it.box.height < 90 })
    }

    @Test
    fun aTapShowsTheWholePuzzleBeforeTheAnswer() {
        val talk = BubbleTalk(riddle, typed = true)
        repeat(5) { talk.step() }
        assertFalse(talk.still)
        assertEquals(BubbleTalk.Tap.REDRAW, talk.tap(true, null))
        assertEquals(BubbleTalk.Stage.TEXT, talk.stage)
        assertTrue(talk.still)
        assertEquals(BubbleTalk.Tap.REDRAW, talk.tap(true, null))
        assertEquals(BubbleTalk.Stage.ANSWER, talk.stage)
        talk.step()
        assertEquals(BubbleTalk.Tap.REDRAW, talk.tap(true, null))
        assertTrue(talk.still)
        assertEquals(BubbleTalk.Tap.CLOSE, talk.tap(true, null))
    }

    @Test
    fun anOldShortPuzzleIsNotShown() {
        assertFalse(riddle.outdated)
        assertEquals(riddle, BubbleLine.parse(riddle.json()))
        assertTrue(riddle.copy(long = false).outdated)
        assertFalse(line("Plop?", "Plop.").outdated)
    }
}
