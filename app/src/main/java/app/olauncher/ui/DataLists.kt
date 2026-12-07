package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import java.util.concurrent.Executors

/**
 * One row of a data list page: [name] with its [icon] (a [StatIcons] grid, or with [placeIcon] one of
 * [PlaceIcons]) in [color] (the ink when null) and [value] on the right. Tapping opens [open] (through
 * [Nav.open]) or does [onTap]; holding offers [actions] (none: holding does nothing). A [section] row is
 * a small heading (a day over its changes, say) and isn't tapped.
 */
internal class DataRow(
    val key: String,
    val name: String,
    val icon: String = StatIcons.DIAMOND,
    val color: Int? = null,
    val value: String? = null,
    val placeIcon: Boolean = false,
    val open: NavRoute? = null,
    val onTap: ((Fragment) -> Unit)? = null,
    val actions: List<DataAction> = emptyList(),
    val section: Boolean = false,
    /** Long text (a commit's subject): wraps onto a few lines at body size instead of being cut off */
    val wrap: Boolean = false,
)

/** Something a data list row's hold menu offers; [run] gets the list page and returns whether to load the list again */
internal class DataAction(val label: String, val run: (Fragment) -> Boolean)

/**
 * "Show more" lists: the standard list page ([ListPageFragment] look: title header, a row per thing,
 * tap = its page, hold = options) for all of what a card shows the top few of. A card never expands.
 *
 * A list is a [Source] (registered below by an id, e.g. `meowfia.roles`) and a key within it (e.g.
 * `daily` for `newsletter.issues`). [route] gives the [NavRoute] to open it, keyed by source and key so
 * [Nav.open] goes back to it if it's on the stack. A source's [Source.siblings] are swiped between
 * (a ViewPager2, preloaded), e.g. the Daily / Weekly / Custom issues.
 *
 * To add one:
 * ```
 * // In [sources] below:
 * NEWSLETTER_ISSUES to Source(
 *     title = { context, key -> context.getString(R.string.nl_issues_title, profileName(key)) },
 *     icon = { _, _ -> StatIcons.BOOK },
 *     siblings = { _, _ -> listOf("daily", "weekly", "custom") },
 *     load = { context, key -> issues(context, key).map { DataRow(it.file, it.title, value = it.date, onTap = { f -> openIssue(f, it) }) } },
 * )
 * // On the card:
 * card.topList(issues.size, batch = 3, more = { DataLists.route(requireContext(), DataLists.NEWSLETTER_ISSUES, "daily") }) { n -> ... }
 * ```
 * For a list worked out on the card itself (this period's top apps, say) without a source of its own,
 * [snapshot] keeps the rows in memory while the app runs and gives a route to them.
 */
internal object DataLists {

    /** Arguments of the list page: the source's id and the key in it (the sibling shown, kept current as it's swiped) */
    const val SOURCE = "dataSource"
    const val KEY = "dataKey"

    // Sources (ids): add yours here and to [sources]
    const val SNAPSHOT = "snapshot"
    const val MEOWFIA_ROLES = "meowfia.roles"
    const val JLAUNCHER_CHANGES = "jlauncher.changes"
    const val MEOWFIA_LAB = "meowfia.lab"

    /**
     * What a list shows. [load] runs off the main thread and gives the rows (all of them, in order);
     * [title] and [icon] head the page; [siblings] are the keys swiped between (in order, [key] among
     * them); [parent] is where pulling up from the bottom goes (the card page it came from is under it
     * anyway, so null pulls up to nothing), [settings] where holding the title goes.
     */
    class Source(
        val title: (Context, String) -> String,
        val icon: (Context, String) -> String = { _, _ -> StatIcons.DIAMOND },
        val iconColor: (Context, String) -> Int? = { _, _ -> null },
        val siblings: (Context, String) -> List<String> = { _, key -> listOf(key) },
        val parent: ((Fragment, String) -> NavRoute?)? = null,
        val settings: ((Fragment, String) -> NavRoute?)? = null,
        val load: (Context, String) -> List<DataRow>,
    )

    private val sources: MutableMap<String, Source> = mutableMapOf(
        SNAPSHOT to Source(
            title = { _, key -> snapshots[key]?.title.orEmpty() },
            icon = { _, key -> snapshots[key]?.icon ?: StatIcons.DIAMOND },
            iconColor = { _, key -> snapshots[key]?.iconColor },
            load = { _, key -> snapshots[key]?.rows.orEmpty() },
        ),
        MEOWFIA_ROLES to projectRolesSource(),
        JLAUNCHER_CHANGES to changesSource(),
        SuggestedPlaces.SOURCE to SuggestedPlaces.source(),
        PlaceLists.VISITS to PlaceLists.visitsSource(),
        PlaceLists.PURCHASES to PlaceLists.purchasesSource(),
        MEOWFIA_LAB to labSource(),
        NewsletterIssueList.SOURCE to NewsletterIssueList.source(),
    ).apply { putAll(MassageLists.sources()) }

    fun source(id: String?): Source? = id?.let { sources[it] }

    /** Adds (or replaces) source [id] */
    fun register(id: String, source: Source) {
        sources[id] = source
    }

    /** Opens list [key] of source [id] */
    fun route(context: Context, id: String, key: String = ""): NavRoute =
        NavRoute(R.id.dataListFragment, bundleOf(SOURCE to id, KEY to key), sources[id]?.title?.invoke(context, key).orEmpty())

    // --- Snapshots: rows a card worked out, kept while the app runs ---

    private class Snapshot(val title: String, val icon: String, val iconColor: Int?, val rows: List<DataRow>)

    private val snapshots = object : LinkedHashMap<String, Snapshot>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Snapshot>?) = size > 24
    }

    /**
     * A list page of [rows] titled [title] with [icon]: for a card's list worked out on the card (this
     * period's top apps). [id] names it (the card and what it shows, e.g. `screen.apps/week-0`), so the
     * same list opened again is the same page. After the app's been closed, an old one shows empty.
     */
    fun snapshot(context: Context, id: String, title: String, icon: String, rows: List<DataRow>, iconColor: Int? = null): NavRoute {
        synchronized(snapshots) { snapshots[id] = Snapshot(title, icon, iconColor, rows) }
        cache.remove(SNAPSHOT to id)
        return route(context, SNAPSHOT, id)
    }

    // --- Loading, off the main thread, cached so a page shown again is there at once ---

    private val cache = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, List<DataRow>>()
    private val loader = Executors.newSingleThreadExecutor { Thread(it, "data-lists").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    fun cached(id: String, key: String): List<DataRow>? = cache[id to key]

    /** Loads list [key] of [id] and hands its rows to [done] on the main thread (cached first, if it is) */
    fun load(context: Context, id: String, key: String, done: (List<DataRow>) -> Unit) {
        val app = context.applicationContext
        val source = sources[id] ?: return done(emptyList())
        loader.execute {
            val rows = runCatching { source.load(app, key) }.getOrElse {
                android.util.Log.w("DataLists", "Couldn't load $id/$key", it)
                emptyList()
            }
            cache[id to key] = rows
            main.post { done(rows) }
        }
    }
}

/**
 * The nav graph's `dataListFragment`: a data list ([DataLists]) and its siblings side by side, swiped
 * between like the stat pages, the neighbours built and loaded already. Its [DataLists.KEY] argument
 * follows the list shown, so [Nav.open] finds it.
 */
class DataListFragment : Fragment() {

    private var pager: ViewPager2? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val args = arguments ?: Bundle().also { arguments = it }
        val id = args.getString(DataLists.SOURCE).orEmpty()
        val key = args.getString(DataLists.KEY).orEmpty()
        val source = DataLists.source(id)
        val keys = source?.siblings?.invoke(context, key)?.takeIf { key in it } ?: listOf(key)
        return ViewPager2(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            neighboursAfterFirstFrame()
            adapter = object : FragmentStateAdapter(this@DataListFragment) {
                override fun getItemCount() = keys.size
                override fun createFragment(position: Int): Fragment = DataListPageFragment.of(id, keys[position])
            }
            (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
            setCurrentItem(keys.indexOf(key).coerceAtLeast(0), false)
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    keys.getOrNull(position)?.let { arguments?.putString(DataLists.KEY, it) }
                }
            })
            pager = this
        }
    }

    /** Locks the swipes while a list is in select mode */
    internal fun lock(on: Boolean) {
        pager?.isUserInputEnabled = !on
    }

    override fun onDestroyView() {
        pager = null
        super.onDestroyView()
    }
}

/** One data list in a [DataListFragment]: the standard list page, its rows loaded off the main thread */
class DataListPageFragment : ListPageFragment() {

    companion object {
        fun of(source: String, key: String) = DataListPageFragment().apply {
            arguments = bundleOf(DataLists.SOURCE to source, DataLists.KEY to key)
        }
    }

    private val sourceId get() = arguments?.getString(DataLists.SOURCE).orEmpty()
    private val key get() = arguments?.getString(DataLists.KEY).orEmpty()
    private val source get() = DataLists.source(sourceId)

    override val title: String get() = source?.title?.invoke(requireContext(), key).orEmpty()
    override val titleIcon: String get() = source?.icon?.invoke(requireContext(), key) ?: StatIcons.DIAMOND
    override val titleIconColor: Int? get() = source?.iconColor?.invoke(requireContext(), key)
    override val parentRoute: NavRoute? get() = source?.parent?.invoke(this, key)
    override val settingsRoute: NavRoute? get() = source?.settings?.invoke(this, key)

    private var rowsLoaded: List<DataRow>? = null
    private var loading = false
    private val items = holdList<String>()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Loaded now, even offscreen, so a swipe to it finds it ready
        rowsLoaded = DataLists.cached(sourceId, key)
        reload()
    }

    /** Loads the rows again (after an action changed them) and draws them */
    internal fun reload() {
        if (loading) return
        loading = true
        DataLists.load(requireContext(), sourceId, key) { rows ->
            loading = false
            rowsLoaded = rows
            if (view != null) rebuild()
        }
    }

    override fun render() {
        val context = requireContext()
        val rows = rowsLoaded ?: return
        items.attach(this.rows, scroll)
        if (rows.isEmpty()) {
            this.rows.addView(emptyRow(getString(R.string.list_empty)))
            return
        }
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        rows.forEach { r ->
            if (r.section) {
                this.rows.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = r.name
                    textSize = Style.TEXT_SMALL
                    setTextColor(ink)
                    alpha = 0.6f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setPadding(24.dpToPx(), 18.dpToPx(), 24.dpToPx(), 4.dpToPx())
                })
                return@forEach
            }
            val color = r.color ?: ink
            val row = if (r.placeIcon) placeIconRow(r.name, r.icon, color, r.value) else row(r.name, r.icon, color, r.value)
            if (r.wrap) ((row as? ViewGroup)?.getChildAt(1) as? TextView)?.apply {
                isSingleLine = false
                maxLines = 4
                textSize = Style.TEXT_BODY
            }
            this.rows.addView(row)
            val tap: (() -> Unit)? = when {
                r.open != null -> ({ Nav.open(this, r.open) })
                r.onTap != null -> ({ r.onTap.invoke(this) })
                else -> null
            }
            items.item(row, r.key, label = r.name, selectable = false,
                actions = r.actions.map { a -> HoldList.Action(a.label) { if (a.run(this)) reload() } },
                // Nothing to offer: holding does nothing rather than show an empty menu
                onHold = if (r.actions.isEmpty()) ({}) else null,
                onTap = tap)
        }
    }
}
