package app.olauncher.data

import android.content.Context
import android.content.SharedPreferences
import android.view.Gravity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import app.olauncher.helper.BlockItems

class Prefs(context: Context) {
    companion object {
        const val FILE_NAME = "app.olauncher"
        const val MAX_HOME_PAGES = 5

        /** What's kept for each home app slot, as "<field>_<slot>" (and "_P<page>" after page 1) */
        private val SLOT_FIELDS = listOf("APP_NAME", "APP_PACKAGE", "APP_ACTIVITY_CLASS_NAME", "APP_USER", "IS_SHORTCUT", "SHORTCUT_ID")
    }

    private val PREFS_FILENAME = FILE_NAME

    private val FIRST_OPEN = "FIRST_OPEN"
    private val FIRST_OPEN_TIME = "FIRST_OPEN_TIME"
    private val FIRST_SETTINGS_OPEN = "FIRST_SETTINGS_OPEN"
    private val FIRST_HIDE = "FIRST_HIDE"
    private val USER_STATE = "USER_STATE"
    private val LOCK_MODE = "LOCK_MODE"
    private val LOCK_MODE_PENDING = "LOCK_MODE_PENDING"
    private val ACCESSIBILITY_ASKED_FOR = "ACCESSIBILITY_ASKED_FOR"
    private val HOME_APPS_NUM = "HOME_APPS_NUM"
    private val HOME_PAGES = "HOME_PAGES"
    private val HOME_PAGE = "HOME_PAGE"
    private val PAUSE_APPS_ON = "PAUSE_APPS_ON"
    private val PAUSED_APPS = "PAUSED_APPS"
    private val PAUSE_SECONDS = "PAUSE_SECONDS"
    private val USE_FOR_ON = "USE_FOR_ON"
    private val AUTO_SHOW_KEYBOARD = "AUTO_SHOW_KEYBOARD"
    private val OPEN_SINGLE_MATCH = "OPEN_SINGLE_MATCH"
    private val APP_LIST_PIXEL = "APP_LIST_PIXEL"
    private val AUTO_DRAW_SINCE = "AUTO_DRAW_SINCE"
    private val KEYBOARD_MESSAGE = "KEYBOARD_MESSAGE"
    private val DAILY_WALLPAPER = "DAILY_WALLPAPER"
    private val DAILY_WALLPAPER_URL = "DAILY_WALLPAPER_URL"
    private val HOME_ALIGNMENT = "HOME_ALIGNMENT"
    private val HOME_BOTTOM_ALIGNMENT = "HOME_BOTTOM_ALIGNMENT"
    private val APP_LABEL_ALIGNMENT = "APP_LABEL_ALIGNMENT"
    private val STATUS_BAR = "STATUS_BAR"
    private val DATE_TIME_VISIBILITY = "DATE_TIME_VISIBILITY"
    private val SWIPE_LEFT_ENABLED = "SWIPE_LEFT_ENABLED"
    private val SWIPE_RIGHT_ENABLED = "SWIPE_RIGHT_ENABLED"
    private val HIDDEN_APPS = "HIDDEN_APPS"
    private val HIDDEN_APPS_UPDATED = "HIDDEN_APPS_UPDATED"
    private val SHOW_HINT_COUNTER = "SHOW_HINT_COUNTER"
    private val APP_THEME = "APP_THEME"
    private val ABOUT_CLICKED = "ABOUT_CLICKED"
    private val RATE_CLICKED = "RATE_CLICKED"
    private val WALLPAPER_MSG_SHOWN = "WALLPAPER_MSG_SHOWN"
    private val SHARE_SHOWN_TIME = "SHARE_SHOWN_TIME"
    private val SWIPE_DOWN_ACTION = "SWIPE_DOWN_ACTION"
    private val TEXT_SIZE_SCALE = "TEXT_SIZE_SCALE"
    private val T3_TEXT_SCALE = "T3_TEXT_SCALE"
    private val ASSISTANT_TEXT_SCALE = "ASSISTANT_TEXT_SCALE"
    private val PRO_MESSAGE_SHOWN = "PRO_MESSAGE_SHOWN"
    private val HIDE_SET_DEFAULT_LAUNCHER = "HIDE_SET_DEFAULT_LAUNCHER"
    private val SCREEN_TIME_LAST_UPDATED = "SCREEN_TIME_LAST_UPDATED"
    private val WEATHER_ON = "WEATHER_ON"
    private val WEATHER_DATA = "WEATHER_DATA"
    private val WEATHER_LAST_UPDATED = "WEATHER_LAST_UPDATED"
    private val WEATHER_LATITUDE = "WEATHER_LATITUDE"
    private val WEATHER_PLACE = "WEATHER_PLACE"
    private val WEATHER_LONGITUDE = "WEATHER_LONGITUDE"
    private val USAGE_HISTORY_LAST_UPDATED = "USAGE_HISTORY_LAST_UPDATED"
    private val LAUNCHER_RESTART_TIMESTAMP = "LAUNCHER_RECREATE_TIMESTAMP"
    private val SHOWN_ON_DAY_OF_YEAR = "SHOWN_ON_DAY_OF_YEAR"
    private val HOME_BUTTON_SHOW_RECENTS = "HOME_BUTTON_SHOW_RECENTS"
    private val HOME_ON_HOME = "HOME_ON_HOME"
    private val RECENTS_CARD = "RECENTS_CARD"
    private val LOCKDOWN_MODE_ON = "LOCKDOWN_MODE_ON"
    private val LOCKDOWN_PASSWORD_HASH = "LOCKDOWN_PASSWORD_HASH"
    private val LOCKDOWN_APP_DRAWER = "LOCKDOWN_APP_DRAWER"
    private val LOCKDOWN_HOLD_APP = "LOCKDOWN_HOLD_APP"
    private val LOCKDOWN_HIDDEN_APPS = "LOCKDOWN_HIDDEN_APPS"
    private val LOCKDOWN_CHANGE_LAUNCHER = "LOCKDOWN_CHANGE_LAUNCHER"
    private val LOCKDOWN_PASSWORD_RECOVERY = "LOCKDOWN_PASSWORD_RECOVERY"
    private val LOCKDOWN_PASSWORD_PLAINTEXT = "LOCKDOWN_PASSWORD_PLAINTEXT"
    private val RECOVERY_TAP_500 = "RECOVERY_TAP_500"
    private val RECOVERY_CLUE = "RECOVERY_CLUE"
    private val RECOVERY_CLUE_TEXT = "RECOVERY_CLUE_TEXT"
    private val RECOVERY_ESSAY = "RECOVERY_ESSAY"
    private val RECOVERY_PAY = "RECOVERY_PAY"
    private val RECOVERY_PAY_AMOUNT = "RECOVERY_PAY_AMOUNT"
    private val LOCKDOWN_PROTECT = "LOCKDOWN_PROTECT"
    private val LOCKDOWN_BLOCKED_APPS = "LOCKDOWN_BLOCKED_APPS"
    private val LOCKDOWN_SCHEDULES = "LOCKDOWN_SCHEDULES"
    private val LOCKDOWN_UNLOCK = "LOCKDOWN_UNLOCK"
    private val LOCKDOWN_WAIT_MINUTES = "LOCKDOWN_WAIT_MINUTES"
    private val LOCKDOWN_WAIT_REQUESTED_AT = "LOCKDOWN_WAIT_REQUESTED_AT"
    private val LOCKDOWN_WAIT_REQUESTED_ELAPSED = "LOCKDOWN_WAIT_REQUESTED_ELAPSED"
    private val LOCKDOWN_WAIT_BOOT = "LOCKDOWN_WAIT_BOOT"
    private val LOCKDOWN_UNTIL = "LOCKDOWN_UNTIL"
    private val LOCKDOWN_UNTIL_ELAPSED = "LOCKDOWN_UNTIL_ELAPSED"
    private val LOCKDOWN_UNTIL_BOOT = "LOCKDOWN_UNTIL_BOOT"
    private val LOCKDOWN_APP_MODE = "LOCKDOWN_APP_MODE"
    private val LOCKDOWN_ALLOWED_APPS = "LOCKDOWN_ALLOWED_APPS"
    private val LOCKDOWN_ESSENTIALS = "LOCKDOWN_ESSENTIALS"
    private val LOCKDOWN_BLOCK_NEW = "LOCKDOWN_BLOCK_NEW"
    private val LOCKDOWN_BLOCK_NEW_SINCE = "LOCKDOWN_BLOCK_NEW_SINCE"
    private val LOCKDOWN_NEW_SEEN = "LOCKDOWN_NEW_SEEN"
    private val LOCKDOWN_KEEP_HOME = "LOCKDOWN_KEEP_HOME"
    private val LOCKDOWN_SITES = "LOCKDOWN_SITES"
    private val LOCKDOWN_ITEMS = "LOCKDOWN_ITEMS"
    private val FEWER_SCREEN_CHANGES = "FEWER_SCREEN_CHANGES"
    private val SCREEN_OFF_CHECK_SECONDS = "SCREEN_OFF_CHECK_SECONDS"
    private val MUSIC_BACKUP_MINUTES = "MUSIC_BACKUP_MINUTES"
    private val NEWS_MINUTES = "NEWS_MINUTES"
    private val LOCKDOWN_ITEMS_PER_DEVICE = "LOCKDOWN_ITEMS_PER_DEVICE"
    private val LOCKDOWN_PLACES = "LOCKDOWN_PLACES"
    private val LOCKDOWN_GRAYSCALE = "LOCKDOWN_GRAYSCALE"
    private val LOCKDOWN_GRAYSCALE_APPLIED = "LOCKDOWN_GRAYSCALE_APPLIED"
    private val LOCKDOWN_NOTIFICATION = "LOCKDOWN_NOTIFICATION"
    private val LOCKDOWN_SYSTEM_SETTINGS = "LOCKDOWN_SYSTEM_SETTINGS"
    private val LOCKDOWN_HOME_WIDGET = "LOCKDOWN_HOME_WIDGET"
    private val LOCKDOWN_SETUP_OFFERED = "LOCKDOWN_SETUP_OFFERED"
    private val LOCKDOWN_WIDGET_MINUTES = "LOCKDOWN_WIDGET_MINUTES"
    private val PAGE_STYLE = "PAGE_STYLE"
    private val READ_AHEAD = "READ_AHEAD"
    private val READ_AHEAD_MINUTES = "READ_AHEAD_MINUTES"
    private val PROJECTS_SECONDS = "PROJECTS_SECONDS"
    private val LOCKDOWN_BLOCKED_DAYS = "LOCKDOWN_BLOCKED_DAYS"
    private val APP_LIMITS = "APP_LIMITS"
    private val USE_FOR_APPS = "USE_FOR_APPS"
    private val APP_RULES_MIGRATED = "APP_RULES_MIGRATED"

    private val APP_NAME_1 = "APP_NAME_1"
    private val APP_NAME_2 = "APP_NAME_2"
    private val APP_NAME_3 = "APP_NAME_3"
    private val APP_NAME_4 = "APP_NAME_4"
    private val APP_NAME_5 = "APP_NAME_5"
    private val APP_NAME_6 = "APP_NAME_6"
    private val APP_NAME_7 = "APP_NAME_7"
    private val APP_NAME_8 = "APP_NAME_8"
    private val APP_PACKAGE_1 = "APP_PACKAGE_1"
    private val APP_PACKAGE_2 = "APP_PACKAGE_2"
    private val APP_PACKAGE_3 = "APP_PACKAGE_3"
    private val APP_PACKAGE_4 = "APP_PACKAGE_4"
    private val APP_PACKAGE_5 = "APP_PACKAGE_5"
    private val APP_PACKAGE_6 = "APP_PACKAGE_6"
    private val APP_PACKAGE_7 = "APP_PACKAGE_7"
    private val APP_PACKAGE_8 = "APP_PACKAGE_8"
    private val APP_ACTIVITY_CLASS_NAME_1 = "APP_ACTIVITY_CLASS_NAME_1"
    private val APP_ACTIVITY_CLASS_NAME_2 = "APP_ACTIVITY_CLASS_NAME_2"
    private val APP_ACTIVITY_CLASS_NAME_3 = "APP_ACTIVITY_CLASS_NAME_3"
    private val APP_ACTIVITY_CLASS_NAME_4 = "APP_ACTIVITY_CLASS_NAME_4"
    private val APP_ACTIVITY_CLASS_NAME_5 = "APP_ACTIVITY_CLASS_NAME_5"
    private val APP_ACTIVITY_CLASS_NAME_6 = "APP_ACTIVITY_CLASS_NAME_6"
    private val APP_ACTIVITY_CLASS_NAME_7 = "APP_ACTIVITY_CLASS_NAME_7"
    private val APP_ACTIVITY_CLASS_NAME_8 = "APP_ACTIVITY_CLASS_NAME_8"
    private val APP_USER_1 = "APP_USER_1"
    private val APP_USER_2 = "APP_USER_2"
    private val APP_USER_3 = "APP_USER_3"
    private val APP_USER_4 = "APP_USER_4"
    private val APP_USER_5 = "APP_USER_5"
    private val APP_USER_6 = "APP_USER_6"
    private val APP_USER_7 = "APP_USER_7"
    private val APP_USER_8 = "APP_USER_8"

    private val APP_NAME_SWIPE_LEFT = "APP_NAME_SWIPE_LEFT"
    private val APP_NAME_SWIPE_RIGHT = "APP_NAME_SWIPE_RIGHT"
    private val APP_PACKAGE_SWIPE_LEFT = "APP_PACKAGE_SWIPE_LEFT"
    private val APP_PACKAGE_SWIPE_RIGHT = "APP_PACKAGE_SWIPE_RIGHT"
    private val APP_ACTIVITY_CLASS_NAME_SWIPE_LEFT = "APP_ACTIVITY_CLASS_NAME_SWIPE_LEFT"
    private val APP_ACTIVITY_CLASS_NAME_SWIPE_RIGHT = "APP_ACTIVITY_CLASS_NAME_SWIPE_RIGHT"
    private val APP_USER_SWIPE_LEFT = "APP_USER_SWIPE_LEFT"
    private val APP_USER_SWIPE_RIGHT = "APP_USER_SWIPE_RIGHT"
    private val CLOCK_APP_PACKAGE = "CLOCK_APP_PACKAGE"
    private val CLOCK_APP_USER = "CLOCK_APP_USER"
    private val CLOCK_APP_CLASS_NAME = "CLOCK_APP_CLASS_NAME"
    private val CALENDAR_APP_PACKAGE = "CALENDAR_APP_PACKAGE"
    private val CALENDAR_APP_USER = "CALENDAR_APP_USER"
    private val CALENDAR_APP_CLASS_NAME = "CALENDAR_APP_CLASS_NAME"
    private val SCREEN_TIME_APP_PACKAGE = "SCREEN_TIME_APP_PACKAGE"
    private val SCREEN_TIME_APP_USER = "SCREEN_TIME_APP_USER"
    private val SCREEN_TIME_APP_CLASS_NAME = "SCREEN_TIME_APP_CLASS_NAME"

    private val IS_SHORTCUT_1 = "IS_SHORTCUT_1"
    private val SHORTCUT_ID_1 = "SHORTCUT_ID_1"
    private val IS_SHORTCUT_2 = "IS_SHORTCUT_2"
    private val SHORTCUT_ID_2 = "SHORTCUT_ID_2"
    private val IS_SHORTCUT_3 = "IS_SHORTCUT_3"
    private val SHORTCUT_ID_3 = "SHORTCUT_ID_3"
    private val IS_SHORTCUT_4 = "IS_SHORTCUT_4"
    private val SHORTCUT_ID_4 = "SHORTCUT_ID_4"
    private val IS_SHORTCUT_5 = "IS_SHORTCUT_5"
    private val SHORTCUT_ID_5 = "SHORTCUT_ID_5"
    private val IS_SHORTCUT_6 = "IS_SHORTCUT_6"
    private val SHORTCUT_ID_6 = "SHORTCUT_ID_6"
    private val IS_SHORTCUT_7 = "IS_SHORTCUT_7"
    private val SHORTCUT_ID_7 = "SHORTCUT_ID_7"
    private val IS_SHORTCUT_8 = "IS_SHORTCUT_8"
    private val SHORTCUT_ID_8 = "SHORTCUT_ID_8"

    private val SHORTCUT_ID_SWIPE_LEFT = "SHORTCUT_ID_SWIPE_LEFT"
    private val IS_SHORTCUT_SWIPE_LEFT = "IS_SHORTCUT_SWIPE_LEFT"
    private val SHORTCUT_ID_SWIPE_RIGHT = "SHORTCUT_ID_SWIPE_RIGHT"
    private val IS_SHORTCUT_SWIPE_RIGHT = "IS_SHORTCUT_SWIPE_RIGHT"

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_FILENAME, 0)

    var firstOpen: Boolean
        get() = prefs.getBoolean(FIRST_OPEN, true)
        set(value) = prefs.edit { putBoolean(FIRST_OPEN, value).apply() }

    var firstOpenTime: Long
        get() = prefs.getLong(FIRST_OPEN_TIME, 0L)
        set(value) = prefs.edit { putLong(FIRST_OPEN_TIME, value).apply() }

    var firstSettingsOpen: Boolean
        get() = prefs.getBoolean(FIRST_SETTINGS_OPEN, true)
        set(value) = prefs.edit { putBoolean(FIRST_SETTINGS_OPEN, value).apply() }

    var firstHide: Boolean
        get() = prefs.getBoolean(FIRST_HIDE, true)
        set(value) = prefs.edit { putBoolean(FIRST_HIDE, value).apply() }

    var userState: String
        get() = prefs.getString(USER_STATE, Constants.UserState.START).toString()
        set(value) = prefs.edit { putString(USER_STATE, value).apply() }

    var lockModeOn: Boolean
        get() = prefs.getBoolean(LOCK_MODE, false)
        set(value) = prefs.edit { putBoolean(LOCK_MODE, value).apply() }

    /**
     * The setting that asked for the accessibility service while it was off (double tap to lock, or home
     * for recents), to turn on once it's enabled; empty when none is waiting. Before, only double tap
     * could wait, as a flag of its own.
     */
    var accessibilityAskedFor: String
        get() = prefs.getString(ACCESSIBILITY_ASKED_FOR, null) ?: if (prefs.getBoolean(LOCK_MODE_PENDING, false)) "lock" else ""
        set(value) = prefs.edit { putString(ACCESSIBILITY_ASKED_FOR, value).remove(LOCK_MODE_PENDING).apply() }

    var autoShowKeyboard: Boolean
        get() = prefs.getBoolean(AUTO_SHOW_KEYBOARD, true)
        set(value) = prefs.edit { putBoolean(AUTO_SHOW_KEYBOARD, value).apply() }

    /** The app list's search opens an app once it's the only match */
    var openSingleMatch: Boolean
        get() = prefs.getBoolean(OPEN_SINGLE_MATCH, true)
        set(value) = prefs.edit { putBoolean(OPEN_SINGLE_MATCH, value).apply() }

    var appListPixel: Boolean
        get() = prefs.getBoolean(APP_LIST_PIXEL, true)
        set(value) = prefs.edit { putBoolean(APP_LIST_PIXEL, value).apply() }

    val autoDrawSince: Long
        get() = prefs.getLong(AUTO_DRAW_SINCE, 0L)

    var autoDraw: Boolean
        get() = autoDrawSince > 0L
        set(value) {
            if (value != autoDraw) prefs.edit { putLong(AUTO_DRAW_SINCE, if (value) System.currentTimeMillis() else 0L).apply() }
        }

    var keyboardMessageShown: Boolean
        get() = prefs.getBoolean(KEYBOARD_MESSAGE, false)
        set(value) = prefs.edit { putBoolean(KEYBOARD_MESSAGE, value).apply() }

    var dailyWallpaper: Boolean
        get() = prefs.getBoolean(DAILY_WALLPAPER, false)
        set(value) = prefs.edit { putBoolean(DAILY_WALLPAPER, value).apply() }

    var dailyWallpaperUrl: String
        get() = prefs.getString(DAILY_WALLPAPER_URL, "").toString()
        set(value) = prefs.edit { putString(DAILY_WALLPAPER_URL, value).apply() }

    var homeAppsNum: Int
        get() = prefs.getInt(HOME_APPS_NUM, 4)
        set(value) = prefs.edit { putInt(HOME_APPS_NUM, value).apply() }

    var homePages: Int
        get() = prefs.getInt(HOME_PAGES, 1).coerceIn(1, MAX_HOME_PAGES)
        set(value) = prefs.edit { putInt(HOME_PAGES, value).apply() }

    /** Page currently shown on the home screen; home app slots below are read and written for this page. */
    var homePage: Int
        get() = prefs.getInt(HOME_PAGE, 0).coerceIn(0, homePages - 1)
        set(value) = prefs.edit { putInt(HOME_PAGE, value).apply() }

    /** The first page keeps the original keys so existing home apps stay on it. */
    private fun slotKey(key: String, page: Int) = if (page == 0) key else "${key}_P$page"

    private fun page(key: String) = slotKey(key, homePage)

    var homeAlignment: Int
        get() = prefs.getInt(HOME_ALIGNMENT, Gravity.START)
        set(value) = prefs.edit { putInt(HOME_ALIGNMENT, value).apply() }

    var homeBottomAlignment: Boolean
        get() = prefs.getBoolean(HOME_BOTTOM_ALIGNMENT, false)
        set(value) = prefs.edit { putBoolean(HOME_BOTTOM_ALIGNMENT, value).apply() }

    var appLabelAlignment: Int
        get() = prefs.getInt(APP_LABEL_ALIGNMENT, Gravity.START)
        set(value) = prefs.edit { putInt(APP_LABEL_ALIGNMENT, value).apply() }

    var showStatusBar: Boolean
        get() = prefs.getBoolean(STATUS_BAR, false)
        set(value) = prefs.edit { putBoolean(STATUS_BAR, value).apply() }

    var dateTimeVisibility: Int
        get() = prefs.getInt(DATE_TIME_VISIBILITY, Constants.DateTime.ON)
        set(value) = prefs.edit { putInt(DATE_TIME_VISIBILITY, value).apply() }

    var swipeLeftEnabled: Boolean
        get() = prefs.getBoolean(SWIPE_LEFT_ENABLED, true)
        set(value) = prefs.edit { putBoolean(SWIPE_LEFT_ENABLED, value).apply() }

    var swipeRightEnabled: Boolean
        get() = prefs.getBoolean(SWIPE_RIGHT_ENABLED, true)
        set(value) = prefs.edit { putBoolean(SWIPE_RIGHT_ENABLED, value).apply() }

    var appTheme: Int
        get() = prefs.getInt(APP_THEME, AppCompatDelegate.MODE_NIGHT_YES)
        set(value) = prefs.edit { putInt(APP_THEME, value).apply() }

    var textSizeScale: Float
        get() = prefs.getFloat(TEXT_SIZE_SCALE, 1.0f)
        set(value) = prefs.edit { putFloat(TEXT_SIZE_SCALE, value).apply() }

    var t3TextScale: Float
        get() = prefs.getFloat(T3_TEXT_SCALE, 1.3f)
        set(value) {
            if (!prefs.contains(ASSISTANT_TEXT_SCALE)) assistantTextScale = t3TextScale
            prefs.edit { putFloat(T3_TEXT_SCALE, value).apply() }
        }

    var assistantTextScale: Float
        get() = prefs.getFloat(ASSISTANT_TEXT_SCALE, t3TextScale)
        set(value) = prefs.edit { putFloat(ASSISTANT_TEXT_SCALE, value).apply() }

    var proMessageShown: Boolean
        get() = prefs.getBoolean(PRO_MESSAGE_SHOWN, false)
        set(value) = prefs.edit { putBoolean(PRO_MESSAGE_SHOWN, value).apply() }

    var hideSetDefaultLauncher: Boolean
        get() = prefs.getBoolean(HIDE_SET_DEFAULT_LAUNCHER, false)
        set(value) = prefs.edit { putBoolean(HIDE_SET_DEFAULT_LAUNCHER, value).apply() }

    var screenTimeLastUpdated: Long
        get() = prefs.getLong(SCREEN_TIME_LAST_UPDATED, 0L)
        set(value) = prefs.edit { putLong(SCREEN_TIME_LAST_UPDATED, value).apply() }

    var weatherOn: Boolean
        get() = prefs.getBoolean(WEATHER_ON, false)
        set(value) = prefs.edit { putBoolean(WEATHER_ON, value).apply() }

    /** Open-Meteo response for the last forecast fetched, see Weather.cached. */
    var weatherData: String
        get() = prefs.getString(WEATHER_DATA, "").toString()
        set(value) = prefs.edit { putString(WEATHER_DATA, value).apply() }

    var weatherLastUpdated: Long
        get() = prefs.getLong(WEATHER_LAST_UPDATED, 0L)
        set(value) = prefs.edit { putLong(WEATHER_LAST_UPDATED, value).apply() }

    /** Suburb or town of the last known position. */
    var weatherPlace: String
        get() = prefs.getString(WEATHER_PLACE, "").toString()
        set(value) = prefs.edit { putString(WEATHER_PLACE, value).apply() }

    /** Last known position, NaN until the first fix. */
    var weatherLatitude: Float
        get() = prefs.getFloat(WEATHER_LATITUDE, Float.NaN)
        set(value) = prefs.edit { putFloat(WEATHER_LATITUDE, value).apply() }

    var weatherLongitude: Float
        get() = prefs.getFloat(WEATHER_LONGITUDE, Float.NaN)
        set(value) = prefs.edit { putFloat(WEATHER_LONGITUDE, value).apply() }

    var usageHistoryLastUpdated: Long
        get() = prefs.getLong(USAGE_HISTORY_LAST_UPDATED, 0L)
        set(value) = prefs.edit { putLong(USAGE_HISTORY_LAST_UPDATED, value).apply() }

    var launcherRestartTimestamp: Long
        get() = prefs.getLong(LAUNCHER_RESTART_TIMESTAMP, 0L)
        set(value) = prefs.edit { putLong(LAUNCHER_RESTART_TIMESTAMP, value).apply() }

    var shownOnDayOfYear: Int
        get() = prefs.getInt(SHOWN_ON_DAY_OF_YEAR, 0)
        set(value) = prefs.edit { putInt(SHOWN_ON_DAY_OF_YEAR, value).apply() }

    /**
     * Home on Home: Nothing, Recent apps or Where I was (the default). Before, a switch for recent apps: on became
     * Recent apps, off Where I was.
     */
    var homeOnHome: app.olauncher.helper.WhereIWas.Choice
        get() = app.olauncher.helper.WhereIWas.choice(
            if (prefs.contains(HOME_ON_HOME)) prefs.getInt(HOME_ON_HOME, -1) else null,
            if (prefs.contains(HOME_BUTTON_SHOW_RECENTS)) prefs.getBoolean(HOME_BUTTON_SHOW_RECENTS, false) else null)
        set(value) = prefs.edit { putInt(HOME_ON_HOME, value.code).remove(HOME_BUTTON_SHOW_RECENTS).apply() }

    var recentsCard: Boolean
        get() = prefs.getBoolean(RECENTS_CARD, true)
        set(value) = prefs.edit { putBoolean(RECENTS_CARD, value).apply() }

    var lockdownModeOn: Boolean
        get() = prefs.getBoolean(LOCKDOWN_MODE_ON, false)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_MODE_ON, value).apply() }

    var lockdownPasswordHash: String
        get() = prefs.getString(LOCKDOWN_PASSWORD_HASH, "").toString()
        set(value) = prefs.edit { putString(LOCKDOWN_PASSWORD_HASH, value).apply() }

    val isLockdownPasswordSet: Boolean
        get() = lockdownPasswordHash.isNotEmpty()

    var lockdownAppDrawer: Boolean
        get() = prefs.getBoolean(LOCKDOWN_APP_DRAWER, true)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_APP_DRAWER, value).apply() }

    var lockdownHoldApp: Boolean
        get() = prefs.getBoolean(LOCKDOWN_HOLD_APP, true)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_HOLD_APP, value).apply() }

    var lockdownHiddenApps: Boolean
        get() = prefs.getBoolean(LOCKDOWN_HIDDEN_APPS, true)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_HIDDEN_APPS, value).apply() }

    var lockdownChangeLauncher: Boolean
        get() = prefs.getBoolean(LOCKDOWN_CHANGE_LAUNCHER, true)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_CHANGE_LAUNCHER, value).apply() }

    var passwordRecoveryEnabled: Boolean
        get() = prefs.getBoolean(LOCKDOWN_PASSWORD_RECOVERY, false)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_PASSWORD_RECOVERY, value).apply() }

    var lockdownPasswordPlaintext: String
        get() = prefs.getString(LOCKDOWN_PASSWORD_PLAINTEXT, "").toString()
        set(value) = prefs.edit { putString(LOCKDOWN_PASSWORD_PLAINTEXT, value).apply() }

    var recoveryTap500: Boolean
        get() = prefs.getBoolean(RECOVERY_TAP_500, false)
        set(value) = prefs.edit { putBoolean(RECOVERY_TAP_500, value).apply() }

    var recoveryClue: Boolean
        get() = prefs.getBoolean(RECOVERY_CLUE, false)
        set(value) = prefs.edit { putBoolean(RECOVERY_CLUE, value).apply() }

    var recoveryClueText: String
        get() = prefs.getString(RECOVERY_CLUE_TEXT, "").toString()
        set(value) = prefs.edit { putString(RECOVERY_CLUE_TEXT, value).apply() }

    var recoveryEssay: Boolean
        get() = prefs.getBoolean(RECOVERY_ESSAY, false)
        set(value) = prefs.edit { putBoolean(RECOVERY_ESSAY, value).apply() }


    var recoveryPay: Boolean
        get() = prefs.getBoolean(RECOVERY_PAY, false)
        set(value) = prefs.edit { putBoolean(RECOVERY_PAY, value).apply() }

    var recoveryPayAmount: Int
        get() = prefs.getInt(RECOVERY_PAY_AMOUNT, 0)
        set(value) = prefs.edit { putInt(RECOVERY_PAY_AMOUNT, value).apply() }

    /** Lockdown also guards JLauncher's own app info and accessibility pages */
    var lockdownProtect: Boolean
        get() = prefs.getBoolean(LOCKDOWN_PROTECT, false)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_PROTECT, value) }

    /** The phone's apps that can't be opened while lockdown is on: their phone switches in [lockdownItems] */
    var lockdownBlockedApps: Set<String>
        get() = lockdownView().phoneApps
        set(value) {
            val now = System.currentTimeMillis()
            var items = lockdownItems
            val old = BlockItems.phoneApps(BlockItems.matched(items))
            (value - old).forEach { pkg ->
                // An item already known by this package keeps its name
                val known = items.values.firstOrNull { it.kind == BlockItems.Kind.APP && it.pkg == pkg }
                items = BlockItems.set(items, BlockItems.Kind.APP, known?.name ?: appName(pkg), phone = true, mac = null, now = now, pkg = pkg)
            }
            (old - value).forEach { pkg ->
                items.values.filter { it.kind == BlockItems.Kind.APP && it.pkg == pkg }.forEach {
                    items = BlockItems.set(items, it.kind, it.name, phone = false, mac = null, now = now)
                }
            }
            lockdownItems = items
        }

    private val appContext = context.applicationContext

    /** An app's name on the phone, for its item in the shared list */
    fun appName(pkg: String): String = runCatching {
        val pm = appContext.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /**
     * Apps and sites lockdown blocks ([BlockItems]), each with a switch for every device. The first time,
     * it's made from the lists kept before; a list from before each device had its own switch is set to
     * block as it did then ([BlockItems.perDevice]).
     */
    var lockdownItems: Map<String, BlockItems.Item>
        get() {
            var items = if (!prefs.contains(LOCKDOWN_ITEMS)) {
                var made = emptyMap<String, BlockItems.Item>()
                prefs.getStringSet(LOCKDOWN_BLOCKED_APPS, emptySet())!!.forEach { pkg ->
                    made = BlockItems.set(made, BlockItems.Kind.APP, appName(pkg), phone = true, mac = null, now = 1, pkg = pkg)
                }
                prefs.getStringSet(LOCKDOWN_SITES, emptySet())!!.forEach { site ->
                    made = BlockItems.set(made, BlockItems.Kind.SITE, site, phone = true, mac = true, now = 1)
                }
                made
            } else BlockItems.decode(prefs.getString(LOCKDOWN_ITEMS, null))
            if (!prefs.getBoolean(LOCKDOWN_ITEMS_PER_DEVICE, false)) {
                items = BlockItems.perDevice(items, System.currentTimeMillis())
                prefs.edit { putString(LOCKDOWN_ITEMS, BlockItems.encode(items)).putBoolean(LOCKDOWN_ITEMS_PER_DEVICE, true) }
            } else if (!prefs.contains(LOCKDOWN_ITEMS)) prefs.edit { putString(LOCKDOWN_ITEMS, BlockItems.encode(items)) }
            return items
        }
        set(value) = prefs.edit { putString(LOCKDOWN_ITEMS, BlockItems.encode(value)) }

    var fewerScreenChanges: Boolean
        get() = prefs.getBoolean(FEWER_SCREEN_CHANGES, true)
        set(value) = prefs.edit { putBoolean(FEWER_SCREEN_CHANGES, value) }

    var screenOffCheckSeconds: Int
        get() = prefs.getInt(SCREEN_OFF_CHECK_SECONDS, 15)
        set(value) = prefs.edit { putInt(SCREEN_OFF_CHECK_SECONDS, value) }

    var musicBackupMinutes: Int
        get() = prefs.getInt(MUSIC_BACKUP_MINUTES, 0)
        set(value) = prefs.edit { putInt(MUSIC_BACKUP_MINUTES, value) }

    var newsMinutes: Int
        get() = prefs.getInt(NEWS_MINUTES, 1)
        set(value) = prefs.edit { putInt(NEWS_MINUTES, value) }

    val lockdownItemsText: String?
        get() = if (prefs.getBoolean(LOCKDOWN_ITEMS_PER_DEVICE, false)) prefs.getString(LOCKDOWN_ITEMS, null) else null

    /** [lockdownItems] with what the phone blocks worked out, kept while the list is unchanged */
    fun lockdownView(): BlockItems.View {
        val text = prefs.getString(LOCKDOWN_ITEMS, null)
        if (text != null && prefs.getBoolean(LOCKDOWN_ITEMS_PER_DEVICE, false)) return BlockItems.view(text)
        return BlockItems.View(lockdownItems)
    }

    /** When lockdown turns on by itself, as written by [app.olauncher.helper.Lockdown.formatSchedules] */
    var lockdownSchedules: String
        get() = prefs.getString(LOCKDOWN_SCHEDULES, "").orEmpty()
        set(value) = prefs.edit { putString(LOCKDOWN_SCHEDULES, value) }

    /**
     * How lockdown is loosened, a [app.olauncher.helper.Lockdown.Unlock] ordinal. Before there was a
     * choice, a password set meant the password.
     */
    var lockdownUnlock: Int
        get() = prefs.getInt(LOCKDOWN_UNLOCK, -1).takeIf { it >= 0 }
            ?: (if (isLockdownPasswordSet) 1 else 0)
        set(value) = prefs.edit { putInt(LOCKDOWN_UNLOCK, value) }

    var lockdownWaitMinutes: Int
        get() = prefs.getInt(LOCKDOWN_WAIT_MINUTES, 15)
        set(value) = prefs.edit { putInt(LOCKDOWN_WAIT_MINUTES, value) }

    /** When the current wait to unlock was started (wall clock), or 0 */
    var lockdownWaitRequestedAt: Long
        get() = prefs.getLong(LOCKDOWN_WAIT_REQUESTED_AT, 0L)
        set(value) = prefs.edit { putLong(LOCKDOWN_WAIT_REQUESTED_AT, value) }

    /** The same start on the clock that can't be changed, and the boot count it belongs to */
    var lockdownWaitRequestedElapsed: Long
        get() = prefs.getLong(LOCKDOWN_WAIT_REQUESTED_ELAPSED, 0L)
        set(value) = prefs.edit { putLong(LOCKDOWN_WAIT_REQUESTED_ELAPSED, value) }

    var lockdownWaitBoot: Int
        get() = prefs.getInt(LOCKDOWN_WAIT_BOOT, -1)
        set(value) = prefs.edit { putInt(LOCKDOWN_WAIT_BOOT, value) }

    /** When a timed lockdown ends (wall clock), or 0 */
    var lockdownUntil: Long
        get() = prefs.getLong(LOCKDOWN_UNTIL, 0L)
        set(value) = prefs.edit { putLong(LOCKDOWN_UNTIL, value) }

    /** The same end on the clock that can't be changed, for as long as the phone isn't restarted */
    var lockdownUntilElapsed: Long
        get() = prefs.getLong(LOCKDOWN_UNTIL_ELAPSED, 0L)
        set(value) = prefs.edit { putLong(LOCKDOWN_UNTIL_ELAPSED, value) }

    /** During lockdown: 0 blocks [lockdownBlockedApps], 1 allows only [lockdownAllowedApps] */
    var lockdownAppMode: Int
        get() = prefs.getInt(LOCKDOWN_APP_MODE, 0)
        set(value) = prefs.edit { putInt(LOCKDOWN_APP_MODE, value) }

    var lockdownAllowedApps: Set<String>
        get() = prefs.getStringSet(LOCKDOWN_ALLOWED_APPS, emptySet())!!.toSet()
        set(value) = prefs.edit { putStringSet(LOCKDOWN_ALLOWED_APPS, value.toSet()) }

    /** Apps always allowed with the allowlist */
    var lockdownEssentials: Set<String>
        get() = prefs.getStringSet(LOCKDOWN_ESSENTIALS, emptySet())!!.toSet()
        set(value) = prefs.edit { putStringSet(LOCKDOWN_ESSENTIALS, value.toSet()) }

    /** The phone's apps blocked even on breaks (hardcore) */
    val lockdownHardApps: Set<String> get() = lockdownView().phoneHardApps

    /** New phone apps start blocked: ones first installed after [lockdownBlockNewSince] */
    var lockdownBlockNew: Boolean
        get() = prefs.getBoolean(LOCKDOWN_BLOCK_NEW, false)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_BLOCK_NEW, value) }

    var lockdownBlockNewSince: Long
        get() = prefs.getLong(LOCKDOWN_BLOCK_NEW_SINCE, 0L)
        set(value) = prefs.edit { putLong(LOCKDOWN_BLOCK_NEW_SINCE, value) }

    /** New apps already blocked once, so unblocking one sticks */
    var lockdownNewSeen: Set<String>
        get() = prefs.getStringSet(LOCKDOWN_NEW_SEEN, emptySet())!!.toSet()
        set(value) = prefs.edit { putStringSet(LOCKDOWN_NEW_SEEN, value.toSet()) }

    /** During lockdown, JLauncher takes Home back if another launcher has become the default */
    var lockdownKeepHome: Boolean
        get() = prefs.getBoolean(LOCKDOWN_KEEP_HOME, false)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_KEEP_HOME, value) }

    /** Websites blocked during lockdown, as hosts ("reddit.com") */
    var lockdownSites: Set<String>
        get() = lockdownView().phoneSites
        set(value) {
            val now = System.currentTimeMillis()
            var items = lockdownItems
            val old = BlockItems.phoneSites(BlockItems.matched(items))
            (value - old).forEach { items = BlockItems.block(items, BlockItems.Kind.SITE, it, true, now) }
            (old - value).forEach { items = BlockItems.block(items, BlockItems.Kind.SITE, it, false, now) }
            lockdownItems = items
        }

    // --- The Mac, breaks, screen time triggers, ending early ---

    private fun str(key: String) = prefs.getString(key, "").orEmpty()
    private fun putStr(key: String, value: String) = prefs.edit { putString(key, value) }

    /**
     * The Mac's own lockdown from before there was one lockdown: on until turned off, and a timed end
     * (wall clock). Read once, by Lockdown.foldOldDevices, then cleared; the TV's and their breaks too.
     */
    var lockdownMacModeOn: Boolean
        get() = prefs.getBoolean("LOCKDOWN_MAC_MODE_ON", false)
        set(value) = prefs.edit { putBoolean("LOCKDOWN_MAC_MODE_ON", value) }

    var lockdownMacUntil: Long
        get() = prefs.getLong("LOCKDOWN_MAC_UNTIL", 0L)
        set(value) = prefs.edit { putLong("LOCKDOWN_MAC_UNTIL", value) }

    /** The TV's own lockdown, kept here like the Mac's */
    var lockdownTvModeOn: Boolean
        get() = prefs.getBoolean("LOCKDOWN_TV_MODE_ON", false)
        set(value) = prefs.edit { putBoolean("LOCKDOWN_TV_MODE_ON", value) }

    var lockdownTvUntil: Long
        get() = prefs.getLong("LOCKDOWN_TV_UNTIL", 0L)
        set(value) = prefs.edit { putLong("LOCKDOWN_TV_UNTIL", value) }

    /** When the lockdown on now started (wall clock), or 0 while it's off: automatic breaks count from here */
    var lockdownOnSince: Long
        get() = prefs.getLong("LOCKDOWN_ON_SINCE", 0L)
        set(value) = prefs.edit { putLong("LOCKDOWN_ON_SINCE", value) }

    /** The end of an automatic break that was ended early, so it isn't taken again */
    var lockdownAutoBreakSkip: Long
        get() = prefs.getLong("LOCKDOWN_AUTO_BREAK_SKIP", 0L)
        set(value) = prefs.edit { putLong("LOCKDOWN_AUTO_BREAK_SKIP", value) }

    /** Screen time that turns lockdown on, as written by [app.olauncher.helper.Lockdown.formatTriggers] */
    var lockdownTriggers: String
        get() = str("LOCKDOWN_TRIGGERS")
        set(value) = putStr("LOCKDOWN_TRIGGERS", value)

    /** The lockdowns screen time has started, as written by [app.olauncher.helper.Lockdown.formatWindows] */
    var lockdownTriggerBlocks: String
        get() = str("LOCKDOWN_TRIGGER_BLOCKS")
        set(value) = putStr("LOCKDOWN_TRIGGER_BLOCKS", value)

    /** Which triggers have gone off on which day, so each goes off once a day */
    var lockdownTriggerFired: String
        get() = str("LOCKDOWN_TRIGGER_FIRED")
        set(value) = putStr("LOCKDOWN_TRIGGER_FIRED", value)

    /** Breaks' settings ([app.olauncher.helper.Breaks.Config]) */
    var lockdownBreaks: String
        get() = str("LOCKDOWN_BREAKS")
        set(value) = putStr("LOCKDOWN_BREAKS", value)

    /** The breaks taken lately, on both devices */
    var lockdownBreakLog: String
        get() = str("LOCKDOWN_BREAK_LOG")
        set(value) = putStr("LOCKDOWN_BREAK_LOG", value)

    /** When the phone's break ends (wall clock), and the Mac's */
    var lockdownBreakUntil: Long
        get() = prefs.getLong("LOCKDOWN_BREAK_UNTIL", 0L)
        set(value) = prefs.edit { putLong("LOCKDOWN_BREAK_UNTIL", value) }

    /** When the break taken from the pool that's running (or just ran) started, or 0 once it's been counted */
    var lockdownBreakStart: Long
        get() = prefs.getLong("LOCKDOWN_BREAK_START", 0L)
        set(value) = prefs.edit { putLong("LOCKDOWN_BREAK_START", value) }

    /** The break time saved up ([app.olauncher.helper.Breaks.Pool]) */
    var lockdownBreakPool: String
        get() = str("LOCKDOWN_BREAK_POOL")
        set(value) = putStr("LOCKDOWN_BREAK_POOL", value)

    var lockdownMacBreakUntil: Long
        get() = prefs.getLong("LOCKDOWN_MAC_BREAK_UNTIL", 0L)
        set(value) = prefs.edit { putLong("LOCKDOWN_MAC_BREAK_UNTIL", value) }

    var lockdownTvBreakUntil: Long
        get() = prefs.getLong("LOCKDOWN_TV_BREAK_UNTIL", 0L)
        set(value) = prefs.edit { putLong("LOCKDOWN_TV_BREAK_UNTIL", value) }

    /** Whether the Mac's and the TV's own lockdowns from before there was one lockdown have been carried over and cleared */
    var lockdownDevicesFolded: Boolean
        get() = prefs.getBoolean("LOCKDOWN_DEVICES_FOLDED", false)
        set(value) = prefs.edit { putBoolean("LOCKDOWN_DEVICES_FOLDED", value) }

    /** What ending lockdown early (and loosening it) needs, as [app.olauncher.helper.Challenge.encode]; made from the older choice the first time */
    var lockdownChallenge: String
        get() = prefs.getString("LOCKDOWN_CHALLENGE", null) ?: when (prefs.getInt(LOCKDOWN_UNLOCK, -1)) {
            1 -> "PASSWORD:0"
            2 -> "WAIT:$lockdownWaitMinutes"
            0 -> "NONE:0"
            else -> if (isLockdownPasswordSet) "PASSWORD:0" else "NONE:0"
        }
        set(value) = putStr("LOCKDOWN_CHALLENGE", value)

    /** The phrase typed out to end lockdown early or take a break */
    var lockdownPhrase: String
        get() = prefs.getString("LOCKDOWN_PHRASE", null) ?: "I am choosing to give up on what I decided for myself"
        set(value) = putStr("LOCKDOWN_PHRASE", value)

    /** Time spent in lockdown, by day ([app.olauncher.helper.LockdownLog]) */
    var lockdownLog: String
        get() = str("LOCKDOWN_LOG")
        set(value) = putStr("LOCKDOWN_LOG", value)

    /** Places (Social's ids) where lockdown is on */
    var lockdownPlaces: Set<Int>
        get() = prefs.getStringSet(LOCKDOWN_PLACES, emptySet())!!.mapNotNull { it.toIntOrNull() }.toSet()
        set(value) = prefs.edit { putStringSet(LOCKDOWN_PLACES, value.map { it.toString() }.toSet()) }

    var lockdownGrayscale: Boolean
        get() = prefs.getBoolean(LOCKDOWN_GRAYSCALE, false)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_GRAYSCALE, value) }

    /** Whether JLauncher turned grayscale on, so it only turns off what it turned on */
    var lockdownGrayscaleApplied: Boolean
        get() = prefs.getBoolean(LOCKDOWN_GRAYSCALE_APPLIED, false)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_GRAYSCALE_APPLIED, value) }

    var lockdownNotification: Boolean
        get() = prefs.getBoolean(LOCKDOWN_NOTIFICATION, true)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_NOTIFICATION, value) }

    /** Lockdown also leaves Date & time, Default home app, Device admin, battery and Developer options */
    var lockdownSystemSettings: Boolean
        get() = prefs.getBoolean(LOCKDOWN_SYSTEM_SETTINGS, false)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_SYSTEM_SETTINGS, value) }

    /** Whether the setup has been shown once, on first opening Lockdown */
    var lockdownSetupOffered: Boolean
        get() = prefs.getBoolean(LOCKDOWN_SETUP_OFFERED, false)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_SETUP_OFFERED, value) }

    var assistantDrawing: Boolean
        get() = prefs.getBoolean("ASSISTANT_DRAWING", true)
        set(value) = prefs.edit { putBoolean("ASSISTANT_DRAWING", value) }

    var faces: String
        get() = prefs.getString("FACES", null) ?: "assistant"
        set(value) = prefs.edit { putString("FACES", value) }

    var assistantDrawingSize: String
        get() = prefs.getString("ASSISTANT_DRAWING_SIZE", null) ?: "large"
        set(value) = prefs.edit { putString("ASSISTANT_DRAWING_SIZE", value) }

    var faceOpens: String
        get() = prefs.getString("FACE_OPENS", null) ?: "chat"
        set(value) = prefs.edit { putString("FACE_OPENS", value) }

    var bubbleSize: String
        get() = prefs.getString("BUBBLE_SIZE", null) ?: "medium"
        set(value) = prefs.edit { putString("BUBBLE_SIZE", value) }

    var drawingSky: Boolean
        get() = prefs.getBoolean("DRAWING_SKY", true)
        set(value) = prefs.edit { putBoolean("DRAWING_SKY", value) }

    var drawingGlass: Boolean
        get() = prefs.getBoolean("DRAWING_GLASS", true)
        set(value) = prefs.edit { putBoolean("DRAWING_GLASS", value) }

    var skyHot: Int
        get() = prefs.getInt("SKY_HOT", 35)
        set(value) = prefs.edit { putInt("SKY_HOT", value) }

    var skyFrosty: Int
        get() = prefs.getInt("SKY_FROSTY", 2)
        set(value) = prefs.edit { putInt("SKY_FROSTY", value) }

    var skyWindy: Int
        get() = prefs.getInt("SKY_WINDY", 40)
        set(value) = prefs.edit { putInt("SKY_WINDY", value) }

    var homeScene: Boolean
        get() = prefs.getBoolean("HOME_SCENE", true)
        set(value) = prefs.edit { putBoolean("HOME_SCENE", value) }

    var sceneWeather: Boolean
        get() = prefs.getBoolean("SCENE_WEATHER", true)
        set(value) = prefs.edit { putBoolean("SCENE_WEATHER", value) }

    var sceneLight: Boolean
        get() = prefs.getBoolean("SCENE_LIGHT", true)
        set(value) = prefs.edit { putBoolean("SCENE_LIGHT", value) }

    var sceneCreatures: Boolean
        get() = prefs.getBoolean("SCENE_CREATURES", true)
        set(value) = prefs.edit { putBoolean("SCENE_CREATURES", value) }

    var sceneVisits: Boolean
        get() = prefs.getBoolean("SCENE_VISITS", true)
        set(value) = prefs.edit { putBoolean("SCENE_VISITS", value) }

    var sceneVisitDays: Int
        get() = prefs.getInt("SCENE_VISIT_DAYS", 3)
        set(value) = prefs.edit { putInt("SCENE_VISIT_DAYS", value) }

    var sceneMoney: Boolean
        get() = prefs.getBoolean("SCENE_MONEY", true)
        set(value) = prefs.edit { putBoolean("SCENE_MONEY", value) }

    var sceneScreen: Boolean
        get() = prefs.getBoolean("SCENE_SCREEN", true)
        set(value) = prefs.edit { putBoolean("SCENE_SCREEN", value) }

    var sceneLock: Boolean
        get() = prefs.getBoolean("SCENE_LOCK", true)
        set(value) = prefs.edit { putBoolean("SCENE_LOCK", value) }

    var sceneAppointment: Boolean
        get() = prefs.getBoolean("SCENE_APPOINTMENT", true)
        set(value) = prefs.edit { putBoolean("SCENE_APPOINTMENT", value) }

    var sceneAppointmentMinutes: Int
        get() = prefs.getInt("SCENE_APPOINTMENT_MINUTES", 60)
        set(value) = prefs.edit { putInt("SCENE_APPOINTMENT_MINUTES", value) }

    var sceneSigns: Boolean
        get() = prefs.getBoolean("SCENE_SIGNS", true)
        set(value) = prefs.edit { putBoolean("SCENE_SIGNS", value) }

    var sceneWalk: Boolean
        get() = prefs.getBoolean("SCENE_WALK", true)
        set(value) = prefs.edit { putBoolean("SCENE_WALK", value) }

    var sceneAlarm: Boolean
        get() = prefs.getBoolean("SCENE_ALARM", true)
        set(value) = prefs.edit { putBoolean("SCENE_ALARM", value) }

    var scenePhone: Boolean
        get() = prefs.getBoolean("SCENE_PHONE", true)
        set(value) = prefs.edit { putBoolean("SCENE_PHONE", value) }

    var sceneSleepMinutes: Int
        get() = prefs.getInt("SCENE_SLEEP_MINUTES", 10)
        set(value) = prefs.edit { putInt("SCENE_SLEEP_MINUTES", value) }

    var assistantDrawingBadge: String
        get() = prefs.getString("ASSISTANT_DRAWING_BADGE", null) ?: "dot"
        set(value) = prefs.edit { putString("ASSISTANT_DRAWING_BADGE", value) }

    var lockdownHomeWidget: Boolean
        get() = prefs.getBoolean(LOCKDOWN_HOME_WIDGET, false)
        set(value) = prefs.edit { putBoolean(LOCKDOWN_HOME_WIDGET, value) }

    /** A break taken on the phone ends when its screen turns off */
    var lockdownBreakEndsOnScreenOff: Boolean
        get() = prefs.getBoolean("LOCKDOWN_BREAK_ENDS_SCREEN_OFF", true)
        set(value) = prefs.edit { putBoolean("LOCKDOWN_BREAK_ENDS_SCREEN_OFF", value) }

    /** A floating countdown over every app during a break */
    var lockdownBreakBubble: Boolean
        get() = prefs.getBoolean("LOCKDOWN_BREAK_BUBBLE", false)
        set(value) = prefs.edit { putBoolean("LOCKDOWN_BREAK_BUBBLE", value) }

    /** The bubble's size: 0 small, 1 medium, 2 large */
    var lockdownBreakBubbleSize: Int
        get() = prefs.getInt("LOCKDOWN_BREAK_BUBBLE_SIZE", 1)
        set(value) = prefs.edit { putInt("LOCKDOWN_BREAK_BUBBLE_SIZE", value) }

    /** Where the bubble was dragged to, as fractions of the screen; negative until it's moved */
    var lockdownBreakBubbleX: Float
        get() = prefs.getFloat("LOCKDOWN_BREAK_BUBBLE_X", -1f)
        set(value) = prefs.edit { putFloat("LOCKDOWN_BREAK_BUBBLE_X", value) }

    var lockdownBreakBubbleY: Float
        get() = prefs.getFloat("LOCKDOWN_BREAK_BUBBLE_Y", -1f)
        set(value) = prefs.edit { putFloat("LOCKDOWN_BREAK_BUBBLE_Y", value) }

    var pageStyle: String
        get() = prefs.getString(PAGE_STYLE, null) ?: "lists"
        set(value) = prefs.edit { putString(PAGE_STYLE, value) }

    var readAhead: Boolean
        get() = prefs.getBoolean(READ_AHEAD, true)
        set(value) = prefs.edit { putBoolean(READ_AHEAD, value) }

    var readAheadMinutes: Int
        get() = prefs.getInt(READ_AHEAD_MINUTES, app.olauncher.helper.AheadRules.EVERY)
        set(value) = prefs.edit { putInt(READ_AHEAD_MINUTES, value) }

    var projectsSeconds: Int
        get() = app.olauncher.ui.ProjectsLiveRules.seconds(prefs.getInt(PROJECTS_SECONDS, app.olauncher.ui.ProjectsLiveRules.EVERY))
        set(value) = prefs.edit { putInt(PROJECTS_SECONDS, app.olauncher.ui.ProjectsLiveRules.seconds(value)) }

    /** How much a tap on the home widget adds */
    var lockdownWidgetMinutes: Int
        get() = prefs.getInt(LOCKDOWN_WIDGET_MINUTES, 30)
        set(value) = prefs.edit { putInt(LOCKDOWN_WIDGET_MINUTES, value) }

    /** Blocked attempts by day, as {"2026-11-17": 14} */
    var lockdownBlockedDays: String
        get() = prefs.getString(LOCKDOWN_BLOCKED_DAYS, "").orEmpty()
        set(value) = prefs.edit { putString(LOCKDOWN_BLOCKED_DAYS, value) }

    /** Apps' daily limits, as written by [app.olauncher.helper.Limits.formatRules] */
    var appLimits: String
        get() = prefs.getString(APP_LIMITS, "").orEmpty()
        set(value) = prefs.edit { putString(APP_LIMITS, value) }

    /** Apps that ask how long they'll be used for */
    var useForApps: Set<String>
        get() = prefs.getStringSet(USE_FOR_APPS, emptySet())!!.toSet()
        set(value) = prefs.edit { putStringSet(USE_FOR_APPS, value.toSet()) }

    var appRulesMigrated: Boolean
        get() = prefs.getBoolean(APP_RULES_MIGRATED, false)
        set(value) = prefs.edit { putBoolean(APP_RULES_MIGRATED, value) }

    /** The phone's boot count when [lockdownUntilElapsed] was set */
    var lockdownUntilBoot: Int
        get() = prefs.getInt(LOCKDOWN_UNTIL_BOOT, -1)
        set(value) = prefs.edit { putInt(LOCKDOWN_UNTIL_BOOT, value) }

    var hiddenApps: MutableSet<String>
        get() = prefs.getStringSet(HIDDEN_APPS, mutableSetOf()) as MutableSet<String>
        set(value) = prefs.edit { putStringSet(HIDDEN_APPS, value).apply() }

    /** The pause's old on/off for every chosen app, read once to carry it over to each app's own choice (see AppPause.migrate) */
    var pauseAppsOn: Boolean
        get() = prefs.getBoolean(PAUSE_APPS_ON, false)
        set(value) = prefs.edit { putBoolean(PAUSE_APPS_ON, value) }

    /** Apps that get the pause before opening. Copies, since the set SharedPreferences returns mustn't be changed. */
    var pausedApps: Set<String>
        get() = prefs.getStringSet(PAUSED_APPS, emptySet())!!.toSet()
        set(value) = prefs.edit { putStringSet(PAUSED_APPS, value.toSet()) }


    var pauseSeconds: Int
        get() = prefs.getInt(PAUSE_SECONDS, 10)
        set(value) = prefs.edit { putInt(PAUSE_SECONDS, value) }

    /** Each open in a day adds the pause's length again, up to a minute ([app.olauncher.helper.AppPause.grownSeconds]) */
    var pauseGrows: Boolean
        get() = prefs.getBoolean("PAUSE_GROWS", false)
        set(value) = prefs.edit { putBoolean("PAUSE_GROWS", value) }

    /** "Use for a set time"'s old on/off for every chosen app, read once to carry it over (see AppPause.migrate) */
    var useForOn: Boolean
        get() = prefs.getBoolean(USE_FOR_ON, false)
        set(value) = prefs.edit { putBoolean(USE_FOR_ON, value) }

    var hiddenAppsUpdated: Boolean
        get() = prefs.getBoolean(HIDDEN_APPS_UPDATED, false)
        set(value) = prefs.edit { putBoolean(HIDDEN_APPS_UPDATED, value).apply() }

    var toShowHintCounter: Int
        get() = prefs.getInt(SHOW_HINT_COUNTER, 1)
        set(value) = prefs.edit { putInt(SHOW_HINT_COUNTER, value).apply() }

    var aboutClicked: Boolean
        get() = prefs.getBoolean(ABOUT_CLICKED, false)
        set(value) = prefs.edit { putBoolean(ABOUT_CLICKED, value).apply() }

    var rateClicked: Boolean
        get() = prefs.getBoolean(RATE_CLICKED, false)
        set(value) = prefs.edit { putBoolean(RATE_CLICKED, value).apply() }

    var wallpaperMsgShown: Boolean
        get() = prefs.getBoolean(WALLPAPER_MSG_SHOWN, false)
        set(value) = prefs.edit { putBoolean(WALLPAPER_MSG_SHOWN, value).apply() }

    var shareShownTime: Long
        get() = prefs.getLong(SHARE_SHOWN_TIME, 0L)
        set(value) = prefs.edit { putLong(SHARE_SHOWN_TIME, value).apply() }

    var swipeDownAction: Int
        get() = prefs.getInt(SWIPE_DOWN_ACTION, Constants.SwipeDownAction.NOTIFICATIONS)
        set(value) = prefs.edit { putInt(SWIPE_DOWN_ACTION, value).apply() }

    var appName1: String
        get() = prefs.getString(page(APP_NAME_1), "").toString()
        set(value) = prefs.edit { putString(page(APP_NAME_1), value).apply() }

    var appName2: String
        get() = prefs.getString(page(APP_NAME_2), "").toString()
        set(value) = prefs.edit { putString(page(APP_NAME_2), value).apply() }

    var appName3: String
        get() = prefs.getString(page(APP_NAME_3), "").toString()
        set(value) = prefs.edit { putString(page(APP_NAME_3), value).apply() }

    var appName4: String
        get() = prefs.getString(page(APP_NAME_4), "").toString()
        set(value) = prefs.edit { putString(page(APP_NAME_4), value).apply() }

    var appName5: String
        get() = prefs.getString(page(APP_NAME_5), "").toString()
        set(value) = prefs.edit { putString(page(APP_NAME_5), value).apply() }

    var appName6: String
        get() = prefs.getString(page(APP_NAME_6), "").toString()
        set(value) = prefs.edit { putString(page(APP_NAME_6), value).apply() }

    var appName7: String
        get() = prefs.getString(page(APP_NAME_7), "").toString()
        set(value) = prefs.edit { putString(page(APP_NAME_7), value).apply() }

    var appName8: String
        get() = prefs.getString(page(APP_NAME_8), "").toString()
        set(value) = prefs.edit { putString(page(APP_NAME_8), value).apply() }

    var appPackage1: String
        get() = prefs.getString(page(APP_PACKAGE_1), "").toString()
        set(value) = prefs.edit { putString(page(APP_PACKAGE_1), value).apply() }

    var appPackage2: String
        get() = prefs.getString(page(APP_PACKAGE_2), "").toString()
        set(value) = prefs.edit { putString(page(APP_PACKAGE_2), value).apply() }

    var appPackage3: String
        get() = prefs.getString(page(APP_PACKAGE_3), "").toString()
        set(value) = prefs.edit { putString(page(APP_PACKAGE_3), value).apply() }

    var appPackage4: String
        get() = prefs.getString(page(APP_PACKAGE_4), "").toString()
        set(value) = prefs.edit { putString(page(APP_PACKAGE_4), value).apply() }

    var appPackage5: String
        get() = prefs.getString(page(APP_PACKAGE_5), "").toString()
        set(value) = prefs.edit { putString(page(APP_PACKAGE_5), value).apply() }

    var appPackage6: String
        get() = prefs.getString(page(APP_PACKAGE_6), "").toString()
        set(value) = prefs.edit { putString(page(APP_PACKAGE_6), value).apply() }

    var appPackage7: String
        get() = prefs.getString(page(APP_PACKAGE_7), "").toString()
        set(value) = prefs.edit { putString(page(APP_PACKAGE_7), value).apply() }

    var appPackage8: String
        get() = prefs.getString(page(APP_PACKAGE_8), "").toString()
        set(value) = prefs.edit { putString(page(APP_PACKAGE_8), value).apply() }

    var appActivityClassName1: String?
        get() = prefs.getString(page(APP_ACTIVITY_CLASS_NAME_1), "").toString()
        set(value) = prefs.edit { putString(page(APP_ACTIVITY_CLASS_NAME_1), value).apply() }

    var appActivityClassName2: String?
        get() = prefs.getString(page(APP_ACTIVITY_CLASS_NAME_2), "").toString()
        set(value) = prefs.edit { putString(page(APP_ACTIVITY_CLASS_NAME_2), value).apply() }

    var appActivityClassName3: String?
        get() = prefs.getString(page(APP_ACTIVITY_CLASS_NAME_3), "").toString()
        set(value) = prefs.edit { putString(page(APP_ACTIVITY_CLASS_NAME_3), value).apply() }

    var appActivityClassName4: String?
        get() = prefs.getString(page(APP_ACTIVITY_CLASS_NAME_4), "").toString()
        set(value) = prefs.edit { putString(page(APP_ACTIVITY_CLASS_NAME_4), value).apply() }

    var appActivityClassName5: String?
        get() = prefs.getString(page(APP_ACTIVITY_CLASS_NAME_5), "").toString()
        set(value) = prefs.edit { putString(page(APP_ACTIVITY_CLASS_NAME_5), value).apply() }

    var appActivityClassName6: String?
        get() = prefs.getString(page(APP_ACTIVITY_CLASS_NAME_6), "").toString()
        set(value) = prefs.edit { putString(page(APP_ACTIVITY_CLASS_NAME_6), value).apply() }

    var appActivityClassName7: String?
        get() = prefs.getString(page(APP_ACTIVITY_CLASS_NAME_7), "").toString()
        set(value) = prefs.edit { putString(page(APP_ACTIVITY_CLASS_NAME_7), value).apply() }

    var appActivityClassName8: String?
        get() = prefs.getString(page(APP_ACTIVITY_CLASS_NAME_8), "").toString()
        set(value) = prefs.edit { putString(page(APP_ACTIVITY_CLASS_NAME_8), value).apply() }

    var appUser1: String
        get() = prefs.getString(page(APP_USER_1), "").toString()
        set(value) = prefs.edit { putString(page(APP_USER_1), value).apply() }

    var appUser2: String
        get() = prefs.getString(page(APP_USER_2), "").toString()
        set(value) = prefs.edit { putString(page(APP_USER_2), value).apply() }

    var appUser3: String
        get() = prefs.getString(page(APP_USER_3), "").toString()
        set(value) = prefs.edit { putString(page(APP_USER_3), value).apply() }

    var appUser4: String
        get() = prefs.getString(page(APP_USER_4), "").toString()
        set(value) = prefs.edit { putString(page(APP_USER_4), value).apply() }

    var appUser5: String
        get() = prefs.getString(page(APP_USER_5), "").toString()
        set(value) = prefs.edit { putString(page(APP_USER_5), value).apply() }

    var appUser6: String
        get() = prefs.getString(page(APP_USER_6), "").toString()
        set(value) = prefs.edit { putString(page(APP_USER_6), value).apply() }

    var appUser7: String
        get() = prefs.getString(page(APP_USER_7), "").toString()
        set(value) = prefs.edit { putString(page(APP_USER_7), value).apply() }

    var appUser8: String
        get() = prefs.getString(page(APP_USER_8), "").toString()
        set(value) = prefs.edit { putString(page(APP_USER_8), value).apply() }

    var appNameSwipeLeft: String
        get() = prefs.getString(APP_NAME_SWIPE_LEFT, "Camera").toString()
        set(value) = prefs.edit { putString(APP_NAME_SWIPE_LEFT, value).apply() }

    var appNameSwipeRight: String
        get() = prefs.getString(APP_NAME_SWIPE_RIGHT, "Phone").toString()
        set(value) = prefs.edit { putString(APP_NAME_SWIPE_RIGHT, value).apply() }

    var appPackageSwipeLeft: String
        get() = prefs.getString(APP_PACKAGE_SWIPE_LEFT, "").toString()
        set(value) = prefs.edit { putString(APP_PACKAGE_SWIPE_LEFT, value).apply() }

    var appActivityClassNameSwipeLeft: String?
        get() = prefs.getString(APP_ACTIVITY_CLASS_NAME_SWIPE_LEFT, "").toString()
        set(value) = prefs.edit { putString(APP_ACTIVITY_CLASS_NAME_SWIPE_LEFT, value).apply() }

    var appPackageSwipeRight: String
        get() = prefs.getString(APP_PACKAGE_SWIPE_RIGHT, "").toString()
        set(value) = prefs.edit { putString(APP_PACKAGE_SWIPE_RIGHT, value).apply() }

    var appActivityClassNameRight: String?
        get() = prefs.getString(APP_ACTIVITY_CLASS_NAME_SWIPE_RIGHT, "").toString()
        set(value) = prefs.edit { putString(APP_ACTIVITY_CLASS_NAME_SWIPE_RIGHT, value).apply() }

    var appUserSwipeLeft: String
        get() = prefs.getString(APP_USER_SWIPE_LEFT, "").toString()
        set(value) = prefs.edit { putString(APP_USER_SWIPE_LEFT, value).apply() }

    var appUserSwipeRight: String
        get() = prefs.getString(APP_USER_SWIPE_RIGHT, "").toString()
        set(value) = prefs.edit { putString(APP_USER_SWIPE_RIGHT, value).apply() }

    var clockAppPackage: String
        get() = prefs.getString(CLOCK_APP_PACKAGE, "").toString()
        set(value) = prefs.edit { putString(CLOCK_APP_PACKAGE, value).apply() }

    var clockAppUser: String
        get() = prefs.getString(CLOCK_APP_USER, "").toString()
        set(value) = prefs.edit { putString(CLOCK_APP_USER, value).apply() }

    var clockAppClassName: String?
        get() = prefs.getString(CLOCK_APP_CLASS_NAME, "").toString()
        set(value) = prefs.edit { putString(CLOCK_APP_CLASS_NAME, value).apply() }

    var calendarAppPackage: String
        get() = prefs.getString(CALENDAR_APP_PACKAGE, "").toString()
        set(value) = prefs.edit { putString(CALENDAR_APP_PACKAGE, value).apply() }

    var calendarAppUser: String
        get() = prefs.getString(CALENDAR_APP_USER, "").toString()
        set(value) = prefs.edit { putString(CALENDAR_APP_USER, value).apply() }

    var calendarAppClassName: String?
        get() = prefs.getString(CALENDAR_APP_CLASS_NAME, "").toString()
        set(value) = prefs.edit { putString(CALENDAR_APP_CLASS_NAME, value).apply() }

    var screenTimeAppPackage: String
        get() = prefs.getString(SCREEN_TIME_APP_PACKAGE, "").toString()
        set(value) = prefs.edit { putString(SCREEN_TIME_APP_PACKAGE, value).apply() }

    var screenTimeAppUser: String
        get() = prefs.getString(SCREEN_TIME_APP_USER, "").toString()
        set(value) = prefs.edit { putString(SCREEN_TIME_APP_USER, value).apply() }

    var screenTimeAppClassName: String?
        get() = prefs.getString(SCREEN_TIME_APP_CLASS_NAME, "").toString()
        set(value) = prefs.edit { putString(SCREEN_TIME_APP_CLASS_NAME, value).apply() }

    var isShortcut1: Boolean
        get() = prefs.getBoolean(page(IS_SHORTCUT_1), false)
        set(value) = prefs.edit { putBoolean(page(IS_SHORTCUT_1), value) }

    var shortcutId1: String
        get() = prefs.getString(page(SHORTCUT_ID_1), "").toString()
        set(value) = prefs.edit { putString(page(SHORTCUT_ID_1), value) }

    var isShortcut2: Boolean
        get() = prefs.getBoolean(page(IS_SHORTCUT_2), false)
        set(value) = prefs.edit { putBoolean(page(IS_SHORTCUT_2), value) }

    var shortcutId2: String
        get() = prefs.getString(page(SHORTCUT_ID_2), "").toString()
        set(value) = prefs.edit { putString(page(SHORTCUT_ID_2), value) }

    var isShortcut3: Boolean
        get() = prefs.getBoolean(page(IS_SHORTCUT_3), false)
        set(value) = prefs.edit { putBoolean(page(IS_SHORTCUT_3), value) }

    var shortcutId3: String
        get() = prefs.getString(page(SHORTCUT_ID_3), "").toString()
        set(value) = prefs.edit { putString(page(SHORTCUT_ID_3), value) }

    var isShortcut4: Boolean
        get() = prefs.getBoolean(page(IS_SHORTCUT_4), false)
        set(value) = prefs.edit { putBoolean(page(IS_SHORTCUT_4), value) }

    var shortcutId4: String
        get() = prefs.getString(page(SHORTCUT_ID_4), "").toString()
        set(value) = prefs.edit { putString(page(SHORTCUT_ID_4), value) }

    var isShortcut5: Boolean
        get() = prefs.getBoolean(page(IS_SHORTCUT_5), false)
        set(value) = prefs.edit { putBoolean(page(IS_SHORTCUT_5), value) }

    var shortcutId5: String
        get() = prefs.getString(page(SHORTCUT_ID_5), "").toString()
        set(value) = prefs.edit { putString(page(SHORTCUT_ID_5), value) }

    var isShortcut6: Boolean
        get() = prefs.getBoolean(page(IS_SHORTCUT_6), false)
        set(value) = prefs.edit { putBoolean(page(IS_SHORTCUT_6), value) }

    var shortcutId6: String
        get() = prefs.getString(page(SHORTCUT_ID_6), "").toString()
        set(value) = prefs.edit { putString(page(SHORTCUT_ID_6), value) }

    var isShortcut7: Boolean
        get() = prefs.getBoolean(page(IS_SHORTCUT_7), false)
        set(value) = prefs.edit { putBoolean(page(IS_SHORTCUT_7), value) }

    var shortcutId7: String
        get() = prefs.getString(page(SHORTCUT_ID_7), "").toString()
        set(value) = prefs.edit { putString(page(SHORTCUT_ID_7), value) }

    var isShortcut8: Boolean
        get() = prefs.getBoolean(page(IS_SHORTCUT_8), false)
        set(value) = prefs.edit { putBoolean(page(IS_SHORTCUT_8), value) }

    var shortcutId8: String
        get() = prefs.getString(page(SHORTCUT_ID_8), "").toString()
        set(value) = prefs.edit { putString(page(SHORTCUT_ID_8), value) }

    var shortcutIdSwipeLeft: String
        get() = prefs.getString(SHORTCUT_ID_SWIPE_LEFT, "").toString()
        set(value) = prefs.edit { putString(SHORTCUT_ID_SWIPE_LEFT, value) }

    var isShortcutSwipeLeft: Boolean
        get() = prefs.getBoolean(IS_SHORTCUT_SWIPE_LEFT, false)
        set(value) = prefs.edit { putBoolean(IS_SHORTCUT_SWIPE_LEFT, value) }

    var shortcutIdSwipeRight: String
        get() = prefs.getString(SHORTCUT_ID_SWIPE_RIGHT, "").toString()
        set(value) = prefs.edit { putString(SHORTCUT_ID_SWIPE_RIGHT, value) }

    var isShortcutSwipeRight: Boolean
        get() = prefs.getBoolean(IS_SHORTCUT_SWIPE_RIGHT, false)
        set(value) = prefs.edit { putBoolean(IS_SHORTCUT_SWIPE_RIGHT, value) }

    fun getAppName(location: Int): String {
        return when (location) {
            1 -> prefs.getString(page(APP_NAME_1), "").toString()
            2 -> prefs.getString(page(APP_NAME_2), "").toString()
            3 -> prefs.getString(page(APP_NAME_3), "").toString()
            4 -> prefs.getString(page(APP_NAME_4), "").toString()
            5 -> prefs.getString(page(APP_NAME_5), "").toString()
            6 -> prefs.getString(page(APP_NAME_6), "").toString()
            7 -> prefs.getString(page(APP_NAME_7), "").toString()
            8 -> prefs.getString(page(APP_NAME_8), "").toString()
            else -> ""
        }
    }

    fun getAppPackage(location: Int): String {
        return when (location) {
            1 -> prefs.getString(page(APP_PACKAGE_1), "").toString()
            2 -> prefs.getString(page(APP_PACKAGE_2), "").toString()
            3 -> prefs.getString(page(APP_PACKAGE_3), "").toString()
            4 -> prefs.getString(page(APP_PACKAGE_4), "").toString()
            5 -> prefs.getString(page(APP_PACKAGE_5), "").toString()
            6 -> prefs.getString(page(APP_PACKAGE_6), "").toString()
            7 -> prefs.getString(page(APP_PACKAGE_7), "").toString()
            8 -> prefs.getString(page(APP_PACKAGE_8), "").toString()
            else -> ""
        }
    }

    fun getAppActivityClassName(location: Int): String {
        return when (location) {
            1 -> prefs.getString(page(APP_ACTIVITY_CLASS_NAME_1), "").toString()
            2 -> prefs.getString(page(APP_ACTIVITY_CLASS_NAME_2), "").toString()
            3 -> prefs.getString(page(APP_ACTIVITY_CLASS_NAME_3), "").toString()
            4 -> prefs.getString(page(APP_ACTIVITY_CLASS_NAME_4), "").toString()
            5 -> prefs.getString(page(APP_ACTIVITY_CLASS_NAME_5), "").toString()
            6 -> prefs.getString(page(APP_ACTIVITY_CLASS_NAME_6), "").toString()
            7 -> prefs.getString(page(APP_ACTIVITY_CLASS_NAME_7), "").toString()
            8 -> prefs.getString(page(APP_ACTIVITY_CLASS_NAME_8), "").toString()
            else -> ""
        }
    }

    fun getAppUser(location: Int): String {
        return when (location) {
            1 -> prefs.getString(page(APP_USER_1), "").toString()
            2 -> prefs.getString(page(APP_USER_2), "").toString()
            3 -> prefs.getString(page(APP_USER_3), "").toString()
            4 -> prefs.getString(page(APP_USER_4), "").toString()
            5 -> prefs.getString(page(APP_USER_5), "").toString()
            6 -> prefs.getString(page(APP_USER_6), "").toString()
            7 -> prefs.getString(page(APP_USER_7), "").toString()
            8 -> prefs.getString(page(APP_USER_8), "").toString()
            else -> ""
        }
    }

    fun getShortcutId(location: Int): String {
        return when (location) {
            1 -> shortcutId1
            2 -> shortcutId2
            3 -> shortcutId3
            4 -> shortcutId4
            5 -> shortcutId5
            6 -> shortcutId6
            7 -> shortcutId7
            8 -> shortcutId8
            else -> ""
        }
    }

    fun getIsShortcut(location: Int): Boolean {
        return when (location) {
            1 -> isShortcut1
            2 -> isShortcut2
            3 -> isShortcut3
            4 -> isShortcut4
            5 -> isShortcut5
            6 -> isShortcut6
            7 -> isShortcut7
            8 -> isShortcut8
            else -> false
        }
    }

    fun setAppActivityClassName(location: Int, activityClassName: String) {
        when (location) {
            1 -> appActivityClassName1 = activityClassName
            2 -> appActivityClassName2 = activityClassName
            3 -> appActivityClassName3 = activityClassName
            4 -> appActivityClassName4 = activityClassName
            5 -> appActivityClassName5 = activityClassName
            6 -> appActivityClassName6 = activityClassName
            7 -> appActivityClassName7 = activityClassName
            8 -> appActivityClassName8 = activityClassName
        }
    }

    // --- Home app slots as a whole, for moving them around ---

    /** Everything kept for home app [slot] (1 to 8) on [page], by field */
    fun homeSlot(page: Int, slot: Int): Map<String, Any?> {
        val all = prefs.all
        return SLOT_FIELDS.associateWith { all[slotKey("${it}_$slot", page)] }
    }

    private fun putHomeSlot(editor: SharedPreferences.Editor, page: Int, slot: Int, values: Map<String, Any?>) {
        SLOT_FIELDS.forEach { field ->
            val key = slotKey("${field}_$slot", page)
            when (val value = values[field]) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                else -> editor.remove(key)
            }
        }
    }

    fun setHomeSlot(page: Int, slot: Int, values: Map<String, Any?>) = prefs.edit { putHomeSlot(this, page, slot, values) }

    /** Empties [slot] on [page] when it still holds [packageName] (its app was uninstalled); true when it did */
    fun clearHomeSlotApp(page: Int, slot: Int, packageName: String): Boolean {
        if (prefs.getString(slotKey("APP_PACKAGE_$slot", page), "") != packageName) return false
        prefs.edit {
            putString(slotKey("APP_NAME_$slot", page), "")
            putString(slotKey("APP_PACKAGE_$slot", page), "")
        }
        return true
    }

    fun isHomeSlotEmpty(page: Int, slot: Int) = (homeSlot(page, slot)["APP_NAME"] as? String).isNullOrEmpty()

    /** Puts [page]'s slots in a new order: slot i + 1 gets what slot [order][i] had. */
    fun reorderHomeSlots(page: Int, order: List<Int>) {
        val before = order.map { homeSlot(page, it) }
        prefs.edit {
            before.forEachIndexed { i, values -> putHomeSlot(this, page, i + 1, values) }
        }
    }

    /** Takes [slot] off [page], the ones after it moving up and an empty slot left at the end of the shown ones */
    fun removeHomeSlot(page: Int, slot: Int) {
        val count = homeAppsNum.coerceIn(slot, 8)
        val kept = (1..count).filter { it != slot }.map { homeSlot(page, it) }
        prefs.edit {
            kept.forEachIndexed { i, values -> putHomeSlot(this, page, i + 1, values) }
            putHomeSlot(this, page, count, emptyMap())
        }
    }

    /** Moves [slot] on [page] to the first empty shown slot on [toPage]; false when that page is full */
    fun moveHomeSlotToPage(page: Int, slot: Int, toPage: Int): Boolean {
        val target = (1..homeAppsNum.coerceIn(1, 8)).firstOrNull { isHomeSlotEmpty(toPage, it) } ?: return false
        val values = homeSlot(page, slot)
        prefs.edit { putHomeSlot(this, toPage, target, values) }
        removeHomeSlot(page, slot)
        return true
    }

    fun updateAppActivityClassName(packageName: String, activityClassName: String) {
        for (page in 0 until homePages) for (i in 1..8) {
            if (prefs.getString(slotKey("APP_PACKAGE_$i", page), "") == packageName)
                prefs.edit { putString(slotKey("APP_ACTIVITY_CLASS_NAME_$i", page), activityClassName) }
        }
        if (clockAppPackage == packageName) clockAppClassName = activityClassName
        if (calendarAppPackage == packageName) calendarAppClassName = activityClassName
        if (screenTimeAppPackage == packageName) screenTimeAppClassName = activityClassName
        if (appPackageSwipeLeft == packageName) appActivityClassNameSwipeLeft = activityClassName
        if (appPackageSwipeRight == packageName) appActivityClassNameRight = activityClassName
    }

    fun getAppRenameLabel(appPackage: String): String = prefs.getString(appPackage, "").toString()

    fun setAppRenameLabel(appPackage: String, renameLabel: String) = prefs.edit { putString(appPackage, renameLabel) }
}