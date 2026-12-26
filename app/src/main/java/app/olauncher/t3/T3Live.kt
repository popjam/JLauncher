package app.olauncher.t3

import org.json.JSONObject

data class AssistantLive(val id: String, val text: String, val doing: String?) {
    val words: String get() = text.ifBlank { doing.orEmpty() }
}

sealed class T3LiveEvent {
    data class Live(val live: AssistantLive?) : T3LiveEvent()
    object Changed : T3LiveEvent()
}

object T3Live {
    const val ROW = "live"
    const val HOLD_MS = 1_500L
    const val RECHECK_MS = 10 * 60_000L
    const val STEADY_MS = 30_000L
    const val DRAW_GAP_MS = 500L
    private val GAPS = longArrayOf(2_000, 5_000, 15_000, 30_000)

    data class Kept(val live: AssistantLive, val endsAt: Long? = null)

    fun gap(drops: Int): Long = GAPS[drops.coerceIn(0, GAPS.size - 1)]

    fun drawIn(drawnAt: Long, now: Long): Long = (drawnAt + DRAW_GAP_MS - now).coerceIn(0, DRAW_GAP_MS)

    fun unsupported(status: Int): Boolean = status != 0 && status !in 502..504

    fun eventStream(contentType: String?): Boolean =
        contentType?.substringBefore(';')?.trim()?.equals("text/event-stream", ignoreCase = true) == true

    fun listsStamp(line: String): String? {
        if (!line.startsWith("data:") || "\"lists\"" !in line) return null
        return AssistantListsRules.stampOf(runCatching { JSONObject(line.substring(5).trim()) }.getOrNull())
    }

    fun parse(line: String): T3LiveEvent? {
        if (!line.startsWith("data:")) return null
        val o = runCatching { JSONObject(line.substring(5).trim()) }.getOrNull() ?: return null
        return when (o.optString("type")) {
            "changed" -> T3LiveEvent.Changed
            "live" -> {
                if (o.isNull("live")) return T3LiveEvent.Live(null)
                val live = o.optJSONObject("live") ?: return null
                val id = live.optString("id").takeIf { it.isNotEmpty() } ?: return null
                val text = if (live.isNull("text")) "" else live.optString("text")
                val doing = if (live.isNull("doing")) null else live.optString("doing").takeIf { it.isNotBlank() }
                T3LiveEvent.Live(AssistantLive(id, text, doing))
            }
            else -> null
        }
    }

    fun finished(kept: Kept?, chat: List<AssistantMessage>): String? = kept?.live?.id?.takeIf { id -> chat.any { it.id == id } }

    fun next(kept: Kept?, live: AssistantLive?, now: Long, done: Set<String> = emptySet()): Kept? = when {
        live != null && live.id in done -> kept?.takeIf { it.live.id != live.id }?.let { next(it, null, now) }
        live != null -> Kept(live)
        kept == null || kept.live.text.isBlank() -> null
        kept.endsAt != null -> kept
        else -> kept.copy(endsAt = now + HOLD_MS)
    }

    fun current(kept: Kept?, chat: List<AssistantMessage>, answeringEnded: Boolean, now: Long): Kept? {
        if (kept == null || kept.live.words.isBlank()) return kept
        if (finished(kept, chat) != null) return null
        val endsAt = kept.endsAt ?: return kept
        return if (answeringEnded || now >= endsAt) null else kept
    }
}
