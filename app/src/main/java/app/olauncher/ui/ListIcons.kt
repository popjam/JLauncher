package app.olauncher.ui

/** Pixel icons (11x11, [StatIcons] style) for the list pages' titles and the people's rows */
internal object ListIcons {

    private fun icon(vararg rows: String) = rows.joinToString("\n")

    /** Places: a map pin */
    val PIN = icon(
        "...XXXXX...",
        "..XXXXXXX..",
        ".XXX...XXX.",
        ".XX.....XX.",
        ".XX.....XX.",
        ".XXX...XXX.",
        "..XXXXXXX..",
        "...XXXXX...",
        "....XXX....",
        ".....X.....",
        "...........",
    )

    /** One person: a head and shoulders */
    val PERSON = icon(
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
        "...........",
    )

    /** Shops: a shopping bag */
    val BAG = icon(
        "...XXXXX...",
        "..XX...XX..",
        "..X.....X..",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        ".XXXXXXXXX.",
        "...........",
    )

    /** Categories: a price tag */
    val TAG = icon(
        "XXXXXX.....",
        "XXXXXXX....",
        "XX.XXXXX...",
        "XXXXXXXXX..",
        "XXXXXXXXXX.",
        "XXXXXXXXXXX",
        ".XXXXXXXXXX",
        "..XXXXXXXX.",
        "...XXXXXX..",
        "....XXXX...",
        ".....XX....",
    )
}
