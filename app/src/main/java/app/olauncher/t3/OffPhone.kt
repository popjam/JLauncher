package app.olauncher.t3

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class Moment(val wall: Long, val elapsed: Long, val boot: Int)

data class Lock(val since: Long, val covered: Long = 0L, val until: Long = 0L)

data class Rest(val from: Long, val times: Int)

data class OffPhoneSettings(val earn: Boolean = true, val earnMinutes: Int = 60, val rest: Boolean = true, val restMinutes: Int = 60, val nightFrom: String = "23:00", val nightTo: String = "07:00") {

    companion object {
        fun of(settings: T3ServerSettings?): OffPhoneSettings {
            fun value(name: String) = T3ServerSettingsRules.valueOf(settings, "assistant.$name")
            fun minutes(name: String) = T3ServerSettingsRules.intValue(settings, "assistant.$name", 60).coerceAtLeast(1)
            return OffPhoneSettings(value("bubbleEarn") as? Boolean ?: true, minutes("bubbleEarnMinutes"), value("moodRest") as? Boolean ?: true, minutes("moodRestMinutes"),
                value("moodBedtimeFrom") as? String ?: "23:00", value("moodBedtimeTo") as? String ?: "07:00")
        }
    }
}

data class OffPhone(
    val boot: Int = -1,
    val offset: Long = 0L,
    val since: Long = 0L,
    val run: Long = 0L,
    val start: Long = 0L,
    val until: Long = 0L,
    val lines: Int = 0,
    val free: Long = 0L,
    val rests: List<Rest> = emptyList(),
) {
    fun json(): String = JSONObject().put("boot", boot).put("offset", offset).put("since", since).put("run", run).put("start", start).put("until", until).put("lines", lines).put("free", free)
        .put("rests", JSONArray(rests.map { JSONObject().put("from", it.from).put("times", it.times) })).toString()

    companion object {
        fun parse(text: String?): OffPhone? = runCatching {
            val o = JSONObject(text ?: return null)
            val rests = o.getJSONArray("rests")
            OffPhone(o.getInt("boot"), o.getLong("offset"), o.getLong("since"), o.getLong("run"), o.getLong("start"), o.getLong("until"), o.getInt("lines"), o.getLong("free"),
                (0 until rests.length()).map { i -> rests.getJSONObject(i).let { Rest(it.getLong("from"), it.getInt("times")) } })
        }.getOrNull()
    }
}

class OffPhoneRules(private val settings: OffPhoneSettings, private val zone: ZoneId) {

    private val nightFrom = runCatching { LocalTime.parse(settings.nightFrom) }.getOrNull()
    private val nightTo = runCatching { LocalTime.parse(settings.nightTo) }.getOrNull()
    private val hasNight = nightFrom != null && nightTo != null && nightFrom != nightTo

    private fun date(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

    private fun ms(day: LocalDate, time: LocalTime) = day.atTime(time).atZone(zone).toInstant().toEpochMilli()

    private fun nights(from: Long, to: Long): List<Pair<Long, Long>> {
        if (!hasNight || to < from) return emptyList()
        val over = if (nightFrom!! < nightTo!!) 0L else 1L
        return generateSequence(date(from).minusDays(1)) { it.plusDays(1) }.takeWhile { it <= date(to) }.map { ms(it, nightFrom) to ms(it.plusDays(over), nightTo) }.toList()
    }

    fun night(at: Long) = nights(at, at).any { (from, to) -> at in from until to }

    private fun awake(from: Long, to: Long): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        var at = from
        nights(from, to).forEach { (start, end) ->
            if (start > at) out += at to min(start, to)
            at = max(at, end)
        }
        if (at < to) out += at to to
        return out.filter { it.second > it.first }
    }

    private fun stretches(from: Long, to: Long, minutes: Int): Int = awake(from, to).sumOf { (it.second - it.first) / (minutes * MINUTE) }.toInt()

    private fun mornings(after: Long, to: Long, free: Long): List<Long> {
        val out = ArrayList<Long>()
        var last = free
        nights(after, to).map { it.second }.filter { it in after + 1..to }.forEach { if (it - last >= APART) { out += it; last = it } }
        return out
    }

    private fun timed(state: OffPhone, now: Moment): OffPhone {
        val offset = now.wall - now.elapsed
        if (state.boot != now.boot) return state.copy(boot = now.boot, offset = offset)
        val moved = offset - state.offset
        if (abs(moved) < MINUTE) return state
        fun shift(at: Long) = if (at == 0L) 0L else at + moved
        return state.copy(offset = offset, since = shift(state.since), start = shift(state.start), free = shift(state.free), rests = state.rests.map { it.copy(from = it.from + moved) })
    }

    private fun locked(state: OffPhone, lock: Lock?, now: Long, fresh: Boolean): OffPhone = when {
        lock == null -> state.copy(run = 0L, start = 0L, until = 0L, lines = 0)
        lock.since != state.run -> state.copy(run = lock.since, start = if (fresh) now else min(max(lock.since, lock.covered), now), until = lock.until, lines = 0)
        state.until != 0L && lock.covered > state.until + MINUTE -> state.copy(start = min(lock.covered, now), until = lock.until, lines = 0)
        else -> state.copy(until = lock.until)
    }

    private fun morning(state: OffPhone, now: Long): OffPhone {
        if (state.run == 0L) return state
        val all = mornings(state.start, now, state.free)
        return if (all.isEmpty()) state else state.copy(lines = state.lines + all.size, free = all.last())
    }

    fun look(kept: OffPhone?, now: Moment, lock: Lock?): OffPhone =
        morning(locked(timed(kept ?: OffPhone(), now), lock, now.wall, fresh = kept == null), now.wall)

    fun putDown(kept: OffPhone?, now: Moment, lock: Lock?): OffPhone = look(kept, now, lock).let { if (it.since == 0L || it.since > now.wall) it.copy(since = now.wall) else it }

    fun inUse(kept: OffPhone?, now: Moment, lock: Lock?): OffPhone {
        val state = look(kept, now, lock)
        if (state.since == 0L) return state
        val earned = if (state.run == 0L) 0 else stretches(max(state.since, state.start), now.wall, settings.earnMinutes)
        val rested = if (!settings.rest || state.since < ms(date(now.wall), LocalTime.MIN)) 0 else stretches(state.since, now.wall, settings.restMinutes)
        return state.copy(since = 0L, lines = state.lines + earned, rests = if (rested == 0) state.rests else state.rests + Rest(state.since, rested))
    }

    fun next(state: OffPhone, now: Long): Long {
        val stretch = settings.earnMinutes * MINUTE
        val far = now + 3 * DAY
        val earned = awake(now, far).firstOrNull { it.second - it.first >= stretch }?.let { it.first + stretch }
        val free = mornings(max(now, state.start), far, state.free).firstOrNull()
        return listOfNotNull(earned, free).minOrNull() ?: 0L
    }

    companion object {
        const val MINUTE = 60_000L
        private const val DAY = 24 * 60 * MINUTE
        private const val APART = DAY / 2
    }
}

data class MoodRest(val day: String = "", val used: Long = 0L, val credit: Long = 0L) {

    fun on(today: LocalDate): MoodRest = if (day == today.toString()) this else MoodRest(today.toString())

    fun rested(usedMs: Long, times: Int, limits: List<Int>): MoodRest {
        var mood = max(0L, usedMs - credit)
        repeat(times) {
            val stage = limits.indexOfLast { mood >= it * OffPhoneRules.MINUTE }
            if (stage >= 0) mood = if (stage == 0) 0L else limits[stage - 1] * OffPhoneRules.MINUTE
        }
        return copy(used = max(used, usedMs), credit = max(0L, usedMs - mood))
    }

    fun minutes(usedMs: Long): Int = (max(0L, max(used, usedMs) - credit) / OffPhoneRules.MINUTE).toInt()

    fun json(): String = JSONObject().put("day", day).put("used", used).put("credit", credit).toString()

    companion object {
        fun parse(text: String?): MoodRest = runCatching { JSONObject(text ?: return MoodRest()).let { MoodRest(it.getString("day"), it.getLong("used"), it.getLong("credit")) } }.getOrDefault(MoodRest())

        fun limits(moods: List<Mood>): List<Int> =
            moods.filter { T3Moods.everyday(it.name) }.flatMap { it.conditions }.filter { it.signal == "screenMinutes" }.mapNotNull { it.above?.toInt() }.filter { it > 0 }.distinct().sorted()
    }
}
