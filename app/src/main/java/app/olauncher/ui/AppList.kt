package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import app.olauncher.R
import app.olauncher.assistant.AssistantCards
import app.olauncher.data.MoodStore
import app.olauncher.helper.AppGroups
import app.olauncher.helper.AppHabits
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.Formats
import app.olauncher.helper.Lists
import app.olauncher.helper.PhoneHabits
import app.olauncher.helper.ScreenHeat
import app.olauncher.helper.Week
import java.time.LocalDate

internal object AppList {

    const val SOURCE = "app"
    private const val ARRANGE = "page.app"
    private const val RECENT = 30L

    fun source() = DataLists.Source(
        title = { _, app -> app },
        icon = { _, _ -> StatIcons.SCREEN },
        parent = { _, _ -> Routes.stat(MoodStore.USAGE) },
        settings = { f, app -> Routes.itemSettings(f, SettingsFragment.APPS, app) },
        arrangeName = { ARRANGE },
        searchable = { false },
        host = { _, app -> NavRoute(R.id.appPageFragment, AppPageFragment.args(app), app) },
        load = { context, app -> rows(context, app) },
    )

    private fun rows(context: Context, app: String): List<DataRow> {
        val usage = AppGroups.usage(context, StatPageFragment.NOT_APPS)
        val members = AppGroups.members(AppGroups.totals(usage), AppGroups.manual(context), app)
        val mine = usage.mapValues { (_, days) -> days.mapValues { (_, apps) -> members.sumOf { apps[it] ?: 0L } }.filterValues { it > 0 } }
        val sources = deviceSources(context, MoodStore(context).load().usageColor)
        val used = sources.filter { mine[it.key].orEmpty().isNotEmpty() }
        val color = sources.first().color
        val today = LocalDate.now()
        val rows = mutableListOf<DataRow>()
        fun ms(key: String, date: LocalDate) = mine[key]?.get(date) ?: 0L
        fun total(date: LocalDate) = used.sumOf { ms(it.key, date) }
        val dates = mine.values.flatMap { it.keys }.toSet()
        if (dates.isNotEmpty()) {
            val recent = (0 until RECENT).map { today.minusDays(it) }.filter { it >= dates.min() }
            fun deviceRows(days: List<LocalDate>): List<DataRow> {
                val times = used.map { s -> s to days.sumOf { ms(s.key, it) } }.filter { it.second > 0 }.sortedByDescending { it.second }
                return ListRows.ranked(times.map { (s, time) -> DataRow(s.key, s.name, s.icon, s.color, Formats.duration(time)) }, times.map { it.second.toFloat() })
            }
            val time = context.getString(R.string.time)
            val week = Week.start(today)
            rows += DataRow(time, time, StatIcons.SCREEN, color, Formats.duration(dates.filter { it >= week }.sumOf { total(it) }), page = RowPage {
                RowContent(RowPart.Bars(
                    values = dates.associateWith { total(it) / 60_000f },
                    color = color,
                    name = time,
                    icon = StatIcons.SCREEN,
                    text = { Formats.duration(Math.round(it * 60_000.0)) },
                    total = true,
                    dayRows = { deviceRows(listOf(it)) },
                    rows = { deviceRows(it) },
                ))
            })
            val devices = context.getString(R.string.app_devices)
            val top = used.maxByOrNull { s -> recent.sumOf { ms(s.key, it) } }
            rows += DataRow(devices, devices, StatIcons.LAPTOP, color, top?.name ?: "–", page = RowPage {
                RowContent(RowPart.Rows(deviceRows(recent), context.getString(R.string.lists_stats_no_days)))
            })
            usualHours(context, members, used, recent.filter { total(it) > 0 }, ::ms)?.let { rows += it }
        }
        opensRow(context, members, color)?.let { rows += it }
        AssistantCards.seen(context, ARRANGE, rows.map { it.key })
        return rows
    }

    private fun usualHours(context: Context, members: List<String>, used: List<StatPageFragment.Source>, days: List<LocalDate>, ms: (String, LocalDate) -> Long): DataRow? {
        if (days.isEmpty()) return null
        val habits = AppHabits.days(context)
        val phoneSpans = PhoneHabits.days(context)
        val deviceDays = DeviceTime.Device.values().associate { it.key to DeviceTime.days(context, it) }
        val sum = DoubleArray(24)
        used.forEach { source ->
            days.forEach { date -> appHours(source.key, date, ms(source.key, date), members, habits, phoneSpans, deviceDays).forEachIndexed { h, m -> sum[h] += m } }
        }
        val hours = sum.map { (it / days.size * 60_000).toLong() }
        val best = hours.indices.maxByOrNull { hours[it] }?.takeIf { hours[it] > 0 } ?: return null
        val name = context.getString(R.string.app_usual_hours)
        val color = used.first().color
        return DataRow(name, name, StatIcons.SUNRISE, color, Formats.hour(context, best), page = RowPage {
            RowContent(RowPart.Groups(
                hours.mapIndexed { h, time -> RowPart.Group(if (h % 6 == 0) h.toString() else "", time / 60_000f, Formats.duration(time)) },
                color,
                rows = hours.indices.filter { hours[it] > 0 }.sortedByDescending { hours[it] }.take(5)
                    .map { DataRow("hour$it", Formats.hour(context, it), StatIcons.SUNRISE, color, Formats.duration(hours[it])) },
            ))
        })
    }

    private fun opensRow(context: Context, members: List<String>, color: Int): DataRow? {
        val habits = AppHabits.days(context)
        val opens = habits.mapValues { (_, apps) -> members.sumOf { apps[it]?.opens ?: 0 } }.filterValues { it > 0 }
        if (opens.isEmpty()) return null
        val name = context.getString(R.string.app_opens)
        return DataRow(name, name, StatIcons.PHONE, color, Formats.count(opens[LocalDate.now()] ?: 0), page = RowPage {
            RowContent(RowPart.Bars(values = opens.mapValues { it.value.toFloat() }, color = color, name = name, icon = StatIcons.PHONE,
                text = { Formats.count(Math.round(it)) }, total = true))
        })
    }
}

internal fun appHours(
    key: String,
    date: LocalDate,
    ms: Long,
    members: List<String>,
    habits: Map<LocalDate, Map<String, AppHabits.Day>>,
    phoneSpans: Map<LocalDate, PhoneHabits.Day>,
    deviceDays: Map<String, Map<LocalDate, DeviceTime.Day>>,
): DoubleArray {
    if (ms <= 0) return DoubleArray(24)
    if (key == StatPageFragment.PHONE) {
        val day = habits[date]
        val known = members.mapNotNull { day?.get(it) }
        if (known.any { it.hours.sum() > 0 }) return DoubleArray(24) { h -> known.sumOf { it.hours[h] }.toDouble() }
        return ScreenHeat.spread(phoneSpans[date]?.spans.orEmpty(), ms / 60_000.0)
    }
    return ScreenHeat.spread(deviceDays[key]?.get(date)?.spans.orEmpty(), ms / 60_000.0)
}

class AppPagerFragment : DetailPagerFragment() {
    override val listId = AppList.SOURCE
    override val listSource = AppList.SOURCE
    override fun newPage() = AppPageFragment()
    override fun args(key: String): Bundle = AppPageFragment.args(key)
    override fun keyOf(args: Bundle) = args.getString(AppPageFragment.APP).orEmpty()
    override fun listKeys(context: Context): List<String> = if (Lists.pages(context)) AppOrder.kept(context) else emptyList()
}

internal object AppOrder {
    private const val FILE = "app_order"
    private const val APPS = "apps"

    @Volatile private var apps: List<String>? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun kept(context: Context): List<String> =
        apps ?: prefs(context).getString(APPS, null).orEmpty().split('\n').filter { it.isNotEmpty() }.also { apps = it }

    fun keep(context: Context, order: List<String>) {
        if (order.isEmpty() || order == kept(context)) return
        apps = order
        prefs(context).edit().putString(APPS, order.joinToString("\n")).apply()
    }
}
