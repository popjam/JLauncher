package app.olauncher.ui

import app.olauncher.R
import app.olauncher.helper.AppGroups
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.Formats
import app.olauncher.helper.PhoneHabits
import app.olauncher.helper.ScreenSpans
import app.olauncher.helper.StatRanks
import app.olauncher.helper.appUsagePermissionGranted
import java.time.LocalDate

private const val HOUR = 3_600_000L

private class Screen(val key: String, val name: Int, val icon: String)

private val SCREENS = listOf(
    Screen(StatPageFragment.PHONE, R.string.device_phone, StatIcons.PHONE),
    Screen(DeviceTime.Device.MAC.key, R.string.device_mac, StatIcons.LAPTOP),
    Screen(DeviceTime.Device.TV.key, R.string.device_tv, StatIcons.TV),
)

private fun StatFigures.length(ms: Long) = Formats.duration(ms)

private fun StatFigures.screenMs(date: LocalDate, key: String): Long =
    dayOf(date)?.let { if (key == StatPageFragment.PHONE) it.usageMs ?: 0L else it.deviceMs[key] ?: 0L } ?: 0L

private fun StatFigures.deviceRows(days: List<LocalDate>): List<DataRow> {
    val split = SCREENS.map { screen -> screen to days.sumOf { screenMs(it, screen.key) } }.filter { it.second > 0 }
    val total = split.sumOf { it.second }
    return ListRows.ranked(split.map { (screen, ms) ->
        line(screen.key, text(screen.name), length(ms) + " · " + Formats.percent(ms * 100f / total), screen.icon, stat.themeColor)
    }, split.map { it.second.toFloat() })
}

internal fun screenRows(f: StatFigures): List<DataRow> {
    val context = f.context
    DeviceTime.refresh(context, force = false)
    val today = LocalDate.now()
    val used = f.dates.filter { date -> SCREENS.any { f.screenMs(date, it.key) > 0 } }
    val hours = used.associateWith { date -> SCREENS.sumOf { f.screenMs(date, it.key) } / HOUR.toFloat() }
    val length = { value: Float -> f.length((value * HOUR).toLong()) }
    val access = context.appUsagePermissionGranted()

    fun chart(title: Int, icon: String, value: String) = f.barsRow(title, icon, value, hours, length, total = true,
        dayRows = { f.deviceRows(listOf(it)) }, rows = { f.deviceRows(it) })

    val now = if (used.isEmpty()) f.missingRow(R.string.today, StatIcons.PHONE, f.text(if (access) R.string.lists_stats_no_days else R.string.lists_needs_access), ::usageAccess.takeUnless { access })
    else chart(R.string.today, StatIcons.PHONE, f.length(((hours[today] ?: 0f) * HOUR).toLong()))

    val recent = hours.filterKeys { it > today.minusDays(StatPageFragment.HABIT_DAYS.toLong()) }.values
    val fortnight = if (recent.isEmpty()) f.missingRow(R.string.screen_last_14, DayIcons.CALENDAR, f.text(R.string.lists_stats_no_days))
    else chart(R.string.screen_last_14, DayIcons.CALENDAR, f.context.getString(R.string.a_day, length(recent.average().toFloat())))

    return listOfNotNull(now, fortnight, appsRow(f), pickupsRow(f, access), folderRow(f), onRow(f))
}

private fun appsRow(f: StatFigures): DataRow {
    val context = f.context
    val title = R.string.apps
    val usage = AppGroups.usage(context, StatPageFragment.NOT_APPS)
    val dates = usage.values.flatMap { days -> days.filterValues { it.isNotEmpty() }.keys }.toSortedSet()
    if (dates.isEmpty()) return f.missingRow(title, StatIcons.PHONE, f.text(R.string.apps_none))
    val names = AppGroups.resolve(AppGroups.totals(usage), AppGroups.manual(context))
    val byDay = AppGroups.byDay(usage, names)
    val perDay = dates.associateWith { byDay[it].orEmpty() }
    val sums = perDay.mapValues { (_, apps) -> apps.mapValues { it.value.values.sum() } }
    val top = StatRanks.totals(listOf(LocalDate.now())) { sums[it].orEmpty() }.firstOrNull()?.first
    val today = LocalDate.now()
    val week = generateSequence(app.olauncher.helper.Week.start(today)) { it.plusDays(1) }.takeWhile { it <= today }.toList()
    AppOrder.keep(context, StatRanks.totals(week) { sums[it].orEmpty() }.filter { it.second >= 60_000L }.map { it.first })
    val values = sums.mapValues { it.value.values.sum() / HOUR.toFloat() }
    return f.barsRow(title, StatIcons.PHONE, top, values, { f.length((it * HOUR).toLong()) }, total = true, same = values,
        rows = { shown ->
            val found = StatRanks.totals(shown) { sums[it].orEmpty() }.filter { it.second >= 60_000L }
            ListRows.ranked(found.map { (app, ms) ->
                val most = SCREENS.maxBy { screen -> shown.sumOf { perDay[it]?.get(app)?.get(screen.key) ?: 0L } }
                DataRow(app, app, most.icon, f.stat.themeColor, f.length(ms), open = NavRoute(R.id.appPageFragment, AppPageFragment.args(app), app))
            }, found.map { it.second.toFloat() })
        }).with(valueThing = top?.let { RowLooks.app(it) })
}

private fun pickupsRow(f: StatFigures, access: Boolean): DataRow {
    val title = R.string.phone_pickups
    if (!access) return f.missingRow(title, StatIcons.PHONE, f.text(R.string.lists_needs_access), ::usageAccess)
    val days = PhoneHabits.days(f.context)
    if (days.isEmpty()) return f.missingRow(title, StatIcons.PHONE, f.text(R.string.lists_stats_no_days))
    val values = days.mapValues { it.value.pickups.toFloat() }
    return f.barsRow(title, StatIcons.PHONE, Formats.count(days[LocalDate.now()]?.pickups ?: 0), values, { Formats.count(Math.round(it)) })
}

private fun folderRow(f: StatFigures): DataRow? {
    val context = f.context
    if (DeviceTime.folder(context).isNotEmpty() || DeviceTime.Device.values().any { DeviceTime.days(context, it).isNotEmpty() }) return null
    return f.missingRow(R.string.mac_screen_time, StatIcons.LAPTOP, f.text(R.string.lists_short_drive), FolderPick::open)
}

private fun onRow(f: StatFigures): DataRow {
    val context = f.context
    val title = R.string.screen_when_on
    val phone = PhoneHabits.days(context)
    val others = DeviceTime.Device.values().associateWith { DeviceTime.days(context, it) }
    fun spans(date: LocalDate): List<IntRange> = phone[date]?.spans.orEmpty() + others.values.flatMap { it[date]?.spans.orEmpty() }
    val dates = (phone.keys + others.values.flatMap { it.keys }).filter { spans(it).isNotEmpty() }.sortedDescending()
    if (dates.isEmpty()) return f.missingRow(title, FolderIcons.CLOCK, f.text(R.string.lists_stats_no_days))
    fun range(date: LocalDate): String {
        val all = spans(date)
        return f.text(R.string.sleep_span, Formats.time(context, Formats.minutesOfDay(all.minOf { it.first })), Formats.time(context, Formats.minutesOfDay(all.maxOf { it.last + 1 })))
    }
    return f.pageRow(title, FolderIcons.CLOCK, LocalDate.now().takeIf { it in dates }?.let(::range), dates.take(StatPageFragment.HABIT_DAYS).map { it to spans(it) }) {
        listOf(RowPart.Rows(dates.take(StatPageFragment.HABIT_DAYS).map { date ->
            DataRow("on$date", f.shortDate(date), FolderIcons.CLOCK, f.stat.themeColor, range(date), open = NavRoute(R.id.dayFragment, DayFragment.args(date)))
        }))
    }
}
