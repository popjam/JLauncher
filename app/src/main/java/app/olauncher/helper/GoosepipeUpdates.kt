package app.olauncher.helper

import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * The updates on goosepipe.com/updates, from the public progress file the site reads: each with its
 * name, tasks done of all, percent (with phases, not just tasks), the phase and step now, and when it
 * last changed. Fetched like the site does: GitHub's contents API first (current), then the raw file
 * (cached by GitHub's CDN for a few minutes).
 */
object GoosepipeUpdates {

    const val SITE = "https://goosepipe.com"
    const val API_URL = "https://api.github.com/repos/popjam/goosepipe/contents/updates.json?ref=progress"
    const val RAW_URL = "https://raw.githubusercontent.com/popjam/goosepipe/progress/updates.json"

    /** Where the file is kept in [WebCache] (the goosepipe page and the Projects list share it) */
    const val CACHE_KEY = "goosepipe_updates"

    /** Where to fetch it from, in order */
    val sources: List<WebCache.Source> get() = listOf(WebCache.Source(API_URL, ::fromApi), WebCache.Source(RAW_URL, ::fromRaw))

    class Update(
        val name: String, val done: Int, val total: Int, val percent: Int,
        val phase: String?, val step: String?, val updated: String?,
    ) {
        val finished get() = percent >= 100
    }

    /** The file's text out of a contents API answer (base64 in its `content`), or null */
    fun fromApi(body: String): String? {
        val content = JSONObject(body).optString("content").takeIf { it.isNotBlank() } ?: return null
        val text = String(java.util.Base64.getMimeDecoder().decode(content), Charsets.UTF_8)
        return text.takeIf { runCatching { JSONObject(it) }.isSuccess }
    }

    /** The file's text as it is, if it's the right shape */
    fun fromRaw(body: String): String? = body.takeIf { runCatching { JSONObject(it).getJSONArray("updates") }.isSuccess }

    /** The updates in [text], newest first as written; an unreadable file has none */
    fun parse(text: String?): List<Update> {
        val list = text?.let { runCatching { JSONObject(it).optJSONArray("updates") }.getOrNull() } ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val u = list.optJSONObject(i) ?: return@mapNotNull null
            val name = u.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val done = u.optInt("done")
            val total = u.optInt("total")
            val percent = if (u.has("percent") && !u.isNull("percent")) u.optInt("percent") else percent(done, total)
            Update(name, done, total, percent.coerceIn(0, 100), u.str("phase"), u.str("step"), u.str("updated"))
        }
    }

    /** Tasks as a percent, for files from before phases */
    fun percent(done: Int, total: Int) = if (total <= 0) 0 else (100f * done / total).roundToInt()

    private fun JSONObject.str(name: String) = if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }
}
