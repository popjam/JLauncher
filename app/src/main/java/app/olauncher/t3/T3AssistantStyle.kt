package app.olauncher.t3

import org.json.JSONObject
import kotlin.math.pow

data class AssistantBubbleStyle(val fill: Int?, val text: Int?, val border: Int?, val size: Int, val corner: Int, val pad: Int)
data class AssistantAvatarStyle(val shown: Boolean, val size: Int, val face: Int, val shape: String, val fill: Int?, val place: String)
data class AssistantLabelStyle(val shown: Boolean, val place: String, val fill: Int?, val text: Int?, val size: Int, val corner: Int)
data class AssistantWorkingStyle(val shown: Boolean, val kind: String, val words: String, val ms: Int)
data class AssistantTimeStyle(val shown: Boolean, val text: Int?, val size: Int)
data class AssistantInputStyle(val fill: Int?, val text: Int?, val border: Int?, val corner: Int)

data class AssistantStyle(
    val name: String?,
    val saved: List<String>,
    val pageFill: Int?,
    val gap: Int,
    val user: AssistantBubbleStyle,
    val assistant: AssistantBubbleStyle,
    val avatar: AssistantAvatarStyle,
    val label: AssistantLabelStyle,
    val working: AssistantWorkingStyle,
    val time: AssistantTimeStyle,
    val input: AssistantInputStyle,
)

object T3AssistantStyles {

    private val AMBER_FILL = 0xFF4F3710.toInt()
    private val GREY_FILL = 0xFF1E1E1E.toInt()
    private val OUTLINE = 0xFF4A4A4A.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val BLACK = 0xFF000000.toInt()
    private const val MIN_CONTRAST = 4.5
    private val HEX = Regex("^#[0-9A-Fa-f]{6}$")

    val DEFAULT = AssistantStyle(
        null, emptyList(), null, 6,
        AssistantBubbleStyle(AMBER_FILL, null, null, 16, 18, 14),
        AssistantBubbleStyle(GREY_FILL, null, null, 16, 18, 14),
        AssistantAvatarStyle(true, 104, 58, "circle", GREY_FILL, "centre"),
        AssistantLabelStyle(true, "edge", AMBER_FILL, null, 16, 12),
        AssistantWorkingStyle(true, "dots", "", 400),
        AssistantTimeStyle(true, null, 13),
        AssistantInputStyle(null, null, OUTLINE, 22),
    )

    private fun hex(s: Any?): Int? = (s as? String)?.takeIf { HEX.matches(it) }?.let { (0xFF000000.toInt()) or it.substring(1).toInt(16) }

    private fun JSONObject.colour(name: String, default: Int?): Int? {
        val v = opt(name) as? String ?: return default
        return if (v == "none") null else hex(v) ?: default
    }

    private fun JSONObject.pageColour(name: String, default: Int?): Int? {
        val v = opt(name) as? String ?: return default
        return if (v == "none" || v == "auto") null else hex(v) ?: default
    }

    private fun JSONObject.ink(name: String, default: Int?): Int? {
        val v = opt(name) as? String ?: return default
        return if (v == "auto") null else hex(v) ?: default
    }

    private fun JSONObject.number(name: String, range: IntRange, default: Int): Int {
        val v = opt(name) as? Number ?: return default
        val d = v.toDouble()
        return if (d >= range.first && d <= range.last) Math.round(d).toInt() else default
    }

    private fun JSONObject.flag(name: String, default: Boolean): Boolean = opt(name) as? Boolean ?: default

    private fun JSONObject.choice(name: String, among: List<String>, default: String): String = (opt(name) as? String)?.takeIf { it in among } ?: default

    private fun bubble(o: JSONObject, d: AssistantBubbleStyle) = AssistantBubbleStyle(o.colour("fill", d.fill), o.ink("text", d.text),
        o.colour("border", d.border), o.number("size", 12..28, d.size), o.number("corner", 0..28, d.corner), o.number("pad", 4..24, d.pad))

    fun parse(json: String?): AssistantStyle {
        val root = json?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return DEFAULT
        val parts = root.optJSONObject("parts") ?: JSONObject()
        fun part(name: String) = parts.optJSONObject(name) ?: JSONObject()
        val d = DEFAULT
        val page = part("page")
        val avatar = part("avatar")
        val label = part("label")
        val working = part("working")
        val time = part("time")
        val input = part("input")
        val size = avatar.number("size", 24..140, d.avatar.size)
        val saved = root.optJSONArray("saved")?.let { a -> (0 until a.length()).mapNotNull { (a.opt(it) as? String)?.takeIf { n -> n.isNotBlank() } } }.orEmpty()
        return AssistantStyle(
            (root.opt("name") as? String)?.takeIf { it.isNotBlank() },
            saved,
            page.pageColour("fill", d.pageFill),
            page.number("gap", 2..24, d.gap),
            bubble(part("user"), d.user),
            bubble(part("assistant"), d.assistant),
            AssistantAvatarStyle(avatar.flag("shown", d.avatar.shown), size, minOf(avatar.number("face", 20..130, d.avatar.face), size),
                avatar.choice("shape", listOf("none", "circle", "square"), d.avatar.shape), avatar.colour("fill", d.avatar.fill),
                avatar.choice("place", listOf("left", "centre", "right"), d.avatar.place)),
            AssistantLabelStyle(label.flag("shown", d.label.shown), label.choice("place", listOf("edge", "below", "beside"), d.label.place),
                label.colour("fill", d.label.fill), label.ink("text", d.label.text), label.number("size", 12..28, d.label.size),
                label.number("corner", 0..20, d.label.corner)),
            AssistantWorkingStyle(working.flag("shown", d.working.shown), working.choice("kind", listOf("dots", "words"), d.working.kind),
                (working.opt("words") as? String)?.takeIf { it.length <= 30 } ?: d.working.words, working.number("ms", 300..2000, d.working.ms)),
            AssistantTimeStyle(time.flag("shown", d.time.shown), time.ink("text", d.time.text), time.number("size", 10..20, d.time.size)),
            AssistantInputStyle(input.colour("fill", d.input.fill), input.ink("text", d.input.text), input.colour("border", d.input.border),
                input.number("corner", 0..28, d.input.corner)),
        )
    }

    private fun luminance(c: Int): Double {
        fun channel(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel((c shr 16) and 0xFF) + 0.7152 * channel((c shr 8) and 0xFF) + 0.0722 * channel(c and 0xFF)
    }

    fun contrast(a: Int, b: Int): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    fun readable(background: Int): Int = if (contrast(WHITE, background) >= contrast(BLACK, background)) WHITE else BLACK

    fun textOn(given: Int?, fill: Int?, page: Int): Int {
        val background = fill ?: page
        return if (given != null && contrast(given, background) >= MIN_CONTRAST) given else readable(background)
    }

    fun accentOn(accent: Int, text: Int, fill: Int?, page: Int): Int = if (contrast(accent, fill ?: page) >= 3.0) accent else text
}
