package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject

data class AvatarFrame(val rows: List<String>, val ms: Long)

data class AvatarDrawing(val colors: List<Int>, val rows: List<String>, val hold: List<AvatarFrame> = emptyList()) {

    fun pixels(of: List<String>): IntArray = IntArray(SIZE * SIZE) { i ->
        val c = of[i / SIZE][i % SIZE]
        if (c == '.') 0 else colors[KEYS.indexOf(c)]
    }

    fun json(): JSONObject = JSONObject().put("colors", JSONArray(colors.map { "#%06X".format(it and 0xFFFFFF) })).put("rows", JSONArray(rows)).apply {
        if (hold.isNotEmpty()) put("hold", JSONArray(hold.map { JSONObject().put("rows", JSONArray(it.rows)).put("ms", it.ms) }))
    }

    companion object {
        const val SIZE = 24
        const val MOST_FRAMES = 12
        const val LEAST_MS = 50L
        const val MOST_MS = 2000L
        private const val KEYS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        private val COLOR = Regex("^#?[0-9A-Fa-f]{6}$")

        private fun rows(a: JSONArray?, colors: Int): List<String>? {
            if (a == null || a.length() != SIZE) return null
            return List(SIZE) { r ->
                val row = a.optString(r)
                if (row.length != SIZE || row.any { it != '.' && KEYS.indexOf(it) !in 0 until colors }) return null
                row
            }
        }

        fun parse(o: JSONObject?): AvatarDrawing? {
            val c = o?.optJSONArray("colors") ?: return null
            if (c.length() !in 1..KEYS.length) return null
            val colors = List(c.length()) { i ->
                val text = c.optString(i)
                if (!COLOR.matches(text)) return null
                (0xFF000000L or text.removePrefix("#").toLong(16)).toInt()
            }
            val base = rows(o.optJSONArray("rows"), colors.size) ?: return null
            val frames = o.optJSONArray("hold")
            val hold = if (frames == null || frames.length() > MOST_FRAMES) emptyList() else (0 until frames.length()).map { i ->
                val f = frames.optJSONObject(i)
                val shown = rows(f?.optJSONArray("rows"), colors.size)
                if (f == null || shown == null) null else AvatarFrame(shown, f.optLong("ms", 0L).coerceIn(LEAST_MS, MOST_MS))
            }
            return AvatarDrawing(colors, base, if (hold.any { it == null }) emptyList() else hold.filterNotNull())
        }
    }
}

data class Avatar(val name: String, val changedAt: String, val moods: Map<String, AvatarDrawing>, val ownBubble: AvatarBubble? = null,
                  val sounds: Map<String, String> = emptyMap(), val scene: String? = null) {

    val bubble: AvatarBubble by lazy { ownBubble ?: AvatarBubble.plain(drawing(T3Moods.NORMAL)?.let { it.pixels(it.rows).toList() }.orEmpty()) }

    fun drawing(mood: String): AvatarDrawing? = moods[mood] ?: moods[T3Moods.NORMAL]

    companion object {
        const val SIGNS = "signs"

        private fun sounds(o: JSONObject?): Map<String, String> =
            o?.keys()?.asSequence()?.mapNotNull { mood -> o.optJSONObject(mood)?.optString("id")?.takeIf { it.isNotEmpty() }?.let { mood to it } }?.toMap().orEmpty()

        fun parse(body: String?): Avatar? {
            val root = runCatching { JSONObject(body ?: return null) }.getOrNull() ?: return null
            val o = root.optJSONObject("avatar") ?: root
            val moods = o.optJSONObject("moods") ?: return null
            val drawings = LinkedHashMap<String, AvatarDrawing>()
            moods.keys().forEach { id -> AvatarDrawing.parse(moods.optJSONObject(id))?.let { drawings[id] = it } }
            return Avatar(o.optString("name"), o.optString("changedAt"), drawings, AvatarBubble.parse(o.optJSONObject("bubble")), sounds(o.optJSONObject("sounds")),
                o.optJSONObject("scene")?.toString())
        }
    }
}

data class AvatarRef(val name: String, val changedAt: String) {

    companion object {
        fun parse(a: JSONArray?): List<AvatarRef>? {
            a ?: return null
            return (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                AvatarRef(name, o.optString("changedAt"))
            }
        }

        fun json(refs: List<AvatarRef>) = JSONArray(refs.map { JSONObject().put("name", it.name).put("changedAt", it.changedAt) })
    }
}
