package app.olauncher.scene

import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class SceneJob(val id: String, val name: String, val size: String, val state: String, val at: Long) {

    val scale get() = when (size) {
        "large" -> 2.4f
        "medium" -> 1.6f
        else -> 1f
    }
    val environmentId get() = id.substringBefore('/', "")
    val threadId get() = id.substringAfter('/')
    val key get() = "$id@$at"

    companion object {
        const val WORKING = "working"
        const val WAITING = "waiting"
        const val NEEDS_YOU = "needsYou"
        const val FAILED = "failed"
        const val DONE = "done"
        private val STATES = setOf(WORKING, WAITING, NEEDS_YOU, FAILED, DONE)

        fun parse(a: JSONArray?): List<SceneJob>? {
            a ?: return null
            return (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val state = o.optString("state").takeIf { it in STATES } ?: return@mapNotNull null
                val at = when (val raw = o.opt("at")) {
                    is Number -> raw.toLong()
                    is String -> runCatching { Instant.parse(raw).toEpochMilli() }.getOrDefault(0L)
                    else -> 0L
                }
                SceneJob(id, o.optString("name"), o.optString("size"), state, at)
            }
        }

        fun json(jobs: List<SceneJob>) = JSONArray(jobs.map {
            JSONObject().put("id", it.id).put("name", it.name).put("size", it.size).put("state", it.state).put("at", it.at)
        })
    }
}

object SceneCast {

    const val MOST = 24

    fun shown(jobs: List<SceneJob>, gone: Set<String>, today: LocalDate, zone: ZoneId): List<SceneJob> = jobs.filter { job ->
        when (job.state) {
            SceneJob.DONE -> job.key !in gone && Instant.ofEpochMilli(job.at).atZone(zone).toLocalDate() == today
            SceneJob.FAILED -> job.key !in gone
            else -> true
        }
    }.take(MOST)

    fun sign(job: SceneJob) = when (job.state) {
        SceneJob.NEEDS_YOU -> SceneProps.Sign.ASKS
        SceneJob.FAILED -> SceneProps.Sign.FAILED
        else -> null
    }

    fun gone(kept: List<String>, key: String, most: Int = 200) = (kept - key + key).takeLast(most)
}

enum class VisitKind { CHAT, PEEK, PRESENT }

object SceneVisits {

    private const val FROM_HOUR = 8
    private const val TO_HOUR = 21
    const val STAY_MS = 15 * 60_000L

    data class Visit(val who: String, val kind: VisitKind, val until: Long)

    fun due(lastDay: Long, today: Long, everyDays: Int, hour: Int) = hour in FROM_HOUR until TO_HOUR && today - lastDay >= everyDays

    fun next(others: List<String>, last: String?, now: Long, today: Long): Visit? {
        val pool = others.filter { it != last }.ifEmpty { others }
        if (pool.isEmpty()) return null
        val turn = Math.floorMod(today * 2654435761L, Int.MAX_VALUE.toLong()).toInt()
        return Visit(pool[turn % pool.size], VisitKind.entries[turn / 7 % VisitKind.entries.size], now + STAY_MS)
    }
}

object SceneSteps {

    const val STEP = 2
    const val FAST = 3
    const val STEP_MS = 110L
    const val FAST_MS = 70L
    private const val OUT = 14

    fun wrapped(x: Int): Int = when {
        x > SceneData.WIDTH + OUT -> -OUT
        x < -OUT -> SceneData.WIDTH + OUT
        else -> x
    }

    fun toward(x: Int, target: Int, step: Int = STEP) = if (x < target) minOf(target, x + step) else maxOf(target, x - step)

    fun pair(x: Int, scene: SceneData, door: IntRange?): Pair<Int, Int> {
        fun fits(at: Int) = at in 12..SceneData.WIDTH - 12 && (door == null || at + 12 <= door.first || at - 12 >= door.last)
        return (0..SceneData.WIDTH).asSequence().flatMap { sequenceOf(x - it, x + it) }.filter { it in scene.from..scene.to && fits(it) }
            .firstNotNullOfOrNull { mine -> listOf(mine + 34, mine - 34).firstOrNull { fits(it) }?.let { mine to it } }
            ?: x.coerceIn(scene.from, (scene.to - 40).coerceAtLeast(scene.from)).let { it to (it + 34).coerceIn(12, SceneData.WIDTH - 12) }
    }

    fun spot(from: Int, to: Int, taken: List<IntRange>, random: (Int) -> Int): Int {
        fun crowd(x: Int) = taken.sumOf { maxOf(0, minOf(x + 13, it.last) - maxOf(x - 13, it.first)) }
        return List(16) { from + random((to - from + 1).coerceAtLeast(1)) }.minByOrNull { crowd(it) } ?: from
    }
}

sealed class SceneTarget {
    data object Clock : SceneTarget()
    data object Date : SceneTarget()
    data object Money : SceneTarget()
    data object Screen : SceneTarget()
    data object Sky : SceneTarget()
    data object Lock : SceneTarget()
    data object Bed : SceneTarget()
    data object Face : SceneTarget()
    data object Sign : SceneTarget()
    data object Alarm : SceneTarget()
    data object Suitcase : SceneTarget()
    data object Next : SceneTarget()
    data class Visitor(val who: String) : SceneTarget()
    data class Job(val job: SceneJob) : SceneTarget()
    data object Empty : SceneTarget()
}

object SceneHits {

    private const val REACH = 9
    private const val SLACK = 3
    private const val SKY = 15

    private fun far(box: Box, x: Int, y: Int): Int {
        val dx = maxOf(box.x - x, 0, x - box.right + 1)
        val dy = maxOf(box.y - y, 0, y - box.bottom + 1)
        return maxOf(dx, dy)
    }

    private fun wide(box: Box) = Box(box.x - SLACK, box.y - SLACK, box.w + 2 * SLACK, box.h + 2 * SLACK)

    fun at(x: Int, y: Int, small: List<Pair<SceneTarget, Box>>, figure: List<Pair<SceneTarget, Box>>, scene: SceneData, look: SceneLook): SceneTarget {
        val at = x to y
        small.minByOrNull { far(it.second, x, y) }?.takeIf { far(it.second, x, y) == 0 }?.let { return it.first }
        figure.firstOrNull { at in it.second }?.let { return it.first }
        small.minByOrNull { far(it.second, x, y) }?.takeIf { far(it.second, x, y) <= REACH }?.let { return it.first }
        return parts(scene, look).firstOrNull { at in it.second }?.first ?: SceneTarget.Empty
    }

    fun parts(scene: SceneData, look: SceneLook): List<Pair<SceneTarget, Box>> = listOfNotNull(
        SceneTarget.Clock to Box(SceneData.CLOCK.x, SceneData.CLOCK.y, SceneData.CLOCK.w, SceneData.CLOCK.h + 1),
        SceneTarget.Date to Box(SceneData.DATE.x, SceneData.DATE.y - 2, SceneData.DATE.w, SceneData.DATE.h + 4),
        look.next?.let { SceneTarget.Next to wide(SceneDigits.plate(it)) },
        (SceneTarget.Alarm to wide(scene.alarm.box)).takeIf { look.alarm && !scene.alarm.empty },
        (SceneTarget.Bed to wide(joined(scene.awake, scene.asleep))).takeIf { look.asleep },
        SceneTarget.Lock to wide(joined(scene.open, scene.closed)),
        SceneTarget.Money to wide(scene.money.bounds()),
        SceneTarget.Screen to wide(scene.screen.bounds()),
        SceneTarget.Sky to Box(scene.sky.first - SKY, scene.sky.second - SKY, 2 * SKY + 1, 2 * SKY + 1))

    fun door(scene: SceneData): List<IntRange> = joined(scene.open, scene.closed).takeIf { it.bottom >= SceneData.GROUND - 22 }
        ?.let { box -> List(4) { box.x..box.right } }.orEmpty()

    fun beside(scene: SceneData): Int {
        val door = door(scene).firstOrNull() ?: return scene.z.first.coerceIn(scene.from, scene.to)
        return listOf(door.first - 13, door.last + 13).filter { it in scene.from..scene.to }.minByOrNull { abs(it - scene.z.first) } ?: scene.from
    }

    fun sameDoor(scene: SceneData): Boolean {
        val home = joined(scene.awake, scene.asleep)
        val lock = joined(scene.open, scene.closed)
        return lock.x < home.right && home.x < lock.right && lock.y < home.bottom && home.y < lock.bottom
    }

    private fun joined(a: Pic, b: Pic): Box = listOf(a, b).bounds()

    private fun List<Pic>.bounds(): Box {
        val boxes = filter { !it.empty }.map { it.box }.ifEmpty { return first().box }
        val x = boxes.minOf { it.x }
        val y = boxes.minOf { it.y }
        return Box(x, y, boxes.maxOf { it.right } - x, boxes.maxOf { it.bottom } - y)
    }
}
