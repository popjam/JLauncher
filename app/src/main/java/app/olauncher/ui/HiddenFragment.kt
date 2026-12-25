package app.olauncher.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.data.Prefs
import app.olauncher.helper.Arrangement
import app.olauncher.helper.HiddenItems
import app.olauncher.helper.Lists
import app.olauncher.helper.Lockdown
import app.olauncher.helper.StatInfo
import app.olauncher.helper.allStats
import app.olauncher.helper.dpToPx

/**
 * Settings › Hidden: hidden cards with no settings page of their own to come back from (Overview's, and
 * place, shop, category, app and project pages'), under the page they're on, each looking as it does
 * when shown. Tapping or holding one offers Restore; Restore all at the bottom. Hidden stats are in
 * Settings › Stats, a stat page's hidden cards on that stat's settings page, a list's hidden rows on
 * the list's settings page.
 */
class HiddenFragment : DetailPageFragment() {

    override val title get() = getString(if (Lists.on(requireContext())) R.string.settings_hidden else R.string.hidden_title)

    /** Pulling up: Settings › Home, where it's opened from */
    override val parentRoute get() = Routes.settings(this, SettingsFragment.HOME)

    override val settingsRoute get() = if (Lists.on(requireContext())) parentRoute else super.settingsRoute

    private val items = HoldList<String>(tapOpensMenu = true)
    private val rows = HoldList<HiddenRow>(onRemove = { unhide(it) }, tapOpensMenu = true, removeLabel = R.string.unhide)
    private var loaded: List<HiddenRow>? = null

    override fun onPause() {
        items.end()
        rows.end()
        super.onPause()
    }

    override fun render() {
        val context = requireContext()
        if (Lists.on(context)) return renderRows()
        val data = MoodStore(context).load()
        val stats = context.allStats(data)
        val all = Arrangement.allHidden(context)
        val rowIds = StatListFragment.rowIds(context, data)
        items.attach(cards, pageScroll())

        val kinds = rowIds.mapNotNull { id -> if (id == MoodStore.SUPPLEMENTS) SUPPLEMENTS_KIND else stats.firstOrNull { it.id == id }?.kind?.name }.distinct()
        val groups = shownGroups(all, kinds)
        groups.forEach { group ->
            val (name, icon, color) = pageLook(context, group.name, stats)
            heading(name, icon, color)
            group.keys.forEach { key ->
                val label = if (group.name == Arrangement.STATS_HOME) getString(StatsHomeFragment.cardName(key)) else key.substringBefore('#')
                val card = Card(label)
                card.scene.isVisible = false
                (card.root.getChildAt(0).layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin = 0
                items.item(card.root, "${group.name}$SEP$key", label = label, selectable = false, actions = listOf(
                    HoldList.Action(getString(R.string.restore)) { restore(group.name, key) }))
            }
        }

        if (groups.isEmpty()) {
            cards.addView(text(getString(R.string.nothing_hidden), 150).apply {
                gravity = Gravity.CENTER
                updatePadding(top = 40.dpToPx(), bottom = 40.dpToPx())
            })
            return
        }
        cards.addView(text(getString(R.string.restore_all), 255).apply {
            val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId
            setBackgroundResource(ripple)
            textSize = Style.TEXT_BODY
            setPadding(24.dpToPx(), 16.dpToPx(), 24.dpToPx(), 16.dpToPx())
            setOnClickListener { restoreAll() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 24.dpToPx() })
    }

    private fun renderRows() {
        loaded?.let(::showRows)
        val app = requireContext().applicationContext
        val names = requireContext()
        kotlin.concurrent.thread(name = "hidden-rows") {
            val found = runCatching { HiddenRows.load(names) { list, stats -> pageLook(names, list, stats) } }.getOrNull() ?: return@thread
            val apps = Prefs(app).hiddenApps.size
            Handler(Looper.getMainLooper()).post {
                if (view == null || !isAdded || found == loaded && apps == hiddenApps || rows.busy) return@post
                loaded = found
                hiddenApps = apps
                cards.removeAllViews()
                showRows(found)
            }
        }
    }

    private var hiddenApps = 0

    private fun showRows(found: List<HiddenRow>) {
        val context = requireContext()
        val items = listOfNotNull(
            if (found.size < 2) null else SettingRow("unhideAll", getString(R.string.settings_unhide_all), "", icon = StatIcons.LOOP) { unhide(found, undo = true) },
            if (hiddenApps == 0) null else SettingRow("hiddenApps", getString(R.string.hidden_apps), getString(R.string.info_hidden_apps), hiddenApps.toString(), Control.Opens,
                locked = Lockdown.isLocked(context, Lockdown.Lock.HIDDEN_APPS), icon = SettingsIcons.APPS) {
                Nav.open(this, R.id.settingsFragment, bundleOf(SettingsFragment.PAGE to SettingsFragment.HIDDEN_APPS))
            },
        ) + found.map { SettingRow(it.id, it.name, "", it.page, icon = it.icon, color = it.color) } +
            listOfNotNull(if (found.isEmpty() && hiddenApps == 0) SettingRow("none", getString(R.string.settings_nothing_hidden), "", faded = true) else null)
        val list = plainSettings(items)
        cards.addView(list.view)
        (list.rows[found.firstOrNull()?.id]?.parent as? LinearLayout)?.let { rows.attach(it, pageScroll()) }
        found.forEach { row ->
            rows.item(list.rows[row.id] ?: return@forEach, row, label = row.name, actions = listOf(
                HoldList.Action(getString(R.string.unhide)) { unhide(listOf(row)) }))
        }
    }

    private fun unhide(picked: Collection<HiddenRow>, undo: Boolean = false) {
        val context = context?.applicationContext ?: return
        HiddenRows.without(Arrangement.allHidden(context), picked).forEach { (list, left) -> Arrangement.setHidden(context, list, left) }
        loaded = loaded.orEmpty() - picked.toSet()
        if (view != null) rebuild()
        if (undo) undoBar(getString(R.string.settings_unhidden)) {
            picked.filter { it.list != Arrangement.HOME }.groupBy { it.list }.forEach { (list, back) ->
                Arrangement.setHidden(context, list, Arrangement.hidden(context, list) + back.map { it.key })
            }
            if (view != null) rebuild()
        }
    }

    private fun restore(name: String, key: String) {
        val context = context ?: return
        Arrangement.setHidden(context, name, Arrangement.hidden(context, name) - key)
        if (view != null) rebuild()
    }

    private fun restoreAll() {
        val context = context ?: return
        shownGroups(Arrangement.allHidden(context), emptyList()).forEach { Arrangement.setHidden(context, it.name, emptySet()) }
        if (view != null) rebuild()
    }


    private class Look(val name: String, val icon: String, val color: Int)

    /** How the stats list shows row [id]; null for a stat that's gone */
    private fun section(id: String, stats: List<StatInfo>): Look? = when (id) {
        MoodStore.SUPPLEMENTS -> Look(getString(R.string.supplements), StatIcons.TABLET, MoodStore.SUPPLEMENTS_COLOR)
        else -> stats.firstOrNull { it.id == id }?.let { Look(it.name, StatIcons.forStat(it), it.color) }
    }

    /** A page's name, icon and its colour, from its name in [Arrangement] */
    private fun pageLook(context: Context, name: String, stats: List<StatInfo>): Triple<String, String?, Int?> {
        val statPage = Arrangement.statPage("")
        return when {
            name == Arrangement.STATS_HOME -> Triple(context.getString(R.string.stats_home), StatIcons.HOME, null)
            name == Arrangement.SUPPLEMENTS_PAGE -> Triple(context.getString(R.string.supplements), StatIcons.TABLET, MoodStore.SUPPLEMENTS_COLOR)
            name.startsWith(statPage) -> {
                val kind = name.removePrefix(statPage)
                val same = stats.filter { it.kind.name == kind }
                if (same.isEmpty()) Triple(kind.lowercase().replaceFirstChar { it.uppercase() }, null, null)
                else Triple(same.joinToString(", ") { it.name }, StatIcons.forStat(same.first()), same.first().color)
            }
            // Pages of one thing each, by what they're pages of
            name == "page.vibeProject" -> Triple(context.getString(R.string.vibe_projects), null, null)
            name == "page.app" -> Triple(context.getString(R.string.apps), null, null)
            name == "page.shop" -> Triple(context.getString(R.string.hidden_shops), null, null)
            name == "page.category" -> Triple(context.getString(R.string.hidden_categories), null, null)
            else -> Triple(name.substringAfterLast('.').replaceFirstChar { it.uppercase() }, null, null)
        }
    }

    /** The name over a group of rows or cards */
    private fun heading(name: String, icon: String?, color: Int?) {
        cards.addView(text(name, 150).apply {
            textSize = Style.TEXT_SMALL
            if (icon != null) {
                setCompoundDrawablesRelativeWithIntrinsicBounds(StatIcons.drawable(icon, color ?: ink, 14.dpToPx()), null, null, null)
                compoundDrawablePadding = 8.dpToPx()
            }
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24.dpToPx(), 24.dpToPx(), 24.dpToPx(), 4.dpToPx())
        })
    }

    private fun text(value: String, alpha: Int) = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        text = value
        setTextColor(faint(alpha))
    }

    companion object {

        /**
         * The pages whose hidden cards are here: not stat pages' or Supplements' (their stat's settings
         * page has them), nor list rows
         */
        fun shownGroups(all: Map<String, Set<String>>, kinds: List<String> = emptyList()) =
            HiddenItems.cardGroups(all, kinds, Arrangement.STATS_HOME_CARDS)
                .filter { !it.name.startsWith(Arrangement.statPage("")) && !it.name.startsWith("list.") && it.name != Arrangement.SUPPLEMENTS_PAGE }

        /** How many hidden cards this page shows (Settings › Home screen › Hidden cards' count) */
        fun count(context: Context) = if (Lists.on(context)) HiddenRows.kept(Arrangement.allHidden(context)).values.sumOf { it.size }
            else shownGroups(Arrangement.allHidden(context)).sumOf { it.keys.size }
        private const val SECTION = "section:"
        private const val SEP = "\u0000"
        private const val SUPPLEMENTS_KIND = "SUPPLEMENTS"
    }
}
