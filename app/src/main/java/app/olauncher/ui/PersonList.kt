package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.assistant.AssistantCards
import app.olauncher.data.MoodStore
import app.olauncher.helper.Formats
import app.olauncher.helper.PeopleList
import app.olauncher.helper.Week
import java.time.LocalDate

internal object PersonList {

    const val SOURCE = "person"
    private const val ARRANGE = "page.person"

    private fun name(context: Context, key: String) = PeopleList.names(ListSources.peopleDays(context))[key] ?: key

    fun source() = DataLists.Source(
        title = { context, key -> name(context, key) },
        icon = { _, _ -> ListIcons.PERSON },
        iconColor = { _, key -> ListSources.personColor(key) },
        parent = { f, _ -> Routes.list(f, ListPages.PEOPLE) },
        settings = { f, key -> Routes.itemSettings(f, Routes.SETTINGS_PEOPLE, key) },
        arrangeName = { ARRANGE },
        searchable = { false },
        empty = { R.string.person_none },
        host = { context, key -> NavRoute(R.id.personPageFragment, PersonPageFragment.args(key), name(context, key)) },
        load = { context, key -> rows(context, key) },
    )

    private fun rows(context: Context, key: String): List<DataRow> {
        val days = ListSources.peopleDays(context)
        val byDay = PeopleList.byPerson(days)[key].orEmpty().filterValues { it.total > 0 }
        if (byDay.isEmpty()) return emptyList()
        val first = days.keys.minOrNull() ?: byDay.keys.min()
        val color = ListSources.personColor(key)
        val rows = mutableListOf<DataRow>()
        val last = byDay.keys.max()
        val lastName = context.getString(R.string.person_last)
        rows += DataRow(lastName, lastName, DayIcons.CALENDAR, color, ListSources.agoText(context, last), open = NavRoute(R.id.dayFragment, DayFragment.args(last)))
        val week = Week.start(LocalDate.now())
        val recent = byDay.filterKeys { it >= week }.values.fold(PeopleList.Contact(0, 0, 0L)) { a, b -> a + b }
        val contact = context.getString(R.string.person_contact)
        fun contactRow(row: String, label: Int, icon: String, value: String, of: (PeopleList.Contact) -> Float, text: (Float) -> String) =
            DataRow(row, context.getString(label), icon, color, value, page = RowPage {
                RowContent(RowPart.Bars(values = byDay.mapValues { of(it.value) }, color = color, name = context.getString(label), icon = icon,
                    text = text, total = true))
            })
        fun count(value: Float) = Formats.count(Math.round(value))
        rows += contactRow(contact, R.string.things_messages, StatIcons.CHAT, Formats.count(recent.messages), { it.messages.toFloat() }, ::count)
        if (byDay.values.any { it.calls > 0 }) {
            rows += contactRow("$contact#2", R.string.things_calls, StatIcons.PHONE,
                listOfNotNull(Formats.count(recent.calls), Formats.duration(recent.talkMs).takeIf { recent.talkMs > 0 }).joinToString(", "),
                { it.calls.toFloat() }, ::count)
        }
        rows += seriesRows(context, DailySeries(byDay.mapValues { it.value.total.toFloat() }, first, DailyUnit.COUNT, color))
        val (with, without) = days.keys.partition { it in byDay.keys }
        moodRow(context, with, without)?.let { rows += it }
        AssistantCards.seen(context, ARRANGE, rows.map { it.key })
        return rows
    }

    private fun moodRow(context: Context, with: List<LocalDate>, without: List<LocalDate>): DataRow? {
        val data = MoodStore(context).load()
        fun mood(date: LocalDate) = data.days[date.toString()]?.face(MoodStore.MOOD)?.let { MoodStore.score(it).toFloat() }
        val a = with.mapNotNull { mood(it) }
        val b = without.mapNotNull { mood(it) }
        if (a.size < 2 || b.size < 2) return null
        val key = context.getString(R.string.person_mood)
        val value = Formats.decimal(a.average().toFloat())
        return DataRow(key, key, StatIcons.MOOD, color = null, value = value, page = RowPage {
            RowContent(RowPart.Rows(listOf(
                DataRow("with", context.getString(R.string.things_days_in_touch), StatIcons.MOOD, null, value),
                DataRow("without", context.getString(R.string.things_other_days), StatIcons.MOOD, null, Formats.decimal(b.average().toFloat())),
            )))
        })
    }
}
