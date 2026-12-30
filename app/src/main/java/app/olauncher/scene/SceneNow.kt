package app.olauncher.scene

import app.olauncher.helper.Sky
import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay
import kotlin.math.ceil

enum class SceneLight { DAY, EVENING, NIGHT }

data class SceneLook(
    val light: SceneLight = SceneLight.DAY,
    val sky: Sky? = null,
    val money: Float? = null,
    val screen: Int? = null,
    val locked: Boolean = false,
    val asleep: Boolean = false,
    val working: Boolean = false,
    val music: Boolean = false,
    val alarm: Boolean = false,
    val bulbs: Int? = null,
    val candle: Boolean = false,
    val special: Boolean = false,
    val boxes: Boolean = false,
    val suitcase: Boolean = false,
    val next: String? = null,
)

object SceneRules {

    const val LOW_BATTERY = 10
    const val BOXES_MS = 60 * 60_000L
    const val STEPS = 5
    private const val EVENING_BEFORE = 60
    private const val EVENING_AFTER = 25
    private const val MORNING_BEFORE = 20
    private const val MORNING_AFTER = 35
    private const val ALARM_EVENING = 18
    private const val DAY_MS = 24 * 60 * 60_000L
    private val RISE = LocalTime.of(6, 30)
    private val SET = LocalTime.of(19, 0)
    private val SPECIAL = setOf(MonthDay.of(12, 24), MonthDay.of(12, 25), MonthDay.of(12, 26), MonthDay.of(12, 31), MonthDay.of(1, 1), MonthDay.of(10, 31))

    fun light(at: LocalTime, sunrise: LocalTime?, sunset: LocalTime?): SceneLight {
        val known = sunrise != null && sunset != null && sunrise < sunset
        val rise = (if (known) sunrise!! else RISE).toSecondOfDay() / 60
        val set = (if (known) sunset!! else SET).toSecondOfDay() / 60
        val now = at.toSecondOfDay() / 60
        return when (now) {
            in rise - MORNING_BEFORE until rise + MORNING_AFTER -> SceneLight.EVENING
            in rise + MORNING_AFTER until set - EVENING_BEFORE -> SceneLight.DAY
            in set - EVENING_BEFORE until set + EVENING_AFTER -> SceneLight.EVENING
            else -> SceneLight.NIGHT
        }
    }

    fun special(day: LocalDate, birthday: String? = null) = MonthDay.from(day) in SPECIAL || day == easter(day.year) || isBirthday(day, birthday)

    private fun isBirthday(day: LocalDate, words: String?): Boolean {
        val parts = words?.split('/')?.mapNotNull { it.trim().toIntOrNull() } ?: return false
        return parts.size == 2 && parts[0] == day.dayOfMonth && parts[1] == day.monthValue
    }

    fun easter(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
        val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val n = h + l - 7 * m + 114
        return LocalDate.of(year, n / 31, n % 31 + 1)
    }

    fun frame(count: Int, share: Float?): Int {
        if (share == null || count < 2) return 0
        if (share <= 0f) return count - 1
        return ((1 - share.coerceAtMost(1f)) * (count - 1)).toInt().coerceIn(0, count - 2)
    }

    fun tiredFrame(count: Int, step: Int?): Int = if (step == null || count < 2) 0 else Math.round(step.coerceIn(0, STEPS - 1) * (count - 1f) / (STEPS - 1))

    fun bulbs(level: Int, count: Int) = ceil(level.coerceIn(0, 100) * count / 100.0).toInt().coerceIn(0, count)

    fun alarmShows(next: Long?, now: Long, hour: Int): Boolean {
        val left = (next ?: return false) - now
        return left in 0..DAY_MS && (hour >= ALARM_EVENING || left <= 12 * 60 * 60_000L)
    }

    fun suitcase(starts: List<Long>, now: Long, minutes: Int) = starts.any { it - now in 0..minutes * 60_000L }

    fun wake(wokeAt: Long, touchedAt: Long, now: Long, minutes: Int): Boolean = wokeAt > 0 && now - maxOf(wokeAt, touchedAt) in 0 until minutes * 60_000L

    fun cell(width: Int, height: Int): Int? {
        if (width <= 0 || height <= width) return null
        val cell = width / SceneData.WIDTH
        return cell.takeIf { it >= 1 && it * SceneData.HEIGHT <= height * 0.45f }
    }
}
