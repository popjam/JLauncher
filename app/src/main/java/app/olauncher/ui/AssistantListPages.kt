package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.ListSearch
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.AssistantList
import app.olauncher.t3.AssistantListsData
import app.olauncher.t3.AssistantListsRules
import app.olauncher.t3.AssistantListsStore
import app.olauncher.t3.ListGroup
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Store
import app.olauncher.ui.t3ui.T3TextContext
import java.time.LocalDate

internal object AssistantListPages {

    const val LIST = "assistantList"
    const val ID = "assistantItem"

    const val FROM_BRAIN = "assistantBrain"
    private const val PAGE_MEMORY = "page"

    fun route(list: AssistantList): NavRoute = NavRoute(R.id.assistantListsFragment, bundleOf(LIST to list.wire), "")

    fun itemRoute(list: AssistantList, id: String): NavRoute = NavRoute(R.id.assistantItemFragment, bundleOf(LIST to list.wire, ID to id), "")

    fun alwaysRoute(): NavRoute = itemRoute(AssistantList.MEMORIES, PAGE_MEMORY).also { it.args.putBoolean(FROM_BRAIN, true) }

    fun settings(from: Fragment): NavRoute = Routes.itemSettings(from, SettingsFragment.PROJECTS, AssistantPageFragment.settingsPath())

    fun title(context: Context, list: AssistantList): String = context.getString(when (list) {
        AssistantList.MEMORIES -> R.string.al_memories
        AssistantList.CHANGES -> R.string.al_changes
        AssistantList.JOBS -> R.string.al_jobs
    })

    fun icon(list: AssistantList): String = when (list) {
        AssistantList.MEMORIES -> StatIcons.BOOK
        AssistantList.CHANGES -> UNDO
        AssistantList.JOBS -> FolderIcons.LIST
    }

    fun ids(data: AssistantListsData?, list: AssistantList): List<String> = when (list) {
        AssistantList.MEMORIES -> AssistantListsRules.memoryGroups(data?.memories.orEmpty()).flatMap { g -> g.items.map { it.id } }
        AssistantList.CHANGES -> data?.changes.orEmpty().map { it.id }
        AssistantList.JOBS -> AssistantListsRules.jobGroups(data?.jobs.orEmpty()).flatMap { g -> g.items.map { it.id } }
    }

    val BRAIN = listOf(
        "...XX.XX...",
        "..X..X..X..",
        ".XX..X..XX.",
        "X....X....X",
        "X.XX.X.XX.X",
        "X....X....X",
        "XXX..X..XXX",
        "X....X....X",
        ".X.X.X.X.X.",
        "..X..X..X..",
        "...XX.XX...",
    ).joinToString("\n")

    private val UNDO = listOf(
        "...........",
        "...X.......",
        "..XX.......",
        ".XXXXXXXX..",
        "..XX.....X.",
        "...X......X",
        "..........X",
        "..........X",
        ".........X.",
        "..XXXXXXX..",
        "...........",
    ).joinToString("\n")
}

internal class ClosedWatch(private val page: Fragment) {

    private val handler = Handler(Looper.getMainLooper())
    private var on = false
    private val listener: () -> Unit = { check() }
    private val tick = object : Runnable {
        override fun run() {
            if (!on) return
            check()
            handler.postDelayed(this, TICK_MS)
        }
    }

    fun start() {
        on = true
        T3AssistantStore.addListener(listener)
        handler.post(tick)
    }

    fun stop() {
        on = false
        T3AssistantStore.removeListener(listener)
        handler.removeCallbacks(tick)
    }

    private fun check() {
        val context = page.context ?: return
        if (!on || !page.isResumed || !T3Gate.listsShut(context)) return
        stop()
        if (page.findNavController().popBackStack()) T3Gate.refusesLists(context)
    }

    private companion object {
        const val TICK_MS = 1_000L
    }
}

class AssistantListsFragment : Fragment(), PageHost {

    private var pager: ViewPager2? = null
    private val watch = ClosedWatch(this)

    override val scrolls = HashMap<String, Int>()
    internal val queries = HashMap<AssistantList, String>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val args = arguments ?: Bundle().also { arguments = it }
        val opened = AssistantList.of(args.getString(AssistantListPages.LIST))
        val lists = RowGate.unlocked(context, AssistantList.entries, opened) { AssistantListPages.route(it) }
        args.putString(DataLists.KEY, opened.wire)
        return ViewPager2(context).apply {
            catchQuickSwipes()
            id = R.id.siblingPager
            isSaveEnabled = false
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            neighboursAfterFirstFrame(lists.size - 1)
            adapter = object : FragmentStateAdapter(childFragmentManager, viewLifecycleOwner.lifecycle) {
                override fun getItemCount() = lists.size
                override fun createFragment(position: Int): Fragment = AssistantListFragment.of(lists[position])
            }
            (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
            setCurrentItem(lists.indexOf(opened), false)
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    val list = lists.getOrNull(position) ?: return
                    val shown = AssistantList.of(arguments?.getString(AssistantListPages.LIST))
                    if (list != shown && RowGate.refuses(context, R.id.assistantListsFragment, AssistantListPages.route(list).args)) {
                        lists.indexOf(shown).takeIf { it >= 0 }?.let { back -> post { setCurrentItem(back, true) } }
                        return
                    }
                    arguments?.putString(AssistantListPages.LIST, list.wire)
                    arguments?.putString(DataLists.KEY, list.wire)
                }
            })
            pager = this
        }
    }

    override fun lock(on: Boolean) {
        pager?.isUserInputEnabled = !on
    }

    override fun onResume() {
        super.onResume()
        watch.start()
    }

    override fun onPause() {
        watch.stop()
        super.onPause()
    }

    override fun onDestroyView() {
        pager?.adapter = null
        pager = null
        val pages = childFragmentManager.fragments
        if (pages.isNotEmpty()) childFragmentManager.beginTransaction().apply { pages.forEach { remove(it) } }.commitNowAllowingStateLoss()
        super.onDestroyView()
    }
}

private class ShownRow(val id: String, val name: String, val value: String?)

class AssistantListFragment : ListPageFragment() {

    companion object {
        private const val REFRESH_MS = 30_000L

        fun of(list: AssistantList) = AssistantListFragment().apply {
            arguments = bundleOf(AssistantListPages.LIST to list.wire, DataLists.KEY to list.wire)
        }
    }

    private val t3Text = T3TextContext()

    override fun getContext(): Context? = super.getContext()?.let { t3Text.of(it) }

    private val list get() = AssistantList.of(arguments?.getString(AssistantListPages.LIST))

    override val title: String get() = AssistantListPages.title(requireContext(), list)
    override val titleIcon: String get() = AssistantListPages.icon(list)
    override val titleIconColor: Int get() = ProjectRegistry.T3_AMBER
    override val settingsRoute: NavRoute get() = AssistantListPages.settings(this)
    override val parentRoute: NavRoute get() = ProjectFolders.route(requireContext(), AssistantMenu.BRAIN)
    override val scrollKey: String get() = list.wire

    private val items by lazy { holdList<String>() }
    private val handler = Handler(Looper.getMainLooper())
    private var drawn: List<Any?>? = null
    private var query: String
        get() = (parentFragment as? AssistantListsFragment)?.queries?.get(list).orEmpty()
        set(value) { (parentFragment as? AssistantListsFragment)?.queries?.put(list, value) }
    private var searchBox: SearchBox? = null
    private var body: LinearLayout? = null

    private val changed: () -> Unit = { if (view != null && look() != drawn && !items.busy && !HoldRow.isOpen()) rebuild() }
    private val tick = object : Runnable {
        override fun run() {
            val context = context ?: return
            if (!isResumed) return
            AssistantListsStore.refreshSoon(context)
            handler.postDelayed(this, REFRESH_MS)
        }
    }

    override fun onStart() {
        AssistantListsStore.addListener(changed)
        super.onStart()
    }

    override fun onStop() {
        AssistantListsStore.removeListener(changed)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        buildRows()
        handler.post(tick)
        if (look() != drawn) rebuild()
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    override fun onDestroyView() {
        searchBox = null
        body = null
        drawn = null
        steps.clear()
        rowSpots.clear()
        super.onDestroyView()
    }

    private fun shut(context: Context) = T3Gate.listsShut(context)

    private fun look(): List<Any?> {
        val context = context ?: return emptyList()
        if (shut(context)) return listOf("shut")
        val data = AssistantListsStore.kept(context)
        val rows = data?.let { groups(context, it) }?.map { g -> g.heading to g.items.map { listOf(it.id, it.name, it.value) } }
        return listOf(rows, data?.stamp, data == null, AssistantListsStore.offline(context), AssistantListsStore.missing, T3Store(context).signedIn)
    }

    private fun groups(context: Context, data: AssistantListsData): List<ListGroup<ShownRow>> {
        val today = LocalDate.now().toString()
        return when (list) {
            AssistantList.MEMORIES -> AssistantListsRules.memoryGroups(data.memories)
                .map { g ->
                    val now = AssistantListsRules.now()
                    ListGroup(g.heading, g.items.map { ShownRow(it.id, it.title, if (it.over(now)) context.getString(R.string.al_ended) else null) })
                }
            AssistantList.CHANGES -> AssistantListsRules.changeGroups(data.changes, today)
                .map { g -> ListGroup(g.heading, g.items.map { ShownRow(it.id, it.title, if (it.undone) context.getString(R.string.t3a_undone) else null) }) }
            AssistantList.JOBS -> AssistantListsRules.jobGroups(data.jobs).map { g ->
                ListGroup(g.heading, g.items.map { ShownRow(it.id, it.title, if (it.paused) context.getString(R.string.al_paused) else it.short.ifEmpty { null }) })
            }
        }
    }

    override fun render() {
        val context = requireContext()
        drawn = look()
        if (shut(context)) return
        val data = AssistantListsStore.kept(context)
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        if (!T3Store(context).signedIn) {
            rows.addView(emptyRow(getString(R.string.t3_usage_not_signed_in)))
            return
        }
        if (AssistantListsStore.offline(context)) rows.addView(emptyRow(getString(R.string.t3_offline)))
        if (data == null) {
            if (AssistantListsStore.missing) rows.addView(emptyRow(getString(R.string.al_needs_update)))
            else if (!AssistantListsStore.offline(context)) rows.addView(emptyRow(getString(R.string.project_loading)))
            return
        }
        val all = groups(context, data)
        val id = "assistant.${list.wire}"
        if (ListSearch.shows(ListSearch.mode(context, id), ListSearch.autoOn(context), all.sumOf { it.items.size })) {
            val box = searchBox ?: SearchBox(context, getString(R.string.search_hint), ProjectRegistry.T3_AMBER, onText = { text ->
                if (text != query) {
                    query = text
                    body?.let { drawRows(it, groups(context, AssistantListsStore.kept(context) ?: return@SearchBox)) }
                }
            }).also { it.setText(query); searchBox = it }
            val typing = box.input.hasFocus()
            (box.parent as? ViewGroup)?.removeView(box)
            rows.addView(box)
            if (typing) box.input.requestFocus()
        } else {
            searchBox = null
            query = ""
        }
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        rows.addView(holder)
        body = holder
        holder.tag = ink
        drawRows(holder, all)
    }

    private fun drawRows(holder: LinearLayout, all: List<ListGroup<ShownRow>>) {
        val context = requireContext()
        holder.removeAllViews()
        steps.clear()
        rowSpots.clear()
        items.attach(holder, scroll)
        val words = text()
        val groups = AssistantListsRules.matching(all, query) { row -> words[row.id] ?: row.name }
        if (groups.isEmpty()) {
            holder.addView(emptyRow(getString(if (query.isBlank()) R.string.list_empty else R.string.list_no_match)))
            return
        }
        groups.forEach { group ->
            steps.add { holder.addView(assistantHeading(context, group.heading)) }
            group.items.forEach { row -> steps.add { holder.addView(rowView(row)) } }
        }
        buildRows()
    }

    private fun text(): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val data = AssistantListsStore.kept(requireContext()) ?: return emptyMap()
        return when (list) {
            AssistantList.MEMORIES -> data.memories.associate { it.id to "${it.title} ${it.heading} ${it.words}" }
            AssistantList.CHANGES -> data.changes.associate { it.id to "${it.title} ${it.before} ${it.now}" }
            AssistantList.JOBS -> data.jobs.associate { it.id to "${it.title} ${it.words}" }
        }
    }

    private fun rowView(shown: ShownRow): View {
        val context = requireContext()
        val view = row(shown.name, StatIcons.DIAMOND, context.getColorFromAttr(R.attr.primaryColor), shown.value)
        (view as? ViewGroup)?.getChildAt(0)?.visibility = View.GONE
        rowSpots[shown.id] = view
        val actions = AssistantActions.of(this, list, shown.id).map { a -> HoldList.Action(a.label, enabled = a.enabled) { AssistantActions.of(this, list, shown.id).firstOrNull { it.label == a.label }?.run() } }
        items.named(view, shown.id, label = shown.name, actions = actions, selectable = false,
            onTap = { Nav.open(this, AssistantListPages.itemRoute(list, shown.id)) })
        return view
    }
}

internal fun assistantHeading(context: Context, words: String, rule: Boolean = true): View = LinearLayout(context).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    setPadding(24.dpToPx(), 16.dpToPx(), 24.dpToPx(), 2.dpToPx())
    addView(TextView(context, null, 0, R.style.TextSmall).apply {
        text = words.uppercase()
        textSize = Style.TEXT_SMALL
        letterSpacing = 0.08f
        setTextColor(ProjectRegistry.T3_AMBER)
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    if (rule) addView(View(context).apply {
        setBackgroundColor(androidx.core.graphics.ColorUtils.setAlphaComponent(ProjectRegistry.T3_AMBER, 70))
    }, LinearLayout.LayoutParams(0, 1.dpToPx(), 1f).apply { marginStart = 12.dpToPx() })
}
