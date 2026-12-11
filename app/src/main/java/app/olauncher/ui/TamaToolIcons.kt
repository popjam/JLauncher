package app.olauncher.ui

/**
 * Every Tama Tools row's pixel icon (11×11 grids in [StatIcons] style), in one place: the pages look their
 * rows' icons up here by key. Subjects are in `.dev/tama-tools/WORDING.md` §4.
 * Snapshot rows (Saves) show their thumbnail instead; popup choices and Internals fields have none.
 */
internal object TamaToolIcons {

    private fun icon(vararg rows: String) = rows.joinToString("\n")

    /** The painter's palette (Display, Theme) */
    val PALETTE = icon(
        "...XXXXX...",
        ".XX.....XX.",
        "X..XX.....X",
        "X..XX..XX.X",
        "X......XX.X",
        "X.XX......X",
        "X.XX...XXX.",
        "X.....X....",
        ".X....X....",
        "..XX...X...",
        "....XXX....",
    )

    /** An upward arrow out of an open tray */
    val EXPORT = icon(
        ".....X.....",
        "....XXX....",
        "...XXXXX...",
        ".....X.....",
        ".....X.....",
        ".....X.....",
        "X....X....X",
        "X.........X",
        "X.........X",
        "XXXXXXXXXXX",
        "...........",
    )

    /** A downward arrow into an open tray */
    val IMPORT = icon(
        ".....X.....",
        ".....X.....",
        ".....X.....",
        "...XXXXX...",
        "....XXX....",
        ".....X.....",
        "X.........X",
        "X.........X",
        "X.........X",
        "XXXXXXXXXXX",
        "...........",
    )

    // --- Tools ---
    val TOOLS_TIME = FolderIcons.CLOCK
    val TOOLS_ACTIONS = StatIcons.BOLT
    val TOOLS_STATS = FolderIcons.CHART
    /** Square floppy disk with top shutter and bottom label notch */
    val TOOLS_SAVES = icon(
        "XXXXXXXXX..",
        "X.X..XX.XX.",
        "X.X..XX..XX",
        "X.XXXXX...X",
        "X.........X",
        "X.XXXXXXX.X",
        "X.X.....X.X",
        "X.X.....X.X",
        "X.X.....X.X",
        "X.X.....X.X",
        "XXXXXXXXXXX",
    )
    val TOOLS_DISPLAY = PALETTE
    val TOOLS_GAME_SETTINGS = StatIcons.GEAR
    val TOOLS_LOG = FolderIcons.LIST

    // --- Time ---
    val TIME_PAUSE = StatIcons.PAUSE
    /** Double right-pointing chevrons (») */
    val TIME_SPEED = icon(
        "...........",
        "XX...XX....",
        ".XX...XX...",
        "..XX...XX..",
        "...XX...XX.",
        "....XX...XX",
        "...XX...XX.",
        "..XX...XX..",
        ".XX...XX...",
        "XX...XX....",
        "...........",
    )
    /** Clock face with the top-right quarter wedge filled solid */
    val TIME_10M = icon(
        "...XXXXX...",
        "..X..XXXX..",
        ".X...XXXXX.",
        "X....XXXXXX",
        "X....XXXXXX",
        "X....XXXXXX",
        "X.........X",
        ".X.......X.",
        "..X.....X..",
        "...XXXXX...",
        "...........",
    )
    /** Hourglass with flat caps and sand pooled in the lower bulb */
    val TIME_1H = icon(
        ".XXXXXXXXX.",
        "..X.....X..",
        "..X.....X..",
        "...X...X...",
        "....XXX....",
        ".....X.....",
        "....X.X....",
        "...XXXXX...",
        "..XXXXXXX..",
        "..XXXXXXX..",
        ".XXXXXXXXX.",
    )
    val TIME_1D = FolderIcons.CALENDAR

    // --- Actions ---
    /** Rounded rice bowl with two chopsticks angled up-right */
    val ACTION_MEAL = icon(
        ".......X..X",
        "......X..X.",
        ".....X..X..",
        "....X..X...",
        "...X..X....",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        ".XXXXXXXXX.",
        "..XXXXXXX..",
        "...XXXXX...",
        "...........",
    )
    /** Wrapped sweet: oval centre with flared twisted ends */
    val ACTION_SNACK = icon(
        "...........",
        "...........",
        "....XXX....",
        "X..XXXXX..X",
        "XX.XXXXX.XX",
        ".XXXXXXXXX.",
        "XX.XXXXX.XX",
        "X..XXXXX..X",
        "....XXX....",
        "...........",
        "...........",
    )
    /** Diagonal broom handle with flared bristles at bottom-left */
    val ACTION_CLEAN = icon(
        ".........X.",
        "........XX.",
        ".......XX..",
        "......XX...",
        ".....XX....",
        "...XXXX....",
        "..XXXXXX...",
        ".XXXXXXXX..",
        ".XXXXX.XX..",
        "XXXX.XX....",
        "XX..X......",
    )
    /** Bold hollow-edged medical cross */
    val ACTION_MEDICINE = icon(
        "...XXXXX...",
        "...X...X...",
        "...X...X...",
        "XXXX...XXXX",
        "X.........X",
        "X.........X",
        "X.........X",
        "XXXX...XXXX",
        "...X...X...",
        "...X...X...",
        "...XXXXX...",
    )
    val ACTION_LAMP = StatIcons.BULB
    /** Open hand palm with fingers spread upward */
    val ACTION_PAT = icon(
        "....X.X....",
        "..X.X.X....",
        "..X.X.X.X..",
        "..X.X.X.X..",
        "..X.X.X.X..",
        "..XXXXXXX..",
        "X.XXXXXXX..",
        "XXXXXXXXX..",
        ".XXXXXXXX..",
        "..XXXXXXX..",
        "...XXXXX...",
    )
    /** Upright 3-prong fork */
    val ACTION_HUNGRY = icon(
        "..X..X..X..",
        "..X..X..X..",
        "..X..X..X..",
        "..X..X..X..",
        "..XXXXXXX..",
        "...XXXXX...",
        ".....X.....",
        "....XXX....",
        "....XXX....",
        "....XXX....",
        "....XXX....",
    )
    /** Pixel face with two eyes and a downward frown */
    val ACTION_UNHAPPY = icon(
        "...XXXXX...",
        "..X.....X..",
        ".X.......X.",
        "X..X...X..X",
        "X.........X",
        "X.........X",
        "X...XXX...X",
        "X..X...X..X",
        ".X.X...X.X.",
        "..X.....X..",
        "...XXXXX...",
    )
    val ACTION_TIRED = StatIcons.SLEEP
    /** Rounded skull with two dark eye sockets and narrow jaw */
    val ACTION_SICK = icon(
        "..XXXXXXX..",
        ".XXXXXXXXX.",
        "XXXXXXXXXXX",
        "XX..XXX..XX",
        "XX..XXX..XX",
        "XXXXXXXXXXX",
        ".XXXX.XXXX.",
        "..XXXXXXX..",
        "..X.X.X.X..",
        "..X.X.X.X..",
        "...........",
    )
    /** Three-tier coiled swirl tapering to a pointed top */
    val ACTION_POO = icon(
        ".....XX....",
        "....XX.....",
        "...XXXXX...",
        "..XXXXXXX..",
        "..X.....X..",
        ".XXXXXXXXX.",
        ".XXXXXXXXX.",
        ".X.......X.",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        ".XXXXXXXXX.",
    )
    /** Two stacked upward chevrons (level-up) */
    val ACTION_EVOLVE = icon(
        ".....X.....",
        "....XXX....",
        "...XX.XX...",
        "..XX...XX..",
        ".XX.....XX.",
        ".....X.....",
        "....XXX....",
        "...XX.XX...",
        "..XX...XX..",
        ".XX.....XX.",
        "...........",
    )
    /** Square die showing five pips */
    val ACTION_RANDOM = icon(
        ".XXXXXXXXX.",
        "XXXXXXXXXXX",
        "XX.XXXXX.XX",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        "XXXXX.XXXXX",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        "XX.XXXXX.XX",
        "XXXXXXXXXXX",
        ".XXXXXXXXX.",
    )
    val ACTION_RESTORE = StatIcons.HEART
    /** Upright oval egg with a horizontal zigzag crack across the middle */
    val ACTION_NEW_EGG = icon(
        "....XXX....",
        "...XXXXX...",
        "..XXXXXXX..",
        ".XXXXXXXXX.",
        ".XX.XXX.XX.",
        ".X.X.X.X.X.",
        "..XXX.XXX..",
        ".XXXXXXXXX.",
        ".XXXXXXXXX.",
        "..XXXXXXX..",
        "...XXXXX...",
    )
    val ACTION_UNLOCK = StatIcons.UNLOCK

    // --- Display ---
    val DISPLAY_THEME = PALETTE
    /** 2×2 grid of four crisp squares */
    val DISPLAY_DETAILED = icon(
        "...........",
        ".XXXX.XXXX.",
        ".XXXX.XXXX.",
        ".XXXX.XXXX.",
        ".XXXX.XXXX.",
        "...........",
        ".XXXX.XXXX.",
        ".XXXX.XXXX.",
        ".XXXX.XXXX.",
        ".XXXX.XXXX.",
        "...........",
    )
    /** Upright phone rectangle flanked by vertical vibration arcs */
    val DISPLAY_VIBRATE = icon(
        "...XXXXX...",
        "...X...X...",
        ".X.X...X.X.",
        "X..X...X..X",
        "X..X...X..X",
        "X..X...X..X",
        "X..X...X..X",
        "X..X...X..X",
        ".X.XXXXX.X.",
        "...XX.XX...",
        "...XXXXX...",
    )
    /** Rectangular frame with a smaller solid rectangle tucked in its top-right corner */
    val DISPLAY_FLOATING = icon(
        "...........",
        "XXXXXXXXXXX",
        "X.........X",
        "X....XXXX.X",
        "X....XXXX.X",
        "X....XXXX.X",
        "X.........X",
        "X.........X",
        "X.........X",
        "XXXXXXXXXXX",
        "...........",
    )

    // --- Saves ---
    val SAVES_SAVE_NOW = ADD_ICON
    val SAVES_EXPORT = EXPORT
    val SAVES_IMPORT = IMPORT
    val SAVES_RESET = StatIcons.LOOP

    // --- Log ---
    /** Wide-top funnel tapering to a narrow vertical spout at bottom */
    val LOG_FILTER = icon(
        "...........",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        ".XXXXXXXXX.",
        "..XXXXXXX..",
        "...XXXXX...",
        "....XXX....",
        "....XXX....",
        "....XXX....",
        "....XX.....",
        "....X......",
    )
    /** Single log entry: ring bullet beside two short lines */
    val LOG_EVENT = icon(
        "...........",
        "...........",
        ".XXX.......",
        "X...X.XXXXX",
        "X.X.X......",
        "X...X.XXXX.",
        ".XXX.......",
        "...........",
        "...........",
        "...........",
        "...........",
    )
}
