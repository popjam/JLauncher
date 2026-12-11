package app.olauncher.helper

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * The right-hand values of the Projects list, as pure rules: goosepipe's running update closest to done
 * (its percent), else when the last one finished; the Newsletter's run being made (its percent), else
 * when the last issue was made; any other project, when it was last worked on. Shown in one compact form
 * ([text]): "88%", "Today", "Yesterday", "3d ago", "14 Nov".
 */
object ProjectHints {

    /** What a project's row says: a [Percent] done, or the day something last happened ([Ago]) */
    sealed class Hint {
        data class Percent(val percent: Int) : Hint()
        data class Ago(val date: LocalDate) : Hint()
    }

    /** The hint as it's written ([text]) */
    sealed class Text {
        data class Percent(val percent: Int) : Text()
        object Today : Text()
        object Yesterday : Text()
        data class DaysAgo(val days: Int) : Text()
        data class Date(val date: LocalDate, val withYear: Boolean) : Text()
    }

    /** "3d ago" up to this many days ago, then the date */
    const val DAYS_AGO = 13

    /**
     * goosepipe: of the updates still running (under 100%), the percent of the one closest to done; with
     * none running, the day the last finished one last changed; null with neither.
     */
    fun goosepipe(updates: List<GoosepipeUpdates.Update>, zone: ZoneId = ZoneId.systemDefault()): Hint? {
        val update = goosepipeUpdate(updates, zone) ?: return null
        return if (!update.finished) Hint.Percent(update.percent) else day(update.updated, zone)?.let { Hint.Ago(it) }
    }

    /**
     * The update goosepipe's hint is about (what tapping the hint opens): the running one closest to
     * done, else the finished one that last changed; null with neither.
     */
    fun goosepipeUpdate(updates: List<GoosepipeUpdates.Update>, zone: ZoneId = ZoneId.systemDefault()): GoosepipeUpdates.Update? =
        updates.filter { !it.finished }.maxByOrNull { it.percent }
            ?: updates.filter { it.finished }.mapNotNull { u -> day(u.updated, zone)?.let { u to it } }.maxByOrNull { it.second }?.first

    /**
     * The Newsletter: while a run is being made, its percent; otherwise the day the newest issue was made
     * (an issue's date, "2026-11-23 21:40"), or when the last run was sent if no issue says; null with
     * nothing to go on.
     */
    fun newsletter(status: NewsletterSync.Status?, issues: List<NewsletterSync.Issue>, zone: ZoneId = ZoneId.systemDefault()): Hint? {
        if (status?.running == true) return Hint.Percent(status.percent.coerceIn(0, 100))
        val newest = issues.mapNotNull { issueDay(it.date) }.maxOrNull()
            ?: status?.finishedAt?.takeIf { it > 0 && status.state == "sent" }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        return newest?.let { Hint.Ago(it) }
    }

    /** How [hint] is written on [today] */
    fun text(hint: Hint, today: LocalDate): Text = when (hint) {
        is Hint.Percent -> Text.Percent(hint.percent)
        is Hint.Ago -> {
            val days = ChronoUnit.DAYS.between(hint.date, today)
            when {
                days <= 0L -> Text.Today
                days == 1L -> Text.Yesterday
                days <= DAYS_AGO -> Text.DaysAgo(days.toInt())
                else -> Text.Date(hint.date, hint.date.year != today.year)
            }
        }
    }

    /** The day of an ISO instant ("2026-12-06T02:53:07Z") or date-time in [zone]; null if it isn't one */
    fun day(iso: String?, zone: ZoneId): LocalDate? {
        val text = iso?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { Instant.parse(text).atZone(zone).toLocalDate() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(text).toLocalDate() }.getOrNull()
            ?: runCatching { LocalDate.parse(text.take(10)) }.getOrNull()
    }

    /** The day of an issue's date ("2026-11-23 21:40"), or null */
    private fun issueDay(date: String): LocalDate? = runCatching { LocalDate.parse(date.trim().take(10)) }.getOrNull()
}
