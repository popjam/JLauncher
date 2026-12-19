package app.olauncher.helper

import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * The updates on goosepipe.com/updates, from the public progress file the site reads: each with its
 * name, what it's for, tasks done of all, percent (with phases, not just tasks), the phase and step now, and when it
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
        /** Tasks built but not yet tested (half done) */
        val built: Int = 0,
        /** The workers on it, each with what it's doing now */
        val lanes: List<Lane> = emptyList(),
        /** What the orchestrator wrote when it finished or checked in ("Finished: PC + Mac installed") */
        val healthText: String? = null,
        /** What the update is for, in a sentence or two ("Adds a separate text size for the T3 pages") */
        val summary: String? = null,
    ) {
        val finished get() = percent >= 100
    }

    /** One worker on an update: its [name], what it's doing ([step]), its [state] (working, waiting, stuck, failed, done) and when it said so */
    class Lane(val name: String, val step: String?, val state: String?, val at: String?)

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
            val lanes = u.optJSONArray("lanes")?.let { a ->
                (0 until a.length()).mapNotNull { j -> a.optJSONObject(j)?.let { l -> l.str("name")?.let { Lane(it, l.str("step"), l.str("state"), l.str("at")) } } }
            }.orEmpty()
            Update(name, done, total, percent.coerceIn(0, 100), u.str("phase"), u.str("step"), u.str("updated"), u.optInt("built"), lanes, u.str("healthText"), u.str("summary"))
        }
    }

    /** Tasks as a percent, for files from before phases */
    fun percent(done: Int, total: Int) = if (total <= 0) 0 else (100f * done / total).roundToInt()

    private fun JSONObject.str(name: String) = if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }
}
