package app.olauncher.ui

/** Pixel icons (an 11x11 [StatIcons] grid) for the Days list and the Day row: a calendar, and the mood faces */
object DayIcons {

    private fun icon(vararg rows: String) = rows.joinToString("\n")

    /** The Day row and the Days list's title */
    val CALENDAR = icon(
        "..X.....X..",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        "X.........X",
        "X.X.X.X.X.X",
        "X.........X",
        "X.X.X.X.X.X",
        "X.........X",
        "X.X.X.X...X",
        "X.........X",
        "XXXXXXXXXXX",
    )

    /** A day without a check-in: a small ring */
    val NO_FACE = icon(
        "...........",
        "...........",
        "...........",
        "....XXX....",
        "...X...X...",
        "...X...X...",
        "...X...X...",
        "....XXX....",
        "...........",
        "...........",
        "...........",
    )

    /** The check-in's mood faces, 0 (happy) to 4 (sad), like [PixelFaceView]'s */
    val FACES: List<String> = listOf(
        // Row 6, 7 and 8 inside the outline: the mouth
        listOf("X.X.....X.X", "X..X...X..X", ".X..XXX..X."),
        listOf("X.........X", "X..X...X..X", ".X..XXX..X."),
        listOf("X.........X", "X..XXXXX..X", ".X.......X."),
        listOf("X.........X", "X...XXX...X", ".X.X...X.X."),
        listOf("X...XXX...X", "X..X...X..X", ".XX.....XX."),
    ).map { mouth ->
        icon(
            "...XXXXX...",
            ".XX.....XX.",
            ".X.......X.",
            "X..X...X..X",
            "X..X...X..X",
            "X.........X",
            mouth[0], mouth[1], mouth[2],
            ".XX.....XX.",
            "...XXXXX...",
        )
    }

    /** The face for [mood] (0-4), or [NO_FACE] when there's none */
    fun face(mood: Int?): String = mood?.let { FACES[it.coerceIn(0, 4)] } ?: NO_FACE
}
