package app.olauncher.assistant

import android.content.Context
import app.olauncher.data.Prefs
import app.olauncher.assistant.AssistantRules.Guard
import org.json.JSONArray
import org.json.JSONObject

internal class Ctx(val context: Context, val prefs: Prefs, val args: JSONObject, val commandId: String) {

    fun has(name: String) = args.has(name) && !args.isNull(name)

    fun str(name: String): String = args.optString(name).ifEmpty { AssistantRules.invalid("$name is missing") }

    fun optStr(name: String): String? = if (has(name)) args.optString(name) else null

    fun int(name: String): Int = if (has(name)) args.optInt(name, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }
        ?: AssistantRules.invalid("$name must be a whole number") else AssistantRules.invalid("$name is missing")

    fun optInt(name: String): Int? = if (has(name)) int(name) else null

    fun long(name: String): Long = if (has(name)) args.optLong(name) else AssistantRules.invalid("$name is missing")

    fun optLong(name: String): Long? = if (has(name)) args.optLong(name) else null

    fun double(name: String): Double = if (has(name)) args.optDouble(name).takeIf { !it.isNaN() }
        ?: AssistantRules.invalid("$name must be a number") else AssistantRules.invalid("$name is missing")

    fun optDouble(name: String): Double? = if (has(name)) double(name) else null

    fun bool(name: String): Boolean = when (val v = args.opt(name)) {
        is Boolean -> v
        is String -> when (v.lowercase()) { "true", "on", "yes" -> true; "false", "off", "no" -> false; else -> AssistantRules.invalid("$name must be true or false") }
        else -> AssistantRules.invalid("$name is missing")
    }

    fun optBool(name: String): Boolean? = if (has(name)) bool(name) else null

    fun list(name: String): List<String> = optList(name) ?: AssistantRules.invalid("$name is missing")

    fun optList(name: String): List<String>? {
        if (!has(name)) return null
        val a = args.optJSONArray(name) ?: return args.optString(name).split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return (0 until a.length()).map { a.optString(it) }
    }

    fun obj(name: String): JSONObject = args.optJSONObject(name) ?: AssistantRules.invalid("$name must be an object")
}

internal fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name)

internal fun JSONObject.textList(name: String): List<String> {
    if (isNull(name)) return emptyList()
    val a = optJSONArray(name) ?: return optString(name).split(',').map { it.trim() }.filter { it.isNotEmpty() }
    return (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }
}

internal class Applied(val before: Any?, val after: Any?, val tombstone: String? = null)

internal data class RowRef(val list: String, val key: String, val name: String)

internal class Locks private constructor(val free: String?, val now: (Ctx) -> List<RowRef>, val undo: (Ctx, Applied, List<RowRef>) -> List<RowRef>) {
    companion object {
        fun none(why: String) = Locks(why, { emptyList() }, { _, _, _ -> emptyList() })
        fun now(rows: (Ctx) -> List<RowRef>) = Locks(null, rows) { _, _, _ -> emptyList() }
        fun undo(rows: (Ctx, Applied) -> List<RowRef>) = Locks(null, { emptyList() }, { c, done, _ -> rows(c, done) })
        fun split(now: (Ctx) -> List<RowRef>, undo: (Ctx, Applied) -> List<RowRef>) = Locks(null, now, { c, done, _ -> undo(c, done) })
        fun both(rows: (Ctx) -> List<RowRef>) = Locks(null, rows) { _, _, before -> before }
    }
}

internal class Op(
    val name: String,
    val guard: (Ctx) -> Guard = { Guard.NONE },
    val current: ((Ctx) -> Any?)? = null,
    val offMain: Boolean = false,
    val locks: Locks? = null,
    apply: (Ctx) -> Applied,
) {
    val apply: (Ctx) -> Applied = { c -> RowLockOps.guarded(c, locks, apply) }
}

internal fun jsonList(items: Collection<Any?>) = JSONArray(items)

internal fun jsonOf(vararg pairs: Pair<String, Any?>) = JSONObject().apply { pairs.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } }
