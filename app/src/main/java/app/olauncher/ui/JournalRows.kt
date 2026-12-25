package app.olauncher.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.JournalSummaries
import app.olauncher.helper.JournalText
import app.olauncher.helper.VoiceNotes
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.ui.t3ui.MarkdownView
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object JournalRows {

    const val SOURCE = "journal"
    private const val PENDING = "pending"
    private const val GIST = 20
    private const val SNIPPET = 60

    fun source() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.journal) },
        icon = { _, _ -> StatIcons.BOOK },
        parent = { f, _ -> Routes.list(f, ListPages.STATS) },
        settings = { f, _ -> Routes.settings(f, SettingsFragment.NOTES) },
        host = { _, _ -> NavRoute(R.id.journalFragment) },
        actions = { context, _ -> listOf(ListAction(context.getString(R.string.voice_note_button), StatIcons.MIC) { f -> f.recordVoiceNote(LocalDate.now()) }) },
        searchAlways = { true },
        searchable = { false },
        searchRows = { context, _, query -> found(context, query) },
        deletes = { f, keys -> f.deleteNotes(keys.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }) },
        load = { context, _ -> rows(context) },
    )

    private fun written(context: Context): List<Pair<LocalDate, MoodStore.Day>> = MoodStore(context).load().days.mapNotNull { (key, day) ->
        if (day.note.isNullOrBlank()) null else runCatching { LocalDate.parse(key) }.getOrNull()?.let { it to day }
    }.sortedByDescending { it.first }

    private fun row(context: Context, date: LocalDate, day: MoodStore.Day?, name: String, value: String?, wrap: Boolean = false, query: String = ""): DataRow {
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val mood = day?.mood
        return DataRow(date.toString(), name, DayIcons.face(mood),
            if (mood != null) PixelFaceView.moodColor(context, mood) else androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 120), value,
            open = route(date, query), wrap = wrap, actions = actions(context, date, day?.note.orEmpty()))
    }

    private fun rows(context: Context): List<DataRow> {
        val today = LocalDate.now()
        val notes = written(context)
        val pending = if (VoiceNotes.pending(context).isEmpty() && VoiceNotes.writing == 0) emptyList()
            else listOf(DataRow(PENDING, "", part = RowPart.Custom { page -> pendingView(page) }))
        val all = if (notes.any { it.first == today }) notes else listOf<Pair<LocalDate, MoodStore.Day?>>(today to MoodStore(context).load().days[today.toString()]) + notes
        return pending + all.map { (date, day) -> row(context, date, day, name(context, date, today), gist(context, date, day?.note)) }
    }

    private fun gist(context: Context, date: LocalDate, note: String?): String? =
        note?.takeIf { it.isNotBlank() }?.let { JournalText.preview(JournalSummaries.get(context, date, it) ?: it, GIST) }

    private fun found(context: Context, query: String): List<DataRow> {
        val today = LocalDate.now()
        val words = JournalText.words(query)
        return written(context).filter { (date, day) -> JournalText.matches(day.note.orEmpty() + " " + name(context, date, today), words) }
            .map { (date, day) -> row(context, date, day, JournalText.snippet(day.note.orEmpty(), words, SNIPPET), name(context, date, today), wrap = true, query = query) }
    }

    private fun pendingView(page: ListPageFragment): View = LinearLayout(page.requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(StatListFragment.ROW_SIDE_DP.dpToPx(), 0, StatListFragment.ROW_SIDE_DP.dpToPx(), 12.dpToPx())
        page.fillPending(this)
    }

    private fun actions(context: Context, date: LocalDate, note: String): List<DataAction> =
        buttons(context, date, note, day = true).map { b -> DataAction(b.first) { f -> b.second(f); false } }

    fun route(date: LocalDate, query: String = "") = NavRoute(R.id.journalEntryFragment, JournalEntriesFragment.args(date, query))

    fun noteActions(context: Context, date: LocalDate, note: String, redraw: (Fragment) -> Unit): List<DataAction> = listOf(
        DataAction(context.getString(R.string.voice_note_button)) { f ->
            f.recordVoiceNote(date, onText = { redraw(f) })
            false
        }) + (if (note.isBlank()) emptyList() else listOf(
        DataAction(context.getString(R.string.copy)) { f ->
            MarkdownView.copy(f.requireContext(), note)
            false
        },
        DataAction(context.getString(R.string.action_delete)) { f ->
            f.deleteNote(date) { redraw(f) }
            false
        }))

    private fun buttons(context: Context, date: LocalDate, note: String, day: Boolean, redraw: () -> Unit = {}): List<Pair<String, (Fragment) -> Unit>> = listOfNotNull(
        if (day) context.getString(R.string.journal_open_day) to { f: Fragment -> Nav.open(f, R.id.dayFragment, DayFragment.args(date)) } else null,
        context.getString(R.string.voice_note_button) to { f: Fragment -> f.recordVoiceNote(date, onText = { redraw() }) },
        if (note.isBlank()) null else context.getString(R.string.copy) to { f: Fragment -> MarkdownView.copy(f.requireContext(), note) },
        if (note.isBlank()) null else context.getString(R.string.action_delete) to { f: Fragment -> f.deleteNote(date, redraw) },
    )

    fun hold(fragment: Fragment, held: View, date: LocalDate, note: String, day: Boolean = false, redraw: () -> Unit = {}) {
        val context = fragment.requireContext()
        val thing = RowGate.thing(context, route(date))
        val all = listOf<Pair<String, (Fragment) -> Unit>>(context.getString(R.string.open_app) to { f -> f.openNote(date, fromDay = !day) }) + buttons(context, date, note, day, redraw)
        fun shown(): List<HoldButton> {
            val until = RowGate.until(context, thing)
            val lock = thing?.let {
                HoldButton("lock", until?.let(RowGate::left) ?: context.getString(R.string.lock), R.drawable.ic_app_lock, stays = true) { RowGate.lock(context, it, name(context, date, LocalDate.now())) }
            }
            return listOfNotNull(lock) + all.map { (label, run) ->
                val look = HoldButtons.look(context, label)
                HoldButton(look.id, look.label, look.icon, until == null || look.id == "day", label) { if (fragment.isAdded) run(fragment) }
            }
        }
        HoldRow.show(held, shown(), SOURCE, null, refresh = { shown() }, onHoldAt = null)
    }

    fun name(context: Context, date: LocalDate, today: LocalDate): String = when (date) {
        today -> context.getString(R.string.today)
        today.minusDays(1) -> context.getString(R.string.yesterday)
        else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "EEE d MMM" else "EEE d MMM yyyy", Locale.getDefault()))
    }
}

internal fun Fragment.deleteNote(date: LocalDate, redraw: () -> Unit = {}) = deleteNotes(listOf(date), redraw)

internal fun Fragment.deleteNotes(dates: List<LocalDate>, redraw: () -> Unit = {}) {
    val app = requireContext().applicationContext
    val days = MoodStore(app).load().days
    val written = dates.filter { !days[it.toString()]?.note.isNullOrBlank() }.sorted()
    if (written.isEmpty()) return
    if (written.any { RowGate.refuses(requireContext(), R.id.journalEntryFragment, JournalEntriesFragment.args(it)) }) return
    deleteWithUndo(resources.getQuantityString(R.plurals.same_notes_deleted, written.size, written.size),
        written.map { UndoDelete.step("journal.delete", "date" to it.toString()) }, gone = { written.forEach { JournalSummaries.forget(app, it) } }) {
        DataLists.changed(JournalRows.SOURCE)
        redraw()
    }
}
