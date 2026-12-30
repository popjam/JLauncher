package app.olauncher.scene

import app.olauncher.t3.BubbleFont

object SceneDigits {

    fun width(text: String, k: Int = 1) = BubbleFont.width(text) * k

    fun date(weekday: String, day: Int, month: String, battery: Int?): String {
        val start = weekday.trimEnd('.').uppercase()
        val end = battery?.let { " $it%" }.orEmpty()
        val room = SceneData.DATE.w - 2
        return listOf("$start $day ${month.trimEnd('.').uppercase()}$end", "$start $day$end", "$day$end").first { width(it) <= room || it == "$day$end" }
    }

    private const val BELL = "...X... ..XXX.. .XXXXX. .XXXXX. .XXXXX. XXXXXXX ...X..."
    private const val BELL_ROOM = 10
    private const val PLATE_TOP = 71

    fun plate(text: String): Box {
        val w = (width(text) + BELL_ROOM + 6).coerceAtMost(SceneData.DATE.w)
        return Box(SceneData.DATE.x + (SceneData.DATE.w - w) / 2, PLATE_TOP, w, SceneData.DATE.h + 1)
    }

    fun hang(cells: IntArray, text: String, frame: Int, paper: Int, ink: Int, bell: Int) {
        val box = plate(text)
        fun dot(x: Int, y: Int, color: Int) {
            cells[y * SceneData.WIDTH + x] = color
        }
        for (x in listOf(box.x + 4, box.right - 5)) for (y in SceneData.DATE.bottom + 3 until box.y) dot(x, y, frame)
        for (y in box.y until box.bottom) for (x in box.x until box.right) {
            val edge = y == box.y || y == box.bottom - 1 || x == box.x || x == box.right - 1
            dot(x, y, if (edge) frame else paper)
        }
        BELL.split(' ').forEachIndexed { y, row -> row.forEachIndexed { x, c -> if (c == 'X') dot(box.x + 3 + x, box.y + 3 + y, bell) } }
        write(cells, text, Box(box.x + 3 + BELL_ROOM, box.y, box.w - BELL_ROOM - 6, box.h), 1, ink)
    }

    fun write(cells: IntArray, text: String, box: Box, k: Int, color: Int) {
        val x = box.x + (box.w - width(text, k)) / 2
        val y = box.y + (box.h - BubbleFont.CAPS * k + 1) / 2
        BubbleFont.draw(text, 0, 0) { i, j ->
            for (b in 0 until k) for (a in 0 until k) {
                val px = x + i * k + a
                val py = y + j * k + b
                if (px in box.x until box.right && py in box.y until box.bottom) cells[py * SceneData.WIDTH + px] = color
            }
        }
    }
}
