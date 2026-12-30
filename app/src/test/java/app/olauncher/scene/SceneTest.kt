package app.olauncher.scene

import app.olauncher.helper.Sky
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

class SceneTest {

    private fun text(name: String) = javaClass.getResource("/scene/$name.json")!!.readText()

    private val tree = SceneData.parse(text("tree"))!!

    private fun paint(look: SceneLook, time: String? = "3:26", date: String? = "MON 28 DEC 12%", scene: SceneData = tree) =
        ScenePaint(scene, look).base().also { ScenePaint.windows(it, scene, look, time, date) }

    @Test
    fun readsAPlace() {
        assertEquals("Old tree", tree.place)
        assertEquals(6, tree.money.size)
        assertEquals(8, tree.bulbs.size)
        assertTrue(tree.creatureWork.w <= 16 && tree.gift.w <= 10)
    }

    @Test
    fun refusesABrokenPlace() {
        assertNull(SceneData.parse(null))
        assertNull(SceneData.parse("{}"))
        assertNull(SceneData.parse("not json"))
        assertNull(SceneData.parse(JSONObject(text("tree")).put("v", 2).toString()))
        assertNull(SceneData.parse(JSONObject(text("tree")).apply { getJSONObject("back").put("data", "AAAA") }.toString()))
        assertNull(SceneData.parse(JSONObject(text("tree")).apply { getJSONObject("work").put("w", 5000) }.toString()))
    }

    @Test
    fun nothingCoversTheClockWhateverTheWeather() {
        for (sky in Sky.entries) for (light in SceneLight.entries) {
            val look = SceneLook(light, sky, bulbs = 5, special = true, boxes = true, suitcase = true)
            val base = ScenePaint(tree, look).base()
            for (y in SceneData.CLOCK.y until SceneData.CLOCK.bottom) for (x in SceneData.CLOCK.x until SceneData.CLOCK.right)
                assertEquals("$sky $light $x $y", tree.back.at(x, y) and 0, base[y * SceneData.WIDTH + x] and 0)
            ScenePaint.windows(base, tree, look, "23:58", "WED 28 AUG 100%")
            val colors = (SceneData.CLOCK.y until SceneData.CLOCK.bottom).flatMap { y -> (SceneData.CLOCK.x until SceneData.CLOCK.right).map { base[y * SceneData.WIDTH + it] } }.toSet()
            assertEquals(2, colors.size)
        }
    }

    @Test
    fun lightFollowsTheSun() {
        val rise = LocalTime.of(5, 45)
        val set = LocalTime.of(20, 40)
        assertEquals(SceneLight.DAY, SceneRules.light(LocalTime.NOON, rise, set))
        assertEquals(SceneLight.EVENING, SceneRules.light(LocalTime.of(20, 0), rise, set))
        assertEquals(SceneLight.NIGHT, SceneRules.light(LocalTime.of(21, 30), rise, set))
        assertEquals(SceneLight.NIGHT, SceneRules.light(LocalTime.of(3, 0), rise, set))
        assertEquals(SceneLight.EVENING, SceneRules.light(LocalTime.of(5, 45), rise, set))
        assertEquals(SceneLight.DAY, SceneRules.light(LocalTime.NOON, null, null))
    }

    @Test
    fun moneyIsEmptyOnlyWhenGone() {
        assertEquals(0, SceneRules.frame(6, null))
        assertEquals(0, SceneRules.frame(6, 1f))
        assertEquals(4, SceneRules.frame(6, 0.01f))
        assertEquals(5, SceneRules.frame(6, 0f))
        assertEquals(5, SceneRules.frame(6, -2f))
        assertEquals(0, SceneRules.tiredFrame(4, 0))
        assertEquals(3, SceneRules.tiredFrame(4, 4))
    }

    @Test
    fun bulbsShowTheBattery() {
        assertEquals(0, SceneRules.bulbs(0, 8))
        assertEquals(1, SceneRules.bulbs(3, 8))
        assertEquals(4, SceneRules.bulbs(50, 8))
        assertEquals(8, SceneRules.bulbs(100, 8))
    }

    @Test
    fun alarmFromTheEveningBefore() {
        val hour = 60 * 60_000L
        assertTrue(SceneRules.alarmShows(9 * hour, 0, 22))
        assertTrue(SceneRules.alarmShows(13 * hour, 0, 18))
        assertFalse(SceneRules.alarmShows(18 * hour, 0, 13))
        assertFalse(SceneRules.alarmShows(null, 0, 22))
        assertFalse(SceneRules.alarmShows(-1, 0, 22))
    }

    @Test
    fun suitcaseGoesWhenItStarts() {
        assertTrue(SceneRules.suitcase(listOf(100_000L), 50_000L, 60))
        assertFalse(SceneRules.suitcase(listOf(100_000L), 100_001L, 60))
        assertFalse(SceneRules.suitcase(listOf(2 * 60 * 60_000L), 0, 60))
    }

    @Test
    fun specialDays() {
        assertTrue(SceneRules.special(LocalDate.of(2026, 12, 25)))
        assertFalse(SceneRules.special(LocalDate.of(2026, 12, 28)))
        assertTrue(SceneRules.special(LocalDate.of(2026, 4, 3), "03/04"))
        assertFalse(SceneRules.special(LocalDate.of(2026, 3, 4), "03/04"))
        assertFalse(SceneRules.special(LocalDate.of(2026, 3, 4), ""))
        assertEquals(LocalDate.of(2027, 3, 28), SceneRules.easter(2027))
        assertEquals(LocalDate.of(2026, 4, 5), SceneRules.easter(2026))
    }

    @Test
    fun fitsTheScreen() {
        assertEquals(2, SceneRules.cell(480, 854))
        assertEquals(4, SceneRules.cell(1080, 2400))
        assertEquals(6, SceneRules.cell(1440, 3120))
        assertEquals(3, SceneRules.cell(720, 1600))
        assertNull(SceneRules.cell(854, 480))
        assertNull(SceneRules.cell(0, 0))
    }

    @Test
    fun theDateFitsItsWindow() {
        for (day in listOf("Mon", "Wed", "Sun")) for (month in listOf("Jan", "Aug", "Nov", "Dec")) for (battery in listOf(null, 7, 28, 100)) {
            val words = SceneDigits.date(day, 28, month, battery)
            assertTrue(words, SceneDigits.width(words) <= SceneData.DATE.w - 2)
            if (battery != null) assertTrue(words.endsWith("$battery%"))
        }
        for (hour in 0..23) for (minute in 0..59) assertTrue(SceneDigits.width("$hour:%02d".format(minute), 3) <= SceneData.CLOCK.w)
    }

    @Test
    fun theNextAlarmHangsUnderTheDate() {
        for (words in listOf("7 AM", "10:30 PM", "22:30")) {
            val box = SceneDigits.plate(words)
            assertTrue(box.y >= SceneData.DATE.bottom + 3 && box.bottom < SceneData.GROUND)
            assertTrue(box.x >= SceneData.DATE.x && box.right <= SceneData.DATE.right)
            assertTrue(SceneDigits.width(words) <= box.w - 16)
            val look = SceneLook(next = words)
            assertEquals(SceneTarget.Next, SceneHits.at(box.x + 5, box.y + 5, emptyList(), emptyList(), tree, look))
            assertFalse(paint(look).contentEquals(paint(SceneLook())))
        }
    }

    @Test
    fun thingsOnTheGroundKeepApart() {
        val sizes = List(7) { 16 to 12 }
        val spots = SceneGround.spots(tree, sizes, emptyList())
        spots.sorted().zipWithNext().forEach { (a, b) -> assertTrue("$a $b", b - a >= 14) }
    }

    @Test
    fun pictures() {
        val out = File(System.getProperty("java.io.tmpdir"), "scene-pictures").apply { mkdirs() }
        val looks = linkedMapOf(
            "day" to SceneLook(sky = Sky.SUNNY), "evening" to SceneLook(SceneLight.EVENING, Sky.PARTLY), "night" to SceneLook(SceneLight.NIGHT, Sky.CLEAR_NIGHT),
            "locked" to SceneLook(sky = Sky.SUNNY, locked = true, money = 0f, screen = 4), "asleep" to SceneLook(SceneLight.NIGHT, Sky.CLOUDY_NIGHT, asleep = true),
            "snow" to SceneLook(sky = Sky.SNOW), "rain" to SceneLook(sky = Sky.HEAVY_RAIN), "storm" to SceneLook(sky = Sky.STORM), "fog" to SceneLook(sky = Sky.FOG),
            "hot" to SceneLook(sky = Sky.HOT), "wind" to SceneLook(sky = Sky.WINDY), "frosty" to SceneLook(sky = Sky.FROSTY),
            "candle" to SceneLook(sky = Sky.SUNNY, candle = true), "charging" to SceneLook(SceneLight.NIGHT, bulbs = 5, music = true, working = true),
            "busy" to SceneLook(sky = Sky.CLOUDY, alarm = true, boxes = true, suitcase = true, special = true), "rainynight" to SceneLook(SceneLight.NIGHT, Sky.RAINY_NIGHT),
            "nextday" to SceneLook(sky = Sky.SUNNY, next = "7 AM"), "nextnight" to SceneLook(SceneLight.NIGHT, Sky.CLEAR_NIGHT, next = "10:30 PM"))
        val places = File(javaClass.getResource("/scene")!!.toURI()).listFiles()!!.filter { it.extension == "json" }
        places.forEach { file ->
            val scene = SceneData.parse(file.readText())
            assertNotNull(file.name, scene)
            looks.forEach { (name, look) ->
                val cells = paint(look, scene = scene!!)
                val bytes = ByteArray(cells.size * 4) { (cells[it / 4] shr (24 - 8 * (it % 4))).toByte() }
                File(out, "${file.nameWithoutExtension}-$name.argb").writeBytes(bytes)
            }
        }
    }
}
