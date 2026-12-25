package app.olauncher.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.assistant.AssistantCards
import app.olauncher.data.MoodStore
import app.olauncher.helper.Arrangement
import app.olauncher.helper.Formats
import app.olauncher.helper.StatInfo
import app.olauncher.helper.Took
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

internal object OverviewRows {

    const val SOURCE = "overview"
    const val PICKED = "overview.picked"
    const val INSIGHTS = "overview.insights"
    const val INSIGHT = "overview.insight"

    private var facesOpen = false
    private var trend: String? = null
    private var compareX: String? = null
    private var compareY: String = MoodStore.MOOD
    private var compareLag = 0

    private val icon = StatIcons.HOME

    fun source() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.stats_home) },
        icon = { _, _ -> icon },
        parent = { f, _ -> Routes.list(f, ListPages.STATS) ?: Routes.home() },
        settings = { f, _ -> Routes.settings(f, SettingsFragment.STATS) },
        arrangeName = { Arrangement.STATS_HOME },
        headerAction = { context, _ ->
            ListAction(context.getString(R.string.lists_stats_shown)) { f -> Nav.open(f, route(PICKED, "", context.getString(R.string.lists_stats_shown))) }
        },
        searchable = { false },
        host = { _, _ -> NavRoute(R.id.statsHomeFragment) },
        load = { context, _ -> rows(context) },
    )

    fun pickedSource() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.lists_stats_shown) },
        icon = { _, _ -> icon },
        searchable = { false },
        actions = { context, _ ->
            listOf(
                ListAction(context.getString(R.string.bubble_default), FolderIcons.DAILY) { f -> pick(f) { it.stats.map { s -> s.id }.toSet() - it.defaultPicks() } },
                ListAction(context.getString(R.string.bubble_all), FolderIcons.CHART) { f -> pick(f) { emptySet() } },
                ListAction(context.getString(R.string.bubble_none), StatIcons.MOOD) { f -> pick(f) { it.stats.map { s -> s.id }.toSet() - MoodStore.MOOD } },
            )
        },
        load = { context, _ ->
            val figures = OverviewFigures(context)
            figures.stats.map { stat ->
                val on = stat.id !in figures.data.hiddenInGraph
                DataRow(stat.id, stat.name, StatIcons.forStat(stat), stat.color, context.getString(if (on) R.string.lists_stats_on else R.string.lists_stats_off),
                    dim = !on, onTap = { f -> pick(f) { if (on) it.data.hiddenInGraph + stat.id else it.data.hiddenInGraph - stat.id } })
            }
        },
    )

    fun insightsSource() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.insights) },
        icon = { _, _ -> icon },
        searchable = { false },
        empty = { R.string.lists_short_not_enough },
        load = { context, _ ->
            val figures = OverviewFigures(context)
            insights(figures).map {
                DataRow(it.group, it.text, it.icon, it.color, wrap = true, open = route(INSIGHT, it.group, context.getString(R.string.insights)))
            }
        },
    )

    fun insightSource() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.insights) },
        icon = { _, _ -> icon },
        searchable = { false },
        empty = { R.string.lists_short_not_enough },
        load = { context, group -> insight(context, group) },
    )

    private fun route(source: String, key: String, title: String) =
        NavRoute(R.id.dataListFragment, bundleOf(DataLists.SOURCE to source, DataLists.KEY to key), title)

    private fun pick(f: Fragment, hidden: (OverviewFigures) -> Set<String>) {
        val figures = OverviewFigures(f.requireContext())
        figures.hide(hidden(figures))
        (f as? DataListPageFragment)?.reload()
    }

    private fun insights(figures: OverviewFigures) =
        runCatching { figures.findInsights(figures.comparables) }.getOrDefault(emptyList())

    private fun rows(context: Context): List<DataRow> {
        val took = Took("overview read")
        val figures = took.step("figures") { OverviewFigures(context) }
        val quick = took.step("quick rows") {
            mapOf(Arrangement.DAILY to daily(context, figures), Arrangement.TRENDS to trends(context, figures),
                Arrangement.REMEMBER to remember(context, figures), Arrangement.THIS_WEEK to thisWeek(context, figures))
        }
        if (DataLists.takesEarly) DataLists.soFar(inPlace(quick) { DataRow(it, name(context, it), StatIcons.DIAMOND, null, "") })
        val rows = inPlace(quick) { key ->
            if (key == Arrangement.INSIGHTS) took.step("insights") { insightsRow(context, figures) } else took.step("compare") { compare(context, figures) }
        }
        took.log()
        AssistantCards.seen(context, Arrangement.STATS_HOME, rows.map { it.key })
        return rows
    }

    internal fun inPlace(read: Map<String, DataRow>, rest: (String) -> DataRow): List<DataRow> = Arrangement.STATS_HOME_CARDS.map { read[it] ?: rest(it) }

    private fun name(context: Context, key: String) = context.getString(StatsHomeFragment.cardName(key))

    private fun shortDate(date: LocalDate) = date.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))

    private fun longDate(date: LocalDate) = date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))

    private fun statRow(context: Context, figures: OverviewFigures, stat: StatInfo, value: String, key: String = stat.id) =
        DataRow(key, stat.name, StatIcons.forStat(stat), stat.color, value, open = StatLists.route(stat.id, stat.name))

    private fun daily(context: Context, figures: OverviewFigures): DataRow {
        val key = Arrangement.DAILY
        val mood = figures.stats.firstOrNull { it.id == MoodStore.MOOD }
        val today = LocalDate.now()
        val face = figures.data.days[today.toString()]?.face(MoodStore.MOOD)
        return DataRow(key, name(context, key), FolderIcons.DAILY, mood?.color, face?.let { f -> mood?.let { figures.faceName(it, f) } } ?: "–",
            page = RowPage(readsItself = true) { c -> dailyPage(c) })
    }

    private fun dailyPage(context: Context): RowContent {
        val figures = OverviewFigures(context)
        val mood = figures.stats.firstOrNull { it.id == MoodStore.MOOD } ?: return RowContent(listOf(RowPart.Rows(emptyList(), context.getString(R.string.lists_stats_no_days))))
        val today = LocalDate.now()
        val day = figures.data.days[today.toString()]
        val chosen = day?.face(MoodStore.MOOD)
        val note = day?.note.orEmpty()
        val open = facesOpen
        val days = figures.data.days.entries.mapNotNull { (key, d) ->
            val face = d.face(MoodStore.MOOD)?.takeIf { !mood.isBlank(it) } ?: return@mapNotNull null
            val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: return@mapNotNull null
            date to RowPart.Day(mood.faceColor(context, face), face)
        }.toMap()
        val parts = mutableListOf<RowPart>()
        parts += RowPart.Rows(listOf(DataRow("mood", mood.name, StatIcons.MOOD, mood.color, chosen?.let { figures.faceName(mood, it) } ?: "–",
            onTap = { f ->
                facesOpen = !facesOpen
                (f as? ListPageFragment)?.rebuild()
            })))
        if (open) parts += faces(figures, mood, today, chosen)
        parts += RowPart.Rows(listOf(DataRow("note", note.ifBlank { context.getString(R.string.things_note) }, StatIcons.BOOK,
            value = "–".takeIf { note.isBlank() }, wrap = true,
            onTap = { f -> f.openNote(today) }, lock = { JournalRows.route(today) },
            actions = JournalRows.noteActions(context, today, note) { f -> (f as? ListPageFragment)?.rebuild() })))
        parts += RowPart.Calendar(days, name(context, Arrangement.DAILY), FolderIcons.DAILY, dayText = { date ->
            val on = figures.data.days[date.toString()]
            figures.shown.mapNotNull { stat -> on?.face(stat.id)?.let { context.getString(R.string.stat_label, stat.name, figures.faceName(stat, it)) } }
                .takeIf { it.isNotEmpty() }?.joinToString("\n")
        })
        return RowContent(parts, listOf(open, chosen, note, days.map { it.key to it.value.face }, figures.data.hiddenInGraph))
    }

    private fun faces(figures: OverviewFigures, mood: StatInfo, date: LocalDate, chosen: Int?) = RowPart.Custom { page ->
        val context = page.requireContext()
        val levels = Faces.levels(context)
        fun close() {
            facesOpen = false
            page.rebuild()
        }
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(16.dpToPx(), 6.dpToPx(), 16.dpToPx(), 8.dpToPx())
            background = GradientDrawable().apply { setColor(ColorUtils.setAlphaComponent(context.getColorFromAttr(R.attr.primaryColor), 14)) }
            mood.faces.forEach { face ->
                addView(PixelFaceView(context).apply {
                    this.mood = face
                    color = mood.faceColor(context, face)
                    wear(levels)
                    alpha = if (chosen == null || chosen == face) 1f else 0.3f
                    contentDescription = figures.faceName(mood, face)
                    setOnClickListener {
                        MoodStore(context).setFace(date, mood.id, if (chosen == face) null else face)
                        close()
                    }
                }, LinearLayout.LayoutParams(0, (if (levels == null) 44 else 54).dpToPx(), 1f))
            }
            DayList.tapAwayCloses(this, ::close)
        }
    }

    private fun weekAverage(figures: OverviewFigures, stat: StatInfo): Float? {
        val monday = app.olauncher.helper.Week.start(LocalDate.now())
        return figures.scores[stat.id].orEmpty().filterKeys { it >= monday }.values.takeIf { it.isNotEmpty() }?.average()?.toFloat()
    }

    private fun trends(context: Context, figures: OverviewFigures): DataRow {
        val key = Arrangement.TRENDS
        val name = name(context, key)
        val main = figures.shown.sortedByDescending { it.id == MoodStore.MOOD }.firstOrNull { !figures.scores[it.id].isNullOrEmpty() }
            ?: return ListRows.missing(key, name, FolderIcons.CHART, null, context.getString(R.string.lists_stats_no_days))
        return DataRow(key, name, FolderIcons.CHART, main.color, weekAverage(figures, main)?.let { Formats.decimal(it) } ?: "–",
            page = RowPage(readsItself = true) { c -> trendsPage(c, main.id) })
    }

    private fun trendsPage(context: Context, id: String): RowContent {
        val figures = OverviewFigures(context)
        val main = figures.shown.firstOrNull { it.id == trend } ?: figures.stats.firstOrNull { it.id == id }
            ?: return RowContent(listOf(RowPart.Rows(emptyList(), context.getString(R.string.lists_stats_no_days))))
        val values = figures.scores[main.id].orEmpty().mapValues { it.value.toFloat() }
        fun averages(days: List<LocalDate>) = figures.shown.mapNotNull { stat ->
            val scores = figures.scores[stat.id].orEmpty()
            days.mapNotNull { scores[it] }.takeIf { it.isNotEmpty() }?.average()?.let { trendRow(context, stat, stat.id == main.id, Formats.decimal(it.toFloat())) }
        }
        return RowContent(listOf(RowPart.Bars(values, main.color, main.name, StatIcons.forStat(main), { Formats.decimal(it) }, top = 5f,
            dayRows = { averages(listOf(it)) }, rows = { averages(it) })), main.id to figures.shown.map { it.id to figures.scores[it.id] })
    }

    private fun trendRow(context: Context, stat: StatInfo, shown: Boolean, value: String): DataRow {
        val page = StatLists.route(stat.id, stat.name)
        return DataRow(stat.id, stat.name, StatIcons.forStat(stat), stat.color, value,
            onTap = { f ->
                trend = stat.id
                (f as? ListPageFragment)?.rebuild()
            },
            actions = listOf(DataAction(context.getString(R.string.open_app)) { f -> Nav.open(f, page); false }),
            lock = { page },
            nameColor = stat.color.takeIf { shown })
    }

    private fun remember(context: Context, figures: OverviewFigures): DataRow {
        val key = Arrangement.REMEMBER
        val (date, note) = figures.remembered(LocalDate.now())
            ?: return ListRows.missing(key, name(context, key), StatIcons.BOOK, null, context.getString(R.string.lists_after_days, OverviewFigures.REMEMBER_AFTER_DAYS.toInt()))
        return DataRow(key, name(context, key), StatIcons.BOOK, null, shortDate(date), page = RowPage { c ->
            val face = figures.data.days[date.toString()]?.face(MoodStore.MOOD)
            val mood = figures.stats.firstOrNull { it.id == MoodStore.MOOD }
            val rows = listOfNotNull(
                DataRow("note", app.olauncher.helper.JournalText.preview(note, 400), StatIcons.BOOK, wrap = true, onTap = { f -> f.openNote(date) }),
                if (face != null && mood != null) DataRow("mood", mood.name, StatIcons.MOOD, mood.faceColor(c, face), figures.faceName(mood, face)) else null,
                DataRow("day", longDate(date), FolderIcons.DAILY, onTap = { f -> Nav.open(f, R.id.dayFragment, DayFragment.args(date)) }),
            )
            RowContent(listOf(RowPart.Rows(rows)), date to note)
        })
    }

    private fun insightsRow(context: Context, figures: OverviewFigures): DataRow {
        val key = Arrangement.INSIGHTS
        val found = insights(figures).size
        if (found == 0) return ListRows.missing(key, name(context, key), StatIcons.DIAMOND, null, context.getString(R.string.lists_short_not_enough))
        return DataRow(key, name(context, key), StatIcons.DIAMOND, null, Formats.count(found), open = route(INSIGHTS, "", name(context, key)))
    }

    private fun thisWeek(context: Context, figures: OverviewFigures): DataRow {
        val key = Arrangement.THIS_WEEK
        val week = figures.thisWeek()
        if (week.isEmpty()) return ListRows.missing(key, name(context, key), FolderIcons.CHART, null, context.getString(R.string.lists_stats_no_days))
        val main = week.firstOrNull { it.stat.id == MoodStore.MOOD } ?: week.first()
        return DataRow(key, name(context, key), FolderIcons.CHART, main.stat.color, changeText(context, main), page = RowPage { c ->
            val fresh = OverviewFigures(c)
            val rows = fresh.thisWeek()
            RowContent(listOf(RowPart.Rows(rows.map {
                statRow(c, fresh, it.stat, Formats.decimal(it.now) + "  " + changeText(c, it))
            }, c.getString(R.string.lists_stats_no_days))), rows.map { Triple(it.stat.id, it.now, it.before) })
        })
    }

    private fun changeText(context: Context, row: OverviewFigures.WeekRow): String {
        val change = row.change
        return when {
            change == null -> context.getString(R.string.lists_stats_new)
            abs(change) < 0.15f -> "="
            change > 0 -> "▲ " + Formats.decimal(change)
            else -> "▼ " + Formats.decimal(-change)
        }
    }

    private fun pair(figures: OverviewFigures, all: List<OverviewFigures.Measured>): Pair<OverviewFigures.Measured, OverviewFigures.Measured>? {
        if (all.size < 2) return null
        val x = all.firstOrNull { it.key == compareX }
            ?: all.firstOrNull { it.key != compareY && it.name == figures.context.getString(R.string.work) }
            ?: all.firstOrNull { it.key == MoodStore.USAGE && it.key != compareY } ?: all.first { it.key != compareY }
        val y = all.firstOrNull { it.key == compareY } ?: all.first { it.key != x.key }
        return x to y
    }

    private fun compare(context: Context, figures: OverviewFigures): DataRow {
        val key = Arrangement.COMPARE
        val (x, _) = pair(figures, figures.comparables)
            ?: return ListRows.missing(key, name(context, key), StatIcons.DIAMOND, null, context.getString(R.string.lists_short_not_enough))
        return DataRow(key, name(context, key), StatIcons.DIAMOND, null, x.name, page = RowPage(readsItself = true) { c -> comparePage(c) })
    }

    private fun comparePage(context: Context): RowContent {
        val figures = OverviewFigures(context)
        val all = figures.comparables
        val (x, y) = pair(figures, all) ?: return RowContent(listOf(RowPart.Rows(emptyList(), context.getString(R.string.lists_short_not_enough))))
        val lag = compareLag
        fun choose(f: Fragment, pick: (String) -> Unit) {
            Sheet(f.requireContext())
                .setTitle(R.string.compare_two)
                .setItems(all.map { it.name }.toTypedArray()) { _, i ->
                    pick(all[i].key)
                    (f as? ListPageFragment)?.rebuild()
                }
                .show()
        }
        val picks = RowPart.Rows(listOf(
            DataRow("x", context.getString(R.string.lists_stats_first), x.icon, x.color, x.name, onTap = { f -> choose(f) { compareX = it } }),
            DataRow("y", context.getString(R.string.lists_stats_against), y.icon, y.color, y.name, onTap = { f -> choose(f) { compareY = it } }),
            DataRow("lag", context.getString(R.string.lists_stats_day), FolderIcons.DAILY,
                value = context.getString(if (lag == 0) R.string.compare_same_day else R.string.compare_next_day), onTap = { f ->
                    compareLag = 1 - compareLag
                    (f as? ListPageFragment)?.rebuild()
                }),
        ))
        val parts = mutableListOf<RowPart>(picks)
        parts += bars(context, figures, x, y, lag)
        return RowContent(parts, listOf(x.key, y.key, lag, x.values, y.values))
    }

    private fun bars(context: Context, figures: OverviewFigures, x: OverviewFigures.Measured, y: OverviewFigures.Measured, lag: Int): List<RowPart> {
        val groups = figures.groups(x, y, lag)
        val valid = groups.filter { it.average != null }
        if (valid.size < 2) return listOf(RowPart.Rows(emptyList(), context.getString(R.string.lists_short_not_enough)))
        val yName = if (lag == 1) context.getString(R.string.compare_next_day_of, y.name) else y.name
        val scored = figures.stats.firstOrNull { it.id == y.key }?.takeIf { y.kind == OverviewFigures.ValueKind.SCORE }
        val top = when (y.kind) {
            OverviewFigures.ValueKind.SCORE -> 5f
            OverviewFigures.ValueKind.YES_NO -> 1f
            OverviewFigures.ValueKind.AMOUNT -> null
        }
        return listOf(
            words(figures.sentence(x, y, lag, valid)),
            RowPart.Groups(groups.map { group ->
                val average = group.average
                val color = if (average == null) null else scored?.let { stat ->
                    stat.faces.minByOrNull { abs(MoodStore.score(it, stat.inverted) - average) }?.let { stat.faceColor(context, it) }
                }
                RowPart.Group(group.label, average, average?.let(y.format), color)
            }, y.color, top = top, rows = groups.mapIndexed { i, group ->
                DataRow("group$i", group.label, y.icon, y.color,
                    (group.average?.let(y.format) ?: "–") + " · " + context.resources.getQuantityString(R.plurals.day_count, group.values.size, group.values.size))
            }),
            RowPart.Rows(listOfNotNull(
                figures.stats.firstOrNull { it.id == y.key.substringBefore(':') }?.let { statRow(context, figures, it, yName) },
            )),
        )
    }

    private fun words(text: String) = RowPart.Custom { page ->
        val context = page.requireContext()
        TextView(context, null, 0, R.style.TextSmall).apply {
            this.text = text
            textSize = Style.TEXT_BODY
            setTextColor(context.getColorFromAttr(R.attr.primaryColor))
            setPadding(24.dpToPx(), 8.dpToPx(), 24.dpToPx(), 12.dpToPx())
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun insight(context: Context, group: String): List<DataRow> {
        val figures = OverviewFigures(context)
        val all = figures.comparables
        val insight = runCatching { figures.findInsights(all) }.getOrDefault(emptyList()).firstOrNull { it.group == group } ?: return emptyList()
        val parts = mutableListOf<RowPart>(words(insight.text), words(insight.detail))
        insight.compare?.let { (x, y, lag) ->
            val first = all.firstOrNull { it.key == x }
            val second = all.firstOrNull { it.key == y }
            if (first != null && second != null) parts += bars(context, figures, first, second, lag)
        }
        val id = insight.held ?: insight.stat
        val rows = mutableListOf<DataRow>()
        if (id != null && id.startsWith(OverviewFigures.SUPPLEMENT_KEY)) {
            val supplement = id.removePrefix(OverviewFigures.SUPPLEMENT_KEY).substringBefore(':')
            figures.data.supplements.firstOrNull { it.id == supplement }?.let {
                rows += DataRow("open", it.name, StatIcons.TABLET, it.color, open = route(SupplementRows.ONE, it.id, it.name))
            }
        } else figures.stats.firstOrNull { it.id == id }?.let {
            rows += DataRow("open", it.name, StatIcons.forStat(it), it.color, open = StatLists.route(it.id, it.name))
        }
        return parts.mapIndexed { i, part -> DataRow("part$i", "", part = part) } + rows
    }
}
