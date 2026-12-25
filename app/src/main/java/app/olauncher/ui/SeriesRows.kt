package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.helper.DetailMath
import app.olauncher.helper.Week
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private const val RECENT = 30L
private const val MONTHS = 24L
private const val WEEKDAY_DAYS = 7L

internal fun seriesRows(context: Context, series: DailySeries, usualDays: String? = null): List<DataRow> {
    val today = LocalDate.now()
    if (series.first > today) return emptyList()
    return listOf(trendRow(context, series, today), overTimeRow(context, series, today), howOftenRow(context, series, today), weekdayRow(context, series, today, usualDays))
}

private fun day(date: LocalDate) = date.format(DateTimeFormatter.ofPattern(if (date.year == LocalDate.now().year) "d MMM" else "d MMM yy", Locale.getDefault()))

private fun fact(key: String, name: String, value: String, icon: String = FolderIcons.CHART, color: Int? = null, open: NavRoute? = null) =
    DataRow(key, name, icon, color, value, open = open)

private fun trendRow(context: Context, series: DailySeries, today: LocalDate): DataRow {
    val name = context.getString(R.string.stat_trend)
    val from = maxOf(series.first, today.minusDays(RECENT - 1))
    val days = java.time.temporal.ChronoUnit.DAYS.between(from, today) + 1
    val average = DetailMath.total(series.values, from, today.plusDays(1)) / days
    return DataRow(name, name, FolderIcons.PROGRESS, series.color, series.full(average), page = RowPage {
        RowContent(RowPart.Bars(
            values = series.values,
            color = series.color,
            name = name,
            icon = FolderIcons.PROGRESS,
            text = { series.full(it) },
            axis = { series.short(it) },
            total = true,
            rows = { shown ->
                val counted = shown.filter { it >= series.first && it <= today }
                if (counted.isEmpty()) emptyList()
                else listOf(fact("average", context.getString(R.string.detail_a_day), series.full(counted.sumOf { (series.values[it] ?: 0f).toDouble() }.toFloat() / counted.size), color = series.color))
            },
        ))
    })
}

private fun overTimeRow(context: Context, series: DailySeries, today: LocalDate): DataRow {
    val name = context.getString(R.string.stat_over_time)
    val all = DetailMath.allTime(series.values, series.first, today)
    if (all.activeDays == 0) return ListRows.missing(name, name, DayIcons.CALENDAR, series.color, context.getString(R.string.lists_stats_no_days))
    return DataRow(name, name, DayIcons.CALENDAR, series.color, series.full(all.total), page = RowPage {
        val active = series.values.filter { it.value > 0f && it.key >= series.first && it.key <= today }
        fun opens(date: LocalDate?) = date?.let { NavRoute(R.id.dayFragment, DayFragment.args(it)) }
        RowContent(
            RowPart.Calendar(active.mapValues { RowPart.Day(series.color) }, name, DayIcons.CALENDAR, dayText = { date -> series.values[date]?.let { series.full(it) } }, totals = { month ->
                val inMonth = active.filterKeys { YearMonth.from(it) == month }
                listOf(fact("month", context.getString(R.string.total), series.full(inMonth.values.sumOf { it.toDouble() }.toFloat()), color = series.color))
            }),
            RowPart.Rows(listOfNotNull(
                fact("total", context.getString(R.string.total), series.full(all.total), color = series.color),
                fact("aDay", context.getString(R.string.detail_a_day), series.full(all.perDay), color = series.color),
                all.bestDay?.let { fact("best", context.getString(R.string.lists_best), day(it) + " · " + series.full(all.best), StatIcons.SUNRISE, series.color, opens(it)) },
                all.firstActive?.let { fact("first", context.getString(R.string.things_first_day), day(it), DayIcons.CALENDAR, series.color, opens(it)) },
                all.lastActive?.let { fact("last", context.getString(R.string.things_last_day), day(it), DayIcons.CALENDAR, series.color, opens(it)) },
            )),
        )
    })
}

private fun howOftenRow(context: Context, series: DailySeries, today: LocalDate): DataRow {
    val name = context.getString(R.string.stat_how_often)
    val active = DetailMath.activeDays(series.values, series.first, today.plusDays(1))
    fun count(month: YearMonth): Pair<Int, Int> {
        val from = maxOf(series.first, month.atDay(1))
        val to = minOf(today, month.atEndOfMonth())
        val days = java.time.temporal.ChronoUnit.DAYS.between(from, to).toInt() + 1
        return active.count { YearMonth.from(it) == month && it >= series.first } to days.coerceAtLeast(0)
    }
    val (now, of) = count(YearMonth.from(today))
    return DataRow(name, name, StatIcons.LOOP, series.color, context.resources.getQuantityString(R.plurals.lists_n_of_days, of, now, of), page = RowPage {
        val months = generateSequence(YearMonth.from(today)) { it.minusMonths(1) }.takeWhile { it >= YearMonth.from(series.first) }.take(MONTHS.toInt()).toList()
        val rows = months.map { month ->
            val (n, days) = count(month)
            val label = month.format(DateTimeFormatter.ofPattern(if (month.year == today.year) "MMMM" else "MMMM yyyy", Locale.getDefault()))
            DataRow(month.toString(), label, DayIcons.CALENDAR, series.color, context.resources.getQuantityString(R.plurals.lists_n_of_days, days, n, days),
                bar = if (days > 0) n.toFloat() / days else 0f)
        }
        RowContent(RowPart.Rows(rows))
    })
}

private fun weekdayRow(context: Context, series: DailySeries, today: LocalDate, usualDays: String?): DataRow {
    val name = context.getString(R.string.stat_by_weekday)
    if (java.time.temporal.ChronoUnit.DAYS.between(series.first, today) < WEEKDAY_DAYS - 1)
        return ListRows.missing(name, name, FolderIcons.WEEKLY, series.color, context.getString(R.string.lists_short_not_enough))
    val averages = DetailMath.weekdayAverages(series.values, series.first, today, Week.first)
    val order = (0 until 7).map { Week.first.plus(it.toLong()) }
    val full = order.map { it.getDisplayName(TextStyle.FULL, Locale.getDefault()) }
    val best = averages.indices.filter { (averages[it] ?: 0f) > 0f }.maxByOrNull { averages[it]!! }
    return DataRow(name, name, FolderIcons.WEEKLY, series.color, best?.let { full[it] } ?: "–", page = RowPage {
        RowContent(RowPart.Groups(
            averages.mapIndexed { i, v -> RowPart.Group(order[i].getDisplayName(TextStyle.NARROW, Locale.getDefault()), v, v?.let { series.short(it) }) },
            series.color,
            rows = averages.mapIndexedNotNull { i, v -> v?.let { fact("day$i", full[i], series.full(it), DayIcons.CALENDAR, series.color) } } +
                listOfNotNull(usualDays?.takeIf { it.isNotEmpty() }?.let { fact("usual", context.getString(R.string.things_usual_days), it, DayIcons.CALENDAR, series.color) }),
        ))
    })
}
