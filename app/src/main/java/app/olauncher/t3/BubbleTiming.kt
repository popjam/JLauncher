package app.olauncher.t3

import org.json.JSONObject
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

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
    val hold: String = HOLD_LINE,
) {
    val wanted: Boolean get() = on && kinds?.isEmpty() != true && (hold == HOLD_LINE || alone)

    fun allows(line: BubbleLine) = kinds == null || line.kind in kinds

    companion object {
        const val HOLD_LINE = "line"
        const val HOLD_ANIMATION = "animation"
        const val HOLD_SETTINGS = "settings"
        const val HOLD_NOTHING = "nothing"
        const val PERSONAL = "personal"

        fun of(settings: T3ServerSettings?, animates: Boolean): BubbleSettings {
            fun value(name: String) = T3ServerSettingsRules.valueOf(settings, "assistant.$name")
            fun on(name: String) = value(name) as? Boolean ?: true
            fun number(name: String, fallback: Int) = T3ServerSettingsRules.intValue(settings, "assistant.$name", fallback)
            val known = settings?.get("assistant.bubble") != null
            return BubbleSettings(known && on("bubble"), on("bubbleTyping"), on("bubbleAlone"), number("bubblesPerWeek", 2), number("bubblesPerDay", 1),
                value("bubbleQuietFrom") as? String ?: "23:00", value("bubbleQuietTo") as? String ?: "07:00", number("bubbleReady", 1).coerceIn(1, 5),
                settings?.get("assistant.bubbleKindsOn")?.let { T3ServerSettingsRules.texts(it.value).toSet() },
                value("avatarHoldDoes") as? String ?: if (animates) HOLD_ANIMATION else HOLD_SETTINGS)
        }
    }
}

object BubbleHabits {

    const val MOST = 12
    private val PRIVATE = listOf("pharmac", "chemist", "health", "medical", "doctor", "dental", "clinic", "hospital", "psych", "transfer", "payment", "bank", "loan", "adult", "gambl", "bet")

    data class Bought(val shop: String, val category: String?, val date: LocalDate)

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
            .filter { b -> b.shop.isNotBlank() && b.shop.length <= 40 && !b.category.isNullOrBlank() && PRIVATE.none { it in "${b.shop} ${b.category}".lowercase() } }
            .groupBy { it.shop }.filter { it.value.size >= 2 }.entries.sortedByDescending { it.value.size }.take(5)
            .forEach { (shop, times) -> out += "has bought from $shop ${if (times.size >= 4) "many times" else "more than once"} lately (${times.first().category!!.lowercase()})" }
        return out.take(MOST)
    }
}
