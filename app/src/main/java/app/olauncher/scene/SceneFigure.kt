package app.olauncher.scene

import app.olauncher.helper.Sky
import kotlin.math.sqrt

data class FigureDress(val umbrella: Boolean = false, val scarf: Boolean = false, val hat: Boolean = false, val sign: SceneProps.Sign? = null, val present: Boolean = false) {

    companion object {
        fun of(sky: Sky?, inside: Boolean, special: Boolean, sign: SceneProps.Sign?) = FigureDress(
            umbrella = !inside && sky in setOf(Sky.LIGHT_RAIN, Sky.HEAVY_RAIN, Sky.STORM, Sky.RAINY_NIGHT),
            scarf = !inside && sky in setOf(Sky.SNOW, Sky.FROSTY), hat = special, sign = sign)
    }
}

object SceneFigure {

    const val WIDTH = 48
    const val HEIGHT = 66
    const val BODY = 24
    const val LEFT = (WIDTH - BODY) / 2
    const val TOP = HEIGHT - BODY
    private const val EDGE = 0xFF0A0A10.toInt()
    private val UMBRELLA = intArrayOf(0x6C1C30, 0xB83440, 0xE8604C, 0xFF9468)

    fun ink(body: IntArray): Box {
        var left = BODY
        var right = 0
        var top = BODY
        for (y in 0 until BODY) for (x in 0 until BODY) if (body[y * BODY + x] != 0) {
            left = minOf(left, x)
            right = maxOf(right, x + 1)
            top = minOf(top, y)
        }
        return if (left >= right) Box(0, 0, BODY, BODY) else Box(left, top, right - left, BODY - top)
    }

    private fun lift(body: IntArray): Int {
        for (y in BODY - 1 downTo 0) for (x in 0 until BODY) if (body[y * BODY + x] != 0) return BODY - 1 - y
        return 0
    }

    fun top(body: IntArray, dress: FigureDress): Int {
        val ink = ink(body)
        val head = TOP + ink.y + lift(body)
        return when {
            dress.umbrella -> head - 13
            dress.hat -> head - 9
            else -> head
        }.coerceAtLeast(0)
    }

    fun draw(body: IntArray, dress: FigureDress, left: Boolean): IntArray {
        val cells = IntArray(WIDTH * HEIGHT)
        fun put(x: Int, y: Int, c: Int) {
            if (x in 0 until WIDTH && y in 0 until HEIGHT) cells[y * WIDTH + x] = 0xFF000000.toInt() or c
        }
        val low = lift(body)
        fun own(x: Int, y: Int) = if (x in 0 until BODY && y in 0 until BODY) body[y * BODY + if (left) BODY - 1 - x else x] else 0
        for (y in 0 until BODY) for (x in 0 until BODY) {
            val c = own(x, y)
            if (c != 0) put(LEFT + x, TOP + y + low, c)
            else if ((-1..1).any { a -> own(x + a, y) != 0 } || own(x, y + 1) != 0) put(LEFT + x, TOP + y + low, EDGE)
        }
        val ink = ink(body)
        val head = TOP + ink.y + low
        val middle = WIDTH / 2
        if (dress.scarf) {
            val row = 14
            val xs = (0 until BODY).filter { own(it, row) != 0 }
            if (xs.isNotEmpty()) {
                for (x in xs.first()..xs.last()) for (j in 0..3) put(LEFT + x, TOP + row + low + j, if (j == 0) 0xFF8468 else 0xD83C48)
                for (j in 0..5) for (i in 0..3) put(LEFT + xs.last() - 4 + i, TOP + row + 3 + low + j, 0xB82C3C)
            }
        }
        if (dress.hat) for (j in 0 until 9) for (i in -(j / 2)..(j / 2)) put(middle + i, head - 8 + j, if (j < 2) 0xFFFFFF else if (j == 8) 0xFFFFFF else 0xD83440)
        if (dress.umbrella) {
            for (q in -15..15) {
                val high = (10 * sqrt(1 - (q / 15.5) * (q / 15.5))).toInt()
                for (j in 0 until high) put(middle + q, head - 3 - j, UMBRELLA[((q + 15) / 8).coerceIn(0, 3).let { 3 - it }].let { if (q % 8 == 0) 0x8C2838 else it })
            }
            for (y in head - 2 until HEIGHT - 10) put(middle + 13, y, 0xDCA85C)
        }
        dress.sign?.pic?.let { sign ->
            val y = (top(body, dress) - sign.h - 1).coerceAtLeast(0)
            for (j in 0 until sign.h) for (i in 0 until sign.w) sign.at(i, j).let { if (it != 0) put(middle - sign.w / 2 + i, y + j, it) }
        }
        return cells
    }

    fun creature(pic: Pic, size: Float, left: Boolean, over: SceneProps.Sign?, asleep: Boolean): Pic {
        val body = pic.scaled(size).let { if (left) it.flipped() else it }
        val head = over?.pic
        val wide = maxOf(body.w, head?.w ?: 0, if (asleep) body.w + 10 else 0)
        val extra = head?.let { it.h + 1 } ?: if (asleep) 9 else 0
        val high = body.h + extra
        val cells = IntArray(wide * high)
        fun put(x: Int, y: Int, c: Int) {
            if (c != 0 && x in 0 until wide && y in 0 until high) cells[y * wide + x] = c
        }
        val x0 = if (asleep) 0 else (wide - body.w) / 2
        for (j in 0 until body.h) for (i in 0 until body.w) put(x0 + i, extra + j, body.at(i, j).let { if (asleep && it != 0) ScenePaint.mix(it, 0x30344C, 0.35f) else it })
        head?.let { for (j in 0 until it.h) for (i in 0 until it.w) put((wide - it.w) / 2 + i, j, it.at(i, j)) }
        if (asleep) listOf(Triple(body.w - 1, 6, 3), Triple(body.w + 4, 0, 4)).forEach { (x, y, s) ->
            fun z(dot: (Int, Int) -> Unit) = (0 until s).forEach {
                dot(x + it, y)
                dot(x + it, y + s - 1)
                dot(x + s - 1 - it, y + it)
            }
            z { i, j -> for (q in -1..1) for (p in -1..1) put(i + p, j + q, 0xFF101424.toInt()) }
            z { i, j -> put(i, j, 0xFFC0CCF0.toInt()) }
        }
        return Pic(0, 0, wide, high, cells)
    }
}
