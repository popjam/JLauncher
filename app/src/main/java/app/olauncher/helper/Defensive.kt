package app.olauncher.helper

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.roundToInt
import kotlin.math.roundToLong

object Defensive {

    enum class Habit(val id: String) { SCREEN("screen"), LATE("late"), MORNING("morning"), APP("app"), SPEND("spend") }

    enum class Strictness(val id: String, val threshold: Double, val length: Double, val reaskMs: Long) {
        GENTLE("gentle", 1.25, 0.5, 24 * HOUR),
        STANDARD("standard", 1.0, 1.0, 8 * HOUR),
        FIRM("firm", 0.8, 2.0, 3 * HOUR);

        companion object {
            fun of(id: String?) = values().firstOrNull { it.id == id } ?: STANDARD
        }
    }

    sealed class Fix {
        data class Lockdown(val ms: Long) : Fix()
        data class Nightly(val start: LocalTime, val end: LocalTime, val nights: Int) : Fix()
        data class Mornings(val start: LocalTime, val end: LocalTime, val mornings: Int) : Fix()
        data class Lock(val pkgs: List<String>, val days: Int) : Fix()
    }

    data class Night(val bedtime: LocalDateTime, val wake: LocalDateTime, val lateMs: Long, val morningMs: Long)

    data class Signals(
        val today: LocalDate,
        val totals: Map<LocalDate, Long> = emptyMap(),
        val apps: Map<LocalDate, Map<String, Long>> = emptyMap(),
        val lockable: Map<String, List<String>> = emptyMap(),
        val nights: Map<LocalDate, Night> = emptyMap(),
        val spend: Map<LocalDate, Long> = emptyMap(),
        val weekLimitCents: Long = 0L,
        val shopApps: List<String> = emptyList(),
    )

    data class Suggestion(
        val habit: Habit,
        val key: String,
        val subject: String?,
        val amount: Long,
        val days: Int,
        val of: Int,
        val options: List<Fix>,
        val severity: Double,
    )

    data class RuleState(val snoozedUntil: Long = 0L, val quietUntil: Long = 0L, val countFrom: LocalDate? = null)

    const val HOUR = 60 * 60_000L
    const val DAY = 24 * HOUR

    const val SCREEN_MS = 6 * HOUR
    const val LATE_MS = 15 * 60_000L
    const val MORNING_MS = 20 * 60_000L
    const val APP_MS = 2 * HOUR
    const val NIGHTS = 7
    const val MORNINGS = 7

    private val FALLBACK_BED = LocalTime.of(23, 0)
    private val FALLBACK_WAKE = LocalTime.of(6, 0)

    fun due(signals: Signals, strictness: Strictness, on: Set<Habit>, state: Map<String, RuleState>, now: Long): List<Suggestion> {
        val all = mutableListOf<Suggestion>()
        fun from(key: String) = state[key]?.countFrom
        if (Habit.SCREEN in on) screen(signals, strictness, from(Habit.SCREEN.id))?.let { all += it }
        if (Habit.LATE in on) late(signals, strictness, from(Habit.LATE.id))?.let { all += it }
        if (Habit.MORNING in on) morning(signals, strictness, from(Habit.MORNING.id))?.let { all += it }
        if (Habit.APP in on) all += apps(signals, strictness) { from(appKey(it)) }
        if (Habit.SPEND in on) spend(signals, strictness, from(Habit.SPEND.id))?.let { all += it }
        return all.filter { s -> state[s.key].let { it == null || (now >= it.snoozedUntil && now >= it.quietUntil) } }
            .sortedByDescending { it.severity }
    }

    fun appKey(name: String) = "app:$name"

    val NEVER_LOCKED = setOf("com.t3tools.t3code")

    fun neverLocked(pkg: String) = NEVER_LOCKED.any { Limits.sameFamily(it, pkg) }

    private fun lastDays(today: LocalDate, n: Int, from: LocalDate?) =
        (0 until n).map { today.minusDays(it.toLong()) }.filter { from == null || !it.isBefore(from) }

    fun screen(signals: Signals, strictness: Strictness, from: LocalDate?): Suggestion? {
        val limit = (SCREEN_MS * strictness.threshold).roundToLong()
        val days = lastDays(signals.today, 4, from)
        val over = days.mapNotNull { signals.totals[it]?.takeIf { ms -> ms > limit } }
        if (over.size < 3) return null
        val average = over.average().roundToLong()
        val ratio = average.toDouble() / limit
        val baseHours = (2 + ((ratio - 1) / 0.25).toInt()).coerceAtMost(8) * strictness.length
        val baseMs = (baseHours * HOUR).roundToLong()
        val options = trio(baseMs, 30 * 60_000L, 12 * HOUR, 30 * 60_000L).map { Fix.Lockdown(it) }
        return Suggestion(Habit.SCREEN, Habit.SCREEN.id, null, average, over.size, 4, options, ratio)
    }

    fun apps(signals: Signals, strictness: Strictness, from: (String) -> LocalDate?): List<Suggestion> {
        val limit = (APP_MS * strictness.threshold).roundToLong()
        return signals.lockable.mapNotNull { (name, all) ->
            val pkgs = all.filterNot { neverLocked(it) }
            if (pkgs.isEmpty()) return@mapNotNull null
            val days = lastDays(signals.today, 4, from(name))
            val over = days.mapNotNull { signals.apps[it]?.get(name)?.takeIf { ms -> ms > limit } }
            if (over.size < 3) return@mapNotNull null
            val average = over.average().roundToLong()
            val ratio = average.toDouble() / limit
            val base = when {
                ratio < 1.5 -> 2.0
                ratio < 2.0 -> 3.0
                else -> 5.0
            } * strictness.length
            val options = trio(base.roundToLong().coerceAtLeast(1), 1, 30, 1).map { Fix.Lock(pkgs, it.toInt()) }
            Suggestion(Habit.APP, appKey(name), name, average, over.size, 4, options, ratio)
        }
    }

    fun late(signals: Signals, strictness: Strictness, from: LocalDate?): Suggestion? {
        val limit = (LATE_MS * strictness.threshold).roundToLong()
        val days = lastDays(signals.today, 7, from)
        val over = days.mapNotNull { d -> signals.nights[d]?.takeIf { it.lateMs > limit } }
        if (over.size < 3) return null
        val recent = lastDays(signals.today, 14, null).mapNotNull { signals.nights[it] }
        val bed = (usual(recent.map { it.bedtime.toLocalTime() }) ?: FALLBACK_BED).let { if (evening(it) > evening(FALLBACK_BED)) FALLBACK_BED else it }
        val wake = usual(recent.map { it.wake.toLocalTime() }) ?: FALLBACK_WAKE
        val nights = listOf(3, NIGHTS, 14)
        val average = over.map { it.lateMs }.average().roundToLong()
        return Suggestion(Habit.LATE, Habit.LATE.id, null, average, over.size, 7,
            nights.map { Fix.Nightly(bed, wake, it) }, over.size / 3.0 * (average.toDouble() / limit).coerceAtLeast(1.0))
    }

    fun morning(signals: Signals, strictness: Strictness, from: LocalDate?): Suggestion? {
        val limit = (MORNING_MS * strictness.threshold).roundToLong()
        val days = lastDays(signals.today, 7, from)
        val over = days.mapNotNull { d -> signals.nights[d]?.takeIf { it.morningMs > limit } }
        if (over.size < 3) return null
        val recent = lastDays(signals.today, 14, null).mapNotNull { signals.nights[it]?.wake?.toLocalTime() }
        val wake = usual(recent) ?: FALLBACK_WAKE
        val earliest = roundDown(maxOf(recent.minOrNull() ?: wake, wake.minusMinutes(60).takeIf { it.isBefore(wake) } ?: LocalTime.MIDNIGHT), 30)
        val ends = listOf(30L, 60L, 90L).map { roundUp(wake.plusMinutes(it), 30) }.distinct()
        val average = over.map { it.morningMs }.average().roundToLong()
        return Suggestion(Habit.MORNING, Habit.MORNING.id, null, average, over.size, 7,
            ends.map { Fix.Mornings(earliest, it, MORNINGS) }, over.size / 3.0 * (average.toDouble() / limit).coerceAtLeast(1.0))
    }

    fun spend(signals: Signals, strictness: Strictness, from: LocalDate?): Suggestion? {
        if (signals.weekLimitCents <= 0 || signals.shopApps.isEmpty()) return null
        val week = (signals.weekLimitCents * strictness.threshold).roundToLong()
        val day = week / 7
        val days = lastDays(signals.today, 7, from)
        var run = 0
        var best = 0
        days.sorted().forEach { d -> if ((signals.spend[d] ?: 0L) > day) { run++; best = maxOf(best, run) } else run = 0 }
        val total = days.sumOf { signals.spend[it] ?: 0L }
        if (best < 3 && total <= week) return null
        val ratio = total.toDouble() / week
        val base = (3 * strictness.length).roundToInt().coerceAtLeast(1)
        val options = trio(base.toLong(), 1, 30, 1).map { Fix.Lock(signals.shopApps, it.toInt()) }
        return Suggestion(Habit.SPEND, Habit.SPEND.id, null, total, best, 7, options, ratio.coerceAtLeast(1.0))
    }

    fun trio(base: Long, min: Long, max: Long, step: Long): List<Long> {
        fun fit(v: Long) = ((v + step / 2) / step * step).coerceIn(min, max)
        val mid = fit(base).coerceIn(min + step, max - step)
        val low = fit(mid / 2).coerceAtMost(mid - step)
        val high = fit(mid * 2).coerceAtLeast(mid + step)
        return listOf(low, mid, high)
    }

    fun usual(times: List<LocalTime>): LocalTime? {
        if (times.isEmpty()) return null
        val offsets = times.map { ((it.hour + 24 - 12) % 24) * 60 + it.minute }
        val minutes = (offsets.average().roundToInt() + 12 * 60) % (24 * 60)
        return roundNearest(LocalTime.of(minutes / 60, minutes % 60), 15)
    }

    private fun evening(t: LocalTime) = ((t.hour + 24 - 12) % 24) * 60 + t.minute

    private fun roundNearest(t: LocalTime, step: Int): LocalTime {
        val m = t.hour * 60 + t.minute
        val r = ((m + step / 2) / step * step) % (24 * 60)
        return LocalTime.of(r / 60, r % 60)
    }

    private fun roundDown(t: LocalTime, step: Int): LocalTime {
        val m = (t.hour * 60 + t.minute) / step * step
        return LocalTime.of(m / 60, m % 60)
    }

    private fun roundUp(t: LocalTime, step: Int): LocalTime {
        val m = ((t.hour * 60 + t.minute + step - 1) / step * step) % (24 * 60)
        return LocalTime.of(m / 60, m % 60)
    }

    fun windows(fix: Fix, now: LocalDateTime): List<Lockdown.Window> {
        val (start, end, count) = when (fix) {
            is Fix.Nightly -> Triple(fix.start, fix.end, fix.nights)
            is Fix.Mornings -> Triple(fix.start, fix.end, fix.mornings)
            else -> return emptyList()
        }
        val today = now.toLocalDate()
        return (-1L..count.toLong() + 1).asSequence().map { i ->
            val day = today.plusDays(i)
            val s = day.atTime(start)
            val e = if (end.isAfter(start)) day.atTime(end) else day.plusDays(1).atTime(end)
            Lockdown.Window(s, e)
        }.filter { it.end.isAfter(now) }.take(count).toList()
    }

    fun endOf(fix: Fix, now: LocalDateTime, nowMs: Long, epoch: (LocalDateTime) -> Long): Long = when (fix) {
        is Fix.Lockdown -> nowMs + fix.ms
        is Fix.Lock -> nowMs + fix.days * DAY
        else -> windows(fix, now).maxOfOrNull { epoch(it.end) } ?: nowMs
    }

    fun accepted(state: Map<String, RuleState>, key: String, fixEnd: Long, today: LocalDate): Map<String, RuleState> =
        state + (key to RuleState(quietUntil = fixEnd + DAY, countFrom = today.plusDays(1)))

    fun declined(state: Map<String, RuleState>, key: String, strictness: Strictness, now: Long): Map<String, RuleState> =
        state + (key to (state[key] ?: RuleState()).copy(snoozedUntil = now + strictness.reaskMs))

    fun covered(state: Map<String, RuleState>, key: String, until: Long): Map<String, RuleState> =
        state + (key to (state[key] ?: RuleState()).copy(quietUntil = until))

    fun prune(state: Map<String, RuleState>, now: Long, today: LocalDate): Map<String, RuleState> =
        state.filterValues { it.snoozedUntil > now || it.quietUntil > now || (it.countFrom != null && it.countFrom.isAfter(today.minusDays(14))) }

    fun encode(state: Map<String, RuleState>): String = JSONObject().apply {
        state.forEach { (key, s) ->
            put(key, JSONObject().put("s", s.snoozedUntil).put("q", s.quietUntil).put("f", s.countFrom?.toString() ?: ""))
        }
    }.toString()

    fun decode(text: String?): Map<String, RuleState> = runCatching {
        val o = JSONObject(text ?: return emptyMap())
        o.keys().asSequence().associateWith { key ->
            val s = o.getJSONObject(key)
            RuleState(s.optLong("s"), s.optLong("q"), s.optString("f").takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) })
        }
    }.getOrDefault(emptyMap())

    fun encodeHabits(habits: Set<Habit>) = habits.joinToString(",") { it.id }

    fun decodeHabits(text: String?): Set<Habit> = text.orEmpty().split(',').mapNotNull { id -> Habit.values().firstOrNull { it.id == id } }.toSet()
}
