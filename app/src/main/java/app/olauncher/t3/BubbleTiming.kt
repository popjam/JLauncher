package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

data class BubbleClock(val next: Long = 0L, val perWeek: Int = 0, val day: String = "", val today: Int = 0, val spokeAt: Long = 0L, val asked: Boolean = false) {

    fun json(): String = JSONObject().put("next", next).put("perWeek", perWeek).put("day", day).put("today", today).put("spokeAt", spokeAt).put("asked", asked).toString()

    companion object {
        fun parse(text: String?): BubbleClock = runCatching {
            val o = JSONObject(text ?: return BubbleClock())
            BubbleClock(o.optLong("next"), o.optInt("perWeek"), o.optString("day"), o.optInt("today"), o.optLong("spokeAt"), o.optBoolean("asked"))
        }.getOrDefault(BubbleClock())
    }
}

object BubbleTiming {

    private const val WEEK = 7L * 24 * 60 * 60_000
    private const val SOONEST = 15L * 60_000
    const val ALARM_NEAR = 20L * 60_000

    fun gap(perWeek: Int, share: Double): Long = SOONEST + ((2 * WEEK / perWeek.coerceAtLeast(1) - SOONEST).coerceAtLeast(0) * share).toLong()

    fun set(clock: BubbleClock, perWeek: Int, now: Long, share: () -> Double = { SecureRandom().nextDouble() }): BubbleClock =
        if (clock.next > 0L && clock.perWeek == perWeek && clock.next - now <= gap(perWeek, 1.0)) clock
        else clock.copy(next = now + gap(perWeek, share()), perWeek = perWeek)

    fun quiet(time: LocalTime, from: String?, to: String?): Boolean {
        val start = runCatching { LocalTime.parse(from) }.getOrNull() ?: return false
        val end = runCatching { LocalTime.parse(to) }.getOrNull() ?: return false
        if (start == end) return false
        return if (start < end) time >= start && time < end else time >= start || time < end
    }

    private fun date(now: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

    fun due(clock: BubbleClock, perDay: Int, now: Long, zone: ZoneId): Boolean =
        clock.asked || clock.next in 1..now && (clock.day != date(now, zone).toString() || clock.today < perDay)

    fun spoke(clock: BubbleClock, perWeek: Int, now: Long, zone: ZoneId, share: () -> Double = { SecureRandom().nextDouble() }): BubbleClock {
        val day = date(now, zone).toString()
        return BubbleClock(now + gap(perWeek, share()), perWeek, day, if (clock.day == day) clock.today + 1 else 1, now)
    }
}

data class BubbleSettings(
    val on: Boolean = true,
    val typing: Boolean = true,
    val alone: Boolean = true,
    val perWeek: Int = 2,
    val perDay: Int = 1,
    val quietFrom: String = "23:00",
    val quietTo: String = "07:00",
    val ready: Int = 1,
    val kinds: Set<String>? = null,
    val sources: Set<String>? = null,
    val hold: String = HOLD_LINE,
) {
    val wanted: Boolean get() = on && kinds?.isEmpty() != true && (hold == HOLD_LINE || alone)

    fun allows(line: BubbleLine) = speaks(line.kind)

    fun speaks(kind: String) = kinds == null || kind in kinds

    fun uses(source: String) = speaks(PERSONAL) && on(source)

    fun remembers(source: String) = speaks(MEMORY) && on(source)

    private fun on(source: String) = sources == null || source in sources

    companion object {
        const val HOLD_LINE = "line"
        const val HOLD_ANIMATION = "animation"
        const val HOLD_SETTINGS = "settings"
        const val HOLD_NOTHING = "nothing"
        const val PERSONAL = "personal"
        const val MEMORY = "memory"
        const val JOURNAL = "journal"
        const val WILDLIFE = "sighting"
        const val SCREEN = "screen"
        const val SPENDING = "spending"
        const val NOTIFICATIONS = "notifications"

        fun of(settings: T3ServerSettings?, animates: Boolean): BubbleSettings {
            fun value(name: String) = T3ServerSettingsRules.valueOf(settings, "assistant.$name")
            fun on(name: String) = value(name) as? Boolean ?: true
            fun number(name: String, fallback: Int) = T3ServerSettingsRules.intValue(settings, "assistant.$name", fallback)
            val known = settings?.get("assistant.bubble") != null
            return BubbleSettings(known && on("bubble"), on("bubbleTyping"), on("bubbleAlone"), number("bubblesPerWeek", 2), number("bubblesPerDay", 1),
                value("bubbleQuietFrom") as? String ?: "23:00", value("bubbleQuietTo") as? String ?: "07:00", number("bubbleReady", 1).coerceIn(1, 5),
                settings?.get("assistant.bubbleLevels")?.let { s -> T3ServerSettingsRules.levelsOf(s).filterValues { it != T3ServerSettingsRules.LEVEL_OFF }.keys },
                settings?.get("assistant.bubbleSourcesOn")?.let { T3ServerSettingsRules.texts(it.value).toSet() },
                value("avatarHoldDoes") as? String ?: if (animates) HOLD_ANIMATION else HOLD_SETTINGS)
        }
    }
}

data class LineMemory(val day: String = "", val once: Set<String> = emptySet(), val items: Map<String, Long> = emptyMap()) {

    fun onceOn(today: LocalDate): Set<String> = if (day == today.toString()) once else emptySet()

    fun shown(line: BubbleLine, today: LocalDate): LineMemory {
        val now = today.toEpochDay()
        val kept = items.filterValues { now - it in 0 until DAYS } - setOfNotNull(line.item)
        val next = if (line.item == null) kept else kept + (line.item to now)
        return LineMemory(today.toString(), onceOn(today) + setOfNotNull(line.kind.takeIf { line.once }), next.entries.toList().takeLast(MOST).associate { it.key to it.value })
    }

    fun json(): String = JSONObject().put("day", day).put("once", JSONArray(once.toList()))
        .put("items", JSONArray(items.map { JSONObject().put("item", it.key).put("day", it.value) })).toString()

    companion object {
        const val DAYS = 7
        const val MOST = 100

        fun parse(text: String?): LineMemory = runCatching {
            val o = JSONObject(text ?: return LineMemory())
            val once = o.getJSONArray("once")
            val items = o.getJSONArray("items")
            LineMemory(o.optString("day"), (0 until once.length()).map { once.getString(it) }.toSet(),
                (0 until items.length()).associate { i -> items.getJSONObject(i).let { it.getString("item") to it.getLong("day") } })
        }.getOrDefault(LineMemory())
    }
}

data class LineAsk(val name: String, val habits: List<String>, val skip: Set<String>, val seen: Set<String>, val day: LocalDate, val zone: ZoneId, val near: Pair<Double, Double>?,
    val journal: Pair<LocalDate, String>? = null) {

    fun json(): JSONObject = JSONObject().put("name", name).put("day", day.toString()).put("dayEnds", day.plusDays(1).atStartOfDay(zone).toInstant().toString()).put("pictures", true).put("long", true).apply {
        if (habits.isNotEmpty()) put("habits", JSONArray(habits))
        if (skip.isNotEmpty()) put("skip", JSONArray(skip.toList()))
        if (seen.isNotEmpty()) put("seen", JSONArray(seen.toList()))
        journal?.let { (date, text) -> put("journal", JSONObject().put("day", date.toString()).put("text", text)) }
        near?.let { (lat, lon) -> put("near", JSONObject().put("lat", lat).put("lon", lon)) }
    }

    companion object {
        private const val OLD_DAYS = 1L
        private const val NOTE_LEAST = 60
        private const val NOTE_MOST = 18_000

        fun oldNote(notes: Map<String, String?>, today: LocalDate, pick: (Int) -> Int): Pair<LocalDate, String>? {
            val old = notes.mapNotNull { (key, note) ->
                val date = runCatching { LocalDate.parse(key) }.getOrNull()?.takeIf { it < today.minusDays(OLD_DAYS) }
                if (date == null || note == null || note.length < NOTE_LEAST) null else date to note.take(NOTE_MOST)
            }.sortedBy { it.first }
            return if (old.isEmpty()) null else old[pick(old.size)]
        }

        fun rough(lat: Float, lon: Float): Pair<Double, Double>? = if (lat.isNaN() || lon.isNaN()) null else rough(lat) to rough(lon)

        private fun rough(degrees: Float) = (degrees * 5).roundToInt() / 5.0
    }
}

object BubbleHabits {

    const val MOST = 12
    private const val HOUR = 60 * 60_000L
    private val PRIVATE = listOf("pharmac", "chemist", "health", "medical", "doctor", "dental", "clinic", "hospital", "psych", "transfer", "payment", "bank", "loan", "adult", "gambl", "bet",
        "medic", "fertil", "period", "flo ", "clue", "therap", "tinder", "bumble", "hinge", "grindr", "dating", "feeld", "paypal", "wise", "invest", "crypto", "mygov", "authenticator",
        "password", "sex", "porn", "sober", "wallet")

    data class Bought(val shop: String, val category: String?, val date: LocalDate)

    data class Noise(val app: String, val count: Int, val opened: Int, val swiped: Int)

    private fun isPrivate(name: String) = "$name ".lowercase().let { text -> PRIVATE.any { it in text } }

    private fun named(name: String) = name.isNotBlank() && name.length <= 40 && !isPrivate(name)

    fun apps(today: LocalDate, used: Map<LocalDate, Map<String, Long>>): List<String> {
        fun total(days: LongRange) = days.mapNotNull { used[today.minusDays(it)] }.flatMap { it.entries }.filter { named(it.key) }
            .groupBy({ it.key }, { it.value }).mapValues { it.value.sum() }
        if ((1..7L).count { today.minusDays(it) in used } < 5) return emptyList()
        val late = total(1..7L)
        val out = ArrayList<String>()
        val most = late.maxByOrNull { it.value }?.takeIf { it.value >= 2 * HOUR }
        most?.let { out += "has used ${it.key} more than any other app this past week" }
        if ((8..14L).count { today.minusDays(it) in used } < 5) return out
        val before = total(8..14L)
        late.filter { (name, ms) -> ms >= 2 * HOUR && ms > 1.6 * (before[name] ?: 0L) }.maxByOrNull { it.value - (before[it.key] ?: 0L) }
            ?.let { out += if (it.key in before) "has been using ${it.key} much more lately than before" else "has started using ${it.key} a lot lately" }
        before.filter { (name, ms) -> ms >= 2 * HOUR && (late[name] ?: 0L) < 0.5 * ms }.maxByOrNull { it.value - (late[it.key] ?: 0L) }
            ?.let { out += "has been using ${it.key} much less lately than before" }
        return out
    }

    fun noise(all: List<Noise>): List<String> {
        val fine = all.filter { named(it.app) }
        val out = ArrayList<String>()
        fine.maxByOrNull { it.count }?.takeIf { it.count >= 20 }?.let { out += "gets more notifications from ${it.app} than from any other app" }
        fine.filter { it.swiped >= 10 && it.swiped >= 4 * (it.opened + 1) }.maxByOrNull { it.swiped }
            ?.let { out += "swipes away nearly every notification from ${it.app} without opening it" }
        return out
    }

    private fun trend(days: Map<LocalDate, Long>, today: LocalDate): Double? {
        val late = (1..7L).mapNotNull { days[today.minusDays(it)] }
        val before = (8..14L).mapNotNull { days[today.minusDays(it)] }
        if (late.size < 5 || before.size < 5) return null
        val was = before.average()
        return if (was <= 0) null else late.average() / was - 1
    }

    fun notes(today: LocalDate, screen: Map<LocalDate, Long>, lateNights: Map<LocalDate, Boolean>, spend: Map<LocalDate, Long>, bought: List<Bought>): List<String> {
        val out = ArrayList<String>()
        trend(screen, today)?.let {
            if (it <= -0.15) out += "has spent less time on the phone lately than before"
            if (it >= 0.2) out += "has spent more time on the phone lately than before"
        }
        val nights = (0..6L).mapNotNull { lateNights[today.minusDays(it)] }
        if (nights.size >= 4) {
            if (nights.count { it } >= 3) out += "has been on the phone late at night a lot lately"
            if (nights.none { it }) out += "has stayed off the phone late at night lately"
        }
        val week = (1..7L).sumOf { spend[today.minusDays(it)] ?: 0L }
        val before = (8..14L).sumOf { spend[today.minusDays(it)] ?: 0L }
        if (before > 0 && spend.keys.any { it <= today.minusDays(8) }) {
            if (week < before * 0.75) out += "has been spending less money lately than before"
            if (week > before * 1.35) out += "has been spending more money lately than before"
        }
        bought.filter { it.date > today.minusDays(14) && it.date <= today }
            .filter { b -> b.shop.isNotBlank() && b.shop.length <= 40 && !b.category.isNullOrBlank() && !isPrivate("${b.shop} ${b.category}") }
            .groupBy { it.shop }.filter { it.value.size >= 2 }.entries.sortedByDescending { it.value.size }.take(5)
            .forEach { (shop, times) -> out += "has bought from $shop ${if (times.size >= 4) "many times" else "more than once"} lately (${times.first().category!!.lowercase()})" }
        return out.take(MOST)
    }
}

class LineWait {

    private var then: ((Boolean) -> Unit)? = null

    fun start(then: (ready: Boolean) -> Unit) { this.then = then }

    fun stop() { then = null }

    fun answer(ready: Boolean) {
        val told = then ?: return
        then = null
        told(ready)
    }
}

object BubbleSize {

    const val SMALL = "small"
    const val MEDIUM = "medium"
    const val LARGE = "large"
    val ALL = listOf(SMALL, MEDIUM, LARGE)
    private const val ACROSS = 160f

    fun narrow(box: CellBox) = box.height * 4 > box.width * 5

    fun cell(width: Int, size: String): Int {
        val share = when (size) {
            SMALL -> 2 / 3f
            LARGE -> 4 / 3f
            else -> 1f
        }
        return (width / ACROSS * share).roundToInt().coerceAtLeast(1)
    }
}
