package app.olauncher.ui

import android.content.Context
import app.olauncher.helper.usageStats.EventLogWrapper
import app.olauncher.R
import app.olauncher.assistant.AssistantCards
import app.olauncher.helper.Battery
import app.olauncher.helper.Formats
import app.olauncher.helper.Workload
import app.olauncher.helper.appUsagePermissionGranted
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

private const val HOUR = 3_600_000L
private const val ARRANGE = "page.battery"

internal object BatteryRows {

    const val SOURCE = "battery"

    fun source() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.battery) },
        icon = { _, _ -> StatIcons.BATTERY },
        iconColor = { _, _ -> Style.Palette.GREEN },
        parent = { f, _ -> Routes.list(f, ListPages.STATS) ?: Routes.home() },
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

    private fun hours(h: Float) = Formats.duration((h * HOUR).toLong())

    private fun row(context: Context, title: Int, icon: String, value: String, same: Any?, parts: () -> List<RowPart>): DataRow {
        val name = context.getString(title)
        return DataRow(name, name, icon, Style.Palette.GREEN, value, page = RowPage { RowContent(parts(), same) })
    }

    private fun missing(context: Context, title: Int, icon: String, what: String, onTap: ((androidx.fragment.app.Fragment) -> Unit)? = null): DataRow {
        val name = context.getString(title)
        return ListRows.missing(name, name, icon, Style.Palette.GREEN, what, onTap)
    }

    private fun line(key: String, name: String, value: String?, icon: String = StatIcons.BATTERY) = DataRow(key, name, icon, Style.Palette.GREEN, value)

    private fun now(context: Context, samples: List<Battery.Sample>): DataRow {
        val now = samples.lastOrNull() ?: return missing(context, R.string.battery_now, StatIcons.BATTERY, context.getString(R.string.battery_waiting))
        val dayAgo = System.currentTimeMillis() - Battery.DAY_MS
        val rows = mutableListOf(line("level", context.getString(R.string.lists_stats_level), "${now.level}%"))
        if (now.charging) {
            val speeds = Battery.charges(samples).filter { it.end > it.start && it.toLevel > it.fromLevel }
                .map { (it.toLevel - it.fromLevel) / ((it.end - it.start) / HOUR.toFloat()) }
            val speed = speeds.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            rows += line("charging", context.getString(R.string.battery_charging), null, StatIcons.BOLT)
            speed?.takeIf { it > 0 && now.level < 100 }?.let { rows += line("full", context.getString(R.string.battery_full_in, hours((100 - now.level) / it)), null, StatIcons.BOLT) }
        } else {
            val on = Battery.drainPerHour(samples, dayAgo, true)
            val off = Battery.drainPerHour(samples, dayAgo, false)
            val blended = listOfNotNull(on?.let { it * 0.25f }, off?.let { it * 0.75f }).takeIf { on != null && off != null }?.sum() ?: on ?: off
            Battery.charges(samples).lastOrNull()?.end?.let {
                rows += line("off", context.getString(R.string.battery_off_charger, hours((System.currentTimeMillis() - it) / HOUR.toFloat())), null, FolderIcons.CLOCK)
            }
            blended?.takeIf { it > 0 }?.let { rows += line("left", context.getString(R.string.battery_left, hours(now.level / it)), null, FolderIcons.CLOCK) }
        }
        return row(context, R.string.battery_now, StatIcons.BATTERY, "${now.level}%", rows.map { it.name to it.value }) { listOf(RowPart.Rows(rows)) }
    }

    private fun line(context: Context, samples: List<Battery.Sample>): DataRow {
        val end = System.currentTimeMillis()
        val start = end - 2 * Battery.DAY_MS
        val shown = samples.filter { it.time >= start }
        if (shown.size < 2) return missing(context, R.string.battery_two_days, FolderIcons.CHART, context.getString(R.string.battery_waiting))
        val zone = ZoneId.systemDefault()
        val midnights = generateSequence(LocalDate.now()) { it.minusDays(1) }.map { it.atStartOfDay(zone).toInstant().toEpochMilli() to it }
            .takeWhile { it.first >= start }.map { (at, date) -> at to Formats.date(date, LocalDate.now()) }.toList()
        val title = context.getString(R.string.battery_two_days)
        return row(context, R.string.battery_two_days, FolderIcons.CHART, "${shown.minOf { it.level }}–${shown.maxOf { it.level }}%", shown.size to shown.last().level) {
            listOf(RowPart.Line(listOf(RowPart.LineSpan(title, title, start, end, shown.map { RowPart.Point(it.time, it.level.toFloat()) }, midnights)),
                Style.Palette.GREEN, { "${it.roundToInt()}%" }, top = 100f))
        }
    }

    private fun rate(r: Float) = String.format(Locale.getDefault(), "%.1f%%", r)

    private fun drain(context: Context, samples: List<Battery.Sample>): DataRow {
        val week = System.currentTimeMillis() - 7 * Battery.DAY_MS
        val on = Battery.drainPerHour(samples, week, true)
        val off = Battery.drainPerHour(samples, week, false)
        if (on == null && off == null) return missing(context, R.string.battery_drain, StatIcons.BOLT, context.getString(R.string.battery_waiting))
        val rows = listOf(
            line("on", context.getString(R.string.lists_stats_screen_on), on?.let(::rate) ?: "–", StatIcons.SUN),
            line("off", context.getString(R.string.lists_stats_screen_off), off?.let(::rate) ?: "–", StatIcons.SLEEP),
            line("full", context.getString(R.string.lists_stats_full_lasts), on?.takeIf { it > 0 }?.let { hours(100 / it) } ?: "–"),
        )
        return row(context, R.string.battery_drain, StatIcons.BOLT, on?.let(::rate) ?: rate(off!!), rows.map { it.value }) { listOf(RowPart.Rows(rows)) }
    }

    private fun charging(context: Context, samples: List<Battery.Sample>): DataRow {
        val week = System.currentTimeMillis() - 7 * Battery.DAY_MS
        val charges = Battery.charges(samples).filter { it.start >= week }
        val perDay = Battery.chargesPerDay(samples, 7) ?: return missing(context, R.string.battery_charges, StatIcons.BOLT, context.getString(R.string.battery_waiting))
        val plugged = charges.takeIf { it.isNotEmpty() }?.map { it.fromLevel }?.average()?.roundToInt()?.let { "$it%" } ?: "–"
        val unplugged = charges.filter { it.end < samples.last().time || !samples.last().charging }.takeIf { it.isNotEmpty() }
            ?.map { it.toLevel }?.average()?.roundToInt()?.let { "$it%" } ?: "–"
        val a = String.format(Locale.getDefault(), "%.1f", perDay)
        val rows = listOf(
            line("perDay", context.getString(R.string.lists_stats_charges_day), a, StatIcons.BOLT),
            line("plugged", context.getString(R.string.lists_stats_plugged), plugged),
            line("unplugged", context.getString(R.string.lists_stats_unplugged), unplugged),
        )
        return row(context, R.string.battery_charges, StatIcons.BOLT, a, rows.map { it.value }) { listOf(RowPart.Rows(rows)) }
    }

    private fun uses(context: Context): DataRow {
        if (!context.appUsagePermissionGranted()) return missing(context, R.string.battery_uses, StatIcons.PHONE, context.getString(R.string.lists_needs_access), ::usageAccess)
        val app = context.applicationContext
        val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val usage = runCatching {
            val events = EventLogWrapper(app)
            events.aggregateForegroundStats(events.getForegroundStatsByTimestamps(start, System.currentTimeMillis()))
                .groupBy { it.applicationId }.mapValues { (_, list) -> list.sumOf { it.timeUsed } }.filterValues { it > 60_000L }
        }.getOrDefault(emptyMap())
        val total = usage.values.sum()
        if (total <= 0) return missing(context, R.string.battery_uses, StatIcons.PHONE, context.getString(R.string.battery_no_use))
        val pm = context.packageManager
        fun name(pkg: String) = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        val self = context.packageName
        val top = usage.entries.filter { it.key != self }.sortedByDescending { it.value }.take(6).map { Triple(it.key, name(it.key), it.value) } +
            Triple(self, context.getString(R.string.app_name), usage[self] ?: 0L)
        val rows = ListRows.ranked(top.map { (pkg, label, ms) ->
            DataRow(pkg, label, StatIcons.PHONE, Style.Palette.GREEN, "${Formats.duration(ms)} · ${ms * 100 / total}%")
        }, top.map { it.third.toFloat() })
        return row(context, R.string.battery_uses, StatIcons.PHONE, top.first().second, rows.map { it.value }) { listOf(RowPart.Rows(rows)) }
    }

    private fun own(context: Context, samples: List<Battery.Sample>): DataRow {
        val since = System.currentTimeMillis() - Battery.DAY_MS
        val all = Workload.since(context, since, false)
        if (all.isEmpty()) return missing(context, R.string.battery_own, StatIcons.GEAR, context.getString(R.string.battery_own_waiting))
        val off = Workload.since(context, since, true)
        val capacity = Workload.capacityMah(context)
        fun percent(mAh: Double) = mAh * 100 / capacity
        fun total(uses: Map<String, Workload.Use>) = percent(uses.values.sumOf { it.mAh })
        val rows = mutableListOf(
            line("screenOff", context.getString(R.string.battery_screen_off_short), context.getString(R.string.lists_stats_of_lost, share(total(off)), Battery.lost(samples, since, true)), StatIcons.SLEEP),
            line("allDay", context.getString(R.string.battery_all_day), context.getString(R.string.lists_stats_of_lost, share(total(all)), Battery.lost(samples, since, false)), StatIcons.SUN),
        )
        val parts = all.entries.map { (part, use) ->
            DataRow(part, partName(context, part), StatIcons.GEAR, Style.Palette.GREEN, context.getString(R.string.lists_stats_slash, share(percent(off[part]?.mAh ?: 0.0)), share(percent(use.mAh))),
                onTap = { page -> page.context?.let { Sheet(it).setTitle(partName(it, part)).setMessage(partDetails(it, use)).show() } })
        }
        rows += ListRows.ranked(parts, all.values.map { it.mAh.toFloat() })
        return row(context, R.string.battery_own, StatIcons.GEAR, share(total(all)), rows.map { it.value }) { listOf(RowPart.Rows(rows)) }
    }

    private fun share(percent: Double) = when {
        percent < 0.01 -> "<0.01%"
        percent < 1 -> String.format(Locale.getDefault(), "%.2f%%", percent)
        else -> String.format(Locale.getDefault(), "%.1f%%", percent)
    }

    private fun partName(context: Context, part: String) = context.getString(when (part) {
        Workload.PLACES -> R.string.battery_part_places
        Workload.WIFI -> R.string.battery_part_wifi
        Workload.STEPS -> R.string.battery_part_steps
        Workload.BATTERY -> R.string.battery_part_battery
        Workload.NOTIFICATIONS -> R.string.battery_part_notifications
        Workload.MUSIC -> R.string.battery_part_music
        Workload.WEATHER -> R.string.battery_part_weather
        Workload.PEOPLE -> R.string.battery_part_people
        else -> R.string.battery_part_other
    })

    private fun partDetails(context: Context, use: Workload.Use): String {
        val r = context.resources
        val ms = use.cpuUs / 1000
        val time = when {
            ms < 1000 -> "${ms}ms"
            ms < 60_000 -> String.format(Locale.getDefault(), "%.1fs", ms / 1000f)
            else -> "${ms / 60_000}m ${ms % 60_000 / 1000}s"
        }
        return listOfNotNull(
            use.runs.takeIf { it > 0 }?.let { r.getQuantityString(R.plurals.battery_runs, it.toInt(), it.toInt()) },
            use.cpuUs.takeIf { it >= 1000 }?.let { context.getString(R.string.battery_working, time) },
            use.locations.takeIf { it > 0 }?.let { r.getQuantityString(R.plurals.battery_locations, it.toInt(), it.toInt()) },
            use.scans.takeIf { it > 0 }?.let { r.getQuantityString(R.plurals.battery_scans, it.toInt(), it.toInt()) },
            use.downloads.takeIf { it > 0 }?.let { r.getQuantityString(R.plurals.battery_downloads, it.toInt(), it.toInt()) },
        ).joinToString(" · ")
    }
}
