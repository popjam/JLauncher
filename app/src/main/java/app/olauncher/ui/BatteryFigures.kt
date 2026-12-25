package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.helper.Battery
import app.olauncher.helper.Formats
import app.olauncher.helper.Workload
import app.olauncher.helper.usageStats.EventLogWrapper
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

internal object BatteryFigures {

    private const val HOUR = 3_600_000L
    private const val WEEK_MS = 7 * Battery.DAY_MS
    const val NONE = "–"

    class Now(val level: Int, val charging: Boolean, val fullIn: String?, val offCharger: String?, val left: String?)

    class Drain(val on: String?, val off: String?, val fullLasts: String?)

    class Charging(val perDay: String, val pluggedAt: String?, val unpluggedAt: String?)

    class AppUse(val pkg: String, val name: String, val ms: Long)

    fun hours(h: Float) = Formats.duration((h * HOUR).toLong())

    fun rate(r: Float): String = String.format(Locale.getDefault(), "%.1f%%", r)

    fun now(context: Context, samples: List<Battery.Sample>): Now? {
        val now = samples.lastOrNull() ?: return null
        if (now.charging) {
            val speed = Battery.charges(samples).filter { it.end > it.start && it.toLevel > it.fromLevel }
                .map { (it.toLevel - it.fromLevel) / ((it.end - it.start) / HOUR.toFloat()) }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            val full = speed?.takeIf { it > 0 && now.level < 100 }?.let { context.getString(R.string.battery_full_in, hours((100 - now.level) / it)) }
            return Now(now.level, true, full, null, null)
        }
        val dayAgo = System.currentTimeMillis() - Battery.DAY_MS
        val on = Battery.drainPerHour(samples, dayAgo, true)
        val off = Battery.drainPerHour(samples, dayAgo, false)
        val blended = if (on != null && off != null) on * 0.25f + off * 0.75f else on ?: off
        val unplugged = Battery.charges(samples).lastOrNull()?.end
        return Now(now.level, false, null,
            unplugged?.let { context.getString(R.string.battery_off_charger, hours((System.currentTimeMillis() - it) / HOUR.toFloat())) },
            blended?.takeIf { it > 0 }?.let { context.getString(R.string.battery_left, hours(now.level / it)) })
    }

    fun drain(samples: List<Battery.Sample>): Drain? {
        val since = System.currentTimeMillis() - WEEK_MS
        val on = Battery.drainPerHour(samples, since, true)
        val off = Battery.drainPerHour(samples, since, false)
        if (on == null && off == null) return null
        return Drain(on?.let(::rate), off?.let(::rate), on?.takeIf { it > 0 }?.let { hours(100 / it) })
    }

    fun charging(samples: List<Battery.Sample>): Charging? {
        val perDay = Battery.chargesPerDay(samples, 7) ?: return null
        val charges = Battery.charges(samples).filter { it.start >= System.currentTimeMillis() - WEEK_MS }
        fun average(levels: List<Int>) = levels.takeIf { it.isNotEmpty() }?.average()?.roundToInt()?.let { "$it%" }
        val last = samples.last()
        return Charging(String.format(Locale.getDefault(), "%.1f", perDay), average(charges.map { it.fromLevel }),
            average(charges.filter { it.end < last.time || !last.charging }.map { it.toLevel }))
    }

    fun todaysUse(context: Context): Map<String, Long> = runCatching {
        val events = EventLogWrapper(context)
        val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        events.aggregateForegroundStats(events.getForegroundStatsByTimestamps(start, System.currentTimeMillis()))
            .groupBy { it.applicationId }.mapValues { (_, list) -> list.sumOf { it.timeUsed } }.filterValues { it > 60_000L }
    }.getOrDefault(emptyMap())

    fun topApps(context: Context, usage: Map<String, Long>): List<AppUse> {
        val pm = context.packageManager
        val self = context.packageName
        return usage.entries.filter { it.key != self }.sortedByDescending { it.value }.take(6).map { (pkg, ms) ->
            AppUse(pkg, runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg), ms)
        } + AppUse(self, context.getString(R.string.app_name), usage[self] ?: 0L)
    }

    fun share(percent: Double): String = when {
        percent < 0.01 -> "<0.01%"
        percent < 1 -> String.format(Locale.getDefault(), "%.2f%%", percent)
        else -> String.format(Locale.getDefault(), "%.1f%%", percent)
    }

    fun partName(context: Context, part: String): String = context.getString(when (part) {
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

    fun partDetails(context: Context, use: Workload.Use): String {
        val r = context.resources
        fun many(plural: Int, n: Long) = n.takeIf { it > 0 }?.let { r.getQuantityString(plural, it.toInt(), it.toInt()) }
        return listOfNotNull(
            many(R.plurals.battery_runs, use.runs.toLong()),
            use.cpuUs.takeIf { it >= 1000 }?.let { context.getString(R.string.battery_working, working(it / 1000)) },
            many(R.plurals.battery_locations, use.locations.toLong()),
            many(R.plurals.battery_scans, use.scans.toLong()),
            many(R.plurals.battery_downloads, use.downloads.toLong()),
        ).joinToString(" · ")
    }

    private fun working(ms: Long) = when {
        ms < 1000 -> "${ms}ms"
        ms < 60_000 -> String.format(Locale.getDefault(), "%.1fs", ms / 1000f)
        else -> "${ms / 60_000}m ${ms % 60_000 / 1000}s"
    }
}
