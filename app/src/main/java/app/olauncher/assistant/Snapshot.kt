package app.olauncher.assistant

import android.content.Context
import app.olauncher.assistant.AssistantRules.Guard
import org.json.JSONArray
import org.json.JSONObject

internal object PrefsDiff {

    object Conflict : Exception()

    val REMOVE = Any()

    fun encode(value: Any?): JSONObject? = when (value) {
        null -> null
        is String -> JSONObject().put("t", "s").put("v", value)
        is Boolean -> JSONObject().put("t", "b").put("v", value)
        is Int -> JSONObject().put("t", "i").put("v", value)
        is Long -> JSONObject().put("t", "l").put("v", value)
        is Float -> JSONObject().put("t", "f").put("v", value.toDouble())
        is Set<*> -> JSONObject().put("t", "set").put("v", JSONArray(value.map { it.toString() }.sorted()))
        else -> null
    }

    fun decode(json: JSONObject?): Any? {
        if (json == null) return null
        return when (json.optString("t")) {
            "s" -> json.optString("v")
            "b" -> json.optBoolean("v")
            "i" -> json.optInt("v")
            "l" -> json.optLong("v")
            "f" -> json.optDouble("v").toFloat()
            "set" -> strings(json.optJSONArray("v")).toSet()
            else -> null
        }
    }

    private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }

    private fun jsonMap(value: Any?): JSONObject? = when {
        value == null -> JSONObject()
        value is String && value.trimStart().startsWith("{") -> runCatching { JSONObject(value) }.getOrNull()
        else -> null
    }

    private fun same(a: Any?, b: Any?) = AssistantRules.canonical(a) == AssistantRules.canonical(b)

    private fun jsonSet(value: Any?): List<String>? {
        if (value == null) return emptyList()
        if (value !is String || !value.trimStart().startsWith("[")) return null
        val a = runCatching { JSONArray(value) }.getOrNull() ?: return null
        return (0 until a.length()).map { a.opt(it) as? String ?: return null }
    }

    fun diff(before: Map<String, Any?>, after: Map<String, Any?>): JSONObject {
        val out = JSONObject()
        (before.keys + after.keys).forEach { key ->
            val b = before[key]
            val a = after[key]
            if (b == a) return@forEach
            if ((b is Set<*> || b == null) && (a is Set<*> || a == null)) {
                val bs = (b as? Set<*>).orEmpty().map { it.toString() }.toSet()
                val asSet = (a as? Set<*>).orEmpty().map { it.toString() }.toSet()
                out.put(key, JSONObject().put("t", "setDelta")
                    .put("add", JSONArray((asSet - bs).sorted()))
                    .put("del", JSONArray((bs - asSet).sorted()))
                    .put("absent", b == null))
                return@forEach
            }
            val bl = jsonSet(b)
            val al = jsonSet(a)
            if (bl != null && al != null) {
                out.put(key, JSONObject().put("t", "jsonSetDelta")
                    .put("add", JSONArray((al.toSet() - bl.toSet()).sorted()))
                    .put("del", JSONArray((bl.toSet() - al.toSet()).sorted()))
                    .put("absent", b == null))
                return@forEach
            }
            val bm = if (b is String || b == null) jsonMap(b) else null
            val am = if (a is String || a == null) jsonMap(a) else null
            if (bm != null && am != null && (b != null || a != null)) {
                val keys = JSONObject()
                (bm.keys().asSequence() + am.keys().asSequence()).toSet().forEach { k ->
                    val bv = bm.opt(k)
                    val av = am.opt(k)
                    if (!same(bv, av)) keys.put(k, JSONObject().apply { if (bv != null) put("b", bv); if (av != null) put("a", av) })
                }
                out.put(key, JSONObject().put("t", "jsonDelta").put("keys", keys).put("absent", b == null))
                return@forEach
            }
            out.put(key, JSONObject().put("t", "value").apply {
                encode(b)?.let { put("b", it) }
                encode(a)?.let { put("a", it) }
            })
        }
        return out
    }

    fun restore(diff: JSONObject, current: Map<String, Any?>): Map<String, Any?> {
        val out = mutableMapOf<String, Any?>()
        diff.keys().forEach { key ->
            val e = diff.getJSONObject(key)
            val now = current[key]
            when (e.optString("t")) {
                "setDelta" -> {
                    val set = (now as? Set<*>).orEmpty().map { it.toString() }.toSet()
                    val restored = set - strings(e.optJSONArray("add")).toSet() + strings(e.optJSONArray("del"))
                    out[key] = if (restored.isEmpty() && e.optBoolean("absent")) REMOVE else restored
                }
                "jsonSetDelta" -> {
                    val list = jsonSet(now) ?: throw Conflict
                    val add = strings(e.optJSONArray("add")).toSet()
                    val restored = list.filter { it !in add } + strings(e.optJSONArray("del")).filter { it !in list }
                    out[key] = if (restored.isEmpty() && e.optBoolean("absent")) REMOVE else JSONArray(restored).toString()
                }
                "jsonDelta" -> {
                    val map = (if (now is String || now == null) jsonMap(now) else null) ?: throw Conflict
                    val keys = e.getJSONObject("keys")
                    keys.keys().forEach { k ->
                        val d = keys.getJSONObject(k)
                        if (!same(map.opt(k), d.opt("a"))) throw Conflict
                        if (d.has("b")) map.put(k, d.get("b")) else map.remove(k)
                    }
                    out[key] = if (map.length() == 0 && e.optBoolean("absent")) REMOVE else map.toString()
                }
                else -> {
                    val after = decode(e.optJSONObject("a"))
                    if (!same(now, after)) throw Conflict
                    out[key] = decode(e.optJSONObject("b")) ?: REMOVE
                }
            }
        }
        return out
    }
}

internal fun storedGuard(@Suppress("UNUSED_PARAMETER") c: Ctx, data: JSONObject): Guard =
    runCatching { Guard.valueOf(data.optString("guard")) }.getOrDefault(Guard.NONE)

internal object Snap {

    const val KIND = "prefs"

    private fun prefs(context: Context, file: String) = context.getSharedPreferences(file, Context.MODE_PRIVATE)

    fun <T> run(c: Ctx, files: List<String>, reverse: Guard, block: () -> T): Pair<T, String?> {
        val before = files.associateWith { HashMap(prefs(c.context, it).all) }
        val value = block()
        val diffs = JSONObject()
        files.forEach { f ->
            val d = PrefsDiff.diff(before.getValue(f), prefs(c.context, f).all)
            if (d.length() > 0) diffs.put(f, d)
        }
        if (diffs.length() == 0) return value to null
        return value to Tombstones.put(c.context, KIND, JSONObject().put("guard", reverse.name).put("files", diffs))
    }

    val restorer = Restorer(KIND, ::storedGuard) { c, data ->
        val files = data.optJSONObject("files") ?: JSONObject()
        val writes = files.keys().asSequence().associateWith { f ->
            try {
                PrefsDiff.restore(files.getJSONObject(f), prefs(c.context, f).all)
            } catch (e: PrefsDiff.Conflict) {
                AssistantRules.refuse(AssistantRules.Code.CONFLICT, AssistantRules.Messages.CONFLICT)
            }
        }
        writes.forEach { (f, values) ->
            val e = prefs(c.context, f).edit()
            values.forEach { (k, v) ->
                when (v) {
                    PrefsDiff.REMOVE, null -> e.remove(k)
                    is String -> e.putString(k, v)
                    is Boolean -> e.putBoolean(k, v)
                    is Int -> e.putInt(k, v)
                    is Long -> e.putLong(k, v)
                    is Float -> e.putFloat(k, v)
                    is Set<*> -> e.putStringSet(k, v.map { it.toString() }.toSet())
                }
            }
            e.commit()
        }
        null
    }
}
