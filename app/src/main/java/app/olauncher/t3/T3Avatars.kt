package app.olauncher.t3

import android.content.Context
import org.json.JSONObject
import java.io.File

object T3Avatars {

    private const val DIR = "t3-avatars"

    private val cache = HashMap<String, Avatar?>()

    private fun dir(context: Context) = File(context.applicationContext.filesDir, DIR)

    private fun key(name: String) = name.lowercase().toByteArray().joinToString("") { "%02x".format(it) }.take(200)

    private fun file(context: Context, name: String) = File(dir(context), key(name) + ".json")

    @Synchronized
    fun get(context: Context, name: String): Avatar? {
        val k = key(name)
        if (k in cache) return cache[k]
        val body = runCatching { file(context, name).takeIf { it.isFile }?.readText() }.getOrNull()
        return Avatar.parse(body).also { cache[k] = it }
    }

    @Synchronized
    private fun keep(context: Context, ref: AvatarRef, body: String): Boolean {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return false
        val o = root.optJSONObject("avatar") ?: root
        if (o.optJSONObject("moods") == null) return false
        o.put("changedAt", ref.changedAt)
        o.put("name", ref.name)
        dir(context).mkdirs()
        val temp = File(dir(context), key(ref.name) + ".tmp")
        temp.writeText(o.toString())
        if (!temp.renameTo(file(context, ref.name))) return false
        cache.remove(key(ref.name))
        return true
    }

    @Synchronized
    private fun prune(context: Context, refs: List<AvatarRef>) {
        val wanted = refs.map { key(it.name) + ".json" }.toSet()
        dir(context).listFiles()?.filter { it.name !in wanted }?.forEach { it.delete() }
        cache.keys.retainAll(refs.map { key(it.name) }.toSet())
    }

    @Synchronized
    fun clear(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
        cache.clear()
    }

    private val syncing = Any()
    private val failed = HashMap<AvatarRef, Long>()
    private const val RETRY_MS = 10 * 60_000L

    fun sync(context: Context, chat: AssistantChat): Boolean = synchronized(syncing) {
        val refs = chat.avatars ?: return false
        prune(context, refs)
        var changed = false
        for (ref in refs) {
            if (get(context, ref.name)?.changedAt == ref.changedAt) continue
            val now = System.currentTimeMillis()
            if (failed[ref]?.let { now - it in 0 until RETRY_MS } == true) continue
            val body = try {
                T3Backup.call(context) { api, _ -> api.assistantAvatar(ref.name) }
            } catch (e: Exception) {
                null
            }
            if (body != null && runCatching { keep(context, ref, body) }.getOrDefault(false)) {
                failed.remove(ref)
                changed = true
            } else failed[ref] = now
        }
        if (chat.avatarHoldSound || chat.avatarNotificationSound) AvatarSounds.sync(context, refs.mapNotNull { get(context, it.name) })
        changed
    }
}
