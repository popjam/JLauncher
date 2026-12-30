package app.olauncher.scene

import app.olauncher.helper.Sky
import app.olauncher.scene.SceneData.Companion.CLOCK
import app.olauncher.scene.SceneData.Companion.DATE
import app.olauncher.scene.SceneData.Companion.GROUND
import app.olauncher.scene.SceneData.Companion.HEIGHT
import app.olauncher.scene.SceneData.Companion.WIDTH
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

class ScenePaint(private val scene: SceneData, private val look: SceneLook) {

    private val cells = IntArray(WIDTH * HEIGHT)
    private val wet = look.sky in setOf(Sky.LIGHT_RAIN, Sky.HEAVY_RAIN, Sky.STORM, Sky.RAINY_NIGHT)
    private val outside = !scene.inside
    private val dark = look.candle || look.locked || look.light == SceneLight.NIGHT

    fun base(): IntArray {
        scene.back.on()
        parts()
        if (outside) weather()
        light()
        if (look.candle) candle()
        if (outside) falling()
        sky()
        if (look.bulbs != null) bulbs(look.bulbs)
        if (look.asleep) snore()
        fade()
        return cells
    }

    private fun put(x: Int, y: Int, color: Int) {
        if (x in 0 until WIDTH && y in 0 until HEIGHT && !window(x, y)) cells[y * WIDTH + x] = color
    }

    private fun under(x: Int, y: Int, color: Int) {
        if (x in 0 until WIDTH && y in 0 until HEIGHT && cells[y * WIDTH + x] == 0 && !window(x, y)) cells[y * WIDTH + x] = color
    }

    private fun Pic.on(lean: Boolean = false) {
        val grounded = y + h >= GROUND - 12
        for (j in 0 until h) {
            val shift = if (!lean) 0 else -((if (grounded) h - 1 - j else j) * LEAN).toInt()
            for (i in 0 until w) {
                val c = cells[j * w + i]
                if (c != 0) put(x + i + shift, y + j, c)
            }
        }
    }

    private fun parts() {
        val windy = look.sky == Sky.WINDY && outside
        val home = if (look.asleep) scene.asleep else scene.awake
        home.on()
        (if (look.locked) scene.closed else scene.open).on()
        if (look.working || scene.workAlways) scene.work.on()
        scene.money[SceneRules.frame(scene.money.size, look.money)].on(windy && "money" in scene.sway)
        scene.screen[SceneRules.tiredFrame(scene.screen.size, look.screen)].on(windy && "screen" in scene.sway)
        if (look.alarm) scene.alarm.on()
        if (look.music) scene.music.on()
        if (look.special) scene.special?.let { pic -> for (j in 0 until pic.h) for (i in 0 until pic.w) pic.at(i, j).let { if (it != 0) put(pic.x + i, pic.y + j, it) } }
        val taken = ArrayList<IntRange>()
        if (look.boxes) SceneGround.free(scene, SceneProps.BOXES.w, SceneProps.BOXES.h, taken)?.let {
            stand(SceneProps.BOXES, it)
            taken += it..it + SceneProps.BOXES.w
        }
        if (look.suitcase) suitcaseAt(scene, look)?.let { stand(SceneProps.SUITCASE, it) }
    }

    private fun stand(pic: Pic, x: Int) = Pic(x, GROUND - pic.h, pic.w, pic.h, pic.cells).on()

    private fun weather() {
        when (look.sky) {
            Sky.SNOW -> {
                tone(0.22f, 0x8CA8D0)
                caps()
            }
            Sky.LIGHT_RAIN, Sky.HEAVY_RAIN, Sky.RAINY_NIGHT -> {
                tone(if (look.sky == Sky.LIGHT_RAIN) 0.2f else 0.34f, 0x182848)
                puddles()
            }
            Sky.STORM -> {
                tone(0.46f, 0x141C3C)
                puddles()
            }
            Sky.HOT, Sky.UV -> tone(if (look.sky == Sky.HOT) 0.24f else 0.1f, 0xFF9A3C)
            Sky.FROSTY -> {
                tone(0.16f, 0xA8D0F0)
                caps(thin = true)
            }
            Sky.CLOUDY, Sky.CLOUDY_NIGHT -> tone(0.12f, 0x405068)
            else -> Unit
        }
    }

    private fun tone(share: Float, color: Int) {
        for (i in cells.indices) if (cells[i] != 0) cells[i] = mix(cells[i], color, share)
    }

    private fun caps(thin: Boolean = false) {
        val before = cells.copyOf()
        for (x in 0 until WIDTH) for (y in 1 until 130) {
            if (before[y * WIDTH + x] == 0 || (1..4).any { y - it >= 0 && before[(y - it) * WIDTH + x] != 0 }) continue
            val high = if (thin) 1 else (if (y > 20) 3 else 2) + if (sin(x / 4.0) > 0.2) 1 else 0
            for (k in (if (thin) 0 else -1) until high) put(x, y - 1 + k + if (thin) 1 else 0, if (k < high - 2 || thin) SNOW else SNOW_SHADE)
        }
    }

    private fun puddles() = listOf(44 to 30, 98 to 24, 170 to 34).forEach { (x, w) ->
        for (j in 0 until 3) for (i in 0 until w - 2 * j) put(x + j + i, 126 + j / 2, PUDDLE[j])
    }

    private class Lamp(val x: Float, val y: Float, val r: Float, val red: Float, val green: Float, val blue: Float, val power: Float)

    private fun light() {
        val lamps = ArrayList<Lamp>()
        val ambient: Float
        val tint: FloatArray
        when {
            look.candle -> {
                ambient = 0.2f
                tint = COLD
                lamps += Lamp(scene.candle.first.toFloat(), scene.candle.second - 11f, 30f, 1.5f, 0.95f, 0.45f, 0.9f)
            }
            look.locked && look.light != SceneLight.NIGHT -> {
                ambient = 0.5f
                tint = COLD
            }
            look.light == SceneLight.NIGHT -> {
                ambient = if (look.locked) 0.36f else 0.44f
                tint = COLD
            }
            look.light == SceneLight.EVENING -> {
                ambient = 0.8f
                tint = GOLD
                lamps += Lamp(238f, 70f, 170f, 0.75f, 0.34f, 0.1f, 0.9f)
            }
            else -> return
        }
        if (dark && !look.candle) scene.lights.filter { lit(it) }.forEach {
            lamps += Lamp(it.x.toFloat(), it.y.toFloat(), it.r.toFloat(), (it.color shr 16 and 0xFF) / 170f, (it.color shr 8 and 0xFF) / 170f, (it.color and 0xFF) / 170f, 1f)
        }
        for (y in 0 until HEIGHT) for (x in 0 until WIDTH) {
            val at = y * WIDTH + x
            val c = cells[at]
            if (c == 0) continue
            var r = ambient * tint[0]
            var g = ambient * tint[1]
            var b = ambient * tint[2]
            for (lamp in lamps) {
                val dx = x - lamp.x
                val dy = (y - lamp.y) * 1.15f
                val far = dx * dx + dy * dy
                if (far >= lamp.r * lamp.r) continue
                val near = 1 - hypot(dx, dy) / lamp.r
                val share = floor(near.pow(1.5f) * lamp.power * 7 + BAYER[(y and 3) * 4 + (x and 3)] / 20f) / 7
                r += share * lamp.red
                g += share * lamp.green
                b += share * lamp.blue
            }
            cells[at] = 0xFF000000.toInt() or (shade(c shr 16, r) shl 16) or (shade(c shr 8, g) shl 8) or shade(c, b)
        }
    }

    private fun lit(lamp: SceneLamp) = when (lamp.with) {
        "screen" -> SceneRules.tiredFrame(scene.screen.size, look.screen) < scene.screen.size - 1
        "lock" -> !look.locked
        "home" -> !look.asleep && !look.locked
        else -> !look.locked
    }

    private fun shade(c: Int, by: Float) = min(255f, (c and 0xFF) * min(1.35f, by)).toInt()

    private fun bulbs(lit: Int) {
        scene.bulbs.zipWithNext().forEach { (a, b) ->
            if (b.first - a.first in 1..20) for (x in a.first..b.first) {
                val share = (x - a.first) / (b.first - a.first).toFloat()
                under(x, (a.second - 4 + (b.second - a.second) * share - 3 * (1 - (2 * share - 1).pow(2)) + 2).roundToInt(), WIRE)
            }
        }
        scene.bulbs.forEachIndexed { i, (x, y) ->
            val on = i < lit
            for (j in -1..0) for (k in -1..1) put(x + k, y - 4 + j, CAP)
            disc(x, y, 2.6f) { a, b -> put(a, b, if (on) BULB else BULB_OFF) }
            put(x - 1, y - 1, if (on) WHITE else BULB_SHINE)
        }
    }

    private fun candle() {
        val (x, y) = scene.candle
        for (j in 1..9) for (i in -2..2) put(x + i, y - j, if (i == -2) WHITE else if (i == 2) WAX_SHADE else WAX)
        put(x, y - 10, WICK)
        listOf(0 to 11, -1 to 12, 0 to 12, 1 to 12, 0 to 13, 0 to 14).forEach { (i, j) -> put(x + i, y - j, if (j < 13) FLAME else FLAME_TIP) }
    }

    private fun falling() {
        val random = Random(4)
        when (look.sky) {
            Sky.SNOW -> repeat(110) {
                val x = random.nextInt(WIDTH)
                val y = random.nextInt(2, 120)
                val color = if (random.nextBoolean()) WHITE else FLAKE
                val wide = random.nextInt(9) < 4
                val high = random.nextInt(9) < 4
                for (j in 0..if (high) 1 else 0) for (i in 0..if (wide) 1 else 0) under(x + i, y + j, color)
            }
            Sky.LIGHT_RAIN, Sky.HEAVY_RAIN, Sky.RAINY_NIGHT, Sky.STORM -> {
                if (look.sky == Sky.STORM) bolt()
                val storm = look.sky == Sky.STORM
                repeat(if (look.sky == Sky.LIGHT_RAIN) 60 else 125) {
                    val x = random.nextInt(WIDTH)
                    val y = random.nextInt(2, 120)
                    val long = if (look.sky == Sky.LIGHT_RAIN) 5 else 8
                    for (j in 0 until long) under(x - if (storm) j * 2 / 3 else j / 2, y + j, if (j > long / 3) DROP else DROP_TAIL)
                }
            }
            Sky.HOT -> listOf(72, 104, 126, 176, 190).forEach { x ->
                for (y in 84 until 116) if (y % 7 < 5) under(x + (2 * sin(y / 3.0)).toInt(), y, HAZE)
            }
            Sky.WINDY -> {
                listOf(Triple(104, 70, 40), Triple(112, 56, 30), Triple(106, 78, 44), Triple(176, 92, 24), Triple(120, 92, 30)).forEach { (x, y, w) ->
                    for (i in 0 until w) under(x + i, y + (1.6 * sin(i / 7.0)).roundToInt(), if (i > 5) WIND else WIND_TAIL)
                }
                repeat(16) {
                    val x = random.nextInt(100, 204)
                    val y = random.nextInt(24, 118)
                    val color = LEAVES[random.nextInt(LEAVES.size)]
                    for (i in 0..2) under(x + i, y, color)
                    for (i in 1..2) under(x + i, y + 1, color)
                }
            }
            Sky.FOG -> for (x in 0 until WIDTH) for (y in 56 until HEIGHT) {
                if (window(x, y)) continue
                val raw = (y - 56) / 80f * 0.62f + 0.1f * sin(x / 17f + y / 6f)
                val thick = floor(maxOf(0f, raw) * 8 + BAYER[(y and 3) * 4 + (x and 3)] / 16f) / 8
                if (thick > 0) cells[y * WIDTH + x] = mix(cells[y * WIDTH + x].let { if (it == 0) BLACK else it }, if (dark) 0x4C5868 else 0x98A8B8, min(0.8f, thick))
            }
            else -> Unit
        }
        if (look.light == SceneLight.NIGHT && !wet && look.sky !in setOf(Sky.SNOW, Sky.FOG, Sky.CLOUDY, Sky.CLOUDY_NIGHT)) repeat(34) {
            under(random.nextInt(WIDTH), random.nextInt(2, 84), STARS[random.nextInt(STARS.size)])
        }
    }

    private fun bolt() {
        val x = scene.sky.first
        val points = listOf(0 to 18, -8 to 40, 2 to 42, -10 to 66, -1 to 67, -16 to 96)
        points.zipWithNext().forEach { (a, b) ->
            for (t in 0 until 40) for (i in 0..1) under((x + a.first + (b.first - a.first) * t / 40f).toInt() + i, (a.second + (b.second - a.second) * t / 40f).toInt(), LIGHTNING)
        }
    }

    private fun sky() {
        val over = IntArray(WIDTH * HEIGHT)
        val (x, y) = scene.sky
        fun dot(a: Int, b: Int, color: Int) {
            if (a in 0 until WIDTH && b in 0 until HEIGHT) over[b * WIDTH + a] = color
        }
        fun cloud(cx: Int, cy: Int, top: Int, shade: Int) = listOf(Triple(-6, 1, 4.2f), Triple(0, -2, 5.6f), Triple(6, 1, 4.4f)).let { puffs ->
            puffs.forEach { (a, b, r) -> disc(cx + a, cy + b, r) { i, j -> if (j <= cy + 4) dot(i, j, if (j > cy + 2) shade else top) } }
            for (i in -9..9) for (j in 2..4) dot(cx + i, cy + j, if (j > 2) shade else top)
        }
        val night = look.light == SceneLight.NIGHT
        val covered = look.sky in setOf(Sky.CLOUDY, Sky.LIGHT_RAIN, Sky.HEAVY_RAIN, Sky.STORM, Sky.SNOW, Sky.FOG, Sky.RAINY_NIGHT)
        if (!covered) {
            if (night) disc(x, y, 8f) { a, b -> if (hypot(a - x - 3.5f, b - y + 2f) > 6.6f) dot(a, b, MOON) }
            else {
                val evening = look.light == SceneLight.EVENING
                val hot = look.sky == Sky.HOT
                disc(x, y, if (hot) 11f else 10f) { a, b -> dot(a, b, if (evening || hot) 0xFFE85C2C.toInt() else 0xFFE8842C.toInt()) }
                disc(x, y, if (hot) 9.4f else 8.4f) { a, b -> dot(a, b, if (evening || hot) 0xFFFF9438.toInt() else 0xFFFFB840.toInt()) }
                disc(x - 2, y - 2, 5f) { a, b -> dot(a, b, if (evening) 0xFFFFC850.toInt() else 0xFFFFE890.toInt()) }
                if (hot || look.sky == Sky.UV) for (a in 0 until 12) {
                    val t = a / 12.0 * 2 * Math.PI
                    for (r in 12..13) dot((x + r * cos(t)).roundToInt(), (y + r * sin(t)).roundToInt(), 0xFFFF9438.toInt())
                }
            }
        }
        when {
            look.sky == Sky.STORM -> cloud(x, y, 0xFF5A5078.toInt(), 0xFF453C64.toInt())
            covered -> cloud(x, y, if (night) 0xFF59648A.toInt() else 0xFFC6D0DA.toInt(), if (night) 0xFF414B70.toInt() else 0xFF94A5B6.toInt())
            look.sky == Sky.PARTLY || look.sky == Sky.CLOUDY_NIGHT -> cloud(x + 2, y + 6, if (night) 0xFF59648A.toInt() else 0xFFEEF3F8.toInt(), if (night) 0xFF414B70.toInt() else 0xFFBCCBDA.toInt())
        }
        for (i in over.indices) if (over[i] != 0 && replaceable(i)) cells[i] = over[i]
    }

    private fun replaceable(i: Int) = scene.back.cells[i] == 0 && (cells[i] == 0 || outside && !part(i % WIDTH, i / WIDTH)) && !window(i % WIDTH, i / WIDTH)

    private fun part(x: Int, y: Int) = look.special && scene.special?.let { it.at(x - it.x, y - it.y) != 0 } == true

    private fun snore() {
        val (x, y) = scene.z
        listOf(Triple(0, 0, 3), Triple(5, -6, 4), Triple(11, -13, 5)).forEachIndexed { n, (a, b, s) ->
            fun z(put: (Int, Int) -> Unit) {
                for (i in 0 until s) {
                    put(x + a + i, y + b)
                    put(x + a + i, y + b + s - 1)
                    put(x + a + s - 1 - i, y + b + i)
                }
            }
            z { i, j -> for (q in -1..1) for (p in -1..1) put(i + p, j + q, NIGHT_EDGE) }
            z { i, j -> put(i, j, SNORES[n]) }
        }
    }

    private fun fade() {
        for (y in GROUND + 4 until HEIGHT) {
            val share = (HEIGHT - y) / (HEIGHT - GROUND - 3f)
            for (x in 0 until WIDTH) {
                val at = y * WIDTH + x
                val c = cells[at]
                if (c == 0) continue
                val alpha = floor(share * 6 + BAYER[(y and 3) * 4 + (x and 3)] / 20f) / 6
                cells[at] = ((255 * alpha.coerceIn(0f, 1f)).toInt() shl 24) or (c and 0xFFFFFF)
            }
        }
    }

    companion object {
        private const val LEAN = 0.22f
        private val BAYER = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
        private val COLD = floatArrayOf(0.6f, 0.74f, 1.15f)
        private val GOLD = floatArrayOf(1.05f, 0.84f, 0.86f)
        private const val BLACK = 0xFF000000.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val SNOW = 0xFFFFFFFF.toInt()
        private const val SNOW_SHADE = 0xFFB8D0EC.toInt()
        private const val FLAKE = 0xFFC8D8F0.toInt()
        private const val DROP = 0xFF7CB4F0.toInt()
        private const val DROP_TAIL = 0xFF4470A8.toInt()
        private const val HAZE = 0xFF5C3420.toInt()
        private const val WIND = 0xFF8CA4C4.toInt()
        private const val WIND_TAIL = 0xFF4C5C78.toInt()
        private const val LIGHTNING = 0xFFFFF6C0.toInt()
        private const val MOON = 0xFFF6F0D0.toInt()
        private const val WIRE = 0xFF50586C.toInt()
        private const val CAP = 0xFF808C98.toInt()
        private const val BULB = 0xFFFFE070.toInt()
        private const val BULB_OFF = 0xFF3C4458.toInt()
        private const val BULB_SHINE = 0xFF606880.toInt()
        private const val WAX = 0xFFF0E8D8.toInt()
        private const val WAX_SHADE = 0xFFC8B898.toInt()
        private const val WICK = 0xFF3C2C24.toInt()
        private const val FLAME = 0xFFFFB040.toInt()
        private const val FLAME_TIP = 0xFFFFE890.toInt()
        private const val NIGHT_EDGE = 0xFF101424.toInt()
        private val PUDDLE = intArrayOf(0xFF7CB4F0.toInt(), 0xFF4C7CB8.toInt(), 0xFF345C94.toInt())
        private val SNORES = intArrayOf(0xFF7888B8.toInt(), 0xFFA8B8E0.toInt(), 0xFFE0E8FF.toInt())
        private val STARS = intArrayOf(0xFF8890B0.toInt(), 0xFFD8E0FF.toInt(), 0xFF50587A.toInt())
        private val LEAVES = intArrayOf(0xFF74B84E.toInt(), 0xFFE8A040.toInt(), 0xFF3C8F4E.toInt())

        fun window(x: Int, y: Int) = x in CLOCK.x until CLOCK.right && (y in CLOCK.y until CLOCK.bottom || y in DATE.y until DATE.bottom)

        fun mix(a: Int, b: Int, t: Float): Int {
            fun part(shift: Int): Int {
                val from = a shr shift and 0xFF
                return (from + ((b shr shift and 0xFF) - from) * t).roundToInt()
            }
            return 0xFF000000.toInt() or (part(16) shl 16) or (part(8) shl 8) or part(0)
        }

        fun disc(cx: Int, cy: Int, r: Float, dot: (Int, Int) -> Unit) {
            val reach = r.toInt() + 1
            for (y in cy - reach..cy + reach) for (x in cx - reach..cx + reach) if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r + 0.3f) dot(x, y)
        }

        fun suitcaseAt(scene: SceneData, look: SceneLook): Int? {
            if (!look.suitcase) return null
            val boxes = if (look.boxes) SceneGround.free(scene, SceneProps.BOXES.w, SceneProps.BOXES.h, emptyList()) else null
            return SceneGround.free(scene, SceneProps.SUITCASE.w, SceneProps.SUITCASE.h, listOfNotNull(boxes?.let { it..it + SceneProps.BOXES.w }))
        }

        fun windows(cells: IntArray, scene: SceneData, look: SceneLook, time: String?, date: String?) {
            val night = look.light == SceneLight.NIGHT || look.candle
            val c = scene.clock
            fill(cells, CLOCK, if (night) c.nightPaper else c.paper)
            fill(cells, DATE, if (night) c.nightPaper else c.datePaper)
            time?.let { SceneDigits.write(cells, it, CLOCK, 3, if (night) c.nightInk else c.ink) }
            date?.let { SceneDigits.write(cells, it, DATE, 1, if (night) c.nightInk else c.dateInk) }
            look.next?.let { SceneDigits.hang(cells, it, mix(if (night) c.nightPaper else c.datePaper, if (night) c.nightInk else c.dateInk), if (night) c.nightPaper else c.datePaper,
                if (night) c.nightInk else c.dateInk, if (night) c.nightInk else c.dateInk) }
        }

        private fun mix(a: Int, b: Int): Int = listOf(16, 8, 0).fold(0xFF) { out, s -> (out shl 8) or (((a shr s) and 0xFF) + ((b shr s) and 0xFF)) / 2 }

        private fun fill(cells: IntArray, box: Box, color: Int) {
            for (y in box.y until box.bottom) java.util.Arrays.fill(cells, y * WIDTH + box.x, y * WIDTH + box.right, color)
        }
    }
}
