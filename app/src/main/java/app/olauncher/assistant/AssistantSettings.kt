package app.olauncher.assistant

import app.olauncher.helper.AssistantLockdown
import app.olauncher.helper.LockdownSync
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import app.olauncher.alarm.AlarmStore
import app.olauncher.workout.WorkoutRules
import app.olauncher.workout.WorkoutStore
import app.olauncher.ui.ALARM_CLOCKS
import app.olauncher.ui.ALARM_NUMBERS
import app.olauncher.helper.ReplyBubble
import app.olauncher.t3.ReplyBubbleStore
import app.olauncher.t3.T3Push
import app.olauncher.R
import app.olauncher.assistant.AssistantRules.Guard
import app.olauncher.data.BackupManager
import app.olauncher.data.Constants
import app.olauncher.data.MoodStore
import app.olauncher.data.Prefs
import app.olauncher.helper.AppLocks
import app.olauncher.helper.AppPause
import app.olauncher.helper.Arrangement
import app.olauncher.helper.Defensive
import app.olauncher.helper.DefensiveStore
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.DictationAudio
import app.olauncher.helper.HomeColors
import app.olauncher.helper.HomeLook
import app.olauncher.helper.HomeLooks
import app.olauncher.helper.ListSearch
import app.olauncher.helper.Lists
import app.olauncher.helper.Lockdown
import app.olauncher.helper.LockdownSystem
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.ScreenSight
import app.olauncher.helper.NewApps
import app.olauncher.helper.NotificationHistory
import app.olauncher.helper.NotificationRules
import app.olauncher.helper.Places
import app.olauncher.helper.Routes
import app.olauncher.helper.Spending
import app.olauncher.helper.Steps
import app.olauncher.helper.SwipeTargets
import app.olauncher.helper.VoiceNotes
import app.olauncher.helper.Weather
import app.olauncher.helper.RecentsCard
import app.olauncher.helper.Week
import app.olauncher.helper.WhereIWas
import app.olauncher.helper.appUsagePermissionGranted
import app.olauncher.helper.isAccessServiceEnabled
import app.olauncher.t3.BubbleSize
import app.olauncher.ui.ProjectRegistry
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.AlmanacRules
import app.olauncher.t3.AlmanacStore
import app.olauncher.t3.T3PhoneKey
import app.olauncher.ui.ALMANAC_DOWNLOADS
import app.olauncher.ui.ALMANAC_MOMENTS
import app.olauncher.ui.ALMANAC_ORDERS
import app.olauncher.t3.T3PhoneSettings
import app.olauncher.t3.T3QuickStore
import app.olauncher.t3.GlassLook
import app.olauncher.t3.T3SideButton
import app.olauncher.t3.T3ChatPill
import app.olauncher.t3.T3PillStyle
import app.olauncher.ui.t3ui.ActionPills
import app.olauncher.ui.QuickSheetSettings
import app.olauncher.ui.CardControls
import app.olauncher.ui.CardLook
import app.olauncher.ui.ControlStyle
import app.olauncher.ui.Faces
import app.olauncher.ui.HomeSettingsPage
import app.olauncher.ui.ListPages
import app.olauncher.ui.StatsHomeFragment
import app.olauncher.ui.TagMode
import app.olauncher.ui.TagSize
import app.olauncher.ui.TitleSide
import app.olauncher.ui.TitleSize
import app.olauncher.ui.TitleStyle
import app.olauncher.ui.T3PhoneSettingRows
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek

class Choice(val value: String, val label: Int = 0, val text: String? = null)

enum class SettingType(val wire: String) { BOOL("bool"), CHOICE("choice"), INT("int"), TIME("time"), LIST("list"), COLOR("color") }

class SettingDef(
    val id: String,
    val row: String,
    val page: List<Int>,
    val label: Int,
    val type: SettingType,
    val get: (Context) -> Any?,
    val set: (Context, Any) -> Unit,
    val choices: (Context) -> List<Choice> = { emptyList() },
    val min: Int? = null,
    val max: Int? = null,
    val loosens: String = "never",
    val guard: (Context, Any?, Any) -> Guard = { _, _, _ -> Guard.NONE },
    val permission: (Context, Any) -> String? = { _, _ -> null },
    val restyles: Boolean = false,
    val accepts: List<String> = emptyList(),
    val unavailable: (Context) -> String? = { null },
    val refuses: (Context, Any) -> String? = { _, _ -> null },
    val labelNow: (Context) -> Int = { label },
    val remote: String? = null,
)

object AssistantSettings {

    private val SETTINGS = R.string.settings
    private val HOME = listOf(SETTINGS, R.string.home_screen)
    private val GESTURES = listOf(SETTINGS, R.string.gestures)
    private val APPS = listOf(SETTINGS, R.string.apps)
    private val CHECK_IN = listOf(SETTINGS, R.string.check_in)
    private val LISTS = listOf(SETTINGS, R.string.settings_lists)
    private val CARDS = listOf(SETTINGS, R.string.settings_cards)
    private val STATS = listOf(SETTINGS, R.string.stats_title)
    private val PLACES = listOf(SETTINGS, R.string.places_title_short)
    private val MONEY = listOf(SETTINGS, R.string.settings_spending)
    private val NOTES = listOf(SETTINGS, R.string.settings_notes)
    private val BATTERY = listOf(SETTINGS, R.string.battery)
    private val PROJECTS_PA = listOf(SETTINGS, R.string.settings_projects, R.string.t3_quick_sheet, R.string.t3_side_button)
    private val ALARMS = listOf(SETTINGS, R.string.settings_projects, R.string.app_name, R.string.alarms)
    private val ALMANAC = listOf(SETTINGS, R.string.settings_projects, R.string.app_name, R.string.almanac)
    private val WORKOUT = listOf(SETTINGS, R.string.settings_projects, R.string.app_name, R.string.workout_title)
    private val LOCKDOWN = listOf(SETTINGS, R.string.lockdown)
    private val LOCKDOWN_GUARDS = LOCKDOWN + R.string.lockdown_phone_settings
    private val LOCKDOWN_LIMITS = LOCKDOWN + R.string.lockdown_app_limits
    private val LOCKDOWN_BREAKS = LOCKDOWN + R.string.lockdown_breaks
    private val LOCKDOWN_SCREEN = LOCKDOWN + R.string.lockdown_reminders
    private val LOCKDOWN_DEVICES = LOCKDOWN + R.string.lockdown_devices
    private val LOCKDOWN_DEFENSIVE = LOCKDOWN + R.string.defensive_mode

    private fun prefs(c: Context) = Prefs(c)

    private fun bool(v: Any) = v as Boolean

    private fun str(v: Any) = v as String

    private fun int(v: Any) = (v as Number).toInt()

    private val offLoosens: (Context, Any?, Any) -> Guard = { _, old, new -> if (old == true && new == false) Guard.LOOSENS else Guard.NONE }

    private val onOff = listOf(Choice("on", R.string.on), Choice("off", R.string.off))

    private fun <T> pick(map: List<Pair<String, T>>, value: T, fallback: String) = map.firstOrNull { it.second == value }?.first ?: fallback

    private fun <T> valueOf(map: List<Pair<String, T>>, key: Any) = map.first { it.first == key }.second

    private val CLOCK = listOf("on" to Constants.DateTime.ON, "dateOnly" to Constants.DateTime.DATE_ONLY, "timeOnly" to Constants.DateTime.TIME_ONLY, "off" to Constants.DateTime.OFF)
    private val ALIGN = listOf("left" to android.view.Gravity.START, "center" to android.view.Gravity.CENTER, "right" to android.view.Gravity.END)
    private val THEME = listOf("dark" to AppCompatDelegate.MODE_NIGHT_YES, "light" to AppCompatDelegate.MODE_NIGHT_NO,
        "system" to AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
    private val TEXT = listOf("smallest" to 0.8f, "small" to 0.9f, "normal" to 1.0f, "large" to 1.15f, "larger" to 1.3f)
    private val T3_TEXT = listOf("normal" to 1.0f, "15" to 1.15f, "30" to 1.3f, "50" to 1.5f)
    private val CHAT_TEXT = T3_TEXT + listOf("75" to 1.75f, "100" to 2.0f)
    private val DOWN = listOf("notifications" to Constants.SwipeDownAction.NOTIFICATIONS, "search" to Constants.SwipeDownAction.SEARCH)
    private val HOME_ON_HOME = listOf("nothing" to WhereIWas.Choice.NOTHING, "recents" to WhereIWas.Choice.RECENTS, "whereIWas" to WhereIWas.Choice.WHERE_I_WAS)
    private val WEEK = listOf("monday" to DayOfWeek.MONDAY, "sunday" to DayOfWeek.SUNDAY, "saturday" to DayOfWeek.SATURDAY)
    private val WIDGET = listOf("off" to 0, "15" to 15, "30" to 30, "60" to 60, "120" to 120)
    private val PAUSES = listOf(5, 10, 15, 20, 30, 45, 60)
    private val UNITS = listOf("auto" to 0, "c" to 1, "f" to 2)

    private fun swipe(left: Boolean) = SettingDef(
        id = if (left) "gestures.swipeLeft" else "gestures.swipeRight", row = if (left) "swipeLeft" else "swipeRight", page = GESTURES,
        label = if (left) R.string.swipe_left else R.string.swipe_right, type = SettingType.CHOICE,
        choices = { listOf(Choice("projects", R.string.projects), Choice("stats", R.string.stats_title), Choice("statsHome", R.string.swipe_stats_home), Choice("nothing", R.string.nothing)) },
        accepts = listOf("app"),
        get = { c ->
            val p = prefs(c)
            if (!(if (left) p.swipeLeftEnabled else p.swipeRightEnabled)) "nothing"
            else when (SwipeTargets.get(c, left)) {
                SwipeTargets.Target.PROJECTS -> "projects"
                SwipeTargets.Target.STATS -> "stats"
                SwipeTargets.Target.STATS_HOME -> "statsHome"
                SwipeTargets.Target.APP -> "app"
            }
        },
        set = { c, v ->
            val p = prefs(c)
            val on = v != "nothing"
            if (left) p.swipeLeftEnabled = on else p.swipeRightEnabled = on
            if (v == "projects") SwipeTargets.set(c, left, SwipeTargets.Target.PROJECTS)
            if (v == "stats") SwipeTargets.set(c, left, SwipeTargets.Target.STATS)
            if (v == "statsHome") SwipeTargets.set(c, left, SwipeTargets.Target.STATS_HOME)
            if (v == "app") SwipeTargets.set(c, left, SwipeTargets.Target.APP)
        },
    )

    private val PROJECTS_T3 = listOf(SETTINGS, R.string.settings_projects, R.string.t3_name)

    private fun sound(kind: T3Kind, label: Int) = SettingDef(
        "t3.sound.${kind.wire}", "t3.sound.${kind.wire}", PROJECTS_T3, label, SettingType.BOOL,
        get = { c -> T3Store(c).sound(kind) }, set = { c, v -> T3Store(c).setSound(kind, bool(v)) })

    private fun phoneNumber(key: T3PhoneKey, label: Int, page: List<Int> = PROJECTS_T3) = SettingDef(
        "t3p.${key.id}", "t3p.${key.id}", page, label, SettingType.INT, min = key.min, max = key.max,
        get = { c -> T3PhoneSettings.get(c, key) }, set = { c, v -> T3PhoneSettings.set(c, key, int(v)) }, labelNow = { c -> T3PhoneSettingRows.label(c, key) })

    private fun guardSwitch(lock: Lockdown.Lock, label: Int) = SettingDef(
        id = "lockdown.guard.${lock.name}", row = "lock.${lock.name}", page = LOCKDOWN_GUARDS, label = label, type = SettingType.BOOL,
        get = { c -> Lockdown.enabled(prefs(c), lock) }, set = { c, v -> Lockdown.setEnabled(prefs(c), lock, bool(v)) },
        loosens = "off", guard = offLoosens,
        permission = { c, v ->
            val needs = lock == Lockdown.Lock.PROTECT || lock == Lockdown.Lock.SYSTEM_SETTINGS || lock == Lockdown.Lock.LAUNCHER
            if (v == true && needs && !isAccessServiceEnabled(c)) "accessibility" else null
        },
    )

    private fun appLock(key: String, label: Int) = SettingDef(
        id = "lockdown.appLock.$key", row = "appLock.$key", page = LOCKDOWN_GUARDS + R.string.app_lock_group, label = label, type = SettingType.BOOL,
        get = { c -> AppLocks.switch(c, key) }, set = { c, v -> AppLocks.setSwitch(c, key, bool(v)) }, loosens = "off",
        guard = { c, old, new -> if (old == true && new == false) Guard.LOOSENS else Guard.NONE },
    )

    private fun assistantSwitch(id: String, label: Int, device: Lockdown.Device) = SettingDef(
        id = id, row = "assistant", page = LOCKDOWN, label = label, type = SettingType.BOOL,
        get = { c -> AssistantLockdown.ticked(prefs(c).lockdownItems, device) },
        set = { c, v ->
            val prefs = prefs(c)
            val next = AssistantLockdown.switched(prefs.lockdownItems, device, bool(v), System.currentTimeMillis())
            if (next != prefs.lockdownItems) {
                prefs.lockdownItems = next
                LockdownSync.push(c)
                LockdownSystem.syncLater(c)
            }
        },
        loosens = "off", guard = offLoosens, remote = "on",
        permission = { c, v -> if (v == true && device == Lockdown.Device.PHONE && !isAccessServiceEnabled(c)) "accessibility" else null },
    )

    private fun pill(p: T3ChatPill) = SettingDef(
        id = "pa.pill.${p.id}", row = "t3s.pill.${p.id}", page = PROJECTS_PA, label = ActionPills.label(p), type = SettingType.BOOL,
        get = { c -> p.id !in T3QuickStore.pillsOff(c) }, set = { c, v -> T3QuickStore.setPill(c, p, bool(v)) },
    )

    private fun habit(h: Defensive.Habit, label: Int) = SettingDef(
        id = "lockdown.defensive.${h.id}", row = "defensive.${h.id}", page = LOCKDOWN_DEFENSIVE, label = label, type = SettingType.BOOL,
        get = { c -> h in DefensiveStore.habits(c) }, set = { c, v -> DefensiveStore.setHabit(c, h, bool(v)) }, loosens = "defensive",
        guard = { _, _, _ -> Guard.DEFENSIVE },
        permission = { c, v -> if (v == true && h == Defensive.Habit.SPEND && !Spending.isEnabled(c)) "notification access" else null },
    )

    private val HOME_PARTS = HOME + R.string.home_parts
    private val AVATAR = HOME + R.string.assistant_drawing
    private val HOME_APPS = HOME + R.string.home_app_list

    fun hasCalendarPermission(context: Context) =
        context.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private val notInClassic: (Context) -> String? = { c -> if (HomeLooks.classic(c)) c.getString(R.string.home_classic_refusal) else null }
    private val onlyInClassic: (Context) -> String? = { c -> if (HomeLooks.classic(c)) null else c.getString(R.string.home_only_classic) }

    private fun look(key: String, id: String, row: String, page: List<Int>, label: Int, type: SettingType, choices: List<Pair<String, Int>> = emptyList()) = SettingDef(
        id, row, page, label, type, unavailable = notInClassic,
        choices = { choices.map { (v, l) -> Choice(v, l) } },
        min = HomeLook.SIZE_MIN.takeIf { type == SettingType.INT }, max = HomeLook.SIZE_MAX.takeIf { type == SettingType.INT },
        get = { c ->
            val v = HomeLook.get(HomeLooks.look(c), key)
            when (type) {
                SettingType.INT -> v?.toInt()
                SettingType.BOOL -> v.toBoolean()
                SettingType.LIST -> v?.split(',')
                else -> v
            }
        },
        set = { c, v -> HomeLooks.set(c, key, if (v is Collection<*>) v.joinToString(",") else v.toString()) },
        refuses = { c, v -> if (type == SettingType.COLOR && !HomeColors.readable(str(v), HomeLooks.page(c))) HomeLookOps.faint(c) else null },
    )

    private fun homeLook(): List<SettingDef> = listOf(
        SettingDef("home.layout", "layout", HOME, R.string.home_layout, SettingType.CHOICE,
            choices = { HomeSettingsPage.LAYOUTS.map { (l, name) -> Choice(l.id, name) } },
            get = { c -> HomeLooks.layout(c).id }, set = { c, v -> HomeLook.Layout.of(str(v))?.let { HomeLooks.setLayout(c, it) } }),
        look(HomeLook.ORDER, "home.partOrder", "homeParts", HOME_PARTS, R.string.home_part_order, SettingType.LIST,
            HomeLook.Part.entries.map { it.id to HomeSettingsPage.name(it) }),
        look(HomeLook.BATTERY, "home.battery", "part.show.battery", HOME_PARTS, R.string.battery, SettingType.CHOICE, HomeSettingsPage.BATTERY),
        SettingDef("home.name", "part.show.name", HOME_PARTS, R.string.home_part_name, SettingType.BOOL, unavailable = notInClassic,
            get = { c -> HomeLooks.showsName(c) }, set = { c, v -> HomeLooks.setShowsName(c, bool(v)) }),
        SettingDef("home.widgetDetails", "widgetDetails", HOME_PARTS, R.string.home_widget_details, SettingType.BOOL, unavailable = notInClassic,
            get = { c -> HomeLooks.details(c) }, set = { c, v -> HomeLooks.setDetails(c, bool(v)) }),
        look(HomeLook.ICONS, "home.icons", "icons", HOME_APPS, R.string.home_icons, SettingType.BOOL),
        look(HomeLook.ICON_SIZE, "home.iconSize", "iconSize", HOME_APPS, R.string.home_icon_size, SettingType.INT),
        look(HomeLook.ICON_COLORS, "home.iconColors", "iconColors", HOME_APPS, R.string.home_icon_colors, SettingType.CHOICE,
            listOf(HomeLook.OWN to R.string.home_colors_own, HomeLook.ONE to R.string.home_colors_one)),
        look(HomeLook.ICON_COLOR, "home.iconColor", "iconColor", HOME_APPS, R.string.home_icon_color, SettingType.COLOR),
        look(HomeLook.TEXT_SIZE, "home.appTextSize", "appTextSize", HOME_APPS, R.string.home_app_text_size, SettingType.INT),
        look(HomeLook.TEXT_COLOR, "home.appTextColor", "appTextColor", HOME_APPS, R.string.home_app_text_color, SettingType.COLOR),
        look(HomeLook.ROW_TAP, "home.rowTap", "rowTap", HOME_APPS, R.string.home_row_tap, SettingType.CHOICE,
            listOf(HomeLook.TAP_PAGE to R.string.home_tap_page, HomeLook.TAP_OPEN to R.string.home_tap_open)),
        SettingDef("home.counts", "counts", HOME_APPS, R.string.home_counts, SettingType.BOOL, unavailable = notInClassic,
            get = { c -> HomeLooks.counts(c) && Spending.isEnabled(c) }, set = { c, v -> HomeLooks.setCounts(c, bool(v)) },
            permission = { c, v -> if (v == true && !Spending.isEnabled(c)) "notification access" else null }),
    ) + HomeLook.Part.entries.flatMap { part ->
        val page = if (part == HomeLook.Part.FACE) AVATAR else HOME_PARTS + HomeSettingsPage.name(part)
        listOf(
            look(HomeLook.key(part, HomeLook.PLACE), "home.part.${part.id}.place", "part.place.${part.id}", page, R.string.home_place, SettingType.CHOICE,
                HomeLook.Zone.entries.map { it.id to HomeSettingsPage.place(it) }),
            look(HomeLook.key(part, HomeLook.SIZE), "home.part.${part.id}.size", "part.size.${part.id}", page, R.string.size, SettingType.INT),
            look(HomeLook.key(part, HomeLook.COLOR), "home.part.${part.id}.color", "part.color.${part.id}", page, R.string.places_color, SettingType.COLOR),
        )
    }

    val defs: List<SettingDef> by lazy {
        homeLook() + listOf(
            SettingDef("home.appsOnHome", "appsOnHome", HOME, R.string.apps_on_home_screen, SettingType.INT, min = 0, max = 8,
                get = { c -> prefs(c).homeAppsNum }, set = { c, v -> prefs(c).homeAppsNum = int(v) }),
            SettingDef("home.pages", "homePages", HOME, R.string.home_pages, SettingType.INT, min = 1, max = Prefs.MAX_HOME_PAGES,
                get = { c -> prefs(c).homePages },
                set = { c, v ->
                    val p = prefs(c)
                    p.homePages = int(v)
                    if (p.homePage >= p.homePages) p.homePage = p.homePages - 1
                }),
            SettingDef("home.clock", "clock", HOME, R.string.clock, SettingType.CHOICE,
                choices = { listOf(Choice("on", R.string.on), Choice("dateOnly", R.string.date_only), Choice("timeOnly", R.string.time_only), Choice("off", R.string.off)) },
                get = { c -> pick(CLOCK, prefs(c).dateTimeVisibility, "on") }, set = { c, v -> prefs(c).dateTimeVisibility = valueOf(CLOCK, v) }),
            SettingDef("home.alignment", "alignment", HOME, R.string.home_layout_alignment, SettingType.CHOICE,
                choices = { listOf(Choice("left", R.string.left), Choice("center", R.string.center), Choice("right", R.string.right)) },
                get = { c -> pick(ALIGN, prefs(c).homeAlignment, "left") }, set = { c, v -> prefs(c).homeAlignment = valueOf(ALIGN, v) }),
            SettingDef("home.appsAtBottom", "bottom", HOME, R.string.apps_at_bottom, SettingType.BOOL,
                get = { c -> prefs(c).homeBottomAlignment }, set = { c, v -> prefs(c).homeBottomAlignment = bool(v) }),
            SettingDef("home.drawing", "drawing", AVATAR, R.string.avatar_show, SettingType.BOOL,
                get = { c -> prefs(c).assistantDrawing }, set = { c, v -> prefs(c).assistantDrawing = bool(v) }),
            SettingDef("home.drawingSize", "drawingSize", AVATAR, R.string.size, SettingType.CHOICE,
                choices = { listOf(Choice("small", R.string.size_small), Choice("medium", R.string.size_medium), Choice("large", R.string.size_large),
                    Choice("xlarge", R.string.size_extra_large)) },
                unavailable = onlyInClassic, get = { c -> prefs(c).assistantDrawingSize }, set = { c, v -> prefs(c).assistantDrawingSize = str(v) }),
            SettingDef("home.drawingBadge", "drawingBadge", AVATAR, R.string.unread_badge, SettingType.CHOICE,
                choices = { listOf(Choice("dot", R.string.badge_dot), Choice("number", R.string.badge_number), Choice("both", R.string.badge_both),
                    Choice("off", R.string.off)) },
                get = { c -> prefs(c).assistantDrawingBadge }, set = { c, v -> prefs(c).assistantDrawingBadge = str(v) }),
            SettingDef("home.part.face.opens", "faceOpens", AVATAR, R.string.t3_face_opens, SettingType.CHOICE,
                choices = { listOf(Choice("chat", R.string.t3_opens_chat), Choice("settings", R.string.settings), Choice("nothing", R.string.nothing)) },
                get = { c -> prefs(c).faceOpens }, set = { c, v -> prefs(c).faceOpens = str(v) }),
            SettingDef("home.bubbleSize", "bubbleSize", AVATAR, R.string.bubble_size, SettingType.CHOICE,
                choices = { listOf(Choice(BubbleSize.SMALL, R.string.size_small), Choice(BubbleSize.MEDIUM, R.string.size_medium), Choice(BubbleSize.LARGE, R.string.size_large)) },
                get = { c -> prefs(c).bubbleSize }, set = { c, v -> prefs(c).bubbleSize = str(v) }),
            SettingDef("home.drawingSky", "drawingSky", AVATAR, R.string.drawing_sky, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> Weather.skyOn(c) }, set = { c, v -> prefs(c).drawingSky = bool(v) },
                permission = { c, v -> if (v == true && !Weather.hasLocationPermission(c)) "location" else null }),
            SettingDef("home.skyHot", "skyHot", AVATAR, R.string.sky_hot, SettingType.INT, min = 20, max = 50, unavailable = notInClassic,
                get = { c -> prefs(c).skyHot }, set = { c, v -> prefs(c).skyHot = int(v) }),
            SettingDef("home.skyFrosty", "skyFrosty", AVATAR, R.string.sky_frosty, SettingType.INT, min = -20, max = 10, unavailable = notInClassic,
                get = { c -> prefs(c).skyFrosty }, set = { c, v -> prefs(c).skyFrosty = int(v) }),
            SettingDef("home.skyWindy", "skyWindy", AVATAR, R.string.sky_windy, SettingType.INT, min = 20, max = 100, unavailable = notInClassic,
                get = { c -> prefs(c).skyWindy }, set = { c, v -> prefs(c).skyWindy = int(v) }),
            SettingDef("home.drawingGlass", "drawingGlass", AVATAR, R.string.drawing_glass, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> prefs(c).drawingGlass }, set = { c, v -> prefs(c).drawingGlass = bool(v) }),
            SettingDef("home.scene", "scene", AVATAR, R.string.scene, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> prefs(c).homeScene }, set = { c, v -> prefs(c).homeScene = bool(v) }),
            SettingDef("home.sceneWeather", "sceneWeather", AVATAR, R.string.scene_weather, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> prefs(c).sceneWeather }, set = { c, v -> prefs(c).sceneWeather = bool(v) }),
            SettingDef("home.sceneLight", "sceneLight", AVATAR, R.string.scene_light, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> prefs(c).sceneLight }, set = { c, v -> prefs(c).sceneLight = bool(v) }),
            SettingDef("home.sceneCreatures", "sceneCreatures", AVATAR, R.string.scene_creatures, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> prefs(c).sceneCreatures }, set = { c, v -> prefs(c).sceneCreatures = bool(v) }),
            SettingDef("home.sceneVisits", "sceneVisits", AVATAR, R.string.scene_visits, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> prefs(c).sceneVisits }, set = { c, v -> prefs(c).sceneVisits = bool(v) }),
            SettingDef("home.sceneVisitDays", "sceneVisitDays", AVATAR, R.string.scene_visit_days, SettingType.INT, min = 1, max = 30, unavailable = notInClassic,
                get = { c -> prefs(c).sceneVisitDays }, set = { c, v -> prefs(c).sceneVisitDays = int(v) }),
            SettingDef("home.sceneMoney", "sceneMoney", AVATAR, R.string.scene_money, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> prefs(c).sceneMoney }, set = { c, v -> prefs(c).sceneMoney = bool(v) }),
            SettingDef("home.sceneScreen", "sceneScreen", AVATAR, R.string.scene_screen, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> prefs(c).sceneScreen }, set = { c, v -> prefs(c).sceneScreen = bool(v) }),
            SettingDef("home.sceneLock", "sceneLock", AVATAR, R.string.scene_lock, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> prefs(c).sceneLock }, set = { c, v -> prefs(c).sceneLock = bool(v) }),
            SettingDef("home.sceneAppointment", "sceneAppointment", AVATAR, R.string.scene_appointment, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> prefs(c).sceneAppointment && hasCalendarPermission(c) }, set = { c, v -> prefs(c).sceneAppointment = bool(v) },
                permission = { c, v -> if (v == true && !hasCalendarPermission(c)) "calendar" else null }),
            SettingDef("home.sceneAppointmentMinutes", "sceneAppointmentMinutes", AVATAR, R.string.scene_appointment_minutes, SettingType.INT, min = 5, max = 240, unavailable = notInClassic,
                get = { c -> prefs(c).sceneAppointmentMinutes }, set = { c, v -> prefs(c).sceneAppointmentMinutes = int(v) }),
            SettingDef("home.sceneSigns", "sceneSigns", AVATAR, R.string.scene_signs, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> prefs(c).sceneSigns }, set = { c, v -> prefs(c).sceneSigns = bool(v) }),
            SettingDef("home.sceneWalk", "sceneWalk", AVATAR, R.string.scene_walk, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> prefs(c).sceneWalk }, set = { c, v -> prefs(c).sceneWalk = bool(v) }),
            SettingDef("home.sceneAlarm", "sceneAlarm", AVATAR, R.string.scene_alarm, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> prefs(c).sceneAlarm }, set = { c, v -> prefs(c).sceneAlarm = bool(v) }),
            SettingDef("home.scenePhone", "scenePhone", AVATAR, R.string.scene_phone, SettingType.BOOL, unavailable = notInClassic,
                get = { c -> prefs(c).scenePhone }, set = { c, v -> prefs(c).scenePhone = bool(v) }),
            SettingDef("home.sceneSleepMinutes", "sceneSleepMinutes", AVATAR, R.string.scene_sleep_minutes, SettingType.INT, min = 1, max = 120, unavailable = notInClassic,
                get = { c -> prefs(c).sceneSleepMinutes }, set = { c, v -> prefs(c).sceneSleepMinutes = int(v) }),
            SettingDef("home.faces", "faces", AVATAR, R.string.faces, SettingType.CHOICE,
                choices = { listOf(Choice(Faces.ASSISTANT, R.string.faces_assistant), Choice(Faces.PLAIN, R.string.faces_plain)) },
                get = { c -> prefs(c).faces }, set = { c, v -> prefs(c).faces = str(v) }),
            SettingDef("home.textSize", "textSize", HOME, R.string.text_size, SettingType.CHOICE, restyles = true,
                choices = { listOf(Choice("smallest", R.string.size_smallest), Choice("small", R.string.size_small), Choice("normal", R.string.size_normal),
                    Choice("large", R.string.size_large), Choice("larger", R.string.size_larger)) },
                get = { c -> TEXT.firstOrNull { Math.abs(it.second - prefs(c).textSizeScale) < 0.05f }?.first ?: prefs(c).textSizeScale.toString() },
                set = { c, v -> prefs(c).textSizeScale = valueOf(TEXT, v) }),
            SettingDef("home.t3TextSize", "home.t3TextSize", HOME, R.string.t3_text_size, SettingType.CHOICE,
                choices = { listOf(Choice("normal", R.string.size_normal), Choice("15", R.string.t3_text_15), Choice("30", R.string.t3_text_30),
                    Choice("50", R.string.t3_text_50)) },
                get = { c -> T3_TEXT.firstOrNull { Math.abs(it.second - prefs(c).t3TextScale) < 0.02f }?.first ?: "normal" },
                set = { c, v -> prefs(c).t3TextScale = valueOf(T3_TEXT, v) }),
            SettingDef("home.assistantTextSize", "home.assistantTextSize", HOME, R.string.assistant_text_size, SettingType.CHOICE,
                choices = { listOf(Choice("normal", R.string.size_normal), Choice("15", R.string.t3_text_15), Choice("30", R.string.t3_text_30),
                    Choice("50", R.string.t3_text_50), Choice("75", R.string.t3_text_75), Choice("100", R.string.t3_text_100)) },
                get = { c -> CHAT_TEXT.firstOrNull { Math.abs(it.second - prefs(c).assistantTextScale) < 0.02f }?.first ?: "normal" },
                set = { c, v -> prefs(c).assistantTextScale = valueOf(CHAT_TEXT, v) }),
            SettingDef("home.theme", "theme", HOME, R.string.theme_mode, SettingType.CHOICE, restyles = true,
                choices = { listOf(Choice("dark", R.string.dark), Choice("light", R.string.light), Choice("system", R.string.system_default)) },
                get = { c -> pick(THEME, prefs(c).appTheme, "system") },
                set = { c, v -> prefs(c).appTheme = valueOf(THEME, v) }),
            SettingDef("home.statusBar", "statusBar", HOME, R.string.notification_bar, SettingType.BOOL, restyles = true,
                get = { c -> prefs(c).showStatusBar }, set = { c, v -> prefs(c).showStatusBar = bool(v) }),
            SettingDef("home.screenTime", "screenTime", HOME, R.string.screen_time, SettingType.BOOL, loosens = "off",
                get = { c -> c.appUsagePermissionGranted() && Arrangement.SCREEN_TIME !in Arrangement.hidden(c, Arrangement.HOME) },
                set = { c, v ->
                    val hidden = Arrangement.hidden(c, Arrangement.HOME)
                    Arrangement.save(c, Arrangement.HOME, Arrangement.order(c, Arrangement.HOME, Arrangement.HOME_ITEMS),
                        if (bool(v)) hidden - Arrangement.SCREEN_TIME else hidden + Arrangement.SCREEN_TIME)
                },
                guard = offLoosens, permission = { c, v -> if (v == true && !c.appUsagePermissionGranted()) "usage access" else null }),
            SettingDef("home.weather", "weather", HOME, R.string.weather, SettingType.BOOL,
                get = { c -> Weather.isEnabled(c) }, set = { c, v -> prefs(c).weatherOn = bool(v) },
                permission = { c, v -> if (v == true && !Weather.hasLocationPermission(c)) "location" else null }),
            SettingDef("home.temperature", "temperature", HOME, R.string.temperature, SettingType.CHOICE,
                choices = { listOf(Choice("auto", R.string.units_auto_short), Choice("c", text = "°C"), Choice("f", text = "°F")) },
                get = { c -> pick(UNITS, Weather.unit(c), "auto") }, set = { c, v -> Weather.setUnit(c, valueOf(UNITS, v)) }),

            swipe(true),
            swipe(false),
            SettingDef("gestures.swipeDown", "swipeDown", GESTURES, R.string.swipe_down, SettingType.CHOICE,
                choices = { listOf(Choice("notifications", R.string.notifications), Choice("search", R.string.search)) },
                get = { c -> pick(DOWN, prefs(c).swipeDownAction, "notifications") }, set = { c, v -> prefs(c).swipeDownAction = valueOf(DOWN, v) }),
            SettingDef("gestures.doubleTap", "doubleTap", GESTURES, R.string.double_tap_to_lock_screen, SettingType.BOOL,
                get = { c -> prefs(c).lockModeOn && isAccessServiceEnabled(c) }, set = { c, v -> prefs(c).lockModeOn = bool(v) },
                permission = { c, v -> if (v == true && !isAccessServiceEnabled(c)) "accessibility" else null }),
            SettingDef("gestures.homeOnHome", "homeOnHome", GESTURES, R.string.home_on_home, SettingType.CHOICE,
                choices = { listOf(Choice("nothing", R.string.nothing), Choice("recents", R.string.home_on_home_recents),
                    Choice("whereIWas", R.string.home_on_home_where)) },
                get = { c -> pick(HOME_ON_HOME, prefs(c).homeOnHome, "nothing") }, set = { c, v -> prefs(c).homeOnHome = valueOf(HOME_ON_HOME, v) },
                permission = { c, v -> if (v == "recents" && !isAccessServiceEnabled(c)) "accessibility" else null }),
            SettingDef("gestures.recentsCard", "recentsCard", GESTURES, R.string.recents_card, SettingType.BOOL,
                get = { c -> prefs(c).recentsCard }, set = { c, v -> RecentsCard.set(c, bool(v)) }),

            SettingDef("apps.style", "listStyle", APPS, R.string.app_list_style, SettingType.CHOICE,
                choices = { listOf(Choice("pixel", R.string.app_list_pixel), Choice("text", R.string.app_list_text)) },
                get = { c -> if (prefs(c).appListPixel) "pixel" else "text" }, set = { c, v -> prefs(c).appListPixel = v == "pixel" }),
            SettingDef("apps.autoDraw", "autoDraw", APPS, R.string.auto_draw, SettingType.BOOL,
                get = { c -> prefs(c).autoDraw }, set = { c, v -> prefs(c).autoDraw = bool(v) }),
            SettingDef("apps.autoKeyboard", "keyboard", APPS, R.string.auto_show_keyboard, SettingType.BOOL,
                get = { c -> prefs(c).autoShowKeyboard }, set = { c, v -> prefs(c).autoShowKeyboard = bool(v) }),
            SettingDef("apps.openSingleMatch", "singleMatch", APPS, R.string.open_single_match, SettingType.BOOL,
                get = { c -> prefs(c).openSingleMatch }, set = { c, v -> prefs(c).openSingleMatch = bool(v) }),

            SettingDef("checkIn.on", "checkIn", CHECK_IN, R.string.check_in_on, SettingType.BOOL,
                get = { c -> MoodStore(c).load().promptEnabled },
                set = { c, v -> MoodStore(c).update { it.promptEnabled = bool(v); it.promptSnoozedUntil = "" } }),
            SettingDef("checkIn.time", "time", CHECK_IN, R.string.prompt_time, SettingType.TIME, min = 0, max = 1439,
                get = { c -> MoodStore(c).load().promptMinutes }, set = { c, v -> MoodStore(c).setPromptTimes(promptMinutes = int(v)) }),
            SettingDef("checkIn.asks", "asks", CHECK_IN, R.string.check_in_asks, SettingType.LIST,
                choices = { c -> MoodStore(c).load().stats.filter { it.id != MoodStore.USAGE }.map { Choice(it.id, text = it.name) } },
                get = { c -> MoodStore(c).load().stats.filter { it.id != MoodStore.USAGE && it.daily }.map { it.id } },
                set = { c, v -> @Suppress("UNCHECKED_CAST") MoodStore(c).setDaily((v as List<String>).toSet()) }),
            SettingDef("checkIn.missedDay", "missed", CHECK_IN, R.string.ask_missed_day, SettingType.BOOL,
                get = { c -> MoodStore(c).load().catchUpEnabled }, set = { c, v -> MoodStore(c).setPromptTimes(catchUpEnabled = bool(v)) }),
            SettingDef("checkIn.missedUntil", "until", CHECK_IN, R.string.ask_missed_day_until, SettingType.TIME, min = 0, max = 1439,
                get = { c -> MoodStore(c).load().catchUpMinutes }, set = { c, v -> MoodStore(c).setPromptTimes(catchUpMinutes = int(v)) }),

            SettingDef("lists.pages", "list.", LISTS, R.string.settings_lists, SettingType.LIST,
                choices = { c -> ListPages.arranged(c).first.map { id -> Choice(id, ListPages.title(id) ?: 0) } },
                accepts = listOf(ListPages.STATS, ListPages.PROJECTS),
                get = { c -> ListPages.arranged(c).let { (order, off) -> order.filter { it !in off } } },
                set = { c, v ->
                    @Suppress("UNCHECKED_CAST") val on = (v as List<String>).toSet()
                    val order = ListPages.arranged(c).first
                    ListPages.save(c, order, order.filter { it !in on }.toSet())
                }),
            SettingDef("lists.autoSearch", "autoSearch", LISTS, R.string.auto_search, SettingType.BOOL,
                get = { c -> ListSearch.autoOn(c) }, set = { c, v -> ListSearch.setAutoOn(c, bool(v)) }),
            SettingDef("lists.readAhead", "readAhead", LISTS, R.string.ahead_read, SettingType.BOOL,
                get = { c -> Prefs(c).readAhead }, set = { c, v -> Prefs(c).readAhead = bool(v) },
                unavailable = { c -> if (Lists.on(c)) null else "This build only has cards." }),
            SettingDef("lists.readAheadMinutes", "readAheadMinutes", LISTS, R.string.ahead_read_every, SettingType.INT,
                min = app.olauncher.helper.AheadRules.EVERY_MIN, max = app.olauncher.helper.AheadRules.EVERY_MAX,
                get = { c -> Prefs(c).readAheadMinutes }, set = { c, v -> Prefs(c).readAheadMinutes = int(v) },
                unavailable = { c -> if (Lists.on(c)) null else "This build only has cards." }),
            SettingDef("lists.projectsSeconds", "projectsSeconds", LISTS, R.string.projects_update_every, SettingType.INT,
                min = 0, max = app.olauncher.ui.ProjectsLiveRules.EVERY_MAX,
                get = { c -> Prefs(c).projectsSeconds }, set = { c, v -> Prefs(c).projectsSeconds = int(v) }),

            SettingDef("cards.pageStyle", "pageStyle", CARDS, R.string.lists_page_style, SettingType.CHOICE,
                choices = { listOf(Choice(Lists.LISTS, R.string.lists_style_lists), Choice(Lists.CARDS, R.string.lists_style_cards)) },
                get = { c -> Lists.style(c) }, set = { c, v -> Lists.setStyle(c, str(v)) },
                unavailable = { c -> if (Lists.on(c)) null else "This build only has cards." }),
            SettingDef("cards.titleStyle", "cardTitle", CARDS, R.string.card_title_style, SettingType.CHOICE,
                choices = { TitleStyle.entries.map { Choice(it.name.lowercase(), it.label) } },
                get = { c -> CardLook.titleStyle(c).name.lowercase() }, set = { c, v -> CardLook.setTitleStyle(c, TitleStyle.valueOf(str(v).uppercase())) }),
            SettingDef("cards.titleSize", "cardTitleSize", CARDS, R.string.card_title_size, SettingType.CHOICE,
                choices = { TitleSize.entries.map { Choice(it.name.lowercase(), it.label) } },
                get = { c -> CardLook.titleSize(c).name.lowercase() }, set = { c, v -> CardLook.setTitleSize(c, TitleSize.valueOf(str(v).uppercase())) }),
            SettingDef("cards.titleSide", "cardTitleSide", CARDS, R.string.card_title_side, SettingType.CHOICE,
                choices = { TitleSide.entries.map { Choice(it.name.lowercase(), it.label) } },
                get = { c -> CardLook.titleSide(c).name.lowercase() }, set = { c, v -> CardLook.setTitleSide(c, TitleSide.valueOf(str(v).uppercase())) }),
            SettingDef("cards.controls", "cardControls", CARDS, R.string.card_controls, SettingType.CHOICE,
                choices = { ControlStyle.entries.map { Choice(it.name.lowercase(), it.label) } },
                get = { c -> CardControls.style(c).name.lowercase() }, set = { c, v -> CardControls.set(c, ControlStyle.valueOf(str(v).uppercase())) }),
            SettingDef("cards.tags", "cardTags", CARDS, R.string.card_tags_layout, SettingType.CHOICE,
                choices = { TagMode.entries.map { Choice(it.name.lowercase(), it.label) } },
                get = { c -> CardLook.tagMode(c).name.lowercase() }, set = { c, v -> CardLook.setTagMode(c, TagMode.valueOf(str(v).uppercase())) }),
            SettingDef("cards.tagSize", "cardTagSize", CARDS, R.string.card_tags_size, SettingType.CHOICE,
                choices = { TagSize.entries.map { Choice(it.name.lowercase(), it.label) } },
                get = { c -> CardLook.tagSize(c).name.lowercase() }, set = { c, v -> CardLook.setTagSize(c, TagSize.valueOf(str(v).uppercase())) }),

            SettingDef("stats.weekStarts", "weekStarts", STATS, R.string.week_starts, SettingType.CHOICE,
                choices = { WEEK.map { (k, d) -> Choice(k, text = d.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())) } },
                get = { _ -> pick(WEEK, Week.first, "monday") }, set = { c, v -> Week.set(c, valueOf(WEEK, v)) }),
            SettingDef("stats.newOnHome", "newOnHome", STATS, R.string.settings_new_on_home, SettingType.BOOL,
                get = { c -> StatsHomeFragment.showsNewStats(c) }, set = { c, v -> StatsHomeFragment.setShowsNewStats(c, bool(v)) }),
            SettingDef("stats.stepGoal", "stepGoal", STATS, R.string.step_goal, SettingType.INT, min = 1000, max = 50000,
                get = { c -> Steps.goal(c) }, set = { c, v -> Steps.setGoal(c, int(v)) }),
            SettingDef("stats.pornFromMac", "pornFromMac", STATS, R.string.porn_from_mac, SettingType.BOOL,
                get = { c -> DeviceTime.pornOn(c) }, set = { c, v -> DeviceTime.setPornOn(c, bool(v)) }),

            SettingDef("places.find", "find", PLACES, R.string.places_find, SettingType.BOOL, loosens = "off",
                get = { c -> Places.enabled(c) }, set = { c, v -> Places.setEnabled(c, bool(v)) }, guard = offLoosens,
                permission = { c, v -> if (v == true && !Weather.hasLocationPermission(c)) "location" else null }),
            SettingDef("places.routes", "routes", PLACES, R.string.routes_record, SettingType.BOOL,
                get = { c -> Routes.recording(c) }, set = { c, v -> Routes.setRecording(c, bool(v)) }),
            SettingDef("places.dayPlaces", "dayPlaces", PLACES, R.string.routes_day_places, SettingType.BOOL,
                get = { c -> Routes.placesOnDayMap(c) }, set = { c, v -> Routes.setPlacesOnDayMap(c, bool(v)) }),

            SettingDef("money.weekLimit", "limit", MONEY, R.string.week_limit, SettingType.INT, min = 0, max = 10_000_000,
                loosens = "raise",
                get = { c -> Spending.weekLimitCents(c) }, set = { c, v -> Spending.setWeekLimitCents(c, (v as Number).toLong()) },
                guard = { _, old, new ->
                    val o = (old as? Number)?.toLong() ?: 0L
                    val n = (new as Number).toLong()
                    if (o > 0 && (n <= 0 || n > o)) Guard.LOOSENS else Guard.NONE
                }),
            SettingDef("money.carryOver", "carryOver", MONEY, R.string.settings_carry_over, SettingType.BOOL, loosens = "off",
                get = { c -> Spending.carryOver(c) }, set = { c, v -> Spending.setCarryOver(c, bool(v)) }, guard = offLoosens),
            SettingDef("money.leftOnHome", "onHome", MONEY, R.string.money_left_on_home, SettingType.BOOL,
                get = { c -> Spending.showOnHome(c) }, set = { c, v -> Spending.setShowOnHome(c, bool(v)) }),

            SettingDef("notes.dictationLanguage", "dictationLanguage", NOTES, R.string.dictation_language, SettingType.CHOICE,
                choices = { listOf(Choice("phone", R.string.dictation_language_phone)) + DictationAudio.LANGUAGES.map { Choice(it, text = it) } },
                get = { c -> VoiceNotes.language(c) ?: "phone" }, set = { c, v -> VoiceNotes.setLanguage(c, str(v).takeIf { it != "phone" }) }),
            SettingDef("notes.voiceToText", "voiceToText", NOTES, R.string.voice_to_text, SettingType.CHOICE,
                choices = { listOf(Choice("live", R.string.voice_to_text_live), Choice("after", R.string.voice_to_text_after)) },
                get = { c -> if (VoiceNotes.live(c)) "live" else "after" }, set = { c, v -> VoiceNotes.setLive(c, v == "live") }),
            SettingDef("notes.liveWords", "liveWords", NOTES, R.string.live_words, SettingType.CHOICE,
                choices = { listOf(Choice("end", R.string.live_words_end), Choice("speaking", R.string.live_words_speaking)) },
                get = { c -> if (VoiceNotes.liveWords(c)) "speaking" else "end" }, set = { c, v -> VoiceNotes.setLiveWords(c, v == "speaking") }),

            SettingDef("battery.fewerScreenChanges", "fewerScreenChanges", BATTERY, R.string.fewer_screen_changes, SettingType.BOOL,
                get = { c -> prefs(c).fewerScreenChanges },
                set = { c, v -> prefs(c).fewerScreenChanges = bool(v); MyAccessibilityService.refreshWatching() }),
            SettingDef("battery.screenOffChecks", "screenOffChecks", BATTERY, R.string.screen_off_checks, SettingType.CHOICE,
                choices = { listOf(Choice("15", R.string.every_15_seconds), Choice("60", R.string.every_minute), Choice("300", R.string.every_5_minutes)) },
                get = { c -> prefs(c).screenOffCheckSeconds.toString() }, set = { c, v -> prefs(c).screenOffCheckSeconds = str(v).toInt() }),
            SettingDef("battery.musicBackup", "musicBackup", BATTERY, R.string.music_backup, SettingType.CHOICE,
                choices = { listOf(Choice("0", R.string.after_every_song), Choice("15", R.string.every_15_minutes), Choice("60", R.string.every_hour)) },
                get = { c -> prefs(c).musicBackupMinutes.toString() },
                set = { c, v -> prefs(c).musicBackupMinutes = str(v).toInt(); BackupManager.musicBackupChanged(c) }),
            SettingDef("battery.newsEvery", "newsEvery", BATTERY, R.string.news_every, SettingType.CHOICE,
                choices = { listOf(Choice("1", R.string.every_minute), Choice("5", R.string.every_5_minutes), Choice("15", R.string.every_15_minutes)) },
                get = { c -> prefs(c).newsMinutes.toString() }, set = { c, v -> prefs(c).newsMinutes = str(v).toInt() }),

            SettingDef("pa.sideButton", "t3s.sideButton", PROJECTS_PA, R.string.t3s_side_button_opens, SettingType.CHOICE,
                choices = { T3SideButton.entries.map { Choice(it.wire, QuickSheetSettings.label(it)) } },
                get = { c -> T3QuickStore.sideButton(c).wire }, set = { c, v -> T3QuickStore.setSideButton(c, T3SideButton.of(str(v))) }),
            SettingDef("pa.glassLook", "t3s.glassLook", PROJECTS_PA, R.string.t3s_glass_style, SettingType.CHOICE,
                choices = { GlassLook.entries.map { Choice(it.wire, QuickSheetSettings.label(it)) } },
                get = { c -> T3QuickStore.glassLook(c).wire }, set = { c, v -> T3QuickStore.setGlassLook(c, GlassLook.of(str(v))) }),
            SettingDef("pa.iconsOpen", "t3s.iconsOpen", PROJECTS_PA, R.string.t3s_icons_open, SettingType.BOOL,
                get = { c -> T3QuickStore.iconsOpen(c) }, set = { c, v -> T3QuickStore.setIconsOpen(c, bool(v)) }),
            SettingDef("pa.iconNames", "t3s.iconNames", PROJECTS_PA, R.string.t3s_icon_names, SettingType.BOOL,
                get = { c -> T3QuickStore.iconNames(c) }, set = { c, v -> T3QuickStore.setIconNames(c, bool(v)) }),
            SettingDef("pa.pills", "t3s.pills", PROJECTS_PA, R.string.t3s_pills, SettingType.BOOL,
                get = { c -> T3QuickStore.pills(c) }, set = { c, v -> T3QuickStore.setPills(c, bool(v)) }),
            SettingDef("pa.pillStyle", "t3s.pillStyle", PROJECTS_PA, R.string.t3s_pill_style, SettingType.CHOICE,
                choices = { T3PillStyle.entries.map { Choice(it.wire, QuickSheetSettings.styleLabel(it)) } },
                get = { c -> T3QuickStore.pillStyle(c).wire }, set = { c, v -> T3QuickStore.setPillStyle(c, T3PillStyle.of(str(v))) }),
            pill(T3ChatPill.SCREEN),
            pill(T3ChatPill.FILE),
            pill(T3ChatPill.PHOTO),
            pill(T3ChatPill.IMAGE),
            pill(T3ChatPill.SCREENSHOTS),
            pill(T3ChatPill.COPY),
            SettingDef("pa.replyBubble", "t3s.replyBubble", PROJECTS_PA, R.string.t3s_reply_bubble, SettingType.CHOICE,
                choices = { listOf(Choice("off", R.string.t3s_reply_bubble_off), Choice("sideButton", R.string.t3s_reply_bubble_side),
                    Choice("replies", R.string.t3s_reply_bubble_replies), Choice("all", R.string.t3s_reply_bubble_all)) },
                get = { c -> ReplyBubbleStore.mode(c).wire },
                set = { c, v -> ReplyBubbleStore.setMode(c, str(v)); ReplyBubble.refresh(); T3Push.register(c) }),
            SettingDef("pa.replyBubbleHome", "t3s.replyBubbleHome", PROJECTS_PA, R.string.t3s_reply_bubble_home, SettingType.BOOL,
                get = { c -> ReplyBubbleStore.home(c) }, set = { c, v -> ReplyBubbleStore.setHome(c, bool(v)) }),
            SettingDef("pa.replyBubbleShrink", "t3s.replyBubbleShrink", PROJECTS_PA, R.string.t3s_reply_bubble_shrink, SettingType.CHOICE,
                choices = { listOf(Choice("5", R.string.t3s_seconds_5), Choice("10", R.string.t3s_seconds_10), Choice("20", R.string.t3s_seconds_20),
                    Choice("30", R.string.t3s_seconds_30), Choice("0", R.string.t3s_never)) },
                get = { c -> ReplyBubbleStore.shrink(c).toString() }, set = { c, v -> ReplyBubbleStore.setShrink(c, str(v).toInt()) }),
            SettingDef("pa.replyBubbleOpens", "t3s.replyBubbleOpens", PROJECTS_PA, R.string.t3s_reply_bubble_opens, SettingType.CHOICE,
                choices = { listOf(Choice("glass", R.string.t3s_glass_chat), Choice("chat", R.string.t3s_opens_chat)) },
                get = { c -> ReplyBubbleStore.opens(c).wire }, set = { c, v -> ReplyBubbleStore.setOpens(c, str(v)) }),
            SettingDef("pa.replyBubblePin", "t3s.replyBubblePin", PROJECTS_PA, R.string.t3s_reply_bubble_pin, SettingType.BOOL,
                get = { c -> ReplyBubbleStore.pinned(c) }, set = { c, v -> ReplyBubbleStore.setPinned(c, bool(v)); ReplyBubble.refresh() }),
            SettingDef("pa.afterSending", "t3s.after", PROJECTS_PA, R.string.t3s_after_sending, SettingType.CHOICE,
                choices = { listOf(Choice("close", R.string.t3s_close), Choice("stayOpen", R.string.t3s_stay_open)) },
                get = { c -> if (T3QuickStore.stayOpen(c)) "stayOpen" else "close" }, set = { c, v -> T3QuickStore.setStayOpen(c, v == "stayOpen") }),
            SettingDef("pa.recordOnOpen", "t3s.recordOnOpen", PROJECTS_PA, R.string.t3s_record_on_open, SettingType.BOOL,
                get = { c -> T3QuickStore.recordOnOpen(c) }, set = { c, v -> T3QuickStore.setRecordOnOpen(c, bool(v)) }),
            SettingDef("pa.screenOnOpen", "t3s.screenOnOpen", PROJECTS_PA, R.string.t3s_screen_on_open, SettingType.BOOL,
                get = { c -> T3QuickStore.screenOnOpen(c) }, set = { c, v -> T3QuickStore.setScreenOnOpen(c, bool(v)) }),
            SettingDef("pa.privateApps", "t3s.privateApps", PROJECTS_PA, R.string.t3s_private_apps, SettingType.LIST,
                get = { c -> ScreenSight.privateApps(c).sorted() },
                set = { c, v -> @Suppress("UNCHECKED_CAST") ScreenSight.setPrivateApps(c, (v as List<String>).mapNotNull { ScreenSight.packageOf(c, it) }.toSet()) },
                refuses = { c, v ->
                    @Suppress("UNCHECKED_CAST") (v as List<String>).firstOrNull { ScreenSight.packageOf(c, it) == null }
                        ?.let { c.getString(R.string.assistant_notifications_no_app, it) }
                }),
            SettingDef("pa.openInLockdown", "t3s.lockdown", PROJECTS_PA, R.string.t3s_open_in_lockdown, SettingType.BOOL,
                get = { c -> T3QuickStore.openInLockdown(c) }, set = { c, v -> T3QuickStore.setOpenInLockdown(c, bool(v)) },
                loosens = "on", guard = { _, old, new -> if (old == false && new == true) Guard.LOOSENS else Guard.NONE }),

            sound(T3Kind.QUIZ, R.string.t3_sound_quiz),
            sound(T3Kind.APPROVAL, R.string.t3_sound_approval),
            sound(T3Kind.WAITING, R.string.t3_sound_waiting),
            sound(T3Kind.STOPPED, R.string.t3_sound_stopped),
            sound(T3Kind.DONE, R.string.t3_sound_done),
            SettingDef("t3.summaryCards", "t3.summaryCards", PROJECTS_T3, R.string.t3p_summary_cards, SettingType.CHOICE,
                choices = { listOf(Choice("card", R.string.t3p_one_card), Choice("headings", R.string.t3p_per_heading)) },
                get = { c -> if (T3Drafts.perHeading(c)) "headings" else "card" }, set = { c, v -> T3Drafts.setPerHeading(c, v == "headings") }),
            SettingDef("t3.sendInBackground", "t3s.sendInBackground", PROJECTS_T3, R.string.t3s_send_in_background, SettingType.BOOL,
                get = { c -> T3QuickStore.sendInBackground(c) }, set = { c, v -> T3QuickStore.setSendInBackground(c, bool(v)) }),
            SettingDef("t3.inProjects", "t3.inProjects", PROJECTS_T3, R.string.t3_in_projects, SettingType.BOOL,
                get = { c -> ProjectRegistry.T3 !in Arrangement.hidden(c, ListOps.PROJECTS) },
                set = { c, v ->
                    val hidden = Arrangement.hidden(c, ListOps.PROJECTS)
                    Arrangement.setHidden(c, ListOps.PROJECTS, if (bool(v)) hidden - ProjectRegistry.T3 else hidden + ProjectRegistry.T3)
                }),
            phoneNumber(T3PhoneKey.SCREENSHOT_MINUTES, R.string.t3p_screenshot_minutes),
            phoneNumber(T3PhoneKey.BURST_SECONDS, R.string.t3p_burst_seconds),
            phoneNumber(T3PhoneKey.MEDIA_DAYS, R.string.t3p_media_days),
            phoneNumber(T3PhoneKey.MEDIA_MEGABYTES, R.string.t3p_media_megabytes),
            phoneNumber(T3PhoneKey.IMAGE_PX, R.string.t3p_image_px),
            phoneNumber(T3PhoneKey.DISCARD_SECONDS, R.string.t3p_discard_seconds),
            phoneNumber(T3PhoneKey.SECRET_MINUTES, R.string.t3p_secret_minutes),
            phoneNumber(T3PhoneKey.STATS_SECONDS, R.string.t3p_stats_seconds),
            phoneNumber(T3PhoneKey.ROW_MINUTES, R.string.t3p_row_minutes),
            phoneNumber(T3PhoneKey.PICTURE_HEIGHT, R.string.t3p_picture_height),
            phoneNumber(T3PhoneKey.JOURNAL_WORDS, R.string.t3p_journal_words, NOTES),

            SettingDef("alarms.onHome", "alarms.onHome", ALARMS, R.string.alarm_set_home, SettingType.BOOL,
                get = { c -> AlarmStore.onHome(c) }, set = { c, v -> AlarmStore.setOnHome(c, bool(v)) }),
            SettingDef("alarms.clockOpens", "alarms.clockOpens", ALARMS, R.string.alarm_set_clock, SettingType.CHOICE, choices = { ALARM_CLOCKS.map { (v, l) -> Choice(v, l) } },
                get = { c -> AlarmStore.clockOpens(c) }, set = { c, v -> AlarmStore.setClockOpens(c, str(v)) }),
            *ALARM_NUMBERS.map { n ->
                SettingDef(n.id, n.id, ALARMS, n.title, SettingType.INT, min = n.number.range.first, max = n.number.range.last,
                    get = { c -> AlarmStore.number(c, n.number) }, set = { c, v -> AlarmStore.setNumber(c, n.number, int(v)) },
                    refuses = { c, _ -> if (n.number.guards) AlarmStore.held(c) else null })
            }.toTypedArray(),

            SettingDef("workout.smallStep", "workout.smallStep", WORKOUT, R.string.workout_small_step, SettingType.CHOICE,
                choices = { WorkoutStore.SMALL_STEPS.map { Choice(WorkoutRules.number(it), text = "${WorkoutRules.number(it)} kg") } },
                get = { c -> WorkoutRules.number(WorkoutStore.smallStep(c)) }, set = { c, v -> WorkoutStore.setSmallStep(c, str(v).toDouble()) }),
            SettingDef("workout.largeStep", "workout.largeStep", WORKOUT, R.string.workout_large_step, SettingType.CHOICE,
                choices = { WorkoutStore.LARGE_STEPS.map { Choice(WorkoutRules.number(it), text = "${WorkoutRules.number(it)} kg") } },
                get = { c -> WorkoutRules.number(WorkoutStore.largeStep(c)) }, set = { c, v -> WorkoutStore.setLargeStep(c, str(v).toDouble()) }),
            SettingDef("workout.fillExercise", "workout.fillExercise", WORKOUT, R.string.workout_fill, SettingType.BOOL,
                get = { c -> WorkoutStore.fills(c) }, set = { c, v -> WorkoutStore.setFills(c, bool(v)) }),

            SettingDef("almanac.columns", "almanac.columns", ALMANAC, R.string.almanac_columns, SettingType.INT, min = AlmanacRules.COLUMNS_MIN, max = AlmanacRules.COLUMNS_MAX,
                get = { c -> AlmanacStore.columns(c) }, set = { c, v -> AlmanacStore.setColumns(c, int(v)) }),
            SettingDef("almanac.order", "almanac.order", ALMANAC, R.string.almanac_order, SettingType.CHOICE, choices = { ALMANAC_ORDERS.map { (v, l) -> Choice(v, l) } },
                get = { c -> if (AlmanacStore.newestFirst(c)) "newest" else "oldest" }, set = { c, v -> AlmanacStore.setNewestFirst(c, str(v) == "newest") }),
            SettingDef("almanac.moment", "almanac.moment", ALMANAC, R.string.almanac_new, SettingType.CHOICE, choices = { ALMANAC_MOMENTS.map { (v, l) -> Choice(v, l) } },
                get = { c -> AlmanacStore.moment(c) }, set = { c, v -> AlmanacStore.setMoment(c, str(v)) }),
            SettingDef("almanac.download", "almanac.download", ALMANAC, R.string.almanac_download, SettingType.CHOICE, choices = { ALMANAC_DOWNLOADS.map { (v, l) -> Choice(v, l) } },
                get = { c -> AlmanacStore.download(c) }, set = { c, v -> AlmanacStore.setDownload(c, str(v)) }),

            SettingDef("lockdown.blockNewApps", "blockNew", LOCKDOWN, R.string.lockdown_block_new_apps, SettingType.BOOL, loosens = "off",
                get = { c -> prefs(c).lockdownBlockNew }, set = { c, v -> NewApps.setOn(prefs(c), bool(v)) }, guard = offLoosens),
            assistantSwitch(AssistantLockdown.PHONE_SETTING, R.string.lockdown_assistant_phone, Lockdown.Device.PHONE),
            assistantSwitch(AssistantLockdown.MAC_SETTING, R.string.lockdown_assistant_mac, Lockdown.Device.MAC),
            guardSwitch(Lockdown.Lock.APP_LIST, R.string.lockdown_lock_app_list),
            guardSwitch(Lockdown.Lock.APP_CHANGES, R.string.lockdown_lock_app_changes),
            guardSwitch(Lockdown.Lock.HIDDEN_APPS, R.string.lockdown_lock_hidden_apps),
            guardSwitch(Lockdown.Lock.LAUNCHER, R.string.lockdown_lock_launcher),
            guardSwitch(Lockdown.Lock.PROTECT, R.string.lockdown_lock_protect),
            guardSwitch(Lockdown.Lock.SYSTEM_SETTINGS, R.string.lockdown_lock_system),
            SettingDef("lockdown.keepHome", "keepHome", LOCKDOWN_GUARDS, R.string.lockdown_keep_home, SettingType.BOOL, loosens = "off",
                get = { c -> prefs(c).lockdownKeepHome }, set = { c, v -> prefs(c).lockdownKeepHome = bool(v) }, guard = offLoosens),
            appLock(AppLocks.PHONE_SITES, R.string.app_lock_phone_sites),
            appLock(AppLocks.MAC, R.string.app_lock_mac),
            appLock(AppLocks.TV, R.string.app_lock_tv),
            SettingDef("lockdown.defensive.on", "defensive.on", LOCKDOWN_DEFENSIVE, R.string.defensive_mode, SettingType.BOOL, loosens = "defensive",
                get = { c -> DefensiveStore.on(c) }, set = { c, v -> DefensiveStore.setOn(c, bool(v)) }, guard = { _, _, _ -> Guard.DEFENSIVE }),
            habit(Defensive.Habit.SCREEN, R.string.defensive_screen_time),
            habit(Defensive.Habit.LATE, R.string.defensive_late_nights),
            habit(Defensive.Habit.MORNING, R.string.defensive_mornings),
            habit(Defensive.Habit.APP, R.string.defensive_one_app),
            habit(Defensive.Habit.SPEND, R.string.defensive_spending),
            SettingDef("lockdown.defensive.shoppingApps", "defensive.shop", LOCKDOWN_DEFENSIVE, R.string.defensive_shopping_apps, SettingType.LIST,
                loosens = "defensive",
                get = { c -> DefensiveStore.shopApps(c).sorted() },
                set = { c, v -> @Suppress("UNCHECKED_CAST") DefensiveStore.setShopApps(c, (v as List<String>).toSet()) },
                guard = { _, _, _ -> Guard.DEFENSIVE }),
            SettingDef("notifications.on", "notifications.on", LOCKDOWN_DEVICES, R.string.assistant_notifications, SettingType.BOOL,
                get = { c -> NotificationHistory.on(c) }, set = { c, v -> NotificationHistory.setOn(c, bool(v)) },
                permission = { c, v -> if (v == true && !Spending.isEnabled(c)) "notification access" else null }),
            SettingDef("notifications.leaveOut", "notifications.leaveOut", LOCKDOWN_DEVICES, R.string.assistant_notifications_leave_out, SettingType.LIST,
                get = { c -> NotificationHistory.leftOut(c).sorted() },
                set = { c, v -> @Suppress("UNCHECKED_CAST") NotificationHistory.setLeftOut(c, v as List<String>) },
                refuses = { c, v ->
                    @Suppress("UNCHECKED_CAST") (v as List<String>).firstOrNull { NotificationHistory.packageOf(c, it) == null }
                        ?.let { c.getString(R.string.assistant_notifications_no_app, it) }
                }),
            SettingDef("notifications.days", "notifications.days", LOCKDOWN_DEVICES, R.string.assistant_notifications_days, SettingType.INT,
                min = NotificationRules.MIN_DAYS, max = NotificationRules.MAX_DAYS,
                get = { c -> NotificationHistory.days(c) }, set = { c, v -> NotificationHistory.setDays(c, int(v)) }),
            SettingDef("lockdown.pauseLength", "pauseLength", LOCKDOWN_LIMITS, R.string.pause_length, SettingType.INT, loosens = "lower",
                min = PAUSES.first(), max = PAUSES.last(),
                get = { c -> prefs(c).pauseSeconds }, set = { c, v -> prefs(c).pauseSeconds = v.toString().toDouble().toInt() },
                guard = { _, old, new -> if (new.toString().toDouble() < (old?.toString()?.toDoubleOrNull() ?: 0.0)) Guard.LOOSENS else Guard.NONE }),
            SettingDef("lockdown.pauseGrows", "pauseGrows", LOCKDOWN_LIMITS, R.string.pause_grows, SettingType.BOOL, loosens = "off",
                get = { c -> prefs(c).pauseGrows }, set = { c, v -> prefs(c).pauseGrows = bool(v) }, guard = offLoosens),
            SettingDef("lockdown.useForLengths", "useFor", LOCKDOWN_LIMITS, R.string.use_for_lengths, SettingType.CHOICE, loosens = "longer",
                choices = { c -> AppPause.USE_FOR_SETS.mapIndexed { i, set -> Choice(i.toString(), text = set.joinToString(", ") { c.getString(R.string.minutes_short, it) }) } },
                get = { c -> AppPause.USE_FOR_SETS.indexOf(AppPause.useForLengths(c)).coerceAtLeast(0).toString() },
                set = { c, v -> AppPause.setUseForSet(c, str(v).toInt()) },
                guard = { _, old, new ->
                    val o = AppPause.USE_FOR_SETS.getOrNull((old as? String)?.toIntOrNull() ?: 0)?.max() ?: 0
                    if (AppPause.USE_FOR_SETS[(new as String).toInt()].max() > o) Guard.LOOSENS else Guard.NONE
                }),
            SettingDef("lockdown.breakBubble", "bubble", LOCKDOWN_BREAKS, R.string.lockdown_break_bubble, SettingType.BOOL,
                get = { c -> prefs(c).lockdownBreakBubble }, set = { c, v -> prefs(c).lockdownBreakBubble = bool(v) }),
            SettingDef("lockdown.breakBubbleSize", "bubbleSize", LOCKDOWN_BREAKS, R.string.lockdown_break_bubble_size, SettingType.CHOICE,
                choices = { listOf(Choice("small", R.string.size_small), Choice("normal", R.string.size_normal), Choice("large", R.string.size_large)) },
                get = { c -> listOf("small", "normal", "large")[prefs(c).lockdownBreakBubbleSize.coerceIn(0, 2)] },
                set = { c, v -> prefs(c).lockdownBreakBubbleSize = listOf("small", "normal", "large").indexOf(str(v)) }),
            SettingDef("lockdown.homeWidget", "widget", LOCKDOWN_SCREEN, R.string.lockdown_home_widget, SettingType.CHOICE,
                choices = { c -> WIDGET.map { (k, m) -> Choice(k, if (m == 0) R.string.off else 0, if (m == 0) null else c.getString(R.string.lockdown_a_tap, "${m}m")) } },
                get = { c -> if (prefs(c).lockdownHomeWidget) pick(WIDGET, prefs(c).lockdownWidgetMinutes, "off") else "off" },
                set = { c, v ->
                    val m = valueOf(WIDGET, v)
                    prefs(c).lockdownHomeWidget = m > 0
                    if (m > 0) prefs(c).lockdownWidgetMinutes = m
                }),
            SettingDef("lockdown.greyscale", "greyscale", LOCKDOWN_SCREEN, R.string.lockdown_greyscale, SettingType.BOOL, loosens = "off",
                get = { c -> prefs(c).lockdownGrayscale }, set = { c, v -> prefs(c).lockdownGrayscale = bool(v) }, guard = offLoosens,
                permission = { c, v -> if (v == true && !LockdownSystem.canGrayscale(c)) "greyscale" else null }),
            SettingDef("lockdown.notification", "notification", LOCKDOWN_SCREEN, R.string.lockdown_notification, SettingType.BOOL,
                get = { c -> prefs(c).lockdownNotification && LockdownSystem.canNotify(c) }, set = { c, v -> prefs(c).lockdownNotification = bool(v) },
                permission = { c, v -> if (v == true && !LockdownSystem.canNotify(c)) "notifications" else null }),
        )
    }

    val elsewhere: Map<String, String> = linkedMapOf(
        "almanac.space" to "nav", "hidden" to "nav", "homeAvatar" to "nav", "drawingReset" to "home.drawing.place", "moveWidgets" to "phoneOnly", "homeAppList" to "nav", "partReset" to "home.look.reset", "lookReset" to "home.look.reset", "hiddenApps" to "apps.unhide", "homes" to "nav", "today" to "nav",
        "delete" to "places.history.delete", "calls" to "phoneOnly", "report" to "phoneOnly", "claudeKey" to "phoneOnly", "summarise" to "phoneOnly",
        "item." to "phoneOnly", "holdOrder" to "phoneOnly", "hidden." to "lists.row.hide", "stat." to "nav", "newStat" to "stats.create",
        "folder" to "phoneOnly", "export" to "phoneOnly", "import" to "phoneOnly", "launcher" to "phoneOnly", "tutorial" to "phoneOnly",
        "appInfo" to "phoneOnly", "version" to "nav", "lastError" to "nav", "update" to "phoneOnly", "app:" to "apps.unhide", "none" to "nav",
        "section." to "nav", "holdHome" to "phoneOnly", "limits" to "nav", "setup" to "nav", "stats" to "nav", "lists" to "nav", "status" to "nav", "device." to "nav",
        "start" to "lockdown.py", "addTime" to "lockdown.py", "endBreak" to "lockdown.py", "takeBreak" to "lockdown.py", "keepOn" to "lockdown.py",
        "endEarly" to "lockdown.py", "appsAndSites" to "lockdown.py", "accessibility" to "phoneOnly", "t3Lock." to "project-tool",
        "schedule." to "lockdown.py", "schedules" to "lockdown.py", "addSchedule" to "lockdown.py", "place." to "lockdown.places.remove",
        "places" to "nav", "addPlace" to "lockdown.places.add", "trigger." to "lockdown.py", "running." to "nav", "lockAfter" to "lockdown.py",
        "addTrigger" to "lockdown.py", "pool" to "lockdown.py", "off." to "lockdown.py", "earn" to "lockdown.py", "every" to "lockdown.py",
        "cap" to "lockdown.py", "reset" to "lockdown.py", "needs" to "lockdown.py", "makeUp" to "lockdown.py", "screenOff" to "lockdown.py",
        "noBreaks" to "nav", "addOff" to "lockdown.py", "auto" to "lockdown.py", "phrase" to "lockdown.py", "changePassword" to "phoneOnly",
        "setPassword" to "phoneOnly", "recovery" to "phoneOnly", "phone" to "nav", "mac" to "phoneOnly", "tv" to "phoneOnly", "assistant" to "phoneOnly", "screenPictures" to "phoneOnly", "messages" to "phoneOnly",
        "modifySettings" to "phoneOnly", "dndAccess" to "phoneOnly",
        "addSite" to "lockdown.py", "usageAccess" to "phoneOnly", "noBlocked" to "nav", "noApps" to "nav", "columns" to "nav", "add:" to "limits.set",
        "part.opens." to "phoneOnly", "limitTime" to "limits.set", "limitOpens" to "limits.set", "limitMode" to "limits.set", "limitPause" to "pauses.set", "limitUseFor" to "pauses.set",
        "limitLockdown" to "lockdown.py", "suggest:" to "lockdown.py",
        "usage" to "phoneOnly", "blocks" to "nav", "turnsOn" to "nav", "unlock" to "nav", "permissions" to "nav",
        "showInList" to "lists.row.hide", "name" to "places.edit", "icon" to "places.edit", "colour" to "places.edit", "bubbleSize" to "places.edit",
        "map" to "places.edit", "wifi." to "places.edit", "addWifi" to "places.edit", "kind" to "places.edit", "remove" to "places.delete",
        "name." to "nav", "merge" to "money.shop.merge", "split" to "money.shop.split", "combine" to "apps.combine",
        "daily" to "stats.edit", "medicine" to "stats.edit", "nextDay" to "stats.edit", "invert" to "stats.edit", "scale" to "stats.create",
        "labels" to "stats.edit", "labelsDefault" to "stats.edit", "labelsClear" to "stats.edit", "phrasesClear" to "stats.edit", "phrases" to "stats.edit", "inList" to "lists.row.hide", "card:" to "cards.hide", "folder:" to "lists.row.hide",
        "project." to "nav", "t3s.key" to "phoneOnly", "t3.textSize" to "setting:home.t3TextSize", "essentials" to "money.group.essential",
        "t3." to "project-tool", "nl." to "project-tool", "own." to "project-tool", "subs" to "project-tool",
    )

    val PHONE_ONLY_REASON = mapOf(
        "phoneOnly" to "Needs the phone: a picker, a permission, a sign-in, or an Android screen.",
        "nav" to "Opens a page or shows information; nothing to change.",
        "lockdown.py" to "Lockdown's own rules: changed through lockdown.py plan and confirm.",
        "project-tool" to "T3, Massage and the newsletter have their own tools (T3 Mod's shared settings included).",
    )

    fun def(id: String): SettingDef? = defs.firstOrNull { it.id == id }

    fun label(context: Context, res: Int) = if (res == 0) "" else context.getString(res)

    fun valueJson(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Collection<*> -> JSONArray(value)
        else -> value
    }

    fun export(context: Context): JSONArray = JSONArray().apply {
        defs.forEach { d ->
            val o = JSONObject()
                .put("id", d.id)
                .put("page", JSONArray(d.page.map { label(context, it) }))
                .put("label", label(context, d.labelNow(context)))
                .put("type", d.type.wire)
                .put("loosens", d.loosens)
                .put("value", valueJson(runCatching { d.get(context) }.getOrNull()))
            val choices = runCatching { d.choices(context) }.getOrDefault(emptyList())
            if (choices.isNotEmpty()) o.put("choices", JSONArray(choices.map { ch ->
                JSONObject().put("value", ch.value).put("label", ch.text ?: label(context, ch.label).ifEmpty { ch.value })
            }))
            d.remote?.let { o.put("remote", it) }
            d.min?.let { o.put("min", it) }
            d.max?.let { o.put("max", it) }
            d.unavailable(context)?.let { o.put("unavailable", it) }
            put(o)
        }
    }

    fun values(context: Context): JSONObject = JSONObject().apply {
        defs.forEach { d -> put(d.id, valueJson(runCatching { d.get(context) }.getOrNull())) }
    }

    fun convert(context: Context, d: SettingDef, raw: Any?): Any {
        val name = label(context, d.labelNow(context)).ifEmpty { d.id }
        val choices = runCatching { d.choices(context) }.getOrDefault(emptyList())
        val labels = choices.map { it.text ?: label(context, it.label).ifEmpty { it.value } }
        return SettingValues.convert(d.type, name, raw, choices.map { it.value }, labels, d.accepts, d.min, d.max)
    }

    internal val op: OpArea = object : OpArea {
        override val ops = listOf(Op(
            name = "setting.set",
            locks = Locks.none("settings are never locked"),
            guard = { c ->
                val d = def(c.str("id")) ?: AssistantRules.missing(SettingValues.MISSING)
                val new = convert(c.context, d, c.args.opt("value"))
                d.unavailable(c.context)?.let { AssistantRules.invalid(it) }
                d.refuses(c.context, new)?.let { AssistantRules.invalid(it) }
                d.permission(c.context, new)?.let { AssistantRules.needsPermission(it) }
                d.guard(c.context, runCatching { d.get(c.context) }.getOrNull(), new)
            },
            current = { c -> def(c.str("id"))?.let { valueJson(it.get(c.context)) } },
            apply = { c ->
                val d = def(c.str("id")) ?: AssistantRules.missing(SettingValues.MISSING)
                val new = convert(c.context, d, c.args.opt("value"))
                val before = valueJson(runCatching { d.get(c.context) }.getOrNull())
                d.set(c.context, new)
                if (d.restyles) AssistantSync.restyle()
                Applied(before, valueJson(d.get(c.context)))
            },
        ))
    }
}

object SettingValues {
    const val MISSING = "That setting isn't on the phone."

    fun convert(type: SettingType, name: String, raw: Any?, choices: List<String>, labels: List<String>, accepts: List<String>,
                min: Int?, max: Int?): Any {
        if (raw == null || raw == JSONObject.NULL) AssistantRules.invalid("$name needs a value.")
        val allowed = choices + accepts
        fun notAChoice(v: String): Nothing = AssistantRules.invalid("$v isn't a choice for $name.")
        return when (type) {
            SettingType.BOOL -> when (raw) {
                is Boolean -> raw
                else -> when (raw.toString().lowercase()) {
                    "true", "on", "yes", "1" -> true
                    "false", "off", "no", "0" -> false
                    else -> AssistantRules.invalid("$name is on or off.")
                }
            }
            SettingType.CHOICE -> raw.toString().let { v ->
                if (v in allowed) v
                else labels.indexOfFirst { it.equals(v, true) }.takeIf { it >= 0 }?.let { choices[it] }
                    ?: AssistantRules.invalid("$name takes one of: ${labels.joinToString()}.")
            }
            SettingType.INT -> {
                val n = (raw as? Number)?.toLong() ?: raw.toString().trim().toLongOrNull() ?: AssistantRules.invalid("$name takes a whole number.")
                if ((min != null && n < min) || (max != null && n > max)) AssistantRules.invalid("$name goes from $min to $max.")
                if (n in Int.MIN_VALUE..Int.MAX_VALUE) n.toInt() else n
            }
            SettingType.COLOR -> app.olauncher.helper.HomeColors.clean(raw.toString()) ?: AssistantRules.invalid("$name takes a colour name, #RRGGBB or auto.")
            SettingType.TIME -> {
                val m = (raw as? Number)?.toInt() ?: clock(raw.toString()) ?: AssistantRules.invalid("$name takes a time like 22:00.")
                if (m !in 0..1439) AssistantRules.invalid("$name takes a time like 22:00.")
                m
            }
            SettingType.LIST -> {
                val list = list(raw).map { v ->
                    if (choices.isEmpty() || v in allowed) v
                    else labels.indexOfFirst { it.equals(v, true) }.takeIf { it >= 0 }?.let { choices[it] } ?: notAChoice(v)
                }
                list.distinct()
            }
        }
    }

    fun clock(text: String): Int? {
        val m = Regex("""^\s*(\d{1,2})(?::(\d{2}))?\s*([ap]\.?m\.?)?\s*$""", RegexOption.IGNORE_CASE).find(text) ?: return null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].ifEmpty { "0" }.toInt()
        val ampm = m.groupValues[3].lowercase()
        if (ampm.startsWith("p") && h < 12) h += 12
        if (ampm.startsWith("a") && h == 12) h = 0
        if (h !in 0..23 || min !in 0..59) return null
        return h * 60 + min
    }

    fun list(raw: Any): List<String> = when (raw) {
        is JSONArray -> (0 until raw.length()).map { raw.optString(it) }
        is Collection<*> -> raw.map { it.toString() }
        else -> raw.toString().split(',').map { it.trim() }
    }.filter { it.isNotEmpty() }
}
