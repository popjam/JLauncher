package app.olauncher.helper

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Meowfia's cards and its lab's health figures, from the files goosepipe.com/meowfia publishes
 * (`data/cards.json`, `data/health.json`). The health file is large, so only a summary of it is kept
 * ([healthSummary]).
 */
object MeowfiaData {

    const val PACKAGE = "com.meowfia.app"
    const val SITE = "https://goosepipe.com/meowfia/"
    const val CARDS_URL = "https://goosepipe.com/meowfia/data/cards.json"
    const val HEALTH_URL = "https://goosepipe.com/meowfia/data/health.json"

    /**
     * A role (an animal on the Farm or Meowfia team) or a flower, with its card text and, as the site's card
     * page has them: how the simulator [reading]s it, a flower's [note] for a text table, and a role's
     * night [tiers] (empty: no night effect of its own)
     */
    class Card(
        val name: String, val flower: Boolean, val team: String?, val text: String, val group: String?,
        val reading: String? = null, val note: String? = null, val tiers: List<String> = emptyList(),
    ) {
        val meowfia get() = team.equals("Meowfia", ignoreCase = true)

        /** Its portrait in the app's assets, rendered from the site's drawings (`.dev/meowfia/portraits.mjs`) */
        val portrait get() = "meowfia/${portraitSlug(name)}.webp"
    }

    /** "angel_s_trumpet" for "Angel's Trumpet": a portrait's file name */
    fun portraitSlug(name: String) = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_')

    /** The roles, then the flowers */
    fun cards(text: String?): List<Card> {
        val json = text?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyList()
        fun list(name: String, flower: Boolean) = json.optJSONArray(name).objects().mapNotNull { c ->
            val n = c.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Card(n, flower, c.optString("team").ifBlank { null }, c.optString("text"), c.optString("group").ifBlank { null },
                c.optString("reading").ifBlank { null }, c.optString("note").ifBlank { null },
                c.optJSONArray("tiers").objects().mapNotNull { t -> t.optString("name").takeIf { it.isNotBlank() } })
        }
        return list("roles", false) + list("flowers", true)
    }

    /** Whether [text] is a cards file */
    fun isCards(text: String) = cards(text).isNotEmpty()

    /** One health measure: its [label], [value] in [unit] (% as a share, x, r or n), the band it should be in, and whether it is */
    class Measure(val label: String, val definition: String, val unit: String, val value: Double?, val lo: Double?, val hi: Double?, val met: Boolean)

    /** Every finished game's measures, over [games] games */
    class Health(val games: Int, val rounds: Int, val measures: List<Measure>) {
        val met get() = measures.count { it.met }
    }

    /** The part of a health file the page shows, as JSON (the whole file is ~2 MB): games, rounds and measures */
    fun healthSummary(text: String): String? {
        val all = JSONObject(text).optJSONObject("measures")?.optJSONObject("all") ?: return null
        val rows = all.optJSONArray("rows") ?: return null
        return JSONObject().put("n", all.optJSONObject("n") ?: JSONObject()).put("rows", rows).toString()
    }

    fun health(summary: String?): Health? {
        val json = summary?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val n = json.optJSONObject("n") ?: JSONObject()
        val measures = json.optJSONArray("rows").objects().mapNotNull { r ->
            val label = r.optString("label").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Measure(label, r.optString("definition"), r.optString("unit"), r.num("value"), r.num("lo"), r.num("hi"), r.optBoolean("met"))
        }
        if (measures.isEmpty()) return null
        return Health(n.optInt("games"), n.optInt("rounds"), measures)
    }

    /** [value] as the site shows it: 51%, 2.0×, −0.12, 1.9 */
    fun format(value: Double, unit: String): String = when (unit) {
        "%" -> "${(value * 100).roundToInt()}%"
        "x" -> String.format(Locale.US, "%.2f×", value).replace(".00×", ".0×")
        "r" -> (if (value < 0) "−" else "") + String.format(Locale.US, "%.2f", abs(value))
        else -> String.format(Locale.US, "%.1f", value)
    }

    /** Where [m] should be: "≥ 1.50×", "≤ 20%", "85%–115%" */
    fun target(m: Measure): String = when {
        m.lo != null && m.hi != null -> "${format(m.lo, m.unit)}–${format(m.hi, m.unit)}"
        m.lo != null -> "≥ ${format(m.lo, m.unit)}"
        m.hi != null -> "≤ ${format(m.hi, m.unit)}"
        else -> ""
    }

    private fun JSONObject.num(name: String): Double? = if (!has(name) || isNull(name)) null else optDouble(name).takeIf { !it.isNaN() }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
