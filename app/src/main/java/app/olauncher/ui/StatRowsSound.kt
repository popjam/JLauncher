package app.olauncher.ui

import app.olauncher.R
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.Formats
import app.olauncher.helper.Music
import app.olauncher.helper.Sleep
import app.olauncher.helper.Spending
import app.olauncher.helper.StatKind
import app.olauncher.helper.StatRanks
import app.olauncher.helper.Vibecoding
import app.olauncher.helper.Week
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit

private const val HOUR = 3_600_000L
private const val MINUTE = 60_000L

private fun StatFigures.length(ms: Long) = Formats.duration(ms)

private fun StatFigures.hours(value: Float) = Formats.duration((value * HOUR).toLong())

private fun StatFigures.hourRange(hour: Int) = text(R.string.sleep_span, Formats.hour(context, hour), Formats.hour(context, (hour + 1) % 24))

private fun StatFigures.hourRows(amounts: List<Long>): List<DataRow> {
    val used = amounts.indices.filter { amounts[it] > 0 }
    return ListRows.ranked(used.map { line("hour$it", hourRange(it), length(amounts[it]), FolderIcons.CLOCK, stat.themeColor) }, used.map { amounts[it].toFloat() })
}

private fun StatFigures.playerName(pkg: String): String =
    runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()?.ifEmpty { null }
        ?: StatPageFragment.KNOWN_PLAYERS[pkg]
        ?: pkg.split('.').let { parts -> parts.getOrNull(parts.size - 2) ?: parts.last() }.replaceFirstChar { it.uppercase() }

internal fun musicRows(f: StatFigures): List<DataRow> {
    val context = f.context
    val on = Spending.isEnabled(context)
    val days = Music.days(context)
    val icon = StatIcons.MUSIC
    val today = LocalDate.now()
    val notify: (androidx.fragment.app.Fragment) -> Unit = { page -> page.context?.let { Spending.openSettings(it) } }
    val titles = listOf(R.string.music_listening, R.string.music_each_day, R.string.music_when, R.string.music_top_artists, R.string.music_on_repeat,
        R.string.music_new, R.string.music_and_mood, R.string.music_apps)
    if (days.isEmpty()) {
        return if (!on) listOf(f.missingRow(R.string.music_listening, icon, f.text(R.string.lists_needs_access), notify))
        else titles.take(1).map { f.missingRow(it, icon, f.text(R.string.lists_stats_nothing_played)) }
    }
    val first = days.keys.min()
    val recent = days.filterKeys { it > today.minusDays(StatPageFragment.MUSIC_DAYS.toLong()) }
    val values = days.mapValues { it.value.ms / HOUR.toFloat() }
    val sig = days.map { (d, day) -> d to day.ms }

    val listening = if (!on) f.missingRow(R.string.music_listening, icon, f.text(R.string.lists_needs_access), notify) else {
        val span = minOf(StatPageFragment.MUSIC_DAYS.toLong(), ChronoUnit.DAYS.between(first, today) + 1)
        val usual = (0 until span).sumOf { days[today.minusDays(it)]?.ms ?: 0L } / span
        val played = days.filterValues { it.ms >= MINUTE }.keys
        val streak = StatRanks.streaks(played, today).first
        val week = days.filterKeys { it >= Week.start(today) }.values.sumOf { it.ms }
        f.barsRow(R.string.music_listening, icon, f.length(days[today]?.ms ?: 0L), values, { f.hours(it) }, total = true, same = sig,
            dayRows = { date ->
                days[date]?.artists?.entries?.sortedByDescending { it.value }?.take(3)?.map { f.line("artist/${it.key}", it.key, f.length(it.value), icon) }.orEmpty()
            },
            rows = {
                listOf(
                    f.line("week", f.text(R.string.this_week), f.length(week), DayIcons.CALENDAR),
                    f.line("usual", f.text(R.string.lists_stats_usual_day), f.length(usual), FolderIcons.CHART),
                    f.line("streak", f.text(R.string.streak), context.resources.getQuantityString(R.plurals.day_count, streak, streak), StatIcons.FLAME),
                )
            })
    }

    val most = days.values.maxOf { it.ms }.coerceAtLeast(1L)
    val shades = StatKind.MUSIC.shades!!
    val calendar = f.calendarRow(R.string.music_each_day, DayIcons.CALENDAR, dayWords(context, days.values.count { it.ms >= MINUTE }),
        days.filterValues { it.ms >= MINUTE }.mapValues { RowPart.Day(ColorUtils.blendARGB(shades.first, shades.second, it.value.ms.toFloat() / most)) },
        dayText = { date -> days[date]?.let { f.length(it.ms) } },
        totals = { month -> listOf(f.line("month", f.text(R.string.music_listening), f.length(days.filterKeys { YearMonth.from(it) == month }.values.sumOf { it.ms }), icon)) })

    val timed = recent.values.filter { it.hours.size == 24 }
    val hours = (0 until 24).map { h -> timed.sumOf { it.hours[h] } }
    val total = hours.sum()
    val whenRow = if (total < 10 * MINUTE) f.missingRow(R.string.music_when, FolderIcons.CLOCK, f.text(R.string.lists_short_not_enough)) else {
        val peak = (0 until 24).maxBy { h -> (0..2).sumOf { hours[(h + it) % 24] } }
        f.pageRow(R.string.music_when, FolderIcons.CLOCK, f.text(R.string.sleep_span, Formats.hour(context, peak), Formats.hour(context, (peak + 3) % 24)), hours) {
            listOf(RowPart.Rows(f.hourRows(hours)))
        }
    }

    fun ranking(title: Int, image: String, value: String?, of: (Music.Day) -> Map<String, Long>, row: (List<Pair<String, Long>>) -> List<DataRow>): DataRow {
        if (value == null) return f.missingRow(title, image, f.text(R.string.lists_stats_nothing_played))
        val amounts = days.mapValues { of(it.value).values.sum().toFloat() }
        return f.barsRow(title, image, value, values, { f.hours(it) }, total = true, same = days.map { it.key to amounts[it.key] },
            rows = { shown -> row(StatRanks.totals(shown) { date -> days[date]?.let(of).orEmpty() }) })
    }

    val artists = ranking(R.string.music_top_artists, icon, StatRanks.totals(recent.keys.toList()) { recent.getValue(it).artists }.firstOrNull()?.first,
        { it.artists }) { found -> f.rankedRows(found, { icon }, { f.length(it) }) }

    val plays: (Music.Day) -> Map<String, Long> = { day -> day.plays.mapValues { it.value.toLong() } }
    val repeated = StatRanks.totals(recent.keys.toList()) { plays(recent.getValue(it)) }.firstOrNull { it.second >= 2 }
    fun trackName(key: String) = Music.splitTrack(key).let { (title, artist) -> if (artist.isNotEmpty()) "$title · $artist" else title }
    val tracks = ranking(R.string.music_on_repeat, StatIcons.LOOP, repeated?.let { trackName(it.first) }, plays) { found ->
        f.rankedRows(found, { StatIcons.LOOP }, { context.resources.getQuantityString(R.plurals.music_plays, it.toInt(), it.toInt()) }) { key, value, image ->
            DataRow(key, trackName(key), image, f.stat.themeColor, value)
        }
    }

    val heard = mutableMapOf<String, LocalDate>()
    days.entries.sortedBy { it.key }.forEach { (date, day) -> day.artists.keys.forEach { heard.putIfAbsent(it, date) } }
    val since = maxOf(first.plusDays(StatPageFragment.MUSIC_NEW_AFTER), today.minusDays(StatPageFragment.MUSIC_DAYS.toLong()))
    val found = heard.filterValues { it > since }.keys.associateWith { artist -> recent.values.sumOf { it.artists[artist] ?: 0L } }
        .entries.sortedByDescending { it.value }
    val new = if (found.isEmpty()) f.missingRow(R.string.music_new, StatIcons.BULB, f.text(R.string.lists_short_not_enough)) else {
        f.pageRow(R.string.music_new, StatIcons.BULB, Formats.count(found.size), found.map { it.key to it.value }) {
            val rows = found.map { (artist, ms) -> DataRow(artist, artist, icon, f.stat.themeColor, f.shortDate(heard.getValue(artist)) + " · " + f.length(ms)) }
            listOf(RowPart.Rows(ListRows.ranked(rows, found.map { it.value.toFloat() })))
        }
    }

    val every = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= today }.toList()
    val mood = f.moodByRow(R.string.music_and_mood, every, listOf(
        listOf(R.string.lists_stats_no_music, R.string.lists_stats_under_hour, R.string.music_lots).map { f.text(it) } to { date: LocalDate ->
            val ms = days[date]?.ms ?: 0L
            if (ms < MINUTE) 0 else if (ms < HOUR) 1 else 2
        }), groupMin = StatPageFragment.MIN_TAKEN_DAYS)

    val used = StatRanks.totals(recent.keys.toList()) { recent.getValue(it).apps }
    val apps = if (used.size < 2) null else f.pageRow(R.string.music_apps, StatIcons.PHONE, f.playerName(used.first().first), used) {
        listOf(RowPart.Rows(f.rankedRows(used, { StatIcons.PHONE }, { f.length(it) }) { pkg, value, image ->
            DataRow(pkg, f.playerName(pkg), image, f.stat.themeColor, value, thing = RowLooks.app(f.playerName(pkg)))
        }))
    }.with(valueThing = RowLooks.app(f.playerName(used.first().first)))

    return listOfNotNull(listening, calendar, whenRow, artists, tracks, new, mood, apps)
}

internal fun vibeRows(f: StatFigures): List<DataRow> {
    val context = f.context
    val icon = StatIcons.CODE
    if (DeviceTime.folder(context).isEmpty()) return listOf(f.missingRow(R.string.vibe_today, icon, f.text(R.string.lists_short_drive), FolderPick::open))
    val days = Vibecoding.days(context).filterValues { it.hasTime }
    if (days.isEmpty()) return listOf(f.missingRow(R.string.vibe_today, icon, f.text(R.string.lists_stats_no_days)))
    val today = LocalDate.now()
    val recent = days.filterKeys { it > today.minusDays(StatPageFragment.VIBE_DAYS.toLong()) }
    val past = days.filterKeys { it < today && it >= today.minusDays(StatPageFragment.HABIT_DAYS.toLong()) }.values
    val sig = days.map { (d, day) -> listOf(d, day.minutes, day.prompts, day.cost) }
    val updated = Vibecoding.updated(context)

    val now = f.barsRow(R.string.vibe_today, icon, f.length((days[today]?.minutes ?: 0) * MINUTE), days.mapValues { it.value.minutes / 60f }, { f.hours(it) },
        total = true, same = sig,
        dayRows = { date ->
            days[date]?.let { day ->
                listOfNotNull(
                    f.line("prompts", f.text(R.string.lists_stats_prompts), Formats.count(day.prompts), StatIcons.CHAT),
                    day.projects.maxByOrNull { it.value.minutes }?.let { f.line("project", it.key, f.length(it.value.minutes * MINUTE), StatIcons.CODE) },
                )
            }.orEmpty()
        },
        rows = { shown ->
            f.average(shown.mapNotNull { days[it]?.minutes?.div(60f) }) { f.hours(it) } +
                listOfNotNull(updated.takeIf { it > 0 }?.let { f.line("updated", f.text(R.string.gp_updated), Formats.ago(it), FolderIcons.CLOCK) })
        })

    val usual = if (past.size < 2) f.missingRow(R.string.vibe_usual_title, FolderIcons.CHART, f.text(R.string.lists_after_days, 2)) else {
        val average = f.length(past.sumOf { it.minutes } * MINUTE / StatPageFragment.HABIT_DAYS)
        f.pageRow(R.string.vibe_usual_title, FolderIcons.CHART, average, sig) {
            listOf(RowPart.Rows(listOf(
                f.line("time", f.text(R.string.lists_average), average, FolderIcons.CHART),
                f.line("prompts", f.text(R.string.lists_stats_prompts), Formats.count(past.sumOf { it.prompts } / StatPageFragment.HABIT_DAYS), StatIcons.CHAT),
                f.line("off", f.text(R.string.lists_stats_days_off), Formats.count(StatPageFragment.HABIT_DAYS - past.size), StatIcons.SLEEP),
            )))
        }
    }

    val minutes = (0 until 24).map { h -> recent.values.sumOf { it.hours[h] }.toLong() }
    val whenRow = if (minutes.sum() == 0L) f.missingRow(R.string.vibe_when, FolderIcons.CLOCK, f.text(R.string.lists_stats_no_days)) else {
        val share = Formats.percent((0 until 24).filter { it >= 23 || it < 5 }.sumOf { minutes[it] } * 100f / minutes.sum())
        f.pageRow(R.string.vibe_when, FolderIcons.CLOCK, share, minutes) {
            val late = ContextCompat.getColor(context, R.color.holiday)
            listOf(RowPart.Rows(listOf(f.line("late", f.text(R.string.lists_stats_late_share), share, StatIcons.SLEEP, late)) +
                f.hourRows(minutes.map { it * MINUTE })))
        }
    }

    val since = days.keys.min()
    val before = days.filterKeys { it < today }
    val nights = Sleep.nights(context)
    val lateDates = before.filter { (_, d) -> d.last?.let { it >= "23:00" } == true || d.hours.take(5).sum() > 0 }.keys
    val lateSleep = lateDates.mapNotNull { nights[it.plusDays(1)]?.asleepMs }
    val otherSleep = nights.filterKeys { it.minusDays(1) !in lateDates && it.minusDays(1) >= since }.values.map { it.asleepMs }
    val sleep = if (lateSleep.size < 2 || otherSleep.size < 2) emptyList() else listOf(
        f.line("lateSleep", f.text(R.string.lists_stats_sleep_late), f.length(lateSleep.average().toLong()), StatIcons.SLEEP),
        f.line("otherSleep", f.text(R.string.lists_stats_sleep_otherwise), f.length(otherSleep.average().toLong()), StatIcons.SLEEP),
    )
    val you = f.moodByRow(R.string.vibe_and_you, f.dates.filter { it >= since }, listOf(
        listOf(R.string.vibe_none, R.string.social_under_1, R.string.social_1_3, R.string.vibe_3_plus).map { f.text(it) } to { date: LocalDate ->
            val m = before[date]?.minutes ?: 0
            if (m == 0) 0 else if (m < 60) 1 else if (m < 180) 2 else 3
        }), extra = sleep)

    val spent = recent.values.sumOf { it.cost }
    fun money(dollars: Float) = Formats.money(Math.round(dollars * 100).toLong())
    val cost = if (spent <= 0.0) f.missingRow(R.string.vibe_cost, StatIcons.MONEY, f.text(R.string.lists_stats_no_days))
    else f.barsRow(R.string.vibe_cost, StatIcons.MONEY, money(spent.toFloat()), days.mapValues { it.value.cost.toFloat() }, ::money, total = true, same = sig)

    return listOfNotNull(now, usual, whenRow, you, cost)
}
