package app.olauncher.tama

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The Editor's documents, as Tama's resources store them (`~/tama/resources`): sprites (`sprites.json`:
 * rows of `.` clear, `#` dark, `o` light, layers, anchors), animation clips (`animations.json`) and buzzer
 * sounds (`sounds.json`). Pure logic with no Android: the editors' tools and the sound timeline, ported
 * from the PC simulator's editors (`prototype/resource_workspace.py`, `prototype/sound_document.py`).
 */
object TamaEditData {
    const val CLEAR = '.'
    const val DARK = '#'
    const val LIGHT = 'o'
    const val MAX_WIDTH = 168
    const val MAX_HEIGHT = 144
    val ANCHORS = listOf("feet", "head", "hand")

    // ---------------------------------------------------------------- sprites

    class Layer(var name: String, var visible: Boolean, var rows: Array<CharArray>) {
        fun copy() = Layer(name, visible, Array(rows.size) { rows[it].copyOf() })
    }

    /**
     * A sprite: [width]×[height] pixels in [layers] (later ones drawn over earlier ones), its feet/head/hand
     * anchors (only those set; [anchor] gives the default for the rest), tags and the fields the Editor keeps
     * as they were ([extra]: uid, parent).
     */
    class Sprite(var width: Int, var height: Int, val layers: MutableList<Layer>, val anchors: MutableMap<String, IntArray>,
                 var tags: MutableList<String>, val extra: JSONObject = JSONObject()) {

        fun copy() = Sprite(width, height, layers.mapTo(ArrayList()) { it.copy() },
            anchors.mapValuesTo(LinkedHashMap()) { it.value.copyOf() }, ArrayList(tags), JSONObject(extra.toString()))

        /** An anchor's point: set, or the renderer's default (feet bottom middle, head top middle, hand right middle) */
        fun anchor(name: String): IntArray = anchors[name] ?: when (name) {
            "feet" -> intArrayOf(width / 2, height - 1)
            "head" -> intArrayOf(width / 2, 0)
            else -> intArrayOf(width - 1, height / 2)
        }

        /** The visible layers as one picture */
        fun flat(includeHidden: Boolean = false): Array<CharArray> {
            val out = Array(height) { CharArray(width) { CLEAR } }
            for (layer in layers) {
                if (!layer.visible && !includeHidden) continue
                for (y in 0 until height) for (x in 0 until width) {
                    val p = layer.rows[y][x]
                    if (p != CLEAR) out[y][x] = p
                }
            }
            return out
        }

        fun isEmpty() = layers.all { l -> l.rows.all { r -> r.all { it == CLEAR } } }

        /**
         * Reframes every layer to the box [left],[top] to [right],[bottom] (in today's coordinates; pixels
         * outside are dropped, new ones clear). Anchors move with the art.
         */
        fun reframe(left: Int, top: Int, right: Int, bottom: Int): Boolean {
            val w = right - left
            val h = bottom - top
            if (w !in 1..MAX_WIDTH || h !in 1..MAX_HEIGHT) return false
            val old = ANCHORS.associateWith { anchor(it) }
            for (layer in layers) {
                val rows = layer.rows
                layer.rows = Array(h) { y ->
                    CharArray(w) { x ->
                        val sx = x + left
                        val sy = y + top
                        if (sy in rows.indices && sx in rows[sy].indices) rows[sy][sx] else CLEAR
                    }
                }
            }
            for (name in ANCHORS) if (name in anchors) anchors[name] = intArrayOf(old.getValue(name)[0] - left, old.getValue(name)[1] - top)
            width = w
            height = h
            return true
        }

        /** Grows (up to the limit) so ([x], [y]) is inside; the shift the art moved by, or null when it can't */
        fun growTo(x: Int, y: Int): IntArray? {
            if (x in 0 until width && y in 0 until height) return intArrayOf(0, 0)
            val left = minOf(0, x)
            val top = minOf(0, y)
            val right = maxOf(width, x + 1)
            val bottom = maxOf(height, y + 1)
            if (right - left > MAX_WIDTH || bottom - top > MAX_HEIGHT) return null
            return if (reframe(left, top, right, bottom)) intArrayOf(-left, -top) else null
        }

        /**
         * Shrinks to the art and its anchors (the PC editor's auto bounds), after a stroke. Returns the shift
         * (how far the old top-left moved); [0, 0] when nothing changed or the sprite is empty.
         */
        fun trim(): IntArray {
            var left = Int.MAX_VALUE
            var top = Int.MAX_VALUE
            var right = Int.MIN_VALUE
            var bottom = Int.MIN_VALUE
            for (layer in layers) for (y in 0 until height) for (x in 0 until width) if (layer.rows[y][x] != CLEAR) {
                left = minOf(left, x); top = minOf(top, y); right = maxOf(right, x + 1); bottom = maxOf(bottom, y + 1)
            }
            if (left == Int.MAX_VALUE) return intArrayOf(0, 0)
            for (name in ANCHORS) {
                val p = anchor(name)
                left = minOf(left, p[0]); top = minOf(top, p[1]); right = maxOf(right, p[0] + 1); bottom = maxOf(bottom, p[1] + 1)
            }
            left = maxOf(left, 0); top = maxOf(top, 0); right = minOf(right, width); bottom = minOf(bottom, height)
            if (left == 0 && top == 0 && right == width && bottom == height) return intArrayOf(0, 0)
            // Anchors defaulted from the old size are pinned so they don't jump with the new size
            for (name in ANCHORS) if (name !in anchors) anchors[name] = anchor(name)
            reframe(left, top, right, bottom)
            return intArrayOf(-left, -top)
        }

        /** Sets one pixel of [layer]; false when it's outside or already that */
        fun set(layer: Int, x: Int, y: Int, value: Char): Boolean {
            val rows = layers.getOrNull(layer)?.rows ?: return false
            if (y !in 0 until height || x !in 0 until width || rows[y][x] == value) return false
            rows[y][x] = value
            return true
        }

        /** Flood fill of [layer] from ([x], [y]) with [value] (4-connected, same pixel value); the pixels changed */
        fun fill(layer: Int, x: Int, y: Int, value: Char): Int {
            val rows = layers.getOrNull(layer)?.rows ?: return 0
            if (y !in 0 until height || x !in 0 until width) return 0
            val from = rows[y][x]
            if (from == value) return 0
            var changed = 0
            val stack = ArrayDeque<Int>()
            stack.addLast(y * width + x)
            while (stack.isNotEmpty()) {
                val p = stack.removeLast()
                val px = p % width
                val py = p / width
                if (rows[py][px] != from) continue
                rows[py][px] = value
                changed++
                if (px > 0) stack.addLast(p - 1)
                if (px < width - 1) stack.addLast(p + 1)
                if (py > 0) stack.addLast(p - width)
                if (py < height - 1) stack.addLast(p + width)
            }
            return changed
        }

        /** Mirrors [box] (default: everything, every layer and the anchors) left-right or top-bottom */
        fun flip(horizontal: Boolean, box: Box? = null, layer: Int? = null) {
            val b = box ?: Box(0, 0, width, height)
            val targets = if (layer != null && box != null) listOfNotNull(layers.getOrNull(layer)) else layers
            for (l in targets) {
                val copy = Array(height) { l.rows[it].copyOf() }
                for (y in b.y until b.y + b.h) for (x in b.x until b.x + b.w) {
                    if (y !in 0 until height || x !in 0 until width) continue
                    val sx = if (horizontal) b.x + b.x + b.w - 1 - x else x
                    val sy = if (horizontal) y else b.y + b.y + b.h - 1 - y
                    l.rows[y][x] = if (sy in 0 until height && sx in 0 until width) copy[sy][sx] else CLEAR
                }
            }
            if (box == null) for (name in ANCHORS) if (name in anchors) {
                val p = anchors.getValue(name)
                anchors[name] = if (horizontal) intArrayOf(width - 1 - p[0], p[1]) else intArrayOf(p[0], height - 1 - p[1])
            }
        }

        /** [box]'s pixels on [layer] (clear outside the sprite) */
        fun cut(layer: Int, box: Box, clear: Boolean): Array<CharArray> {
            val rows = layers[layer].rows
            return Array(box.h) { dy ->
                CharArray(box.w) { dx ->
                    val x = box.x + dx
                    val y = box.y + dy
                    if (y in 0 until height && x in 0 until width) rows[y][x].also { if (clear) rows[y][x] = CLEAR } else CLEAR
                }
            }
        }

        /** Draws [pixels] onto [layer] at ([x], [y]) (clear pixels leave what's there), growing to fit */
        fun paste(layer: Int, x: Int, y: Int, pixels: Array<CharArray>): IntArray {
            var ox = x
            var oy = y
            val shift = intArrayOf(0, 0)
            val h = pixels.size
            val w = pixels.firstOrNull()?.size ?: 0
            if (w == 0 || h == 0) return shift
            val any = pixels.any { r -> r.any { it != CLEAR } }
            if (any) {
                growTo(ox, oy)?.let { s -> ox += s[0]; oy += s[1]; shift[0] += s[0]; shift[1] += s[1] }
                growTo(ox + w - 1, oy + h - 1)?.let { s -> ox += s[0]; oy += s[1]; shift[0] += s[0]; shift[1] += s[1] }
            }
            for (dy in 0 until h) for (dx in 0 until w) {
                val p = pixels[dy][dx]
                if (p != CLEAR) set(layer, ox + dx, oy + dy, p)
            }
            return shift
        }

        /** As `sprites.json` keeps it: [layers] flattened into rows ([keepLayers]: and the layers too) */
        fun toJson(keepLayers: Boolean = true): JSONObject {
            val out = JSONObject(extra.toString())
            out.put("tags", JSONArray(tags))
            out.put("rows", JSONArray(flat(includeHidden = false).map { String(it) }))
            if (keepLayers) out.put("layers", JSONArray(layers.map { l ->
                JSONObject().put("name", l.name).put("visible", l.visible).put("rows", JSONArray(l.rows.map { String(it) }))
            }))
            else out.put("layers", JSONArray().put(JSONObject().put("name", "Artwork").put("visible", true)
                .put("rows", JSONArray(flat().map { String(it) }))))
            if (anchors.isNotEmpty()) out.put("anchors", JSONObject().apply {
                for (name in ANCHORS) anchors[name]?.let { put(name, JSONArray(listOf(it[0], it[1]))) }
            }) else out.remove("anchors")
            return out
        }

        /** The core's packed bits (bit n = pixel n): ink = dark pixels, mask = dark and light ones; mask null when the same */
        fun packed(): Pair<ByteArray, ByteArray?> {
            val pixels = flat()
            val bytes = (width * height + 7) / 8
            val ink = ByteArray(bytes)
            val mask = ByteArray(bytes)
            var same = true
            for (y in 0 until height) for (x in 0 until width) {
                val n = y * width + x
                val p = pixels[y][x]
                if (p == DARK) ink[n / 8] = (ink[n / 8].toInt() or (1 shl (n % 8))).toByte()
                if (p != CLEAR) mask[n / 8] = (mask[n / 8].toInt() or (1 shl (n % 8))).toByte()
                if (p == LIGHT) same = false
            }
            return ink to if (same) null else mask
        }

        /** The anchors for the core: feet, head, hand as x, y pairs */
        fun anchorValues(): IntArray = ANCHORS.flatMap { anchor(it).toList() }.toIntArray()

        companion object {
            fun blank(width: Int = 16, height: Int = 16) =
                Sprite(width, height, mutableListOf(Layer("Artwork", true, Array(height) { CharArray(width) { CLEAR } })), LinkedHashMap(), ArrayList())

            fun fromJson(json: JSONObject): Sprite {
                val rows = json.optJSONArray("rows")?.let { a -> Array(a.length()) { a.getString(it).toCharArray() } } ?: arrayOf(charArrayOf(CLEAR))
                val h = rows.size
                val w = rows.firstOrNull()?.size ?: 1
                val layers = ArrayList<Layer>()
                json.optJSONArray("layers")?.let { a ->
                    for (i in 0 until a.length()) {
                        val l = a.getJSONObject(i)
                        val lr = l.optJSONArray("rows") ?: continue
                        val r = Array(lr.length()) { lr.getString(it).toCharArray() }
                        if (r.size != h || r.any { it.size != w }) continue
                        layers += Layer(l.optString("name", "Layer ${i + 1}"), l.optBoolean("visible", true), r)
                    }
                }
                if (layers.isEmpty()) layers += Layer("Artwork", true, rows)
                val anchors = LinkedHashMap<String, IntArray>()
                json.optJSONObject("anchors")?.let { a ->
                    for (name in ANCHORS) a.optJSONArray(name)?.let { p -> if (p.length() == 2) anchors[name] = intArrayOf(p.getInt(0), p.getInt(1)) }
                }
                val tags = json.optJSONArray("tags")?.let { a -> MutableList(a.length()) { a.getString(it) } } ?: ArrayList()
                val extra = JSONObject()
                for (key in json.keys()) if (key !in setOf("rows", "layers", "anchors", "tags")) extra.put(key, json.get(key))
                return Sprite(w, h, layers, anchors, tags, extra)
            }
        }
    }

    /** A rectangle of pixels */
    data class Box(val x: Int, val y: Int, val w: Int, val h: Int) {
        fun contains(px: Int, py: Int) = px in x until x + w && py in y until y + h
        companion object {
            fun between(x0: Int, y0: Int, x1: Int, y1: Int) = Box(minOf(x0, x1), minOf(y0, y1), abs(x1 - x0) + 1, abs(y1 - y0) + 1)
        }
    }

    // ---------------------------------------------------------------- animation clips

    class Frame(var sprite: String, var ms: Int)

    /** An animation clip (`animations.json`): its frames (each a sprite and a duration) and how it plays */
    class Clip(val frames: MutableList<Frame>, var mode: String, val extra: JSONObject = JSONObject()) {
        fun copy() = Clip(frames.mapTo(ArrayList()) { Frame(it.sprite, it.ms) }, mode, JSONObject(extra.toString()))
        val loops get() = mode == "loop"
        /** 0 loop, 1 once, 2 hold (core/animation.h's Playback) */
        val playback get() = when (mode) { "once" -> 1; "hold" -> 2; else -> 0 }
        val label: String get() = extra.optString("label", "")
        val tags: List<String> get() = extra.optJSONArray("tags")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
        fun totalMs() = frames.sumOf { it.ms }

        fun toJson(): JSONObject = JSONObject(extra.toString()).apply {
            put("mode", mode)
            put("frames", JSONArray(frames.map { JSONObject().put("sprite", it.sprite).put("duration_ms", it.ms) }))
        }

        companion object {
            fun fromJson(json: JSONObject): Clip {
                val frames = ArrayList<Frame>()
                json.optJSONArray("frames")?.let { a ->
                    for (i in 0 until a.length()) {
                        val f = a.getJSONObject(i)
                        frames += Frame(f.optString("sprite"), f.optInt("duration_ms", 100).coerceAtLeast(1))
                    }
                }
                val extra = JSONObject()
                for (key in json.keys()) if (key != "frames" && key != "mode") extra.put(key, json.get(key))
                // A frame's sprite_uid would point at the old art once frames change; the names are what count
                return Clip(frames, json.optString("mode", "loop"), extra)
            }
        }
    }

    // ---------------------------------------------------------------- sounds

    const val MAX_NOTE_MS = 5000
    const val MIN_HZ = 100
    const val MAX_HZ = 8000
    const val MAX_NOTES = 64
    val EFFECTS = listOf("none", "slide", "vibrato", "arpeggio", "repeat", "noise")
    val CURVES = listOf("even", "slow start", "fast start")
    val CHORDS = listOf("major", "minor", "fifth", "fourth", "third", "octave", "trill", "half")

    /** Each effect's settings: key, lowest, highest, default (resources/sounds/generate.py's SETTINGS) */
    class Setting(val key: String, val low: Int, val high: Int, val default: Int)
    val SETTINGS = mapOf(
        "slide" to listOf(Setting("trips", 0, 16, 0)),
        "vibrato" to listOf(Setting("vibrato", 1, 200, 30), Setting("speed", 1, 40, 8)),
        "arpeggio" to listOf(Setting("step", 5, 200, 30)),
        "repeat" to listOf(Setting("repeat", 2, 32, 2), Setting("on", 10, 90, 50)),
        "noise" to listOf(Setting("noise", 1, 24, 5), Setting("step", 1, 100, 10)),
    )

    /** The original Tamagotchi's eight buzzer pitches (sounds.json "pitches"), highest first */
    val PITCHES = linkedMapOf("P0" to 4096, "P1" to 3277, "P2" to 2731, "P3" to 2341, "P4" to 2048, "P5" to 1638, "P6" to 1365, "P7" to 1170)

    /** A pitch as sounds.json writes it: one of [PITCHES] by name, a frequency in Hz, or 0 for a rest */
    data class Pitch(val name: String?, val hz: Int) {
        fun json(): Any = name ?: hz
        companion object {
            val REST = Pitch(null, 0)
            fun of(value: Any?, pitches: Map<String, Int> = PITCHES): Pitch = when (value) {
                is String -> Pitch(value, pitches[value] ?: 0)
                is Number -> Pitch(null, value.toInt())
                else -> REST
            }
            fun named(name: String, pitches: Map<String, Int> = PITCHES) = Pitch(name, pitches.getValue(name))
        }
    }

    /** An effect: its [kind] and its settings by key (the kind's own key holds its main setting) */
    class Effect(val kind: String, val values: MutableMap<String, Any>) {
        fun copy() = Effect(kind, LinkedHashMap(values))
        fun int(key: String): Int = (values[key] as? Number)?.toInt() ?: SETTINGS[kind]?.firstOrNull { it.key == key }?.default ?: 0
        val slideTo: Pitch get() = Pitch.of(values["slide"])
        val curve: String get() = values["curve"] as? String ?: "even"
        val chord: String get() = values["arpeggio"] as? String ?: "major"

        /** As saved: settings that are only their defaults left out */
        fun json(): JSONObject {
            val out = JSONObject()
            val defaults = SETTINGS[kind].orEmpty().filter { it.key != kind }.associate { it.key to it.default }
            for ((k, v) in values) {
                if (k != kind && (defaults[k] == (v as? Number)?.toInt() || (k == "curve" && v == "even"))) continue
                out.put(k, if (v is Pitch) v.json() else v)
            }
            return out
        }

        companion object {
            fun fromJson(json: JSONObject?): Effect? {
                json ?: return null
                val kind = EFFECTS.drop(1).firstOrNull { json.has(it) } ?: return null
                val values = LinkedHashMap<String, Any>()
                for (key in json.keys()) values[key] = json.get(key)
                return Effect(kind, values)
            }

            /** A new effect of [kind] with its defaults; a slide ends on [to] */
            fun of(kind: String, to: Pitch): Effect? {
                if (kind !in EFFECTS || kind == "none") return null
                val values = LinkedHashMap<String, Any>()
                when (kind) {
                    "slide" -> { values["slide"] = to.json(); values["curve"] = "even" }
                    "arpeggio" -> values["arpeggio"] = "major"
                }
                for (s in SETTINGS.getValue(kind)) if (s.key !in values) values[s.key] = s.default
                return Effect(kind, values)
            }
        }
    }

    class Note(var pitch: Pitch, var ms: Int, var effect: Effect? = null) {
        fun copy() = Note(pitch, ms, effect?.copy())
        fun json(): JSONArray = JSONArray().put(pitch.json()).put(ms).apply { effect?.let { put(it.json()) } }
    }

    /** A tone on the timeline: [start] ms, [length] ms (rests are the gaps between segments) */
    class Segment(var start: Int, var length: Int, var pitch: Pitch, var effect: Effect? = null) {
        fun copy() = Segment(start, length, pitch, effect?.copy())
        val end get() = start + length
    }

    /** A buzzer sound: its [notes] played one after another, and its description ([note]) */
    class Sound(val notes: MutableList<Note>, var note: String = "") {
        fun copy() = Sound(notes.mapTo(ArrayList()) { it.copy() }, note)
        fun lengthMs() = notes.sumOf { it.ms }

        fun toJson(): JSONObject = JSONObject().put("note", note).put("notes", JSONArray(notes.map { it.json() }))

        /** Each tone as a segment (rests are the gaps) */
        fun segments(): MutableList<Segment> {
            val out = ArrayList<Segment>()
            var t = 0
            for (n in notes) {
                if (n.pitch.hz != 0) out += Segment(t, n.ms, n.pitch, n.effect?.copy())
                t += n.ms
            }
            return out
        }

        /** Notes for [segments]: gaps become rests (long ones split); nothing after the last tone. False when over the limits */
        fun setSegments(segments: List<Segment>, maxNotes: Int = MAX_NOTES): Boolean {
            val made = notesFrom(segments)
            if (made.isEmpty() || made.size > maxNotes) return false
            notes.clear()
            notes += made
            return true
        }

        /** The core's note values: hz, ms, to, effect, a, b for each note */
        fun coreValues(pitches: Map<String, Int> = PITCHES): IntArray {
            val out = IntArray(notes.size * 6)
            notes.forEachIndexed { i, n ->
                val (to, effect, a, b) = coreEffect(n.effect, pitches)
                val hz = n.pitch.name?.let { pitches[it] } ?: n.pitch.hz
                out[i * 6] = hz; out[i * 6 + 1] = n.ms.coerceIn(1, MAX_NOTE_MS); out[i * 6 + 2] = to
                out[i * 6 + 3] = if (hz == 0) 0 else effect; out[i * 6 + 4] = a; out[i * 6 + 5] = b
            }
            return out
        }

        companion object {
            fun fromJson(json: JSONObject, pitches: Map<String, Int> = PITCHES): Sound {
                val notes = ArrayList<Note>()
                json.optJSONArray("notes")?.let { a ->
                    for (i in 0 until a.length()) {
                        val n = a.getJSONArray(i)
                        notes += Note(Pitch.of(n.get(0), pitches), n.getInt(1), if (n.length() > 2) Effect.fromJson(n.optJSONObject(2)) else null)
                    }
                }
                return Sound(notes, json.optString("note", ""))
            }

            fun notesFrom(segments: List<Segment>): List<Note> {
                val out = ArrayList<Note>()
                var t = 0
                for (s in segments.sortedBy { it.start }) {
                    var gap = s.start - t
                    while (gap > 0) {
                        val piece = minOf(gap, MAX_NOTE_MS)
                        out += Note(Pitch.REST, piece)
                        gap -= piece
                    }
                    out += Note(s.pitch, s.length.coerceIn(1, MAX_NOTE_MS), s.effect?.copy())
                    t = s.start + s.length
                }
                return out
            }

            /** [segments] with a tone placed at [start]: whatever it overlaps is cut away */
            fun place(segments: List<Segment>, start: Int, length: Int, pitch: Pitch, effect: Effect? = null): MutableList<Segment> {
                val out = clear(segments, start, start + length)
                out += Segment(start, length, pitch, effect)
                out.sortBy { it.start }
                return out
            }

            /** [segments] with the time from [start] to [end] made silent */
            fun clear(segments: List<Segment>, start: Int, end: Int): MutableList<Segment> {
                val out = ArrayList<Segment>()
                for (s in segments) {
                    if (s.end <= start || s.start >= end) { out += s.copy(); continue }
                    if (s.start < start) out += Segment(s.start, start - s.start, s.pitch, s.effect?.copy())
                    if (s.end > end) out += Segment(end, s.end - end, s.pitch, s.effect?.copy())
                }
                return out
            }

            /** The time the [chosen] segments cover */
            fun span(segments: List<Segment>, chosen: Collection<Int>): IntArray {
                val picked = chosen.mapNotNull { segments.getOrNull(it) }
                return intArrayOf(picked.minOf { it.start }, picked.maxOf { it.end })
            }

            /** Faster or slower by [factor]; [chosen]: only their stretch, what follows moves to keep up */
            fun scaleTime(segments: List<Segment>, factor: Double, chosen: Collection<Int>?): MutableList<Segment> {
                if (chosen.isNullOrEmpty()) return segments.mapTo(ArrayList()) {
                    Segment((it.start * factor).roundToInt(), (it.length * factor).roundToInt().coerceIn(1, MAX_NOTE_MS), it.pitch, it.effect?.copy())
                }
                val (start, end) = span(segments, chosen).let { it[0] to it[1] }
                return segments.mapTo(ArrayList()) { s ->
                    when {
                        s.start >= end -> Segment(s.start + ((end - start) * (factor - 1)).roundToInt(), s.length, s.pitch, s.effect?.copy())
                        s.start >= start -> Segment(start + ((s.start - start) * factor).roundToInt(), (s.length * factor).roundToInt().coerceIn(1, MAX_NOTE_MS), s.pitch, s.effect?.copy())
                        else -> s.copy()
                    }
                }
            }

            /** Backwards from the end of its last tone; [chosen]: only their stretch. A slide goes the other way */
            fun reverse(segments: List<Segment>, chosen: Collection<Int>?): MutableList<Segment> {
                if (segments.isEmpty()) return ArrayList()
                val (start, end) = if (chosen.isNullOrEmpty()) 0 to segments.maxOf { it.end } else span(segments, chosen).let { it[0] to it[1] }
                return segments.mapTo(ArrayList()) { s ->
                    if (s.start >= start && s.end <= end) {
                        var pitch = s.pitch
                        var effect = s.effect?.copy()
                        if (effect?.kind == "slide") {
                            val to = effect.slideTo
                            effect.values["slide"] = pitch.json()
                            pitch = to
                        }
                        Segment(start + end - s.end, s.length, pitch, effect)
                    } else s.copy()
                }
            }

            /** Every pitch (and slide end) moved to the nearest of the eight Tamagotchi pitches */
            fun toTamagotchi(segments: List<Segment>, chosen: Collection<Int>?): MutableList<Segment> =
                segments.mapIndexedTo(ArrayList()) { i, s ->
                    if (chosen.isNullOrEmpty() || i in chosen) {
                        val effect = s.effect?.copy()
                        if (effect?.kind == "slide") effect.values["slide"] = nearestPitch(effect.slideTo).json()
                        Segment(s.start, s.length, nearestPitch(s.pitch), effect)
                    } else s.copy()
                }

            /** Up or down by [steps]: along the eight Tamagotchi pitches ([tamagotchi]) or in semitones */
            fun transpose(segments: List<Segment>, steps: Int, tamagotchi: Boolean, chosen: Collection<Int>?): MutableList<Segment> =
                segments.mapIndexedTo(ArrayList()) { i, s ->
                    if (chosen.isNullOrEmpty() || i in chosen) {
                        val effect = s.effect?.copy()
                        if (effect?.kind == "slide") effect.values["slide"] = transposed(effect.slideTo, steps, tamagotchi).json()
                        Segment(s.start, s.length, transposed(s.pitch, steps, tamagotchi), effect)
                    } else s.copy()
                }
        }
    }

    // ---------------------------------------------------------------- pitches

    private const val A4_MIDI = 69
    private const val A4_HZ = 440.0
    private val NOTE_NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    fun midiHz(midi: Double): Double = A4_HZ * 2.0.pow((midi - A4_MIDI) / 12)
    fun hzMidi(hz: Double): Double = A4_MIDI + 12 * ln(hz / A4_HZ) / ln(2.0)
    fun midiName(midi: Int) = NOTE_NAMES[((midi % 12) + 12) % 12] + (midi / 12 - 1)
    fun blackKey(midi: Int) = NOTE_NAMES[((midi % 12) + 12) % 12].endsWith("#")

    /** A pitch's short label: its Tamagotchi name, the nearest note name, or "Rest" */
    fun label(p: Pitch): String = p.name ?: if (p.hz == 0) "Rest" else midiName(hzMidi(p.hz.toDouble()).roundToInt())

    /** The Tamagotchi pitch closest by ear */
    fun nearestPitch(p: Pitch): Pitch {
        if (p.hz == 0) return p
        p.name?.let { return p }
        val m = hzMidi(p.hz.toDouble())
        val name = PITCHES.minByOrNull { abs(hzMidi(it.value.toDouble()) - m) }!!.key
        return Pitch.named(name)
    }

    /** [p] moved by [steps]: along the Tamagotchi pitches, or semitones (a pitch between semitones goes to the next one first) */
    fun transposed(p: Pitch, steps: Int, tamagotchi: Boolean): Pitch {
        if (p.hz == 0) return p
        if (tamagotchi) {
            val order = PITCHES.entries.sortedBy { it.value }.map { it.key }
            val name = nearestPitch(p).name!!
            return Pitch.named(order[(order.indexOf(name) + steps).coerceIn(0, order.size - 1)])
        }
        val m = hzMidi(p.hz.toDouble())
        val target = when {
            abs(m - m.roundToInt()) < 0.02 -> m.roundToInt() + steps
            steps > 0 -> ceil(m).toInt() + steps - 1
            else -> floor(m).toInt() + steps + 1
        }
        return Pitch(null, midiHz(target.toDouble()).roundToInt().coerceIn(MIN_HZ, MAX_HZ))
    }

    /** An effect for the core: (to, effect, a, b), as generate.py's effect_of makes them */
    fun coreEffect(e: Effect?, pitches: Map<String, Int> = PITCHES): IntArray {
        e ?: return intArrayOf(0, 0, 0, 0)
        val index = EFFECTS.indexOf(e.kind)
        fun clamped(key: String): Int {
            val s = SETTINGS.getValue(e.kind).first { it.key == key }
            return e.int(key).coerceIn(s.low, s.high)
        }
        return when (e.kind) {
            "slide" -> {
                val to = e.slideTo.let { it.name?.let { n -> pitches[n] } ?: it.hz }
                intArrayOf(to.coerceIn(MIN_HZ, MAX_HZ), index, CURVES.indexOf(e.curve).coerceAtLeast(0), clamped("trips"))
            }
            "arpeggio" -> intArrayOf(0, index, CHORDS.indexOf(e.chord).coerceAtLeast(0), clamped("step"))
            else -> {
                val s = SETTINGS.getValue(e.kind)
                intArrayOf(0, index, clamped(s[0].key), clamped(s[1].key))
            }
        }
    }

    /** A length as the Editor shows it: "180 ms" under a second, else "1.2 s" */
    fun lengthLabel(ms: Int): String = if (ms < 1000) "$ms ms" else String.format(java.util.Locale.US, "%.1f s", ms / 1000.0)

    /** Sound and sprite names: lowercase letters, digits and _ (sprites also dots), starting with a letter */
    fun validSoundName(name: String) = Regex("[a-z][a-z0-9_]{0,23}").matches(name) && !name.startsWith("effect_") &&
        !name.startsWith("curve_") && !name.startsWith("chord_")
    fun validSpriteName(name: String) = Regex("[a-z0-9_]+(\\.[a-z0-9_]+)*").matches(name) && name.length <= 64
}
