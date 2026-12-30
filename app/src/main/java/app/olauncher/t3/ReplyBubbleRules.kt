package app.olauncher.t3

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.roundToInt

object ReplyBubbleRules {

    enum class Mode(val wire: String) {
        OFF("off"), SIDE_BUTTON("sideButton"), REPLIES("replies"), ALL("all");

        companion object { fun of(w: String?) = entries.firstOrNull { it.wire == w } ?: ALL }
    }

    enum class Opens(val wire: String) {
        GLASS("glass"), CHAT("chat");

        companion object { fun of(w: String?) = entries.firstOrNull { it.wire == w } ?: GLASS }
    }

    val SHRINK_SECONDS = listOf(5, 10, 20, 30, 0)
    const val SHRINK_DEFAULT = 10
    const val SHORT_WAIT_MS = 3_000L
    const val APP_NEWS = "app-installed:"
    const val KEPT_SENT = 40
    const val TALLEST = 3

    fun shrinkMs(seconds: Int): Long? = seconds.takeIf { it > 0 }?.let { it * 1_000L }

    fun counts(mode: Mode, messageKind: String?, replyTo: List<String>, sideSent: Set<String>): Boolean = when (mode) {
        Mode.OFF -> false
        Mode.SIDE_BUTTON -> replyTo.any { it in sideSent }
        Mode.REPLIES -> replyTo.isNotEmpty() || messageKind == "reply"
        Mode.ALL -> true
    }

    data class Scene(
        val on: Boolean,
        val counts: Boolean,
        val appNews: Boolean = false,
        val locked: Boolean = false,
        val screen: Boolean = true,
        val service: Boolean = true,
        val chatShown: Boolean = false,
        val blockScreen: Boolean = false,
        val call: Boolean = false,
        val bedtime: Boolean = false,
        val quiet: Boolean = false,
        val fullscreen: Boolean = false,
        val sideways: Boolean = false,
        val keyboard: Boolean = false,
        val home: Boolean = false,
        val homeOn: Boolean = true,
        val homeAvatar: Boolean = false,
    )

    enum class Arrival { NONE, BUBBLE, FACE, HOME }

    fun arrival(s: Scene): Arrival = when {
        !s.on || !s.counts || s.appNews || s.locked || !s.screen -> Arrival.NONE
        s.chatShown || s.blockScreen || s.call || s.bedtime -> Arrival.NONE
        s.home -> if (s.homeOn && s.homeAvatar && !s.quiet) Arrival.HOME else Arrival.NONE
        !s.service -> Arrival.NONE
        s.quiet || s.fullscreen || s.sideways || s.keyboard -> Arrival.FACE
        else -> Arrival.BUBBLE
    }

    data class Faces(val pinned: Boolean, val message: Boolean, val locked: Boolean, val screen: Boolean, val chatShown: Boolean,
                     val blockScreen: Boolean, val picture: Boolean, val homeAvatar: Boolean)

    fun faceShows(f: Faces): Boolean =
        (f.pinned || f.message && !f.locked) && f.screen && !f.chatShown && !f.blockScreen && !f.picture && !f.homeAvatar

    fun marksRead(whole: Boolean, id: String, chat: List<AssistantMessage>): Boolean {
        val m = chat.firstOrNull { it.id == id } ?: return false
        if (!whole || m.fromUser || m.read) return false
        if (m.pictures.isNotEmpty() || m.sounds.isNotEmpty() || m.jobs.isNotEmpty() || m.threads.isNotEmpty()) return false
        return T3Assistant.onlyUnread(chat, id)
    }

    fun goneFor(shown: String?, resolved: String?): Boolean = shown != null && (resolved == null || resolved == shown)

    data class Words(val text: String, val whole: Boolean)

    fun words(body: String, short: String?, fits: (String) -> Boolean): Words? {
        val own = clean(short ?: body)
        if (own.isEmpty()) return null
        val cut = cut(own, fits)
        return Words(cut, short == null && cut == own && !body.trimEnd().endsWith("…"))
    }

    fun cut(text: String, fits: (String) -> Boolean): String {
        if (fits(text)) return text
        val sentences = text.split(Regex("(?<=[.!?]) "))
        for (count in sentences.size - 1 downTo 1) {
            val kept = sentences.take(count).joinToString(" ")
            if (fits(kept)) return kept
        }
        val words = text.split(' ')
        var low = 1
        var high = words.size - 1
        var best: String? = null
        while (low <= high) {
            val middle = (low + high) / 2
            val kept = words.take(middle).joinToString(" ").trimEnd('.', ',', ';', ':', '-', ' ') + "..."
            if (fits(kept)) {
                best = kept
                low = middle + 1
            } else high = middle - 1
        }
        return best ?: (text.take(12) + "...")
    }

    private val FENCE = Regex("(?s)```.*?(```|$)")
    private val IMAGE = Regex("!\\[[^\\]]*]\\([^)]*\\)")
    private val LINK = Regex("\\[([^\\]]*)]\\([^)]*\\)")
    private val TABLE_RULE = Regex("^\\s*\\|?[\\s:|-]*-{2,}[\\s:|-]*$")
    private val HEADING = Regex("^\\s{0,3}(#{1,6}|>+)\\s+")
    private val BULLET = Regex("^\\s*[-*+•‣◦]\\s+")
    private val PAIRED = listOf(Regex("\\*\\*(.+?)\\*\\*"), Regex("__(.+?)__"), Regex("~~(.+?)~~"),
        Regex("(?<![\\w*])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![\\w*])"), Regex("(?<![\\w_])_(?!\\s)(.+?)(?<!\\s)_(?![\\w_])"), Regex("`([^`]*)`"))
    private val SIGNS = mapOf('’' to "'", '‘' to "'", '‚' to "'", '′' to "'", '“' to "\"", '”' to "\"", '„' to "\"", '″' to "\"",
        '–' to "-", '—' to "-", '―' to "-", '‑' to "-", '−' to "-", '…' to "...", '•' to "-", '·' to "-", '×' to "x", '→' to "->", '←' to "<-",
        '½' to "1/2", '¼' to "1/4", '¾' to "3/4", ' ' to " ", ' ' to " ", '\t' to " ")

    fun clean(text: String): String {
        val lines = FENCE.replace(text, " ").split('\n').mapNotNull { raw ->
            if (TABLE_RULE.matches(raw) && '-' in raw && ('|' in raw || raw.trim().length > 2)) return@mapNotNull null
            var line = raw
            if (line.trimStart().startsWith("|")) line = line.trim().trim('|').split('|').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
            line = HEADING.replace(line, "")
            line = BULLET.replace(line, "- ")
            line = IMAGE.replace(line, "")
            line = LINK.replace(line, "$1")
            PAIRED.forEach { line = it.replace(line, "$1") }
            line
        }
        val joined = lines.joinToString(" ")
        val signed = StringBuilder()
        joined.forEach { c -> signed.append(SIGNS[c] ?: c.toString()) }
        val plain = Normalizer.normalize(signed, Normalizer.Form.NFD)
        val out = StringBuilder()
        plain.forEach { c -> if (c == ' ' || BubbleFont.glyph(c) != null) out.append(c) }
        return out.toString().split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    }

    data class Screen(val width: Int, val height: Int, val top: Int, val bottom: Int) {
        val room get() = height - top - bottom
    }

    data class Spot(val right: Boolean, val share: Float)

    val START = Spot(false, 0.92f)

    fun faceX(screen: Screen, spot: Spot, size: Int, margin: Int): Int = if (spot.right) screen.width - size - margin else margin

    fun faceY(screen: Screen, spot: Spot, size: Int, keyboardTop: Int? = null): Int {
        val y = screen.top + (spot.share.coerceIn(0f, 1f) * (screen.room - size).coerceAtLeast(0)).roundToInt()
        val most = keyboardTop?.let { it - size } ?: return y
        return y.coerceAtMost(most.coerceAtLeast(screen.top))
    }

    fun dropped(screen: Screen, size: Int, x: Int, y: Int): Spot {
        val free = (screen.room - size).coerceAtLeast(1)
        return Spot(x + size / 2 > screen.width / 2, ((y - screen.top) / free.toFloat()).coerceIn(0f, 1f))
    }

    fun below(screen: Screen, faceY: Int, size: Int): Boolean = faceY + size / 2 < screen.top + screen.room / 2

    enum class Zone { LOCK, DISMISS }

    fun zoneCentre(screen: Screen, zone: Zone, size: Int): Pair<Int, Int> =
        screen.width / 2 to if (zone == Zone.LOCK) screen.top + size else screen.height - screen.bottom - size

    fun zone(screen: Screen, x: Int, y: Int, size: Int): Zone? = Zone.entries.firstOrNull { zone ->
        val (cx, cy) = zoneCentre(screen, zone, size)
        val dx = (x - cx).toDouble()
        val dy = (y - cy).toDouble()
        dx * dx + dy * dy <= (size * 1.1) * (size * 1.1)
    }

    enum class Gesture { NONE, SWIPE, DRAG }

    fun gesture(dx: Float, dy: Float, heldMs: Long, slop: Int, holdMs: Long): Gesture = when {
        heldMs >= holdMs -> Gesture.DRAG
        abs(dx) > slop && abs(dx) > abs(dy) -> Gesture.SWIPE
        else -> Gesture.NONE
    }

    fun swiped(dx: Float, size: Int): Boolean = abs(dx) > size * 0.6f
}
