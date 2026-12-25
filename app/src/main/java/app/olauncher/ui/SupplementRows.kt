package app.olauncher.ui

import android.content.Context
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.assistant.AssistantCards
import app.olauncher.data.MoodStore
import app.olauncher.data.Supplement
import app.olauncher.data.Supplements
import app.olauncher.helper.Arrangement
import app.olauncher.helper.Formats
import app.olauncher.helper.StatInfo
import app.olauncher.helper.allStats
import java.time.LocalDate

private const val MIN_DAYS = 3
private const val MAX_CHANGES = 3
private const val RECENT = 14L

internal object SupplementRows {

    const val LIST = "supplements"
    const val ONE = "supplement"

    fun listSource() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.supplements) },
        icon = { _, _ -> StatIcons.TABLET },
        parent = { f, _ -> Routes.list(f, ListPages.STATS) },
        settings = { f, _ -> Routes.statSettings(f, MoodStore.SUPPLEMENTS) },
        actions = { context, _ ->
            listOf(ListAction(context.getString(R.string.supplement_add)) { page ->
                page.context?.let { SupplementDialog.show(it, MoodStore(it), null) { (page as? DataListPageFragment)?.takeIf { p -> p.view != null }?.reload() } }
            })
        },
        searchable = { false },
        host = { context, _ -> StatLists.route(MoodStore.SUPPLEMENTS, context.getString(R.string.supplements)) },
        load = { context, _ -> list(context) },
    )

    fun oneSource() = DataLists.Source(
        title = { context, id -> find(context, id)?.name.orEmpty() },
        icon = { _, _ -> StatIcons.TABLET },
        iconColor = { context, id -> find(context, id)?.color },
        parent = { f, _ -> StatLists.route(MoodStore.SUPPLEMENTS, f.getString(R.string.supplements)) },
        settings = { f, _ -> Routes.statSettings(f, MoodStore.SUPPLEMENTS) },
        arrangeName = { Arrangement.SUPPLEMENTS_PAGE },
        searchable = { false },
        gone = { context, id -> find(context, id) == null },
        load = { context, id -> one(context, id) },
    )

    private fun find(context: Context, id: String) = MoodStore(context).load().supplements.firstOrNull { it.id == id }

    private fun short(date: LocalDate) = Formats.date(date, LocalDate.now())

    private fun todayText(context: Context, s: Supplement, today: LocalDate): String {
        if (s.isStopped(today)) {
            val past = s.changes.filter { it.from <= today }
            val stopped = past.getOrNull(past.indexOfLast { !it.stopped } + 1)?.takeIf { it.stopped }?.from ?: today
            return context.getString(R.string.supplement_stopped_on, short(stopped))
        }
        s.weekOf(today)?.let { (week, of, on) ->
            if (s.fixes[today] == null) return context.getString(if (on) R.string.supplement_week_of else R.string.supplement_off_week_of, week, of)
        }
        return context.getString(if (s.isTaken(today)) R.string.supplement_on_today else R.string.supplement_off_today)
    }

    private fun list(context: Context): List<DataRow> {
        val today = LocalDate.now()
        return MoodStore(context).load().supplements.sortedBy { if (it.isStopped(today)) 1 else 0 }.map { s ->
            val id = s.id
            DataRow(id, s.name, StatIcons.TABLET, s.color, todayText(context, s, today), dim = s.isStopped(today),
                open = NavRoute(R.id.dataListFragment, androidx.core.os.bundleOf(DataLists.SOURCE to ONE, DataLists.KEY to id), s.name),
                actions = listOf(
                    DataAction(context.getString(R.string.edit)) { page -> edit(page, id); false },
                    DataAction(context.getString(R.string.action_delete)) { page -> delete(page, id); false },
                ))
        }
    }

    private fun edit(page: Fragment, id: String) {
        val context = page.context ?: return
        val supplement = find(context, id) ?: return
        SupplementDialog.show(context, MoodStore(context), supplement) { (page as? DataListPageFragment)?.takeIf { it.view != null }?.reload() }
    }

    private fun delete(page: Fragment, id: String) {
        val context = page.context ?: return
        val supplement = find(context, id) ?: return
        Sheet.confirmDelete(context, context.getString(R.string.delete_what, supplement.name), context.getString(R.string.supplement_delete_detail)) {
            MoodStore(context).deleteSupplement(id)
            (page as? DataListPageFragment)?.takeIf { it.view != null }?.reload()
        }
    }

    private fun one(context: Context, id: String): List<DataRow> {
        val store = MoodStore(context)
        val data = store.load()
        val s = data.supplements.firstOrNull { it.id == id } ?: return emptyList()
        val today = LocalDate.now()
        val stats = context.allStats(data).filter { !it.medicine }.sortedBy { if (it.id == MoodStore.MOOD) 0 else 1 }
        fun score(stat: StatInfo, date: LocalDate) = data.days[date.toString()]?.face(stat.id)?.let { MoodStore.score(it, stat.inverted).toFloat() }

        fun compare(now: List<LocalDate>, was: List<LocalDate>): List<DataRow> = stats.mapNotNull { stat ->
            val a = now.mapNotNull { score(stat, it) }
            val b = was.mapNotNull { score(stat, it) }
            if (a.size < MIN_DAYS || b.size < MIN_DAYS) null else {
                val value = context.getString(R.string.lists_versus, Formats.decimal(a.average().toFloat()), Formats.decimal(b.average().toFloat()))
                DataRow(stat.id, stat.name, StatIcons.forStat(stat), stat.color, value, open = StatLists.route(stat.id, stat.name))
            }
        }

        fun row(title: Int, icon: String, value: String, same: Any?, parts: () -> List<RowPart>): DataRow {
            val name = context.getString(title)
            return DataRow(name, name, icon, s.color, value, page = RowPage { RowContent(parts(), same) })
        }
        fun missing(title: Int, icon: String, what: String = context.getString(R.string.lists_short_not_enough)): DataRow {
            val name = context.getString(title)
            return ListRows.missing(name, name, icon, s.color, what)
        }

        val start = s.firstStart
        val calendarDays = if (start == null) emptyMap() else generateSequence(start) { it.plusDays(1) }.takeWhile { it <= today }
            .filter { s.isTaken(it) || s.isMissed(it) }.associateWith { RowPart.Day(s.color, hollow = !s.isTaken(it)) }
        fun dayWords(date: LocalDate) = context.getString(when {
            s.isMissed(date) -> R.string.supplement_missed
            s.isTaken(date) -> R.string.supplement_taken
            else -> R.string.supplement_off
        })
        val daysName = context.getString(R.string.supplement_days)
        val days = DataRow(daysName, daysName, DayIcons.CALENDAR, s.color, todayText(context, s, today), page = RowPage {
            val recent = (0 until RECENT).map { today.minusDays(it) }.filter { start != null && it >= start && s.isActive(it) }
            val flips = recent.map { date ->
                DataRow("day$date", short(date), StatIcons.TABLET, s.color, dayWords(date), onTap = { page ->
                    page.context?.let { MoodStore(it).editSupplement(s.id) { found -> Supplements.flip(found, date) } }
                    (page as? ListPageFragment)?.rebuild()
                })
            }
            RowContent(listOf(RowPart.Calendar(calendarDays, s.name, StatIcons.TABLET, ::dayWords), RowPart.Rows(flips)), calendarDays.map { it.key to it.value.hollow } to flips.map { it.value })
        })

        val changeRows = s.changes.indices.reversed().mapNotNull { i ->
            val change = s.changes[i]
            val before = s.changes.getOrNull(i - 1)
            if (change.stopped && before?.stopped == true) return@mapNotNull null
            val amount = SupplementDialog.amountText(s, change.amount)
            val schedule = SupplementDialog.scheduleText(context, change.schedule)
            val words = when {
                change.stopped -> context.getString(R.string.supplement_stopped)
                before == null -> context.getString(R.string.supplement_started, amount, schedule)
                before.stopped -> context.getString(R.string.supplement_started_again, amount, schedule)
                else -> listOfNotNull(
                    if (before.amount != change.amount) context.getString(R.string.supplement_was, amount, SupplementDialog.amountText(s, before.amount)) else null,
                    if (before.schedule != change.schedule) context.getString(R.string.supplement_was, schedule, SupplementDialog.scheduleText(context, before.schedule)) else null,
                ).joinToString(" · ").ifEmpty { context.getString(R.string.supplement_line, amount, schedule) }
            }
            DataRow("change$i", words, StatIcons.TABLET, s.color, short(change.from), wrap = true)
        }
        val changes = if (changeRows.isEmpty()) missing(R.string.supplement_changes, StatIcons.LOOP)
        else row(R.string.supplement_changes, StatIcons.LOOP, changeRows.first().value.orEmpty(), changeRows.map { it.name }) { listOf(RowPart.Rows(changeRows)) }

        val (taken, not) = Supplements.takenAndNot(s, today)
        val against = compare(taken, not)
        val versus = if (against.isEmpty()) missing(R.string.supplement_taken_vs_not, FolderIcons.CHART)
        else row(R.string.supplement_taken_vs_not, FolderIcons.CHART, against.first().value.orEmpty(), against.map { it.value }) { listOf(RowPart.Rows(against)) }

        val points = s.changes.filter { !it.stopped && it.from <= today }.takeLast(MAX_CHANGES).reversed()
        val sinceRows = points.flatMapIndexed { index, change ->
            val (before, since) = Supplements.beforeAndSince(s, change, today)
            compare(since, before).map { found ->
                DataRow("$index/${found.key}", found.name + " · " + short(change.from), found.icon, found.color, found.value, open = found.open, wrap = true,
                    thing = RowLooks.thing(context, found.open)?.inside(found.name))
            }
        }
        val beforeSince = if (sinceRows.isEmpty()) missing(R.string.supplement_before_since, FolderIcons.PROGRESS)
        else row(R.string.supplement_before_since, FolderIcons.PROGRESS, sinceRows.first().value.orEmpty(), sinceRows.map { it.name to it.value }) { listOf(RowPart.Rows(sinceRows)) }

        val byAmount = taken.groupBy { s.amountOn(it)!! }
        val amounts = if (byAmount.size < 2) null else {
            val groups = byAmount.keys.sorted().map { SupplementDialog.amountText(s, it) to byAmount.getValue(it) } + (context.getString(R.string.supplement_none) to not)
            val tables = stats.map { stat -> stat to groups.map { (_, dates) -> dates.mapNotNull { score(stat, it) }.takeIf { it.isNotEmpty() }?.average()?.toFloat() } }
                .filter { (_, averages) -> averages.count { it != null } >= 2 }
            if (tables.isEmpty()) missing(R.string.supplement_by_amount, FolderIcons.SLIDERS)
            else row(R.string.supplement_by_amount, FolderIcons.SLIDERS, tables.first().first.name, tables.map { it.second }) {
                tables.map { (stat, averages) ->
                    RowPart.Groups(groups.mapIndexed { i, (label, _) -> RowPart.Group(label, averages[i], averages[i]?.let { Formats.decimal(it) }, s.color) },
                        s.color, top = 5f, rows = listOf(DataRow(stat.id, stat.name, StatIcons.forStat(stat), stat.color, open = StatLists.route(stat.id, stat.name))))
                }
            }
        }

        val rows = listOfNotNull(days, changes, versus, beforeSince, amounts)
        AssistantCards.seen(context, Arrangement.SUPPLEMENTS_PAGE, rows.map { it.key })
        return rows
    }
}
