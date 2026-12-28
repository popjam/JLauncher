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

    fun forget(context: Context, key: String) = prefs(context).edit().remove(key).remove("$key|meta").remove(MISSING + key).apply()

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
            d.deferred?.let { put("deferred", it) }
            d.deferredSteer?.let { put("deferredSteer", it) }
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
        deferred = o.optString("deferred").ifEmpty { null },
        deferredSteer = o.optString("deferredSteer").ifEmpty { null },
    )

    class Meta(val editedAt: Long, val sentSig: String?)

    fun meta(context: Context, key: String): Meta = runCatching {
        val o = JSONObject(prefs(context).getString("$key|meta", null) ?: return Meta(0, null))
        Meta(o.optLong("editedAt"), o.optString("sentSig").ifEmpty { null })
    }.getOrDefault(Meta(0, null))

    fun saveMeta(context: Context, key: String, meta: Meta) {
        prefs(context).edit().putString("$key|meta", JSONObject().put("editedAt", meta.editedAt).apply { meta.sentSig?.let { put("sentSig", it) } }.toString()).apply()
    }

    fun keys(context: Context): Set<String> = prefs(context).all.keys.filter { !it.contains('|') && !it.startsWith(CLOSED) && !it.startsWith(MISSING) }.toSet()

    private const val CLOSED = "closed:"

    fun keepClosed(context: Context, key: String, item: JSONObject) {
        val p = prefs(context)
        val all = p.all.keys.filter { it.startsWith(CLOSED) }
        val e = p.edit().putString(CLOSED + key, JSONObject().put("at", System.currentTimeMillis()).put("item", item).toString())
        if (all.size >= MAX_CLOSED) all.mapNotNull { k -> runCatching { k to JSONObject(p.getString(k, null)!!).optLong("at") }.getOrNull() }
            .sortedBy { it.second }.take(all.size - MAX_CLOSED + 1).forEach { (k, _) -> e.remove(k); e.remove(k.removePrefix(CLOSED)); e.remove(k.removePrefix(CLOSED) + "|meta") }
        e.apply()
    }

    fun closedItem(context: Context, key: String): org.json.JSONObject? =
        runCatching { JSONObject(prefs(context).getString(CLOSED + key, null) ?: return null).getJSONObject("item") }.getOrNull()

    fun closed(context: Context): List<Pair<Long, JSONObject>> = prefs(context).all.entries.filter { it.key.startsWith(CLOSED) }.mapNotNull { (_, v) ->
        runCatching { JSONObject(v as String).let { it.optLong("at") to it.getJSONObject("item") } }.getOrNull()
    }.sortedByDescending { it.first }

    fun forgetClosed(context: Context, key: String) = prefs(context).edit().remove(CLOSED + key).apply()

    private const val MISSING = "missing:"

    fun keepMissing(context: Context, key: String, item: JSONObject, since: Long) =
        prefs(context).edit().putString(MISSING + key, JSONObject().put("at", since).put("item", item).toString()).apply()

    fun missingItem(context: Context, key: String): JSONObject? =
        runCatching { JSONObject(prefs(context).getString(MISSING + key, null) ?: return null).getJSONObject("item") }.getOrNull()

    fun missingSince(context: Context, key: String): Long? =
        runCatching { JSONObject(prefs(context).getString(MISSING + key, null) ?: return null).getLong("at") }.getOrNull()

    fun missing(context: Context): List<Pair<String, JSONObject>> = prefs(context).all.entries.filter { it.key.startsWith(MISSING) }.mapNotNull { (k, v) ->
        runCatching { k.removePrefix(MISSING) to JSONObject(v as String).getJSONObject("item") }.getOrNull()
    }

    fun forgetMissing(context: Context, key: String) {
        val p = prefs(context)
        if (p.contains(MISSING + key)) p.edit().remove(MISSING + key).apply()
    }

    private const val MAX_CLOSED = 20
}
