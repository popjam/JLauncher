package app.olauncher.helper

import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class Sky(val id: String) {
    SUNNY("sunny"), UV("uv"), HOT("hot"), PARTLY("partly"), CLOUDY("cloudy"), FOG("fog"), LIGHT_RAIN("lightRain"), HEAVY_RAIN("heavyRain"),
    STORM("storm"), WINDY("windy"), FROSTY("frosty"), SNOW("snow"), CLEAR_NIGHT("clearNight"), CLOUDY_NIGHT("cloudyNight"), RAINY_NIGHT("rainyNight")
}

object Skies {

    data class Limits(val hot: Int = 35, val frosty: Int = 2, val windy: Int = 40)

    const val OLD_MS = 4L * 60 * 60 * 1000
    private const val UV_VERY_HIGH = 8
    private const val KM_PER_MILE = 1.609344

    fun pick(code: Int, celsius: Double, uv: Int, windKmh: Double, day: Boolean, limits: Limits): Sky {
        val light = code in 51..57 || code == 61 || code == 66 || code == 80
        val heavy = code == 63 || code == 65 || code == 67 || code == 81 || code == 82
        return when {
            code in 95..99 -> Sky.STORM
            code in 71..77 || code == 85 || code == 86 -> Sky.SNOW
            !day && (light || heavy) -> Sky.RAINY_NIGHT
            !day -> if (code == 0 || code == 1) Sky.CLEAR_NIGHT else Sky.CLOUDY_NIGHT
            heavy -> Sky.HEAVY_RAIN
            light -> Sky.LIGHT_RAIN
            code == 45 || code == 48 -> Sky.FOG
            celsius >= limits.hot -> Sky.HOT
            celsius <= limits.frosty -> Sky.FROSTY
            windKmh >= limits.windy -> Sky.WINDY
            uv >= UV_VERY_HIGH && code in 0..2 -> Sky.UV
            code == 0 || code == 1 -> Sky.SUNNY
            code == 2 -> Sky.PARTLY
            else -> Sky.CLOUDY
        }
    }

    fun now(forecast: Weather.Forecast?, nowMs: Long, at: LocalDateTime, limits: Limits): Sky? {
        forecast ?: return null
        if (nowMs - forecast.fetchedAt !in 0..OLD_MS) return null
        val start = at.truncatedTo(ChronoUnit.HOURS)
        val hour = forecast.hours.firstOrNull { it.time == start } ?: return null
        val today = forecast.days.firstOrNull { it.date == at.toLocalDate() }
        val rise = today?.sunrise
        val set = today?.sunset
        val day = if (rise != null && set != null && rise < set) at.toLocalTime() >= rise && at.toLocalTime() < set else hour.isDay
        val celsius = if (forecast.fahrenheit) (hour.temp - 32) / 1.8 else hour.temp.toDouble()
        val wind = if (forecast.fahrenheit) hour.wind * KM_PER_MILE else hour.wind.toDouble()
        return pick(hour.code, celsius, hour.uv, wind, day, limits)
    }
}

object SkyArt {

    const val SCENE = 36
    const val PAD = 2
    const val SIZE = SCENE + 2 * PAD
    const val AVATAR = 24
    const val AVATAR_AT = PAD + (SCENE - AVATAR) / 2
    const val EDGE_AT = 2
    const val EDGE_SIZE = AVATAR + 2 * EDGE_AT
    const val DARK_EDGE = 0x80080A12.toInt()
    const val LIGHT_EDGE = 0x80EBF0FF.toInt()
    private const val LOW_CONTRAST = 1.5

    fun pixels(sky: Sky, radius: Float = SCENE / 2f): IntArray = Scene(bands(sky)).also { draw(it, sky, radius) }.pixels()

    fun edge(figure: IntArray, color: Int): IntArray {
        val out = IntArray(EDGE_SIZE * EDGE_SIZE)
        for (y in 0 until EDGE_SIZE) for (x in 0 until EDGE_SIZE) {
            if (filled(figure, x - EDGE_AT, y - EDGE_AT)) continue
            if ((-1..1).any { b -> (-1..1).any { a -> filled(figure, x - EDGE_AT + a, y - EDGE_AT + b) } }) out[y * EDGE_SIZE + x] = color
        }
        return out
    }

    fun edgeColor(figure: IntArray, sky: IntArray): Int {
        val mean = DoubleArray(3) { c -> sky.sumOf { ((it shr (16 - 8 * c)) and 0xFF).toDouble() } / sky.size }
        val edge = luminance(mean[0] / 2 + 4, mean[1] / 2 + 5, mean[2] / 2 + 9)
        var rim = 0
        var lost = 0
        for (y in 0 until AVATAR) for (x in 0 until AVATAR) {
            if (!filled(figure, x, y) || (-1..1).all { b -> (-1..1).all { a -> filled(figure, x + a, y + b) } }) continue
            val p = figure[y * AVATAR + x]
            val own = luminance(((p shr 16) and 0xFF).toDouble(), ((p shr 8) and 0xFF).toDouble(), (p and 0xFF).toDouble())
            rim++
            if ((maxOf(own, edge) + 0.05) / (minOf(own, edge) + 0.05) < LOW_CONTRAST) lost++
        }
        return if (lost * 2 > rim) LIGHT_EDGE else DARK_EDGE
    }

    private fun filled(figure: IntArray, x: Int, y: Int) = x in 0 until AVATAR && y in 0 until AVATAR && figure[y * AVATAR + x] != 0

    private fun luminance(r: Double, g: Double, b: Double): Double {
        fun part(v: Double) = (v / 255).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * part(r) + 0.7152 * part(g) + 0.0722 * part(b)
    }

    private fun bands(sky: Sky): IntArray = when (sky) {
        Sky.SUNNY -> intArrayOf(0x2B7FC4, 0x3A90D0, 0x4DA2DA, 0x66B4E2)
        Sky.UV -> intArrayOf(0x6A2FA8, 0x8A3BB4, 0xAE4CB8, 0xCE66B6)
        Sky.HOT -> intArrayOf(0xB4381E, 0xCC4C20, 0xE06424, 0xEE8030, 0xF69C44)
        Sky.PARTLY -> intArrayOf(0x3A83BC, 0x4A92C8, 0x5EA3D2, 0x76B4DA)
        Sky.CLOUDY -> intArrayOf(0x5E6C7C, 0x69788A, 0x758596, 0x8291A2)
        Sky.FOG -> intArrayOf(0x7C858C, 0x868F96)
        Sky.LIGHT_RAIN -> intArrayOf(0x4A6078, 0x547087, 0x5F7D94, 0x6C8AA0)
        Sky.HEAVY_RAIN -> intArrayOf(0x22344A, 0x28405A, 0x2F4B68, 0x375674)
        Sky.STORM -> intArrayOf(0x241C3E, 0x2E244C, 0x392E5A, 0x443868)
        Sky.WINDY -> intArrayOf(0x2F7C84, 0x3A8A90, 0x48999C, 0x59A8A8)
        Sky.FROSTY -> intArrayOf(0x5C9CC4, 0x74B0D2, 0x8CC2DE, 0xA4D2E8)
        Sky.SNOW -> intArrayOf(0x6B7C96, 0x7788A2, 0x8495AE, 0x92A3BA)
        Sky.CLEAR_NIGHT -> intArrayOf(0x0C1236, 0x101842, 0x15204E, 0x1B2A5C)
        Sky.CLOUDY_NIGHT -> intArrayOf(0x161B33, 0x1B213C, 0x212845, 0x28304E)
        Sky.RAINY_NIGHT -> intArrayOf(0x0B1128, 0x0F1732, 0x141E3C, 0x192646)
    }

    private fun draw(s: Scene, sky: Sky, radius: Float) = when (sky) {
        Sky.SUNNY -> s.sun(7.0, 11.0, 3.0, 0xFFD84A, 0xFFF0A0, 1.6, 0.35)
        Sky.UV -> s.sun(7.0, 11.0, 3.6, 0xFFF6C8, 0xFF9BE8, 2.2, 0.55)
        Sky.HOT -> s.sun(7.0, 11.0, 3.8, 0xFFE27A, 0xFFB648, 2.2, 0.5)
        Sky.PARTLY -> {
            s.sun(8.0, 8.5, 3.0, 0xFFD84A, 0xFFF0A0, 1.2, 0.35)
            s.shape(SMALL_CLOUD, 2, 10, 0xEEF3F8, 0xBCCBDA)
        }
        Sky.CLOUDY -> {
            s.shape(SMALL_CLOUD, 2, 9, 0xC6D0DA, 0xA0AEBC)
            s.shape(SMALL_CLOUD, 24, 6, 0xA9B6C3, 0x8E9DAC)
        }
        Sky.FOG -> for (y in 3 until SCENE step 6) for (x in -PAD until SCENE + PAD) {
            s.dot(x, y, FOG, 0.6)
            s.dot(x + 1, y + 1, FOG, if ((Math.floorDiv(x, 7) + y) % 3 != 0) 0.6 else 0.1)
            s.dot(x, y + 2, FOG, 0.25)
        }
        Sky.LIGHT_RAIN -> {
            s.rain(8, 9, 2, 0xBFE4FA, 0.6, top = 15)
            s.shape(SMALL_CLOUD, 2, 9, 0xBFCBD7, 0x94A5B6)
        }
        Sky.HEAVY_RAIN -> s.rain(6, 7, 4, 0x8CC8F0, 0.42, slant = true)
        Sky.STORM -> {
            s.shape(BIG_CLOUD, -4, 3, 0x5A5078, 0x453C64)
            s.shape(BIG_CLOUD, 20, 3, 0x5A5078, 0x453C64)
            s.shape(BOLT, 3, 9, 0xFFE25A)
        }
        Sky.WINDY -> {
            s.streak(3, 12, 5, curl = true)
            s.streak(1, 16, 6)
            s.streak(25, 11, 6, curl = true)
            s.streak(28, 20, 7)
        }
        Sky.FROSTY -> s.frost(radius)
        Sky.SNOW -> FLAKES.forEach { (x, y) -> s.dot(x, y, 0xFFFFFF) }
        Sky.CLEAR_NIGHT -> {
            s.shape(MOON, 4, 8, MOONLIGHT)
            STARS.forEach { (x, y) -> s.dot(x, y, 0xC8D4FF, 0.7) }
        }
        Sky.CLOUDY_NIGHT -> {
            s.shape(MOON, 4, 5, MOONLIGHT)
            s.shape(SMALL_CLOUD, 2, 10, 0x59648A, 0x414B70)
        }
        Sky.RAINY_NIGHT -> {
            s.rain(6, 7, 3, 0x5F9BD8, 0.7, top = 13)
            s.shape(SMALL_CLOUD, 2, 9, 0x4A5680, 0x364166)
        }
    }

    private class Scene(bands: IntArray) {
        private val cells = Array(SIZE * SIZE) { i ->
            val y = (i / SIZE - PAD).coerceIn(0, SCENE - 1)
            channels(bands[y * bands.size / SCENE])
        }

        private fun channels(color: Int) = doubleArrayOf(((color shr 16) and 0xFF).toDouble(), ((color shr 8) and 0xFF).toDouble(), (color and 0xFF).toDouble())

        fun dot(x: Int, y: Int, color: Int, alpha: Double = 1.0) {
            if (x + PAD !in 0 until SIZE || y + PAD !in 0 until SIZE) return
            val cell = cells[(y + PAD) * SIZE + x + PAD]
            val to = channels(color)
            for (c in 0..2) cell[c] += (to[c] - cell[c]) * alpha
        }

        fun sun(cx: Double, cy: Double, r: Double, color: Int, glow: Int, wider: Double, alpha: Double) {
            disc(cx, cy, r + wider, glow, alpha)
            disc(cx, cy, r, color, 1.0)
        }

        private fun disc(cx: Double, cy: Double, r: Double, color: Int, alpha: Double) {
            for (y in -PAD until SCENE + PAD) for (x in -PAD until SCENE + PAD) {
                val dx = x + 0.5 - cx
                val dy = y + 0.5 - cy
                if (dx * dx + dy * dy <= r * r) dot(x, y, color, alpha)
            }
        }

        fun shape(rows: List<String>, x: Int, y: Int, color: Int, shade: Int = color) = rows.forEachIndexed { j, row ->
            row.forEachIndexed { i, c -> if (c != '.') dot(x + i, y + j, if (c == '#') color else shade) }
        }

        fun rain(dx: Int, dy: Int, length: Int, color: Int, alpha: Double, slant: Boolean = false, top: Int = 0) {
            for ((row, y) in (top until SCENE step dy).withIndex()) for (x in row * (dx / 2 + 1) % dx until SCENE step dx)
                for (i in 0 until length) if (y + i < SCENE) dot(if (slant) x - i / 2 else x, y + i, color, alpha)
        }

        fun streak(x: Int, y: Int, length: Int, curl: Boolean = false) {
            for (i in 0 until length) dot(x + i, y, WIND, 0.75)
            if (curl) listOf(length to -1, length to -2, length - 1 to -3, length - 2 to -3).forEach { (i, j) -> dot(x + i, y + j, WIND, 0.75) }
        }

        fun frost(radius: Float) {
            for (y in -PAD until SCENE + PAD) for (x in -PAD until SCENE + PAD) {
                val dx = x + 0.5 - SCENE / 2
                val dy = y + 0.5 - SCENE / 2
                val far = sqrt(dx * dx + dy * dy)
                val rough = (Math.floorMod(x * 7 + y * 13, 5) + Math.floorMod((x * 3) xor (y * 5), 3)) / 6.0
                if (far > radius - 2.1 - rough * 1.2) dot(x, y, FROST, 0.8)
                else if (far > radius - 3.6 - rough) dot(x, y, FROST, 0.35)
            }
        }

        fun pixels() = IntArray(SIZE * SIZE) { i ->
            val c = cells[i]
            (0xFF shl 24) or (c[0].roundToInt() shl 16) or (c[1].roundToInt() shl 8) or c[2].roundToInt()
        }
    }

    private const val FOG = 0xD8DEE2
    private const val WIND = 0xE6FAF6
    private const val FROST = 0xF2FBFF
    private const val MOONLIGHT = 0xF4EBC4
    private val FLAKES = listOf(5 to 9, 10 to 5, 8 to 15, 4 to 19, 25 to 6, 29 to 11, 26 to 16, 31 to 19)
    private val STARS = listOf(25 to 7, 29 to 14, 5 to 20)
    private val SMALL_CLOUD = listOf("...###...", ".######..", "#########", ".ooooooo.")
    private val BIG_CLOUD = listOf("......####........", "..##.#######.##...", ".################.", "##################", "##################", ".oooooooooooooooo.")
    private val MOON = listOf("..###..", ".###...", "###....", "###....", "###....", "####..#", ".######", "..####.")
    private val BOLT = listOf("...##", "..##.", ".##..", "####.", "..##.", ".##..", ".#...", "#....")
}
