package app.olauncher.helper

import org.json.JSONArray
import org.json.JSONObject

class TextStore(private val most: Int = 50) {

    private class Kept(val text: String, val lasting: Boolean)

    private val kept = LinkedHashMap<String, Kept>()

    fun remember(key: String, text: String, original: String, lasting: Boolean): Boolean {
        val had = kept.remove(key)
        if (text == original) return had != null
        kept[key] = Kept(text, lasting)
        while (kept.size > most) kept.remove(kept.keys.first())
        return had?.text != text
    }

    fun take(key: String): String? = kept.remove(key)?.text

    fun forget(key: String): Boolean = kept.remove(key) != null

    fun json(): String = JSONArray().apply {
        kept.forEach { (key, k) -> if (k.lasting) put(JSONObject().put("key", key).put("text", k.text)) }
    }.toString()

    fun load(json: String) {
        val list = runCatching { JSONArray(json) }.getOrNull() ?: return
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val key = o.optString("key").takeIf { it.isNotEmpty() } ?: continue
            if (key !in kept) kept[key] = Kept(o.optString("text"), true)
        }
    }
}
