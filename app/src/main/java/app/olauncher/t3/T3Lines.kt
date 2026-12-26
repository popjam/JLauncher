package app.olauncher.t3

object T3Lines {

    fun snap(y: Int, top: Int, bottom: Int, end: Int): Int = when {
        y >= end -> maxOf(end, 0)
        y - top < bottom - y -> top
        else -> minOf(bottom, end)
    }

    fun showing(y: Int, bottom: Int, room: Int, cursorTop: Int, cursorBottom: Int): Int =
        if (cursorBottom > y + room && cursorTop >= bottom) bottom else y
}
