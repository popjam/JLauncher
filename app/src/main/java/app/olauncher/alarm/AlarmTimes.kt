package app.olauncher.alarm

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

object AlarmTimes {

    val QUICK = listOf(7 * 60, 7 * 60 + 30, 8 * 60)
    private val WEEKDAYS = DayOfWeek.entries.filter { it.value <= 5 }.toSet()
    private val WEEKENDS = DayOfWeek.entries.filter { it.value > 5 }.toSet()

    fun at(date: LocalDate, minute: Int, now: ZonedDateTime): ZonedDateTime = ZonedDateTime.of(date, LocalTime.of(minute / 60, minute % 60), now.zone)

    fun first(minute: Int, now: ZonedDateTime): LocalDate =
        now.toLocalDate().let { if (at(it, minute, now).isAfter(now)) it else it.plusDays(1) }

    fun next(alarm: Alarm, now: ZonedDateTime): ZonedDateTime? {
        if (!alarm.on) return null
        if (alarm.once) return at(alarm.date?.let(LocalDate::ofEpochDay) ?: first(alarm.minute, now), alarm.minute, now).takeIf { it.isAfter(now) }
        val today = now.toLocalDate()
        return (0L..14L).asSequence().map { today.plusDays(it) }
            .filter { it.dayOfWeek in alarm.days && it.toEpochDay() != alarm.skip }
            .map { at(it, alarm.minute, now) }.firstOrNull { it.isAfter(now) }
    }

    fun turnedOn(alarm: Alarm, now: ZonedDateTime): Alarm =
        alarm.copy(on = true, skip = null, date = if (alarm.once) first(alarm.minute, now).toEpochDay() else null)

    fun timed(alarm: Alarm, minute: Int, days: Set<DayOfWeek>, now: ZonedDateTime): Alarm {
        val moved = alarm.copy(minute = minute, days = days, skip = null, date = null)
        return if (moved.on) turnedOn(moved, now) else moved
    }

    fun skipNext(alarm: Alarm, now: ZonedDateTime): Alarm =
        if (alarm.once) alarm else alarm.copy(skip = next(alarm.copy(skip = null), now)?.toLocalDate()?.toEpochDay())

    fun skips(alarm: Alarm, now: ZonedDateTime): Boolean =
        alarm.on && !alarm.once && alarm.skip != null && next(alarm.copy(skip = null), now)?.toLocalDate()?.toEpochDay() == alarm.skip

    fun rang(alarm: Alarm): Alarm = if (alarm.once) alarm.copy(on = false, date = null) else alarm

    fun passed(alarm: Alarm, now: ZonedDateTime): Boolean =
        alarm.on && alarm.once && alarm.date != null && !at(LocalDate.ofEpochDay(alarm.date), alarm.minute, now).isAfter(now)

    fun soonest(all: List<Alarm>, now: ZonedDateTime): Pair<Alarm, ZonedDateTime>? =
        all.mapNotNull { a -> next(a, now)?.let { a to it } }.minByOrNull { it.second.toInstant() }

    fun ordered(all: List<Alarm>, now: ZonedDateTime): List<Alarm> {
        val (on, off) = all.partition { it.on }
        return on.sortedWith(compareBy({ next(it, now)?.toInstant()?.toEpochMilli() ?: Long.MAX_VALUE }, { it.minute })) + off.sortedBy { it.minute }
    }

    fun quick(used: Map<Int, Int>): List<Int> {
        val all = (used.keys + QUICK).distinct()
        return all.sortedWith(compareByDescending<Int> { used[it] ?: 0 }.thenBy { QUICK.indexOf(it).let { i -> if (i < 0) QUICK.size else i } }.thenBy { it })
            .take(QUICK.size).sorted()
    }

    fun inHours(hours: Int, now: ZonedDateTime): Int = now.plusHours(hours.toLong()).let { it.hour * 60 + it.minute }

    fun shows(at: ZonedDateTime?, now: ZonedDateTime): Boolean =
        at != null && at.isAfter(now) && at.isBefore(now.plusHours(24)) && (now.hour >= EVENING || at.isBefore(now.plusHours(12)))

    enum class Days { ONCE, EVERY, WEEKDAYS, WEEKENDS, SOME }

    fun kind(days: Set<DayOfWeek>): Days = when {
        days.isEmpty() -> Days.ONCE
        days.size == 7 -> Days.EVERY
        days == WEEKDAYS -> Days.WEEKDAYS
        days == WEEKENDS -> Days.WEEKENDS
        else -> Days.SOME
    }

    fun of(kind: Days): Set<DayOfWeek> = when (kind) {
        Days.EVERY -> DayOfWeek.entries.toSet()
        Days.WEEKDAYS -> WEEKDAYS
        Days.WEEKENDS -> WEEKENDS
        else -> emptySet()
    }

    private const val EVENING = 18
}
