package app.olauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TamaIconsTest {

    private fun checkGrid(name: String, grid: String) {
        val rows = grid.split("\n")
        assertEquals("$name should have ${StatIcons.SIZE} rows", StatIcons.SIZE, rows.size)
        rows.forEachIndexed { i, row ->
            assertEquals("$name row $i should be ${StatIcons.SIZE} wide", StatIcons.SIZE, row.length)
            assertTrue("$name row $i should only use X and .", row.all { it == 'X' || it == '.' })
        }
        assertTrue("$name should not be blank", grid.contains('X'))
    }

    private fun checkDistinct(group: String, icons: Map<String, String>) {
        val byGrid = HashMap<String, String>()
        icons.forEach { (name, grid) ->
            checkGrid("$group.$name", grid)
            val prev = byGrid.put(grid, name)
            assertTrue("$group.$name duplicates $group.$prev", prev == null)
        }
    }

    @Test
    fun allToolPageIconsAreValidAndDistinctPerPage() {
        checkDistinct("Tools", mapOf(
            "TIME" to TamaToolIcons.TOOLS_TIME,
            "ACTIONS" to TamaToolIcons.TOOLS_ACTIONS,
            "STATS" to TamaToolIcons.TOOLS_STATS,
            "SAVES" to TamaToolIcons.TOOLS_SAVES,
            "DISPLAY" to TamaToolIcons.TOOLS_DISPLAY,
            "GAME_SETTINGS" to TamaToolIcons.TOOLS_GAME_SETTINGS,
            "LOG" to TamaToolIcons.TOOLS_LOG,
        ))
        checkDistinct("Time", mapOf(
            "PAUSE" to TamaToolIcons.TIME_PAUSE,
            "SPEED" to TamaToolIcons.TIME_SPEED,
            "10M" to TamaToolIcons.TIME_10M,
            "1H" to TamaToolIcons.TIME_1H,
            "1D" to TamaToolIcons.TIME_1D,
        ))
        checkDistinct("Actions", mapOf(
            "MEAL" to TamaToolIcons.ACTION_MEAL,
            "SNACK" to TamaToolIcons.ACTION_SNACK,
            "CLEAN" to TamaToolIcons.ACTION_CLEAN,
            "MEDICINE" to TamaToolIcons.ACTION_MEDICINE,
            "LAMP" to TamaToolIcons.ACTION_LAMP,
            "PAT" to TamaToolIcons.ACTION_PAT,
            "HUNGRY" to TamaToolIcons.ACTION_HUNGRY,
            "UNHAPPY" to TamaToolIcons.ACTION_UNHAPPY,
            "TIRED" to TamaToolIcons.ACTION_TIRED,
            "SICK" to TamaToolIcons.ACTION_SICK,
            "POO" to TamaToolIcons.ACTION_POO,
            "EVOLVE" to TamaToolIcons.ACTION_EVOLVE,
            "RANDOM" to TamaToolIcons.ACTION_RANDOM,
            "RESTORE" to TamaToolIcons.ACTION_RESTORE,
            "NEW_EGG" to TamaToolIcons.ACTION_NEW_EGG,
            "UNLOCK" to TamaToolIcons.ACTION_UNLOCK,
        ))
        checkDistinct("Display", mapOf(
            "THEME" to TamaToolIcons.DISPLAY_THEME,
            "DETAILED" to TamaToolIcons.DISPLAY_DETAILED,
            "VIBRATE" to TamaToolIcons.DISPLAY_VIBRATE,
            "FLOATING" to TamaToolIcons.DISPLAY_FLOATING,
        ))
        checkDistinct("Saves", mapOf(
            "SAVE_NOW" to TamaToolIcons.SAVES_SAVE_NOW,
            "EXPORT" to TamaToolIcons.SAVES_EXPORT,
            "IMPORT" to TamaToolIcons.SAVES_IMPORT,
            "RESET" to TamaToolIcons.SAVES_RESET,
        ))
        checkDistinct("Log", mapOf(
            "FILTER" to TamaToolIcons.LOG_FILTER,
            "EVENT" to TamaToolIcons.LOG_EVENT,
        ))
    }

    @Test
    fun allEditorPageIconsAreValidAndDistinctPerPage() {
        checkDistinct("Editor", mapOf(
            "SPRITES" to TamaEditorIcons.SPRITES,
            "SOUNDS" to TamaEditorIcons.SOUNDS,
            "EDITED" to TamaEditorIcons.EDITED,
        ))
        checkDistinct("Browsers", mapOf(
            "NEW" to TamaEditorIcons.NEW,
            "SPRITE_FOLDER" to TamaEditorIcons.SPRITE_FOLDER,
            "ANIMATIONS_FOLDER" to TamaEditorIcons.ANIMATIONS_FOLDER,
            "SOUND_PLAY" to TamaEditorIcons.SOUND_PLAY,
        ))
        checkDistinct("SpriteTabs", mapOf(
            "DRAW" to TamaEditorIcons.TAB_DRAW,
            "FRAMES" to TamaEditorIcons.TAB_FRAMES,
            "LAYERS" to TamaEditorIcons.TAB_LAYERS,
        ))
        checkDistinct("SpriteDraw", mapOf(
            "PENCIL" to TamaEditorIcons.PENCIL,
            "WHITE" to TamaEditorIcons.WHITE,
            "ERASE" to TamaEditorIcons.ERASE,
            "FILL" to TamaEditorIcons.FILL,
            "SELECT" to TamaEditorIcons.SELECT,
            "FLIP_H" to TamaEditorIcons.FLIP_H,
            "FLIP_V" to TamaEditorIcons.FLIP_V,
            "ANCHOR" to TamaEditorIcons.ANCHOR,
            "ONION" to TamaEditorIcons.ONION,
            "PLAY" to TamaEditorIcons.PLAY,
            "STOP" to TamaEditorIcons.STOP,
        ))
        checkDistinct("SpriteSelection", mapOf(
            "COPY" to TamaEditorIcons.COPY,
            "PASTE" to TamaEditorIcons.PASTE,
            "FLIP_H" to TamaEditorIcons.FLIP_H,
            "FLIP_V" to TamaEditorIcons.FLIP_V,
            "CLEAR" to TamaEditorIcons.CLEAR,
            "DONE" to TamaEditorIcons.DONE,
        ))
        checkDistinct("Frames", mapOf(
            "DURATION" to TamaEditorIcons.DURATION,
            "LOOP" to TamaEditorIcons.LOOP,
            "ONION_SKIN" to TamaEditorIcons.ONION_SKIN,
            "ACTION" to TamaEditorIcons.ACTION,
            "TAGS" to TamaEditorIcons.TAGS,
        ))
        checkDistinct("Layers", mapOf(
            "EYE" to TamaEditorIcons.EYE,
            "EYE_HIDDEN" to TamaEditorIcons.EYE_HIDDEN,
            "ADD_LAYER" to TamaEditorIcons.ADD_LAYER,
        ))
        checkDistinct("SoundToolbar", mapOf(
            "DRAW" to TamaEditorIcons.PENCIL,
            "ERASE" to TamaEditorIcons.ERASE,
            "SELECT" to TamaEditorIcons.SELECT,
            "UNDO" to TamaEditorIcons.UNDO,
            "REDO" to TamaEditorIcons.REDO,
            "KEYS" to TamaEditorIcons.KEYS,
            "MORE" to TamaEditorIcons.MORE,
            "PLAY" to TamaEditorIcons.PLAY,
            "STOP" to TamaEditorIcons.STOP,
            "LOOP" to TamaEditorIcons.LOOP,
        ))
    }

    @Test
    fun allNewlyDrawnIconsAreDistinctFromEachOtherAndExistingIcons() {
        val newIcons = mapOf(
            "TOOLS_SAVES" to TamaToolIcons.TOOLS_SAVES,
            "TIME_SPEED" to TamaToolIcons.TIME_SPEED,
            "TIME_10M" to TamaToolIcons.TIME_10M,
            "TIME_1H" to TamaToolIcons.TIME_1H,
            "ACTION_MEAL" to TamaToolIcons.ACTION_MEAL,
            "ACTION_SNACK" to TamaToolIcons.ACTION_SNACK,
            "ACTION_CLEAN" to TamaToolIcons.ACTION_CLEAN,
            "ACTION_MEDICINE" to TamaToolIcons.ACTION_MEDICINE,
            "ACTION_PAT" to TamaToolIcons.ACTION_PAT,
            "ACTION_HUNGRY" to TamaToolIcons.ACTION_HUNGRY,
            "ACTION_UNHAPPY" to TamaToolIcons.ACTION_UNHAPPY,
            "ACTION_SICK" to TamaToolIcons.ACTION_SICK,
            "ACTION_POO" to TamaToolIcons.ACTION_POO,
            "ACTION_EVOLVE" to TamaToolIcons.ACTION_EVOLVE,
            "ACTION_RANDOM" to TamaToolIcons.ACTION_RANDOM,
            "ACTION_NEW_EGG" to TamaToolIcons.ACTION_NEW_EGG,
            "DISPLAY_DETAILED" to TamaToolIcons.DISPLAY_DETAILED,
            "DISPLAY_VIBRATE" to TamaToolIcons.DISPLAY_VIBRATE,
            "DISPLAY_FLOATING" to TamaToolIcons.DISPLAY_FLOATING,
            "LOG_FILTER" to TamaToolIcons.LOG_FILTER,
            "LOG_EVENT" to TamaToolIcons.LOG_EVENT,
            "PENCIL" to TamaEditorIcons.PENCIL,
            "SPRITES" to TamaEditorIcons.SPRITES,
            "EDITED" to TamaEditorIcons.EDITED,
            "ANIMATIONS_FOLDER" to TamaEditorIcons.ANIMATIONS_FOLDER,
            "SOUND_PLAY" to TamaEditorIcons.SOUND_PLAY,
            "TAB_LAYERS" to TamaEditorIcons.TAB_LAYERS,
            "WHITE" to TamaEditorIcons.WHITE,
            "ERASE" to TamaEditorIcons.ERASE,
            "FILL" to TamaEditorIcons.FILL,
            "SELECT" to TamaEditorIcons.SELECT,
            "FLIP_H" to TamaEditorIcons.FLIP_H,
            "FLIP_V" to TamaEditorIcons.FLIP_V,
            "ANCHOR" to TamaEditorIcons.ANCHOR,
            "ONION" to TamaEditorIcons.ONION,
            "PLAY" to TamaEditorIcons.PLAY,
            "STOP" to TamaEditorIcons.STOP,
            "COPY" to TamaEditorIcons.COPY,
            "PASTE" to TamaEditorIcons.PASTE,
            "CLEAR" to TamaEditorIcons.CLEAR,
            "DURATION" to TamaEditorIcons.DURATION,
            "LOOP" to TamaEditorIcons.LOOP,
            "ACTION" to TamaEditorIcons.ACTION,
            "TAGS" to TamaEditorIcons.TAGS,
            "EYE" to TamaEditorIcons.EYE,
            "EYE_HIDDEN" to TamaEditorIcons.EYE_HIDDEN,
            "UNDO" to TamaEditorIcons.UNDO,
            "REDO" to TamaEditorIcons.REDO,
            "KEYS" to TamaEditorIcons.KEYS,
            "MORE" to TamaEditorIcons.MORE,
        )
        checkDistinct("NewIcons", newIcons)

        val existing = setOf(
            StatIcons.LOCK, StatIcons.UNLOCK, StatIcons.PHONE_SMALL, StatIcons.GEAR, StatIcons.WARNING,
            StatIcons.BOOK, StatIcons.NEWSPAPER, StatIcons.FOLDER, StatIcons.BRIEFCASE, StatIcons.HOME,
            StatIcons.MOOD, StatIcons.SCREEN, StatIcons.PHONE, StatIcons.LAPTOP, StatIcons.TV, StatIcons.BOLT,
            StatIcons.HEART, StatIcons.ANXIETY, StatIcons.LOOP, StatIcons.RAIN, StatIcons.FLAME, StatIcons.BULB,
            StatIcons.SUNRISE, StatIcons.SLEEP, StatIcons.COFFEE, StatIcons.MONEY, StatIcons.DUMBBELL,
            StatIcons.LOTUS, StatIcons.CAPSULE, StatIcons.TABLET, StatIcons.SOCIAL, StatIcons.STEPS,
            StatIcons.CODE, StatIcons.MUSIC, StatIcons.BATTERY, StatIcons.SUN, StatIcons.CHAT, StatIcons.PAUSE,
            StatIcons.RECORD, StatIcons.CHECK, StatIcons.CROSS, StatIcons.MIC, StatIcons.DIAMOND,
            FolderIcons.CALENDAR, FolderIcons.HISTORY, FolderIcons.CANCELLED, FolderIcons.CLOCK,
            FolderIcons.TICKET, FolderIcons.COINS, FolderIcons.GLOBE, FolderIcons.KEY, FolderIcons.PLAY,
            FolderIcons.FLASK, FolderIcons.LIST, FolderIcons.SEARCH, FolderIcons.BUBBLES, FolderIcons.DAILY,
            FolderIcons.WEEKLY, FolderIcons.SLIDERS, FolderIcons.PROGRESS, FolderIcons.CHART, FolderIcons.CARDS,
            FolderIcons.FLOWER,
            ListIcons.PIN, ListIcons.PERSON, ListIcons.BAG, ListIcons.TAG,
            DayIcons.CALENDAR, DayIcons.NO_FACE,
            SettingsIcons.GESTURES, SettingsIcons.APPS, SettingsIcons.CHECK_IN, SettingsIcons.LISTS,
            SettingsIcons.CARDS, SettingsIcons.PLACES, SettingsIcons.PEOPLE, SettingsIcons.TRACKING,
            SettingsIcons.NOTES, SettingsIcons.BACKUP, SettingsIcons.ABOUT,
            ProjectArt.GOOSEPIPE, ProjectArt.CAT, ProjectArt.LAUNCHER, ProjectArt.STONES, ProjectArt.EGG,
            ADD_ICON, TamaToolIcons.PALETTE, TamaToolIcons.EXPORT, TamaToolIcons.IMPORT,
        ) + DayIcons.FACES

        newIcons.forEach { (name, grid) ->
            assertTrue("$name duplicates an existing icon", grid !in existing)
        }
    }
}
