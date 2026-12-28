package app.olauncher.scene

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.zip.Inflater

class Box(val x: Int, val y: Int, val w: Int, val h: Int) {
    val right get() = x + w
    val bottom get() = y + h
    operator fun contains(at: Pair<Int, Int>) = at.first in x until right && at.second in y until bottom
}

class Pic(val x: Int, val y: Int, val w: Int, val h: Int, val cells: IntArray) {
    val box = Box(x, y, w, h)
    val empty = cells.all { it == 0 }

    fun at(i: Int, j: Int) = if (i in 0 until w && j in 0 until h) cells[j * w + i] else 0

    fun scaled(by: Float): Pic {
        if (by == 1f) return this
        val wide = Math.round(w * by).coerceAtLeast(1)
        val high = Math.round(h * by).coerceAtLeast(1)
        return Pic(x, y, wide, high, IntArray(wide * high) { at(((it % wide) / by).toInt().coerceAtMost(w - 1), ((it / wide) / by).toInt().coerceAtMost(h - 1)) })
    }

    fun flipped() = Pic(x, y, w, h, IntArray(cells.size) { cells[it / w * w + w - 1 - it % w] })
}

class SceneClock(val paper: Int, val ink: Int, val nightPaper: Int, val nightInk: Int, val datePaper: Int, val dateInk: Int)

class SceneLamp(val x: Int, val y: Int, val r: Int, val color: Int, val with: String?)

class SceneData(
    val place: String, val inside: Boolean, val back: Pic, val clock: SceneClock, val sky: Pair<Int, Int>, val from: Int, val to: Int, val workAt: Int,
    val money: List<Pic>, val screen: List<Pic>, val open: Pic, val closed: Pic, val awake: Pic, val asleep: Pic, val z: Pair<Int, Int>,
    val work: Pic, val workAlways: Boolean, val music: Pic, val alarm: Pic, val bulbs: List<Pair<Int, Int>>, val candle: Pair<Int, Int>,
    val creatureWork: Pic, val creatureNap: Pic, val creatureSad: Pic, val gift: Pic, val lights: List<SceneLamp>, val special: Pic?, val sway: Set<String>) {

    companion object {
        const val WIDTH = 240
        const val HEIGHT = 136
        const val GROUND = 124
        val CLOCK = Box(16, 20, 80, 28)
        val DATE = Box(16, 51, 80, 12)
        private const val MOST_BYTES = 220 * 1024
        private val COLOR = Regex("^#[0-9A-Fa-f]{6}$")

        private class Wrong : Exception()

        private fun color(text: String?): Int {
            if (text == null || !COLOR.matches(text)) throw Wrong()
            return (0xFF000000L or text.substring(1).toLong(16)).toInt()
        }

        private fun pic(o: JSONObject?, colors: IntArray): Pic {
            o ?: throw Wrong()
            val x = o.getInt("x")
            val y = o.getInt("y")
            val w = o.getInt("w")
            val h = o.getInt("h")
            if (w !in 1..WIDTH || h !in 1..HEIGHT || x !in 0..WIDTH || y !in 0..HEIGHT) throw Wrong()
            val bytes = ByteArray(w * h)
            val inflater = Inflater()
            try {
                inflater.setInput(Base64.getDecoder().decode(o.getString("data")))
                var at = 0
                while (at < bytes.size) {
                    val read = inflater.inflate(bytes, at, bytes.size - at)
                    if (read <= 0) throw Wrong()
                    at += read
                }
            } finally {
                inflater.end()
            }
            return Pic(x, y, w, h, IntArray(bytes.size) {
                val n = bytes[it].toInt() and 0xFF
                if (n == 0) 0 else colors.getOrNull(n - 1) ?: throw Wrong()
            })
        }

        private fun spot(o: JSONObject?) = (o ?: throw Wrong()).let { it.getInt("x") to it.getInt("y") }

        private fun <T> JSONArray?.each(of: (JSONObject) -> T): List<T> = if (this == null) emptyList() else List(length()) { of(getJSONObject(it)) }

        fun parse(text: String?): SceneData? {
            if (text == null || text.length > MOST_BYTES) return null
            return runCatching { read(JSONObject(text)) }.getOrNull()
        }

        private fun read(o: JSONObject): SceneData {
            if (o.getInt("v") != 1) throw Wrong()
            val list = o.getJSONArray("colors")
            if (list.length() !in 1..255) throw Wrong()
            val colors = IntArray(list.length()) { color(list.getString(it)) }
            fun one(from: JSONObject, name: String) = pic(from.optJSONObject(name), colors)
            val clock = o.getJSONObject("clock")
            fun ink(name: String) = color(clock.getString(name))
            val walk = o.getJSONObject("walk")
            val lock = o.getJSONObject("lock")
            val home = o.getJSONObject("home")
            val creature = o.getJSONObject("creature")
            val back = one(o, "back")
            if (back.w != WIDTH || back.h != HEIGHT) throw Wrong()
            val money = o.getJSONArray("money").each { pic(it, colors) }
            val screen = o.getJSONArray("screen").each { pic(it, colors) }
            val bulbs = o.getJSONArray("bulbs").each { spot(it) }
            if (money.isEmpty() || screen.isEmpty() || bulbs.isEmpty()) throw Wrong()
            val from = walk.getInt("from").coerceIn(12, WIDTH - 12)
            val to = walk.getInt("to").coerceIn(from, WIDTH - 12)
            return SceneData(o.optString("place"), o.optBoolean("inside"), back, SceneClock(ink("paper"), ink("ink"), ink("nightPaper"), ink("nightInk"), ink("datePaper"), ink("dateInk")),
                spot(o.getJSONObject("sky")), from, to, walk.getInt("work").coerceIn(from, to), money, screen, one(lock, "open"), one(lock, "closed"),
                one(home, "awake"), one(home, "asleep"), spot(home.getJSONObject("z")), one(o, "work"), o.optBoolean("workAlways"), one(o, "music"), one(o, "alarm"),
                bulbs, spot(o.getJSONObject("candle")), one(creature, "work"), one(creature, "nap"), one(creature, "sad"), one(o, "gift"),
                o.optJSONArray("lights").each { SceneLamp(it.getInt("x"), it.getInt("y"), it.getInt("r").coerceIn(4, 160), color(it.getString("color")), it.optString("with").ifEmpty { null }) },
                o.optJSONObject("special")?.let { pic(it, colors) }, o.optJSONArray("sway")?.let { a -> List(a.length()) { a.optString(it) }.toSet() }.orEmpty())
        }
    }
}
