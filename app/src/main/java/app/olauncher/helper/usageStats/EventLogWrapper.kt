package app.olauncher.helper.usageStats

import android.app.ActivityManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.icu.util.Calendar
import android.os.SystemClock
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import java.util.function.BiConsumer
import kotlin.math.max

class EventLogWrapper(private val context: Context) {
    private val usageStatsManager by lazy { context.getSystemService("usagestats") as UsageStatsManager }

    fun getForegroundStatsByTimestamps(start: Long, end: Long, front: String? = null): List<ComponentForegroundStat> =
        eventStats(start, end, front) + app.olauncher.helper.Behind.stats(context, start, end)

    private fun eventStats(start: Long, end: Long, front: String?): List<ComponentForegroundStat> {
        val now = System.currentTimeMillis()
        val foreground = if (end >= now - 1500) foregroundProcesses() else emptyList()
        if (end < now - 1500 || start != startOfToday()) return stats(start, end, foreground, query(start, end), ::wasOpen, front)
        val session = today(context)
        val events = session.read(start, end, now, SystemClock.elapsedRealtime())
        return stats(start, end, foreground, events, { packageName, timeStamp, queryStart ->
            session.opened(packageName, timeStamp, queryStart, now) { wasOpen(packageName, timeStamp, queryStart) }
        }, front)
    }

    fun compareToday(): List<Map<String, Long>> {
        val end = System.currentTimeMillis()
        val start = startOfToday()
        val foreground = foregroundProcesses()
        val session = today(context)
        val before = query(start, end)
        val events = session.read(start, end, end, SystemClock.elapsedRealtime())
        val kept = stats(start, end, foreground, events, { packageName, timeStamp, queryStart ->
            session.opened(packageName, timeStamp, queryStart, end) { wasOpen(packageName, timeStamp, queryStart) }
        })
        val full = stats(start, end, foreground, query(start, end), ::wasOpen)
        val first = stats(start, end, foreground, before, ::wasOpen)
        fun totals(list: List<ComponentForegroundStat>) = aggregateForegroundStats(list).associate { it.applicationId to it.timeUsed }
        return listOf(totals(first), totals(full), totals(kept))
    }

    private fun stats(
        start: Long, end: Long, foreground: List<String>, events: List<UsageLogEvent>, wasOpen: (String, Long, Long) -> Boolean, front: String? = null,
    ) = ForegroundStats.from(events, start, end, foreground, context.packageName, wasOpen,
        { context.packageManager.getLaunchIntentForPackage(it) != null }, System::currentTimeMillis, front)

    private fun foregroundProcesses(): List<String> {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        return activityManager?.runningAppProcesses.orEmpty().filter {
            it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND ||
                it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
        }.map { it.processName }.filter { it != context.packageName }
    }

    private fun wasOpen(packageName: String, timeStamp: Long, queryStart: Long) =
        ForegroundStats.openAtEnd(query(queryStart - SCAN_MS, queryStart), packageName, timeStamp)

    private fun query(from: Long, to: Long) = query(usageStatsManager, from, to)

    private fun startOfToday() = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    companion object {
        private const val SCAN_MS = 24 * 60 * 60_000L

        @Volatile private var session: UsageEventSession? = null

        private fun today(context: Context): UsageEventSession = session ?: synchronized(this) {
            session ?: run {
                val manager = context.applicationContext.getSystemService("usagestats") as UsageStatsManager
                UsageEventSession { from, to -> query(manager, from, to) }.also { session = it }
            }
        }

        private fun query(manager: UsageStatsManager, from: Long, to: Long): List<UsageLogEvent> {
            val events = manager.queryEvents(from, to)
            val event = UsageEvents.Event()
            val out = ArrayList<UsageLogEvent>()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (ForegroundStats.counts(event.eventType)) out += UsageLogEvent(event.timeStamp, event.eventType, event.packageName, event.className)
            }
            return out
        }
    }

    /**
     * Collects event information from system to calculate and aggregate precise
     * foreground time statistics for the specified relative day.
     *
     * @param offset Day to query back in time relative to today
     */
    fun getForegroundStatsByRelativeDay(offset: Int): List<ComponentForegroundStat> {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -offset)
        // Set to start of the day
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val beginTime = cal.timeInMillis

        // Set to start of the next day
        cal.add(Calendar.DAY_OF_YEAR, 1)
        val endTime = cal.timeInMillis

        return getForegroundStatsByTimestamps(beginTime, endTime)
    }

    /**
     * Collects event information from system to calculate and aggregate precise
     * foreground time statistics starting at `start` and ending at
     * the end of the day that contains `start`.
     *
     * @param start Starting time of query and point in time in day to query
     */
    fun getForegroundStatsByPartialDay(start: Long): List<ComponentForegroundStat> {
        val cal = Calendar.getInstance()
        cal.timeInMillis = start
        // Set to start of the next day
        cal.add(Calendar.DAY_OF_YEAR, 1)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val endTime = cal.timeInMillis
        return getForegroundStatsByTimestamps(start, endTime)
    }

    /**
     * Takes a list of foreground stats and aggregates them to usage stats.
     * Assumes all provided usage stats to be on the same day.
     *
     * @param endConsumer Consumer that accepts ending times of component
     *                    foreground stats with their package name
     */
    @JvmOverloads
    fun aggregateForegroundStats(
        foregroundStats: List<ComponentForegroundStat>,
        endConsumer: BiConsumer<String, Long>? = null
    ): List<SimpleUsageStat> {
        if (foregroundStats.isEmpty()) return emptyList()

        // Group by package name, merge overlapping intervals, then sum durations
        val applicationTotalTime = foregroundStats
            .groupBy { it.packageName }
            .mapValues { (_, stats) ->
                mergeOverlappingIntervals(stats).sumOf { it.endTime - it.beginTime }
            }

        val firstBeginTime = foregroundStats.first().beginTime
        val timeZoneOffset = Calendar.getInstance().timeZone.getOffset(firstBeginTime)
        val day = TimeUnit.MILLISECONDS.toDays(firstBeginTime + timeZoneOffset)

        // Optionally consume end times
        endConsumer?.let { consumer ->
            foregroundStats.forEach { consumer.accept(it.packageName, it.endTime) }
        }

        // Map the aggregated times to SimpleUsageStat objects
        return applicationTotalTime.map { (packageName, totalTime) ->
            SimpleUsageStat(day, totalTime, packageName)
        }
    }

    /**
     * Collects <b>all</b> event information from system to calculate and aggregate precise
     * foreground time statistics for the provided day and presents this information as
     * [SimpleUsageStat]s.
     *
     * @param day Day since epoch
     */
    private fun getForegroundStatsByDay(day: Long): List<ComponentForegroundStat> {
        val cal = Calendar.getInstance()
        val timeZoneOffset = cal.timeZone.getOffset(System.currentTimeMillis())

        // To convert epoch day to milliseconds, we first get the UTC millis and then adjust for timezone
        val start = TimeUnit.DAYS.toMillis(day) - timeZoneOffset
        val end = TimeUnit.DAYS.toMillis(day + 1) - timeZoneOffset
        return getForegroundStatsByTimestamps(start, end)
    }

    /**
     * Collects <b>all</b> event information from system to calculate and aggregate precise
     * foreground time statistics and presents this information as [SimpleUsageStat]s.
     * **This method call causes lag** if called with a low since value.
     *
     * @param daySince Return data from this day on
     * @param endConsumer Consumer that accepts ending times of component
     *                    foreground stats with their package name
     */
    fun getAllSimpleUsageStats(daySince: Long, endConsumer: BiConsumer<String, Long>): List<SimpleUsageStat> {
        val usageStats = mutableListOf<SimpleUsageStat>()
        var currentDay = daySince

        val timeZoneOffset = Calendar.getInstance().timeZone.getOffset(System.currentTimeMillis())
        val today = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() + timeZoneOffset)

        // Maximum event log size
        currentDay = max(today - 10, currentDay)

        while (currentDay <= today) {
            val foregroundStats = getForegroundStatsByDay(currentDay)
            usageStats.addAll(aggregateForegroundStats(foregroundStats, endConsumer))
            currentDay++
        }

        return usageStats
    }

    /**
     * Returns only usage statistics that have not been counted yet for
     * only the day that contains `timestamp`
     *
     * @param endConsumer Consumer that accepts ending times of component
     *                    foreground stats with their package name
     */
    fun getIncrementalSimpleUsageStats(timestamp: Long, endConsumer: BiConsumer<String, Long>): List<SimpleUsageStat> {
        val foregroundStats = getForegroundStatsByPartialDay(timestamp)
        return aggregateForegroundStats(foregroundStats, endConsumer)
    }

    fun aggregateSimpleUsageStats(usageStats: List<SimpleUsageStat>): Long {
        return usageStats.sumOf { it.timeUsed }
    }
    /**
     * Merges overlapping or adjacent time intervals to prevent double-counting
     * when multiple components of the same package have overlapping foreground times.
     */
    private fun mergeOverlappingIntervals(
        stats: List<ComponentForegroundStat>
    ): List<ComponentForegroundStat> {
        if (stats.size <= 1) return stats

        val sorted = stats.sortedBy { it.beginTime }
        val merged = mutableListOf<ComponentForegroundStat>()
        var current = sorted[0]

        for (i in 1 until sorted.size) {
            val next = sorted[i]
            if (next.beginTime <= current.endTime) {
                current = ComponentForegroundStat(
                    current.beginTime,
                    max(current.endTime, next.endTime),
                    current.packageName
                )
            } else {
                merged.add(current)
                current = next
            }
        }
        merged.add(current)
        return merged
    }
}
