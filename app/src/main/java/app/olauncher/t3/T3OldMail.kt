package app.olauncher.t3

import android.content.Context
import org.json.JSONObject
import java.io.File

data class T3Unavailable(val name: String, val outdated: Boolean)

data class T3OldMailList(val items: List<T3Item>, val unavailable: List<T3Unavailable>, val icons: List<T3Icon>)

object T3OldMail {

    const val FILE = "t3-old-mail.json"
    private const val REPLIED_MS = 3 * 60_000L

    private val replied = HashMap<String, Long>()
    private val lock = Any()

    fun parse(body: String?, hidden: Set<String> = emptySet()): T3OldMailList? {
        val root = runCatching { JSONObject(body ?: return null) }.getOrNull() ?: return null
        val items = T3Inbox.newestFirst(T3Models.inbox(body!!).filter { (it.kind == T3Kind.DONE || it.kind == T3Kind.STOPPED) && it.threadId !in hidden })
        val names = root.optJSONArray("unavailable")
        val unavailable = (0 until (names?.length() ?: 0)).mapNotNull { i ->
            val o = names!!.optJSONObject(i)
            val name = (o?.optString("name") ?: names.optString(i)).trim()
            if (name.isEmpty()) null else T3Unavailable(name, o?.optString("reason") == "outdated")
        }.distinctBy { it.name }
        return T3OldMailList(items, unavailable, T3Inbox.icons(root.optJSONArray("icons")))
    }

    fun count(body: String?): Int? = parse(body)?.items?.size

    fun without(body: String?, threadId: String, turnId: String?): String? {
        val root = runCatching { JSONObject(body ?: return null) }.getOrNull() ?: return body
        val items = root.optJSONArray("items") ?: return body
        val kept = org.json.JSONArray()
        for (i in 0 until items.length()) {
            val o = items.optJSONObject(i) ?: continue
            if (o.optString("threadId") == threadId && (turnId == null || o.optString("turnId") == turnId)) continue
            kept.put(o)
        }
        return root.put("items", kept).toString()
    }

    fun copyText(item: T3Item): String =
        item.message?.takeIf { it.isNotBlank() } ?: item.reason?.takeIf { it.isNotBlank() } ?: item.shortMessage.orEmpty()

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE)

    fun stored(context: Context): String? = synchronized(lock) { file(context).takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() } }

    private fun store(context: Context, json: String?) = synchronized(lock) {
        val f = file(context)
        if (json == null) {
            f.delete()
            return@synchronized
        }
        val tmp = File(f.parentFile, "$FILE.tmp")
        runCatching {
            tmp.writeText(json)
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
        }
    }

    fun clear(context: Context) = store(context, null)

    private fun hidden(): Set<String> = synchronized(replied) {
        val now = System.currentTimeMillis()
        replied.entries.removeAll { now - it.value > REPLIED_MS }
        replied.keys.toSet()
    }

    fun repliedTo(context: Context, threadId: String) {
        synchronized(replied) { replied[threadId] = System.currentTimeMillis() }
        store(context, without(stored(context), threadId, null))
    }

    fun cached(context: Context): T3OldMailList? = parse(stored(context), hidden())

    fun keptAt(context: Context): Long? = file(context).lastModified().takeIf { it > 0 }

    fun byKey(context: Context, key: String): T3Item? = cached(context)?.items?.firstOrNull { it.key == key }

    fun refresh(context: Context): T3OldMailList? {
        val app = context.applicationContext
        val api = T3Api.from(app) ?: return null
        return try {
            val json = api.oldMailJson()
            store(app, json)
            parse(json, hidden())
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Store(app).signOut()
            null
        }
    }

    fun unread(context: Context, item: T3Item): T3Failure? = act(context, item) { api ->
        api.oldUnread(item.threadId, item.turnId.orEmpty(), item.environmentId)
        item.turnId?.let { T3Store(context).unmarkReadHere(item.threadId, it) }
        T3Sync.refresh(context, force = true)
    }

    fun remove(context: Context, item: T3Item): T3Failure? = act(context, item) { api ->
        api.oldRemove(item.threadId, item.turnId.orEmpty(), item.environmentId)
    }

    private fun act(context: Context, item: T3Item, call: (T3Api) -> Unit): T3Failure? {
        val app = context.applicationContext
        val api = T3Api.from(app) ?: return T3Failure(401, "Not signed in")
        return try {
            call(api)
            store(app, without(stored(app), item.threadId, item.turnId))
            null
        } catch (e: T3Failure) {
            e
        }
    }
}
