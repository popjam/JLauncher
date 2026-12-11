package app.olauncher.ui

/**
 * Every Tama Tools row's pixel icon (11×11 grids in [StatIcons] style), in one place: the pages look their
 * rows' icons up here by key. Subjects are in `.dev/tama-tools/WORDING.md` §4. Rows marked "placeholder"
 * point at an existing generic icon until their own one is drawn; give each its own grid here.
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
    val TOOLS_SAVES = StatIcons.FOLDER // placeholder: floppy disk
    val TOOLS_DISPLAY = PALETTE
    val TOOLS_GAME_SETTINGS = StatIcons.GEAR
    val TOOLS_LOG = FolderIcons.LIST

    // --- Time ---
    val TIME_PAUSE = StatIcons.PAUSE
    val TIME_SPEED = FolderIcons.PLAY // placeholder: double chevrons »
    val TIME_10M = FolderIcons.CLOCK // placeholder: clock with the top-right quarter filled
    val TIME_1H = FolderIcons.HISTORY // placeholder: hourglass
    val TIME_1D = FolderIcons.CALENDAR

    // --- Actions ---
    val ACTION_MEAL = StatIcons.COFFEE // placeholder: rice bowl with chopsticks
    val ACTION_SNACK = StatIcons.CAPSULE // placeholder: wrapped sweet
    val ACTION_CLEAN = StatIcons.RAIN // placeholder: broom
    val ACTION_MEDICINE = StatIcons.TABLET // placeholder: medical cross
    val ACTION_LAMP = StatIcons.BULB
    val ACTION_PAT = StatIcons.SOCIAL // placeholder: open hand
    val ACTION_HUNGRY = StatIcons.FLAME // placeholder: fork
    val ACTION_UNHAPPY = StatIcons.MOOD // placeholder: frowning face
    val ACTION_TIRED = StatIcons.SLEEP
    val ACTION_SICK = StatIcons.WARNING // placeholder: skull
    val ACTION_POO = StatIcons.DIAMOND // placeholder: coiled swirl
    val ACTION_EVOLVE = FolderIcons.PROGRESS // placeholder: two stacked up chevrons
    val ACTION_RANDOM = FolderIcons.CARDS // placeholder: die showing five
    val ACTION_RESTORE = StatIcons.HEART
    val ACTION_NEW_EGG = FolderIcons.FLOWER // placeholder: cracked egg
    val ACTION_UNLOCK = StatIcons.UNLOCK

    // --- Display ---
    val DISPLAY_THEME = PALETTE
    val DISPLAY_DETAILED = StatIcons.SCREEN // placeholder: 2×2 grid of squares
    val DISPLAY_VIBRATE = StatIcons.PHONE_SMALL // placeholder: phone with vibration arcs
    val DISPLAY_FLOATING = StatIcons.TV // placeholder: picture-in-picture frame

    // --- Saves ---
    val SAVES_SAVE_NOW = ADD_ICON
    val SAVES_EXPORT = EXPORT
    val SAVES_IMPORT = IMPORT
    val SAVES_RESET = StatIcons.LOOP

    // --- Log ---
    val LOG_FILTER = FolderIcons.SEARCH // placeholder: funnel
    val LOG_EVENT = FolderIcons.LIST // placeholder: an event row
}
