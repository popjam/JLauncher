package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

class BubbleFrame(val width: Int, val height: Int, val cells: IntArray, val across: IntRange, val down: IntRange) {
    fun at(x: Int, y: Int) = cells[y * width + x]
}

data class Insets(val left: Int, val top: Int, val right: Int, val bottom: Int)

class AvatarBubble(val text: Int, val fill: Int, val tail: List<Int>, val frame: BubbleFrame? = null) {

    val layers: List<Int> = if (tail.lastOrNull() == fill) tail else tail + fill

    val accent: Int = (frame?.let { f -> f.cells.filter { it != 0 }.distinct() }.orEmpty() + tail)
        .filter { it != fill && it != text && BubbleColors.contrast(it, fill) >= 4.5 }
        .maxByOrNull { BubbleColors.strength(it) } ?: text

    val insets: Insets = frame?.let { inner(it) } ?: Insets(layers.size - 1, layers.size - 1, layers.size - 1, layers.size - 1)

    private fun inner(f: BubbleFrame): Insets {
        fun run(from: Int, step: Int, size: Int, clear: (Int) -> Boolean): Int {
            var at = from
            while (at + step in 0 until size && clear(at + step)) at += step
            return at
        }
        val column = { x: Int -> f.down.all { y -> f.at(x, y) == fill } }
        val line = { y: Int -> f.across.all { x -> f.at(x, y) == fill } }
        return Insets(run(f.across.first, -1, f.width, column), run(f.down.first, -1, f.height, line),
            f.width - 1 - run(f.across.last, 1, f.width, column), f.height - 1 - run(f.down.last, 1, f.height, line))
    }

    companion object {
        private const val KEYS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        private val COLOR = Regex("^#[0-9A-Fa-f]{6}$")

        private fun color(text: String?): Int? = text?.takeIf { COLOR.matches(it) }?.let { (0xFF000000L or it.substring(1).toLong(16)).toInt() }

        private fun colors(a: JSONArray?): List<Int>? = a?.let { list -> List(list.length()) { color(list.optString(it)) ?: return null } }

        private fun span(a: JSONArray?, size: Int): IntRange? {
            if (a == null || a.length() != 2) return null
            val range = a.optInt(0, -1)..a.optInt(1, -1)
            return range.takeIf { it.first >= 1 && it.last >= it.first && it.last <= size - 2 }
        }

        private fun frame(o: JSONObject?): BubbleFrame? {
            val colors = colors(o?.optJSONArray("colors")) ?: return null
            val rows = o?.optJSONArray("rows")?.let { a -> List(a.length()) { a.optString(it) } } ?: return null
            val width = rows.firstOrNull()?.length ?: return null
            if (rows.size !in 3..40 || width !in 3..40 || rows.any { r -> r.length != width || r.any { it != '.' && KEYS.indexOf(it) !in colors.indices } }) return null
            val across = span(o.optJSONArray("across"), width) ?: return null
            val down = span(o.optJSONArray("down"), rows.size) ?: return null
            return BubbleFrame(width, rows.size, IntArray(width * rows.size) { i ->
                rows[i / width][i % width].let { if (it == '.') 0 else colors[KEYS.indexOf(it)] }
            }, across, down)
        }

        fun parse(o: JSONObject?): AvatarBubble? {
            val text = color(o?.optString("text")) ?: return null
            val fill = color(o?.optString("fill")) ?: return null
            val tail = colors(o?.optJSONArray("tail"))?.takeIf { it.size in 1..4 } ?: return null
            return AvatarBubble(text, fill, tail, frame(o?.optJSONObject("frame")))
        }

        fun plain(colors: List<Int>): AvatarBubble {
            val seen = colors.filter { it ushr 24 == 0xFF && BubbleColors.contrast(it, BubbleColors.BLACK) >= 2.5 }
            val edge = seen.groupingBy { it }.eachCount().maxByOrNull { (c, n) -> n * (1 + 3 * BubbleColors.strength(c)) }?.key ?: BubbleColors.AMBER
            return AvatarBubble(BubbleColors.mix(edge, BubbleColors.BLACK, 0.85f), BubbleColors.mix(edge, BubbleColors.WHITE, 0.85f), listOf(edge))
        }
    }
}

object BubbleColors {
    const val BLACK = 0xFF000000.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val AMBER = 0xFFFFB300.toInt()

    private fun part(c: Int, shift: Int) = c ushr shift and 0xFF

    private fun light(c: Int): Double {
        fun channel(shift: Int) = (part(c, shift) / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    fun contrast(a: Int, b: Int): Double = (max(light(a), light(b)) + 0.05) / (min(light(a), light(b)) + 0.05)

    fun strength(c: Int): Float {
        val all = listOf(part(c, 16), part(c, 8), part(c, 0))
        val most = all.max()
        return if (most == 0) 0f else (most - all.min()) / 255f
    }

    fun mix(a: Int, b: Int, share: Float): Int {
        fun one(shift: Int) = (part(a, shift) * (1 - share) + part(b, shift) * share).roundToInt() shl shift
        return BLACK or one(16) or one(8) or one(0)
    }
}

class Cells(val width: Int, val height: Int, val pixels: IntArray = IntArray(width * height)) {
    fun set(x: Int, y: Int, color: Int) {
        if (x in 0 until width && y in 0 until height) pixels[y * width + x] = color
    }

    fun get(x: Int, y: Int) = if (x in 0 until width && y in 0 until height) pixels[y * width + x] else 0
}

data class Cell(val x: Int, val y: Int)

data class CellBox(val left: Int, val top: Int, val width: Int, val height: Int) {
    val right get() = left + width
    val bottom get() = top + height
    fun contains(x: Int, y: Int) = x in left until right && y in top until bottom
}

data class BubbleChoice(val text: String, val reply: String)

data class BubbleLine(val id: String, val avatar: String, val kind: String, val text: String, val answer: String? = null, val choices: List<BubbleChoice> = emptyList(),
                      val source: String? = null, val until: Long? = null, val once: Boolean = false, val item: String? = null,
                      val picture: AvatarDrawing? = null, val long: Boolean = false) {

    val outdated: Boolean get() = kind == PUZZLE && !long

    fun fresh(now: Long) = until == null || now < until

    fun json(): JSONObject = JSONObject().put("id", id).put("avatar", avatar).put("kind", kind).put("text", text).apply {
        answer?.let { put("answer", it) }
        source?.let { put("source", it) }
        until?.let { put("until", Instant.ofEpochMilli(it).toString()) }
        if (once) put("once", true)
        if (long) put("long", true)
        item?.let { put("item", it) }
        picture?.let { put("picture", it.json()) }
        if (choices.isNotEmpty()) put("choices", JSONArray(choices.map { JSONObject().put("text", it.text).put("reply", it.reply) }))
    }

    companion object {
        const val PUZZLE = "puzzle"

        private fun words(o: JSONObject, name: String) = if (o.isNull(name)) "" else o.optString(name).split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

        fun parse(o: JSONObject?): BubbleLine? {
            o ?: return null
            val text = words(o, "text")
            val avatar = words(o, "avatar")
            if (text.isEmpty() || avatar.isEmpty()) return null
            val choices = o.optJSONArray("choices")?.let { a ->
                (0 until a.length()).mapNotNull { i ->
                    a.optJSONObject(i)?.let { c -> BubbleChoice(words(c, "text"), words(c, "reply")).takeIf { it.text.isNotEmpty() && it.reply.isNotEmpty() } }
                }
            }.orEmpty()
            return BubbleLine(o.optString("id"), avatar, o.optString("kind"), text, words(o, "answer").takeIf { it.isNotEmpty() }, if (choices.size == 2) choices else emptyList(),
                words(o, "source").takeIf { it.isNotEmpty() }, runCatching { Instant.parse(words(o, "until")).toEpochMilli() }.getOrNull(), o.optBoolean("once"), words(o, "item").takeIf { it.isNotEmpty() },
                AvatarDrawing.parse(o.optJSONObject("picture")), o.optBoolean("long"))
        }
    }
}

class BubbleLayout private constructor(val bubble: AvatarBubble, val line: BubbleLine?, val width: Int, val height: Int, private val textX: Int, private val textY: Int,
                                       val lines: List<String>, private val moreY: Int, private val answer: List<String>, private val replies: List<List<String>>,
                                       val choices: List<Pair<CellBox, List<String>>>, val split: Boolean, val picture: CellBox? = null, private val parts: Parts? = null, val window: Int? = null) {

    val unseen: Int get() = window?.let { max(0, lines.size + 1 + answer.size - it) } ?: 0

    fun at(stage: BubbleTalk.Stage, picked: Int): BubbleLayout = parts?.layout(stage, picked) ?: this

    private fun typeOn(cells: Cells, x: Int, y: Int, text: List<String>, count: Int, color: Int) {
        var left = count
        text.forEachIndexed { k, row ->
            if (left > 0) BubbleFont.draw(row.take(left), x + if (picture == null) textX else picture.left + (picture.width - BubbleFont.width(row)) / 2, y + k * BubbleFont.LINE) { a, b -> cells.set(a, b, color) }
            left = if (left == Int.MAX_VALUE) left else left - row.length - 1
        }
    }

    private fun typedOf(rows: List<String>, count: Int): List<String> {
        var left = count
        return rows.map { row -> row.take(max(0, left)).also { left -= min(left, row.length + 1) } }
    }

    fun rows(talk: BubbleTalk): List<Pair<String, Int>> {
        val count = if (talk.still) Int.MAX_VALUE else talk.count
        val told = talk.stage == BubbleTalk.Stage.ANSWER
        val asked = typedOf(lines, if (told) Int.MAX_VALUE else count).map { it to bubble.text }
        return if (told) asked + ("" to bubble.text) + typedOf(answer, count).map { it to bubble.accent } else asked
    }

    private fun last(talk: BubbleTalk) = window?.let { max(0, rows(talk).size - it) } ?: 0

    fun scrolled(top: Int, talk: BubbleTalk): Int = top.coerceIn(0, last(talk))

    fun followed(top: Int, talk: BubbleTalk): Int {
        val seen = window ?: return 0
        val told = talk.stage == BubbleTalk.Stage.ANSWER
        return scrolled(when {
            !talk.still -> max(top, rows(talk).indexOfLast { it.first.isNotEmpty() } - seen + 1)
            told -> max(top, min(last(talk), lines.size + 1))
            else -> top
        }, talk)
    }

    private fun windowed(cells: Cells, x: Int, y: Int, talk: BubbleTalk, seen: Int, top: Int) {
        val rows = rows(talk)
        for (k in 0 until min(seen, rows.size - top)) {
            val (row, color) = rows[top + k]
            BubbleFont.draw(row, x + textX, y + textY + k * BubbleFont.LINE) { a, b -> cells.set(a, b, color) }
        }
        val room = high(seen)
        val thumb = max(6, room * seen / rows.size)
        val from = if (last(talk) == 0) 0 else (room - thumb) * top / last(talk)
        for (j in from until from + thumb) for (i in 0..1) cells.set(x + width - bubble.insets.right - BAR + i, y + textY + j, bubble.accent)
    }

    fun words(cells: Cells, x: Int, y: Int, talk: BubbleTalk, top: Int = 0) {
        window?.let { return windowed(cells, x, y, talk, it, scrolled(top, talk)) }
        val count = if (talk.still) Int.MAX_VALUE else talk.count
        typeOn(cells, x, y + textY, lines, if (talk.stage == BubbleTalk.Stage.TEXT) count else Int.MAX_VALUE, bubble.text)
        when (talk.stage) {
            BubbleTalk.Stage.TEXT -> Unit
            BubbleTalk.Stage.ANSWER -> typeOn(cells, x, y + moreY, answer, count, bubble.accent)
            BubbleTalk.Stage.REPLY -> typeOn(cells, x, y + moreY, replies[talk.picked], count, bubble.text)
            BubbleTalk.Stage.CHOICES -> choices.forEach { (box, rows) ->
                for (i in 0 until box.width) for (j in 0 until box.height) {
                    val edgeX = i == 0 || i == box.width - 1
                    val edgeY = j == 0 || j == box.height - 1
                    if (edgeX != edgeY) cells.set(x + box.left + i, y + box.top + j, bubble.accent)
                }
                rows.forEachIndexed { k, row ->
                    BubbleFont.draw(row, x + box.left + CHOICE_PAD, y + box.top + CHOICE_PAD + k * BubbleFont.LINE) { a, b -> cells.set(a, b, bubble.text) }
                }
            }
        }
    }

    fun arrow(cells: Cells, x: Int, y: Int) {
        val left = x + width - bubble.insets.right - 7 - if (window == null) 0 else BAR
        val top = y + height - bubble.insets.bottom - 4
        for (j in 0..2) for (i in j until 5 - j) cells.set(left + i, top + j, bubble.accent)
    }

    fun dots(cells: Cells, x: Int, y: Int, bright: Int) {
        val middle = y + (height + bubble.insets.top - bubble.insets.bottom) / 2 - 1
        val from = x + (width + bubble.insets.left - bubble.insets.right) / 2 - 7
        for (k in 0..2) for (i in 0..1) for (j in 0..1)
            cells.set(from + k * 6 + i, middle + j, if (k == bright) bubble.text else BubbleColors.mix(bubble.text, bubble.fill, 0.6f))
    }

    companion object {
        const val PAD = 4
        const val PICTURE = 32
        private const val GAP = 4
        private const val CHOICE_PAD = 4
        private const val DOTS_WIDE = 18
        private const val LEAST_WIDE = 24
        private const val LEAST_ROWS = 4
        private const val BAR = 3
        private const val BAR_GAP = 2

        private fun aside(line: BubbleLine) = if (line.long) BAR_GAP else 0

        private fun high(lines: Int) = if (lines == 0) 0 else (lines - 1) * BubbleFont.LINE + BubbleFont.DEEP

        private fun wide(lines: List<String>) = lines.maxOfOrNull { BubbleFont.width(it) } ?: 0

        private fun fitted(bubble: AvatarBubble, wide: Int, high: Int): Pair<Int, Int> {
            val frame = bubble.frame ?: return wide to high
            fun whole(size: Int, need: Int, span: IntRange): Int {
                val run = span.last - span.first + 1
                val fixed = size - run
                return fixed + run * max(1, (max(0, need - fixed) + run - 1) / run)
            }
            return whole(frame.width, wide, frame.across) to whole(frame.height, high, frame.down)
        }

        fun of(bubble: AvatarBubble, line: BubbleLine, most: Int, tall: Int = Int.MAX_VALUE): BubbleLayout =
            Parts(bubble, line, max(most - bubble.insets.left - bubble.insets.right - 2 * PAD - aside(line), 20), if (line.long) tall else Int.MAX_VALUE).layout(null, 0)

        fun waiting(bubble: AvatarBubble): BubbleLayout {
            val i = bubble.insets
            val (width, height) = fitted(bubble, DOTS_WIDE + i.left + i.right + 2 * PAD, BubbleFont.DEEP + i.top + i.bottom + PAD)
            return BubbleLayout(bubble, null, width, height, 0, 0, emptyList(), 0, emptyList(), emptyList(), emptyList(), false)
        }
    }

    private class Parts(val bubble: AvatarBubble, val line: BubbleLine, val room: Int, val tall: Int) {
        val i = bubble.insets
        val lines = BubbleFont.wrap(line.text, room)
        val answer = line.answer?.let { BubbleFont.wrap(it, room) }.orEmpty()
        val replies = line.choices.map { BubbleFont.wrap(it.reply, room) }
        val options = line.choices.map { BubbleFont.wrap(it.text, room - 2 * CHOICE_PAD) }
        val picks = options.map { high(it.size) - (BubbleFont.DEEP - BubbleFont.CAPS) + 2 * CHOICE_PAD }
        val above = if (line.picture == null) 0 else PICTURE + GAP
        val split = BubbleFont.splits(line.text, room) || BubbleFont.splits(line.answer.orEmpty(), room) ||
            line.choices.any { BubbleFont.splits(it.reply, room) || BubbleFont.splits(it.text, room - 2 * CHOICE_PAD) }

        val stages = listOf(BubbleTalk.Stage.TEXT to 0) + (if (answer.isEmpty()) emptyList() else listOf(BubbleTalk.Stage.ANSWER to 0)) +
            (if (options.isEmpty()) emptyList() else listOf(BubbleTalk.Stage.CHOICES to 0) + replies.indices.map { BubbleTalk.Stage.REPLY to it })

        fun moreHigh(stage: BubbleTalk.Stage?, picked: Int): Int = when (stage) {
            null -> stages.maxOf { moreHigh(it.first, it.second) }
            BubbleTalk.Stage.TEXT -> 0
            BubbleTalk.Stage.ANSWER -> high(answer.size)
            BubbleTalk.Stage.CHOICES -> picks.sum() + GAP - 1
            BubbleTalk.Stage.REPLY -> high(replies[picked].size)
        }

        fun moreWide(stage: BubbleTalk.Stage?, picked: Int): Int = when (stage) {
            null -> stages.maxOf { moreWide(it.first, it.second) }
            BubbleTalk.Stage.TEXT -> 0
            BubbleTalk.Stage.ANSWER -> wide(answer)
            BubbleTalk.Stage.CHOICES -> options.maxOf { wide(it) } + 2 * CHOICE_PAD
            BubbleTalk.Stage.REPLY -> wide(replies[picked])
        }

        fun content(more: Int) = above + high(lines.size) + if (more == 0) 0 else GAP + more

        fun edged(stage: BubbleTalk.Stage?, picked: Int, high: Int): Pair<Int, Int> {
            val inner = max(max(wide(lines), moreWide(stage, picked)), if (line.picture == null) 0 else PICTURE)
            return fitted(bubble, max(LEAST_WIDE, inner + aside(line) + i.left + i.right + 2 * PAD), high + i.top + i.bottom + 2 * PAD)
        }

        fun window(stage: BubbleTalk.Stage?, picked: Int): Int? {
            if (edged(stage, picked, content(moreHigh(stage, picked))).second <= tall) return null
            val all = lines.size + if (stage == BubbleTalk.Stage.TEXT) 0 else 1 + answer.size
            return (all downTo LEAST_ROWS).firstOrNull { edged(stage, picked, high(it)).second <= tall } ?: LEAST_ROWS
        }

        fun inside(stage: BubbleTalk.Stage?, picked: Int) = window(stage, picked)?.let { high(it) } ?: content(moreHigh(stage, picked))

        fun size(stage: BubbleTalk.Stage?, picked: Int) = edged(stage, picked, inside(stage, picked))

        val lead = stages.minOf { (stage, picked) -> (size(stage, picked).second - i.top - i.bottom - 2 * PAD - inside(stage, picked)) / 2 }

        fun layout(stage: BubbleTalk.Stage?, picked: Int): BubbleLayout {
            val (width, height) = size(stage, picked)
            val textX = i.left + PAD
            val from = i.top + PAD + lead
            val textY = from + above
            val moreY = textY + high(lines.size) + GAP
            var y = moreY
            val boxes = options.mapIndexed { k, rows -> (CellBox(textX, y, width - i.left - i.right - 2 * PAD, picks[k]) to rows).also { y += picks[k] + GAP - 1 } }
            return BubbleLayout(bubble, line, width, height, textX, textY, lines, moreY, answer, replies, boxes, split,
                if (line.picture == null) null else CellBox(i.left + (width - i.left - i.right - PICTURE) / 2, from, PICTURE, PICTURE), this, window(stage, picked))
        }
    }
}

object BubbleShape {

    enum class Side { TOP, BOTTOM, LEFT, RIGHT }

    data class Tail(val side: Side, val tip: Cell, val base: Int)

    class Drawn(val cells: Cells, val left: Int, val top: Int)

    private const val CUT = 2

    fun half(length: Int) = (3 + length / 4).coerceIn(4, 7)

    private fun inBox(x: Int, y: Int, w: Int, h: Int): Boolean {
        if (x !in 0 until w || y !in 0 until h) return false
        return min(x, w - 1 - x) + min(y, h - 1 - y) >= CUT
    }

    private fun source(at: Int, size: Int, whole: Int, span: IntRange): Int {
        val run = span.last - span.first + 1
        val after = whole - span.last - 1
        return when {
            at < span.first -> at
            at >= size - after -> whole - (size - at)
            else -> span.first + (at - span.first) % run
        }
    }

    private fun inside(points: List<Pair<Double, Double>>, x: Double, y: Double): Boolean {
        var hit = false
        for (k in points.indices) {
            val (ax, ay) = points[k]
            val (bx, by) = points[(k + 1) % points.size]
            if ((ay > y) != (by > y) && x < (bx - ax) * (y - ay) / (by - ay) + ax) hit = !hit
        }
        return hit
    }

    fun draw(bubble: AvatarBubble, width: Int, height: Int, tail: Tail?): Drawn {
        val left = min(0, (tail?.tip?.x ?: 0) - 1)
        val top = min(0, (tail?.tip?.y ?: 0) - 1)
        val right = max(width, (tail?.tip?.x ?: 0) + 2)
        val bottom = max(height, (tail?.tip?.y ?: 0) + 2)
        val out = Cells(right - left, bottom - top)
        val frame = bubble.frame
        fun body(x: Int, y: Int): Int = when {
            x !in 0 until width || y !in 0 until height -> 0
            frame != null -> frame.at(source(x, width, frame.width, frame.across), source(y, height, frame.height, frame.down))
            inBox(x, y, width, height) -> bubble.fill
            else -> 0
        }
        val through = bubble.layers.size == bubble.tail.size
        val i = bubble.insets
        val part = BooleanArray(out.width * out.height)
        if (tail != null) {
            val deep = if (frame != null && !through) 1 else when (tail.side) {
                Side.TOP -> i.top
                Side.BOTTOM -> i.bottom
                Side.LEFT -> i.left
                Side.RIGHT -> i.right
            }
            val length = when (tail.side) {
                Side.TOP -> -tail.tip.y
                Side.BOTTOM -> tail.tip.y - height + 1
                Side.LEFT -> -tail.tip.x
                Side.RIGHT -> tail.tip.x - width + 1
            }
            val half = half(length)
            val tx = tail.tip.x + 0.5
            val ty = tail.tip.y + 0.5
            val a = tail.base - half + 0.0
            val b = tail.base + half + 0.0
            val points = when (tail.side) {
                Side.TOP -> listOf(tx - 0.5 to ty - 0.5, tx + 0.5 to ty - 0.5, b to deep + 0.0, a to deep + 0.0)
                Side.BOTTOM -> listOf(tx - 0.5 to ty + 0.5, tx + 0.5 to ty + 0.5, b to height - deep + 0.0, a to height - deep + 0.0)
                Side.LEFT -> listOf(tx - 0.5 to ty - 0.5, tx - 0.5 to ty + 0.5, deep + 0.0 to b, deep + 0.0 to a)
                Side.RIGHT -> listOf(tx + 0.5 to ty - 0.5, tx + 0.5 to ty + 0.5, width - deep + 0.0 to b, width - deep + 0.0 to a)
            }
            for (y in top until bottom) for (x in left until right) if (inside(points, x + 0.5, y + 0.5)) part[(y - top) * out.width + x - left] = true
        }
        val union = BooleanArray(part.size) { part[it] || body(it % out.width + left, it / out.width + top) != 0 }
        val depth = IntArray(union.size)
        var kept = union
        for (d in 1 until bubble.layers.size) {
            val before = kept
            kept = BooleanArray(before.size) { at ->
                val x = at % out.width
                val y = at / out.width
                before[at] && x > 0 && y > 0 && x < out.width - 1 && y < out.height - 1 && (-1..1).all { r -> val row = at + r * out.width; before[row - 1] && before[row] && before[row + 1] }
            }
            kept.forEachIndexed { at, on -> if (on) depth[at] = d }
        }
        for (at in part.indices) {
            if (!union[at]) continue
            out.pixels[at] = if (part[at] || frame == null) bubble.layers[depth[at]] else body(at % out.width + left, at / out.width + top)
        }
        return Drawn(out, left, top)
    }
}

object BubbleSpot {

    data class Page(val width: Int, val height: Int, val top: Int, val bottom: Int, val edge: Int)

    data class Around(val face: CellBox, val name: CellBox? = null, val clear: List<CellBox> = emptyList(), val brief: List<CellBox> = emptyList(), val above: Boolean = false)

    class Fit(val layout: BubbleLayout, val box: CellBox, val tail: BubbleShape.Tail)

    data class Spot(val box: CellBox, val side: BubbleShape.Side, val overlap: Int, val layout: BubbleLayout, val tail: BubbleShape.Tail) {

        private fun slide(size: Int, whole: Int) = (tail.base - size + min(TAIL_EDGE, size / 2)).coerceIn(0, whole - size)

        fun at(stage: BubbleTalk.Stage, picked: Int): Fit {
            val now = layout.at(stage, picked)
            val upright = side == BubbleShape.Side.TOP || side == BubbleShape.Side.BOTTOM
            val x = when (side) {
                BubbleShape.Side.LEFT -> 0
                BubbleShape.Side.RIGHT -> layout.width - now.width
                else -> slide(now.width, layout.width)
            }
            val y = when (side) {
                BubbleShape.Side.TOP -> 0
                BubbleShape.Side.BOTTOM -> layout.height - now.height
                else -> slide(now.height, layout.height)
            }
            return Fit(now, CellBox(box.left + x, box.top + y, now.width, now.height), BubbleShape.Tail(side, Cell(tail.tip.x - x, tail.tip.y - y), tail.base - if (upright) x else y))
        }
    }

    private const val FAR = 6
    private const val MARGIN = 2
    private const val NAME_GAP = 3
    private const val TAIL_EDGE = 14
    private const val ABOVE = 60
    private const val BESIDE = 500
    private const val UNSEEN = 400

    private fun over(a: CellBox, b: CellBox): Int = max(0, min(a.right, b.right) - max(a.left, b.left)) * max(0, min(a.bottom, b.bottom) - max(a.top, b.top))

    private fun near(a: CellBox, b: CellBox): Int =
        max(0, max(b.left - a.right, a.left - b.right)) + max(0, max(b.top - a.bottom, a.top - b.bottom))

    private fun wider(b: CellBox) = CellBox(b.left - MARGIN, b.top - MARGIN, b.width + 2 * MARGIN, b.height + 2 * MARGIN)

    private fun under(around: Around, gap: Int): Int {
        val (face, name) = around.face to around.name
        return if (name != null && name.bottom + NAME_GAP > face.bottom + gap && name.top >= face.top) name.bottom + NAME_GAP else face.bottom + gap
    }

    fun tall(page: Page, around: Around, gap: Int): Int = max(page.bottom - under(around, gap), around.face.top - gap - page.top)

    fun find(page: Page, around: Around, layouts: List<BubbleLayout>, gap: Int): Spot {
        val face = around.face
        val name = around.name
        val clear = (around.clear + listOfNotNull(name)).map { wider(it) }
        val under = under(around, gap)
        val centre = face.left + face.width / 2
        val middle = face.top + face.height / 2
        var best: Spot? = null
        var bestScore = Int.MAX_VALUE
        layouts.filter { !it.split }.ifEmpty { layouts }.distinctBy { it.width to it.height }.forEach { layout ->
            val w = layout.width
            val h = layout.height
            val lefts = (0..8).map { page.edge + (page.width - 2 * page.edge - w) * it / 8 } + (centre - w / 2)
            val spots = ArrayList<Pair<BubbleShape.Side, CellBox>>()
            lefts.forEach { l ->
                val left = l.coerceIn(min(page.edge, page.width - w), max(page.edge, page.width - page.edge - w))
                for (step in 0..FAR) {
                    spots += BubbleShape.Side.TOP to CellBox(left, under + step * 5, w, h)
                    spots += BubbleShape.Side.BOTTOM to CellBox(left, face.top - gap - step * 5 - h, w, h)
                }
            }
            for (step in 0..FAR) listOf(0, -h / 2, h / 4 - h, -h / 4, 8 - h).forEach { up ->
                spots += BubbleShape.Side.LEFT to CellBox(face.right + gap + step * 3, middle + up, w, h)
                spots += BubbleShape.Side.RIGHT to CellBox(face.left - gap - step * 3 - w, middle + up, w, h)
            }
            spots.forEach { (side, box) ->
                val out = w * h - over(box, CellBox(page.edge, page.top, page.width - 2 * page.edge, page.bottom - page.top))
                val hidden = clear.sumOf { over(box, it) }
                val aside = when (side) {
                    BubbleShape.Side.TOP -> (if (around.above) ABOVE else 0) + abs(centre - (box.left + w / 2)) / 8
                    BubbleShape.Side.BOTTOM -> (if (around.above) 0 else ABOVE) + abs(centre - (box.left + w / 2)) / 8
                    else -> BESIDE
                }
                val score = out * 40 + over(box, face) * 60 + hidden * 8 + around.brief.sumOf { over(box, it) } / 8 + near(box, face) * 6 + aside + h * 3 + max(0, h * 5 / 4 - w) * 6 + layout.unseen * UNSEEN
                if (score >= bestScore) return@forEach
                val (tail, covered) = tail(box, side, around)
                val whole = score + covered * 8 + flat(box, side, tail) * 20
                if (whole >= bestScore) return@forEach
                bestScore = whole
                best = Spot(box, side, hidden, layout, tail)
            }
        }
        return best!!
    }

    fun flat(box: CellBox, side: BubbleShape.Side, tail: BubbleShape.Tail): Int {
        val (lean, length) = when (side) {
            BubbleShape.Side.TOP -> tail.tip.x - tail.base to -tail.tip.y
            BubbleShape.Side.BOTTOM -> tail.tip.x - tail.base to tail.tip.y - box.height
            BubbleShape.Side.LEFT -> tail.tip.y - tail.base to -tail.tip.x
            BubbleShape.Side.RIGHT -> tail.tip.y - tail.base to tail.tip.x - box.width
        }
        return max(0, abs(lean) - 2 * max(1, length))
    }

    private fun covered(box: CellBox, side: BubbleShape.Side, tail: BubbleShape.Tail, over: CellBox): Int {
        val upright = side == BubbleShape.Side.TOP || side == BubbleShape.Side.BOTTOM
        val tipAlong = if (upright) tail.tip.x + box.left else tail.tip.y + box.top
        val tipAway = if (upright) tail.tip.y + box.top else tail.tip.x + box.left
        val base = tail.base + if (upright) box.left else box.top
        val edge = when (side) {
            BubbleShape.Side.TOP -> box.top
            BubbleShape.Side.BOTTOM -> box.bottom
            BubbleShape.Side.LEFT -> box.left
            BubbleShape.Side.RIGHT -> box.right
        }
        val from = if (upright) over.top else over.left
        val to = if (upright) over.bottom else over.right
        val low = if (upright) over.left else over.top
        val high = if (upright) over.right else over.bottom
        val length = abs(edge - tipAway)
        val half = BubbleShape.half(length)
        var sum = 0
        for (at in max(from, min(edge, tipAway)) until min(to, max(edge, tipAway))) {
            val share = abs(at - tipAway) / max(1, length).toFloat()
            val mid = tipAlong + (base - tipAlong) * share
            sum += max(0f, min(high.toFloat(), mid + half * share + 1) - max(low.toFloat(), mid - half * share - 1)).roundToInt()
        }
        return sum
    }

    private fun tail(box: CellBox, side: BubbleShape.Side, around: Around): Pair<BubbleShape.Tail, Int> {
        val face = around.face
        val name = around.name
        val upright = side == BubbleShape.Side.TOP || side == BubbleShape.Side.BOTTOM
        val under = side == BubbleShape.Side.TOP
        val size = if (upright) box.width else box.height
        val least = min(TAIL_EDGE, size / 2)
        val most = max(size - TAIL_EDGE, size / 2)
        val tips = if (upright) {
            val x = (box.left + box.width / 2).coerceIn(face.left + face.width / 4, face.right - face.width / 4)
            val between = name != null && (if (under) name.top >= face.top + face.height / 2 && name.top < box.top else name.bottom <= face.top + face.height / 2 && name.bottom > box.top)
            val y = when {
                !between -> if (under) face.bottom else face.top - 1
                under -> min(face.bottom, name!!.top) - 1
                else -> max(face.top, name!!.bottom)
            }
            val at = if (between) listOf(min(name!!.left - 3, face.left + face.width / 4), max(name.right + 2, face.right - face.width / 4)) else listOf(x)
            at.map { Cell(it.coerceIn(box.left - 30, box.right + 30) - box.left, y - box.top) }
        } else {
            val y = (box.top + box.height / 2).coerceIn(face.top + face.height / 4, face.bottom - face.height / 4)
            listOf(Cell((if (side == BubbleShape.Side.LEFT) face.right else face.left - 1) - box.left, y - box.top))
        }
        val keep = around.clear + around.brief + listOfNotNull(name)
        return tips.flatMap { tip ->
            val straight = (if (upright) tip.x else tip.y).coerceIn(least, most)
            (listOf(straight) + (least..most step 6)).distinct().map { BubbleShape.Tail(side, tip, it) }
        }.map { tail ->
            val lean = abs(tail.base - if (upright) tail.tip.x else tail.tip.y)
            val middle = abs(tail.tip.x + box.left - box.left - box.width / 2)
            Triple(tail, keep.sumOf { covered(box, side, tail, it) }, lean + if (upright) middle / 4 else 0)
        }.minWith(compareBy({ it.second }, { it.third })).let { it.first to it.second }
    }
}

class BubbleTalk(val line: BubbleLine, private val typed: Boolean) {

    enum class Stage { TEXT, ANSWER, CHOICES, REPLY }

    enum class Tap { CLOSE, REDRAW }

    var stage = Stage.TEXT
        private set
    var count = 0
        private set
    var picked = 0
        private set

    init {
        if (!typed) finish()
    }

    private val current get() = when (stage) {
        Stage.TEXT -> line.text
        Stage.ANSWER -> line.answer.orEmpty()
        Stage.REPLY -> line.choices[picked].reply
        Stage.CHOICES -> ""
    }

    val still: Boolean get() = count >= current.length

    val arrow: Boolean get() = still && stage != Stage.CHOICES

    val held: Boolean get() = line.answer != null && (stage == Stage.TEXT || !still)

    private fun finish() {
        count = current.length
        if (stage == Stage.TEXT && line.choices.isNotEmpty()) go(Stage.CHOICES)
    }

    private fun go(next: Stage) {
        stage = next
        count = 0
        if (!typed && next != Stage.CHOICES) count = current.length
    }

    fun step(): Long? {
        val words = current
        if (count >= words.length) return null
        repeat(if (line.long && count + 1 < words.length && words[count].isLetterOrDigit() && words[count + 1].isLetterOrDigit()) 2 else 1) { count++ }
        while (count < words.length && words[count - 1] == ' ') count++
        if (count >= words.length) {
            if (stage == Stage.TEXT && line.choices.isNotEmpty()) go(Stage.CHOICES)
            return null
        }
        return when (words[count - 1]) {
            '.', '?', '!' -> if (words[count] == ' ') Pace.STOP else Pace.LETTER
            ',' -> Pace.COMMA
            else -> Pace.LETTER
        }
    }

    fun tap(inside: Boolean, choice: Int?): Tap {
        when (stage) {
            Stage.TEXT -> when {
                line.long && !still -> finish()
                line.answer != null -> go(Stage.ANSWER)
                line.choices.isNotEmpty() && inside -> finish()
                else -> return Tap.CLOSE
            }
            Stage.ANSWER -> if (still) return Tap.CLOSE else finish()
            Stage.CHOICES -> {
                picked = choice?.takeIf { it in line.choices.indices } ?: return Tap.CLOSE
                go(Stage.REPLY)
            }
            Stage.REPLY -> return Tap.CLOSE
        }
        return Tap.REDRAW
    }

    object Pace {
        const val LETTER = 60L
        const val STOP = 280L
        const val COMMA = 170L
        const val EMPTY = 100L
        const val GROW = 60L
        const val ARROW_ON = 420L
        const val ARROW_OFF = 300L
        const val DOTS = 300L
        val SIZES = listOf(0.25f, 0.6f)
    }
}
