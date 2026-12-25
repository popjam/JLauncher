package app.olauncher.t3

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AvatarMixTest {

    private val now = 1_800_000_000_000L
    private val minute = 60_000L

    private fun drawing(color: Int, cell: Char = 'a') =
        AvatarDrawing(listOf(color, 0xFF112233.toInt()), List(24) { cell.toString().repeat(24) }, listOf(AvatarFrame(List(24) { "b".repeat(24) }, 120)))

    private val picture = PictureShown("Teapot", "Teapot + Nutrition", drawing(0xFF66CC44.toInt()))

    private fun mix(vararg moods: String) = AvatarMixes(picture).turned(moods.toSet(), 10, now).on!!

    @Test
    fun itStaysForItsMinutesThenChangesBack() {
        val mix = mix()
        assertEquals(mix, mix.next(emptySet(), "Teapot", now + 9 * minute))
        assertNull(mix.next(emptySet(), "Teapot", now + 10 * minute))
        assertNull(mix.next(emptySet(), "Teapot", now - 5 * minute))
    }

    @Test
    fun anotherAvatarOrANewMoodReplacesIt() {
        val mix = mix("locked", "charging", "level-2")
        assertNull(mix.next(setOf("locked", "charging"), "Toaster", now + minute))
        assertNotNull(mix.next(setOf("locked", "charging", "level-4", "normal"), "Teapot", now + minute))
        assertNull(mix.next(setOf("locked", "charging", "new-message"), "Teapot", now + minute))
        val less = mix.next(setOf("charging"), "Teapot", now + minute)!!
        assertEquals(setOf("charging"), less.moods)
        assertNull(less.next(setOf("charging", "locked"), "Teapot", now + 2 * minute))
    }

    @Test
    fun aNewPictureTakesItsPlace() {
        val other = picture.copy(text = "Teapot + Bonnet")
        val next = AvatarMixes(picture).turned(emptySet(), 10, now).copy(shown = other).turned(emptySet(), 30, now + minute)
        assertEquals("Teapot + Bonnet", next.on!!.text)
        assertEquals(now + 31 * minute, next.on!!.until)
        assertNull(AvatarMixes().turned(emptySet(), 10, now).on)
    }

    @Test
    fun itIsKeptAcrossARestart() {
        val all = AvatarMixes(picture).turned(setOf("locked"), 10, now)
        assertEquals(all, AvatarMixes.parse(all.json().toString()))
        assertEquals(AvatarMixes(), AvatarMixes.parse("nonsense"))
        assertEquals(AvatarMixes(), AvatarMixes.parse(null))
    }

    @Test
    fun theChangeScattersFromOneToTheOther() {
        val from = IntArray(576) { 1 }
        val to = IntArray(576) { 2 }
        val counts = (0 until CellChange.STEPS).map { step -> CellChange.pixels(from, to, step).count { it == 2 } }
        assertEquals(counts.sorted().distinct(), counts)
        assertTrue(counts.first() > 0 && counts.last() < 576)
        assertArrayEquals(to, CellChange.pixels(from, to, CellChange.STEPS))
    }

    @Test
    fun onlyAMixIsChangedStepByStep() {
        val own = Portrait(drawing(1), null, null, null)
        val mixed = Portrait(drawing(2), null, null, null, mixed = true)
        assertTrue(mixed.changesFrom(own) && own.changesFrom(mixed))
        assertFalse(own.changesFrom(Portrait(drawing(3), null, "locked", null)))
        assertFalse(mixed.changesFrom(mixed.copy()))
    }

    @Test
    fun everyMoodThatIsOnCounts() {
        val moods = listOf("locked", "charging", "music", "level-2").map { Mood(it, it, emptyList()) }
        val avatar = Avatar("Teapot", "1", mapOf("normal" to drawing(1), "locked" to drawing(2), "level-2" to drawing(3)))
        val signs = Avatar("signs", "1", mapOf("charging" to drawing(4)))
        val server = listOf("charging", "locked", "level-2", "music").associateWith { AssistantState(it, null) }
        assertEquals(setOf("locked", "charging", "level-2"), T3Moods.on(moods, avatar, signs, PhoneNow(600), server))
        assertTrue(T3Moods.everyday("level-2") && T3Moods.everyday("normal") && !T3Moods.everyday("locked"))
    }

    @Test
    fun theBubbleShowsThePictureOverItsWords() {
        val line = BubbleLine("1", "Teapot", "picture", "Teapot + Nutrition", picture = picture.drawing)
        assertEquals(line, BubbleLine.parse(JSONObject(line.json().toString())))
        val bubble = AvatarBubble.plain(listOf(0xFF66CC44.toInt()))
        val layout = BubbleLayout.of(bubble, line, 88)
        val box = layout.picture!!
        assertEquals(BubbleLayout.PICTURE, box.width)
        assertTrue(box.left > 0 && box.right < layout.width && box.bottom < layout.height)
        val cells = Cells(layout.width, layout.height)
        layout.words(cells, 0, 0, BubbleTalk(line, typed = false))
        val rows = (0 until layout.height).filter { y -> (0 until layout.width).any { cells.get(it, y) != 0 } }
        assertTrue(rows.first() >= box.bottom && rows.last() < layout.height)
        assertNull(BubbleLayout.of(bubble, line.copy(picture = null), 88).picture)
    }
}
