package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject

data class T3WaitAction(val action: String, val label: String)

data class T3Wait(
    val id: String,
    val environmentId: String?,
    val machine: String,
    val offline: Boolean,
    val threadId: String?,
    val kind: String,
    val text: String,
    val short: String,
    val since: String?,
    val resetsAt: String?,
    val place: Int?,
    val tellMe: Boolean,
    val actions: List<T3WaitAction>,
)

data class T3BuildRow(
    val leaseId: String,
    val environmentId: String?,
    val work: String,
    val title: String,
    val threadId: String?,
    val place: Int,
    val since: String?,
    val actions: List<String>,
)

class T3WaitWords(
    val waiting: String,
    val usage: (String) -> String,
    val building: String,
    val nextToBuild: String,
    val waitingToBuild: (Int) -> String,
    val waitingFor: (String) -> String,
)

object T3Waits {

    private fun JSONObject.str(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

    fun parseWait(o: JSONObject?): T3Wait? {
        o ?: return null
        val id = o.str("id") ?: return null
        val actions = o.optJSONArray("actions")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { x ->
                val action = x.str("action") ?: return@mapNotNull null
                T3WaitAction(action, x.str("label") ?: defaultLabel(action))
            }
        }.orEmpty()
        return T3Wait(id, o.str("environmentId"), o.optString("machine"), o.optBoolean("offline", false), o.str("threadId"), o.optString("kind"),
            o.optString("text"), o.optString("short"), o.str("since"), o.str("resetsAt"),
            if (o.has("place") && !o.isNull("place")) o.optInt("place") else null, o.optBoolean("tellMe", false), actions)
    }

    fun parseBuild(o: JSONObject?): T3BuildRow? {
        o ?: return null
        val lease = o.str("leaseId") ?: return null
        val actions = o.optJSONArray("actions")?.let { a: JSONArray -> (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } } }.orEmpty()
        return T3BuildRow(lease, o.str("environmentId"), o.optString("work"), o.optString("title"), o.str("threadId"), o.optInt("place", 0), o.str("since"), actions)
    }

    fun defaultLabel(action: String) = when (action) {
        "move" -> "Move to the PC"
        "next" -> "Go next"
        "otherModel" -> "Use another model"
        "tellMe" -> "Tell me when it starts"
        "stop" -> "Stop waiting"
        "cancel" -> "Cancel the job"
        else -> action
    }

    fun hint(wait: T3Wait?, build: T3BuildRow?, words: T3WaitWords, clock: (String) -> String?): String? {
        if (wait != null) {
            if (wait.kind == "usage") clock(wait.resetsAt.orEmpty())?.let { return words.usage(it) }
            return wait.short.ifBlank { wait.text.ifBlank { words.waiting } }
        }
        if (build != null) return when {
            build.place <= 0 -> words.building
            build.place == 1 -> words.nextToBuild
            else -> words.waitingToBuild(build.place)
        }
        return null
    }

    fun buildActionLabel(action: String) = defaultLabel(action)

    fun cardTitle(wait: T3Wait, prefix: String): String = wait.short.ifBlank { title(wait, prefix) }

    fun detail(wait: T3Wait, title: String): String? =
        wait.text.trim().takeIf { it.isNotEmpty() && !title.contains(it, ignoreCase = true) }?.replaceFirstChar { it.uppercase() }

    fun title(wait: T3Wait, prefix: String): String {
        val text = wait.text.trim()
        if (text.isBlank()) return wait.short
        if (text.startsWith("waiting", ignoreCase = true)) return text.replaceFirstChar { it.uppercase() }
        return "$prefix $text"
    }
}
