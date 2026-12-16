package app.olauncher.tama

import android.content.Context
import org.json.JSONObject

/**
 * The experiments the experimental core has (Experimental Tools › Experiments): the core reports each one's permanent id
 * and whether it's on ([TamaNative.experimentCount] and friends); names and descriptions are not in the core, they're read
 * from the experimental checkout's `resources/experiments/experiments.json`, bundled as `tama_exp/experiments.json`.
 */
object TamaExperiments {
    private const val ASSET = "tama_exp/experiments.json"

    /** One experiment as the json describes it */
    data class Info(val id: Int, val key: String, val name: String, val about: String)

    /** An experiment on the page: [info] from the json, or just its id when the json doesn't list it */
    data class Entry(val id: Int, val name: String, val about: String, val on: Boolean)

    /** The json's experiments by id; empty for text that isn't the json */
    fun parse(text: String?): Map<Int, Info> {
        if (text.isNullOrBlank()) return emptyMap()
        return runCatching {
            val array = JSONObject(text).optJSONArray("experiments") ?: return emptyMap()
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                if (!o.has("id")) return@mapNotNull null
                val id = o.getInt("id")
                Info(id, o.optString("key", ""), o.optString("name", ""), o.optString("about", ""))
            }.associateBy { it.id }
        }.getOrDefault(emptyMap())
    }

    /**
     * The page's entries: one per id the core reports, in the core's order, named from [catalog]; an id the json lacks (or
     * names blank) shows as its key, else `#id`. Ids only the json has are not shown (the core doesn't have them).
     */
    fun merge(coreIds: List<Int>, isOn: (Int) -> Boolean, catalog: Map<Int, Info>): List<Entry> = coreIds.distinct().map { id ->
        val info = catalog[id]
        val name = info?.name?.takeIf { it.isNotBlank() } ?: info?.key?.takeIf { it.isNotBlank() } ?: "#$id"
        Entry(id, name, info?.about.orEmpty(), isOn(id))
    }

    @Volatile
    private var catalog: Map<Int, Info>? = null

    private fun catalog(context: Context): Map<Int, Info> = catalog ?: parse(
        runCatching { context.assets.open(ASSET).use { String(it.readBytes(), Charsets.UTF_8) } }.getOrNull()
    ).also { catalog = it }

    /** Every experiment of the live core with its switch */
    fun list(context: Context): List<Entry> {
        val ids = (0 until TamaNative.experimentCount()).map { TamaNative.experimentId(it) }
        return merge(ids, TamaNative::experimentOn, catalog(context.applicationContext))
    }
}
