package app.olauncher.helper

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Small JSON files from the web for project pages (Goosepipe's updates, Meowfia's cards and lab),
 * fetched only while a page shows them: kept in the app's cache folder, not fetched again within
 * [MIN_MS] unless asked (a refresh button), and asked for with the last ETag so an unchanged file
 * costs almost nothing. Nothing here runs in the background by itself.
 */
object WebCache {

    /** Not fetched again sooner than this, unless forced */
    const val MIN_MS = 2 * 60_000L

    /** What's kept for a [key]: the [text] stored (null before the first fetch) and when it was last fetched or checked */
    class Entry(val text: String?, val fetchedAt: Long)

    /** One place to try: [url], and [keep], which turns its body into the text kept (null: unusable, try the next) */
    class Source(val url: String, val keep: (String) -> String? = { it })

    /** Whether it's time to fetch again: never fetched, [minMs] gone by, or the clock went back */
    fun due(fetchedAt: Long, now: Long, minMs: Long = MIN_MS) = fetchedAt <= 0 || now - fetchedAt >= minMs || now < fetchedAt

    fun cached(context: Context, key: String): Entry {
        val text = runCatching { file(context, key).takeIf { it.exists() }?.readText() }.getOrNull()
        return Entry(text, prefs(context).getLong("$key.at", 0))
    }

    /**
     * Fetches [key] from the first of [sources] that answers with something usable, unless it was
     * fetched within [minMs] (and not [force]d); returns what's kept either way. Blocking: call it off
     * the main thread. A failure keeps the old text.
     */
    fun fetch(context: Context, key: String, sources: List<Source>, force: Boolean = false, minMs: Long = MIN_MS): Entry {
        val prefs = prefs(context)
        val now = System.currentTimeMillis()
        val old = cached(context, key)
        if (OnPhone.now) return old.also { if (it.text == null) OnPhone.nothingKept() }
        if (!force && !due(old.fetchedAt, now, minMs) && old.text != null) return old
        for (source in sources) {
            val etag = prefs.getString("$key.etag", null)?.takeIf { prefs.getString("$key.url", null) == source.url && old.text != null }
            val result = runCatching { get(source.url, etag) }.getOrNull() ?: continue
            if (result.notModified) {
                prefs.edit().putLong("$key.at", now).apply()
                return Entry(old.text, now)
            }
            val kept = runCatching { source.keep(result.body) }.getOrNull() ?: continue
            runCatching { file(context, key).apply { parentFile?.mkdirs() }.writeText(kept) }
            prefs.edit().putLong("$key.at", now).putString("$key.url", source.url).putString("$key.etag", result.etag).apply()
            return Entry(kept, now)
        }
        // Nothing answered: try again no sooner than usual
        prefs.edit().putLong("$key.at", now).apply()
        return Entry(old.text, if (old.text == null) 0 else now)
    }

    fun fetchWith(context: Context, key: String, force: Boolean = false, minMs: Long = MIN_MS, load: () -> String?): Entry {
        val prefs = prefs(context)
        val now = System.currentTimeMillis()
        val old = cached(context, key)
        if (OnPhone.now) return old.also { if (it.text == null) OnPhone.nothingKept() }
        if (!force && !due(old.fetchedAt, now, minMs) && old.text != null) return old
        val kept = runCatching { load() }.getOrNull()
        if (kept == null) {
            prefs.edit().putLong("$key.at", now).apply()
            return Entry(old.text, if (old.text == null) 0 else now)
        }
        runCatching { file(context, key).apply { parentFile?.mkdirs() }.writeText(kept) }
        prefs.edit().putLong("$key.at", now).apply()
        return Entry(kept, now)
    }

    private class Result(val body: String, val etag: String?, val notModified: Boolean)

    private fun get(url: String, etag: String?): Result? {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("Accept", "application/json")
            if (etag != null) connection.setRequestProperty("If-None-Match", etag)
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) return Result("", etag, true)
            if (code !in 200..299) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            return Result(body, connection.getHeaderField("ETag"), false)
        } finally {
            connection.disconnect()
        }
    }

    private fun file(context: Context, key: String) = File(File(context.cacheDir, "web"), "$key.json")
    private fun prefs(context: Context) = context.getSharedPreferences("web_cache", Context.MODE_PRIVATE)
}
