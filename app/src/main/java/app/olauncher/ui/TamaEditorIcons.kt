package app.olauncher.ui

/**
 * Every pixel icon the Tama Editor uses (the Editor folder, the sprite and sound browsers, the sprite and
 * sound editors' tools, tabs and rows), in one place, keyed by what it stands for (WORDING.md §4 lists the
 * subject of each). 11×11 rows of `X`/`.` joined by newlines, like [StatIcons] and [FolderIcons], drawn with
 * [StatIcons.drawable].
 *
 * Placeholders point at existing generic icons until the real ones are drawn; replace a value here and
 * every page that shows it follows.
 */
internal object TamaEditorIcons {
    // Tama's top-level Editor row
    val EDITOR: String = StatIcons.CODE

    // Editor rows
    val SPRITES: String = FolderIcons.CARDS
    val SOUNDS: String = StatIcons.MUSIC
    val EDITED: String = FolderIcons.HISTORY

    // Browsers
    val NEW: String = ADD_ICON
    val SPRITE_FOLDER: String = StatIcons.FOLDER
    val ANIMATIONS_FOLDER: String = FolderIcons.PLAY
    /** A sound row's icon: tapping it plays the sound */
    val SOUND_PLAY: String = StatIcons.MUSIC

    // Sprite editor tabs
    val TAB_DRAW: String = StatIcons.CODE
    val TAB_FRAMES: String = FolderIcons.CARDS
    val TAB_LAYERS: String = FolderIcons.LIST

    // Sprite editor draw tools
    val PENCIL: String = StatIcons.CODE
    val WHITE: String = StatIcons.SCREEN
    val ERASE: String = StatIcons.CROSS
    val FILL: String = StatIcons.RAIN
    val SELECT: String = FolderIcons.SEARCH
    val FLIP_H: String = FolderIcons.SLIDERS
    val FLIP_V: String = FolderIcons.CHART
    val ANCHOR: String = StatIcons.DIAMOND
    val ONION: String = FolderIcons.BUBBLES
    val PLAY: String = FolderIcons.PLAY
    val STOP: String = StatIcons.PAUSE

    // Sprite editor selection bar
    val COPY: String = FolderIcons.CARDS
    val PASTE: String = StatIcons.BOOK
    val CLEAR: String = StatIcons.CROSS
    val DONE: String = StatIcons.CHECK

    // Frames tab rows
    val DURATION: String = FolderIcons.CLOCK
    val LOOP: String = StatIcons.LOOP
    val ONION_SKIN: String = FolderIcons.BUBBLES
    val ACTION: String = StatIcons.MOOD
    val TAGS: String = FolderIcons.TICKET

    // Layers tab
    val EYE: String = StatIcons.SUN
    val EYE_HIDDEN: String = StatIcons.SLEEP
    val ADD_LAYER: String = ADD_ICON

    // Sound editor header and toolbar
    val UNDO: String = FolderIcons.HISTORY
    val REDO: String = StatIcons.LOOP
    val KEYS: String = FolderIcons.CHART
    val MORE: String = FolderIcons.LIST
}
