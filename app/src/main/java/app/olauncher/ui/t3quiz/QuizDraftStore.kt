package app.olauncher.ui.t3quiz

import android.content.Context
import app.olauncher.t3.T3Fill
import org.json.JSONArray
import org.json.JSONObject

internal object QuizDraftStore {

    private const val FILE = "t3quizdrafts"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(context: Context, key: String): Map<String, QDraft> = runCatching {
        val o = JSONObject(prefs(context).getString(key, null) ?: return emptyMap())
        o.keys().asSequence().associateWith { id -> fromJson(o.getJSONObject(id)) }
    }.getOrDefault(emptyMap())

    fun save(context: Context, key: String, drafts: Map<String, QDraft>) {
        val o = JSONObject()
        drafts.forEach { (id, d) -> toJson(d)?.let { o.put(id, it) } }
        val e = prefs(context).edit()
        if (o.length() == 0) e.remove(key) else e.putString(key, o.toString())
        e.apply()
    }

    fun forget(context: Context, key: String) = prefs(context).edit().remove(key).apply()

    fun toJson(d: QDraft): JSONObject? {
        val plain = d.copy(drawings = emptyMap())
        if (plain == QDraft()) return null
        return JSONObject().apply {
            d.picked?.let { put("picked", JSONArray(it)) }
            d.boxOn?.let { put("boxOn", it) }
            if (d.notes.isNotEmpty()) put("notes", JSONObject(d.notes))
            d.custom?.let { put("custom", it) }
            if (d.youDecide) put("youDecide", true)
            if (d.skipped) put("skipped", true)
            d.fill?.let { put("fill", it.name) }
        }
    }

    fun fromJson(o: JSONObject): QDraft = QDraft(
        picked = o.optJSONArray("picked")?.let { a -> (0 until a.length()).map { a.getString(it) } },
        boxOn = o.optString("boxOn").ifEmpty { null },
        notes = o.optJSONObject("notes")?.let { n -> n.keys().asSequence().associateWith { n.getString(it) } }.orEmpty(),
        custom = if (o.has("custom")) o.getString("custom") else null,
        youDecide = o.optBoolean("youDecide"),
        skipped = o.optBoolean("skipped"),
        fill = o.optString("fill").ifEmpty { null }?.let { f -> T3Fill.values().firstOrNull { it.name == f } },
    )
}
