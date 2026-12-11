package app.olauncher.ui

/**
 * Every pixel icon the Tama Editor uses (the Editor folder, the sprite and sound browsers, the sprite and
 * sound editors' tools, tabs and rows), in one place, keyed by what it stands for (WORDING.md §4 lists the
 * subject of each). 11×11 rows of `X`/`.` joined by newlines, like [StatIcons] and [FolderIcons], drawn with
 * [StatIcons.drawable].
 */
internal object TamaEditorIcons {

    private fun icon(vararg rows: String) = rows.joinToString("\n")

    /** Filled diagonal pencil pointing bottom-left, sharpened tip */
    val PENCIL: String = icon(
        "........XX.",
        ".......XXXX",
        "......X.XXX",
        ".....XXX.X.",
        "....XXXX...",
        "...XXXX....",
        "..XXXX.....",
        ".XXXX......",
        ".XXX.......",
        "XX.........",
        "X..........",
    )

    // Tama's top-level Editor row
    val EDITOR: String = PENCIL

    // Editor rows
    /** Square picture frame containing mountain peaks and sun dot */
    val SPRITES: String = icon(
        "XXXXXXXXXXX",
        "X.........X",
        "X.XX......X",
        "X.XX......X",
        "X.........X",
        "X......X..X",
        "X..X..XXX.X",
        "X.XXX.XXXXX",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        "...........",
    )
    val SOUNDS: String = StatIcons.MUSIC
    /** Document page with folded corner and a corner star badge */
    val EDITED: String = icon(
        ".XXXXXX....",
        ".X....XX...",
        ".X....X.X..",
        ".X....XXXX.",
        ".X.......X.",
        ".X.XXXX..X.",
        ".X.......X.",
        ".X.XXX..X..",
        ".X.....XXX.",
        ".XXXXX..X..",
        "...........",
    )

    // Browsers
    val NEW: String = ADD_ICON
    val SPRITE_FOLDER: String = StatIcons.FOLDER
    /** Filmstrip frame with sprocket holes along left and right edges */
    val ANIMATIONS_FOLDER: String = icon(
        "XXXXXXXXXXX",
        "X.X.....X.X",
        "XXX.....XXX",
        "X.X.....X.X",
        "XXX.....XXX",
        "XXXXXXXXXXX",
        "X.X.....X.X",
        "XXX.....XXX",
        "X.X.....X.X",
        "XXX.....XXX",
        "XXXXXXXXXXX",
    )
    /** A sound row's icon: speaker cone with curved sound wave arc (tap to audition) */
    val SOUND_PLAY: String = icon(
        "...........",
        "....XX.....",
        "...XXX..X..",
        "..XXXX...X.",
        "XXXXXX....X",
        "XXXXXX....X",
        "XXXXXX....X",
        "..XXXX...X.",
        "...XXX..X..",
        "....XX.....",
        "...........",
    )

    // Sprite editor tabs
    val TAB_DRAW: String = PENCIL
    val TAB_FRAMES: String = ANIMATIONS_FOLDER
    /** Stacked overlapping diamond sheets */
    val TAB_LAYERS: String = icon(
        ".....X.....",
        "...XXXXX...",
        ".XXXXXXXXX.",
        "...XXXXX...",
        ".....X.....",
        ".XX.....XX.",
        "...XX.XX...",
        ".....X.....",
        ".XX.....XX.",
        "...XX.XX...",
        ".....X.....",
    )

    // Sprite editor draw tools
    /** Hollow square pixel tile with a 1-px border (light LCD pixel) */
    val WHITE: String = icon(
        "...........",
        ".XXXXXXXXX.",
        ".X.......X.",
        ".X.......X.",
        ".X.......X.",
        ".X.......X.",
        ".X.......X.",
        ".X.......X.",
        ".X.......X.",
        ".XXXXXXXXX.",
        "...........",
    )
    /** Tilted rectangular eraser block with a diagonal stripe across the middle */
    val ERASE: String = icon(
        "...........",
        "......XX...",
        ".....XXXX..",
        "....XXXXXX.",
        "...XXXXXXX.",
        "..X.XXXXX..",
        ".X...XXX...",
        "X.....X....",
        ".X...X.....",
        "..XXXXXXXXX",
        "...........",
    )
    /** Tilted paint bucket pouring one drop to the right */
    val FILL: String = icon(
        "....XX.....",
        "...X..X....",
        "...X.XX....",
        "..XXXXXX...",
        ".XXXXXXXX..",
        "XXXXXXXXX..",
        ".XXXXXX..X.",
        "..XXXX..XXX",
        "...XX...XXX",
        ".........X.",
        "...........",
    )
    /** Dashed square outline (corner ticks and dotted sides) */
    val SELECT: String = icon(
        "XX..XXX..XX",
        "X.........X",
        "...........",
        "...........",
        "X.........X",
        "X.........X",
        "X.........X",
        "...........",
        "...........",
        "X.........X",
        "XX..XXX..XX",
    )
    /** Two mirrored triangles left and right of a vertical dashed centre line */
    val FLIP_H: String = icon(
        ".....X.....",
        "...........",
        "...X.X.X...",
        "..XX...XX..",
        ".XXX.X.XXX.",
        "XXXX...XXXX",
        ".XXX.X.XXX.",
        "..XX...XX..",
        "...X.X.X...",
        "...........",
        ".....X.....",
    )
    /** Two mirrored triangles above and below a horizontal dashed centre line */
    val FLIP_V: String = icon(
        ".....X.....",
        "....XXX....",
        "...XXXXX...",
        "..XXXXXXX..",
        "...........",
        "X.X.X.X.X.X",
        "...........",
        "..XXXXXXX..",
        "...XXXXX...",
        "....XXX....",
        ".....X.....",
    )
    /** Crosshair target with hollow centre */
    val ANCHOR: String = icon(
        ".....X.....",
        ".....X.....",
        "...XXXXX...",
        "..X..X..X..",
        "..X.....X..",
        "XXXX...XXXX",
        "..X.....X..",
        "..X..X..X..",
        "...XXXXX...",
        ".....X.....",
        ".....X.....",
    )
    /** Two overlapping offset ovals, front solid and back outlined */
    val ONION: String = icon(
        "..XXXX.....",
        ".X....X....",
        "X......X...",
        "X..........",
        "X....XXXX..",
        "X...XXXXXX.",
        ".X..XXXXXX.",
        "..X.XXXXXX.",
        "....XXXXXX.",
        ".....XXXX..",
        "...........",
    )
    /** Centred right-pointing solid triangle (▶) */
    val PLAY: String = icon(
        "...........",
        "..XX.......",
        "..XXXX.....",
        "..XXXXX....",
        "..XXXXXX...",
        "..XXXXXXX..",
        "..XXXXXX...",
        "..XXXXX....",
        "..XXXX.....",
        "..XX.......",
        "...........",
    )
    /** Centred solid square (■) */
    val STOP: String = icon(
        "...........",
        "...........",
        "..XXXXXXX..",
        "..XXXXXXX..",
        "..XXXXXXX..",
        "..XXXXXXX..",
        "..XXXXXXX..",
        "..XXXXXXX..",
        "..XXXXXXX..",
        "...........",
        "...........",
    )

    // Sprite editor selection bar
    /** Two overlapping rectangles, back offset up-left */
    val COPY: String = icon(
        "XXXXXXX....",
        "X.....X....",
        "X.....X....",
        "X...XXXXXXX",
        "X...X.....X",
        "X...X.....X",
        "X...X.....X",
        "XXX.X.....X",
        "....X.....X",
        "....X.....X",
        "....XXXXXXX",
    )
    /** Upright clipboard with a top centre clip */
    val PASTE: String = icon(
        "...XXXXX...",
        ".XXX...XXX.",
        ".X.XXXXX.X.",
        ".X.......X.",
        ".X.......X.",
        ".X.XXXXX.X.",
        ".X.......X.",
        ".X.XXXXX.X.",
        ".X.......X.",
        ".X.......X.",
        ".XXXXXXXXX.",
    )
    /** Lidded trash can with vertical ribs */
    val CLEAR: String = icon(
        "....XXX....",
        ".XXXXXXXXX.",
        "...........",
        "..XXXXXXX..",
        "..X.X.X.X..",
        "..X.X.X.X..",
        "..X.X.X.X..",
        "..X.X.X.X..",
        "..X.X.X.X..",
        "..X.X.X.X..",
        "..XXXXXXX..",
    )
    val DONE: String = StatIcons.CHECK

    // Frames tab rows
    /** Stopwatch: round face with top plunger button */
    val DURATION: String = icon(
        "...XXXXX...",
        ".....X.....",
        "...XXXXX.X.",
        "..X.....X..",
        ".X...X...X.",
        ".X...X...X.",
        ".X...X...X.",
        ".X....X..X.",
        ".X.......X.",
        "..X.....X..",
        "...XXXXX...",
    )
    /** Horizontal oval of two chasing arrowheads */
    val LOOP: String = icon(
        "......X....",
        ".......X...",
        ".XXXXXXXX..",
        "X......X...",
        "X.....X....",
        "...........",
        "....X.....X",
        "...X......X",
        "..XXXXXXXX.",
        "...X.......",
        "....X......",
    )
    val ONION_SKIN: String = ONION
    /** Small pet silhouette with two speed lines behind it */
    val ACTION: String = icon(
        ".....X...X.",
        ".....XXXXX.",
        "....XXXXXXX",
        "XXX.XX.XX.X",
        "....XXXXXXX",
        "....XXXXXXX",
        ".XX.XXXXXXX",
        ".....XXXXX.",
        ".....X...X.",
        "....X.....X",
        "...........",
    )
    /** Angled price tag with a hole near its tip */
    val TAGS: String = icon(
        ".XXXXX.....",
        ".X...XX....",
        ".X.X..XX...",
        ".X.....XX..",
        ".X......XX.",
        "..X......XX",
        "...X.....X.",
        "....X...X..",
        ".....X.X...",
        "......X....",
        "...........",
    )

    // Layers tab
    /** Almond eye with centre pupil (visible) */
    val EYE: String = icon(
        "...........",
        "...........",
        "...XXXXX...",
        "..X.....X..",
        ".X..XXX..X.",
        "X...XXX...X",
        ".X..XXX..X.",
        "..X.....X..",
        "...XXXXX...",
        "...........",
        "...........",
    )
    /** Eye with diagonal slash (hidden) */
    val EYE_HIDDEN: String = icon(
        "...........",
        ".X.........",
        "..X..XXX...",
        "..XX....X..",
        ".X..X....X.",
        "X...XX....X",
        ".X..X.X..X.",
        "..X....X...",
        "...XXXX.X..",
        ".........X.",
        "...........",
    )
    val ADD_LAYER: String = ADD_ICON

    // Sound editor header and toolbar
    /** Curved arrow sweeping left */
    val UNDO: String = icon(
        "...........",
        "...X.......",
        "..XX.......",
        ".XXXXXXX...",
        "..XX....X..",
        "...X.....X.",
        ".........X.",
        ".........X.",
        "........X..",
        "...XXXXX...",
        "...........",
    )
    /** Curved arrow sweeping right */
    val REDO: String = icon(
        "...........",
        ".......X...",
        ".......XX..",
        "...XXXXXXX.",
        "..X....XX..",
        ".X.....X...",
        ".X.........",
        ".X.........",
        "..X........",
        "...XXXXX...",
        "...........",
    )
    /** Three vertical piano keys with two short solid black keys at top */
    val KEYS: String = icon(
        "...........",
        "XXXXXXXXXXX",
        "X..XX.XX..X",
        "X..XX.XX..X",
        "X..XX.XX..X",
        "X..XX.XX..X",
        "X..X...X..X",
        "X..X...X..X",
        "X..X...X..X",
        "XXXXXXXXXXX",
        "...........",
    )
    /** Three horizontal square dots (⋯) */
    val MORE: String = icon(
        "...........",
        "...........",
        "...........",
        "...........",
        "XX..XX..XX.",
        "XX..XX..XX.",
        "...........",
        "...........",
        "...........",
        "...........",
        "...........",
    )
}
