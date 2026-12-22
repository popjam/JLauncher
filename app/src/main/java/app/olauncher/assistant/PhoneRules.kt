package app.olauncher.assistant

import java.time.DayOfWeek
import java.time.ZonedDateTime
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

object PhoneRules {

    val DAY_NAMES = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")

    const val MAX_TIMER_SECONDS = 86_400

    fun time(text: String): Pair<Int, Int>? {
        val m = Regex("""(\d{1,2}):(\d{2})""").matchEntire(text.trim()) ?: return null
        val hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].toInt()
        return if (hour < 24 && minute < 60) hour to minute else null
    }

    fun days(names: List<String>?): Set<DayOfWeek>? {
        val out = names.orEmpty().map { name ->
            val i = DAY_NAMES.indexOf(name.trim().lowercase())
            if (i < 0) return null
            DayOfWeek.of(i + 1)
        }
        return out.toSortedSet()
    }

    fun calendarDay(day: DayOfWeek) = day.value % 7 + 1

    fun nextAlarm(now: ZonedDateTime, hour: Int, minute: Int, days: Set<DayOfWeek>): ZonedDateTime =
        (0L..7L).map { now.toLocalDate().plusDays(it).atTime(hour, minute).atZone(now.zone) }
            .first { it.isAfter(now) && (days.isEmpty() || it.dayOfWeek in days) }

    fun volumeIndex(percent: Int, min: Int, max: Int) = (percent * max / 100.0).roundToInt().coerceIn(min, max)

    fun volumePercent(index: Int, max: Int) = if (max <= 0) 0 else (index * 100.0 / max).roundToInt()

    private const val R = 0.5
    private const val A = 0.17883277
    private const val B = 0.28466892
    private const val C = 0.55991073

    fun brightnessLevel(percent: Int, min: Int, max: Int): Int {
        val g = percent.coerceIn(0, 100) / 100.0
        val linear = if (g <= R) (g / R) * (g / R) else exp((g - C) / A) + B
        return (min + (max - min) * linear.coerceIn(0.0, 12.0) / 12.0).roundToInt()
    }

    fun brightnessPercent(level: Int, min: Int, max: Int): Int {
        if (max <= min) return 0
        val linear = (level.coerceIn(min, max) - min) * 12.0 / (max - min)
        val g = if (linear <= 1.0) sqrt(linear) * R else A * ln(linear - B) + C
        return (g * 100).roundToInt().coerceIn(0, 100)
    }
}
