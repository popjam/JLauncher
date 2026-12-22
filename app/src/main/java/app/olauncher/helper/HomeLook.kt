package app.olauncher.helper

import org.json.JSONObject

object HomeColors {

    const val AUTO = "auto"
    const val MIN_CONTRAST = 3.0

    val NAMES: Map<String, String> = linkedMapOf(
        "white" to "#FFFFFF", "grey" to "#90A4AE", "red" to "#F0625A", "coral" to "#FF8A65", "orange" to "#FFB74D", "gold" to "#F2B33D",
        "yellow" to "#FFD54F", "lime" to "#AED581", "green" to "#5FD068", "mint" to "#4FC3A1", "teal" to "#4DB6AC", "cyan" to "#4DD0E1",
        "sky" to "#4FC3F7", "blue" to "#64B5F6", "periwinkle" to "#8FB3FF", "indigo" to "#7986CB", "purple" to "#BA68C8", "lavender" to "#C58AF9",
        "magenta" to "#E05FA8", "pink" to "#F06292", "brown" to "#A1887F", "black" to "#000000",
        "dark red" to "#B71C1C", "dark orange" to "#B45309", "dark green" to "#1B5E20", "dark teal" to "#00695C", "dark blue" to "#0D47A1", "dark purple" to "#4A148C",
    )

    private val HEX = Regex("#[0-9A-Fa-f]{6}")

    fun clean(text: String?): String? {
        val t = text?.trim()?.lowercase() ?: return null
        if (t == AUTO) return AUTO
        NAMES[t.replace('-', ' ')]?.let { return it }
        val hex = if (t.startsWith("#")) t else "#$t"
        return if (HEX.matches(hex)) hex.uppercase() else null
    }

    fun value(color: String): Int? = if (HEX.matches(color)) (0xFF000000L or color.drop(1).toLong(16)).toInt() else null

    fun nameOf(color: String): String = if (color == AUTO) AUTO else NAMES.entries.firstOrNull { it.value == color }?.key ?: color

    private fun channel(c: Int): Double {
        val v = c / 255.0
        return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }

    private fun luminance(c: Int) = 0.2126 * channel(c shr 16 and 0xFF) + 0.7152 * channel(c shr 8 and 0xFF) + 0.0722 * channel(c and 0xFF)

    fun contrast(a: Int, b: Int): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    fun readable(color: String, page: Int): Boolean = value(color)?.let { contrast(it, page) >= MIN_CONTRAST } ?: true

    fun drawn(color: String, page: Int, auto: Int): Int = value(color)?.takeIf { contrast(it, page) >= MIN_CONTRAST } ?: auto
}

object HomeLook {

    enum class Layout(val id: String) {
        FACE_RIGHT("faceRight"), FACE_MIDDLE("faceMiddle"), CLASSIC("classic");

        companion object {
            fun of(id: String?): Layout? = entries.firstOrNull { it.id == id }
        }
    }

    enum class Part(val id: String, val widget: Boolean = false) {
        CLOCK("clock"), DATE("date"), BATTERY("battery"), FACE("face"), NAME("name"),
        SCREEN_TIME("screenTime", true), WEATHER("weather", true), LOCKDOWN("lockdown", true), MONEY("money", true);

        companion object {
            fun of(id: String?): Part? = entries.firstOrNull { it.id == id }
        }
    }

    enum class Zone(val id: String) {
        LEFT("left"), MIDDLE("middle"), RIGHT("right"), LINE("line"), BELOW("below");

        val top get() = this == LEFT || this == MIDDLE || this == RIGHT

        companion object {
            fun of(id: String?): Zone? = entries.firstOrNull { it.id == id }
        }
    }

    const val BATTERY_DATE = "date"
    const val BATTERY_OWN = "own"
    const val BATTERY_OFF = "off"
    val BATTERIES = listOf(BATTERY_DATE, BATTERY_OWN, BATTERY_OFF)

    const val OWN = "own"
    const val ONE = "one"
    const val TAP_PAGE = "page"
    const val TAP_OPEN = "open"

    const val SIZE_MIN = 50
    const val SIZE_MAX = 200

    const val ORDER = "order"
    const val BATTERY = "battery"
    const val ICONS = "icons"
    const val ICON_SIZE = "iconSize"
    const val ICON_COLORS = "iconColors"
    const val ICON_COLOR = "iconColor"
    const val TEXT_SIZE = "textSize"
    const val TEXT_COLOR = "textColor"
    const val ROW_TAP = "rowTap"
    val APP_KEYS = listOf(ICONS, ICON_SIZE, ICON_COLORS, ICON_COLOR, TEXT_SIZE, TEXT_COLOR, ROW_TAP)

    const val PLACE = "place"
    const val SIZE = "size"
    const val COLOR = "color"
    val PROPERTIES = listOf(PLACE, SIZE, COLOR)

    data class PartLook(val zone: Zone, val size: Int = 100, val color: String = HomeColors.AUTO)

    data class Apps(
        val icons: Boolean = true,
        val iconSize: Int = 100,
        val iconColors: String = OWN,
        val iconColor: String = HomeColors.AUTO,
        val textSize: Int = 100,
        val textColor: String = HomeColors.AUTO,
        val rowTap: String = TAP_PAGE,
    )

    data class Look(val layout: Layout, val order: List<Part>, val parts: Map<Part, PartLook>, val battery: String, val apps: Apps = Apps()) {
        fun part(part: Part): PartLook = parts.getValue(part)
    }

    fun start(layout: Layout): Look {
        val middle = layout == Layout.FACE_MIDDLE
        val zones = Part.entries.associateWith { part ->
            PartLook(when (part) {
                Part.CLOCK, Part.DATE, Part.BATTERY -> Zone.LEFT
                Part.FACE, Part.NAME -> if (middle) Zone.MIDDLE else Zone.RIGHT
                else -> if (middle) Zone.RIGHT else Zone.LINE
            })
        }
        return Look(layout, Part.entries.toList(), zones, if (middle) BATTERY_OWN else BATTERY_DATE)
    }

    fun key(part: Part, property: String) = "${part.id}.$property"

    fun keys(): List<String> = Part.entries.flatMap { p -> PROPERTIES.map { key(p, it) } } + ORDER + BATTERY + APP_KEYS

    fun get(look: Look, key: String): String? {
        val part = Part.of(key.substringBefore('.'))
        if (part != null && '.' in key) {
            val p = look.part(part)
            return when (key.substringAfter('.')) {
                PLACE -> p.zone.id
                SIZE -> p.size.toString()
                COLOR -> p.color
                else -> null
            }
        }
        return when (key) {
            ORDER -> look.order.joinToString(",") { it.id }
            BATTERY -> look.battery
            ICONS -> look.apps.icons.toString()
            ICON_SIZE -> look.apps.iconSize.toString()
            ICON_COLORS -> look.apps.iconColors
            ICON_COLOR -> look.apps.iconColor
            TEXT_SIZE -> look.apps.textSize.toString()
            TEXT_COLOR -> look.apps.textColor
            ROW_TAP -> look.apps.rowTap
            else -> null
        }
    }

    private fun size(value: String): Int? = value.trim().removeSuffix("%").toIntOrNull()?.takeIf { it in SIZE_MIN..SIZE_MAX }

    fun set(look: Look, key: String, value: String): Look? {
        val part = Part.of(key.substringBefore('.'))
        if (part != null && '.' in key) {
            val p = look.part(part)
            val next = when (key.substringAfter('.')) {
                PLACE -> p.copy(zone = Zone.of(value) ?: return null)
                SIZE -> p.copy(size = size(value) ?: return null)
                COLOR -> p.copy(color = HomeColors.clean(value) ?: return null)
                else -> return null
            }
            return look.copy(parts = look.parts + (part to next))
        }
        val a = look.apps
        return when (key) {
            ORDER -> look.copy(order = order(value.split(',').map { it.trim() }) ?: return null)
            BATTERY -> look.copy(battery = value.takeIf { it in BATTERIES } ?: return null)
            ICONS -> look.copy(apps = a.copy(icons = value.toBooleanStrictOrNull() ?: return null))
            ICON_SIZE -> look.copy(apps = a.copy(iconSize = size(value) ?: return null))
            ICON_COLORS -> look.copy(apps = a.copy(iconColors = value.takeIf { it == OWN || it == ONE } ?: return null))
            ICON_COLOR -> look.copy(apps = a.copy(iconColor = HomeColors.clean(value) ?: return null))
            TEXT_SIZE -> look.copy(apps = a.copy(textSize = size(value) ?: return null))
            TEXT_COLOR -> look.copy(apps = a.copy(textColor = HomeColors.clean(value) ?: return null))
            ROW_TAP -> look.copy(apps = a.copy(rowTap = value.takeIf { it == TAP_PAGE || it == TAP_OPEN } ?: return null))
            else -> null
        }
    }

    fun order(ids: List<String>): List<Part>? {
        val named = ids.filter { it.isNotEmpty() }.map { Part.of(it) ?: return null }.distinct()
        if (named.isEmpty()) return null
        return named + Part.entries.filter { it !in named }
    }

    fun read(layout: Layout, saved: String?): Look {
        var look = start(layout)
        val o = saved?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return look
        o.keys().asSequence().sorted().forEach { key -> set(look, key, o.opt(key)?.toString().orEmpty())?.let { look = it } }
        return look
    }

    fun changed(look: Look): List<String> = start(look.layout).let { from -> keys().filter { get(from, it) != get(look, it) } }

    fun write(look: Look): String = JSONObject().apply { changed(look).forEach { put(it, get(look, it)) } }.toString()

    fun reset(look: Look, part: Part?): Look {
        val from = start(look.layout)
        return if (part == null) from else look.copy(parts = look.parts + (part to from.part(part)))
    }

    fun moved(order: List<Part>, shown: List<Part>): List<Part> {
        val slots = order.indices.filter { order[it] in shown }
        val next = order.toMutableList()
        slots.zip(shown).forEach { (i, p) -> next[i] = p }
        return next
    }

    data class AppIcon(val icon: String? = null, val grid: String? = null, val color: String? = null, val count: Boolean = true) {
        val own get() = icon == null && grid == null && color == null && count
    }

    fun appKey(pkg: String, user: String, main: String): String = if (user.isEmpty() || user == main) pkg else "$pkg|$user"

    fun cleanGrid(text: String): String? {
        val rows = text.trim('\n').lines().map { it.trimEnd('\r', ' ') }
        if (rows.size != 11 || rows.any { it.length != 11 || it.any { c -> c !in "X.x#" } }) return null
        val grid = rows.joinToString("\n") { row -> row.map { if (it == '.') '.' else 'X' }.joinToString("") }
        return grid.takeIf { 'X' in it }
    }

    fun readApps(saved: String?): Map<String, AppIcon> {
        val o = saved?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyMap()
        return o.keys().asSequence().mapNotNull { key ->
            val a = o.optJSONObject(key) ?: return@mapNotNull null
            val look = AppIcon(a.optString("icon").ifEmpty { null }, a.optString("grid").ifEmpty { null }?.let(::cleanGrid),
                a.optString("color").ifEmpty { null }?.let(HomeColors::clean)?.takeIf { it != HomeColors.AUTO }, a.optBoolean("count", true))
            if (look.own) null else key to look
        }.toMap()
    }

    fun writeApps(apps: Map<String, AppIcon>): String = JSONObject().apply {
        apps.filterValues { !it.own }.forEach { (key, a) ->
            put(key, JSONObject().apply {
                a.icon?.let { put("icon", it) }
                a.grid?.let { put("grid", it) }
                a.color?.let { put("color", it) }
                if (!a.count) put("count", false)
            })
        }
    }.toString()
}
