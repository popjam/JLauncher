package app.olauncher.tama

import app.olauncher.tama.TamaEditData.Box
import app.olauncher.tama.TamaEditData.Effect
import app.olauncher.tama.TamaEditData.Pitch
import app.olauncher.tama.TamaEditData.Segment
import app.olauncher.tama.TamaEditData.Sound
import app.olauncher.tama.TamaEditData.Sprite
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TamaEditDataTest {

    private fun sprite(vararg rows: String) = Sprite.fromJson(JSONObject().put("rows", JSONArray(rows.toList())))
    private fun Sprite.text() = flat().joinToString("\n") { String(it) }

    @Test
    fun paintingOutsideGrowsAndShiftsTheArt() {
        val s = sprite("#.", "..")
        val shift = s.growTo(-1, 3)!!
        assertArrayEquals(intArrayOf(1, 0), shift)
        assertEquals(3, s.width)
        assertEquals(4, s.height)
        assertEquals('#', s.flat()[0][1])
    }

    @Test
    fun growingStopsAtTheScreenSize() {
        val s = sprite("#")
        assertNull(s.growTo(TamaEditData.MAX_WIDTH, 0))
    }

    @Test
    fun trimKeepsTheArtAndItsAnchors() {
        val s = sprite("....", ".#..", "....", "....")
        for (name in TamaEditData.ANCHORS) s.anchors[name] = intArrayOf(1, 1)
        assertArrayEquals(intArrayOf(-1, -1), s.trim())
        assertEquals("#", s.text())
        assertArrayEquals(intArrayOf(0, 0), s.anchor("feet"))
    }

    @Test
    fun trimLeavesAnEmptySpriteAlone() {
        val s = Sprite.blank()
        assertArrayEquals(intArrayOf(0, 0), s.trim())
        assertEquals(16, s.width)
    }

    @Test
    fun fillStopsAtOtherPixels() {
        val s = sprite("...", "###", "...")
        assertEquals(3, s.fill(0, 0, 0, 'o'))
        assertEquals("ooo\n###\n...", s.text())
    }

    @Test
    fun flipMirrorsTheBoxOnly() {
        val s = sprite("#..", "...")
        s.flip(horizontal = true, box = Box(0, 0, 2, 1), layer = 0)
        assertEquals(".#.\n...", s.text())
        s.flip(horizontal = false)
        assertEquals("...\n.#.", s.text())
    }

    @Test
    fun laterLayersDrawOverEarlierOnes() {
        val s = Sprite.fromJson(JSONObject().put("rows", JSONArray(listOf("#"))).put("layers", JSONArray()
            .put(JSONObject().put("name", "a").put("rows", JSONArray(listOf("#"))))
            .put(JSONObject().put("name", "b").put("rows", JSONArray(listOf("o"))))))
        assertEquals(2, s.layers.size)
        assertEquals('o', s.flat()[0][0])
        val (ink, mask) = s.packed()
        assertEquals(0, ink[0].toInt())
        assertTrue(mask != null && mask[0].toInt() != 0)
    }

    @Test
    fun segmentsRoundTripWithRests() {
        val sound = Sound(mutableListOf())
        val p4 = Pitch.named("P4")
        assertTrue(sound.setSegments(listOf(Segment(100, 50, p4), Segment(200, 30, Pitch.named("P0")))))
        assertEquals(4, sound.notes.size)  // rest, P4, rest, P0
        assertEquals(0, sound.notes[0].pitch.hz)
        assertEquals(230, sound.lengthMs())
        val back = sound.segments()
        assertEquals(listOf(100, 200), back.map { it.start })
        assertEquals(listOf(50, 30), back.map { it.length })
    }

    @Test
    fun longGapsSplitIntoNotesUnderTheLimit() {
        val sound = Sound(mutableListOf())
        assertTrue(sound.setSegments(listOf(Segment(12000, 10, Pitch.named("P1")))))
        assertTrue(sound.notes.all { it.ms <= TamaEditData.MAX_NOTE_MS })
        assertEquals(12010, sound.lengthMs())
    }

    @Test
    fun tooManyNotesAreRefused() {
        val sound = Sound(mutableListOf())
        val many = (0 until 40).map { Segment(it * 20, 10, Pitch.named("P2")) }  // 40 tones + 39 rests
        assertFalse(sound.setSegments(many))
        assertTrue(sound.notes.isEmpty())
    }

    @Test
    fun placingANoteCutsWhatItCovers() {
        val p = Pitch.named("P3")
        val out = Sound.place(listOf(Segment(0, 100, p)), 50, 100, Pitch.named("P5"))
        assertEquals(listOf(0 to 50, 50 to 100), out.sortedBy { it.start }.map { it.start to it.length })
    }

    @Test
    fun effectsOnlyWriteWhatDiffersFromTheDefault() {
        val e = Effect.of("vibrato", Pitch.named("P2"))!!
        val json = e.json()
        assertTrue(json.has("vibrato"))
        assertFalse(json.has("speed"))
        val back = Effect.fromJson(json)!!
        assertEquals("vibrato", back.kind)
        assertEquals(e.int("speed"), back.int("speed"))
    }

    @Test
    fun soundJsonRoundTrips() {
        val json = JSONObject("""{"note":"x","notes":[["P0",40],[0,10],[1500,60,{"slide":"P7"}]]}""")
        val s = Sound.fromJson(json)
        assertEquals("x", s.note)
        assertEquals(3, s.notes.size)
        assertEquals("slide", s.notes[2].effect!!.kind)
        assertEquals(Sound.fromJson(s.toJson()).toJson().toString(), s.toJson().toString())
        val core = s.coreValues()
        assertEquals(18, core.size)
        assertEquals(4096, core[0])
        assertEquals(0, core[9])  // a rest has no effect
        assertEquals(1170, core[14])  // the slide's end pitch
    }

    @Test
    fun namesFollowTheResourceRules() {
        assertTrue(TamaEditData.validSoundName("beep_2"))
        assertFalse(TamaEditData.validSoundName("Beep"))
        assertTrue(TamaEditData.validSpriteName("pet.baby.idle"))
        assertFalse(TamaEditData.validSpriteName(""))
    }
}
