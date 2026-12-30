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
import androidx.core.view.doOnPreDraw
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.Arrangement
import app.olauncher.helper.RowLocks
import app.olauncher.helper.SwipeTargets
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.inAppTheme

/**
 * The standard list page (the Stats list is one): a title header with the list's pixel icon (holding it
 * opens [settingsRoute]), then a row per thing — pixel icon, name, a value on the right ([row]) — that
 * can be held and dragged to move, held and let go for its menu (Hide, Delete, Select…), with
 * [HoldList]. Pulling down goes back; pulling up from the bottom opens [parentRoute] (Home when nothing
 * else fits).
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
 * then add it to a project's folders ([ProjectFolders.custom]).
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
        private const val FADE_AFTER_MS = 400L
        private const val FIRST_ROWS_MS = 60L
        private const val ROW_DP = 50

        /** Each list's last read ([load]), by [cacheKey], so it draws at once next time */
        private val cache = java.util.concurrent.ConcurrentHashMap<String, Any>()

        /** One thread reads every list's data, in turn */
        private val worker: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor()
        private val main = android.os.Handler(android.os.Looper.getMainLooper())

        private val readAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

        internal fun readAt(page: ListPageFragment): Long? = readAt[page.cacheKey]

        internal fun readAhead(context: android.content.Context, page: ListPageFragment) {
            val key = page.cacheKey
            val began = android.os.SystemClock.elapsedRealtime()
            val data = page.load(context.inAppTheme()) ?: return
            app.olauncher.helper.OnPhone.goOn()
            if (app.olauncher.helper.OnPhone.short) return
            if (!app.olauncher.helper.AheadRules.keeps(readAt[key], began)) return
            cache[key] = data
            readAt[key] = android.os.SystemClock.elapsedRealtime()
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

    internal open val parentRoute: NavRoute? get() = folderPath?.let { ProjectFolders.parentRoute(this, it) } ?: Routes.home()

    private val pager get() = parentFragment as? PageHost

    private val folderPath: String?
        get() = arguments?.getString(DataLists.KEY)?.takeIf { parentFragment?.arguments?.getString(DataLists.SOURCE) == DataLists.FOLDER }

    /** Whether the rows' data is read by [load] off the main thread (see the class's notes) */
    internal open val loadsOffMain: Boolean = false

    internal open val drawsAfterTouch: Boolean = false

    /** Reads what the rows show, off the main thread, when [loadsOffMain]; compared with equals, so a data class */
    internal open fun load(context: android.content.Context): Any? = null

    /** What [load] read last (kept from an earlier visit until a fresh read is in); null before any */
    internal var loaded: Any? = null
        private set

    /** The [Arrangement] name the rows' order and hidden ones are kept under ([ordered], [saveOrder], [hideItem]) */
    internal open val arrangeName: String? = null

    /** Adds the rows to [rows]; it's emptied before each call */
    internal abstract fun render()

    internal open val bottomRoom: Int = 48

    internal open val scrollKey: String? get() = arguments?.getString(DataLists.KEY)

    private val partStates = HashMap<String, PartState>()

    internal fun partState(key: String): PartState = partStates.getOrPut(key) { PartState(holdList()) }

    internal open fun periodSlot(key: String): FrameLayout? = null

    internal open fun over(page: FrameLayout) {}

    internal open fun ownHeader(): View? = null

    internal val steps = app.olauncher.helper.RowSteps({ step -> main.post(step) })
    internal val rowSpots = LinkedHashMap<String, View>()
    internal var partial = false

    internal val beside: Boolean
        get() {
            val around = (parentFragment as? PageHost)?.let { parentFragment?.arguments } ?: return false
            val shown = around.getString(DataLists.KEY) ?: around.getString(DayFragment.DATE) ?: return false
            return shown != arguments?.getString(DataLists.KEY)
        }

    internal fun buildRows() {
        val back = scrollPending && keptScroll > 0 || (_scroll?.scrollY ?: 0) > 0
        steps.upTo(if (beside) 0 else rowsWanted(), if (back) Long.MAX_VALUE else FIRST_ROWS_MS)
    }

    private fun rowsWanted(): Int {
        val at = maxOf(_scroll?.scrollY ?: 0, if (scrollPending) keptScroll else 0)
        return (at + resources.displayMetrics.heightPixels) / ROW_DP.dpToPx()
    }

    private fun topIn(content: View, of: View): Int {
        var top = 0
        var at: View? = of
        while (at != null && at !== content) {
            top += at.top
            at = at.parent as? View
        }
        return top
    }

    internal fun keepingPlace(change: () -> Unit) {
        val scroll = _scroll ?: return change()
        val content = scroll.getChildAt(0)
        val kept = if (scroll.scrollY <= 0) null else rowSpots.entries.firstOrNull { (_, v) -> topIn(content, v) + v.height > scroll.scrollY }
            ?.let { it.key to topIn(content, it.value) - scroll.scrollY }
        change()
        if (kept == null) return
        steps.finish()
        val spot = rowSpots[kept.first] ?: return
        scroll.doOnPreDraw {
            val to = topIn(content, spot) - kept.second
            if (to != scroll.scrollY) scroll.scrollTo(0, to)
        }
    }

    private val fade = Runnable {
        if (_rows != null && isWaiting && _rows!!.childCount > 0) {
            if (!partial) _rows!!.alpha = 0.4f
            mark?.visibility = View.VISIBLE
        }
    }
    private var isWaiting = false
    private var mark: View? = null

    internal fun waiting(on: Boolean) {
        val list = _rows ?: return
        if (on && !app.olauncher.helper.Lists.on(list.context)) return
        isWaiting = on
        main.removeCallbacks(fade)
        if (on) main.postDelayed(fade, FADE_AFTER_MS) else {
            list.alpha = 1f
            mark?.visibility = View.GONE
        }
    }

    private val lockTick = Runnable {
        if (view != null && isResumed) {
            if (!HoldRow.isOpen() && holdLists.none { it.busy }) redrawLocks()
            tickLocks()
        }
    }

    internal open fun redrawLocks() = draw()

    private fun tickLocks() {
        main.removeCallbacks(lockTick)
        val context = context ?: return
        RowGate.nextChange(context)?.let { main.postDelayed(lockTick, it) }
    }

    private val lockStarted: (String) -> Unit = { tickLocks() }

    override fun onResume() {
        super.onResume()
        RowLocks.listen(lockStarted)
        tickLocks()
    }

    private var _rows: LinearLayout? = null
    private var _scroll: ScrollView? = null
    private var _pull: PullDismissLayout? = null
    private var header: View? = null

    /** The list the rows go in, and the scroll view around it (for a [HoldList]) */
    internal val rows: LinearLayout get() = _rows!!
    internal val scroll: ScrollView get() = _scroll!!

    private val holdLists = mutableListOf<HoldList<*>>()

    /** A [HoldList] for the page's rows, ended when the page pauses; while selecting, swipes and pulls are locked */
    internal fun <K : Any> holdList(onReorder: ((List<K>) -> Unit)? = null, onRemove: ((Set<K>) -> Unit)? = null, tapOpensMenu: Boolean = false,
                                    removeLabel: Int = R.string.remove): HoldList<K> =
        HoldList(onReorder, onRemove, tapOpensMenu, removeLabel).also { list ->
            list.page = this
            list.onSelecting = { on -> selectLock(on) }
            holdLists.add(list)
        }

    /** While a list is in select mode nothing else moves the page */
    private fun selectLock(on: Boolean) {
        _pull?.locked = on
        pager?.lock(on)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        _rows = list
        val slot = FrameLayout(context)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 48.dpToPx(), 0, bottomRoom.dpToPx())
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
            over(this)
        }
        return PullDismissLayout(context).apply {
            addView(page)
            _pull = this
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            if (drawsAfterTouch) onTouching = { on -> if (on) redraws.touched() else if (redraws.letGo()) main.post { draw() } }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _pull?.pullUpTo(this) { parentRoute }
        _pull?.sideDismiss = (parentFragment.takeIf { it is PageHost } ?: this).arguments?.getInt(SwipeTargets.SWIPE_BACK) ?: 0
        scrollKey?.let { key -> pager?.scrolls?.get(key) }?.let {
            keptScroll = it
            cameBack = true
        }
        scrollPending = true
    }

    /** Where the list was scrolled to when its view went (into a page), to come back to */
    private var keptScroll = 0
    private var scrollPending = false

    internal var cameBack = false
        private set

    internal fun forgetScroll() {
        keptScroll = 0
    }

    /** Drawn on start, so a list beside the one shown is ready before it's swiped to */
    override fun onStart() {
        super.onStart()
        app.olauncher.helper.RowNames.listen(renamed)
        if (loadsOffMain && loaded == null) loaded = cache[cacheKey]
        draw()
        if (scrollPending && (!loadsOffMain || loaded != null)) {
            scrollPending = false
            scroll.restoreScroll(keptScroll)
        }
        if (loadsOffMain) reload()
    }

    private val cacheKey: String
        get() = javaClass.name + "?" + (arguments?.let { a ->
            @Suppress("DEPRECATION") a.keySet().filter { it != SwipeTargets.SWIPE_BACK && it != Routes.FOCUS }.sorted().joinToString("&") { "$it=${a.get(it)}" }
        }.orEmpty())

    /** Which read is the latest: an older one finishing late is dropped */
    private var reads = 0

    internal open fun reload() = read(quiet = false)

    internal fun reloadQuietly() = read(quiet = true)

    internal open fun showValues(): Boolean = false

    private fun read(quiet: Boolean) {
        val context = context?.applicationContext ?: return
        val key = cacheKey
        val asked = ++reads
        if (loaded != null && !quiet) waiting(true)
        worker.execute {
            val data = runCatching { load(context.inAppTheme()) }.getOrNull() ?: return@execute main.post { if (asked == reads) waiting(false) }.let {}
            readAt[key] = android.os.SystemClock.elapsedRealtime()
            main.post {
                if (asked != reads || _rows == null) return@post
                waiting(false)
                cache[key] = data
                if (data != loaded) {
                    val before = loaded
                    loaded = data
                    if (before == null || !showValues()) draw()
                    if (scrollPending) {
                        scrollPending = false
                        _scroll?.restoreScroll(keptScroll)
                    }
                }
                wasRead()
            }
        }
    }

    internal open fun wasRead() {}

    private val renamed: () -> Unit = { if (view != null) redrawLocks() }

    override fun onStop() {
        app.olauncher.helper.RowNames.unlisten(renamed)
        super.onStop()
    }

    override fun onPause() {
        holdLists.forEach { it.end() }
        RowLocks.unlisten(lockStarted)
        main.removeCallbacks(lockTick)
        super.onPause()
    }

    override fun onDestroyView() {
        if (!scrollPending) _scroll?.let { keptScroll = it.scrollY }
        scrollKey?.let { pager?.scrolls?.put(it, keptScroll) }
        redraws.forget()
        main.removeCallbacks(fade)
        mark = null
        _rows = null
        _scroll = null
        _pull = null
        header = null
        super.onDestroyView()
    }

    internal open fun rebuild() {
        draw()
        if (loadsOffMain && _rows != null) reload()
    }

    /** Draws the header and the rows from what's read now */
    private val redraws = app.olauncher.helper.RedrawGate()

    private fun draw() {
        if (_rows == null || !redraws.draws()) return
        if (redraws.draw(::redraw)) main.post { draw() }
    }

    private fun redraw() {
        val list = _rows ?: return
        (header as? FrameLayout)?.let { slot ->
            slot.removeAllViews()
            slot.addView(ownHeader() ?: titleHeader())
        }
        list.removeAllViews()
        render()
    }

    /** The list's icon and name, held for its settings */
    private fun titleHeader(): View {
        val context = requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val own = title
        val look = RowLooks.page(this)
        val named = look?.name ?: own
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24.dpToPx(), 4.dpToPx(), 24.dpToPx(), 4.dpToPx())
            addView(View(context).apply { background = StatIcons.drawable(look?.grid ?: titleIcon, titleIconColor ?: ink, 24.dpToPx()) },
                LinearLayout.LayoutParams(24.dpToPx(), 24.dpToPx()).apply { marginEnd = 14.dpToPx() })
            addView(TitleText(context, null, 0, R.style.TextLarge).apply {
                text = named
                textSize = Style.TEXT_LARGE
                least = app.olauncher.helper.TitleFit.ONE_SIZE
                setTextColor(ink)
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
            addView(View(context).apply {
                background = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_hold_refresh)
                alpha = 0.6f
                visibility = if (isWaiting && _rows?.alpha != 1f) View.VISIBLE else View.GONE
                contentDescription = getString(R.string.lists_loading)
                mark = this
            }, LinearLayout.LayoutParams(18.dpToPx(), 18.dpToPx()).apply { marginStart = 12.dpToPx() })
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
                contentDescription = named
                setOnLongClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    Nav.open(this@ListPageFragment, route)
                    true
                }
            }
        }
    }

    /** A row: [icon] in [color], [name], and [value] on the right; [faded] for the quieter ones (Settings, New) */
    internal fun row(name: String, icon: String, color: Int, value: String?, faded: Boolean = false, locked: Boolean = false,
                     bar: Float? = null, onTap: () -> Unit = {}): View =
        StatListFragment.statRow(requireContext(), name, icon, color, value, faded = faded, locked = locked, onTap = onTap)
            .also { v -> bar?.let { v.foreground = RowBar(it, color) } }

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
    internal fun hideItem(key: String) = hideItems(setOf(key))

    internal fun hideItems(keys: Set<String>) {
        hideRows(arrangeName ?: return, keys) { rebuild() }
    }
}
