package app.olauncher.ui

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.assistant.AssistantCards
import app.olauncher.helper.Arrangement
import app.olauncher.helper.Formats
import app.olauncher.helper.Lists
import app.olauncher.helper.Steps
import app.olauncher.helper.Tracking
import app.olauncher.helper.StatInfo
import app.olauncher.helper.StatKind
import app.olauncher.helper.Week
import app.olauncher.helper.allStats
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

internal object StatLists {

    const val SOURCE = "stat"

    private val PAGES: Map<StatKind, (StatFigures) -> List<DataRow>> = mapOf(
        StatKind.EXERCISE to ::exercise,
        StatKind.PLAIN to ::plain,
        StatKind.MOOD to ::plain,
        StatKind.MEDICINE to ::medicineRows,
        StatKind.MEDITATION to ::meditationRows,
        StatKind.COFFEE to ::coffeeRows,
        StatKind.LIBIDO to ::libidoRows,
        StatKind.SLEEP to ::sleepRows,
        StatKind.WEATHER to ::weatherRows,
        StatKind.PEOPLE to ::peopleRows,
        StatKind.WORK to ::workRows,
        StatKind.MUSIC to ::musicRows,
        StatKind.VIBECODING to ::vibeRows,
        StatKind.SOCIAL to ::socialRows,
        StatKind.LOCKDOWN to ::lockdownRows,
        StatKind.MONEY to ::moneyRows,
        StatKind.SCREEN to ::screenRows,
    )

    fun converted(kind: StatKind): Boolean = kind in PAGES

    fun has(context: Context, id: String): Boolean = stat(context, id)?.let { converted(it.kind) } == true

    fun page(context: Context, id: String): Fragment? {
        if (!Lists.pages(context)) return null
        val kind = stat(context, id)?.kind ?: return null
        return if (converted(kind)) DataListPageFragment.of(SOURCE, id) else null
    }

    private fun stat(context: Context, id: String): StatInfo? = context.allStats(app.olauncher.data.MoodStore(context).load()).firstOrNull { it.id == id }

    fun route(id: String, name: String = "") = NavRoute(R.id.statFragment, bundleOf(StatFragment.STAT_ID to id), name)

    fun source() = DataLists.Source(
        title = { context, id -> stat(context, id)?.name.orEmpty() },
        icon = { context, id -> stat(context, id)?.let { StatIcons.forStat(it) } ?: StatIcons.DIAMOND },
        iconColor = { context, id -> stat(context, id)?.themeColor },
        parent = { f, _ -> Routes.list(f, ListPages.STATS) },
        settings = { f, id -> Routes.statSettings(f, id) },
        arrangeName = { id -> kinds[id]?.let { Arrangement.statPage(it.name) } },
        actions = { context, id ->
            if (stat(context, id)?.kind != StatKind.MONEY) emptyList()
            else listOf(ListAction(context.getString(R.string.money_add)) { f -> f.addEntrySheet { redrawn(f) } })
        },
        searchable = { false },
        host = { _, id -> route(id) },
        gone = { context, id -> stat(context, id) == null },
        load = { context, id -> load(context, id) },
    )

    private val kinds = java.util.concurrent.ConcurrentHashMap<String, StatKind>()

    private fun load(context: Context, id: String): List<DataRow> {
        val figures = StatFigures.of(context, id) ?: return emptyList()
        kinds[id] = figures.stat.kind
        val rows = PAGES[figures.stat.kind]?.let { it(figures) + shared(figures) }.orEmpty()
        AssistantCards.seen(context, Arrangement.statPage(figures.stat.kind.name), rows.filter { !it.pinned }.map { it.key })
        return tracking(context, figures.stat.kind) + rows
    }

    private fun tracking(context: Context, kind: StatKind): List<DataRow> = Tracking.problemsFor(context, kind).map { problem ->
        DataRow(ListRows.STATUS + "/" + problem.key, problem.title, StatIcons.WARNING, Style.WARNING, context.getString(if (problem.fix != null) R.string.tracking_fix else R.string.tracking_paused),
            onTap = problem.fix?.let { fix -> { f: Fragment -> f.context?.let(fix) } }, status = true)
    }

    private fun exercise(f: StatFigures): List<DataRow> = listOfNotNull(workouts(f), steps(f), stepsUsual(f))

    private fun plain(f: StatFigures): List<DataRow> = listOf(f.dailyRow())

    private fun shared(f: StatFigures): List<DataRow> {
        val stat = f.stat
        val counted = stat.kind == StatKind.MONEY || stat.kind == StatKind.MUSIC || stat.kind == StatKind.WORK || f.unit != null
        return listOfNotNull(
            if (stat.kind == StatKind.WORK) workTrendRow(f) else trend(f) ?: f.missingRow(R.string.stat_trend, FolderIcons.PROGRESS, f.text(R.string.lists_stats_no_days)),
            overTime(f) ?: f.missingRow(R.string.stat_over_time, DayIcons.CALENDAR, f.text(R.string.lists_stats_no_days)),
            if (counted) null else if (stat.medicine) dose(f) else howOften(f),
            if (!stat.medicine || f.unit != null || stat.kind == StatKind.EXERCISE) weekdays(f) else null,
            if (stat.isMedicine || !stat.medicine) takenVsNot(f) else null,
        )
    }

    private fun workouts(f: StatFigures): DataRow {
        val context = f.context
        val name = context.getString(R.string.workouts)
        fun done(date: LocalDate) = f.dayOf(date)?.face(f.stat.id)?.let { !f.isRest(it) } == true
        val days = f.dates.mapNotNull { date ->
            val face = f.dayOf(date)?.face(f.stat.id) ?: return@mapNotNull null
            date to RowPart.Day(f.stat.faceColor(context, face), hollow = f.isRest(face))
        }.toMap()
        val today = f.dayText(f.stat, LocalDate.now())
        return DataRow(name, name, StatIcons.DUMBBELL, f.stat.themeColor, today ?: "–", page = RowPage {
            RowContent(listOf(RowPart.Calendar(days, name, StatIcons.DUMBBELL, dayText = { f.dayText(f.stat, it) }, totals = { month ->
                val count = days.keys.count { YearMonth.from(it) == month && done(it) }
                listOf(DataRow("total", context.getString(R.string.lists_workouts_total), StatIcons.DUMBBELL, f.stat.themeColor, Formats.count(count)))
            })), same = days.map { (date, day) -> Triple(date, day.color, day.hollow) })
        })
    }

    private fun steps(f: StatFigures): DataRow? {
        val context = f.context
        val name = context.getString(R.string.steps_title)
        if (!Steps.hasPermission(context)) return ListRows.missing(name, name, StatIcons.STEPS, f.stat.themeColor, context.getString(R.string.lists_needs_access)) { page ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) (page as? DataListPageFragment)?.ask(Manifest.permission.ACTIVITY_RECOGNITION) { app -> Steps.refresh(app) }
        }
        val figures = f.steps()
        if (figures.days.isEmpty()) return null
        return DataRow(name, name, StatIcons.STEPS, f.stat.themeColor, Formats.count(figures.today), page = RowPage {
            RowContent(listOf(RowPart.Bars(
                values = figures.days.mapValues { it.value.toFloat() },
                color = f.stat.themeColor,
                name = name,
                icon = StatIcons.STEPS,
                text = { Formats.count(Math.round(it)) },
                goal = figures.goal.toFloat(),
                rows = { days -> stepRows(context, figures, days) },
            )), same = figures.days to figures.goal)
        })
    }

    private fun stepRows(context: Context, figures: StatFigures.StepFigures, days: List<LocalDate>): List<DataRow> {
        val counted = days.mapNotNull { date -> figures.days[date]?.let { date to it } }
        val finished = counted.filter { it.first < LocalDate.now() }.ifEmpty { counted }
        if (counted.isEmpty()) return emptyList()
        val best = counted.maxBy { it.second }
        fun row(key: String, name: Int, icon: String, value: String, open: NavRoute? = null) = DataRow(key, context.getString(name), icon, value = value, open = open)
        return listOf(
            row("average", R.string.lists_average, FolderIcons.CHART, Formats.count(Math.round(finished.map { it.second }.average()).toInt())),
            row("best", R.string.lists_best, StatIcons.SUNRISE, best.first.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())) + " · " + Formats.count(best.second),
                NavRoute(R.id.dayFragment, DayFragment.args(best.first))),
            row("goal", R.string.lists_goal_days, StatIcons.CHECK, Formats.count(counted.count { it.second >= figures.goal })),
        )
    }

    private fun stepsUsual(f: StatFigures): DataRow? {
        val context = f.context
        if (!Steps.hasPermission(context)) return null
        val figures = f.steps()
        if (figures.past.size < 2) return null
        val name = context.getString(R.string.steps_usual_heading)
        return DataRow(name, name, FolderIcons.CHART, f.stat.themeColor, Formats.count(figures.usual ?: 0), page = RowPage {
            val rows = listOf(
                DataRow("average", context.getString(R.string.lists_average), FolderIcons.CHART, value = Formats.count(figures.usual ?: 0)),
                DataRow("best", context.getString(R.string.lists_best), StatIcons.SUNRISE, value = Formats.count(figures.best ?: 0)),
                DataRow("goalDays", context.getString(R.string.lists_goal_days), StatIcons.CHECK, value = Formats.count(figures.reached)),
                DataRow("goal", context.getString(R.string.lists_goal), StatIcons.STEPS, value = Formats.count(figures.goal)),
            )
            RowContent(listOf(RowPart.Rows(rows)), same = rows.map { it.value })
        })
    }

    private fun trend(f: StatFigures): DataRow? {
        f.firstDate ?: return null
        val name = f.context.getString(R.string.stat_trend)
        val icon = StatIcons.forStat(f.stat)
        val recent = f.recentDays().mapNotNull { f.values[it] }
        return DataRow(name, name, FolderIcons.PROGRESS, f.stat.themeColor, if (recent.isEmpty()) "–" else f.averageText(f.stat, recent.average().toFloat()), page = RowPage {
            RowContent(listOf(RowPart.Bars(
                values = f.values,
                color = f.stat.themeColor,
                name = f.stat.name,
                icon = icon,
                text = { f.valueText(it) },
                total = f.stat.kind == StatKind.MONEY && f.unit != null,
                top = 5f.takeIf { f.unit == null },
                barColor = { f.colorFor(f.stat, it) },
                rows = { days ->
                    val shown = days.mapNotNull { f.values[it] }
                    if (shown.isEmpty()) emptyList()
                    else listOf(DataRow("average", f.context.getString(R.string.lists_average), FolderIcons.CHART, value = f.averageText(f.stat, shown.average().toFloat())))
                },
            )), same = f.values)
        })
    }

    private fun overTime(f: StatFigures): DataRow? {
        val dates = f.dates.filter { f.scoreOf(f.stat, it) != null }
        if (dates.isEmpty()) return null
        val context = f.context
        val name = context.getString(R.string.stat_over_time)
        val faces = f.stat.labels.isEmpty() && !f.stat.medicine
        val days = dates.associateWith { date ->
            val score = f.scoreOf(f.stat, date)!!
            val color = f.colorFor(f.stat, score, faces = true)
            RowPart.Day(color ?: Style.Palette.GREY, face = f.dayOf(date)?.face(f.stat.id).takeIf { faces }, hollow = color == null)
        }
        return DataRow(name, name, DayIcons.CALENDAR, f.stat.themeColor, context.getString(R.string.lists_days_short, dates.size), page = RowPage {
            RowContent(listOf(RowPart.Calendar(days, f.stat.name, StatIcons.forStat(f.stat), dayText = { f.dayText(f.stat, it) }, totals = { month ->
                f.stat.faces.mapNotNull { face ->
                    val count = dates.count { YearMonth.from(it) == month && f.dayOf(it)?.face(f.stat.id) == face }
                    if (count == 0) null else DataRow("face$face", f.faceName(f.stat, face), if (faces) DayIcons.face(face) else StatIcons.forStat(f.stat), f.stat.faceColor(context, face),
                        context.resources.getQuantityString(R.plurals.lists_n_days, count, count))
                }
            })), same = days.map { (date, day) -> Triple(date, day.color, day.face) })
        })
    }

    private fun howOften(f: StatFigures) = counts(f, R.string.stat_how_often)

    private fun dose(f: StatFigures) = counts(f, R.string.stat_dose)

    private fun counts(f: StatFigures, title: Int): DataRow {
        val context = f.context
        val name = context.getString(title)
        val counts = f.recentCounts()
        val most = counts.maxByOrNull { it.third }?.takeIf { it.third > 0 }
        val rows = ListRows.ranked(counts.map { (face, label, count) ->
            DataRow("face$face", label, StatIcons.forStat(f.stat), f.stat.faceColor(context, face), Formats.count(count))
        }, counts.map { it.third.toFloat() })
        return DataRow(name, name, StatIcons.LOOP, f.stat.themeColor, most?.second ?: "–", page = RowPage {
            RowContent(listOf(RowPart.Rows(rows)), same = counts)
        })
    }

    private fun weekdays(f: StatFigures): DataRow {
        val context = f.context
        val name = context.getString(R.string.stat_by_weekday)
        val averages = f.weekdayAverages()
            ?: return ListRows.missing(name, name, FolderIcons.WEEKLY, f.stat.themeColor, context.getString(R.string.lists_after_days, StatPageFragment.MIN_WEEKDAY_DAYS))
        val days = (0 until 7).map { Week.first.plus(it.toLong()) }
        val best = averages.indices.filter { averages[it] != null }.maxByOrNull { averages[it]!! }
        return DataRow(name, name, FolderIcons.WEEKLY, f.stat.themeColor, best?.let { days[it].getDisplayName(TextStyle.FULL, Locale.getDefault()) } ?: "–", page = RowPage {
            val color = { value: Float -> (if (f.unit != null) f.stat.themeColor else f.colorFor(f.stat, value)) ?: f.stat.themeColor }
            RowContent(listOf(RowPart.Groups(
                averages.mapIndexed { i, v -> RowPart.Group(days[i].getDisplayName(TextStyle.NARROW, Locale.getDefault()), v, v?.let(f::weekdayText), v?.let(color)) },
                f.stat.themeColor, top = 5f.takeIf { f.unit == null },
                rows = averages.mapIndexedNotNull { i, v -> v?.let { DataRow("day$i", days[i].getDisplayName(TextStyle.FULL, Locale.getDefault()), StatIcons.forStat(f.stat), color(it), f.weekdayText(it)) } },
            )), same = averages)
        })
    }

    private fun takenVsNot(f: StatFigures): DataRow? {
        val compared = f.takenVsNot() ?: return null
        val context = f.context
        val name = context.getString(R.string.stat_taken_vs_not)
        if (compared.isEmpty()) return ListRows.missing(name, name, StatIcons.CAPSULE, f.stat.themeColor, context.getString(R.string.needs_more_days))
        fun text(value: Float) = if (f.stat.isMedicine) Formats.decimal(value) else f.averageText(f.stat, value)
        return DataRow(name, name, StatIcons.CAPSULE, f.stat.themeColor, compared.first().name, page = RowPage {
            val rows = compared.map { DataRow(it.id, it.name, StatIcons.CAPSULE, it.color, context.getString(R.string.lists_versus, text(it.taken), text(it.notTaken)), open = route(it.id, it.name)) }
            RowContent(listOf(RowPart.Rows(rows)), same = rows.map { it.name to it.value })
        })
    }
}
