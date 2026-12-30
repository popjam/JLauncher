package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import java.time.LocalDate
import java.time.YearMonth

internal class RowPage(
    val title: String? = null,
    val settings: ((Fragment) -> NavRoute?)? = null,
    val readsItself: Boolean = false,
    val load: (Context) -> RowContent,
)

internal class RowContent(val parts: List<RowPart>, private val same: Any? = null) {
    constructor(vararg parts: RowPart) : this(parts.toList())

    override fun equals(other: Any?) = this === other || other is RowContent && same != null && same == other.same
    override fun hashCode() = same?.hashCode() ?: System.identityHashCode(this)
}

internal sealed class RowPart {

    class Rows(val rows: List<DataRow>, val empty: String? = null) : RowPart()

    class Bars(
        val values: Map<LocalDate, Float>,
        val color: Int,
        val name: String,
        val icon: String,
        val text: (Float) -> String,
        val axis: (Float) -> String = text,
        val total: Boolean = false,
        val goal: Float? = null,
        val top: Float? = null,
        val barColor: ((Float) -> Int?)? = null,
        val opensDay: Boolean = true,
        val dayRows: (LocalDate) -> List<DataRow> = { emptyList() },
        val rows: (List<LocalDate>) -> List<DataRow> = { emptyList() },
        val spans: List<BarsSpan> = emptyList(),
    ) : RowPart()

    class BarsSpan(
        val label: String,
        val title: String,
        val bars: List<app.olauncher.helper.ChartPeriods.Bar>,
        val barTitle: (app.olauncher.helper.ChartPeriods.Bar) -> String,
        val rows: List<DataRow>,
        val picked: (app.olauncher.helper.ChartPeriods.Bar) -> List<DataRow>,
    )

    class Group(val label: String, val value: Float?, val text: String? = null, val color: Int? = null)

    class Groups(val groups: List<Group>, val color: Int, val top: Float? = null, val axis: String? = null, val rows: List<DataRow> = emptyList()) : RowPart()

    class Point(val at: Long, val value: Float, val color: Int? = null)

    class Series(val points: List<Point>, val color: Int)

    class LineSpan(val label: String, val title: String, val from: Long, val until: Long, val points: List<Point>, val ticks: List<Pair<Long, String>> = emptyList(),
                   val gapMs: Long = Long.MAX_VALUE, val rows: List<DataRow> = emptyList(), val more: List<Series> = emptyList())

    class Line(val spans: List<LineSpan>, val color: Int?, val text: (Float) -> String, val hot: Float? = null, val top: Float? = null, val low: Float = 0f,
               val step: Boolean = false, val start: Int = 0) : RowPart()

    class Day(val color: Int, val face: Int? = null, val hollow: Boolean = false)

    class Calendar(
        val days: Map<LocalDate, Day>,
        val name: String,
        val icon: String,
        val dayText: (LocalDate) -> String?,
        val totals: (YearMonth) -> List<DataRow> = { emptyList() },
    ) : RowPart()

    class Moment(val time: String?, val row: DataRow)

    class Timeline(val moments: List<Moment>, val empty: String? = null, val times: List<String> = moments.mapNotNull { it.time }) : RowPart()

    class Custom(val view: (ListPageFragment) -> View) : RowPart()
}

class RowPageFragment : Fragment(), PageHost {

    companion object {
        const val ROW = "dataRow"
    }

    override val scrolls = HashMap<String, Int>()
    internal var returned = false
        private set
    private var pager: ViewPager2? = null
    private var frame: FrameLayout? = null

    private val source get() = arguments?.getString(DataLists.SOURCE).orEmpty()
    private val key get() = arguments?.getString(DataLists.KEY).orEmpty()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val into = FrameLayout(context).apply { setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor)) }
        frame = into
        val cached = DataLists.cached(source, key)
        if (cached != null) fill(cached) else DataLists.load(context, source, key) { rows -> if (frame === into && isAdded) fill(rows) }
        return PullDismissLayout(context).apply {
            addView(into)
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            pullUpTo(this@RowPageFragment) { DataLists.home(requireContext(), source, this@RowPageFragment.key) }
        }
    }

    private fun fill(all: List<DataRow>) {
        val context = context ?: return
        val into = frame ?: return
        val opened = arguments?.getString(ROW).orEmpty()
        val arrange = DataLists.source(source)?.arrangeName?.invoke(key)
        val rows = ListRows.shown(context, arrange, all).filter { it.page != null }.map { it.key }
        val list = if (opened in rows) rows else listOf(opened)
        val from = DataLists.route(context, source, key)
        val keys = RowGate.siblings(context, from, list, opened) { NavRoute(R.id.rowPageFragment, args(it)) }
        val pages = ViewPager2(context).apply {
            catchQuickSwipes()
            id = R.id.siblingPager
            neighboursAfterFirstFrame()
            adapter = object : FragmentStateAdapter(this@RowPageFragment) {
                override fun getItemCount() = keys.size
                override fun createFragment(position: Int): Fragment = RowPageBody().apply { arguments = args(keys[position]) }
            }
            (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
            setCurrentItem(keys.indexOf(opened).coerceAtLeast(0), false)
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    val now = keys.getOrNull(position) ?: return
                    val before = arguments?.getString(ROW)
                    if (now != before && RowGate.refusesSwipe(context, from, R.id.rowPageFragment, args(now))) {
                        post { setCurrentItem(keys.indexOf(before).coerceAtLeast(0), true) }
                        return
                    }
                    arguments?.putString(ROW, now)
                }
            })
        }
        pager = pages
        into.removeAllViews()
        into.addView(pages)
    }

    private fun args(row: String) = Bundle().apply {
        putString(DataLists.SOURCE, source)
        putString(DataLists.KEY, key)
        putString(ROW, row)
    }

    override fun lock(on: Boolean) {
        pager?.isUserInputEnabled = !on
    }

    override fun onDestroyView() {
        returned = true
        pager = null
        frame = null
        super.onDestroyView()
    }
}

class RowPageBody : ListPageFragment() {

    private val source get() = arguments?.getString(DataLists.SOURCE).orEmpty()
    private val key get() = arguments?.getString(DataLists.KEY).orEmpty()
    private val rowKey get() = arguments?.getString(RowPageFragment.ROW).orEmpty()

    private class Loaded(val row: DataRow?, val content: RowContent, val edit: Int) {
        private val look = listOf(row?.name, row?.icon, row?.color)
        override fun equals(other: Any?) = other is Loaded && other.edit == edit && other.look == look && other.content == content
        override fun hashCode() = look.hashCode()
    }

    @Volatile private var since = 0L
    @Volatile private var edits = 0
    private var wasStarted = false

    private fun askFresh() {
        since = android.os.SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        if (wasStarted || (parentFragment as? RowPageFragment)?.returned == true) {
            askFresh()
            edits++
        }
        wasStarted = true
        super.onStart()
    }

    override fun rebuild() {
        askFresh()
        edits++
        super.rebuild()
    }

    override fun wasRead() {
        if (since != 0L || DataLists.fresh(source, key)) return
        askFresh()
        reload()
    }

    private val shown get() = loaded as? Loaded
    private val rowNow get() = shown?.row ?: DataLists.cached(source, key)?.firstOrNull { it.key == rowKey }

    override val title: String get() = rowNow?.let { it.page?.title ?: it.name }.orEmpty()
    override val titleIcon: String get() = rowNow?.icon ?: StatIcons.DIAMOND
    override val titleIconColor: Int? get() = rowNow?.color
    override val scrollKey: String get() = rowKey
    override val parentRoute: NavRoute get() = DataLists.home(requireContext(), source, key)
    override val settingsRoute: NavRoute? get() = rowNow?.page?.settings?.invoke(this) ?: DataLists.source(source)?.settings?.invoke(this, key)
    override val bottomRoom get() = 104
    override val loadsOffMain = true

    override fun load(context: Context): Any? {
        val edit = edits
        val kept = DataLists.cached(source, key)?.firstOrNull { it.key == rowKey }
        val row = if (kept?.page?.readsItself == true) kept else DataLists.rowsSince(context, source, key, since).firstOrNull { it.key == rowKey }
        val page = row?.page
        if (page != null) return Loaded(row, page.load(context), edit)
        val words = row?.value?.takeIf { row.missing } ?: context.getString(R.string.no_data)
        return Loaded(row ?: kept ?: shown?.row, RowContent(listOf(RowPart.Rows(emptyList(), words)), words), edit)
    }

    private var periods: FrameLayout? = null
    private var slotFor: String? = null

    override fun over(page: FrameLayout) {
        periods = FrameLayout(page.context).also {
            page.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM).apply {
                setMargins(20.dpToPx(), 0, 20.dpToPx(), 28.dpToPx())
            })
        }
    }

    override fun periodSlot(key: String): FrameLayout? = periods.takeIf { key == slotFor }

    override fun render() {
        val content = shown?.content ?: return
        periods?.removeAllViews()
        slotFor = "part" + content.parts.indexOfFirst { it is RowPart.Bars || it is RowPart.Line && it.spans.size > 1 }
        content.parts.forEachIndexed { i, part -> rows.addView(partView("part$i", part)) }
    }

    override fun onDestroyView() {
        periods = null
        super.onDestroyView()
    }
}
