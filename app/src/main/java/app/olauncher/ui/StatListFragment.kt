package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.Tracking
import app.olauncher.data.MoodStore
import app.olauncher.helper.Arrangement
import app.olauncher.helper.AutoStats
import app.olauncher.helper.Music
import app.olauncher.helper.Sleep
import app.olauncher.helper.Spending
import app.olauncher.helper.StatInfo
import app.olauncher.helper.StatKind
import app.olauncher.helper.statAmount
import app.olauncher.helper.Vibecoding
import app.olauncher.helper.allStats
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import java.time.LocalDate
import java.util.Locale

/**
 * The stats' front page, the first list page ([ListPageFragment]): Overview (every stat together) at
 * the top, then every stat in its order with its icon and today's value, and a way to add one. Tapping
 * a stat opens its page; holding one and dragging moves it, holding and letting go offers Edit, Remove
 * and Select. Holding the title opens Settings › Stats.
 */
class StatListFragment : ListPageFragment() {

    private var stats = emptyList<StatInfo>()

    override val title: String get() = getString(R.string.stats_title)
    override val titleIcon: String get() = StatIcons.MOOD
    override val settingsRoute: NavRoute get() = Routes.settings(this, SettingsFragment.STATS)

    /** The stats and Supplements: moved by holding and dragging, and removed one or several at a time */
    private val statList = holdList<String>(
        onReorder = { ids -> if (view != null) MoodStore(requireContext()).setOrder(Arrangement.merge(rowIds(requireContext()), ids)) },
        onRemove = { ids -> deleteStats(ids) },
    )

    override fun onResume() {
        Tracking.restartIfStopped(requireContext())
        // Stats can change on their pages (renamed, recoloured, deleted) or today's values move on; built by the base
        super.onResume()
    }

    /** Hides the row [id] (a stat, Supplements or Projects) from the list and the stat pages; Settings › Hidden brings it back */
    private fun hideRow(id: String) {
        val context = requireContext()
        Arrangement.setHidden(context, Arrangement.STATS_LIST, Arrangement.hidden(context, Arrangement.STATS_LIST) + id)
        if (view != null) build()
    }

    /** A stat's settings page (Settings › Stats › the stat) */
    private fun edit(id: String) = Nav.open(this, Routes.statSettings(this, id))

    /** Deletes the stats [ids] and all their history, after asking once */
    private fun deleteStats(ids: Set<String>) {
        val context = requireContext()
        val store = MoodStore(context)
        val data = store.load()
        val doomed = ids.mapNotNull { data.stat(it) }
        if (doomed.isEmpty()) return
        val title = if (doomed.size == 1) getString(R.string.delete_what, doomed.first().name)
        else resources.getQuantityString(R.plurals.stats_delete_n, doomed.size, doomed.size)
        Sheet.confirmDelete(context, title, getString(if (doomed.size == 1) R.string.stat_delete_detail else R.string.stats_delete_n_detail)) {
            doomed.forEach { store.deleteStat(it.id) }
            if (view != null) build()
        }
    }

    override fun render() = fill()

    override val loadsOffMain = true

    /** What the rows show, read off the main thread ([load]); the same when everything shown is */
    private class Data(
        val stats: List<StatInfo>, val values: Map<String, String>, val problems: List<String>, val notes: Int, val battery: String?,
        val ids: List<String>, val own: Set<String>, val supplements: String?,
    ) {
        private val shown = listOf(stats.map { listOf(it.id, it.name, it.color, StatIcons.forStat(it)) }, values, problems, notes, battery, ids, own, supplements)
        override fun equals(other: Any?) = other is Data && other.shown == shown
        override fun hashCode() = shown.hashCode()
    }

    override fun load(context: Context): Any {
        val data = MoodStore(context).load()
        val stats = context.allStats(data)
        return Data(stats, todayValues(context, stats, data), Tracking.problems(context).map { it.title },
            data.days.values.count { !it.note.isNullOrBlank() }, app.olauncher.helper.Battery.samples(context).lastOrNull()?.let { "${it.level}%" },
            rowIds(context, data), stats.filter { data.stat(it.id) != null }.map { it.id }.toSet(),
            data.supplements.takeIf { it.isNotEmpty() }?.let { context.getString(R.string.supplements_today, app.olauncher.data.Supplements.takenCount(it, LocalDate.now())) })
    }

    /** Builds the page again: the title and every row */
    private fun build() = rebuild()

    private fun fill() {
        val context = requireContext()
        val store = MoodStore(context)
        val data = loaded as? Data ?: return
        stats = data.stats
        rows.removeAllViews()
        // The action row, pinned at the top
        rows.addView(line(getString(R.string.action_add_stat), ADD, context.getColorFromAttr(R.attr.primaryColor), null, faded = true) {
            NewMedicine.pick(context, store, onNewStat = { Nav.open(this, Routes.statSettings(this, StatSettingsPage.NEW)) }) { if (view != null) build() }
        })
        // What's stopped filling stats in, if anything: a status under the actions
        val problems = data.problems
        if (problems.isNotEmpty()) rows.addView(TextView(context, null, 0, R.style.TextSmall).apply {
            // One short line; Settings says what's wrong with each
            text = resources.getQuantityString(R.plurals.tracking_need_look, problems.size, problems.let { names ->
                if (names.size < 2) names.joinToString() else getString(R.string.list_and, names.dropLast(1).joinToString(", "), names.last())
            })
            setCompoundDrawablesRelativeWithIntrinsicBounds(StatIcons.drawable(StatIcons.WARNING, Style.WARNING, 16.dpToPx()), null, null, null)
            compoundDrawablePadding = 10.dpToPx()
            gravity = Gravity.CENTER_VERTICAL
            textSize = Style.TEXT_SMALL
            setTextColor(context.getColorFromAttr(R.attr.primaryColor))
            setLineSpacing(0f, 1.2f)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = Style.radiusSmall
                setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(Style.WARNING, 48))
            }
            setPadding(16.dpToPx(), 12.dpToPx(), 16.dpToPx(), 12.dpToPx())
            setOnClickListener { Nav.open(this@StatListFragment, R.id.settingsFragment, bundleOf(SettingsFragment.PAGE to SettingsFragment.TRACKING)) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(20.dpToPx(), 0, 20.dpToPx(), 12.dpToPx())
        })
        rows.addView(line(getString(R.string.stats_home), StatIcons.HOME, context.getColorFromAttr(R.attr.primaryColor), null, home = true) {
            Nav.open(this, R.id.statsHomeFragment)
        })
        // Today's day page (its parent is the Days list, which has every day)
        val today = LocalDate.now()
        rows.addView(line(getString(R.string.period_day), DayIcons.CALENDAR, context.getColorFromAttr(R.attr.primaryColor),
            today.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))) {
            Nav.open(this, R.id.dayFragment, DayFragment.args(LocalDate.now()))
        })
        rows.addView(line(getString(R.string.journal), StatIcons.BOOK, context.getColorFromAttr(R.attr.primaryColor),
            data.notes.takeIf { it > 0 }?.toString()) {
            Nav.open(this, R.id.journalFragment)
        })
        rows.addView(line(getString(R.string.battery), StatIcons.BATTERY, context.getColorFromAttr(R.attr.primaryColor),
            data.battery) {
            Nav.open(this, R.id.batteryFragment)
        })
        val values = data.values
        statList.attach(rows, scroll)
        fun open(id: String) = Nav.open(this, R.id.statFragment, bundleOf(StatFragment.STAT_ID to id))
        // In the stat pages' order: Supplements sits among the stats where it was dragged to, at the top until
        // then; Projects too, last until it's moved
        val hidden = Arrangement.hidden(context, Arrangement.STATS_LIST)
        val ids = data.ids.filter { it !in hidden }
        val hide = { id: String -> HoldList.Action(getString(R.string.hide)) { hideRow(id) } }
        ids.forEach { id ->
            if (id == MoodStore.SUPPLEMENTS) {
                val row = line(getString(R.string.supplements), StatIcons.TABLET, MoodStore.SUPPLEMENTS_COLOR,
                    data.supplements) {}
                rows.addView(row)
                statList.item(row, id, label = getString(R.string.supplements), selectable = false,
                    actions = listOf(HoldList.Action(getString(R.string.settings)) { edit(id) }, hide(id)), onTap = { open(id) })
                return@forEach
            }
            val stat = stats.firstOrNull { it.id == id } ?: return@forEach
            val row = line(stat.name, StatIcons.forStat(stat), stat.color, values[stat.id]) {}
            rows.addView(row)
            // Mood and Screen time can be edited but not removed; stats filled in by the app neither
            val builtIn = id == MoodStore.MOOD || id == MoodStore.USAGE
            val own = id in data.own
            statList.item(row, id, label = stat.name, selectable = own, onTap = { open(id) }, actions = listOfNotNull(
                if (builtIn || own) HoldList.Action(getString(R.string.settings)) { edit(id) } else null,
                hide(id),
                if (own) HoldList.Action(getString(R.string.remove)) { deleteStats(setOf(id)) } else null,
            ))
        }
        rows.addView(line(getString(R.string.stats_settings), StatIcons.GEAR, context.getColorFromAttr(R.attr.primaryColor),
            problems.size.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.tracking_problems, it, it) }, faded = true) {
            // Labelled Settings, so Settings' list of categories; the warning above opens Tracking itself
            Nav.open(this@StatListFragment, R.id.settingsFragment)
        })
    }

    /** A row: the icon in its colour, the name, and today's value on the right. */
    private fun line(name: String, icon: String, color: Int, value: String?, home: Boolean = false, faded: Boolean = false, onTap: () -> Unit): View =
        statRow(requireContext(), name, icon, color, value, home, faded, onTap = onTap)

    /** Each stat's today in a few words: a time or amount where it has one, else its face's name. */
    private fun todayValues(context: Context, stats: List<StatInfo>, data: MoodStore.Data): Map<String, String> {
        val today = LocalDate.now()
        val day = data.days[today.toString()]
        val values = mutableMapOf<String, String>()
        stats.forEach { stat ->
            val text = context.statAmount(stat, today, day)
                ?: day?.face(stat.id)?.let { faceName(context, stat, it) }
            if (text != null) values[stat.id] = text
        }
        return values
    }

    private fun faceName(context: Context, stat: StatInfo, face: Int): String? {
        val resources = context.resources
        fun getString(id: Int) = context.getString(id)
        fun getString(id: Int, vararg args: Any) = context.getString(id, *args)
        val place = stat.faces.indexOf(face)
        stat.labels.getOrNull(place)?.takeIf { it.isNotEmpty() }?.let { return it }
        return when {
            stat.id == MoodStore.MOOD -> resources.getStringArray(R.array.mood_names)[face]
            stat.isBlank(face) -> getString(R.string.none_taken)
            stat.medicine && stat.faces.size == 2 -> getString(R.string.taken)
            stat.medicine -> getString(R.string.dose_number, place)
            else -> MoodStore.score(face, stat.inverted).toString()
        }
    }

    companion object {
        /**
         * Every row among the stats, by id, in the list's order: the stat pages' ([StatFragment.pageIds]), and
         * Projects where it was dragged to (last until then); hidden ones too
         */
        fun rowIds(context: Context, data: MoodStore.Data = MoodStore(context).load()): List<String> {
            val ids = StatFragment.pageIds(context).toMutableList()
            return ids
        }

        const val ROW_ICON_DP = 22
        const val ROW_GAP_DP = 18
        const val ROW_SIDE_DP = 24
        const val ROW_PAD_DP = 13

        /** A stats list row: the icon in its colour, the name, and [value] on the right */
        fun statRow(context: Context, name: String, icon: String, color: Int, value: String?, home: Boolean = false, faded: Boolean = false,
                    locked: Boolean = false, onTap: () -> Unit): View {
            val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId
            val ink = context.getColorFromAttr(R.attr.primaryColor)
            return FlatRow(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ROW_SIDE_DP.dpToPx(), (if (home) 16 else ROW_PAD_DP).dpToPx(), ROW_SIDE_DP.dpToPx(), (if (home) 16 else ROW_PAD_DP).dpToPx())
                setBackgroundResource(ripple)
                alpha = when {
                    locked -> 0.4f
                    faded -> 0.6f
                    else -> 1f
                }
                addView(View(context).apply { background = StatIcons.drawable(icon, color, ROW_ICON_DP.dpToPx()) },
                    LinearLayout.LayoutParams(ROW_ICON_DP.dpToPx(), ROW_ICON_DP.dpToPx()).apply { marginEnd = ROW_GAP_DP.dpToPx() })
                addView(TextView(context, null, 0, R.style.TextLarge).apply {
                    text = name
                    textSize = if (home) Style.TEXT_TITLE else Style.TEXT_TITLE
                    setTextColor(ink)
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    if (locked) {
                        val size = (textSize * 0.8f).toInt()
                        setCompoundDrawablesRelative(StatIcons.drawable(StatIcons.LOCK, ink, size).apply { setBounds(0, 0, size, size) }, null, null, null)
                        compoundDrawablePadding = (size * 0.6f).toInt()
                    }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (value != null) addView(FlatTextView(context, R.style.TextSmall).apply {
                    text = value
                    textSize = Style.TEXT_BODY
                    setTextColor(ink)
                    alpha = 0.55f
                    isSingleLine = true
                    setPadding(12.dpToPx(), 0, 0, 0)
                })
                setOnClickListener { onTap() }
            }
        }

        private val ADD = StatIcons.run {
            listOf(
                "...........",
                ".....X.....",
                ".....X.....",
                ".....X.....",
                ".....X.....",
                ".XXXXXXXXX.",
                ".....X.....",
                ".....X.....",
                ".....X.....",
                ".....X.....",
                "...........",
            ).joinToString("\n")
        }
    }
}
