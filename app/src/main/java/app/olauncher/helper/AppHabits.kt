package app.olauncher.helper

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate

/**
 * How often each app was opened on the phone and in which hours, a day at a time (by app name, the
 * [KEEP_APPS] most used), read from the same usage events as [PhoneHabits], for an app's page.
 */
object AppHabits {

    /** [hours]: minutes in the app in each hour of the day */
    class Day(val opens: Int, val hours: IntArray)

    enum class Kind { RESUMED, PAUSED, SCREEN_OFF }

    /** A usage event: an activity of [pkg] coming to the front or going, or the screen going off */
    data class Event(val time: Long, val kind: Kind, val pkg: String? = null)

    /**
     * Each package's opens and minutes per hour from a day's [events] (in time order) between [dayStart]
     * and [end]. Coming back to the app already in front (another of its screens, or after a quick
     * notification shade) isn't another open; after the screen was off, or from another app, it is.
     */
    fun fromEvents(events: List<Event>, dayStart: Long, end: Long): Map<String, Day> {
        val opens = mutableMapOf<String, Int>()
        val ms = mutableMapOf<String, LongArray>()
        var front: String? = null
        var since = 0L
        // The last app opened, until the screen goes off
        var last: String? = null
        fun add(pkg: String, from: Long, to: Long) {
            val hours = ms.getOrPut(pkg) { LongArray(24) }
            var a = maxOf(from, dayStart)
            val b = minOf(to, end, dayStart + 24 * HOUR)
            while (a < b) {
                val hour = ((a - dayStart) / HOUR).toInt().coerceIn(0, 23)
                val hourEnd = minOf(b, dayStart + (hour + 1) * HOUR)
                hours[hour] += hourEnd - a
                a = hourEnd
            }
        }
        fun close(at: Long) {
            front?.let { add(it, since, at) }
            front = null
        }
        events.forEach { event ->
            when (event.kind) {
                Kind.RESUMED -> {
                    val pkg = event.pkg ?: return@forEach
                    if (pkg == front) return@forEach
                    close(event.time)
                    if (pkg != last) opens[pkg] = (opens[pkg] ?: 0) + 1
                    front = pkg
                    last = pkg
                    since = event.time
                }
                Kind.PAUSED -> if (event.pkg == front) close(event.time)
                Kind.SCREEN_OFF -> {
                    close(event.time)
                    last = null
                }
            }
        }
        close(end)
        return (opens.keys + ms.keys).associateWith { pkg ->
            Day(opens[pkg] ?: 0, IntArray(24) { h -> ((ms[pkg]?.get(h) ?: 0L) / 60_000L).toInt() })
        }
    }

    fun days(context: Context): Map<LocalDate, Map<String, Day>> = synchronized(LOCK) {
        val text = prefs(context).getString(KEY, null) ?: return emptyMap()
        // Read once for each time it's saved
        return cache.get(text) { saved ->
            val json = runCatching { JSONObject(saved) }.getOrNull() ?: return@get emptyMap()
            json.keys().asSequence().mapNotNull { key ->
                val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: return@mapNotNull null
                val apps = json.getJSONObject(key)
                date to apps.keys().asSequence().associateWith { app ->
                    val o = apps.getJSONObject(app)
                    val hours = o.optString("h").split(",").map { it.toIntOrNull() ?: 0 }
                    Day(o.optInt("o"), IntArray(24) { hours.getOrElse(it) { 0 } })
                }
            }.toMap()
        }
    }

    private val cache = ParsedCache<Map<LocalDate, Map<String, Day>>>()

    /** Saves days read again, by app name; each keeps its [KEEP_APPS] most used. */
    fun save(context: Context, read: Map<LocalDate, Map<String, Day>>) = synchronized(LOCK) {
        if (read.isEmpty()) return
        val all = days(context).toMutableMap()
        read.forEach { (date, apps) -> if (apps.isNotEmpty()) all[date] = apps }
        val cutoff = LocalDate.now().minusDays(KEEP_DAYS)
        val json = JSONObject()
        all.filterKeys { it >= cutoff }.forEach { (date, apps) ->
            val day = JSONObject()
            apps.entries.sortedByDescending { it.value.hours.sum() }.take(KEEP_APPS).forEach { (app, d) ->
                day.put(app, JSONObject().put("o", d.opens).put("h", d.hours.joinToString(",")))
            }
            json.put(date.toString(), day)
        }
        prefs(context).edit().putString(KEY, json.toString()).apply()
    }

    /** [days] by name: each package's [label], packages with the same label added together */
    fun byLabel(days: Map<String, Day>, label: (String) -> String): Map<String, Day> =
        days.entries.groupBy({ label(it.key) }, { it.value }).mapValues { (_, list) ->
            Day(list.sumOf { it.opens }, IntArray(24) { h -> list.sumOf { it.hours[h] } })
        }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val HOUR = 3_600_000L
    private val LOCK = Any()
    private const val PREFS = "phone_app_habits"
    private const val KEY = "days"
    private const val KEEP_APPS = 40
    private const val KEEP_DAYS = 400L
}
