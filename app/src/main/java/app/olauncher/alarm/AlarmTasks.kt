package app.olauncher.alarm

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt
import kotlin.random.Random

object AlarmTasks {

    const val PHOTO_TRIES = 5
    const val FALLBACK_STEPS = 60

    fun today(alarm: Alarm, works: (AlarmTask) -> Boolean, random: Random = Random): List<AlarmTask> {
        val usable = alarm.tasks.map { if (alarm.ready(it) && works(it)) it else AlarmTask.STEPS }.distinct().ifEmpty { listOf(AlarmTask.STEPS) }
        return if (alarm.surprise) listOf(usable.random(random)) else usable
    }

    class Sum(val text: String, val answer: Int)

    fun sum(hard: Int, random: Random = Random): Sum = when (hard) {
        0 -> (random.nextInt(11, 60) to random.nextInt(11, 40)).let { (a, b) -> Sum("$a + $b", a + b) }
        1 -> Triple(random.nextInt(12, 20), random.nextInt(3, 10), random.nextInt(2, 30)).let { (a, b, c) -> Sum("$a × $b + $c", a * b + c) }
        else -> Triple(random.nextInt(23, 100), random.nextInt(6, 10), random.nextInt(21, 100)).let { (a, b, c) -> Sum("$a × $b − $c", a * b - c) }
    }

    fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).lowercase()
        .filter { it.isLetterOrDigit() || it.isWhitespace() }.trim().replace(Regex("\\s+"), " ")

    fun typed(sentence: String, typed: String): Boolean = plain(sentence) == plain(typed)

    fun pasted(before: String, after: String): Boolean = after.length - before.length > PASTE

    fun realTag(id: ByteArray): Boolean = id.isNotEmpty() && !(id.size == 4 && id[0] == 0x08.toByte())

    private const val PASTE = 20
}

class ShakeCounter(private val gravity: Float = 9.81f) {
    var count = 0
        private set
    private var last = 0L
    private var calm = true

    fun add(x: Float, y: Float, z: Float, ms: Long): Boolean {
        val force = abs(sqrt(x * x + y * y + z * z) - gravity)
        if (force < CALM) calm = true
        if (!calm || force < HARD || ms - last < GAP_MS) return false
        calm = false
        last = ms
        count++
        return true
    }

    private companion object {
        const val HARD = 11f
        const val CALM = 6f
        const val GAP_MS = 180L
    }
}

class StepCounter(private val gravity: Float = 9.81f) {
    var count = 0
        private set
    private var smooth = gravity
    private var last = 0L
    private var run = 0
    private var up = false

    fun add(x: Float, y: Float, z: Float, ms: Long): Boolean {
        smooth += (sqrt(x * x + y * y + z * z) - smooth) * 0.25f
        val lift = smooth - gravity
        if (lift < LOW) up = false
        if (up || lift < HIGH || ms - last < FASTEST_MS) return false
        up = true
        run = if (ms - last > SLOWEST_MS) 1 else run + 1
        last = ms
        if (run < WARM) return false
        count += if (run == WARM) WARM else 1
        return true
    }

    private companion object {
        const val HIGH = 1.0f
        const val LOW = 0.2f
        const val FASTEST_MS = 280L
        const val SLOWEST_MS = 1500L
        const val WARM = 4
    }
}

class StillWatch {
    private var x = 0f
    private var y = 0f
    private var z = 0f
    private var set = false

    fun moved(nx: Float, ny: Float, nz: Float): Boolean {
        val far = !set || abs(nx - x) > MOVE || abs(ny - y) > MOVE || abs(nz - z) > MOVE
        if (far) {
            x = nx
            y = ny
            z = nz
            set = true
        }
        return far
    }

    private companion object {
        const val MOVE = 0.9f
    }
}

object PhotoMatch {

    const val SIDE = 64
    private const val CELL = 8
    private const val BINS = 8
    private const val CELLS = SIDE / CELL
    private const val SAME = 0.5f
    private const val DETAIL = 6f

    fun shades(gray: ByteArray, width: Int, height: Int, side: Int = SIDE): IntArray {
        val square = minOf(width, height)
        return cut(IntArray(width * height) { gray[it].toInt() and 255 }, width, (width - square) / 2f, (height - square) / 2f, square.toFloat(), side)
    }

    private fun cut(from: IntArray, width: Int, left: Float, top: Float, size: Float, side: Int): IntArray {
        val height = from.size / width
        val step = size / side
        return IntArray(side * side) { i ->
            val x0 = (left + (i % side) * step).toInt().coerceIn(0, width - 1)
            val y0 = (top + (i / side) * step).toInt().coerceIn(0, height - 1)
            val x1 = (left + (i % side + 1) * step).toInt().coerceIn(x0 + 1, maxOf(width, x0 + 1))
            val y1 = (top + (i / side + 1) * step).toInt().coerceIn(y0 + 1, maxOf(height, y0 + 1))
            var sum = 0
            for (y in y0 until y1) for (x in x0 until x1) sum += from[y * width + x]
            sum / ((x1 - x0) * (y1 - y0))
        }
    }

    private fun describe(shades: IntArray): FloatArray {
        val out = FloatArray(CELLS * CELLS * BINS)
        for (y in 1 until SIDE - 1) for (x in 1 until SIDE - 1) {
            val dx = (shades[y * SIDE + x + 1] - shades[y * SIDE + x - 1]).toFloat()
            val dy = (shades[(y + 1) * SIDE + x] - shades[(y - 1) * SIDE + x]).toFloat()
            val size = sqrt(dx * dx + dy * dy)
            if (size < NOISE) continue
            var angle = atan2(dy, dx) / Math.PI.toFloat()
            if (angle < 0) angle += 1f
            val bin = (angle * BINS).toInt().coerceIn(0, BINS - 1)
            out[((y / CELL) * CELLS + x / CELL) * BINS + bin] += sqrt(size)
        }
        val mean = out.average().toFloat()
        var length = 0f
        for (i in out.indices) {
            out[i] -= mean
            length += out[i] * out[i]
        }
        length = sqrt(length)
        if (length > 0) for (i in out.indices) out[i] /= length
        return out
    }

    fun detail(shades: IntArray): Float {
        var sum = 0f
        for (y in 1 until SIDE) for (x in 1 until SIDE) {
            val at = shades[y * SIDE + x]
            sum += abs(at - shades[y * SIDE + x - 1]) + abs(at - shades[(y - 1) * SIDE + x])
        }
        return sum / ((SIDE - 1) * (SIDE - 1))
    }

    fun plain(shades: IntArray): Boolean = detail(shades) < DETAIL

    fun likeness(saved: IntArray, seen: IntArray): Float {
        var best = -1f
        fun tryBoth(a: IntArray, b: IntArray) {
            val whole = describe(a)
            for (size in SIZES) {
                val room = SIDE - size
                for (ty in SHIFTS) for (tx in SHIFTS) {
                    val part = describe(cut(b, SIDE, room * tx, room * ty, size, SIDE))
                    var dot = 0f
                    for (i in whole.indices) dot += whole[i] * part[i]
                    if (dot > best) best = dot
                }
            }
        }
        tryBoth(saved, seen)
        tryBoth(seen, saved)
        return best
    }

    fun same(saved: IntArray, seen: IntArray): Boolean = likeness(saved, seen) >= SAME

    fun pack(shades: IntArray): String = java.util.Base64.getEncoder().encodeToString(ByteArray(shades.size) { shades[it].toByte() })

    fun unpack(text: String?): IntArray? = runCatching {
        java.util.Base64.getDecoder().decode(text ?: return null).takeIf { it.size == SIDE * SIDE }?.let { b -> IntArray(b.size) { b[it].toInt() and 255 } }
    }.getOrNull()

    private val SIZES = floatArrayOf(64f, 58f, 52f, 46f)
    private val SHIFTS = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)
    private const val NOISE = 4f
}
