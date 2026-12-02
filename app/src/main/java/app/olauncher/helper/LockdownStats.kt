package app.olauncher.helper

import app.olauncher.ui.Style
import android.content.Context
import android.os.SystemClock
import app.olauncher.data.MoodStore
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.concurrent.thread

/**
 * The Lockdown stat: how long the phone spent in lockdown each day, from [LockdownLog]. It runs from
 * bad (none, red) to good (16 hours or more, green). Also the figures the Lockdown page shows: the
 * longest locked stretches, breaks, and whole days in lockdown on every device.
 */
object LockdownStats {

    const val NAME = "Lockdown"
    private val COLOR = Style.LOCKDOWN_ON_DARK

    /** Left to right on the inverted row, happy to sad */
    val LABELS = listOf("16h+", "12–16h", "8–12h", "4–8h", "Under 4h")

    private const val HOUR = 3_600_000L

    /** Under 4 hours is the saddest face, then up to 8, 12 and 16, and 16 or more the happiest */
    fun faceFor(lockedMs: Long): Int = when {
        lockedMs >= 16 * HOUR -> MoodStore.HAPPY
        lockedMs >= 12 * HOUR -> MoodStore.MILDLY_HAPPY
        lockedMs >= 8 * HOUR -> MoodStore.NEUTRAL
        lockedMs >= 4 * HOUR -> MoodStore.MILDLY_SAD
        else -> MoodStore.SAD
    }

    /**
     * Each day's locked hours from the first day logged to [today], days without any being 0, so a day
     * without lockdown counts as none rather than not at all
     */
    fun hoursByDay(days: Map<LocalDate, LockdownLog.Day>, today: LocalDate): Map<LocalDate, Float> {
        val first = days.keys.minOrNull() ?: return emptyMap()
        return generateSequence(first) { it.plusDays(1) }.takeWhile { it <= today }
            .associateWith { (days[it]?.phoneMs ?: 0L) / HOUR.toFloat() }
    }

    private var lastUpdate = 0L

    /** Fills the stat in with [days], at most every 10 minutes, off the main thread since the stats file is written */
    fun update(context: Context, days: Map<LocalDate, LockdownLog.Day>, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && lastUpdate != 0L && now - lastUpdate < 10 * 60_000L) return
        lastUpdate = now
        val app = context.applicationContext
        thread {
            runCatching {
                val id = AutoStats.ensure(app, AutoStats.LOCKDOWN, NAME) { store ->
                    store.addStat(NAME, COLOR, daily = false, scale = 5, question = "", labels = LABELS, inverted = true,
                        phrases = emptyList(), medicine = false, nextDay = false)
                } ?: return@runCatching
                val store = MoodStore(app)
                // Its labels said other hours (and before that, blocked attempts)
                store.load().stat(id)?.takeIf { it.labels != LABELS }?.let {
                    store.editStat(id, it.name, it.color, it.daily, it.question, LABELS, it.inverted, it.phrases, it.medicine, it.nextDay)
                }
                val today = LocalDate.now()
                val since = today.minusDays(60)
                store.setFaces(id, hoursByDay(days, today).filterKeys { it > since }.mapValues { faceFor((it.value * HOUR).toLong()) })
            }
        }
    }

    // --- Longest locked stretches ---

    /** One stretch locked on the phone, from [start] to [end] */
    data class Stretch(val start: LocalDateTime, val end: LocalDateTime) {
        val minutes get() = java.time.Duration.between(start, end).toMinutes()
    }

    /** The phone's locked stretches, oldest first; one running past midnight is one stretch */
    fun stretches(days: Map<LocalDate, LockdownLog.Day>): List<Stretch> {
        val out = mutableListOf<Stretch>()
        days.keys.sorted().forEach { date ->
            days.getValue(date).spans.forEach { span ->
                val start = date.atStartOfDay().plusMinutes(span.first.toLong())
                val end = date.atStartOfDay().plusMinutes(span.last + 1L)
                val last = out.lastOrNull()
                if (last != null && last.end == start) out[out.lastIndex] = last.copy(end = end) else out += Stretch(start, end)
            }
        }
        return out
    }

    /** The [count] longest stretches ending in [from] to [until] (days, [until] not included), longest first */
    fun longest(days: Map<LocalDate, LockdownLog.Day>, from: LocalDate?, until: LocalDate?, count: Int = 5): List<Stretch> =
        stretches(days).filter { s ->
            val ended = s.end.minusNanos(1).toLocalDate()
            (from == null || ended >= from) && (until == null || ended < until)
        }.sortedByDescending { it.minutes }.take(count)

    // --- Breaks ---

    /**
     * Breaks over a stretch of days: how many, how many a day on average over [dayCount] days, their
     * average and total length, locked time per break, and the hours they most often start in.
     */
    data class BreakSummary(val count: Int, val perDay: Float, val averageMs: Long, val totalMs: Long, val lockedPerBreakMs: Long?,
                            val byHour: IntArray, val commonHours: List<Int>)

    /** [log]'s breaks starting from [start] to [end] (wall clock); [lockedMs] the phone's locked time over the same days */
    fun breakSummary(log: List<Breaks.Entry>, start: Long, end: Long, dayCount: Int, lockedMs: Long, zone: ZoneId = ZoneId.systemDefault()): BreakSummary {
        val breaks = log.filter { it.start in start until end && it.end > it.start }
        val total = breaks.sumOf { it.end - it.start }
        val byHour = IntArray(24)
        breaks.forEach { byHour[Lockdown.localTime(it.start, zone).hour]++ }
        val top = byHour.maxOrNull() ?: 0
        val common = if (top == 0) emptyList() else (0 until 24).filter { byHour[it] == top }.take(3)
        return BreakSummary(
            count = breaks.size,
            perDay = if (dayCount > 0) breaks.size / dayCount.toFloat() else 0f,
            averageMs = if (breaks.isEmpty()) 0L else total / breaks.size,
            totalMs = total,
            lockedPerBreakMs = if (breaks.isEmpty()) null else lockedMs / breaks.size,
            byHour = byHour,
            commonHours = common,
        )
    }

    // --- Whole days in lockdown ---

    /** Time a whole day may fall short by and still count: the log is kept every half minute or so */
    const val SHORT_MS = 10 * 60_000L

    /**
     * Whether [day] (from [start] to [end], wall clock) was spent wholly in lockdown: the phone locked
     * midnight to midnight (breaks allowed), the Mac switched on and locked all day and connected
     * throughout ([alive], its heartbeats), and the TV locked all day too if it was switched on.
     */
    fun isTotal(day: LockdownLog.Day?, start: Long, end: Long, alive: List<Pair<Long, Long>>): Boolean {
        day ?: return false
        val length = end - start
        if (day.phoneMs + day.breakMs < length - SHORT_MS) return false
        if (day.devices and Lockdown.Device.MAC.bit == 0 || day.macMs < length - SHORT_MS) return false
        if (day.devices and Lockdown.Device.TV.bit != 0 && day.tvMs < length - SHORT_MS) return false
        return MacHeartbeat.connectedThroughout(alive, start, end)
    }

    /** The days before [today] spent wholly in lockdown */
    fun totalDays(days: Map<LocalDate, LockdownLog.Day>, alive: List<Pair<Long, Long>>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Set<LocalDate> =
        days.keys.filter { it < today }.filter { date ->
            isTotal(days[date], Lockdown.epoch(date.atStartOfDay(), zone), Lockdown.epoch(date.plusDays(1).atStartOfDay(), zone), alive)
        }.toSet()

    /** The run of [total] days ending yesterday (or today, once today is one), and the longest run */
    fun streaks(total: Set<LocalDate>, today: LocalDate): Pair<Int, Int> {
        var current = 0
        var day = if (today in total) today else today.minusDays(1)
        while (day in total) {
            current++
            day = day.minusDays(1)
        }
        var best = 0
        var run = 0
        var previous: LocalDate? = null
        total.sorted().forEach { d ->
            run = if (previous != null && previous!!.plusDays(1) == d) run + 1 else 1
            best = maxOf(best, run)
            previous = d
        }
        return current to best
    }
}
