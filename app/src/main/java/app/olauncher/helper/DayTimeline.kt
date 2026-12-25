package app.olauncher.helper

import java.time.LocalDate
import java.time.ZoneId

object DayTimeline {

    private const val MINUTE = 60_000L
    const val SESSION_MS = 15 * MINUTE
    private const val NOTE_WORDS = 30
    const val SESSION_GAP_MS = 2 * MINUTE
    const val STAY_MS = 5 * MINUTE
    const val STAY_GAP_MS = 5 * MINUTE
    const val WALK_MS = 10 * MINUTE
    const val WALK_GAP_MS = 3 * MINUTE
    const val WALK_STEPS_A_MINUTE = 40L
    const val MUSIC_HOUR_MS = 5 * MINUTE

    data class Span(val from: Long, val to: Long, val of: Int)
    data class Session(val pkg: String, val from: Long, val to: Long)
    data class Walk(val from: Long, val to: Long, val steps: Long)
    data class Block(val hour: Int, val ms: Long)

    fun stays(stretches: List<Span>, start: Long, end: Long): List<Span> {
        val joined = mutableListOf<Span>()
        stretches.sortedBy { it.from }.forEach { s ->
            val clipped = Span(maxOf(s.from, start), minOf(s.to, end), s.of)
            if (clipped.to <= clipped.from) return@forEach
            val last = joined.lastOrNull()
            if (last != null && last.of == clipped.of && clipped.from - last.to <= STAY_GAP_MS) joined[joined.lastIndex] = last.copy(to = maxOf(last.to, clipped.to))
            else joined += clipped
        }
        return joined.filter { it.to - it.from >= STAY_MS }
    }

    fun sessions(events: List<AppHabits.Event>, start: Long, end: Long, skip: (String) -> Boolean = { false }): List<Session> {
        val raw = mutableListOf<Session>()
        var pkg: String? = null
        var since = 0L
        fun close(at: Long) {
            val open = pkg ?: return
            pkg = null
            val from = maxOf(since, start)
            val to = minOf(at, end)
            if (to > from) raw += Session(open, from, to)
        }
        events.sortedBy { it.time }.forEach { e ->
            when (e.kind) {
                AppHabits.Kind.RESUMED -> if (e.pkg != pkg) {
                    close(e.time)
                    pkg = e.pkg
                    since = e.time
                }
                AppHabits.Kind.PAUSED -> if (e.pkg == pkg) close(e.time)
                AppHabits.Kind.SCREEN_OFF -> close(e.time)
            }
        }
        close(end)
        val joined = mutableListOf<Session>()
        raw.filter { !skip(it.pkg) }.forEach { s ->
            val last = joined.lastOrNull()
            if (last != null && last.pkg == s.pkg && s.from - last.to <= SESSION_GAP_MS) joined[joined.lastIndex] = last.copy(to = s.to)
            else joined += s
        }
        return joined.filter { it.to - it.from >= SESSION_MS }
    }

    fun walks(samples: List<Pair<Long, Long>>, start: Long, end: Long): List<Walk> {
        val sorted = samples.sortedBy { it.first }
        val walks = mutableListOf<Walk>()
        var from = 0L
        var to = 0L
        var steps = 0L
        fun close() {
            if (steps > 0 && to - from >= WALK_MS && from >= start && from < end) walks += Walk(from, minOf(to, end), steps)
            steps = 0
        }
        sorted.zipWithNext().forEach { (a, b) ->
            val gap = b.first - a.first
            val added = b.second - a.second
            if (gap <= 0 || gap > WALK_GAP_MS || added < WALK_STEPS_A_MINUTE * gap / MINUTE || added <= 0) return@forEach close()
            if (steps == 0L) from = a.first else if (a.first != to) {
                close()
                from = a.first
            }
            to = b.first
            steps += added
        }
        close()
        return walks
    }

    fun music(hours: List<Long>): List<Block> {
        val blocks = mutableListOf<Block>()
        var last = -2
        hours.forEachIndexed { hour, ms ->
            if (ms < MUSIC_HOUR_MS) return@forEachIndexed
            if (hour == last + 1) blocks[blocks.lastIndex] = blocks.last().let { it.copy(ms = it.ms + ms) }
            else blocks += Block(hour, ms)
            last = hour
        }
        return blocks
    }

    fun hourStart(date: LocalDate, hour: Int, zone: ZoneId): Long = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    fun within(at: Long, start: Long, end: Long) = at in start until end

    fun <T> ordered(items: List<T>, at: (T) -> Long?): List<T> = items.withIndex()
        .sortedWith(compareBy<IndexedValue<T>> { at(it.value) == null }.thenBy { at(it.value) ?: 0L }.thenBy { it.index })
        .map { it.value }

    fun shortNote(note: String, longFrom: Int): String {
        val words = note.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return if (words.size < longFrom || words.size <= NOTE_WORDS) note else words.take(NOTE_WORDS).joinToString(" ") + "…"
    }
}
