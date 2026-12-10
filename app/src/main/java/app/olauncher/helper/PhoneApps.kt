package app.olauncher.helper

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate

/**
 * The phone's time in each app, a day at a time (by app name, its [KEEP_APPS] most used), so Screen
 * time can list them with the Mac's and TV's. Saved with each day's screen time.
 */
object PhoneApps {

    fun days(context: Context): Map<LocalDate, Map<String, Long>> = synchronized(LOCK) {
        val json = prefs(context).getString(KEY, null) ?: return emptyMap()
        return cache.get(json) { text ->
            val days = runCatching { JSONObject(text) }.getOrNull() ?: return@get emptyMap()
            days.keys().asSequence().mapNotNull { key ->
                val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: return@mapNotNull null
                val apps = days.getJSONObject(key)
                date to apps.keys().asSequence().associateWith { apps.getLong(it) }
            }.toMap()
        }
    }

    private val cache = ParsedCache<Map<LocalDate, Map<String, Long>>>()

    fun save(context: Context, date: LocalDate, apps: Map<String, Long>) = synchronized(LOCK) {
        val all = days(context).toMutableMap()
        all[date] = apps.entries.filter { it.value >= MIN_MS }.sortedByDescending { it.value }.take(KEEP_APPS).associate { it.key to it.value }
        // Kept for good, for Screen time's Year and All
        val json = JSONObject()
        all.forEach { (day, map) ->
            json.put(day.toString(), JSONObject().apply { map.forEach { (app, ms) -> put(app, ms) } })
        }
        val text = json.toString()
        cache.put(text, all.toMap())
        prefs(context).edit().putString(KEY, text).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val LOCK = Any()
    private const val PREFS = "phone_apps"
    private const val KEY = "days"
    private const val KEEP_APPS = 40
    private const val MIN_MS = 60_000L
}
