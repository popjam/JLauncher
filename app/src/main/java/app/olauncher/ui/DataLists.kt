package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.Took
import app.olauncher.helper.Lists
import app.olauncher.helper.Arrangement
import app.olauncher.helper.ListSearch
import app.olauncher.helper.SwipeTargets
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.inAppTheme
import java.util.concurrent.Executors

/**
 * One row of a data list page: [name] with its [icon] (a [StatIcons] grid, or with [placeIcon] one of
 * [PlaceIcons]) in [color] (the ink when null) and [value] on the right. Tapping opens [open] (through
 * [Nav.open]) or does [onTap]; holding offers [actions] (none: holding does nothing). */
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
    /** What the list's search box matches against (a client's name, phone and email); null: [name] */
    val searchText: String? = null,
    /** What holding it and letting go does, instead of a menu of [actions] */
    val onHold: ((Fragment) -> Unit)? = null,
    /** Optional custom icon drawable (e.g. a themed 1-bit game sprite), drawn in place of [icon] */
    val iconDrawable: ((Context) -> android.graphics.drawable.Drawable?)? = null,
    /** What tapping its [value] (the right part of the row) does instead of opening it: a folder hint's jump ([Folder.hintTarget]) */
    val hintTap: ((Fragment) -> Unit)? = null,
    /** What tapping its icon does instead of opening it (a sound row's icon plays the sound) */
    val iconTap: ((Fragment) -> Unit)? = null,
    val fixed: Boolean = false,
    val locked: Boolean = false,
    val dim: Boolean = false,
    val dimHint: Boolean = false,
    val valueColor: Int? = null,
    val bar: Float? = null,
    val page: RowPage? = null,
    val lock: ((Fragment) -> NavRoute?)? = null,
    val missing: Boolean = false,
    val status: Boolean = false,
    val part: RowPart? = null,
    val thing: RowThing? = null,
    val nameColor: Int? = null,
    val valueThing: RowThing? = null,
    val faint: Boolean = false,
    val stamp: Any? = null,
    val filled: Boolean = false,
    val opens: Boolean = false,
    val under: String? = null,
    val underColor: Int? = null,
    val rank: String? = null,
) {
    val pinned: Boolean get() = status || part != null

    fun with(value: String? = this.value, bar: Float? = this.bar, page: RowPage? = this.page, actions: List<DataAction> = this.actions,
             valueThing: RowThing? = this.valueThing): DataRow =
        DataRow(key, name, icon, color, value, placeIcon, open, onTap, actions, section, wrap, searchText, onHold, iconDrawable, hintTap, iconTap, fixed, locked,
            dim, dimHint, valueColor, bar, page, lock, missing, status, part, thing, nameColor, valueThing, faint, stamp, filled, opens, under, underColor, rank)
}

/** Something a data list row's hold menu offers; [run] gets the list page and returns whether to load the list again */
internal class DataAction(val label: String, val id: String? = null, val icon: Int = 0, val run: (Fragment) -> Boolean)

/**
 * An action row pinned at the top of a list ("Add place", "Sign in"): a normal row with [icon] (the +
 * by default) in the page's colour and no hint; it can't be dragged, hidden or selected. [onTap] gets
 * the list page.
 */
internal class ListAction(
    val label: String,
    val icon: String = ADD_ICON,
    val status: ((DataListPageFragment) -> Pair<String, String?>)? = null,
    val locked: Boolean = false,
    val onTap: (Fragment) -> Unit,
)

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
    /** The project folders ([ProjectFolders]); the key is a folder's path (`massage/clients`) */
    const val FOLDER = "folder"

    /**
     * What a list shows. [load] runs off the main thread and gives the rows (all of them, in order);
     * [title] and [icon] head the page; [siblings] are the keys swiped between (in order, [key] among
     * them); [parent] is where pulling up from the bottom goes (the card page it came from is under it
     * anyway, so null pulls up to nothing), [settings] where holding the title goes (null: Settings ›
     * Lists › this list, its Search setting, for a [searchable] list).
     *
     * - [arrangeName]: for a hand-ordered list (folders), the [app.olauncher.helper.Arrangement] its
     *   order and hidden rows are kept under; its rows can then be hold-dragged and hidden. Null (data
     *   lists): the rows keep [load]'s order and holding one gives its [DataRow.actions].
     * - [actions]: the rows pinned at the top ("Add voucher"), in order; run on the main thread.
     * - [searchable]: whether the list can show a search box ([app.olauncher.helper.ListSearch]); rows
     *   match on [DataRow.searchText].
     * - [searchId]: the list the search setting is kept for (null: [DataLists.searchId] of its own id and key).
     * - [reorder]: for a data list whose order is the thing's own (a newsletter profile's subreddits): its
     *   rows can be hold-dragged, and this saves the keys' new order (no Hide).
     */
    class Source(
        val title: (Context, String) -> String,
        val icon: (Context, String) -> String = { _, _ -> StatIcons.DIAMOND },
        val iconColor: (Context, String) -> Int? = { _, _ -> null },
        val siblings: (Context, String) -> List<String> = { _, key -> listOf(key) },
        val parent: ((Fragment, String) -> NavRoute?)? = null,
        val settings: ((Fragment, String) -> NavRoute?)? = null,
        val arrangeName: (String) -> String? = { null },
        val actions: (Context, String) -> List<ListAction> = { _, _ -> emptyList() },
        val headerAction: (Context, String) -> ListAction? = { _, _ -> null },
        val searchable: (String) -> Boolean = { true },
        val searchAlways: (String) -> Boolean = { false },
        val searchRows: ((Context, String, String) -> List<DataRow>?)? = null,
        val searchId: ((String) -> String?)? = null,
        val reorder: ((Context, String, List<String>) -> Unit)? = null,
        val reorders: (String) -> Boolean = { reorder != null },
        val moved: ((Context, String, List<String>, String) -> List<DataRow>?)? = null,
        val loadsWhenShown: (String) -> Boolean = { false },
        val preloadFreshMs: Long = FRESH_MS,
        val preloads: Boolean = true,
        val kept: ((Context, String) -> List<DataRow>?)? = null,
        val shown: ((Fragment, String) -> Unit)? = null,
        val live: Live? = null,
        val host: ((Context, String) -> NavRoute)? = null,
        val empty: ((String) -> Int)? = null,
        val deletes: ((Fragment, Set<String>) -> Unit)? = null,
        val deleteLabel: Int = R.string.action_delete,
        val gone: ((Context, String) -> Boolean)? = null,
        val load: (Context, String) -> List<DataRow>,
    )

    class Live(val seconds: (Context) -> Int, val failed: (List<DataRow>) -> Boolean)

    /**
     * The id search settings are kept by for list [key] of source [id]: `massage.clients`,
     * `newsletter.issues/daily`; a card's snapshot by the card (`snapshot/screen.apps`), not its period
     */
    fun searchId(id: String, key: String): String = when {
        key.isEmpty() -> id
        id == SNAPSHOT -> "$id/${key.substringBefore('/')}"
        else -> "$id/$key"
    }

    /** The source and key a [searchId] stands for (a snapshot's own period is gone: its card's name) */
    fun fromSearchId(searchId: String): Pair<String, String> =
        if ('/' in searchId) searchId.substringBefore('/') to searchId.substringAfter('/') else searchId to ""

    private val sources: MutableMap<String, Source> = mutableMapOf(
        SNAPSHOT to Source(
            title = { _, key -> snapshots[key]?.title.orEmpty() },
            icon = { _, key -> snapshots[key]?.icon ?: StatIcons.DIAMOND },
            iconColor = { _, key -> snapshots[key]?.iconColor },
            load = { _, key -> snapshots[key]?.rows.orEmpty() },
        ),
        MEOWFIA_ROLES to projectRolesSource(),
        MeowfiaRows.SOURCE to MeowfiaRows.source(),
        UseRows.SOURCE to UseRows.source(),
        TamaPageRows.SOURCE to TamaPageRows.source(),
        JLAUNCHER_CHANGES to changesSource(),
        SuggestedPlaces.SOURCE to SuggestedPlaces.source(),
        PlaceLists.VISITS to PlaceLists.visitsSource(),
        PlaceLists.PURCHASES to PlaceLists.purchasesSource(),
        MEOWFIA_LAB to labSource(),
        NewsletterIssueList.SOURCE to NewsletterIssueList.source(),
        FOLDER to ProjectFolders.source(),
        StatLists.SOURCE to StatLists.source(),
        BatteryRows.SOURCE to BatteryRows.source(),
        SupplementRows.LIST to SupplementRows.listSource(),
        SupplementRows.ONE to SupplementRows.oneSource(),
        OverviewRows.SOURCE to OverviewRows.source(),
        OverviewRows.PICKED to OverviewRows.pickedSource(),
        OverviewRows.INSIGHTS to OverviewRows.insightsSource(),
        OverviewRows.INSIGHT to OverviewRows.insightSource(),
        MacStops.SOURCE to MacStops.source(),
        WeatherRows.SOURCE to WeatherRows.source(),
        JournalRows.SOURCE to JournalRows.source(),
        DayList.SOURCE to DayList.source(),
        PlaceList.SOURCE to PlaceList.source(),
        SuggestedPlaceList.SOURCE to SuggestedPlaceList.source(),
        PersonList.SOURCE to PersonList.source(),
        AppList.SOURCE to AppList.source(),
        MoneyLists.PURCHASES to MoneyLists.purchases(),
        MoneyLists.SHOP to MoneyLists.shop(),
        MoneyLists.CATEGORY to MoneyLists.category(),
        GoosepipeLists.UPDATES to GoosepipeLists.source(),
        NewsletterLists.SUBREDDITS to NewsletterLists.subredditsSource(),
        TamaEncyclopedia.SOURCE to TamaEncyclopedia.dataSource(),
    ).apply { putAll(MassageLists.sources()) }.apply { putAll(T3Lists.sources()) }.apply { putAll(NewsletterRows.sources()) }.apply { putAll(WorkoutPages.sources()) }

    fun source(id: String?): Source? = id?.let { sources[it] }

    /** Adds (or replaces) source [id] */
    fun register(id: String, source: Source) {
        sources[id] = source
    }

    fun home(context: Context, id: String, key: String): NavRoute = sources[id]?.host?.invoke(context, key) ?: route(context, id, key)

    fun rowsNow(context: Context, id: String, key: String): List<DataRow> =
        cache[id to key] ?: read(context, id, key)

    fun rowsSince(context: Context, id: String, key: String, since: Long): List<DataRow> =
        cache[id to key]?.takeIf { app.olauncher.helper.AheadRules.covers(readFrom[id to key], since) } ?: read(context, id, key)

    private fun read(context: Context, id: String, key: String): List<DataRow> {
        val source = sources[id] ?: return emptyList()
        val began = android.os.SystemClock.elapsedRealtime()
        return source.load(context.inAppTheme(), key).also { keep(id, key, it, began) }
    }

    private fun keep(id: String, key: String, rows: List<DataRow>, began: Long) {
        if (!app.olauncher.helper.AheadRules.keeps(readFrom[id to key], began)) return
        cache[id to key] = rows
        readFrom[id to key] = began
        loadedAt[id to key] = android.os.SystemClock.elapsedRealtime()
        loadedWall[id to key] = System.currentTimeMillis()
    }

    fun cardRoutes(context: Context, page: String, card: String): List<NavRoute> {
        fun hosts(id: String, key: String) = runCatching { sources[id]?.arrangeName?.invoke(key) }.getOrNull() == page
        val shown = cache.entries.filter { (at, _) -> hosts(at.first, at.second) }.mapNotNull { (at, rows) ->
            rows.firstOrNull { it.key == card }?.let { r -> r.open ?: rowRoute(at.first, at.second, r) }
        }
        val locked = app.olauncher.helper.RowLocks.live(context).mapNotNull { app.olauncher.helper.RowLocks.host(it.key, card) }.mapNotNull { at ->
            val folder = at.removePrefix("folder/").takeIf { it != at }?.let { ProjectFolders.find(it)?.kind as? Folder.Kind.Data }
            val id = folder?.sourceId ?: at.substringBefore('/')
            val key = folder?.key ?: at.substringAfter('/', "")
            if (hosts(id, key)) NavRoute(R.id.rowPageFragment, bundleOf(SOURCE to id, KEY to key, RowPageFragment.ROW to card)) else null
        }
        return shown + locked
    }

    fun rowRoute(id: String, key: String, row: DataRow): NavRoute =
        NavRoute(R.id.rowPageFragment, bundleOf(SOURCE to id, KEY to key, RowPageFragment.ROW to row.key), row.name)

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
    private val shownLoader = Executors.newSingleThreadExecutor { Thread(it, "data-lists-shown").apply { isDaemon = true } }
    private val frontLoader = Executors.newSingleThreadExecutor { Thread(it, "data-lists-front").apply { isDaemon = true } }
    private val liveLoader = Executors.newSingleThreadExecutor { Thread(it, "data-lists-live").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    private val loadedAt = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, Long>()

    private val readFrom = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, Long>()

    private val loadedWall = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, Long>()

    fun cached(id: String, key: String): List<DataRow>? = cache[id to key]

    fun live(id: String, key: String): Live? = if (id == FOLDER) ProjectFolders.live(key) else sources[id]?.live

    fun redo(id: String, key: String, create: Boolean = false, rows: () -> List<DataRow>) {
        if (create || cache[id to key] != null) cache[id to key] = rows()
    }

    fun loadedTime(id: String, key: String): Long? = loadedWall[id to key]

    fun invalidate(id: String, key: String) {
        loadedAt.remove(id to key)
    }

    private const val FRESH_MS = 15_000L

    internal fun fresh(id: String, key: String, ms: Long = FRESH_MS): Boolean =
        !app.olauncher.helper.AheadRules.due(loadedAt[id to key], android.os.SystemClock.elapsedRealtime(), ms)

    fun preload(context: Context, id: String, key: String, freshMs: Long = FRESH_MS) {
        if (!app.olauncher.helper.OnPhone.now && !fresh(id, key, freshMs)) load(context, id, key) {}
    }

    fun readAt(id: String, key: String): Long? = loadedAt[id to key]

    fun readAhead(context: Context, id: String, key: String) {
        val source = sources[id] ?: return
        val began = android.os.SystemClock.elapsedRealtime()
        val rows = source.load(context.inAppTheme(), key)
        app.olauncher.helper.OnPhone.goOn()
        if (app.olauncher.helper.OnPhone.short) return
        if (!app.olauncher.helper.AheadRules.keeps(loadedAt[id to key], began)) return
        keep(id, key, rows, began)
    }

    /** The list pages started now (shown, or built beside the one shown), so fresh data reaches them */
    private val started = java.util.Collections.newSetFromMap(java.util.WeakHashMap<DataListPageFragment, Boolean>())

    internal fun started(page: DataListPageFragment, on: Boolean) {
        if (on) started.add(page) else started.remove(page)
    }

    /** Data behind the lists was fetched afresh (from any thread): the pages started now load again */
    fun changed(only: String? = null) = main.post { started.toList().filter { it.isAdded && it.view != null && (only == null || it.sourceId == only) }.forEach { it.dataChanged() } }

    fun showNow(id: String, key: String? = null, rows: (Context, String) -> List<DataRow>) =
        started.toList().filter { it.isAdded && it.view != null && it.sourceId == id && (key == null || it.key == key) }.forEach { it.showMoved(rows(it.requireContext(), it.key)) }

    /** What's typed in each list's search box ([searchId]), kept while the app runs so coming back finds it */
    internal val queries = java.util.concurrent.ConcurrentHashMap<String, String>()

    private class Asked(val id: String, val key: String, private val read: () -> Unit) : Runnable {
        private val begun = java.util.concurrent.atomic.AtomicBoolean()

        val waiting: Boolean get() = !begun.get()

        override fun run() {
            if (begun.compareAndSet(false, true)) read()
        }
    }

    private val queued = java.util.concurrent.ConcurrentLinkedQueue<Asked>()

    fun hurry(id: String, key: String) {
        queued.filter { it.id == id && it.key == key && it.waiting }.forEach(::atFront)
    }

    private val shownFirst = app.olauncher.helper.GoesFirst()

    private const val GIVE_WAY_MS = 3_000L

    private fun atFront(task: Runnable) = frontLoader.execute(shownFirst.ahead(task))

    private val early = ThreadLocal<((List<DataRow>) -> Unit)?>()

    val takesEarly: Boolean get() = early.get() != null

    fun soFar(rows: List<DataRow>) {
        early.get()?.invoke(rows)
        early.remove()
    }

    fun load(context: Context, id: String, key: String, first: Boolean = false, soFar: ((List<DataRow>) -> Unit)? = null, done: (List<DataRow>) -> Unit) {
        val app = context.applicationContext
        val source = sources[id] ?: return done(emptyList())
        val executor = if (live(id, key) != null) liveLoader else if (source.loadsWhenShown(key)) shownLoader else if (first) frontLoader else loader
        val asked = System.nanoTime()
        lateinit var task: Asked
        task = Asked(id, key) {
            queued.remove(task)
            val waited = (System.nanoTime() - asked) / 1_000_000
            val took = Took("list $id waited $waited ms, read")
            if (soFar != null && cache[id to key] == null) early.set { rows -> main.post { soFar(rows) } }
            val began = android.os.SystemClock.elapsedRealtime()
            val rows = runCatching { source.load(app.inAppTheme(), key) }.getOrElse {
                android.util.Log.w("DataLists", "Couldn't load $id/$key", it)
                // Said on the page, not an empty list that looks like no data
                if (Lists.on(app)) ListRows.failed(app, cache[id to key].orEmpty()) { page -> page.reload() }
                else listOf(DataRow("loadFailed", app.getString(R.string.list_load_failed, it.toString().take(120)), section = true, wrap = true))
            }
            early.remove()
            took.log()
            keep(id, key, rows, began)
            main.post { done(rows) }
        }
        when {
            executor === frontLoader -> atFront(task)
            executor === loader -> {
                queued.add(task)
                loader.execute {
                    shownFirst.giveWay(GIVE_WAY_MS)
                    task.run()
                }
            }
            else -> executor.execute(task)
        }
    }
}

/**
 * The nav graph's `dataListFragment`: a data list ([DataLists]) and its siblings side by side, swiped
 * between like the stat pages, the neighbours built and loaded already. Its [DataLists.KEY] argument
 * follows the list shown, so [Nav.open] finds it.
 */
class DataListFragment : Fragment(), PageHost {

    private var pager: ViewPager2? = null

    override val scrolls = HashMap<String, Int>()

    private val fromHome get() = (arguments?.getInt(SwipeTargets.SWIPE_BACK) ?: 0) != 0

    /** The sibling shown now, and the one swiped from to reach it (null: opened straight onto it) */
    private var shown: String? = null
    internal var cameFrom: String? = null
        private set

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val args = arguments ?: Bundle().also { arguments = it }
        val id = args.getString(DataLists.SOURCE).orEmpty()
        val key = args.getString(DataLists.KEY).orEmpty()
        val source = DataLists.source(id)
        val parent = if (id == DataLists.FOLDER) app.olauncher.helper.FolderPaths.parent(key)?.let { ProjectFolders.route(context, it) } else null
        val keys = if (fromHome) listOf(key) else source?.siblings?.invoke(context, key)?.takeIf { key in it }
            ?.let { all -> RowGate.siblings(context, parent, all, key) { k -> DataLists.route(context, id, k) } } ?: listOf(key)
        return ViewPager2(context).apply {
            catchQuickSwipes()
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            neighboursAfterFirstFrame()
            isUserInputEnabled = !fromHome
            // Tied to the view: when this page goes under another its pages are removed, not left running unseen
            adapter = object : FragmentStateAdapter(childFragmentManager, viewLifecycleOwner.lifecycle) {
                override fun getItemCount() = keys.size
                override fun createFragment(position: Int): Fragment =
                    (if (id == DataLists.FOLDER) ProjectFolders.customPage(keys[position]) else null) ?: DataListPageFragment.of(id, keys[position])
            }
            (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
            setCurrentItem(keys.indexOf(key).coerceAtLeast(0), false)
            shown = key
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    val now = keys.getOrNull(position) ?: return
                    if (now != shown) {
                        val target = Bundle(arguments ?: Bundle()).apply { putString(DataLists.KEY, now) }
                        T3Gate.lockedPage(context, R.id.dataListFragment, target)?.let { state ->
                            val back = keys.indexOf(shown).takeIf { it >= 0 } ?: return@let
                            post { setCurrentItem(back, true) }
                            T3Gate.showBlock(context, state)
                            return
                        }
                        if (RowGate.refusesSwipe(context, parent, R.id.dataListFragment, target)) {
                            keys.indexOf(shown).takeIf { it >= 0 }?.let { back -> post { setCurrentItem(back, true) } }
                            return
                        }
                    }
                    arguments?.putString(DataLists.KEY, now)
                    if (now != shown) {
                        cameFrom = shown
                        shown = now
                    }
                }
            })
            pager = this
        }
    }

    /** Swipes to sibling [key] (a page sending you to a neighbour); false when it isn't one */
    internal fun show(key: String): Boolean {
        val pager = pager ?: return false
        val keys = arguments?.getString(DataLists.SOURCE)?.let { DataLists.source(it) }?.siblings?.invoke(requireContext(), key) ?: return false
        val i = keys.indexOf(key).takeIf { it >= 0 && it < (pager.adapter?.itemCount ?: 0) } ?: return false
        pager.setCurrentItem(i, true)
        return true
    }

    override fun lock(on: Boolean) {
        pager?.isUserInputEnabled = !on && !fromHome
    }

    override fun onDestroyView() {
        // The pages go with the view; the next view makes them again (the key argument keeps the one shown).
        // Left in place, each return here added another copy, resumed with this page though nothing showed it.
        pager?.adapter = null
        pager = null
        val pages = childFragmentManager.fragments
        if (pages.isNotEmpty()) childFragmentManager.beginTransaction().apply { pages.forEach { remove(it) } }.commitNowAllowingStateLoss()
        super.onDestroyView()
    }
}

/**
 * One data list in a [DataListFragment]: the standard list page, its rows loaded off the main thread.
 * Drawn in order: the search box (when the list is [DataLists.Source.searchable] and [ListSearch]
 * says so), the source's pinned action rows, then the rows. A hand-ordered list (a folder, with
 * [DataLists.Source.arrangeName]) can be hold-dragged and its rows hidden; a data list keeps its
 * order and holding a row gives its options.
 */
class DataListPageFragment : ListPageFragment() {

    companion object {
        fun of(source: String, key: String) = DataListPageFragment().apply {
            arguments = bundleOf(DataLists.SOURCE to source, DataLists.KEY to key)
        }

        private const val POSTPONED_MS = 1_000L
    }

    internal val sourceId get() = arguments?.getString(DataLists.SOURCE).orEmpty()
    internal val key get() = arguments?.getString(DataLists.KEY).orEmpty()
    private val source get() = DataLists.source(sourceId)

    override val title: String get() = source?.title?.invoke(requireContext(), key).orEmpty()
    override val titleIcon: String get() = source?.icon?.invoke(requireContext(), key) ?: StatIcons.DIAMOND
    override val titleIconColor: Int? get() = source?.iconColor?.invoke(requireContext(), key)
    override val headerAction: ListAction? get() = source?.headerAction?.invoke(requireContext(), key)
    override val parentRoute: NavRoute? get() = source?.parent?.invoke(this, key) ?: below() ?: Routes.home()

    private fun below(): NavRoute? = runCatching {
        androidx.navigation.fragment.NavHostFragment.findNavController(this).previousBackStackEntry
            ?.let { NavRoute(it.destination.id, it.arguments ?: Bundle()) }
    }.getOrNull()
    override val arrangeName: String? get() = source?.arrangeName?.invoke(key)

    /** The source's settings, else (a list that can search) Settings › Lists › this list */
    override val settingsRoute: NavRoute?
        get() = source?.settings?.invoke(this, key) ?: searchId.takeIf { searchable }?.let { Routes.itemSettings(this, SettingsFragment.LISTS, it) }

    private val searchable get() = source?.searchable?.invoke(key) == true
    private val searchId get() = source?.searchId?.invoke(key) ?: DataLists.searchId(sourceId, key)

    private var rowsLoaded: List<DataRow>? = null
    private var drawn: List<DataRow>? = null
    private var headDrawn: List<Any?> = emptyList()
    private val shownRows = LinkedHashMap<String, DrawnRow>()
    private val opened = System.nanoTime()
    private var told = false
    internal var loading = false
        private set
    private var reading = false
    private var failing = false
    private val live get() = DataLists.live(sourceId, key)
    private val inPlace get() = live != null || folderRows
    private val folderRows get() = sourceId == DataLists.FOLDER && arrangeName != null
    private var readAgain = false
    private var pressed: DataRow? = null
    private var actionsDrawn: List<Pair<String, Boolean>> = emptyList()
    private val timer = Handler(Looper.getMainLooper())
    private val tick = Runnable { if (isResumed) load(quiet = true) }
    private val rowViews = HashMap<String, ViewGroup>()
    private val statusViews = mutableListOf<Pair<ListAction, ViewGroup>>()
    internal val loadedTime get() = DataLists.loadedTime(sourceId, key)
    private val items by lazy {
        holdList<String>(
            onRemove = { picked -> source?.deletes?.invoke(this, picked) },
            removeLabel = source?.deleteLabel ?: R.string.action_delete,
        )
    }
    private val dragged: HoldList<String> = holdList(onReorder = { keys ->
        val context = context ?: return@holdList
        movedKey?.let { source?.moved?.invoke(context, key, keys, it) }?.let { return@holdList showMoved(it) }
        source?.reorder?.invoke(context.applicationContext, key, keys)
        val rows = rowsLoaded.orEmpty()
        val byKey = rows.associateBy { it.key }
        val moved = keys.filter { it in byKey }.iterator()
        val keySet = keys.toSet()
        rowsLoaded = rows.map { r -> if (r.key in keySet && moved.hasNext()) byKey.getValue(moved.next()) else r }
    })
    private var attached: HoldList<String>? = null
    private val movedKey: String? get() = dragged.lastMoved

    internal fun showMoved(rows: List<DataRow>) {
        rowsLoaded = rows
        view?.post { if (view != null) rebuild() }
    }

    private val arranged = holdList<String>(
        onReorder = { shown -> saveOrder(shown, rowsLoaded.orEmpty().filter { !it.pinned }.map { it.key }) },
        onRemove = { picked -> hideItems(picked) },
        removeLabel = R.string.hide,
    )

    private var asked: ((Context) -> Unit)? = null
    private val permission = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        val then = asked
        asked = null
        val app = context?.applicationContext
        if (granted && app != null) then?.invoke(app)
        if (view != null) reload()
    }

    internal fun ask(name: String, granted: (Context) -> Unit = {}) {
        asked = granted
        permission.launch(name)
    }

    /** What's typed in the search box; kept while the page is rebuilt, and per list while the app runs */
    private var query: String
        get() = DataLists.queries[searchId].orEmpty()
        set(value) {
            if (value.isEmpty()) DataLists.queries.remove(searchId) else DataLists.queries[searchId] = value
        }
    private var searchBox: SearchBox? = null
    private var body: LinearLayout? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        rowsLoaded = source?.kept?.invoke(requireContext(), key) ?: DataLists.cached(sourceId, key)
        if (!loadsWhenShown) reload()
    }

    private val loadsWhenShown get() = source?.loadsWhenShown?.invoke(key) == true

    override fun onResume() {
        super.onResume()
        DataLists.hurry(sourceId, key)
        buildRows()
        if (loadsWhenShown && (rowsLoaded == null || !DataLists.fresh(sourceId, key))) load(quiet = live != null && rowsLoaded != null)
        source?.shown?.invoke(this, key)
        schedule()
        leaveIfGone()
    }

    private fun leaveIfGone() {
        val gone = source?.gone ?: return
        view?.post {
            val context = context ?: return@post
            if (!isResumed || !gone(context, key)) return@post
            androidx.navigation.fragment.NavHostFragment.findNavController(this).popBackStack()
        }
    }

    override fun onPause() {
        timer.removeCallbacks(tick)
        super.onPause()
    }

    private fun schedule() {
        timer.removeCallbacks(tick)
        val live = live ?: return
        val context = context ?: return
        if (!isResumed || reading) return
        val saving = context.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true
        LiveList.waitMs(live.seconds(context), saving, failing)?.let { timer.postDelayed(tick, it) }
    }

    override fun onStart() {
        super.onStart()
        DataLists.started(this, true)
    }

    override fun onStop() {
        DataLists.started(this, false)
        super.onStop()
    }

    override fun onDestroyView() {
        searchBox = null
        body = null
        rowViews.clear()
        statusViews.clear()
        steps.clear()
        rowSpots.clear()
        shownRows.clear()
        drawn = null
        super.onDestroyView()
    }

    override fun reload() {
        if (loadsWhenShown && !isResumed) return
        if (reading && live == null) readAgain = true
        load()
    }

    internal fun dataChanged() {
        if (live == null) {
            if (reading) readAgain = true else if (folderRows) load(quiet = true) else reload()
        }
        else if (isResumed && (failing || !DataLists.fresh(sourceId, key))) load(quiet = true)
    }

    private fun load(quiet: Boolean = false) {
        if (reading) {
            if (!quiet && !loading) {
                loading = true
                showStatus()
            }
            return
        }
        reading = true
        loading = !quiet
        timer.removeCallbacks(tick)
        if (loading) showStatus()
        waiting(!quiet)
        DataLists.load(requireContext(), sourceId, key, first = !beside, soFar = ::showSoFar) { rows ->
            val asked = loading
            reading = false
            loading = false
            waiting(false)
            failing = live?.failed?.invoke(rows) == true
            leaveIfGone()
            val before = rowsLoaded
            val same = if (!inPlace || failing || before == null || rowViews.isEmpty() || folderRows && actionsLook() != actionsDrawn) null
                else LiveList.merge(before, rows, blanks = folderRows)
            var postponed = false
            partial = false
            run decide@{ when {
                view == null -> rowsLoaded = rows
                before != null && before === drawn && head() == headDrawn && actionsLook() == actionsDrawn && RowSame.look(before)?.equals(RowSame.look(rows)) == true -> {
                    rowsLoaded = rows
                    drawn = rows
                    showStatus()
                }
                same != null -> {
                    rowsLoaded = same
                    showValues(same)
                    showStatus()
                }
                (inPlace && !asked || holdFor(false) === dragged) && (dragged.busy || arranged.busy || items.busy || HoldRow.isOpen()) -> postponed = live == null
                else -> {
                    if (before != null && before === drawn && changeRows(rows)) {
                        showStatus()
                        return@decide
                    }
                    rowsLoaded = rows
                    val typing = searchBox?.input?.hasFocus() == true
                    rebuild()
                    if (typing) searchBox?.input?.requestFocus()
                }
            } }
            schedule()
            if (readAgain) {
                readAgain = false
                if (view != null) load(quiet = true)
            } else if (postponed) timer.postDelayed(tick, POSTPONED_MS)
        }
    }

    private fun showSoFar(rows: List<DataRow>) {
        if (view == null || !reading || rowsLoaded != null) return
        partial = true
        rowsLoaded = rows
        rebuild()
        waiting(true)
    }

    private fun head(): List<Any?> = listOf(title, titleIcon, titleIconColor, headerAction?.label)

    private fun tell(from: Long) {
        if (told || !app.olauncher.BuildConfig.DEBUG) return
        told = true
        val now = System.nanoTime()
        android.util.Log.d("Took", "list $sourceId first rows drawn in ${(now - from) / 1_000_000} ms, ${(now - opened) / 1_000_000} ms after opening")
    }

    private fun actionsLook() = source?.actions?.invoke(requireContext(), key).orEmpty().map { it.label to it.locked }

    private fun setText(row: ViewGroup, child: Int, text: String) {
        (row.getChildAt(child) as? TextView)?.let { if (it.text.toString() != text) it.text = text }
    }

    private fun showValues(rows: List<DataRow>) = rows.forEach { r ->
        val view = rowViews[r.key] ?: return@forEach
        val context = requireContext()
        setText(view, 1, RowLooks.shown(context, thingOf(r), r.name))
        if (view.getTag(R.id.lockedRow) != null) return@forEach
        val value = r.value?.let { RowLooks.shown(context, r.valueThing, it) }
        if (folderRows) setText(view, 2, value.orEmpty()) else value?.let { setText(view, 2, it) }
    }

    private fun routeOf(r: DataRow): NavRoute? = if (!Lists.on(requireContext())) null
        else r.open ?: r.page?.let { DataLists.rowRoute(sourceId, key, r) } ?: r.lock?.let { l -> runCatching { l(this) }.getOrNull() }

    private fun thingOf(r: DataRow, route: NavRoute? = routeOf(r)): RowThing? = when {
        r.pinned || r.section || !Lists.on(requireContext()) -> null
        r.thing != null -> r.thing
        sourceId == DataLists.FOLDER -> RowLooks.folder("$key/${r.key}")
        route != null -> RowLooks.thing(requireContext(), route)
        else -> RowLooks.plain(this, r.key)
    }

    private fun searched(r: DataRow): String = (r.searchText ?: r.name).let { text ->
        val name = RowLooks.shown(requireContext(), thingOf(r), r.name)
        if (name == r.name) text else "$text $name"
    }

    private fun showStatus() = statusViews.forEach { (action, view) ->
        val (label, value) = action.status?.invoke(this) ?: return@forEach
        setText(view, 1, label)
        setText(view, 2, value.orEmpty())
    }

    private fun searches(rows: List<DataRow>): Boolean = source?.searchAlways?.invoke(key) == true || searchable &&
        ListSearch.shows(ListSearch.mode(requireContext(), searchId), ListSearch.autoOn(requireContext()), rows.count { !it.section })

    override fun render() {
        val context = requireContext()
        val rows = rowsLoaded ?: return
        val from = System.nanoTime()
        drawn = rows
        headDrawn = head()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val color = titleIconColor ?: ink
        if (searches(rows)) {
            val box = searchBox ?: SearchBox(context, getString(R.string.search_hint), color, onText = { text ->
                if (text != query) {
                    query = text
                    body?.let { drawRows(it) }
                }
            }).also { it.setText(query); searchBox = it }
            (box.parent as? ViewGroup)?.removeView(box)
            this.rows.addView(box)
        } else {
            searchBox = null
            query = ""
        }
        statusViews.clear()
        val pinned = source?.actions?.invoke(context, key).orEmpty()
        actionsDrawn = pinned.map { it.label to it.locked }
        pinned.forEach { action ->
            val status = action.status?.invoke(this)
            val view = row(status?.first ?: action.label, action.icon, color, status?.let { it.second.orEmpty() }, faded = true, locked = action.locked) { action.onTap(this) }
            if (status != null) (view as? ViewGroup)?.let { statusViews.add(action to it) }
            this.rows.addView(view)
        }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        this.rows.addView(list)
        body = list
        drawRows(list)
        tell(from)
    }

    private fun drawRows(list: LinearLayout) {
        val context = requireContext()
        val all = rowsLoaded ?: return
        list.removeAllViews()
        rowViews.clear()
        rowSpots.clear()
        shownRows.clear()
        steps.clear()
        val customResults = if (query.isNotBlank()) source?.searchRows?.invoke(context, key, query) else null
        val customSearch = customResults != null
        val hand = arrangeName != null && !customSearch
        val hold = holdFor(customSearch)
        hold.attach(list, scroll)
        attached = hold
        val rows = customResults ?: ListSearch.filter(inOrder(all, hand), query, { it.section }) { if (query.isBlank()) it.searchText ?: it.name else searched(it) }
        if (rows.isEmpty()) {
            list.addView(emptyRow(getString(if (query.isBlank()) source?.empty?.invoke(key) ?: R.string.list_empty else R.string.list_no_match)))
            return
        }
        inSections(rows).forEach { (r, section) -> steps.add {
            val row = rowView(r, section, hold, hand)
            list.addView(row)
            shownRows[r.key] = DrawnRow(row, look(r, section))
        } }
        buildRows()
    }

    private fun holdFor(customSearch: Boolean): HoldList<String> = when {
        arrangeName != null && !customSearch -> arranged
        !customSearch && source?.reorders?.invoke(key) == true && query.isBlank() -> dragged
        else -> items
    }

    private fun inOrder(all: List<DataRow>, hand: Boolean): List<DataRow> {
        val placed = if (hand) all.filter { it.pinned } + all.filter { !it.pinned }.associateBy { it.key }.let { byKey -> ordered(all.filter { !it.pinned }.map { it.key }).mapNotNull { byKey[it] } } else all
        return placed.sortedBy { if (it.status) 0 else if (it.part != null) 1 else 2 }
    }

    private fun inSections(rows: List<DataRow>): List<Pair<DataRow, String>> {
        var section = ""
        return rows.map { r ->
            if (r.section) section = r.key
            r to section
        }
    }

    private fun look(r: DataRow, section: String): Any? = RowSame.look(listOf(r))?.let { listOf(it, section) }

    private fun changeRows(rows: List<DataRow>): Boolean {
        val list = body ?: return false
        if (!Lists.on(requireContext()) || rows.isEmpty() || query.isNotBlank() || shownRows.isEmpty() && !steps.waits) return false
        if (head() != headDrawn || actionsLook() != actionsDrawn || searches(rows) != (searchBox != null)) return false
        if (dragged.busy || arranged.busy || items.busy || holdFor(false) !== attached) return false
        steps.finish()
        val hand = arrangeName != null
        val hold = holdFor(false)
        val read = inSections(inOrder(rows, hand))
        if (list.childCount != shownRows.size) return false
        val stay = RowPlan.stay(shownRows.mapValues { it.value.look }, read.map { (r, section) -> r.key to look(r, section) }) ?: return false
        if (read.isEmpty()) return false
        rowsLoaded = rows
        drawn = rows
        keepingPlace {
            val was = LinkedHashMap(shownRows)
            shownRows.clear()
            val spots = LinkedHashMap(rowSpots)
            rowSpots.clear()
            read.forEach { (r, section) ->
                val old = was[r.key]
                val timeline = r.part as? RowPart.Timeline
                val view = when {
                    old != null && r.key in stay -> old.view.also {
                        if (timeline != null) timeline.moments.forEach { m -> spots[m.row.key]?.let { spot -> rowSpots[m.row.key] = spot } } else rowSpots[r.key] = it
                    }
                    old != null && timeline != null && changeTimeline(old.view, r.key, timeline) -> old.view
                    else -> rowView(r, section, hold, hand)
                }
                shownRows[r.key] = DrawnRow(view, look(r, section))
            }
            RowPlan.place(list, shownRows.values.map { it.view })
            steps.finish()
        }
        return true
    }

    private fun rowView(r: DataRow, section: String, hold: HoldList<String>, hand: Boolean): View {
        val context = requireContext()
        r.part?.let { return partView(r.key, it) }
        if (r.section && !r.wrap) return heading(r.name, r.filled)
        if (r.section) return TextView(context, null, 0, R.style.TextSmall).apply {
            text = r.name
            textSize = Style.TEXT_SMALL
            setTextColor(context.getColorFromAttr(R.attr.primaryColor))
            alpha = 0.6f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(24.dpToPx(), 18.dpToPx(), 24.dpToPx(), 4.dpToPx())
        }
        val row = dataRowView(r, blankValue = folderRows)
        rowSpots[r.key] = row
        if (inPlace) (row as? ViewGroup)?.let { rowViews[r.key] = it }
        if (r.status) {
            if (r.onTap != null) row.setOnClickListener { r.onTap.invoke(this) } else row.isClickable = false
            return row
        }
        val lists = Lists.on(context)
        val route = routeOf(r)
        val thing = thingOf(r, route)
        val tap: (() -> Unit)? = when {
            r.page != null && lists -> ({ Nav.open(this, DataLists.rowRoute(sourceId, key, r)) })
            r.open != null -> ({ Nav.open(this, r.open) })
            r.onTap != null -> ({ r.onTap.invoke(this) })
            else -> null
        }
        val actions = r.actions.map { a -> HoldList.Action(a.label, a.icon, a.id) { if (a.run(this)) reload() } }
        val group = if (r.fixed) "$section#fixed" else section
        if (hand) {
            hold.named(row, r.key, label = r.name, open = route, thing = thing, onTap = tap, group = group, movable = !r.fixed,
                onDown = { pressed = rowsLoaded?.firstOrNull { it.key == r.key } },
                onHintTap = if (folderRows) ({ pressed?.takeIf { it.key == r.key }?.hintTap?.invoke(this) ?: tap?.invoke() }) else r.hintTap?.let { h -> { h(this) } },
                actions = actions + HoldList.Action(getString(R.string.hide)) { hideItem(r.key) })
        } else {
            hold.named(row, r.key, label = r.name, open = route, thing = thing, actions = actions,
                selectable = lists && hold === items && source?.deletes != null && r.actions.any { it.label == getString(source?.deleteLabel ?: R.string.action_delete) },
                onHold = r.onHold?.let { h -> { h(this) } } ?: if (r.actions.isEmpty() && route == null && thing == null) ({}) else null,
                onTap = tap, onHintTap = r.hintTap?.let { h -> { h(this) } }, onIconTap = r.iconTap?.let { h -> { h(this) } },
                group = group, movable = !r.fixed)
        }
        return row
    }
}
