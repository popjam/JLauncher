package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.Formats
import app.olauncher.helper.Music
import app.olauncher.helper.Spending
import app.olauncher.helper.Vibecoding
import app.olauncher.helper.StatInfo
import app.olauncher.helper.StatKind
import app.olauncher.helper.Week
import app.olauncher.helper.allStats
import app.olauncher.ui.StatPageFragment.Companion.HOUR_MS
import app.olauncher.ui.StatPageFragment.Companion.MIN_TAKEN_DAYS
import app.olauncher.ui.StatPageFragment.Companion.MIN_WEEKDAY_DAYS
import app.olauncher.ui.StatPageFragment.Companion.RECENT_DAYS
import app.olauncher.ui.StatPageFragment.Measure
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal class StatFigures(val context: Context, val data: MoodStore.Data, val stats: List<StatInfo>, val stat: StatInfo, val dates: List<LocalDate>) {

    companion object {
        fun of(context: Context, id: String): StatFigures? {
            val data = MoodStore(context).load()
            val stats = context.allStats(data)
            val stat = stats.firstOrNull { it.id == id } ?: return null
            return StatFigures(context, data, stats, stat, data.days.keys.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.sorted())
        }
    }

    val real: Map<LocalDate, Float>? = realValues()

    val unit: Measure? = when (stat.kind) {
        StatKind.SCREEN, StatKind.VIBECODING, StatKind.MUSIC, StatKind.LOCKDOWN -> Measure.HOURS
        StatKind.WEATHER -> Measure.DEGREES.takeIf { real != null }
        StatKind.MONEY -> Measure.DOLLARS.takeIf { real != null }
        else -> null
    }

    val values: Map<LocalDate, Float> by lazy {
        (dates + real?.keys.orEmpty()).distinct().mapNotNull { date -> valueOf(stat, date)?.let { date to it } }.toMap()
    }

    private fun realValues(): Map<LocalDate, Float>? {
        return when (stat.kind) {
            StatKind.SCREEN -> data.days.entries.mapNotNull { (key, day) ->
                day.totalUsageMs?.let { ms -> runCatching { LocalDate.parse(key) }.getOrNull()?.let { it to ms / HOUR_MS } }
            }.toMap()
            StatKind.VIBECODING -> Vibecoding.timeDays(context).mapValues { it.value.minutes / 60f }
            StatKind.LOCKDOWN -> app.olauncher.helper.LockdownStats.hoursByDay(app.olauncher.helper.LockdownLog.days(app.olauncher.data.Prefs(context)), LocalDate.now())
            StatKind.WEATHER -> app.olauncher.helper.WeatherHistory.days(context).mapValues { it.value.max }.takeIf { it.isNotEmpty() }
            StatKind.MUSIC -> Music.days(context).mapValues { it.value.ms / HOUR_MS }.let { played ->
                played + dates.filter { !played.containsKey(it) && dayOf(it)?.face(stat.id) != null }.associateWith { 0f }
            }
            StatKind.MONEY -> {
                val since = Spending.trackedSince(context) ?: return null
                val spent = Spending.dailyCents(context)
                val today = LocalDate.now()
                (0..ChronoUnit.DAYS.between(since, today)).associate { since.plusDays(it) to (spent[since.plusDays(it)] ?: 0L) / 100f }
            }
            else -> null
        }
    }

    val usage get() = stat.id == MoodStore.USAGE

    fun dayOf(date: LocalDate) = data.days[date.toString()]

    fun valueOf(s: StatInfo, date: LocalDate): Float? {
        if (s.id == stat.id) real?.let { return it[date] }
        return scoreOf(s, date)
    }

    fun scoreOf(s: StatInfo, date: LocalDate): Float? {
        val day = dayOf(date) ?: return null
        if (s.id == MoodStore.USAGE) return day.totalUsageMs?.let { it / HOUR_MS }
        return day.face(s.id)?.let { MoodStore.score(it, s.inverted).toFloat() }
    }

    fun valueText(value: Float): String = when (unit) {
        Measure.HOURS -> Formats.duration((value * HOUR_MS).toLong())
        Measure.DOLLARS -> Formats.moneyShort((value * 100).roundToInt().toLong())
        Measure.DEGREES -> app.olauncher.helper.WeatherHistory.tempText(context, value)
        null -> Formats.decimal(value)
    }

    fun faceFor(s: StatInfo, value: Float, taken: Boolean = false): Int {
        if (s.id == MoodStore.USAGE) return MoodStore.moodForTotalUsage((value * HOUR_MS).toLong())
        val faces = if (taken) s.faces.filter { !s.isBlank(it) } else s.faces
        return faces.minBy { abs(MoodStore.score(it, s.inverted) - value) }
    }

    fun colorFor(s: StatInfo, value: Float, taken: Boolean = false, faces: Boolean = false): Int? {
        if (!faces && s.id == stat.id && unit != null && !usage) return if (value > 0f) s.themeColor else null
        return faceFor(s, value, taken).let { face -> if (s.isBlank(face)) null else s.faceColor(context, face) }
    }

    fun doseFor(med: StatInfo, date: LocalDate): Int? =
        dayOf(if (med.nextDay) date.minusDays(1) else date)?.face(med.id)

    fun takenOn(med: StatInfo, date: LocalDate): Boolean? = doseFor(med, date)?.let { !med.isBlank(it) }

    fun faceName(s: StatInfo, face: Int): String {
        val place = s.faces.indexOf(face)
        s.labels.getOrNull(place)?.takeIf { it.isNotEmpty() }?.let { return it }
        return when {
            s.id == MoodStore.USAGE -> context.resources.getStringArray(R.array.usage_faces)[face]
            s.id == MoodStore.MOOD -> context.resources.getStringArray(R.array.mood_names)[face]
            !s.medicine -> MoodStore.score(face, s.inverted).toString()
            place <= 0 -> context.getString(R.string.none_taken)
            s.faces.size == 2 -> context.getString(R.string.taken)
            else -> context.getString(R.string.dose_number, place)
        }
    }

    fun dayText(s: StatInfo, date: LocalDate): String? {
        if (s.id == stat.id && unit != null && !usage) real?.get(date)?.let { return valueText(it) }
        val day = dayOf(date) ?: return null
        if (s.id == MoodStore.USAGE) return day.totalUsageMs?.let { Formats.duration(it) }
        return day.face(s.id)?.let { faceName(s, it) }
    }

    fun averageText(s: StatInfo, average: Float): String = when {
        s.id == MoodStore.USAGE -> context.getString(R.string.a_day, Formats.duration((average * HOUR_MS).toLong()))
        s.id == stat.id && unit == Measure.DEGREES -> valueText(average)
        s.id == stat.id && unit != null -> context.getString(R.string.a_day, valueText(average))
        else -> String.format(Locale.getDefault(), "%.1f", average)
    }

    fun averages(s: StatInfo, keyOf: (LocalDate) -> Int?, value: (StatInfo, LocalDate) -> Float? = ::valueOf): Map<Int, Float> {
        val values = mutableMapOf<Int, MutableList<Float>>()
        dates.forEach { date ->
            val key = keyOf(date) ?: return@forEach
            val value = value(s, date) ?: return@forEach
            values.getOrPut(key) { mutableListOf() }.add(value)
        }
        return values.mapValues { (_, list) -> list.average().toFloat() }
    }

    fun takenCounts(keyOf: (LocalDate) -> Int?): Map<Int, Pair<Int, Int>> {
        val counts = mutableMapOf<Int, Pair<Int, Int>>()
        dates.forEach { date ->
            val key = keyOf(date) ?: return@forEach
            val face = dayOf(date)?.face(stat.id) ?: return@forEach
            val (taken, all) = counts[key] ?: (0 to 0)
            counts[key] = (taken + if (stat.isBlank(face)) 0 else 1) to all + 1
        }
        return counts
    }

    val firstDate: LocalDate?
        get() = listOfNotNull(real?.filterValues { it > 0f }?.keys?.minOrNull(), dates.firstOrNull { valueOf(stat, it) != null }).minOrNull()

    fun recentDays(): List<LocalDate> = LocalDate.now().let { today -> (0L until RECENT_DAYS).map { today.minusDays(it) } }

    fun isRest(face: Int) = if (stat.medicine) stat.isBlank(face) else MoodStore.score(face, stat.inverted) <= 1

    fun recentCounts(): List<Triple<Int, String, Int>> {
        val recent = recentDays()
        return stat.faces.sortedByDescending { MoodStore.score(it, stat.inverted) }
            .map { face -> Triple(face, faceName(stat, face), recent.count { dayOf(it)?.face(stat.id) == face }) }
    }

    fun weekdayAverages(): List<Float?>? {
        val byDay = DayOfWeek.values().associateWith { mutableListOf<Float>() }
        dates.forEach { date -> valueOf(stat, date)?.let { byDay.getValue(date.dayOfWeek).add(it) } }
        if (byDay.values.sumOf { it.size } < MIN_WEEKDAY_DAYS) return null
        return (0 until 7).map { Week.first.plus(it.toLong()) }.map { day -> byDay.getValue(day).takeIf { it.isNotEmpty() }?.average()?.toFloat() }
    }

    fun weekdayText(average: Float): String = when (unit) {
        Measure.DOLLARS -> "$" + average.roundToInt()
        Measure.HOURS -> String.format(Locale.getDefault(), "%.1fh", average)
        Measure.DEGREES -> app.olauncher.helper.WeatherHistory.tempText(context, average)
        null -> Formats.decimal(average)
    }

    class Compared(val id: String, val name: String, val color: Int, val taken: Float, val takenDays: Int, val notTaken: Float, val notDays: Int)

    fun takenVsNot(): List<Compared>? {
        val pairs = if (stat.isMedicine) stats.filter { !it.medicine && it.id != MoodStore.USAGE }.map { it to stat }
            else stats.filter { it.isMedicine && it.id != stat.id }.map { stat to it }
        if (pairs.isEmpty()) return null
        return pairs.mapNotNull { (measured, med) ->
            val taken = mutableListOf<Float>()
            val notTaken = mutableListOf<Float>()
            dates.forEach { date ->
                val value = valueOf(measured, date) ?: return@forEach
                when (takenOn(med, date)) {
                    true -> taken.add(value)
                    false -> notTaken.add(value)
                    null -> Unit
                }
            }
            if (taken.size < MIN_TAKEN_DAYS || notTaken.size < MIN_TAKEN_DAYS) return@mapNotNull null
            val other = if (stat.isMedicine) measured else med
            Compared(other.id, other.name, other.color, taken.average().toFloat(), taken.size, notTaken.average().toFloat(), notTaken.size)
        }.sortedByDescending { abs(it.taken - it.notTaken) }
    }

    class StepFigures(val days: Map<LocalDate, Int>, val today: Int, val goal: Int, val past: Collection<Int>) {
        val usual: Int? = past.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
        val best: Int? = past.maxOrNull()
        val reached: Int = past.count { it >= goal }
    }

    fun steps(): StepFigures {
        val days = app.olauncher.helper.Steps.days(context)
        val today = LocalDate.now()
        return StepFigures(days, days[today] ?: 0, app.olauncher.helper.Steps.goal(context),
            days.filterKeys { it < today && it >= today.minusDays(StatPageFragment.HABIT_DAYS.toLong()) }.values)
    }
}
