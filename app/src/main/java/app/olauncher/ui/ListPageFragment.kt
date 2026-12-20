package app.olauncher.ui

import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.Arrangement
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr

/**
 * The standard list page (the Stats list is one): a title header with the list's pixel icon (holding it
 * opens [settingsRoute]), then a row per thing — pixel icon, name, a value on the right ([row]) — that
 * can be held and dragged to move, held and let go for its menu (Hide, Delete, Select…), with
 * [HoldList]. Pulling down goes back; pulling up from the bottom opens [parentRoute] (Home when nothing
 * else fits). Inside the [ListCarouselFragment] the carousel does the pulls and the swipes to the next list.
 *
 * The page is drawn when it starts, which the pages either side of the one shown in a pager reach too,
 * so a list swiped to is already there. A list whose rows need slow reading (files, purchases, visits)
 * does it off the main thread: set [loadsOffMain], read everything in [load] (no views, no fragment
 * state) and draw from [loaded] in [render]. What was read is kept per list while the app runs, so the
 * page draws at once with it next time, and again if the fresh read differs.
 *
 * To make one:
 * ```
 * class PlaceListFragment : ListPageFragment() {
 *     override val title get() = getString(R.string.places)
 *     override val titleIcon = StatIcons.HOME
 *     override val arrangeName = "list.places"          // order and hidden rows kept here
 *     override val settingsRoute get() = Routes.settings(this, SettingsFragment.PLACES)
 *     private val places = holdList<String>(onReorder = { saveOrder(it, allIds()) })
 *     override fun render() {
 *         places.attach(rows, scroll)
 *         ordered(allIds()).forEach { id ->
 *             val row = row(name(id), icon(id), color(id), lastVisit(id)) {}
 *             rows.addView(row)
 *             places.item(row, id, label = name(id), onTap = { Nav.open(this, R.id.placePageFragment, PlacePageFragment.args(id.toInt())) },
 *                 actions = listOf(HoldList.Action(getString(R.string.hide)) { hideItem(id) }))
 *         }
 *     }
 * }
 * ```
 * then add it to [ListPages] to swipe to it among the lists.
 *
 * Reading off the main thread (as [PlaceListFragment] does):
 * ```
 *     override val loadsOffMain = true
 *     private data class Data(val keys: List<String>, val names: Map<String, String>)
 *     override fun load(context: Context) = Data(ListSources.placeKeys(context), ...)
 *     override fun render() { val data = loaded as? Data ?: return; ... }
 * ```
 */
abstract class ListPageFragment : Fragment() {

    internal companion object {
        /** Each list's last read ([load]), by [cacheKey], so it draws at once next time */
        private val cache = java.util.concurrent.ConcurrentHashMap<String, Any>()

        /** One thread reads every list's data, in turn */
        private val worker: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor()
        private val main = android.os.Handler(android.os.Looper.getMainLooper())

        /** When the lists were last warmed ([warm]), so Home coming back often doesn't read them each time */
        @Volatile private var warmedAt = 0L

        /**
         * Reads [pages] (lists not yet shown, as the carousel makes them) into the cache off the main thread,
         * so swiping to them draws their rows at once. Called by Home when it's idle; at most every 20 s.
         */
        fun warm(context: android.content.Context, pages: List<ListPageFragment>) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (warmedAt != 0L && now - warmedAt < 20_000) return
            warmedAt = now
            val app = context.applicationContext
            pages.filter { it.loadsOffMain }.forEach { page ->
                val key = page.cacheKey
                worker.execute { runCatching { page.load(app) }.getOrNull()?.let { cache[key] = it } }
            }
        }
    }

    /** The header's title, and its icon (a [StatIcons] grid) in [titleIconColor] (the ink when null) */
    internal abstract val title: String
    internal abstract val titleIcon: String
    internal open val titleIconColor: Int? = null

    /** Small text at the header's right end (a wizard's "1 / 3"), if any */
    internal open val headerEnd: String? get() = null

    internal open val headerAction: ListAction? get() = null

    /** Where holding the title goes: the list's settings page */
    internal open val settingsRoute: NavRoute? get() = null

    /** For a list that is a settings page: the real page it's the settings of, where holding its title goes back to */
    internal open val pageRoute: NavRoute? get() = null

    /** Where pulling up from the bottom goes, when the page is on its own (in the carousel, the carousel's: Home) */
    internal open val parentRoute: NavRoute? get() = Routes.home()

    /** Whether the rows' data is read by [load] off the main thread (see the class's notes) */
    internal open val loadsOffMain: Boolean = false

    /** Reads what the rows show, off the main thread, when [loadsOffMain]; compared with equals, so a data class */
    internal open fun load(context: android.content.Context): Any? = null

    /** What [load] read last (kept from an earlier visit until a fresh read is in); null before any */
    internal var loaded: Any? = null
        private set

    /** The [Arrangement] name the rows' order and hidden ones are kept under ([ordered], [saveOrder], [hideItem]) */
    internal open val arrangeName: String? = null

    /** Adds the rows to [rows]; it's emptied before each call */
    internal abstract fun render()

    private var _rows: LinearLayout? = null
    private var _scroll: ScrollView? = null
    private var _pull: PullDismissLayout? = null
    private var header: View? = null

    /** The list the rows go in, and the scroll view around it (for a [HoldList]) */
    internal val rows: LinearLayout get() = _rows!!
    internal val scroll: ScrollView get() = _scroll!!

    /** Whether this page is one of the carousel's (which does the pulls and the side swipes) */
    internal val inCarousel get() = parentFragment is ListCarouselFragment

    private val holdLists = mutableListOf<HoldList<*>>()

    /** A [HoldList] for the page's rows, ended when the page pauses; while selecting, swipes and pulls are locked */
    internal fun <K : Any> holdList(onReorder: ((List<K>) -> Unit)? = null, onRemove: ((Set<K>) -> Unit)? = null, tapOpensMenu: Boolean = false,
                                    removeLabel: Int = R.string.remove): HoldList<K> =
        HoldList(onReorder, onRemove, tapOpensMenu, removeLabel).also { list ->
            list.onSelecting = { on -> selectLock(on) }
            holdLists.add(list)
        }

    /** While a list is in select mode nothing else moves the page */
    private fun selectLock(on: Boolean) {
        _pull?.locked = on
        (parentFragment as? ListCarouselFragment)?.lock(on)
        (parentFragment as? DataListFragment)?.lock(on)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        _rows = list
        val slot = FrameLayout(context)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 48.dpToPx(), 0, 48.dpToPx())
            addView(slot)
            addView(list)
        }
        header = slot
        val scroll = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        _scroll = scroll
        val page = FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            isFocusable = true
            addView(scroll)
        }
        return PullDismissLayout(context).apply {
            addView(page)
            _pull = this
            onDismiss = { if (isAdded) findNavController().popBackStack() }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // In the carousel, the carousel's own pull layout does it
        _pull?.pullDown = !inCarousel
        if (!inCarousel) _pull?.pullUpTo(this) { parentRoute }
        scrollPending = true
    }

    /** Where the list was scrolled to when its view went (into a page), to come back to */
    private var keptScroll = 0
    private var scrollPending = false

    /** Drawn on start, so a list beside the one shown is ready before it's swiped to */
    override fun onStart() {
        super.onStart()
        if (loadsOffMain && loaded == null) loaded = cache[cacheKey]
        draw()
        if (scrollPending && (!loadsOffMain || loaded != null)) {
            scrollPending = false
            scroll.restoreScroll(keptScroll)
        }
        if (loadsOffMain) reload()
    }

    /** What this list's last read is kept under: the kind of list and what it's of */
    private val cacheKey: String
        get() = javaClass.name + "?" + (arguments?.let { a -> @Suppress("DEPRECATION") a.keySet().sorted().joinToString("&") { "$it=${a.get(it)}" } }.orEmpty())

    /** Which read is the latest: an older one finishing late is dropped */
    private var reads = 0

    /** Reads the rows' data again off the main thread, and draws them again if it changed */
    private fun reload() {
        val context = context?.applicationContext ?: return
        val key = cacheKey
        val asked = ++reads
        worker.execute {
            val data = runCatching { load(context) }.getOrNull() ?: return@execute
            main.post {
                if (asked != reads || _rows == null) return@post
                cache[key] = data
                if (data == loaded) return@post
                loaded = data
                draw()
                if (scrollPending) {
                    scrollPending = false
                    _scroll?.restoreScroll(keptScroll)
                }
            }
        }
    }

    override fun onPause() {
        holdLists.forEach { it.end() }
        super.onPause()
    }

    override fun onDestroyView() {
        _scroll?.let { keptScroll = it.scrollY }
        _rows = null
        _scroll = null
        _pull = null
        header = null
        super.onDestroyView()
    }

    /** Draws the header and the rows again (and again once they're read afresh, for a list that [loadsOffMain] and changed) */
    internal fun rebuild() {
        draw()
        if (loadsOffMain && _rows != null) reload()
    }

    /** Draws the header and the rows from what's read now */
    private fun draw() {
        val list = _rows ?: return
        (header as? FrameLayout)?.let { slot ->
            slot.removeAllViews()
            slot.addView(titleHeader())
        }
        list.removeAllViews()
        render()
    }

    /** The list's icon and name, held for its settings */
    private fun titleHeader(): View {
        val context = requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24.dpToPx(), 4.dpToPx(), 24.dpToPx(), 4.dpToPx())
            addView(View(context).apply { background = StatIcons.drawable(titleIcon, titleIconColor ?: ink, 24.dpToPx()) },
                LinearLayout.LayoutParams(24.dpToPx(), 24.dpToPx()).apply { marginEnd = 14.dpToPx() })
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = title
                textSize = Style.TEXT_LARGE
                setTextColor(ink)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            headerEnd?.let { end ->
                addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = end
                    textSize = Style.TEXT_BODY
                    setTextColor(ink)
                    alpha = 0.6f
                    setPadding(12.dpToPx(), 0, 0, 0)
                })
            }
            headerAction?.let { action ->
                addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = action.label
                    textSize = Style.TEXT_BODY
                    setTextColor(titleIconColor ?: ink)
                    gravity = Gravity.CENTER
                    minHeight = 48.dpToPx()
                    setPadding(16.dpToPx(), 0, 0, 0)
                    isClickable = true
                    setOnClickListener { action.onTap(this@ListPageFragment) }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = -12.dpToPx()
                    bottomMargin = -12.dpToPx()
                })
            }
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 16.dpToPx()
            }
            (settingsRoute ?: pageRoute)?.let { route ->
                contentDescription = title
                setOnLongClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    Nav.open(this@ListPageFragment, route)
                    true
                }
            }
        }
    }

    /** A row: [icon] in [color], [name], and [value] on the right; [faded] for the quieter ones (Settings, New) */
    internal fun row(name: String, icon: String, color: Int, value: String?, faded: Boolean = false, locked: Boolean = false, onTap: () -> Unit = {}): View =
        StatListFragment.statRow(requireContext(), name, icon, color, value, faded = faded, locked = locked, onTap = onTap)

    // --- Order and hidden rows, by [arrangeName] ---

    /** [all] in the order dragged to, without the hidden ones */
    internal fun ordered(all: List<String>): List<String> = arrangeName?.let { Arrangement.shown(requireContext(), it, all) } ?: all

    /** Saves the order the rows were dragged to: [shown] (the rows' keys now), merged into [all] so hidden ones keep their places */
    internal fun saveOrder(shown: List<String>, all: List<String>) {
        val name = arrangeName ?: return
        val context = context ?: return
        val order = Arrangement.merge(Arrangement.order(context, name, all), shown)
        Arrangement.save(context, name, order, Arrangement.hidden(context, name))
    }

    /** Hides [key] from the list (its settings page shows it again) */
    internal fun hideItem(key: String) {
        val name = arrangeName ?: return
        val context = context ?: return
        Arrangement.setHidden(context, name, Arrangement.hidden(context, name) + key)
        if (view != null) rebuild()
    }
}
