package app.olauncher.helper

import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/**
 * When the PC runs a newsletter profile by itself: [repeat] (off, every day, or every week on [weekday])
 * at [minutes] past midnight, plus one-off runs ([once], by id, as epoch milliseconds).
 *
 * Kept in the database under newsletter/schedule/<profile> as
 * `{repeat: "off"|"daily"|"weekly", weekday: 1-7 (Monday 1), time: "HH:MM", updatedAt, once: {<id>: at}}`.
 * The phone writes it; the PC's bridge (jlauncher-bridge.js) reads it every few seconds, starts each run
 * at its time (catching up once within [CATCH_UP_MS] if the PC was asleep, else skipping it) and takes
 * each one-off off once it's done or skipped.
 */
data class NewsletterSchedule(
    val repeat: Repeat = Repeat.OFF,
    val weekday: DayOfWeek = DayOfWeek.SATURDAY,
    val minutes: Int = 7 * 60,
    val once: Map<String, Long> = emptyMap(),
) {
    enum class Repeat(val key: String) { OFF("off"), DAILY("daily"), WEEKLY("weekly") }

    /** The time of day the repeat runs at */
    val time: LocalTime get() = LocalTime.of((minutes / 60).coerceIn(0, 23), (minutes % 60).coerceIn(0, 59))

    /** The next repeat after [now], or null when it's off */
    fun nextRepeat(now: ZonedDateTime): ZonedDateTime? {
        if (repeat == Repeat.OFF) return null
        var at = now.with(time).withSecond(0).withNano(0)
        if (repeat == Repeat.WEEKLY) at = at.with(TemporalAdjusters.nextOrSame(weekday))
        if (!at.isAfter(now)) at = if (repeat == Repeat.DAILY) at.plusDays(1) else at.plusWeeks(1)
        return at
    }

    /** The one-offs still to come after [now] (by the PC's reckoning: within the catch-up), soonest first */
    fun upcoming(now: ZonedDateTime): List<Pair<String, ZonedDateTime>> = once
        .filterValues { it > now.toInstant().toEpochMilli() }
        .map { (id, at) -> id to Instant.ofEpochMilli(at).atZone(now.zone) }
        .sortedBy { it.second }

    /** The next run of either kind after [now], or null with none set */
    fun next(now: ZonedDateTime): ZonedDateTime? =
        listOfNotNull(nextRepeat(now), upcoming(now).firstOrNull()?.second).minOrNull()

    /** The repeat part as written to the database (merged into what's there, so one-offs stay) */
    fun repeatJson(updatedAt: Long): JSONObject = JSONObject()
        .put("repeat", repeat.key)
        .put("weekday", weekday.value)
        .put("time", "%02d:%02d".format(minutes / 60, minutes % 60))
        .put("updatedAt", updatedAt)

    companion object {
        /** How late the PC may still start a run it slept through */
        const val CATCH_UP_MS = 2 * 60 * 60_000L

        /** A profile's schedule from the database's value; nothing set gives the default (off) */
        fun parse(json: JSONObject?): NewsletterSchedule {
            if (json == null) return NewsletterSchedule()
            val repeat = Repeat.values().firstOrNull { it.key == json.optString("repeat") } ?: Repeat.OFF
            val weekday = json.optInt("weekday", DayOfWeek.SATURDAY.value).takeIf { it in 1..7 }?.let { DayOfWeek.of(it) } ?: DayOfWeek.SATURDAY
            val minutes = json.optString("time").split(':').takeIf { it.size == 2 }?.let { (h, m) ->
                val hour = h.toIntOrNull()
                val minute = m.toIntOrNull()
                if (hour in 0..23 && minute in 0..59) hour!! * 60 + minute!! else null
            } ?: 7 * 60
            val once = json.optJSONObject("once")?.let { o ->
                o.keys().asSequence().mapNotNull { id ->
                    // A one-off is its time, or {at, ...} (the PC also takes {at, send: false} for tests)
                    val at = when (val v = o.opt(id)) {
                        is Number -> v.toLong()
                        is JSONObject -> v.optLong("at", 0L)
                        else -> 0L
                    }
                    if (at > 0) id to at else null
                }.toMap()
            }.orEmpty()
            return NewsletterSchedule(repeat, weekday, minutes, once)
        }

        fun now(zone: ZoneId = ZoneId.systemDefault()): ZonedDateTime = ZonedDateTime.now(zone)
    }
}
