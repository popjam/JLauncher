package app.olauncher.helper

import android.content.Context
import app.olauncher.data.Prefs
import org.json.JSONArray
import org.json.JSONObject

object EarlyEnds {

    const val PHONE = "phone"
    const val MAC = "mac"
    const val ASSISTANT = "assistant"
    const val KEEP = 100

    private const val FILE = "early_ends"
    private const val KEY = "list"

    data class End(val at: Long, val by: String, val manual: Boolean, val timedUntil: Long)

    fun added(list: List<End>, end: End): List<End> = (list + end).takeLast(KEEP)

    fun counts(manual: Boolean, timedUntil: Long, now: Long) = manual || timedUntil > now

    fun json(list: List<End>): JSONArray = JSONArray().apply {
        list.forEach { put(JSONObject().put("at", it.at).put("by", it.by).put("manual", it.manual).put("timedUntil", it.timedUntil)) }
    }

    fun decode(text: String?): List<End> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let { End(it.optLong("at"), it.optString("by"), it.optBoolean("manual"), it.optLong("timedUntil")) }
        }
    }.getOrDefault(emptyList())

    fun list(context: Context): List<End> =
        decode(context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null))

    fun record(context: Context, prefs: Prefs, by: String) {
        val now = System.currentTimeMillis()
        val timedUntil = Lockdown.timedEnd(context, prefs) ?: 0L
        if (!counts(prefs.lockdownModeOn, timedUntil, now)) return
        val list = added(list(context), End(now, by, prefs.lockdownModeOn, timedUntil))
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, json(list).toString()).apply()
    }
}
