package app.olauncher.ui

/**
 * The settings' own pixel icons, one per category of the Settings list, drawn in grey ([grey]) as
 * [StatIcons] are: 11 by 11 grids.
 */
object SettingsIcons {

    /** The grey the settings' icons and headers are drawn in, on a dark or a light page */
    fun grey(darkPage: Boolean) = if (darkPage) 0xFFA8A8A8.toInt() else 0xFF7A7A7A.toInt()

    /** The band behind a settings page's header: grey enough for white text on it in both themes */
    fun band(darkPage: Boolean) = if (darkPage) 0xFF4A4A4E.toInt() else 0xFF6E6E73.toInt()

    private fun icon(vararg rows: String) = rows.joinToString("\n")

    val GESTURES = icon(
        "....X......",
        "...XXX.....",
        "...XXX.....",
        "...XXX.....",
        "...XXXXXX..",
        ".X.XXXXXXX.",
        ".XXXXXXXXX.",
        ".XXXXXXXXX.",
        "..XXXXXXXX.",
        "...XXXXXX..",
        "...XXXXXX..",
    )
    val APPS = icon(
        "XXX.XXX.XXX",
        "XXX.XXX.XXX",
        "XXX.XXX.XXX",
        "...........",
        "XXX.XXX.XXX",
        "XXX.XXX.XXX",
        "XXX.XXX.XXX",
        "...........",
        "XXX.XXX.XXX",
        "XXX.XXX.XXX",
        "XXX.XXX.XXX",
    )
    val CHECK_IN = icon(
        "XXXXXXXXXXX",
        "X.........X",
        "X.......X.X",
        "X......XX.X",
        "X.X...XX..X",
        "X.XX.XX...X",
        "X..XXX....X",
        "X...X.....X",
        "X.........X",
        "XXXXXXXXXXX",
    )
    val LISTS = icon(
        "...........",
        "XX.XXXXXXXX",
        "XX.XXXXXXXX",
        "...........",
        "XX.XXXXXXXX",
        "XX.XXXXXXXX",
        "...........",
        "XX.XXXXXXXX",
        "XX.XXXXXXXX",
    )
    /** Settings › Cards: a card with a title tab and a line under it */
    val CARDS = icon(
        ".XXXX......",
        ".X..X......",
        "XXXXXXXXXXX",
        "X.........X",
        "X.XXXXXXX.X",
        "X.........X",
        "X.XXXX....X",
        "X.........X",
        "XXXXXXXXXXX",
    )
    val PLACES = icon(
        "...XXXXX...",
        "..XXXXXXX..",
        ".XXX...XXX.",
        ".XX.....XX.",
        ".XXX...XXX.",
        "..XXXXXXX..",
        "..XXXXXXX..",
        "...XXXXX...",
        "....XXX....",
        ".....X.....",
    )
    val PEOPLE = icon(
        "....XXX....",
        "...XXXXX...",
        "...XXXXX...",
        "...XXXXX...",
        "....XXX....",
        "...........",
        "..XXXXXXX..",
        ".XXXXXXXXX.",
        ".XXXXXXXXX.",
        ".XXXXXXXXX.",
    )
    val TRACKING = icon(
        "...........",
        "....X......",
        "...XX......",
        "...X.X.....",
        "...X.X..X..",
        "XXXX.X.X.XX",
        ".....X.X...",
        ".....XX....",
        "......X....",
    )
    val NOTES = icon(
        "........XX.",
        ".......XXXX",
        "......XXXX.",
        ".....XXXX..",
        "....XXXX...",
        "...XXXX....",
        "..XXXX.....",
        ".XXXX......",
        ".XXX.......",
        "XX.........",
    )
    val BACKUP = icon(
        "...........",
        "....XXX....",
        "..XXXXXXX..",
        ".XXXX.XXXX.",
        "XXX.....XXX",
        "XXXXX.XXXXX",
        ".XXXX.XXXX.",
        "...........",
    )
    val ABOUT = icon(
        "...XXXXX...",
        "..XXXXXXX..",
        ".XXXX.XXXX.",
        "XXXXXXXXXXX",
        "XXXX..XXXXX",
        "XXXXX.XXXXX",
        "XXXXX.XXXXX",
        ".XXXX..XXX.",
        "..XXXXXXX..",
        "...XXXXX...",
    )
}
