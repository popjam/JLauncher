package app.olauncher.scene

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class SceneCastTest {

    private val zone = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 12, 28)
    private val noon = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private val scene = SceneData.parse(javaClass.getResource("/scene/tree.json")!!.readText())!!

    private fun job(id: String, state: String, at: Long = noon, size: String = "small") = SceneJob(id, id, size, state, at)

    @Test
    fun jobsComeInAndOutTheSame() {
        val text = """[{"id":"mac/t-1","name":"A","size":"large","state":"working","at":"2026-12-28T12:00:00.000Z"},{"id":"mac/t-2","state":"odd"},{"state":"done"}]"""
        val jobs = SceneJob.parse(JSONArray(text))!!
        assertEquals(listOf(SceneJob("mac/t-1", "A", "large", "working", noon)), jobs)
        assertEquals("mac" to "t-1", jobs[0].environmentId to jobs[0].threadId)
        assertEquals(jobs, SceneJob.parse(SceneJob.json(jobs)))
        assertNull(SceneJob.parse(null))
    }

    @Test
    fun giftsGoAtMidnightAndWhenTapped() {
        val old = job("old", SceneJob.DONE, noon - 24 * 3_600_000L)
        val gift = job("gift", SceneJob.DONE)
        val sad = job("sad", SceneJob.FAILED, noon - 48 * 3_600_000L)
        val busy = job("busy", SceneJob.WORKING, 0)
        val all = listOf(old, gift, sad, busy)
        assertEquals(listOf(gift, sad, busy), SceneCast.shown(all, emptySet(), today, zone))
        assertEquals(listOf(busy), SceneCast.shown(all, setOf(gift.key, sad.key), today, zone))
        assertEquals(listOf(job("sad", SceneJob.FAILED)), SceneCast.shown(listOf(job("sad", SceneJob.FAILED)), setOf(sad.key), today, zone))
    }

    @Test
    fun visitsAreSpacedAndInTheDaytime() {
        assertTrue(SceneVisits.due(10, 13, 3, 12))
        assertTrue(!SceneVisits.due(11, 13, 3, 12))
        assertTrue(!SceneVisits.due(0, 13, 3, 23))
        assertNull(SceneVisits.next(emptyList(), null, noon, 13))
        (0L..40L).forEach { day -> assertEquals("B", SceneVisits.next(listOf("A", "B"), "A", noon, day)!!.who) }
        assertEquals(VisitKind.entries.toSet(), (0L..60L).map { SceneVisits.next(listOf("A"), null, noon, it)!!.kind }.toSet())
    }

    @Test
    fun walkingOffOneSideComesInOnTheOther() {
        assertEquals(-14, SceneSteps.wrapped(SceneData.WIDTH + 15))
        assertEquals(SceneData.WIDTH + 14, SceneSteps.wrapped(-15))
        assertEquals(100, SceneSteps.wrapped(100))
        assertEquals(10, SceneSteps.toward(9, 10))
        assertEquals(98, SceneSteps.toward(100, 50))
    }

    private fun at(x: Int, y: Int, small: List<Pair<SceneTarget, Box>> = emptyList(), figure: List<Pair<SceneTarget, Box>> = emptyList(), look: SceneLook = SceneLook()) =
        SceneHits.at(x, y, small, figure, scene, look)

    @Test
    fun tapsReachWhatIsThere() {
        assertEquals(SceneTarget.Clock, at(50, 30))
        assertEquals(SceneTarget.Date, at(50, 56))
        assertEquals(SceneTarget.Sky, at(scene.sky.first, scene.sky.second))
        val money = scene.money[0].box
        assertEquals(SceneTarget.Money, at(money.x + money.w / 2, money.y + money.h / 2))
        val lock = scene.closed.box
        assertEquals(SceneTarget.Lock, at(lock.x + lock.w / 2, lock.y + lock.h / 2))
        assertEquals(SceneTarget.Bed, at(lock.x + lock.w / 2, lock.y + lock.h / 2, look = SceneLook(asleep = true)))
        assertEquals(SceneTarget.Empty, at(110, 80))
    }

    @Test
    fun theNearestLittleOneWins() {
        val a = SceneTarget.Job(job("a", SceneJob.WORKING))
        val b = SceneTarget.Job(job("b", SceneJob.WORKING))
        val small = listOf(a to Box(100, 116, 8, 8), b to Box(116, 116, 8, 8))
        assertEquals(a, at(110, 118, small))
        assertEquals(b, at(113, 118, small))
        val face = SceneTarget.Face to Box(104, 100, 24, 24)
        assertEquals(b, at(118, 118, small, listOf(face)))
        assertEquals(SceneTarget.Face, at(112, 104, small, listOf(face)))
    }

    @Test
    fun littleOnesStandApart() {
        val sizes = List(8) { 14 to 12 }
        val spots = SceneGround.spots(scene, sizes, emptyList(), 3)
        assertEquals(8, spots.size)
        spots.forEach { assertTrue(it in 0..SceneData.WIDTH - 14) }
        val sorted = spots.sorted()
        assertTrue(sorted.zipWithNext().count { (l, r) -> r - l >= 10 } >= 5)
    }

    @Test
    fun standsAsideFromTheDoor() {
        val doors = SceneHits.door(scene)
        assertTrue(doors.isNotEmpty())
        repeat(200) { seed ->
            val random = kotlin.random.Random(seed)
            val x = SceneSteps.spot(scene.from, scene.to, doors + listOf(20..60, 90..130)) { random.nextInt(it) }
            assertTrue("$x", x + 13 <= doors[0].first + 6 || x - 13 >= doors[0].last - 6)
        }
    }

    @Test
    fun wakesBesideTheDoor() {
        val door = SceneHits.door(scene)[0]
        val x = SceneHits.beside(scene)
        assertTrue(x in scene.from..scene.to)
        assertTrue(x + 13 <= door.first || x - 13 >= door.last)
    }

    @Test
    fun visitorsLeaveTheDoorFree() {
        val door = SceneHits.door(scene)[0]
        for (x in 0..SceneData.WIDTH) SceneSteps.pair(x, scene, door).toList().forEach { assertTrue("$x $it", it + 12 <= door.first || it - 12 >= door.last) }
    }
}
