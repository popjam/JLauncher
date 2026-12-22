package app.olauncher.t3

import org.json.JSONObject

data class AssistantChange(val id: String, val at: Long, val what: String, val before: String, val after: String, val undone: Boolean) {
    val line: String
        get() = when {
            before.isEmpty() && after.isEmpty() -> ""
            before.isEmpty() -> "→ $after"
            after.isEmpty() -> "$before →"
            else -> "$before → $after"
        }
}

object T3AssistantChanges {

    private fun JSONObject.words(name: String): String = if (isNull(name)) "" else opt(name)?.toString()?.trim().orEmpty()

    fun parse(body: String?): List<AssistantChange>? {
        val a = runCatching { JSONObject(body ?: return null).getJSONArray("changes") }.getOrNull() ?: return null
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.words("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val at = T3Inbox.millis(o.words("at")) ?: return@mapNotNull null
            val what = o.words("what").takeIf { it.isNotEmpty() } ?: o.words("kind")
            AssistantChange(id, at, what, o.words("before"), o.words("after"), o.words("undoneAt").isNotEmpty())
        }
    }
}
