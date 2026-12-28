package app.olauncher.scene

object SceneProps {

    private fun grid(w: Int, h: Int, draw: ((Int, Int, Int, Int, Int) -> Unit) -> Unit): Pic {
        val cells = IntArray(w * h)
        draw { x, y, wide, high, color ->
            for (j in y until y + high) for (i in x until x + wide) if (i in 0 until w && j in 0 until h) cells[j * w + i] = 0xFF000000.toInt() or color
        }
        return Pic(0, 0, w, h, cells)
    }

    val SUITCASE = grid(12, 14) { r ->
        r(0, 4, 12, 10, 0x8C4A2C)
        r(0, 4, 12, 1, 0xD8885C)
        r(3, 1, 1, 3, 0xDCA85C)
        r(8, 1, 1, 3, 0xDCA85C)
        r(3, 1, 6, 1, 0xDCA85C)
        r(2, 4, 1, 10, 0xFFD860)
        r(9, 4, 1, 10, 0xFFD860)
    }

    val BOXES = grid(34, 24) { r ->
        fun box(x: Int, bottom: Int, w: Int, h: Int) {
            r(x, bottom - h, w, h, 0xB07C48)
            r(x, bottom - h, w, 1, 0xE0B47C)
            r(x + w / 2 - 1, bottom - h, 3, h, 0xE8D0A0)
            r(x + w - 1, bottom - h, 1, h, 0x74502C)
        }
        box(0, 24, 18, 14)
        box(20, 24, 14, 11)
        box(3, 10, 13, 10)
    }

    val PRESENT = grid(14, 14) { r ->
        r(0, 3, 14, 11, 0xE8604C)
        r(0, 3, 14, 1, 0xFF9468)
        r(6, 3, 2, 11, 0xFFE9A0)
        r(3, 0, 3, 3, 0xFFE9A0)
        r(8, 0, 3, 3, 0xFFE9A0)
    }

    private val EDGE = 0xFF1B1838.toInt()
    private val PAPER = 0xFFFFFBE3.toInt()

    enum class Sign(val color: Int, val rows: List<String>) {
        LETTER(0xFF3C5CB8.toInt(), listOf("XXXXXXXXXXXXXXX", "XX...........XX", "X.X.........X.X", "X..X.......X..X", "X...X.....X...X", "X....X...X....X", "X.....X.X.....X", "X......X......X",
            "X.............X", "XXXXXXXXXXXXXXX")),
        ASKS(0xFF9A4A00.toInt(), listOf(".XXXX.", "XX..XX", "....XX", "...XX.", "..XX..", "......", "..XX..")),
        FAILED(0xFFB81C10.toInt(), listOf("XX", "XX", "XX", "XX", "..", "XX", "XX"));

        val pic: Pic by lazy {
            val wide = maxOf(rows[0].length + 8, 13)
            val body = rows.size + 7
            val cells = IntArray(wide * (body + 4))
            fun dot(x: Int, y: Int, c: Int) {
                if (x in 0 until wide && y in 0 until body + 4) cells[y * wide + x] = c
            }
            for (y in 0 until body) for (x in 0 until wide) {
                val side = x == 0 || x == wide - 1
                val end = y == 0 || y == body - 1
                if (!(side && end)) dot(x, y, if (side || end) EDGE else PAPER)
            }
            val middle = wide / 2
            for (j in 0 until 4) for (x in -(3 - j)..(3 - j)) dot(middle + x, body - 1 + j, if (x == -(3 - j) || x == 3 - j) EDGE else PAPER)
            val left = (wide - rows[0].length) / 2
            rows.forEachIndexed { j, row -> row.forEachIndexed { i, on -> if (on == 'X') dot(left + i, 3 + j, color) } }
            Pic(0, 0, wide, body + 4, cells)
        }
    }
}

object SceneGround {

    private const val STEP = 4
    private const val DOOR = 30

    private fun busy(scene: SceneData, x: Int, w: Int, h: Int): Int {
        var filled = 0
        for (j in SceneData.GROUND - h until SceneData.GROUND - 5) for (i in x until x + w) if (scene.back.at(i, j) != 0) filled++
        fun over(pic: Pic, weight: Int) {
            if (pic.empty || pic.y + pic.h < SceneData.GROUND - h) return
            val shared = minOf(x + w, pic.x + pic.w) - maxOf(x, pic.x)
            if (shared > 0) filled += shared * weight
        }
        over(scene.open, DOOR)
        over(scene.closed, DOOR)
        over(scene.awake, DOOR)
        over(scene.money[0], 6)
        over(scene.screen[0], 6)
        over(scene.work, 5)
        over(scene.music, 5)
        over(scene.alarm, 5)
        return filled
    }

    fun free(scene: SceneData, w: Int, h: Int, taken: List<IntRange>): Int? = spots(scene, listOf(w to h), taken).firstOrNull()

    fun spots(scene: SceneData, sizes: List<Pair<Int, Int>>, taken: List<IntRange>, seed: Int = 0): List<Int> {
        val used = ArrayList(taken)
        return sizes.mapIndexed { n, (w, h) ->
            val from = 2
            val to = SceneData.WIDTH - w - 2
            val best = (from..to step STEP).minByOrNull { x ->
                val crowd = used.sumOf { maxOf(0, minOf(x + w + 3, it.last + 1) - maxOf(x - 3, it.first)) }
                busy(scene, x, w, h) + crowd * 60 + Math.floorMod(x * 31 + (seed + n) * 57, 40)
            } ?: from
            used += best until best + w
            best
        }
    }
}
