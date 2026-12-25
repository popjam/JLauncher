package app.olauncher.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal object Tombstones {

    private const val FILE = "assistant-tombstones.json"
    private val LOCK = Any()

    private fun file(context: Context) = File(context.filesDir, FILE)

    private fun read(context: Context): JSONObject =
        runCatching { JSONObject(file(context).readText()) }.getOrDefault(JSONObject())

    private fun write(context: Context, all: JSONObject) {
        val f = file(context)
        val tmp = File(f.path + ".tmp")
        tmp.writeText(all.toString())
        tmp.renameTo(f)
    }

    fun put(context: Context, kind: String, data: JSONObject, now: Long = System.currentTimeMillis()): String = synchronized(LOCK) {
        val all = TombstoneRules.prune(read(context), now)
        val id = "t" + now.toString(36) + UUID.randomUUID().toString().take(6)
        all.put(id, JSONObject().put("at", now).put("kind", kind).put("data", data))
        write(context, all)
        id
    }

    fun take(context: Context, id: String): Pair<String, JSONObject>? = synchronized(LOCK) {
        val all = read(context)
        val t = all.optJSONObject(id) ?: return null
        all.remove(id)
        write(context, all)
        t.optString("kind") to (t.optJSONObject("data") ?: JSONObject())
    }

    fun peek(context: Context, id: String): Pair<String, JSONObject>? = synchronized(LOCK) {
        val t = read(context).optJSONObject(id) ?: return null
        t.optString("kind") to (t.optJSONObject("data") ?: JSONObject())
    }

    fun tag(context: Context, id: String, rows: List<RowRef>) = synchronized(LOCK) {
        val all = read(context)
        val t = all.optJSONObject(id) ?: return
        t.put("rows", TombstoneRules.rowsJson(rows))
        write(context, all)
    }

    fun rows(context: Context, id: String): List<RowRef> = synchronized(LOCK) { TombstoneRules.rows(read(context).optJSONObject(id)) }

    fun prune(context: Context, now: Long = System.currentTimeMillis()) = synchronized(LOCK) {
        val all = read(context)
        val kept = TombstoneRules.prune(all, now)
        if (kept.length() != all.length()) write(context, kept)
    }
}

internal object TombstoneRules {
    fun rowsJson(rows: List<RowRef>): JSONArray = JSONArray(rows.map { JSONObject().put("list", it.list).put("key", it.key).put("name", it.name) })

    fun rows(tombstone: JSONObject?): List<RowRef> {
        val a = tombstone?.optJSONArray("rows") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { RowRef(it.optString("list"), it.optString("key"), it.optString("name")) }
    }

    fun prune(all: JSONObject, now: Long): JSONObject {
        val kept = JSONObject()
        all.keys().forEach { k ->
            val t = all.optJSONObject(k) ?: return@forEach
            if (now - t.optLong("at") <= AssistantRules.KEEP_MS) kept.put(k, t)
        }
        return kept
    }
}
