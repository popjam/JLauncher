package app.olauncher.helper

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import java.time.LocalDate
import java.time.ZoneId

/**
 * Your own use of JLauncher, for its project page: pages opened a day (a counter bumped as pages
 * open, nothing running in the background) and time in JLauncher a day (its own package's time in
 * Android's usage events, read when the page is shown and kept here, as Android forgets them after a
 * week or so).
 */
object OwnUse {

    /** Counts one page opened today */
    fun pageOpened(context: Context) {
        val prefs = prefs(context)
        val key = OPENS + LocalDate.now()
        prefs.edit().putInt(key, prefs.getInt(key, 0) + 1).apply()
    }

    fun opens(context: Context): Map<LocalDate, Int> = read(context, OPENS) { k, v -> (v as? Int)?.let { k to it } }

    /** Time in JLauncher a day, in ms, as last read */
    fun time(context: Context): Map<LocalDate, Long> = read(context, TIME) { k, v -> (v as? Long)?.let { k to it } }

    /**
     * Reads the time in JLauncher for each of the last [DAYS] days not read since it ended (so usually
     * today alone); blocking, off the main thread.
     */
    fun refreshTime(context: Context) {
        val usage = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return
        val prefs = prefs(context)
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val today = LocalDate.now()
        val edit = prefs.edit()
        (0 until DAYS).map { today.minusDays(it.toLong()) }.forEach { date ->
            val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            // A past day read after it ended stays as it was
            if (date < today && prefs.getLong(READ + date, 0) >= end) return@forEach
            val events = runCatching {
                val list = mutableListOf<Pair<Long, Boolean>>()
                val read = usage.queryEvents(start, minOf(end, now))
                val event = UsageEvents.Event()
                while (read.hasNextEvent()) {
                    read.getNextEvent(event)
                    if (event.packageName != context.packageName || RecentsCardRule.isCard(event.className)) continue
                    when (event.eventType) {
                        UsageEvents.Event.ACTIVITY_RESUMED -> list.add(event.timeStamp to true)
                        UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> list.add(event.timeStamp to false)
                    }
                }
                list
            }.getOrNull() ?: return@forEach
            val ms = foregroundMs(events, start, minOf(end, now))
            // Android may have forgotten part of an older day: never lower what was read before
            if (ms > 0 || date == today) edit.putLong(TIME + date, maxOf(ms, if (date == today) 0 else prefs.getLong(TIME + date, 0)))
            edit.putLong(READ + date, now)
        }
        // Readings of days long gone
        val cutoff = today.minusDays(KEEP_DAYS).toString()
        prefs.all.keys.filter { key -> listOf(OPENS, TIME, READ).any { key.startsWith(it) && key.substring(it.length) < cutoff } }.forEach { edit.remove(it) }
        edit.apply()
    }

    /**
     * The time in the foreground between [start] and [end] from [events] (time, true for resumed,
     * false for paused or stopped): from each resume to the next pause; a day opening on a pause
     * counts from [start], one ending still resumed counts to [end].
     */
    fun foregroundMs(events: List<Pair<Long, Boolean>>, start: Long, end: Long): Long {
        var total = 0L
        var since: Long? = null
        var first = true
        events.sortedBy { it.first }.forEach { (at, resumed) ->
            val t = at.coerceIn(start, end)
            if (resumed) {
                if (since == null) since = t
            } else {
                val from = since ?: if (first) start else null
                if (from != null) total += t - from
                since = null
            }
            first = false
        }
        since?.let { total += end - it }
        return total
    }

    private fun <T> read(context: Context, prefix: String, value: (LocalDate, Any?) -> Pair<LocalDate, T>?): Map<LocalDate, T> =
        prefs(context).all.mapNotNull { (key, v) ->
            if (!key.startsWith(prefix)) return@mapNotNull null
            val date = runCatching { LocalDate.parse(key.substring(prefix.length)) }.getOrNull() ?: return@mapNotNull null
            value(date, v)
        }.toMap()

    private fun prefs(context: Context) = context.getSharedPreferences("own_use", Context.MODE_PRIVATE)

    private const val OPENS = "o_"
    private const val TIME = "t_"
    private const val READ = "r_"
    private const val DAYS = 8
    private const val KEEP_DAYS = 800L
}
