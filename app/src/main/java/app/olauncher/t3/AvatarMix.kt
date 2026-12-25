package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject

data class AvatarMix(val avatar: String, val text: String, val drawing: AvatarDrawing, val at: Long, val until: Long, val moods: Set<String>) {

    fun next(on: Set<String>, name: String?, now: Long): AvatarMix? {
        if (name != avatar || now < at - CLOCK_SLACK || now >= until) return null
        val lasting = on.filterNot { T3Moods.everyday(it) }.toSet()
        if (!moods.containsAll(lasting)) return null
        return if (lasting == moods) this else copy(moods = lasting)
    }

    private companion object {
        const val CLOCK_SLACK = 60_000L
    }
}

data class PictureShown(val avatar: String, val text: String, val drawing: AvatarDrawing)

data class AvatarMixes(val shown: PictureShown? = null, val on: AvatarMix? = null) {

    fun json(): JSONObject = JSONObject().apply {
        shown?.let { put("shown", JSONObject().put("avatar", it.avatar).put("text", it.text).put("drawing", it.drawing.json())) }
        on?.let {
            put("on", JSONObject().put("avatar", it.avatar).put("text", it.text).put("drawing", it.drawing.json()).put("at", it.at).put("until", it.until)
                .put("moods", JSONArray(it.moods.toList())))
        }
    }

    fun turned(moods: Set<String>, minutes: Int, now: Long): AvatarMixes {
        val s = shown ?: return this
        return copy(on = AvatarMix(s.avatar, s.text, s.drawing, now, now + minutes * 60_000L, moods.filterNot { T3Moods.everyday(it) }.toSet()))
    }

    companion object {
        fun parse(text: String?): AvatarMixes {
            val o = runCatching { JSONObject(text ?: return AvatarMixes()) }.getOrNull() ?: return AvatarMixes()
            val shown = o.optJSONObject("shown")?.let { s -> AvatarDrawing.parse(s.optJSONObject("drawing"))?.let { PictureShown(s.optString("avatar"), s.optString("text"), it) } }
            val on = o.optJSONObject("on")?.let { s ->
                val moods = s.optJSONArray("moods")
                AvatarDrawing.parse(s.optJSONObject("drawing"))?.let { drawing ->
                    AvatarMix(s.optString("avatar"), s.optString("text"), drawing, s.optLong("at"), s.optLong("until"),
                        (0 until (moods?.length() ?: 0)).map { moods!!.optString(it) }.toSet())
                }
            }
            return AvatarMixes(shown, on)
        }
    }
}

object CellChange {

    const val STEPS = 4
    const val STEP_MS = 90L

    fun pixels(from: IntArray, to: IntArray, step: Int): IntArray {
        val side = AvatarDrawing.SIZE
        return IntArray(to.size) { i -> if (((i % side) * 7 + (i / side) * 13 + (i / side) * (i % side)) % (STEPS + 1) <= step) to[i] else from[i] }
    }
}
