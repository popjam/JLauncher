package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject

data class AssistantState(val name: String, val until: Long?, val why: String? = null, val phone: Boolean = false)

data class AssistantLook(val state: String, val over: Boolean, val frames: List<AssistantFace>, val ms: Long, val loops: Int)

enum class AssistantHeader { FULL, HALF, HIDDEN }

object T3AssistantLooks {

    private const val MOST_FRAMES = 4
    private const val DEFAULT_MS = 400L
    private const val LEAST_MS = 100L
    private const val MOST_MS = 10_000L
    private const val MOST_LOOPS = 100
    private const val LEAST_MESSAGES_DP = 120
    private val NEEDS_MACHINE = setOf("replying", "working")

    fun states(a: JSONArray?): List<AssistantState> {
        a ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val name = (o.opt("name") as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val raw = if (o.isNull("until")) null else o.optString("until")
            val until = if (raw == null) null else T3Inbox.millis(raw) ?: return@mapNotNull null
            AssistantState(name, until, (o.opt("why") as? String)?.takeIf { it.isNotBlank() }, o.optBoolean("phone", false))
        }
    }

    fun looks(a: JSONArray?): List<AssistantLook> {
        a ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val state = (o.opt("state") as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val frames = o.optJSONArray("frames") ?: return@mapNotNull null
            if (frames.length() !in 1..MOST_FRAMES) return@mapNotNull null
            val parsed = (0 until frames.length()).map { AssistantFace.parse(frames.optJSONObject(it)) ?: return@mapNotNull null }
            val ms = ((o.opt("ms") as? Number)?.toLong()?.takeIf { it > 0 } ?: DEFAULT_MS).coerceIn(LEAST_MS, MOST_MS)
            val loops = ((o.opt("loops") as? Number)?.toInt() ?: 1).coerceIn(0, MOST_LOOPS)
            AssistantLook(state, o.opt("over") as? Boolean ?: false, parsed, ms, loops)
        }
    }

    fun statesJson(states: List<AssistantState>) = JSONArray(states.map { s ->
        JSONObject().put("name", s.name).apply {
            s.until?.let { put("until", T3Assistant.iso(it)) }
            s.why?.let { put("why", it) }
            if (s.phone) put("phone", true)
        }
    })

    fun looksJson(looks: List<AssistantLook>) = JSONArray(looks.map { l ->
        JSONObject().put("state", l.state).put("over", l.over).put("ms", l.ms).put("loops", l.loops)
            .put("frames", JSONArray(l.frames.map { T3Assistant.faceJson(it) }))
    })

    fun current(states: List<AssistantState>, looks: List<AssistantLook>, now: Long, availability: String?): AssistantLook? {
        val away = availability == "offline" || availability == "restarting"
        val on = states.filter { (it.until == null || it.until > now) && !(away && it.name in NEEDS_MACHINE) }.map { it.name }.toSet()
        return looks.firstOrNull { it.state in on }
    }

    fun nextChangeAt(states: List<AssistantState>, now: Long): Long? = states.mapNotNull { it.until }.filter { it > now }.minOrNull()

    fun finished(step: Int, frames: Int, loops: Int): Boolean = frames < 2 || step >= frames * loops

    fun frameAt(step: Int, frames: Int, loops: Int): Int = if (finished(step, frames, loops)) 0 else step % frames

    fun showsLabel(header: AssistantHeader, avatarShown: Boolean, place: String): Boolean =
        header == AssistantHeader.FULL || !avatarShown || place == "beside"

    fun labelOverlap(label: Int, bubble: Int, face: Int): Int = minOf(label / 2, (bubble - face) / 2).coerceAtLeast(0)

    fun header(keyboard: Boolean, roomDp: Int, fullDp: Int): AssistantHeader = when {
        !keyboard -> AssistantHeader.FULL
        roomDp - fullDp / 2 >= LEAST_MESSAGES_DP -> AssistantHeader.HALF
        else -> AssistantHeader.HIDDEN
    }
}
