package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.data.Constants
import app.olauncher.data.Prefs
import app.olauncher.helper.Arrangement
import app.olauncher.helper.HomeColors
import app.olauncher.helper.HomeLook
import app.olauncher.helper.HomeLook.Part
import app.olauncher.helper.HomeLook.Zone
import app.olauncher.helper.HomeLooks
import app.olauncher.helper.Lists
import app.olauncher.helper.Spending
import app.olauncher.helper.Weather
import app.olauncher.helper.appUsagePermissionGranted

internal class HomeSettingsPage(private val page: SettingsFragment) {

    companion object {
        const val PARTS = "parts"
        const val APP_LIST = "appList"
        const val AVATAR = "avatar"
        const val PART = "part:"

        fun partOf(item: String): Part? = item.takeIf { it.startsWith(PART) }?.let { Part.of(it.removePrefix(PART)) }

        fun valid(item: String) = item == PARTS || item == APP_LIST || item == AVATAR || partOf(item) != null

        fun siblings(context: Context, item: String): List<String> =
            if (AvatarSettings.isFace(item)) listOf(item)
            else if (partOf(item) != null) HomeLooks.look(context).order.filter { it != Part.FACE }.map { PART + it.id } else listOf(PARTS, APP_LIST)

        fun name(part: Part): Int = when (part) {
            Part.CLOCK -> R.string.home_part_clock
            Part.DATE -> R.string.home_part_date
            Part.BATTERY -> R.string.battery
            Part.FACE -> R.string.assistant_drawing
            Part.NAME -> R.string.home_part_name
            Part.SCREEN_TIME -> R.string.screen_time
            Part.WEATHER -> R.string.weather
            Part.LOCKDOWN -> R.string.lockdown
            Part.MONEY -> R.string.home_part_money
        }

        fun place(zone: Zone): Int = when (zone) {
            Zone.LEFT -> R.string.left
            Zone.MIDDLE -> R.string.home_place_middle
            Zone.RIGHT -> R.string.right
            Zone.LINE -> R.string.home_place_line
            Zone.BELOW -> R.string.home_place_below
        }

        fun shows(context: Context, part: Part): Boolean {
            val prefs = Prefs(context)
            return when (part) {
                Part.CLOCK -> Constants.DateTime.isTimeVisible(prefs.dateTimeVisibility)
                Part.DATE -> Constants.DateTime.isDateVisible(prefs.dateTimeVisibility)
                Part.BATTERY -> HomeLooks.look(context).battery != HomeLook.BATTERY_OFF && !prefs.showStatusBar
                Part.FACE -> prefs.assistantDrawing
                Part.NAME -> HomeLooks.showsName(context)
                Part.SCREEN_TIME -> context.appUsagePermissionGranted() && Arrangement.SCREEN_TIME !in Arrangement.hidden(context, Arrangement.HOME)
                Part.WEATHER -> Weather.isEnabled(context)
                Part.LOCKDOWN -> prefs.lockdownHomeWidget
                Part.MONEY -> Spending.showOnHome(context) && Spending.weekLimitCents(context) > 0
            }
        }

        val LAYOUTS = listOf(HomeLook.Layout.FACE_RIGHT to R.string.home_layout_right, HomeLook.Layout.FACE_MIDDLE to R.string.home_layout_middle,
            HomeLook.Layout.CLASSIC to R.string.home_layout_classic)
        val BATTERY = listOf(HomeLook.BATTERY_DATE to R.string.home_battery_date, HomeLook.BATTERY_OWN to R.string.home_battery_own, HomeLook.BATTERY_OFF to R.string.off)
        val SIZES = listOf(50, 60, 70, 80, 90, 100, 110, 125, 150, 175, 200)
    }

    private val context: Context get() = page.requireContext()
    private val prefs get() = Prefs(context)
    private fun getString(id: Int) = context.getString(id)

    fun title(item: String): String = getString(when (item) {
        PARTS -> R.string.home_parts
        APP_LIST -> R.string.home_app_list
        AVATAR -> R.string.assistant_drawing
        else -> name(partOf(item) ?: Part.CLOCK)
    })

    fun icon(item: String): String = when (partOf(item)) {
        null -> if (item == APP_LIST) SettingsIcons.APPS else if (item == AVATAR) StatIcons.MOOD else SettingsIcons.CARDS
        Part.CLOCK -> AppIcons.named("clock")!!.grid
        Part.DATE -> AppIcons.named("calendar")!!.grid
        Part.BATTERY -> StatIcons.BATTERY
        Part.FACE -> StatIcons.MOOD
        Part.NAME -> SettingsIcons.NOTES
        Part.SCREEN_TIME -> StatIcons.SCREEN
        Part.WEATHER -> StatIcons.SUN
        Part.LOCKDOWN -> StatIcons.LOCK
        Part.MONEY -> StatIcons.MONEY
    }

    private fun set(key: String, value: String) {
        HomeLooks.set(context, key, value)
        page.render()
    }

    private fun size(key: String, row: String, title: Int, about: Int, value: Int, enabled: Boolean, level: Int = 0) =
        page.lookSize(page.row(row, getString(title), about, "$value%", enabled = enabled, level = level) {
            val sizes = (SIZES + value).distinct().sorted()
            page.choose(getString(title), sizes.map { "$it%" }, sizes.indexOf(value)) { set(key, sizes[it].toString()) }
        }, value, HomeLook.SIZE_MIN, HomeLook.SIZE_MAX) { set(key, it.toString()) }

    private fun color(key: String, row: String, title: Int, about: Int, value: String, enabled: Boolean, level: Int = 0): SettingRow {
        val shown = if (value == HomeColors.AUTO) getString(R.string.home_auto) else HomeColors.nameOf(value).replaceFirstChar { it.uppercase() }
        return page.row(row, getString(title), about, shown, enabled = enabled, level = level) {
            HomeSheets.pickColor(context, getString(title), value) { set(key, it) }
        }.copy(valueColor = HomeColors.value(value)).let { made -> page.lookColour(made, value) { set(key, it) } }
    }

    fun rows(item: String): SettingsBaseFragment.Rows = when (item) {
        PARTS -> partsRows()
        APP_LIST -> appRows()
        AVATAR, PART + Part.FACE.id -> avatarRows()
        else -> partOf(item)?.let { partRows(it) } ?: SettingsBaseFragment.Rows()
    }

    val order = HoldList<String>(onReorder = { ids -> set(HomeLook.ORDER, ids.joinToString(",")) })

    private fun partsRows(): SettingsBaseFragment.Rows {
        val look = HomeLooks.look(context)
        val classic = HomeLooks.classic(context)
        val rows = look.order.map { part ->
            part to page.row("part.${part.id}", getString(name(part)), R.string.info_home_part,
                if (shows(context, part)) getString(place(look.part(part).zone)) else getString(R.string.off), Control.Opens, enabled = !classic) { open(if (part == Part.FACE) AVATAR else PART + part.id) }
                .copy(icon = icon(PART + part.id))
        }
        return SettingsBaseFragment.Rows(rows.map { it.second }) { views ->
            if (classic) return@Rows
            views.let { v -> v[rows.first().second.key]?.parent as? android.widget.LinearLayout }?.let { order.attach(it, page.scrollView()) }
            rows.forEach { (part, row) ->
                val view = views[row.key] ?: return@forEach
                order.item(view, part.id, label = row.title, selectable = false, about = row.about, actions = page.aboutAction(view, row.title, row.about), onTap = { row.onTap?.invoke() })
            }
        } + SettingsBaseFragment.Rows(
            page.switch("widgetDetails", getString(R.string.home_widget_details), R.string.info_home_widget_details, HomeLooks.details(context), enabled = !classic) {
                HomeLooks.setDetails(context, it)
                page.render()
            },
            page.row("lookReset", getString(R.string.home_reset_all), R.string.info_home_reset_all, enabled = !classic && HomeLook.changed(look).isNotEmpty()) {
                Sheet(context).setMascot(Mascot.WARNING).setTitle(R.string.home_reset_all).setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.reset) { _, _ ->
                        HomeLooks.save(context, HomeLook.reset(look, null))
                        page.render()
                    }.show()
            },
        )
    }

    private fun open(item: String) = Nav.open(page, Routes.itemSettings(page, SettingsFragment.HOME, item))

    private fun showRow(part: Part, enabled: Boolean): SettingRow {
        val on = shows(context, part)
        val title = getString(R.string.home_show)
        val key = "part.show.${part.id}"
        return when (part) {
            Part.BATTERY -> page.row("part.show.battery", title, R.string.info_home_battery,
                getString(BATTERY.first { it.first == HomeLooks.look(context).battery }.second), enabled = enabled) {
            }.let { row ->
                page.picked(row, BATTERY.map { getString(it.second) }, BATTERY.indexOfFirst { it.first == HomeLooks.look(context).battery }, getString(R.string.battery)) {
                    set(HomeLook.BATTERY, BATTERY[it].first)
                }
            }
            Part.NAME -> page.switch("part.show.name", title, R.string.info_home_show, on, enabled = enabled) {
                HomeLooks.setShowsName(context, it)
                page.render()
            }
            Part.CLOCK, Part.DATE -> page.switch(key, title, R.string.info_home_show, on, enabled = enabled) {
                val time = if (part == Part.CLOCK) it else Constants.DateTime.isTimeVisible(prefs.dateTimeVisibility)
                val date = if (part == Part.DATE) it else Constants.DateTime.isDateVisible(prefs.dateTimeVisibility)
                page.setClock(if (time && date) Constants.DateTime.ON else if (time) Constants.DateTime.TIME_ONLY else if (date) Constants.DateTime.DATE_ONLY else Constants.DateTime.OFF)
            }
            Part.FACE -> page.switch(key, title, R.string.info_home_show, on, enabled = enabled) {
                prefs.assistantDrawing = it
                page.render()
            }
            Part.SCREEN_TIME -> page.screenTimeRow(key, title, enabled)
            Part.WEATHER -> page.switch(key, title, R.string.info_home_show, on, enabled = enabled) { page.toggleWeather() }
            Part.LOCKDOWN -> page.switch(key, title, R.string.info_home_show, on, enabled = enabled) {
                prefs.lockdownHomeWidget = it
                page.render()
            }
            Part.MONEY -> page.switch(key, title, R.string.info_home_show, on, enabled = enabled && Spending.weekLimitCents(context) > 0) {
                Spending.setShowOnHome(context, it)
                page.render()
            }
        }
    }

    fun avatarRows(): SettingsBaseFragment.Rows = AvatarSettings.rows(page) { partRows(Part.FACE) }

    private fun partRows(part: Part): SettingsBaseFragment.Rows {
        val look = HomeLooks.look(context)
        val own = look.part(part)
        val on = !HomeLooks.classic(context)
        val loose = on && !(part == Part.BATTERY && look.battery == HomeLook.BATTERY_DATE)
        return SettingsBaseFragment.Rows(
            if (part == Part.FACE) null else showRow(part, on),
            opensRow(part, getString(R.string.same_opens)),
            page.row("part.place.${part.id}", getString(R.string.home_place), R.string.info_home_place, getString(place(own.zone)), enabled = loose).let { row ->
                page.picked(row, Zone.entries.map { getString(place(it)) }, own.zone.ordinal) {
                    set(HomeLook.key(part, HomeLook.PLACE), Zone.entries[it].id)
                }
            },
            size(HomeLook.key(part, HomeLook.SIZE), "part.size.${part.id}", R.string.size, R.string.info_home_size, own.size, loose),
            color(HomeLook.key(part, HomeLook.COLOR), "part.color.${part.id}", R.string.places_color, R.string.info_home_color, own.color, loose),
            page.row("partReset", getString(R.string.home_reset_part), R.string.info_home_reset_part, enabled = on && own != HomeLook.start(look.layout).part(part)) {
                HomeLooks.save(context, HomeLook.reset(look, part))
                page.render()
            },
        )
    }

    private fun opensRow(part: Part, title: String): SettingRow? =
        if (!Lists.on(context) || !WidgetOpens.has(part)) null
        else page.row("part.opens.${part.id}", title, R.string.settings_info_opens, WidgetOpens.value(context, part), Control.Opens) { WidgetOpens.pick(page, part) }

    fun classicOpens(): SettingsBaseFragment.Rows =
        if (!HomeLooks.classic(context)) SettingsBaseFragment.Rows()
        else SettingsBaseFragment.Rows(Part.entries.map { opensRow(it, context.getString(R.string.settings_part_opens, getString(name(it)))) })

    private fun appRows(): SettingsBaseFragment.Rows {
        val apps = HomeLooks.look(context).apps
        val on = !HomeLooks.classic(context)
        val access = Spending.isEnabled(context)
        return SettingsBaseFragment.Rows(
            page.switch("icons", getString(R.string.home_icons), R.string.info_home_icons, apps.icons, enabled = on) { set(HomeLook.ICONS, it.toString()) },
            size(HomeLook.ICON_SIZE, "iconSize", R.string.home_icon_size, R.string.info_home_icon_size, apps.iconSize, on && apps.icons, 1),
            page.segment("iconColors", getString(R.string.home_icon_colors), R.string.info_home_icon_colors,
                listOf(getString(R.string.home_colors_own), getString(R.string.home_colors_one)), if (apps.iconColors == HomeLook.ONE) 1 else 0, 1, on && apps.icons) {
                set(HomeLook.ICON_COLORS, if (it == 1) HomeLook.ONE else HomeLook.OWN)
            },
            color(HomeLook.ICON_COLOR, "iconColor", R.string.home_icon_color, R.string.info_home_icon_color, apps.iconColor,
                on && apps.icons && apps.iconColors == HomeLook.ONE, 1),
            size(HomeLook.TEXT_SIZE, "appTextSize", R.string.home_app_text_size, R.string.info_home_app_text_size, apps.textSize, on),
            color(HomeLook.TEXT_COLOR, "appTextColor", R.string.home_app_text_color, R.string.info_home_app_text_color, apps.textColor, on),
            page.segment("rowTap", getString(R.string.home_row_tap), R.string.info_home_row_tap, listOf(getString(R.string.home_tap_page), getString(R.string.home_tap_open)),
                if (apps.rowTap == HomeLook.TAP_OPEN) 1 else 0, enabled = on) { set(HomeLook.ROW_TAP, if (it == 1) HomeLook.TAP_OPEN else HomeLook.TAP_PAGE) },
            page.switch("counts", getString(R.string.home_counts), R.string.info_home_counts, HomeLooks.counts(context) && access, enabled = on,
                locked = !access && page.systemPagesLocked()) {
                if (it && !access) Spending.openSettings(context) else HomeLooks.setCounts(context, it)
                page.render()
            },
        )
    }
}
