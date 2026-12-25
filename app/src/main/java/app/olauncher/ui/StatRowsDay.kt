package app.olauncher.ui

import android.Manifest
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.Formats
import app.olauncher.helper.People
import app.olauncher.helper.Places
import app.olauncher.helper.Sleep
import app.olauncher.helper.Social
import app.olauncher.helper.Spending
import app.olauncher.helper.StatRanks
import app.olauncher.helper.WeatherHistory
import app.olauncher.helper.Week
import app.olauncher.helper.appUsagePermissionGranted
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit

private const val HOUR = 3_600_000L
private const val WORK_DAY_MS = HOUR

private fun offset(time: LocalDateTime, date: LocalDate) = ChronoUnit.MINUTES.between(date.atStartOfDay(), time).toInt()

private fun StatFigures.clock(time: LocalTime) = Formats.time(context, time)

private fun StatFigures.clock(minutes: Int) = clock(LocalTime.MIDNIGHT.plusMinutes(Math.floorMod(minutes, 1440).toLong()))

private fun StatFigures.span(night: Sleep.Night) = text(R.string.sleep_span, clock(night.bedtime.toLocalTime()), clock(night.wake.toLocalTime()))

private fun StatFigures.length(ms: Long) = Formats.duration(ms)

internal fun sleepRows(f: StatFigures): List<DataRow> {
    val context = f.context
    val nights = Sleep.nights(context)
    val icon = StatIcons.SLEEP
    if (nights.isEmpty()) {
        val access = context.appUsagePermissionGranted()
        val row = f.missingRow(R.string.sleep_last_night, icon, f.text(if (access) R.string.lists_stats_no_nights else R.string.lists_needs_access),
            if (access) null else ::usageAccess)
        return listOf(row, f.dailyRow())
    }
    val today = LocalDate.now()
    val recent = nights.filterKeys { it > today.minusDays(StatPageFragment.SLEEP_DAYS.toLong()) }
    val asleep = nights.mapValues { it.value.asleepMs / HOUR.toFloat() }
    val hours = { value: Float -> f.length((value * HOUR).toLong()) }

    fun usual(days: Collection<LocalDate>): List<DataRow> {
        val shown = days.mapNotNull { date -> nights[date]?.let { date to it } }
        if (shown.isEmpty()) return emptyList()
        return listOf(
            f.line("asleep", f.text(R.string.lists_stats_usual_asleep), f.length(shown.map { it.second.asleepMs }.average().toLong()), icon),
            f.line("bed", f.text(R.string.lists_stats_usual_bed), f.clock(shown.map { (d, n) -> offset(n.bedtime, d) }.average().toInt()), icon),
            f.line("wake", f.text(R.string.lists_stats_usual_wake), f.clock(shown.map { (d, n) -> offset(n.wake, d) }.average().toInt()), FolderIcons.CLOCK),
        )
    }

    fun night(date: LocalDate, night: Sleep.Night) = DataRow("night$date", f.shortDate(date), icon, night.let { f.stat.faceColor(context, Sleep.faceFor(it.asleepMs)) },
        f.span(night), open = NavRoute(R.id.dayFragment, DayFragment.args(date)))

    val latest = nights.getValue(nights.keys.max())
    val last = f.barsRow(R.string.sleep_last_night, icon, f.length(latest.asleepMs), asleep, hours,
        barColor = { f.stat.faceColor(context, Sleep.faceFor((it * HOUR).toLong())) },
        same = nights.map { (d, n) -> Triple(d, n.start, n.end) },
        dayRows = { date ->
            nights[date]?.let { n ->
                listOf(night(date, n), f.line("checks", context.resources.getQuantityString(R.plurals.sleep_checks, n.checks, n.checks), null, StatIcons.PHONE))
            }.orEmpty()
        },
        rows = { days -> usual(days) })

    val times = if (nights.size < 2) f.missingRow(R.string.sleep_times, FolderIcons.CLOCK, f.text(R.string.lists_after_days, 2)) else {
        val usualNights = recent.ifEmpty { nights }
        val value = f.text(R.string.sleep_span, f.clock(usualNights.map { (d, n) -> offset(n.bedtime, d) }.average().toInt()),
            f.clock(usualNights.map { (d, n) -> offset(n.wake, d) }.average().toInt()))
        f.pageRow(R.string.sleep_times, FolderIcons.CLOCK, value, nights.map { (d, n) -> Triple(d, n.start, n.end) }) {
            listOf(RowPart.Rows(usual(usualNights.keys) + nights.keys.sortedDescending().take(StatPageFragment.SLEEP_DAYS).map { night(it, nights.getValue(it)) }))
        }
    }

    val phone = if (recent.size < 2) f.missingRow(R.string.sleep_phone, StatIcons.PHONE, f.text(R.string.lists_after_days, 2)) else
        f.barsRow(R.string.sleep_phone, StatIcons.PHONE, f.length(recent.values.map { it.lateMs }.average().toLong()),
            nights.mapValues { it.value.lateMs / HOUR.toFloat() }, hours,
            same = nights.map { (d, n) -> Triple(d, n.lateMs, n.morningMs) },
            dayRows = { date ->
                nights[date]?.let { listOf(f.line("morning", f.text(R.string.sleep_morning_row), f.length(it.morningMs), StatIcons.SUNRISE)) }.orEmpty()
            },
            rows = { days ->
                val shown = days.mapNotNull { nights[it] }
                if (shown.isEmpty()) emptyList() else listOf(
                    f.line("late", f.text(R.string.lists_average), f.length(shown.map { it.lateMs }.average().toLong()), FolderIcons.CHART),
                    f.line("lateNights", f.text(R.string.lists_stats_late_nights), f.text(R.string.n_of, shown.count { it.lateMs >= StatPageFragment.SLEEP_LATE_MS }, shown.size), StatIcons.PHONE),
                    f.line("morningAverage", f.text(R.string.sleep_morning_row), f.length(shown.map { it.morningMs }.average().toLong()), StatIcons.SUNRISE),
                )
            })

    val energy = f.stats.firstOrNull { it.id != MoodStore.MOOD && it.name.contains("energy", ignoreCase = true) }
    val eleven = LocalTime.of(23, 0)
    val one = LocalTime.of(1, 0)
    val bedNames = listOf(f.text(R.string.sleep_before, f.clock(eleven)), Formats.timeRange(context, eleven, LocalTime.MIDNIGHT),
        Formats.timeRange(context, LocalTime.MIDNIGHT, one), f.text(R.string.sleep_after, f.clock(one)))
    val byBed: (LocalDate) -> Int? = { date ->
        nights[date]?.let { n ->
            val bed = offset(n.bedtime, date)
            if (bed < -60) 0 else if (bed < 0) 1 else if (bed < 60) 2 else 3
        }
    }
    val byHours: (LocalDate) -> Int? = { date ->
        nights[date]?.let { n -> (n.asleepMs / HOUR.toDouble()).let { if (it < 6) 0 else if (it < 7) 1 else if (it < 8) 2 else 3 } }
    }
    val mood = f.moodByRow(R.string.sleep_and_day, nights.keys,
        listOf(bedNames to byBed, listOf(R.string.sleep_under_6, R.string.sleep_6_7, R.string.sleep_7_8, R.string.sleep_8_plus).map { f.text(it) } to byHours),
        measured = listOfNotNull(f.stats.firstOrNull { it.id == MoodStore.MOOD }, energy))

    return listOfNotNull(last, times, phone, mood, f.dailyRow())
}

internal fun weatherRows(f: StatFigures): List<DataRow> {
    val context = f.context
    val days = WeatherHistory.days(context)
    val icon = StatIcons.SUN
    fun temp(celsius: Float) = WeatherHistory.tempText(context, celsius)
    if (days.isEmpty()) return listOf(f.missingRow(R.string.weather_today, icon, f.text(R.string.lists_stats_no_days)), f.dailyRow())
    val today = LocalDate.now()
    val day = days[today] ?: days.getValue(days.keys.max())
    fun dayRows(date: LocalDate): List<DataRow> = days[date]?.let {
        listOf(
            f.line("low", f.text(R.string.lists_stats_low), temp(it.min), icon),
            f.line("rain", f.text(R.string.lists_stats_rain), f.text(R.string.lists_stats_mm, Formats.decimal(it.rain)), StatIcons.RAIN),
            f.line("sun", f.text(R.string.lists_stats_sun), f.length((it.sunHours * HOUR).toLong()), icon),
            f.line("daylight", f.text(R.string.lists_stats_daylight), f.length((it.daylightHours * HOUR).toLong()), StatIcons.SUNRISE),
        )
    }.orEmpty()
    val now = f.barsRow(R.string.weather_today, icon, temp(day.max), days.mapValues { it.value.max }, ::temp,
        same = days.map { (d, w) -> Triple(d, w.max, w.rain) }, dayRows = ::dayRows)
    val mood = f.moodByRow(R.string.weather_and_mood, days.keys, listOf(
        listOf(R.string.weather_group_sunny, R.string.weather_group_mixed, R.string.weather_group_grey, R.string.weather_group_rainy).map { f.text(it) } to { date: LocalDate ->
            days[date]?.let { if (it.rainy) 3 else if (it.sunHours >= 6f) 0 else if (it.sunHours >= 2f) 1 else 2 }
        }))
    val lengths = days.values.map { it.daylightHours }.sorted()
    val daylight = if (lengths.size < 30 || lengths.last() - lengths.first() < 1.5f) {
        f.missingRow(R.string.weather_daylight_and_mood, StatIcons.SUNRISE, f.text(R.string.lists_short_not_enough))
    } else {
        val low = lengths[lengths.size / 3]
        val high = lengths[lengths.size * 2 / 3]
        f.moodByRow(R.string.weather_daylight_and_mood, days.keys, listOf(
            listOf(f.text(R.string.weather_daylight_short, f.length((low * HOUR).toLong())), f.text(R.string.weather_daylight_middle),
                f.text(R.string.weather_daylight_long, f.length((high * HOUR).toLong()))) to { date: LocalDate ->
                days[date]?.daylightHours?.let { if (it < low) 0 else if (it < high) 1 else 2 }
            }))
    }
    return listOfNotNull(now, mood, daylight, f.dailyRow())
}

internal fun peopleRows(f: StatFigures): List<DataRow> {
    val context = f.context
    if (People.needsUpgrade(context)) runCatching { People.refresh(context.applicationContext, force = true) }
    val days = People.days(context)
    val messagesOn = Spending.isEnabled(context)
    val calls = People.hasCallLog(context)
    val icon = StatIcons.CHAT
    val today = LocalDate.now()
    val notify: (androidx.fragment.app.Fragment) -> Unit = { page -> page.context?.let { Spending.openSettings(it) } }
    fun person(name: String, value: String, image: String) = DataRow(name, name, image, f.stat.themeColor, value, open = personRoute(name))

    fun usual(): List<DataRow> {
        val past = days.filterKeys { it < today && it >= today.minusDays(StatPageFragment.HABIT_DAYS.toLong()) }.values
        if (past.size < 2) return emptyList()
        return listOf(
            f.line("usualMessages", f.text(R.string.lists_stats_usual_messages), Formats.decimal(past.map { it.messages }.average().toFloat()), icon),
            f.line("usualPeople", f.text(R.string.lists_stats_usual_people), Formats.decimal(past.map { it.people }.average().toFloat()), StatIcons.SOCIAL),
            f.line("usualTalking", f.text(R.string.lists_stats_usual_talking), f.length(past.sumOf { it.talkMs } / past.size), StatIcons.PHONE),
        )
    }

    val now = when {
        !messagesOn -> f.missingRow(R.string.people_today, icon, f.text(R.string.lists_needs_access), notify)
        days.isEmpty() -> f.missingRow(R.string.people_today, icon, f.text(R.string.lists_stats_no_days))
        else -> {
            val day = days[today]
            f.barsRow(R.string.people_today, icon, Formats.count(day?.messages ?: 0), days.mapValues { it.value.messages.toFloat() }, { Formats.count(Math.round(it)) },
                total = true, same = days.map { (d, v) -> listOf(d, v.messages, v.people, v.calls, v.talkMs) },
                dayRows = { date ->
                    days[date]?.let {
                        listOf(
                            f.line("people", f.text(R.string.lists_stats_people), Formats.count(it.people), StatIcons.SOCIAL),
                            f.line("calls", f.text(R.string.people_calls_title), Formats.count(it.calls), StatIcons.PHONE),
                            f.line("talking", f.text(R.string.lists_stats_on_calls), f.length(it.talkMs), StatIcons.PHONE),
                        )
                    }.orEmpty()
                },
                rows = { usual() })
        }
    }

    val top = StatRanks.totals(days.keys.toList()) { date -> days.getValue(date).from.mapValues { it.value.toLong() } }
    val messages = if (top.isEmpty()) f.missingRow(R.string.people_who_messages, StatIcons.SOCIAL,
        f.text(if (messagesOn) R.string.lists_stats_no_days else R.string.lists_needs_access), notify.takeUnless { messagesOn })
    else f.barsRow(R.string.people_who_messages, StatIcons.SOCIAL, top.first().first, days.mapValues { it.value.from.values.sum().toFloat() },
        { Formats.count(Math.round(it)) }, total = true, same = days.map { it.key to it.value.from }, rows = { shown ->
            val found = StatRanks.totals(shown) { date -> days[date]?.from?.mapValues { it.value.toLong() }.orEmpty() }
            f.rankedRows(found, { icon }, { Formats.count(it) }, ::person)
        }).with(valueThing = RowLooks.thing(context, personRoute(top.first().first)))

    val talked = StatRanks.totals(days.keys.toList()) { date -> days.getValue(date).talkedWith }
    val phone = when {
        !calls -> f.missingRow(R.string.people_calls_title, StatIcons.PHONE, f.text(R.string.lists_needs_access)) { page ->
            (page as? DataListPageFragment)?.ask(Manifest.permission.READ_CALL_LOG) { app ->
                Thread { runCatching { People.refresh(app, force = true) } }.start()
            }
        }
        talked.isEmpty() -> f.missingRow(R.string.people_calls_title, StatIcons.PHONE, f.text(R.string.people_calls_none))
        else -> {
            val week = days.filterKeys { it >= Week.start(today) }.values.sumOf { it.talkMs }
            f.barsRow(R.string.people_calls_title, StatIcons.PHONE, f.length(week), days.mapValues { it.value.talkMs / HOUR.toFloat() },
                { f.length((it * HOUR).toLong()) }, total = true, same = days.map { it.key to it.value.talkedWith }, rows = { shown ->
                    val found = StatRanks.totals(shown) { date -> days[date]?.talkedWith.orEmpty() }
                    f.rankedRows(found, { StatIcons.PHONE }, { f.length(it) }, ::person)
                })
        }
    }

    val mood = f.moodByRow(R.string.people_and_mood, days.keys, listOf(
        listOf(R.string.people_group_none, R.string.people_group_few, R.string.people_group_some, R.string.people_group_many).map { f.text(it) } to { date: LocalDate ->
            days[date]?.messages?.let { if (it == 0) 0 else if (it < People.FEW_MESSAGES) 1 else if (it < People.SOME_MESSAGES) 2 else 3 }
        }))

    return listOfNotNull(now, messages, phone, mood, f.dailyRow())
}

private fun StatFigures.doneDays() = dates.filter { date -> dayOf(date)?.face(stat.id)?.let { !isRest(it) } == true }.toSet()

private fun StatFigures.faceDays(): Map<LocalDate, RowPart.Day> = dates.mapNotNull { date ->
    val face = dayOf(date)?.face(stat.id) ?: return@mapNotNull null
    date to RowPart.Day(stat.faceColor(context, face), hollow = isRest(face))
}.toMap()

internal fun meditationRows(f: StatFigures): List<DataRow> {
    val done = f.doneDays()
    val (current, best) = StatRanks.streaks(done, LocalDate.now())
    fun days(count: Int) = f.context.resources.getQuantityString(R.plurals.day_count, count, count)
    val streak = if (f.faceDays().isEmpty()) f.missingRow(R.string.streak, StatIcons.FLAME, f.text(R.string.lists_stats_no_days))
    else f.calendarRow(R.string.streak, StatIcons.FLAME, days(current), f.faceDays(), totals = { month ->
        listOf(
            f.line("current", f.text(R.string.streak), days(current), StatIcons.FLAME),
            f.line("best", f.text(R.string.lists_stats_best_run), days(best), StatIcons.SUNRISE),
            f.line("month", f.text(R.string.streak_done), Formats.count(done.count { YearMonth.from(it) == month }), StatIcons.CHECK),
        )
    })
    return listOf(streak, f.dailyRow())
}

internal fun medicineRows(f: StatFigures): List<DataRow> {
    val days = f.faceDays()
    if (days.isEmpty()) return listOf(f.missingRow(R.string.stat_taken, StatIcons.CAPSULE, f.text(R.string.lists_stats_no_days)))
    return listOf(f.calendarRow(R.string.stat_taken, StatIcons.CAPSULE, f.dayText(f.stat, LocalDate.now()), days, totals = { month ->
        listOf(f.line("taken", f.text(R.string.taken), Formats.count(days.count { (date, day) -> YearMonth.from(date) == month && !day.hollow }), StatIcons.CAPSULE))
    }))
}

internal fun coffeeRows(f: StatFigures): List<DataRow> {
    fun cups(date: LocalDate): Int? = f.dayOf(date)?.face(f.stat.id)?.let { f.stat.faces.indexOf(it).coerceAtLeast(0) }
    val values = f.dates.mapNotNull { date -> cups(date)?.let { date to it.toFloat() } }.toMap()
    if (values.isEmpty()) return listOf(f.missingRow(R.string.stat_cups, StatIcons.COFFEE, f.text(R.string.lists_stats_no_days)))
    return listOf(f.barsRow(R.string.stat_cups, StatIcons.COFFEE, cups(LocalDate.now())?.let { Formats.count(it) }, values, { Formats.decimal(it) },
        barColor = { if (it > StatPageFragment.CUPS_HOT) Style.WARNING else f.stat.themeColor }))
}

internal fun libidoRows(f: StatFigures): List<DataRow> {
    val context = f.context
    if (!DeviceTime.pornOn(context)) return listOf(f.dailyRow())
    val title = R.string.porn_usage
    val icon = StatIcons.LAPTOP
    if (DeviceTime.folder(context).isEmpty()) return listOf(f.missingRow(title, icon, f.text(R.string.lists_short_drive), FolderPick::open), f.dailyRow())
    val days = DeviceTime.days(context, DeviceTime.Device.MAC)
    if (days.isEmpty()) return listOf(f.missingRow(title, icon, f.text(R.string.lists_stats_no_days)), f.dailyRow())
    val minutes = days.mapValues { (_, day) -> day.apps.entries.filter { it.key.contains("VLC", ignoreCase = true) }.sumOf { it.value } }
    val start = Week.start(LocalDate.now())
    val week = minutes.filterKeys { it >= start }.values.sum()
    fun length(value: Float) = f.length(Math.round(value) * 60_000L)
    val row = f.barsRow(title, icon, length(week.toFloat()), minutes.mapValues { it.value.toFloat() }, ::length, total = true, rows = { shown ->
        listOf(f.line("watched", f.text(R.string.porn_watched), f.text(R.string.n_of, shown.count { (minutes[it] ?: 0) >= StatPageFragment.PORN_MIN_MINUTES }, shown.count { it in days }), icon))
    })
    return listOf(row, f.dailyRow())
}

private fun StatFigures.worked(date: LocalDate): Boolean? = dayOf(date)?.face(stat.id)?.let { !stat.isBlank(it) }

internal fun workRows(f: StatFigures): List<DataRow> {
    val context = f.context
    val days = Social.days(context)
    val today = LocalDate.now()
    val week = days.filterKeys { it >= Week.start(today) }.values
    val worked = week.count { it.workMs >= WORK_DAY_MS }
    val icon = StatIcons.BRIEFCASE
    val recent = days.filterKeys { it > today.minusDays(30) }.values.filter { it.workMs >= WORK_DAY_MS }
    val wifi: (androidx.fragment.app.Fragment) -> Unit = { page -> Routes.list(page, ListPages.PLACES)?.let { Nav.open(page, it) } }
    val thisWeek = if (recent.isEmpty() && Places.works(context).isEmpty()) f.missingRow(R.string.this_week, icon, f.text(R.string.lists_stats_set_work), wifi)
    else f.barsRow(R.string.this_week, icon, context.resources.getQuantityString(R.plurals.work_days_count, worked, worked),
        days.mapValues { it.value.workMs / HOUR.toFloat() }, { f.length((it * HOUR).toLong()) }, total = true, rows = { shown ->
            val found = shown.mapNotNull { days[it] }.filter { it.workMs >= WORK_DAY_MS }
            val arrive = found.mapNotNull { d -> d.stretches.firstOrNull { it.place in d.works }?.startTime?.toLocalTime()?.toSecondOfDay() }
            val leave = found.mapNotNull { d -> d.stretches.lastOrNull { it.place in d.works }?.endTime?.toLocalTime()?.toSecondOfDay() }
            if (found.isEmpty()) emptyList() else listOfNotNull(
                f.line("aDay", f.text(R.string.lists_stats_work_a_day), f.length(found.sumOf { it.workMs } / found.size), icon),
                arrive.takeIf { it.isNotEmpty() }?.let { f.line("arrive", f.text(R.string.lists_stats_arrive), f.clock(LocalTime.ofSecondOfDay(it.average().toLong())), StatIcons.SUNRISE) },
                leave.takeIf { it.isNotEmpty() }?.let { f.line("leave", f.text(R.string.lists_stats_leave), f.clock(LocalTime.ofSecondOfDay(it.average().toLong())), FolderIcons.CLOCK) },
            )
        })
    val faces = f.faceDays().mapValues { (date, day) -> RowPart.Day(f.stat.themeColor, hollow = f.worked(date) != true) }
    val workDays = if (faces.isEmpty()) f.missingRow(R.string.work_days, DayIcons.CALENDAR, f.text(R.string.lists_stats_no_days))
    else f.calendarRow(R.string.work_days, DayIcons.CALENDAR, dayWords(f.context, f.dates.count { YearMonth.from(it) == YearMonth.now() && f.worked(it) == true }), faces,
        totals = { month ->
            listOf(f.line("days", f.text(R.string.work_days), Formats.count(f.dates.count { YearMonth.from(it) == month && f.worked(it) == true }), icon))
        })
    return listOf(thisWeek, workDays)
}

internal fun workTrendRow(f: StatFigures): DataRow {
    f.firstDate ?: return f.missingRow(R.string.stat_trend, FolderIcons.PROGRESS, f.text(R.string.lists_stats_no_days))
    val values = f.dates.mapNotNull { date -> f.worked(date)?.let { date to if (it) 1f else 0f } }.toMap()
    val start = Week.start(LocalDate.now())
    val week = values.filterKeys { it >= start }.values.sum().toInt()
    return f.barsRow(R.string.stat_trend, FolderIcons.PROGRESS, f.context.resources.getQuantityString(R.plurals.work_days_count, week, week), values,
        { Formats.count(Math.round(it)) }, total = true)
}
