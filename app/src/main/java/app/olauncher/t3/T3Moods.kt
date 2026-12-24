package app.olauncher.t3

import org.json.JSONArray

data class MoodCondition(val signal: String, val above: Double? = null, val below: Double? = null, val from: Int? = null, val to: Int? = null)

data class Mood(val name: String, val label: String, val conditions: List<MoodCondition>)

data class PhoneNow(
    val minute: Int,
    val locked: Boolean = false,
    val listening: Boolean = false,
    val bedtimeMode: Boolean = false,
    val charging: Boolean = false,
    val battery: Int? = null,
    val screenMinutes: Int? = null,
)

data class Portrait(val drawing: AvatarDrawing, val sign: AvatarDrawing?, val mood: String?, val why: String?) {
    val moves: List<AvatarFrame> get() = if (sign == null) drawing.hold else emptyList()
}

enum class AvatarPause { BATTERY_SAVER, STILL_MOOD }

object T3Moods {

    const val NORMAL = "normal"
    const val MIDDLE = "level-3"
    const val MOVES_OFF = "off"
    const val MOVES_HOME = "home"
    const val MOVES_SOMETIMES = "sometimes"
    const val MOVES_ALWAYS = "always"
    const val STATES_FRESH_MS = 60L * 60 * 1000

    private const val BEDTIME = "bedtimeMode"
    private const val CHARGING = "charging"
    private const val BATTERY = "battery"
    private const val SCREEN = "screenMinutes"
    private val REPORTED = setOf(BEDTIME, CHARGING, BATTERY, SCREEN)
    private val NEEDS_MACHINE = setOf("thinking")

    fun minuteOf(text: String?): Int? {
        val parts = text?.split(':') ?: return null
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return if (h in 0..24 && m in 0..59) (h * 60 + m) % (24 * 60) else null
    }

    fun parse(json: String?): List<Mood> {
        val a = runCatching { JSONArray(json ?: return emptyList()) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val w = o.optJSONArray("when")
            val conditions = if (w == null) emptyList() else (0 until w.length()).mapNotNull { n ->
                val c = w.optJSONObject(n) ?: return@mapNotNull null
                fun number(key: String) = (c.opt(key) as? Number)?.toDouble()
                MoodCondition(c.optString("signal"), number("above"), number("below"), minuteOf(c.optString("from")), minuteOf(c.optString("to")))
            }
            Mood(name, o.optString("label"), conditions)
        }
    }

    private fun within(value: Int?, c: MoodCondition): Boolean =
        value != null && (c.above == null || value >= c.above) && (c.below == null || value < c.below)

    fun inClock(minute: Int, from: Int, to: Int): Boolean =
        if (from <= to) minute >= from && minute < to else minute >= from || minute < to

    fun holds(c: MoodCondition, phone: PhoneNow): Boolean = when (c.signal) {
        "clock" -> c.from != null && c.to != null && inClock(phone.minute, c.from, c.to)
        "locked" -> phone.locked
        "listening" -> phone.listening
        BEDTIME -> phone.bedtimeMode
        CHARGING -> phone.charging
        BATTERY -> !phone.charging && within(phone.battery, c)
        SCREEN -> within(phone.screenMinutes, c)
        else -> false
    }

    fun serverOn(states: List<AssistantState>, now: Long, readAt: Long, availability: String?): Map<String, AssistantState> {
        val away = availability == "offline" || availability == "restarting"
        return states.filter { s ->
            !s.phone && (if (s.until != null) s.until > now else now - readAt < STATES_FRESH_MS) && !(away && s.name in NEEDS_MACHINE)
        }.associateBy { it.name }
    }

    fun pick(moods: List<Mood>, avatar: Avatar, signs: Avatar?, phone: PhoneNow, server: Map<String, AssistantState>): Portrait? {
        val normal = avatar.moods[NORMAL]
        for (mood in moods) {
            val state = server[mood.name]
            if (state == null && mood.conditions.none { holds(it, phone) }) continue
            val own = avatar.moods[mood.name] ?: if (mood.name == MIDDLE) normal else null
            val why = state?.why ?: mood.label.takeIf { it.isNotBlank() }
            if (own != null) return Portrait(own, null, mood.name, why)
            val sign = signs?.moods?.get(mood.name)
            if (sign != null && normal != null) return Portrait(normal, sign, mood.name, why)
        }
        return normal?.let { Portrait(it, null, null, null) }
    }

    fun paused(mode: String?, portrait: Portrait?, batterySaver: Boolean, movesInSaver: Boolean): AvatarPause? = when {
        mode == null || mode == MOVES_OFF || portrait == null -> null
        batterySaver && !movesInSaver -> AvatarPause.BATTERY_SAVER
        portrait.moves.isEmpty() -> AvatarPause.STILL_MOOD
        else -> null
    }

    fun levels(avatar: Avatar): List<AvatarDrawing>? =
        (1..5).map { avatar.moods["level-$it"] ?: (if (it == 3) avatar.moods[NORMAL] else null) ?: return null }

    fun reported(moods: List<Mood>, phone: PhoneNow): String =
        moods.filter { m -> m.conditions.any { it.signal in REPORTED && holds(it, phone) } }.joinToString(",") { it.name }

    fun watchesScreen(moods: List<Mood>): Boolean = moods.any { m -> m.conditions.any { it.signal == SCREEN } }

    fun avatarName(schedule: List<AssistantFaceAt>, avatar: String?, now: Long): String? {
        val entry = schedule.lastOrNull { it.at <= now }
        return if (entry != null) entry.avatar else avatar
    }
}
