package app.olauncher.ui

import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.helper.BlockItems
import app.olauncher.helper.Breaks
import app.olauncher.helper.Formats
import app.olauncher.helper.Lockdown
import app.olauncher.helper.LockdownLog
import app.olauncher.helper.LockdownStats
import app.olauncher.helper.LockdownSync
import app.olauncher.helper.MacHeartbeat
import app.olauncher.helper.MacWatch
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

private const val HOUR = 3_600_000L
private const val LONGEST = 20

private fun StatFigures.length(ms: Long) = Formats.duration(ms)

private fun openSettings(page: Fragment) {
    Nav.open(page, Routes.settings(page, SettingsFragment.LOCKDOWN))
}

internal object MacStops {

    const val SOURCE = "lockdown.stopped"

    fun source() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.lists_short_mac_stopped) },
        icon = { _, _ -> StatIcons.WARNING },
        iconColor = { _, _ -> Style.WARNING },
        settings = { f, _ -> Routes.settings(f, SettingsFragment.LOCKDOWN) },
        searchable = { false },
        load = { context, key ->
            MacWatch.log(context).firstOrNull { it.start.toString() == key }?.let { o ->
                fun row(id: String, name: Int, value: String) = DataRow(id, context.getString(name), FolderIcons.CLOCK, Style.WARNING, value)
                listOf(
                    row("from", R.string.lists_short_from, LockdownGate.time(context, o.start)),
                    row("until", R.string.lists_short_until, if (o.open) context.getString(R.string.lists_short_still_stopped) else LockdownGate.time(context, o.end)),
                )
            }.orEmpty()
        },
    )
}

internal fun lockdownRows(f: StatFigures): List<DataRow> {
    val context = f.context
    val prefs = Prefs(context)
    val days = LockdownLog.days(prefs)
    val log = Breaks.trim(Lockdown.breakLog(prefs), System.currentTimeMillis(), Breaks.LOG_KEEP_MS)
    val total = LockdownStats.totalDays(days, MacHeartbeat.spans(context), LocalDate.now())
    return listOfNotNull(
        timeRow(f, days, log, total),
        nowRow(f, prefs),
        longestRow(f, days),
        breaksRow(f, days, log),
        devicesRow(f, days),
        totalRow(f, days, total),
        blockedRow(f, prefs),
    )
}

private fun timeRow(f: StatFigures, days: Map<LocalDate, LockdownLog.Day>, log: List<Breaks.Entry>, total: Set<LocalDate>): DataRow {
    val context = f.context
    val title = R.string.lockdown_time_locked
    val today = LocalDate.now()
    val hours = LockdownStats.hoursByDay(days, today)
    if (hours.isEmpty()) return f.missingRow(title, StatIcons.LOCK, f.text(R.string.lists_stats_no_days), ::openSettings)
    val zone = ZoneId.systemDefault()
    val alive = MacHeartbeat.spans(context)
    val stopped = MacWatch.log(context)
    val is24 = Formats.is24(context)
    val breaksOn = log.groupBy { Lockdown.localTime(it.start, zone).toLocalDate() }
    val todayMs = days[today]?.phoneMs ?: 0L
    return f.barsRow(title, StatIcons.LOCK, f.length(todayMs), hours, { f.length((it * HOUR).toLong()) },
        barColor = { f.stat.faceColor(context, LockdownStats.faceFor((it * HOUR).toLong())) },
        same = days to log.size,
        dayRows = { date ->
            val day = days[date]
            val start = Lockdown.epoch(date.atStartOfDay(), zone)
            val end = minOf(Lockdown.epoch(date.plusDays(1).atStartOfDay(), zone), System.currentTimeMillis())
            val spans = day?.spans.orEmpty().mapIndexed { i, span ->
                val words = if (span.first <= 0 && span.last >= 24 * 60 - 1) f.text(R.string.lockdown_all_day)
                else Formats.timeRange(Formats.minutesOfDay(span.first), Formats.minutesOfDay(span.last + 1), is24)
                f.line("span$i", f.text(R.string.lockdown_locked_label), words, StatIcons.LOCK)
            }
            val breaks = breaksOn[date].orEmpty().size
            val gaps = day?.takeIf { it.devices and Lockdown.Device.MAC.bit != 0 }?.let { MacHeartbeat.gaps(alive, start, end).sumOf { (s, e) -> e - s } } ?: 0L
            spans + listOfNotNull(
                f.line("breaks", f.text(R.string.lockdown_breaks_label), Formats.count(breaks), StatIcons.PAUSE).takeIf { breaks > 0 },
                f.line("gaps", f.text(R.string.lockdown_mac_gaps), f.length(gaps), StatIcons.LAPTOP).takeIf { gaps > 0 },
                f.line("total", f.text(R.string.lockdown_total), "", StatIcons.CHECK).takeIf { date in total },
            ) + stopped.filter { it.start < end && (it.open || it.end > start) }.mapIndexed { i, o ->
                f.line("stopped$i", f.text(R.string.lists_short_mac_stopped), null, StatIcons.WARNING, Style.WARNING, open = DataLists.route(context, MacStops.SOURCE, o.start.toString()))
            }
        })
}

private fun nowRow(f: StatFigures, prefs: Prefs): DataRow {
    val context = f.context
    val on = Lockdown.isOn(context, prefs)
    val open = Lockdown.onBreak(prefs) || !on
    val icon = if (open) StatIcons.UNLOCK else StatIcons.LOCK
    val left = Lockdown.activeUntil(context, prefs)?.takeIf { on }?.let { it - System.currentTimeMillis() }
    val value = left?.let { f.text(R.string.lockdown_left, f.length(it)) } ?: f.text(if (on) R.string.on else R.string.off)
    val status = LockdownGate.status(context)
    return f.pageRow(R.string.lockdown_now, icon, value, listOf(status, value, prefs.lockdownItems)) {
        val items = BlockItems.effective(prefs.lockdownItems, LockdownSync.macInstalled(context), LockdownSync.tvInstalled(context))
        fun counts(apps: Int, sites: Int) = listOfNotNull(
            context.resources.getQuantityString(R.plurals.lockdown_apps_count, apps, apps).takeIf { apps > 0 },
            context.resources.getQuantityString(R.plurals.lockdown_sites_count, sites, sites).takeIf { sites > 0 },
        ).joinToString(" · ").ifEmpty { f.text(R.string.lockdown_none) }
        fun blocks(device: Lockdown.Device, words: String) = DataRow("blocks${device.bit}", LockdownGate.deviceName(context, device.bit), StatIcons.LOCK, f.stat.themeColor, words,
            open = NavRoute(R.id.lockdownPageFragment, bundleOf(LockdownPageFragment.PAGE to LockdownPageFragment.BLOCKS), f.text(R.string.lockdown_blocks)))
        val state = DataRow("state", status, icon, f.stat.themeColor, LockdownGate.whyText(context)?.takeIf { on }, onTap = ::openSettings)
        val devices = if (!Lockdown.several(context)) emptyList() else Lockdown.deviceList(context).map {
            f.line("device${it.bit}", LockdownGate.deviceName(context, it.bit), LockdownGate.deviceStatus(context, it), StatIcons.PHONE)
        }
        val blocked = listOfNotNull(
            blocks(Lockdown.Device.PHONE, BlockItems.phoneApps(items).let { counts(it.size, BlockItems.phoneSites(items).size) }),
            if (Lockdown.macPaired(context)) blocks(Lockdown.Device.MAC, counts(BlockItems.macCount(items) - BlockItems.macSites(items).size, BlockItems.macSites(items).size)) else null,
            if (Lockdown.tvPaired(context)) blocks(Lockdown.Device.TV, counts(BlockItems.tvApps(items).size, 0)) else null,
        )
        val settings = DataRow("settings", f.text(R.string.lockdown_settings), StatIcons.GEAR, f.stat.themeColor, onTap = ::openSettings)
        listOf(RowPart.Rows(listOf(state) + devices + blocked + settings))
    }
}

private fun longestRow(f: StatFigures, days: Map<LocalDate, LockdownLog.Day>): DataRow {
    val title = R.string.lockdown_longest
    val list = LockdownStats.longest(days, null, null, LONGEST)
    if (list.isEmpty()) return f.missingRow(title, StatIcons.SUNRISE, f.text(R.string.lists_stats_no_days))
    val is24 = Formats.is24(f.context)
    return f.pageRow(title, StatIcons.SUNRISE, f.length(list.first().minutes * 60_000L), list) {
        val rows = list.mapIndexed { i, stretch ->
            val start = stretch.start.toLocalDate()
            val end = stretch.end.toLocalDate()
            val later = end > start.plusDays(1) || end > start && stretch.end.toLocalTime() == java.time.LocalTime.MIDNIGHT
            val name = f.text(R.string.lockdown_longest_row, f.shortDate(start), Formats.time(stretch.start.toLocalTime(), is24),
                (if (later) f.shortDate(end) + " " else "") + Formats.time(stretch.end.toLocalTime(), is24))
            DataRow("stretch$i", name, StatIcons.LOCK, f.stat.themeColor, f.length(stretch.minutes * 60_000L), open = NavRoute(R.id.dayFragment, DayFragment.args(start)), wrap = true)
        }
        listOf(RowPart.Rows(ListRows.ranked(rows, list.map { it.minutes.toFloat() })))
    }
}

private fun breaksRow(f: StatFigures, days: Map<LocalDate, LockdownLog.Day>, log: List<Breaks.Entry>): DataRow {
    val title = R.string.lockdown_breaks_label
    if (log.isEmpty()) return f.missingRow(title, StatIcons.PAUSE, f.text(R.string.lockdown_breaks_none))
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now()
    val is24 = Formats.is24(f.context)
    val perDay = log.groupBy { Lockdown.localTime(it.start, zone).toLocalDate() }.mapValues { it.value.size.toFloat() }
    val first = listOfNotNull(days.keys.minOrNull(), perDay.keys.minOrNull()).min()
    val values = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= today }.associateWith { perDay[it] ?: 0f }
    return f.barsRow(title, StatIcons.PAUSE, Formats.count((perDay[today] ?: 0f).toInt()), values, { Formats.count(Math.round(it)) }, total = true,
        same = log.size to days.size,
        rows = { shown ->
            val from = shown.minOrNull()
            val until = shown.maxOrNull()?.plusDays(1)
            if (from == null || until == null) emptyList() else {
                val start = from.atStartOfDay(zone).toInstant().toEpochMilli()
                val end = until.atStartOfDay(zone).toInstant().toEpochMilli()
                val count = ChronoUnit.DAYS.between(maxOf(from, first), minOf(until, today.plusDays(1))).toInt().coerceAtLeast(1)
                val locked = days.filterKeys { it >= from && it < until }.values.sumOf { it.phoneMs }
                val summary = LockdownStats.breakSummary(log, start, end, count, locked, zone)
                if (summary.count == 0) emptyList() else listOfNotNull(
                    f.line("perDay", f.text(R.string.lockdown_breaks_per_day), Formats.decimal(summary.perDay), FolderIcons.CHART),
                    f.line("average", f.text(R.string.lockdown_breaks_average), f.length(summary.averageMs), StatIcons.PAUSE),
                    f.line("total", f.text(R.string.lockdown_breaks_total), f.length(summary.totalMs), StatIcons.PAUSE),
                    summary.lockedPerBreakMs?.takeIf { it > 0 }?.let { f.line("every", f.text(R.string.lockdown_breaks_every, f.length(it)), null, StatIcons.LOCK) },
                    summary.commonHours.take(2).takeIf { it.isNotEmpty() }?.joinToString(", ") { Formats.hour(it, is24) }
                        ?.let { f.line("mostly", f.text(R.string.lockdown_breaks_mostly, it), null, FolderIcons.CLOCK) },
                )
            }
        })
}

private fun devicesRow(f: StatFigures, days: Map<LocalDate, LockdownLog.Day>): DataRow {
    val context = f.context
    val title = R.string.lockdown_by_device
    if (days.isEmpty()) return f.missingRow(title, StatIcons.LAPTOP, f.text(R.string.lists_stats_no_days))
    val values = days.mapValues { it.value.phoneMs / HOUR.toFloat() }
    return f.barsRow(title, StatIcons.LAPTOP, f.length(days[LocalDate.now()]?.phoneMs ?: 0L), values, { f.length((it * HOUR).toLong()) }, total = true, same = days,
        rows = { shown ->
            val inPeriod = shown.mapNotNull { days[it] }
            val devices = listOfNotNull(
                Triple(R.string.lockdown_device_phone, StatIcons.PHONE, inPeriod.sumOf { it.phoneMs }),
                Triple(R.string.lockdown_device_mac, StatIcons.LAPTOP, inPeriod.sumOf { it.macMs }).takeIf { Lockdown.macPaired(context) || days.values.any { it.macMs > 0 } },
                Triple(R.string.lockdown_device_tv, StatIcons.TV, inPeriod.sumOf { it.tvMs }).takeIf { Lockdown.tvPaired(context) || days.values.any { it.tvMs > 0 } },
            )
            ListRows.ranked(devices.map { (name, image, ms) -> f.line("device$name", f.text(name), f.length(ms), image, f.stat.themeColor) }, devices.map { it.third.toFloat() })
        })
}

private fun totalRow(f: StatFigures, days: Map<LocalDate, LockdownLog.Day>, total: Set<LocalDate>): DataRow {
    val title = R.string.lockdown_total
    if (total.isEmpty() && !Lockdown.macPaired(f.context)) return f.missingRow(title, StatIcons.CHECK, f.text(R.string.lists_short_mac), ::openSettings)
    if (days.isEmpty()) return f.missingRow(title, StatIcons.CHECK, f.text(R.string.lists_stats_no_days))
    val (streak, record) = LockdownStats.streaks(total, LocalDate.now())
    fun count(n: Int) = f.context.resources.getQuantityString(R.plurals.day_count, n, n)
    return f.calendarRow(title, StatIcons.CHECK, count(streak), total.associateWith { RowPart.Day(f.stat.themeColor) },
        dayText = { if (it in total) f.text(R.string.lockdown_total) else null },
        totals = {
            listOf(
                f.line("streak", f.text(R.string.lockdown_total_streak), count(streak), StatIcons.FLAME),
                f.line("record", f.text(R.string.lists_stats_best_run), count(record), StatIcons.SUNRISE),
                f.line("days", f.text(R.string.lockdown_total_days), Formats.count(total.size), StatIcons.CHECK),
            )
        })
}

private fun blockedRow(f: StatFigures, prefs: Prefs): DataRow {
    val title = R.string.lockdown_blocked_attempts
    val days = Lockdown.blockedDays(prefs)
    if (days.isEmpty()) return f.missingRow(title, StatIcons.CROSS, f.text(R.string.lockdown_none))
    return f.barsRow(title, StatIcons.CROSS, Formats.count(days[LocalDate.now()] ?: 0), days.mapValues { it.value.toFloat() }, { Formats.count(Math.round(it)) }, total = true)
}
