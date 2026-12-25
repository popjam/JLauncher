package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.assistant.AssistantCards
import app.olauncher.helper.Battery
import app.olauncher.helper.Formats
import app.olauncher.helper.Workload
import app.olauncher.helper.appUsagePermissionGranted
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

private const val ARRANGE = "page.battery"

internal object BatteryRows {

    const val SOURCE = "battery"

    fun source() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.battery) },
        icon = { _, _ -> StatIcons.BATTERY },
        iconColor = { _, _ -> Style.Palette.GREEN },
        parent = { f, _ -> Routes.list(f, ListPages.STATS) ?: Routes.home() },
        settings = { f, _ -> Routes.settings(f, SettingsFragment.STATS) },
        arrangeName = { ARRANGE },
        searchable = { false },
        host = { context, _ -> NavRoute(R.id.batteryFragment, android.os.Bundle(), context.getString(R.string.battery)) },
        shown = { page, _ ->
            page.context?.let { context -> Battery.recordLater(context) { (page as? DataListPageFragment)?.takeIf { it.view != null }?.reload() } }
        },
        load = { context, _ -> load(context) },
    )

    private fun load(context: Context): List<DataRow> {
        val samples = Battery.samples(context)
        val rows = listOfNotNull(now(context, samples), line(context, samples), drain(context, samples), charging(context, samples), uses(context), own(context, samples))
        AssistantCards.seen(context, ARRANGE, rows.map { it.key })
        return rows
    }

    private fun row(context: Context, title: Int, icon: String, value: String, same: Any?, parts: () -> List<RowPart>): DataRow {
        return DataRow(context.getString(title), RowTitles.name(context, title), icon, Style.Palette.GREEN, value, page = RowPage { RowContent(parts(), same) })
    }

    private fun missing(context: Context, title: Int, icon: String, what: String, onTap: ((androidx.fragment.app.Fragment) -> Unit)? = null): DataRow {
        return ListRows.missing(context.getString(title), RowTitles.name(context, title), icon, Style.Palette.GREEN, what, onTap)
    }

    private fun line(key: String, name: String, value: String?, icon: String = StatIcons.BATTERY) = DataRow(key, name, icon, Style.Palette.GREEN, value)

    private fun now(context: Context, samples: List<Battery.Sample>): DataRow {
        val now = BatteryFigures.now(context, samples) ?: return missing(context, R.string.battery_now, StatIcons.BATTERY, context.getString(R.string.lists_stats_no_days))
        val rows = listOfNotNull(
            line("level", context.getString(R.string.lists_stats_level), "${now.level}%"),
            if (now.charging) line("charging", context.getString(R.string.battery_charging), null, StatIcons.BOLT) else null,
            now.fullIn?.let { line("full", context.getString(R.string.lists_stats_full_in, it), null, StatIcons.BOLT) },
            now.offCharger?.let { line("off", it, null, FolderIcons.CLOCK) },
            now.left?.let { line("left", context.getString(R.string.lists_stats_left, it), null, FolderIcons.CLOCK) },
        )
        return row(context, R.string.battery_now, StatIcons.BATTERY, "${now.level}%", rows.map { it.name to it.value }) { listOf(RowPart.Rows(rows)) }
    }

    private fun line(context: Context, samples: List<Battery.Sample>): DataRow {
        val end = System.currentTimeMillis()
        val start = end - 2 * Battery.DAY_MS
        val shown = samples.filter { it.time >= start }
        if (shown.size < 2) return missing(context, R.string.battery_two_days, FolderIcons.CHART, context.getString(R.string.lists_stats_no_days))
        val zone = ZoneId.systemDefault()
        val midnights = generateSequence(LocalDate.now()) { it.minusDays(1) }.map { it.atStartOfDay(zone).toInstant().toEpochMilli() to it }
            .takeWhile { it.first >= start }.map { (at, date) -> at to Formats.date(date, LocalDate.now()) }.toList()
        val title = context.getString(R.string.battery_two_days)
        return row(context, R.string.battery_two_days, FolderIcons.CHART, "${shown.minOf { it.level }}–${shown.maxOf { it.level }}%", shown.size to shown.last().level) {
            val green = Style.Palette.GREEN
            val chargingMs = shown.zipWithNext().filter { it.first.charging }.sumOf { (a, b) -> b.time - a.time }
            listOf(RowPart.Line(listOf(RowPart.LineSpan(title, title, start, end,
                shown.map { RowPart.Point(it.time, it.level.toFloat(), green.takeIf { _ -> it.charging }) }, midnights,
                rows = listOf(DataRow("charging", context.getString(R.string.battery_charging), StatIcons.BOLT, green, Formats.duration(chargingMs))))),
                null, { "${it.roundToInt()}%" }, top = 100f))
        }
    }

    private fun drain(context: Context, samples: List<Battery.Sample>): DataRow {
        val drain = BatteryFigures.drain(samples) ?: return missing(context, R.string.battery_drain, StatIcons.BOLT, context.getString(R.string.lists_stats_no_days))
        val rows = listOf(
            line("on", context.getString(R.string.lists_stats_screen_on), drain.on ?: BatteryFigures.NONE, StatIcons.SUN),
            line("off", context.getString(R.string.lists_stats_screen_off), drain.off ?: BatteryFigures.NONE, StatIcons.SLEEP),
            line("full", context.getString(R.string.lists_stats_full_lasts), drain.fullLasts ?: BatteryFigures.NONE),
        )
        return row(context, R.string.battery_drain, StatIcons.BOLT, drain.on ?: drain.off.orEmpty(), rows.map { it.value }) { listOf(RowPart.Rows(rows)) }
    }

    private fun charging(context: Context, samples: List<Battery.Sample>): DataRow {
        val charging = BatteryFigures.charging(samples) ?: return missing(context, R.string.battery_charges, StatIcons.BOLT, context.getString(R.string.lists_stats_no_days))
        val rows = listOf(
            line("perDay", context.getString(R.string.lists_stats_charges_day), charging.perDay, StatIcons.BOLT),
            line("plugged", context.getString(R.string.lists_stats_plugged), charging.pluggedAt ?: BatteryFigures.NONE),
            line("unplugged", context.getString(R.string.lists_stats_unplugged), charging.unpluggedAt ?: BatteryFigures.NONE),
        )
        return row(context, R.string.battery_charges, StatIcons.BOLT, charging.perDay, rows.map { it.value }) { listOf(RowPart.Rows(rows)) }
    }

    private fun uses(context: Context): DataRow {
        if (!context.appUsagePermissionGranted()) return missing(context, R.string.battery_uses, StatIcons.PHONE, context.getString(R.string.lists_needs_access), ::usageAccess)
        val usage = BatteryFigures.todaysUse(context)
        val total = usage.values.sum()
        if (total <= 0) return missing(context, R.string.battery_uses, StatIcons.PHONE, context.getString(R.string.lists_stats_no_days))
        val top = BatteryFigures.topApps(context, usage)
        val rows = ListRows.ranked(top.map {
            DataRow(it.pkg, it.name, StatIcons.PHONE, Style.Palette.GREEN, "${Formats.duration(it.ms)} · ${it.ms * 100 / total}%", thing = RowLooks.app(it.name))
        }, top.map { it.ms.toFloat() })
        return row(context, R.string.battery_uses, StatIcons.PHONE, top.first().name, rows.map { it.name to it.value }) { listOf(RowPart.Rows(rows)) }
            .with(valueThing = RowLooks.app(top.first().name))
    }

    private fun own(context: Context, samples: List<Battery.Sample>): DataRow {
        val since = System.currentTimeMillis() - Battery.DAY_MS
        val all = Workload.since(context, since, false)
        if (all.isEmpty()) return missing(context, R.string.battery_own, StatIcons.GEAR, context.getString(R.string.lists_short_not_enough))
        val off = Workload.since(context, since, true)
        val capacity = Workload.capacityMah(context)
        fun percent(mAh: Double) = mAh * 100 / capacity
        fun total(uses: Map<String, Workload.Use>) = percent(uses.values.sumOf { it.mAh })
        val rows = mutableListOf(
            line("screenOff", context.getString(R.string.battery_screen_off_short), context.getString(R.string.lists_stats_of_lost, BatteryFigures.share(total(off)), Battery.lost(samples, since, true)), StatIcons.SLEEP),
            line("allDay", context.getString(R.string.battery_all_day), context.getString(R.string.lists_stats_of_lost, BatteryFigures.share(total(all)), Battery.lost(samples, since, false)), StatIcons.SUN),
        )
        val parts = all.entries.map { (part, use) ->
            DataRow(part, BatteryFigures.partName(context, part), StatIcons.GEAR, Style.Palette.GREEN, context.getString(R.string.lists_stats_slash, BatteryFigures.share(percent(off[part]?.mAh ?: 0.0)), BatteryFigures.share(percent(use.mAh))),
                onTap = { page -> page.context?.let { Sheet(it).setTitle(BatteryFigures.partName(it, part)).setMessage(BatteryFigures.partDetails(it, use)).show() } })
        }
        rows += ListRows.ranked(parts, all.values.map { it.mAh.toFloat() })
        return row(context, R.string.battery_own, StatIcons.GEAR, BatteryFigures.share(total(all)), rows.map { it.value }) { listOf(RowPart.Rows(rows)) }
    }
}
