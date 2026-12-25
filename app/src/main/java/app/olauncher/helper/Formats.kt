package app.olauncher.helper

import android.content.Context
import android.text.format.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * How times and durations are written everywhere (except the Home screen's lockdown widget, which
 * keeps its own).
 *
 * - Times of day follow the phone's 24-hour setting: "21:30", "09:00"; otherwise "9:30 pm", with
 *   whole hours as "9 pm", and midnight and noon as "12 am" and "12 pm".
 * - Ranges join two times with an en dash: "11 pm–5 am", "23:00–05:00".
 * - Durations are "1h 5m", "1h", "45m", "<1m" (under a minute) and "0m" (none). They're always
 *   rounded down to the minute, so totals never add up to more than was used.
 */
object Formats {

    // --- Times of day ---

    /** [time] as "9:30 pm" / "9 pm", or "21:30" when [is24] */
    fun time(time: LocalTime, is24: Boolean): String {
        if (is24) return "%02d:%02d".format(time.hour, time.minute)
        val hour = if (time.hour % 12 == 0) 12 else time.hour % 12
        val suffix = if (time.hour < 12) "am" else "pm"
        return if (time.minute == 0) "$hour $suffix" else "%d:%02d %s".format(hour, time.minute, suffix)
    }

    /** "11 pm–5 am", or "23:00–05:00" when [is24] */
    fun timeRange(start: LocalTime, end: LocalTime, is24: Boolean) = time(start, is24) + "–" + time(end, is24)

    /** An hour on a chart's axis: "6 am", or "06" when [is24] */
    fun hour(hour: Int, is24: Boolean): String =
        if (is24) "%02d".format(Math.floorMod(hour, 24)) else time(LocalTime.of(Math.floorMod(hour, 24), 0), false)

    /** A time [minutes] after midnight */
    fun minutesOfDay(minutes: Int): LocalTime = LocalTime.of(Math.floorMod(minutes, 1440) / 60, Math.floorMod(minutes, 1440) % 60)

    fun is24(context: Context) = DateFormat.is24HourFormat(context)
    fun time(context: Context, time: LocalTime) = time(time, is24(context))
    fun time(context: Context, epochMs: Long) = time(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).toLocalTime(), is24(context))
    fun timeRange(context: Context, start: LocalTime, end: LocalTime) = timeRange(start, end, is24(context))
    fun hour(context: Context, hour: Int) = hour(hour, is24(context))

    /** When something happened: its time if that was [today], otherwise its date, "3 Nov" */
    fun timeOrDate(at: LocalDateTime, today: LocalDate, is24: Boolean, locale: Locale = Locale.getDefault()): String =
        if (at.toLocalDate() == today) time(at.toLocalTime(), is24) else at.format(DateTimeFormatter.ofPattern("d MMM", locale))

    fun timeOrDate(context: Context, epochMs: Long): String =
        timeOrDate(LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), ZoneId.systemDefault()), LocalDate.now(), is24(context))

    // --- Durations ---

    /** "1h 5m", "1h", "45m", "<1m", or "0m" for none; rounded down to the minute */
    fun duration(ms: Long): String {
        if (ms <= 0L) return "0m"
        val minutes = ms / 60_000L
        if (minutes == 0L) return "<1m"
        val hours = minutes / 60
        val rest = minutes % 60
        return when {
            hours == 0L -> "${rest}m"
            rest == 0L -> "${hours}h"
            else -> "${hours}h ${rest}m"
        }
    }

    /** Only the biggest unit, for the home screen: "2h" for 2h 40m, "45m", "<1m", or "0m"; rounded down */
    fun biggestUnit(ms: Long): String {
        val minutes = ms / 60_000L
        return if (minutes >= 60) "${minutes / 60}h" else duration(ms)
    }

    /** [minutes] as a duration: "1h 30m" */
    fun minutes(minutes: Int) = duration(minutes * 60_000L)

    /** A share in whole percent: "<1%" for one above nothing but under 1%, else rounded, "25%" */
    fun percent(share: Float): String = if (share > 0f && share < 1f) "<1%" else "${Math.round(share)}%"

    fun ago(at: LocalDateTime, now: LocalDateTime, locale: Locale = Locale.getDefault()): String {
        val minutes = java.time.Duration.between(at, now).toMinutes()
        val days = java.time.temporal.ChronoUnit.DAYS.between(at.toLocalDate(), now.toLocalDate())
        return when {
            minutes < 1 -> "now"
            minutes < 60 -> "${minutes}m ago"
            minutes < 24 * 60 -> "${minutes / 60}h ago"
            days < AGO_DAYS -> "${days}d ago"
            else -> date(at.toLocalDate(), now.toLocalDate(), locale)
        }
    }

    fun ago(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val zone = ZoneId.systemDefault()
        return ago(LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), zone), LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone))
    }

    fun date(date: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String =
        date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMM" else "d MMM yyyy", locale))

    private const val AGO_DAYS = 7L

    fun count(value: Long, locale: Locale = Locale.getDefault()): String = String.format(locale, "%,d", value)

    fun count(value: Int, locale: Locale = Locale.getDefault()): String = count(value.toLong(), locale)

    fun folderCount(value: Int, locale: Locale = Locale.getDefault()): String? = value.takeIf { it != 0 }?.let { count(it, locale) }

    fun decimal(value: Float, locale: Locale = Locale.getDefault()): String = String.format(locale, "%.1f", value)

    fun money(cents: Long, locale: Locale = Locale.getDefault()): String =
        if (cents < 0) "−" + money(-cents, locale) else String.format(locale, "$%,d.%02d", cents / 100, cents % 100)

    fun price(cents: Long, locale: Locale = Locale.getDefault()): String = when {
        cents < 0 -> "−" + price(-cents, locale)
        cents % 100 == 0L -> String.format(locale, "$%,d", cents / 100)
        else -> money(cents, locale)
    }

    fun moneyShort(cents: Long, locale: Locale = Locale.getDefault()): String = when {
        cents < 0 -> "−" + moneyShort(-cents, locale)
        cents >= 10_000 -> String.format(locale, "$%,d", (cents + 50) / 100)
        else -> money(cents, locale)
    }
}
