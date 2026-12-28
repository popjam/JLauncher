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
