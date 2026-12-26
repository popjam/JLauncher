package app.olauncher.ui

/**
 * The project folders' pixel icons ([ProjectFolders]), 11 by 11 like [StatIcons] (drawn with
 * [StatIcons.drawable]): one per kind of folder, plus the list search box's magnifier and the Sign in
 * row's key.
 */
internal object FolderIcons {

    private fun icon(vararg rows: String) = rows.joinToString("\n")

    /** Appointments, Upcoming */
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
        "XXXXXXXXXXX",
        "...........",
    )

    /** Past: a clock turning back */
    val HISTORY = icon(
        "...XXXXX...",
        "..X.....X..",
        ".X...X...X.",
        "X....X....X",
        "X....X....X",
        "X....XXX..X",
        "X.........X",
        "XX.......X.",
        "XXX.....X..",
        "...XXXXX...",
        "...........",
    )

    /** Cancelled: a calendar crossed out */
    val CANCELLED = icon(
        "..X.....X..",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        "X.........X",
        "X..X...X..X",
        "X...X.X...X",
        "X....X....X",
        "X...X.X...X",
        "X..X...X..X",
        "XXXXXXXXXXX",
        "...........",
    )

    /** Availability, Schedule */
    val CLOCK = icon(
        "...XXXXX...",
        "..X.....X..",
        ".X...X...X.",
        "X....X....X",
        "X....X....X",
        "X....XXX..X",
        "X.........X",
        ".X.......X.",
        "..X.....X..",
        "...XXXXX...",
        "...........",
    )

    /** Vouchers */
    val TICKET = icon(
        "...........",
        "XXXXXXXXXXX",
        "X...X.....X",
        "X.........X",
        ".X..X....X.",
        "..X......X.",
        ".X..X....X.",
        "X.........X",
        "X...X.....X",
        "XXXXXXXXXXX",
        "...........",
    )

    /** Takings: a stack of coins */
    val COINS = icon(
        "...........",
        "...XXXXX...",
        ".XX.....XX.",
        ".X.XXXXX.X.",
        ".XX.....XX.",
        ".X.XXXXX.X.",
        ".XX.....XX.",
        ".X.XXXXX.X.",
        ".XX.....XX.",
        "...XXXXX...",
        "...........",
    )

    /** Website */
    val GLOBE = icon(
        "...XXXXX...",
        "..X..X..X..",
        ".X..X.X..X.",
        "XXXXXXXXXXX",
        "X..X...X..X",
        "X..X...X..X",
        "X..X...X..X",
        "XXXXXXXXXXX",
        ".X..X.X..X.",
        "..X..X..X..",
        "...XXXXX...",
    )

    /** Sign in */
    val KEY = icon(
        "...........",
        ".XXX.......",
        "X...X......",
        "X...XXXXXXX",
        "X...X...X.X",
        ".XXX....X.X",
        "...........",
        "...........",
        "...........",
        "...........",
        "...........",
    ).let { shift(it, 2) }

    /** Play (Meowfia), Run now */
    val OPENS = icon(
        "...........",
        "....X......",
        "....XX.....",
        ".....XX....",
        "......XX...",
        ".......XX..",
        "......XX...",
        ".....XX....",
        "....XX.....",
        "....X......",
        "...........",
    )

    val PLAY = icon(
        "...........",
        "..X........",
        "..XX.......",
        "..XXX......",
        "..XXXX.....",
        "..XXXXX....",
        "..XXXX.....",
        "..XXX......",
        "..XX.......",
        "..X........",
        "...........",
    )

    /** Lab */
    val FLASK = icon(
        "...XXXXX...",
        "....X.X....",
        "....X.X....",
        "....X.X....",
        "...X...X...",
        "..X.....X..",
        ".X.XXXXX.X.",
        "X.XXXXXXX.X",
        "X.XXXXXXX.X",
        ".XXXXXXXXX.",
        "...........",
    )

    /** A plain list: Changes, Updates */
    val LIST = icon(
        "...........",
        "XX.XXXXXXXX",
        "XX.XXXXXXXX",
        "...........",
        "XX.XXXXXXXX",
        "XX.XXXXXXXX",
        "...........",
        "XX.XXXXXXXX",
        "XX.XXXXXXXX",
        "...........",
        "...........",
    )

    /** The search box */
    val SEARCH = icon(
        "...........",
        ".XXXX......",
        "X....X.....",
        "X....X.....",
        "X....X.....",
        "X....X.....",
        ".XXXXXX....",
        "......XX...",
        ".......XX..",
        "........XX.",
        "...........",
    )

    /** Subreddits: speech bubbles */
    val BUBBLES = icon(
        "...........",
        "XXXXXXX....",
        "X.....X....",
        "X.....XXXXX",
        "X.....X...X",
        "XXXXXXX...X",
        ".X....X...X",
        "......XXXXX",
        "........X..",
        "...........",
        "...........",
    )

    /** Daily: one bar */
    val DAILY = icon(
        "...........",
        "....XXX....",
        "...XXXX....",
        "....XXX....",
        "....XXX....",
        "....XXX....",
        "....XXX....",
        "....XXX....",
        "...XXXXX...",
        "...........",
        "...........",
    )

    /** Weekly: seven dots */
    val WEEKLY = icon(
        "...........",
        "XXXXXXXXXXX",
        "X.........X",
        "X.X.X.X.X.X",
        "X.........X",
        "X.X.X.....X",
        "X.........X",
        "XXXXXXXXXXX",
        "...........",
        "...........",
        "...........",
    )

    /** Custom: sliders */
    val SLIDERS = icon(
        "...........",
        "..X.....X..",
        "..X.....X..",
        ".XXX....X..",
        "..X....XXX.",
        "..X.....X..",
        "..X..X..X..",
        "..X.XXX.X..",
        "..X..X..X..",
        "..X..X..X..",
        "...........",
    )

    /** Updates: a rising bar */
    val PROGRESS = icon(
        "...........",
        "...........",
        "XXXXXXXXXXX",
        "X.........X",
        "X.XXXXXX..X",
        "X.XXXXXX..X",
        "X.........X",
        "XXXXXXXXXXX",
        "...........",
        "...........",
        "...........",
    )

    /** Your use: a bar chart */
    val CHART = icon(
        "...........",
        "........XX.",
        "........XX.",
        ".....XX.XX.",
        ".....XX.XX.",
        "..XX.XX.XX.",
        "..XX.XX.XX.",
        "..XX.XX.XX.",
        "..XX.XX.XX.",
        "XXXXXXXXXXX",
        "...........",
    )

    /** Roles: playing cards */
    val CARDS = icon(
        "...........",
        "XXXXX......",
        "X...XXXXX..",
        "X.X.X...X..",
        "X...X.X.X..",
        "X...X...X..",
        "XXXXX...X..",
        "....X.X.X..",
        "....X...X..",
        "....XXXXX..",
        "...........",
    )

    /** Flowers */
    val FLOWER = icon(
        "....XXX....",
        "..XX...XX..",
        "..X..X..X..",
        "..XX...XX..",
        "....XXX....",
        ".....X.....",
        ".XX..X.....",
        "..XX.X..XX.",
        "....XX.XX..",
        ".....XX....",
        ".....X.....",
    )

    /** Moves a grid's pixels [down] rows (dropping the bottom ones) */
    private fun shift(grid: String, down: Int): String {
        val rows = grid.split("\n")
        return (List(down) { ".".repeat(rows[0].length) } + rows.dropLast(down)).joinToString("\n")
    }
}
