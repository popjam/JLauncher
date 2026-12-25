package app.olauncher.helper

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate

/**
 * Apps by the name Screen time shows them under, across the phone, the Mac and the TV. Names that are
 * the same after [BlockItems.key] (brackets, "Beta", "Preview" and the like left out) are one app,
 * shown under its most used name; on top of that, apps combined by hand ("Combine with…", e.g.
 * SmartTube and YouTube as YouTube) are kept as a map from each name's key to the name shown, until
 * split again.
 */
object AppGroups {

    /** Each raw name in [times] (its total time, to pick a group's name) to the name it's shown under */
    fun resolve(times: Map<String, Long>, manual: Map<String, String>): Map<String, String> {
        val shown = mutableMapOf<String, String>()
        times.keys.groupBy { BlockItems.key(it) }.forEach { (key, names) ->
            val name = manual[key] ?: names.sortedWith(compareByDescending<String> { times[it] ?: 0L }.thenBy { it.length }.thenBy { it }).first()
            names.forEach { shown[it] = name }
        }
        return shown
    }

    /** [manual] with [names] (raw or shown) all shown as [shown] */
    fun combine(manual: Map<String, String>, names: Collection<String>, shown: String): Map<String, String> {
        val merged = manual.toMutableMap()
        // Names already combined under one of these go along
        val old = names.toSet()
        merged.entries.filter { it.value in old }.forEach { merged[it.key] = shown }
        (names + shown).forEach { merged[BlockItems.key(it)] = shown }
        return merged
    }

    /** [manual] without the hand-made group shown as [shown] */
    fun split(manual: Map<String, String>, shown: String): Map<String, String> = manual.filterValues { it != shown }

    /** Whether [shown] is a group made by hand */
    fun isCombined(manual: Map<String, String>, shown: String) = shown in manual.values

    /** The raw names shown as [shown] */
    fun members(times: Map<String, Long>, manual: Map<String, String>, shown: String): List<String> =
        resolve(times, manual).filterValues { it == shown }.keys.sortedByDescending { times[it] ?: 0L }

    /**
     * Time by device key ("phone", "mac", "tv"), then day, then raw app name, in ms; [skip] names (launchers
     * and system screens) left out.
     */
    fun usage(context: Context, skip: Set<String> = emptySet()): Map<String, Map<LocalDate, Map<String, Long>>> {
        val all = mutableMapOf<String, Map<LocalDate, Map<String, Long>>>()
        all[PHONE] = PhoneApps.days(context).mapValues { (_, apps) -> apps.filterKeys { it !in skip } }
        DeviceTime.Device.values().forEach { device ->
            all[device.key] = DeviceTime.days(context, device).mapValues { (_, day) ->
                day.apps.filterKeys { it !in skip }.mapValues { it.value * 60_000L }
            }
        }
        return all
    }

    /** Each raw name's total over all of [usage] */
    fun totals(usage: Map<String, Map<LocalDate, Map<String, Long>>>): Map<String, Long> {
        val totals = mutableMapOf<String, Long>()
        usage.values.forEach { days -> days.values.forEach { apps -> apps.forEach { (app, ms) -> totals[app] = (totals[app] ?: 0L) + ms } } }
        return totals
    }

    /**
     * [usage] in [days] (all of them when null) by shown name ([shown]), then device key: each app's time
     * on each device.
     */
    fun byApp(usage: Map<String, Map<LocalDate, Map<String, Long>>>, shown: Map<String, String>, days: ((LocalDate) -> Boolean)? = null): Map<String, Map<String, Long>> {
        val rows = mutableMapOf<String, MutableMap<String, Long>>()
        usage.forEach { (device, byDay) ->
            byDay.forEach { (date, apps) ->
                if (days != null && !days(date)) return@forEach
                apps.forEach { (app, ms) ->
                    val name = shown[app] ?: app
                    val row = rows.getOrPut(name) { mutableMapOf() }
                    row[device] = (row[device] ?: 0L) + ms
                }
            }
        }
        return rows
    }

    fun byDay(usage: Map<String, Map<LocalDate, Map<String, Long>>>, shown: Map<String, String>): Map<LocalDate, Map<String, Map<String, Long>>> {
        val days = mutableMapOf<LocalDate, MutableMap<String, MutableMap<String, Long>>>()
        usage.forEach { (device, byDay) ->
            byDay.forEach { (date, apps) ->
                val rows = days.getOrPut(date) { mutableMapOf() }
                apps.forEach { (app, ms) -> rows.getOrPut(shown[app] ?: app) { mutableMapOf() }.merge(device, ms, Long::plus) }
            }
        }
        return days
    }

    fun manual(context: Context): Map<String, String> {
        val json = runCatching { JSONObject(prefs(context).getString(KEY, null) ?: return emptyMap()) }.getOrNull() ?: return emptyMap()
        return json.keys().asSequence().associateWith { json.getString(it) }
    }

    fun setManual(context: Context, manual: Map<String, String>) {
        val json = JSONObject()
        manual.forEach { (key, name) -> json.put(key, name) }
        prefs(context).edit().putString(KEY, json.toString()).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    const val PHONE = "phone"
    private const val PREFS = "app_groups"
    private const val KEY = "manual"
}
