package app.olauncher.ui

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.navigation.fragment.findNavController
import app.olauncher.helper.Formats
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.Sleep
import app.olauncher.helper.Social
import app.olauncher.helper.StatInfo
import app.olauncher.helper.StatKind
import app.olauncher.helper.allStats
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.hideKeyboard
import app.olauncher.helper.setStatDot
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

/**
 * Every stat together, at the top of the stat list. The day (its mood and thoughts, editable) under the
 * last days' grid, the weekly and monthly lines, then what the single pages can't show: a note from
 * before, how this week compares, what goes with a good mood, and any two stats set against each other.
 * Which stats the grid and lines show is picked in a bubble floating at the bottom.
 */
class StatsHomeFragment : CardPageFragment() {

    private lateinit var cardList: LinearLayout
    private lateinit var scrollView: ScrollView

    /** The Compare card, and how to redraw it, so an insight can open its pair there */
    private var compareRoot: View? = null
    private var compareRedraw: (() -> Unit)? = null
    override val cards: LinearLayout get() = cardList

    private lateinit var store: MoodStore
    private lateinit var figures: OverviewFigures
    private var comparables: List<OverviewFigures.Measured> = emptyList()
    private var gridStats: List<StatInfo> = emptyList()
    private var data = MoodStore.Data()
    private var stats = emptyList<StatInfo>()

    /** Each stat's score (1 to 5, higher better) on each day it has a face */
    private var scores = emptyMap<String, Map<LocalDate, Int>>()

    private var selectedDate: LocalDate = LocalDate.now()
    private var stretchesBack = 0
    private var weeklyYear = LocalDate.now().get(WEEKS.weekBasedYear())
    private var monthlyYear = LocalDate.now().year

    /** The trend card's view: [TREND_WEEKS], [TREND_MONTHS] or [TREND_YEARS] */
    private var trendMode = TREND_WEEKS
    private var compareX: String? = null
    private var compareY: String = MoodStore.MOOD
    /** 0 compares the same day, 1 the second stat the day after */
    private var compareLag = 0

    /** The picked day's part of the Daily card, drawn again when a voice note adds to its note */
    private var dayView: LinearLayout? = null

    private lateinit var bubble: LinearLayout
    private lateinit var scrim: View
    private var bubbleOpen = false

    /** The cards that follow the picked stats, redrawn when the pick changes */
    private val redraws = mutableListOf<() -> Unit>()

    override fun colorOfLabel(label: String): Int? = stats.firstOrNull { it.name == label }?.color

    // Cards move by their titles; each is kept by its key in Arrangement.STATS_HOME_CARDS
    override val arrangeName = app.olauncher.helper.Arrangement.STATS_HOME

    /** The card being made now, while rendering */
    private var makingKey: String? = null

    override fun keyForCard(title: String): String? = makingKey

    override fun cardLabel(key: String): String = getString(cardName(key))

    override fun hiddenKeys(): List<String> = app.olauncher.helper.Arrangement.STATS_HOME_CARDS.filter {
        it in app.olauncher.helper.Arrangement.hidden(requireContext(), app.olauncher.helper.Arrangement.STATS_HOME)
    }

    override fun hideCard(key: String, root: View) {
        super.hideCard(key, root)
        cards.removeView(root)
        renderedFor = null
    }

    override fun unhideCards(keys: Set<String>) {
        super.unhideCards(keys)
        renderedFor = null
        render()
    }

    override fun iconOfLabel(label: String): String? = stats.firstOrNull { it.name == label }?.let { StatIcons.forStat(it) }

    private val shown: List<StatInfo> get() = stats.filter { it.id !in data.hiddenInGraph }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        if (app.olauncher.helper.Lists.pages(context)) {
            val swipeBack = arguments?.getInt(app.olauncher.helper.SwipeTargets.SWIPE_BACK) ?: 0
            return listHost {
                DataListPageFragment.of(OverviewRows.SOURCE, "").apply { arguments?.putInt(app.olauncher.helper.SwipeTargets.SWIPE_BACK, swipeBack) }
            }
        }
        cardList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(top = 48.dpToPx(), bottom = 120.dpToPx())
        }
        val scroll = ScrollView(context).also { scrollView = it }.apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(cardList)
        }
        bubble = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        // Over the cards while the bubble's open: touching anywhere outside it closes it
        scrim = View(context).apply {
            isVisible = false
            setBackgroundColor(Style.SCRIM)
            setOnTouchListener { _, event ->
                if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) closeBubble()
                true
            }
        }
        val page = FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            addView(scroll)
            addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(bubble, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                setMargins(16.dpToPx(), 0, 16.dpToPx(), 28.dpToPx())
            })
        }
        return PullDismissLayout(context).apply {
            addView(page)
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            // Opened by a sideways swipe on Home: swiping back the other way returns there
            sideDismiss = arguments?.getInt(app.olauncher.helper.SwipeTargets.SWIPE_BACK) ?: 0
            pullUpTo(this@StatsHomeFragment) { parentRoute }
        }
    }

    /** Pulling up: the Stats list, where Overview is the first row */
    override val parentRoute: NavRoute? get() = Routes.list(this, ListPages.STATS) ?: Routes.home()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        store = MoodStore(requireContext())
    }

    override fun onResume() {
        super.onResume()
        if (!::cardList.isInitialized) return
        val shown = listOf(store.lastSaved(), LocalDate.now(), app.olauncher.helper.Arrangement.shown(requireContext(),
            app.olauncher.helper.Arrangement.STATS_HOME, app.olauncher.helper.Arrangement.STATS_HOME_CARDS))
        if (shown != renderedFor || cardList.childCount == 0) {
            renderedFor = shown
            render()
        }
        restoreScroll()
    }

    /** What the page was last drawn from */
    private var renderedFor: List<Any>? = null

    private fun load() {
        figures = OverviewFigures(requireContext())
        data = figures.data
        stats = figures.stats
        scores = figures.scores
    }

    private fun render() {
        load()
        cardList.removeAllViews()
        redraws.clear()
        header()
        var insights: Card? = null
        var compare: Card? = null
        val arrangement = app.olauncher.helper.Arrangement
        arrangement.shown(requireContext(), arrangement.STATS_HOME, arrangement.STATS_HOME_CARDS).forEach { key ->
            makingKey = key
            when (key) {
                arrangement.DAILY -> dailyCard()
                arrangement.TRENDS -> trendCard()
                arrangement.REMEMBER -> rememberCard()
                // Insights and Compare need every stat side by side, worked out off the main thread
                arrangement.INSIGHTS -> insights = Card(getString(R.string.insights)).apply { showNote(getString(R.string.insights_working)) }
                arrangement.THIS_WEEK -> thisWeekCard()
                arrangement.COMPARE -> compare = Card(getString(R.string.compare_two)).apply { showNote(getString(R.string.insights_working)) }
            }
        }
        makingKey = null
        hiddenFooter()
        renderBubble()
        val generation = ++renderGeneration
        if (insights == null && compare == null) return
        Thread {
            val built = runCatching { figures.buildComparables() }.getOrDefault(emptyList())
            val found = if (insights == null) emptyList() else runCatching { figures.findInsights(built) }.getOrDefault(emptyList())
            view?.post {
                if (generation != renderGeneration || view == null) return@post
                comparables = built
                insights?.let { fillInsights(it, found) }
                compare?.let { fillCompare(it) }
            }
        }.start()
    }

    /** Each render's number, so work finished for an older one is dropped */
    private var renderGeneration = 0

    private fun redrawPicked() {
        load()
        redraws.forEach { it() }
        renderBubble()
    }

    private fun header() {
        cardList.addView(pageHeader(requireContext(), StatIcons.HOME, getString(R.string.stats_home), RowLooks.page(this)) { findNavController().popBackStack() }.holdOpens(this) { statsSettings() })
    }

    // --- The days: a grid of the last days, and the picked day's mood and thoughts ---

    private fun dailyCard() {
        val context = requireContext()
        val card = Card(getString(R.string.stat_daily))
        val heatmap = StatHeatmapView(context)
        val day = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        card.addBody(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(heatmap)
            addView(day, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 16.dpToPx()
            })
        })
        heatmap.onRowHeld = { row -> gridStats.getOrNull(row)?.let { openStat(it.id) } }
        heatmap.onPointHeld = { point -> openDay(LocalDate.ofEpochDay(point.toLong())) }
        heatmap.onPointSelected = { point ->
            point?.let {
                selectedDate = LocalDate.ofEpochDay(it.toLong())
                renderDay(day)
            }
            card.showDetails(point?.let { dayDetails(LocalDate.ofEpochDay(it.toLong())) })
        }
        fun draw(clear: Boolean) {
            val today = LocalDate.now()
            val first = figures.dates().firstOrNull() ?: today
            val furthest = (ChronoUnit.DAYS.between(first, today) / GRID_DAYS).toInt().coerceAtLeast(0)
            stretchesBack = stretchesBack.coerceIn(0, furthest)
            val end = today.minusDays(GRID_DAYS.toLong() * stretchesBack)
            val start = end.minusDays(GRID_DAYS - 1L)
            val grid = app.olauncher.helper.PeriodMode.days(GRID_DAYS)
            val words = periodWords()
            card.stepper(app.olauncher.helper.PeriodMath.label(grid, stretchesBack, today, words = words),
                (stretchesBack < furthest), (stretchesBack > 0), GRID_DAYS,
                widest = app.olauncher.helper.PeriodMath.reachableSamples(listOf(grid), today, first = first, words = words)) { by ->
                stretchesBack -= by
                draw(true)
            }
            heatmap.setData(
                shown.also { gridStats = it }.map { stat ->
                    val cells = (0 until GRID_DAYS).mapNotNull { i ->
                        val date = start.plusDays(i.toLong())
                        val face = data.days[date.toString()]?.face(stat.id)?.takeIf { !stat.isBlank(it) } ?: return@mapNotNull null
                        date.toEpochDay().toInt() to stat.faceColor(context, face)
                    }.toMap()
                    StatHeatmapView.Row(stat.name, stat.color, cells, StatIcons.forStat(stat))
                },
                start.toEpochDay().toInt(), end.toEpochDay().toInt(),
                label = { LocalDate.ofEpochDay(it.toLong()).dayOfMonth.toString() },
                clearSelection = clear,
            )
            if (clear) card.showDetails(null)
        }
        draw(false)
        renderDay(day)
        redraws.add { draw(false) }
    }

    /** The picked day: its date, Mood's faces to tap and its note, which opens on its own page to write. */
    private fun renderDay(container: LinearLayout) {
        val context = requireContext()
        dayView = container
        container.removeAllViews()
        val mood = stats.firstOrNull { it.id == MoodStore.MOOD } ?: return
        val today = LocalDate.now()
        val day = data.days[selectedDate.toString()]
        container.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = if (selectedDate == today) getString(R.string.today) else dateText(selectedDate)
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                setTypeface(null, Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (selectedDate != today) addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = getString(R.string.today)
                textSize = Style.TEXT_SMALL
                setTextColor(ink)
                setBackgroundResource(R.drawable.bg_stat_chip)
                setPadding(12.dpToPx(), 5.dpToPx(), 12.dpToPx(), 5.dpToPx())
                setOnClickListener {
                    selectedDate = today
                    renderDay(container)
                }
            })
        })
        val chosen = day?.face(MoodStore.MOOD)
        container.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            updatePadding(top = 8.dpToPx())
            val names = resources.getStringArray(R.array.mood_names)
            val levels = Faces.levels(context)
            mood.faces.forEach { face ->
                addView(PixelFaceView(context).apply {
                    this.mood = face
                    color = mood.faceColor(context, face)
                    wear(levels)
                    alpha = if (face == chosen) 1f else 0.3f
                    contentDescription = names[face]
                    val pad = 6.dpToPx()
                    if (levels == null) setPadding(pad, pad, pad, pad)
                    setOnClickListener {
                        store.setFace(selectedDate, MoodStore.MOOD, if (chosen == face) null else face)
                        load()
                        renderDay(container)
                        redraws.forEach { it() }
                    }
                }, LinearLayout.LayoutParams(0, (if (levels == null) 46 else 54).dpToPx(), 1f))
            }
        })
        // The note, to read: tapping it opens it on its own page to write, holding it records
        val date = selectedDate
        container.addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = day?.note.orEmpty()
            hint = getString(R.string.day_note_hint)
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            setHintTextColor(faint(110))
            setLineSpacing(2.dpToPx().toFloat(), 1.05f)
            maxLines = 8
            ellipsize = android.text.TextUtils.TruncateAt.END
            background = GradientDrawable().apply {
                cornerRadius = Style.radiusSmall
                setColor(faint(14))
            }
            foreground = context.getDrawable(android.R.drawable.list_selector_background)
            minLines = 2
            setPadding(14.dpToPx(), 12.dpToPx(), 14.dpToPx(), 12.dpToPx())
            setOnClickListener { openNote(date) }
            setOnLongClickListener {
                if (app.olauncher.helper.Lists.on(context)) JournalRows.hold(this@StatsHomeFragment, this, date, text.toString()) { redrawDay(date) } else recordInto(date)
                true
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 10.dpToPx()
        })
        container.addView(endRow(voiceButton(ink) { recordInto(date) }), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 8.dpToPx()
        })
    }

    /** Records a voice note for [date], its words added to that day's note, which is shown again if it's still the day picked */
    private fun recordInto(date: LocalDate) {
        recordVoiceNote(date, onText = { redrawDay(date) })
    }

    private fun redrawDay(date: LocalDate) {
        val container = dayView
        if (view != null && container != null && selectedDate == date) {
            load()
            renderDay(container)
        }
    }

    /** Each picked stat's face on [date], by name */
    private fun dayDetails(date: LocalDate): String {
        val day = data.days[date.toString()]
        val parts = mutableListOf(dateText(date))
        shown.forEach { stat ->
            val face = day?.face(stat.id) ?: return@forEach
            parts.add(getString(R.string.stat_label, stat.name, figures.faceName(stat, face)))
        }
        if (parts.size == 1) parts.add(getString(R.string.no_data))
        return parts.joinToString("\n")
    }


    // --- Weekly and monthly lines ---

    /**
     * Each picked stat's average by week, month or year, chosen at the top; weeks and months a year at a
     * time, stepped in the header when there's more than one.
     */
    private fun trendCard() {
        val context = requireContext()
        val card = Card(getString(R.string.graph_trends))
        val chart = StatChartView(context)
        card.addBody(chart)
        fun draw(clear: Boolean) {
            val mode = trendMode
            val weekly = mode == TREND_WEEKS
            val today = LocalDate.now()
            // The year stepper is added again below when it's wanted
            card.periodUi = null
            card.segment(listOf(R.string.graph_weeks, R.string.graph_months, R.string.graph_years), mode) {
                trendMode = it
                draw(true)
            }
            fun pointOf(date: LocalDate, year: Int): Int? = when (mode) {
                TREND_WEEKS -> date.get(WEEKS.weekOfWeekBasedYear()).takeIf { date.get(WEEKS.weekBasedYear()) == year }
                TREND_MONTHS -> date.monthValue.takeIf { date.year == year }
                else -> date.year
            }
            val thisYear = if (weekly) today.get(WEEKS.weekBasedYear()) else today.year
            val firstDate = figures.dates().firstOrNull() ?: today
            val firstYear = minOf(if (weekly) firstDate.get(WEEKS.weekBasedYear()) else firstDate.year, thisYear)
            val year = (if (weekly) weeklyYear else monthlyYear).coerceIn(firstYear, thisYear)
            // ‹ 2026 › in the header after the choices, for weeks and months, once there's more than one year
            if (mode != TREND_YEARS && firstYear < thisYear) {
                card.stepper(year.toString(), year > firstYear, year < thisYear, 365, after = true) { by ->
                    if (weekly) weeklyYear = year + by else monthlyYear = year + by
                    draw(true)
                }
            }
            val all = shown.associate { stat ->
                stat.id to scores[stat.id].orEmpty().entries.mapNotNull { (date, score) -> pointOf(date, year)?.let { it to score } }
                    .groupBy({ it.first }, { it.second }).mapValues { (_, list) -> list.average().toFloat() }
            }
            val points = all.values.flatMap { it.keys }
            val first = points.minOrNull()
            // The week or month just begun only shows once something's in it
            val last = pointOf(today, year)?.takeIf { it in points } ?: points.maxOrNull()
            chart.isVisible = first != null && last != null
            if (first == null || last == null) {
                card.note.isVisible = true
                card.note.text = getString(R.string.no_data)
                return
            }
            card.note.isVisible = false
            chart.setData(
                shown.map { StatChartView.Series(it.color, all[it.id].orEmpty(), true) },
                first, maxOf(first, last), min = 1, max = 5,
                partial = pointOf(today, year),
                label = when (mode) {
                    TREND_WEEKS -> { w -> getString(R.string.week_short, w) }
                    TREND_MONTHS -> { m -> Month.of(m).getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
                    else -> { y -> y.toString() }
                },
                clearSelection = clear,
            )
            chart.onPointSelected = { point ->
                card.showDetails(point?.let { p ->
                    val title = when (mode) {
                        TREND_WEEKS -> getString(R.string.week_number, p)
                        TREND_MONTHS -> YearMonth.of(year, p).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
                        else -> p.toString()
                    }
                    (listOf(if (p == pointOf(today, year)) getString(R.string.graph_so_far, title) else title) +
                        shown.mapNotNull { s -> all[s.id]?.get(p)?.let { getString(R.string.stat_label, s.name, decimal(it)) } }).joinToString("\n")
                })
            }
            if (clear) card.showDetails(null)
        }
        draw(false)
        redraws.add { draw(false) }
    }

    // --- What the stat pages can't show ---

    /** A note written more than a week ago, a different one each day */
    private fun rememberCard() {
        val today = LocalDate.now()
        val (date, note) = figures.remembered(today) ?: return
        val card = Card(getString(R.string.remember))
        card.subtitle(date.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())))
        // Tapping it opens the note
        card.root.setOnClickListener { openNote(date) }
        val context = requireContext()
        card.addBody(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            data.days[date.toString()]?.face(MoodStore.MOOD)?.let { face ->
                val mood = stats.first { it.id == MoodStore.MOOD }
                val levels = Faces.levels(context)
                addView(PixelFaceView(context).apply {
                    this.mood = face
                    color = mood.faceColor(context, face)
                    wear(levels)
                }, Faces.spot(levels != null, 34).apply { marginEnd = 14.dpToPx() })
            }
            addView(card.textView(Style.TEXT_BODY, 235).apply {
                text = getString(R.string.quoted, app.olauncher.helper.JournalText.preview(note, 400))
                setLineSpacing(3.dpToPx().toFloat(), 1f)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
    }

    /** Each picked stat's average this week against last week's, better or worse */
    private fun thisWeekCard() {
        val card = Card(getString(R.string.this_week))
        card.subtitle(getString(R.string.vs_last_week))
        val good = requireContext().getColor(R.color.moodHappy)
        val bad = requireContext().getColor(R.color.moodSad)
        fun draw() {
            val rows = figures.thisWeek().map { Triple(it.stat, it.now, it.before) }
            if (rows.isEmpty()) return card.showNote(getString(R.string.no_data))
            card.statOf = { key -> rows.getOrNull(key as Int)?.first?.id }
            card.describe = { key ->
                val (stat, now, before) = rows[key as Int]
                listOf(stat.name, getString(R.string.stat_label, getString(R.string.this_week), decimal(now)),
                    getString(R.string.stat_label, getString(R.string.last_week), before?.let(::decimal) ?: "–")).joinToString("\n")
            }
            card.draw { s ->
                val rowHeight = s.dp(30f)
                val nameSize = s.sp(13.5f)
                rows.forEachIndexed { i, (stat, now, before) ->
                    val y = i * rowHeight
                    val mid = y + rowHeight / 2
                    s.icon(StatIcons.forStat(stat), 0f, mid - s.dp(7f), s.dp(14f), stat.color)
                    s.text(stat.name, s.dp(24f), mid + nameSize * 0.35f, faint(220), nameSize, Paint.Align.LEFT)
                    // A track from 1 to 5 with this week's spot, and an arrow for the change
                    val left = s.width * 0.48f
                    val right = s.width - s.dp(52f)
                    fun x(v: Float) = left + (v - 1f) / 4f * (right - left)
                    s.line(left, mid, right, mid, faint(30), s.dp(3f))
                    before?.let { s.ring(x(it), mid, s.dp(5.5f), faint(150), s.dp(1.5f)) }
                    s.circle(x(now), mid, s.dp(5.5f), stat.color)
                    val change = before?.let { now - it }
                    val text = when {
                        change == null -> "new"
                        abs(change) < 0.15f -> "="
                        change > 0 -> "▲ ${decimal(change)}"
                        else -> "▼ ${decimal(-change)}"
                    }
                    val color = when {
                        change == null || abs(change) < 0.15f || stat.medicine -> faint(140)
                        change > 0 -> good
                        else -> bad
                    }
                    s.text(text, s.width, mid + s.sp(4f), color, s.sp(12f), Paint.Align.RIGHT, bold = true)
                    s.target(i, RectF(0f, y, s.width, y + rowHeight))
                }
                s.height = rows.size * rowHeight
            }
        }
        draw()
        redraws.add { draw() }
    }

    /** The clearest takeaways, in plain words; tapping one opens it in Compare or its stat */
    private fun fillInsights(card: Card, insights: List<OverviewFigures.Insight>) {
        if (insights.isEmpty()) return card.showNote(getString(R.string.needs_more_days))
        card.note.isVisible = false
        card.scene.isVisible = false
        val context = requireContext()
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        insights.forEach { insight ->
            list.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 9.dpToPx(), 0, 9.dpToPx())
                setBackgroundResource(android.R.drawable.list_selector_background)
                addView(View(context).apply { background = StatIcons.drawable(insight.icon, insight.color, 18.dpToPx()) },
                    LinearLayout.LayoutParams(18.dpToPx(), 18.dpToPx()).apply { marginEnd = 14.dpToPx() })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(card.textView(Style.TEXT_BODY, 240).apply { text = insight.text })
                    addView(card.textView(Style.TEXT_SMALL, 140).apply {
                        text = insight.detail
                        updatePadding(top = 2.dpToPx())
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                insight.held?.let { held ->
                    setOnLongClickListener {
                        openIfStat(held)
                        true
                    }
                }
                setOnClickListener {
                    val pair = insight.compare
                    if (pair == null) openIfStat(insight.stat) else showInCompare(pair.first, pair.second, pair.third)
                }
            })
        }
        card.root.addView(list, card.root.indexOfChild(card.scene))
    }

    /**
     * Any stat against any other, whatever each holds: the second's average for each group of the first
     * (yes or no, each face, or low, middle and high amounts), on the same day or the next, with a line
     * saying what it comes to.
     */
    private fun fillCompare(card: Card) {
        if (comparables.size < 2) return card.showNote(getString(R.string.needs_more_days))
        card.note.isVisible = false
        compareRoot = card.root
        fun pick(onPick: (String) -> Unit) {
            val options = comparables
            Sheet(requireContext())
                .setTitle(R.string.compare_two)
                .setItems(options.map { it.name }.toTypedArray()) { _, i -> onPick(options[i].key) }
                .show()
        }
        val pickers = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val summary = card.textView(Style.TEXT_BODY, 230).apply { updatePadding(bottom = 12.dpToPx()) }
        card.root.addView(pickers, card.root.indexOfChild(card.scene), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = 14.dpToPx()
        })
        card.root.addView(summary, card.root.indexOfChild(card.scene))
        fun draw() {
            val x = comparables.firstOrNull { it.key == compareX }
                ?: comparables.firstOrNull { it.name == getString(R.string.work) }
                ?: comparables.firstOrNull { it.key == MoodStore.USAGE } ?: comparables.first { it.key != compareY }
            val y = comparables.firstOrNull { it.key == compareY } ?: comparables.first { it.key != x.key }
            card.segment(listOf(R.string.compare_same_day, R.string.compare_next_day), compareLag) {
                compareLag = it
                draw()
            }
            pickers.removeAllViews()
            fun chip(c: OverviewFigures.Measured, onTap: () -> Unit) = card.textView(Style.TEXT_BODY, 255).apply {
                text = c.name
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                setBackgroundResource(R.drawable.bg_stat_chip)
                setPadding(12.dpToPx(), 7.dpToPx(), 14.dpToPx(), 7.dpToPx())
                setCompoundDrawablesRelativeWithIntrinsicBounds(StatIcons.drawable(c.icon, c.color, 14.dpToPx()), null, null, null)
                compoundDrawablePadding = 8.dpToPx()
                setOnClickListener { onTap() }
                setOnLongClickListener {
                    stats.firstOrNull { it.id == c.key.substringBefore(':') }?.let { openStat(it.id) }
                    true
                }
            }
            pickers.addView(chip(x) { pick { compareX = it; draw() } }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            pickers.addView(card.textView(Style.TEXT_SMALL, 150).apply {
                text = getString(R.string.compare_against)
                setPadding(8.dpToPx(), 0, 8.dpToPx(), 0)
            })
            pickers.addView(chip(y) { pick { compareY = it; draw() } }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            val groups = figures.groups(x, y, compareLag)
            val valid = groups.filter { it.average != null }
            if (valid.size < 2) {
                summary.isVisible = false
                return card.showNote(getString(R.string.needs_more_days))
            }
            summary.isVisible = true
            val yName = if (compareLag == 1) getString(R.string.compare_next_day_of, y.name) else y.name
            summary.text = figures.sentence(x, y, compareLag, valid)
            card.describe = { key ->
                val group = groups[key as Int]
                listOf(getString(R.string.stat_label, x.name, group.label),
                    getString(R.string.stat_label, yName, group.average?.let(y.format) ?: "–"),
                    resources.getQuantityString(R.plurals.day_count, group.values.size, group.values.size)).joinToString("\n")
            }
            val (floor, ceiling) = when (y.kind) {
                OverviewFigures.ValueKind.SCORE -> 1f to 5f
                OverviewFigures.ValueKind.YES_NO -> 0f to 1f
                OverviewFigures.ValueKind.AMOUNT -> 0f to (groups.mapNotNull { it.average }.maxOrNull() ?: 1f).let { if (it <= 0f) 1f else it * 1.15f }
            }
            card.draw { s ->
                val top = s.dp(6f)
                val bottom = top + s.dp(120f)
                val axis = s.dp(30f)
                fun yOf(v: Float) = bottom - (v - floor) / (ceiling - floor) * (bottom - top)
                listOf(floor, (floor + ceiling) / 2, ceiling).forEach { g ->
                    s.line(axis, yOf(g), s.width, yOf(g), faint(28), s.dp(1f))
                    val label = if (y.kind == OverviewFigures.ValueKind.SCORE) figures.numberText(g) else y.format(g)
                    s.text(label, 0f, yOf(g) + s.sp(4f), faint(130), s.sp(11f), Paint.Align.LEFT)
                }
                val column = (s.width - axis) / groups.size
                val bar = minOf(column * 0.5f, s.dp(34f))
                groups.forEachIndexed { i, group ->
                    val center = axis + i * column + column / 2
                    val average = group.average
                    if (average == null) s.rect(center - bar / 2, bottom - s.dp(2f), center + bar / 2, bottom, faint(45), s.dp(1f))
                    else {
                        val color = if (y.kind == OverviewFigures.ValueKind.SCORE) stats.firstOrNull { it.id == y.key }?.let { st ->
                            st.faces.minByOrNull { abs(MoodStore.score(it, st.inverted) - average) }?.let { st.faceColor(requireContext(), it) }
                        } ?: y.color else y.color
                        s.rect(center - bar / 2, minOf(yOf(average), bottom - s.dp(3f)), center + bar / 2, bottom, color, s.dp(6f))
                    }
                    val label = group.label
                    s.text(if (label.length > 12) label.take(11) + "…" else label, center, bottom + s.dp(18f), faint(160), s.sp(11.5f))
                    s.target(i, RectF(axis + i * column, 0f, axis + (i + 1) * column, bottom + s.dp(26f)))
                }
                s.height = bottom + s.dp(26f)
            }
        }
        compareRedraw = ::draw
        draw()
    }

    // --- The floating bubble picking which stats show ---

    private fun renderBubble() {
        val context = requireContext()
        bubble.removeAllViews()
        val dark = ColorUtils.calculateLuminance(ink) > 0.5
        bubble.background = GradientDrawable().apply {
            cornerRadius = Style.radiusLarge
            setColor(if (dark) Style.PANEL_RAISED_DARK else Style.PANEL_LIGHT)
            setStroke(1.dpToPx(), faint(40))
        }
        bubble.elevation = 8.dpToPx().toFloat()
        scrim.isVisible = bubbleOpen
        val picked = shown
        val spot = app.olauncher.helper.Arrangement.BUBBLE_SPOTS[app.olauncher.helper.Arrangement.bubbleSpot(context)]
        val vertical = if (spot.top) Gravity.TOP else Gravity.BOTTOM
        (bubble.layoutParams as? FrameLayout.LayoutParams)?.setMargins(16.dpToPx(), if (spot.top) 44.dpToPx() else 0, 16.dpToPx(), if (spot.top) 0 else 28.dpToPx())
        if (!bubbleOpen) {
            (bubble.layoutParams as? FrameLayout.LayoutParams)?.apply {
                width = ViewGroup.LayoutParams.WRAP_CONTENT
                gravity = vertical or listOf(Gravity.START, Gravity.CENTER_HORIZONTAL, Gravity.END)[spot.side]
            }
            bubble.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(16.dpToPx(), 10.dpToPx(), 16.dpToPx(), 10.dpToPx())
                picked.take(BUBBLE_ICONS).forEach { stat ->
                    addView(View(context).apply { background = StatIcons.drawable(StatIcons.forStat(stat), stat.color, 14.dpToPx()) },
                        LinearLayout.LayoutParams(14.dpToPx(), 14.dpToPx()).apply { marginEnd = 6.dpToPx() })
                }
                addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = resources.getQuantityString(R.plurals.stats_shown, picked.size, picked.size) + if (spot.top) "  ▾" else "  ▴"
                    textSize = Style.TEXT_SMALL
                    setTextColor(ink)
                    setPadding(4.dpToPx(), 0, 0, 0)
                })
                setOnClickListener {
                    bubbleOpen = true
                    renderBubble()
                }
                // Holding and dragging it moves it to another corner or edge
                setOnTouchListener(HoldToDrag(onHold = {}) { _, x, y -> dragBubble(x, y) })
            })
            bubble.requestLayout()
            return
        }
        (bubble.layoutParams as? FrameLayout.LayoutParams)?.apply {
            width = ViewGroup.LayoutParams.MATCH_PARENT
            gravity = vertical
        }
        bubble.setPadding(14.dpToPx(), 12.dpToPx(), 14.dpToPx(), 12.dpToPx())
        bubble.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = getString(R.string.show)
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                setTypeface(null, Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            listOf(
                R.string.bubble_default to { setHidden(stats.map { it.id }.toSet() - figures.defaultPicks()) },
                R.string.bubble_all to { setHidden(emptySet()) },
                R.string.bubble_none to { setHidden(stats.map { it.id }.toSet() - MoodStore.MOOD) },
            ).forEach { (label, action) ->
                addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    setText(label)
                    textSize = Style.TEXT_SMALL
                    setTextColor(ink)
                    alpha = 0.75f
                    setPadding(8.dpToPx(), 6.dpToPx(), 8.dpToPx(), 6.dpToPx())
                    setOnClickListener { action() }
                })
            }
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = if (spot.top) "▴" else "▾"
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                setPadding(12.dpToPx(), 2.dpToPx(), 6.dpToPx(), 2.dpToPx())
                contentDescription = getString(R.string.close)
                setOnClickListener { closeBubble() }
            })
        })
        bubble.addView(FlowLayout(context).apply {
            stats.forEach { stat ->
                val on = stat.id !in data.hiddenInGraph
                addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = stat.name
                    textSize = Style.TEXT_SMALL
                    setTextColor(ink)
                    setBackgroundResource(R.drawable.bg_stat_chip)
                    setPadding(10.dpToPx(), 6.dpToPx(), 12.dpToPx(), 6.dpToPx())
                    setCompoundDrawablesRelativeWithIntrinsicBounds(StatIcons.drawable(StatIcons.forStat(stat), stat.color, 13.dpToPx()), null, null, null)
                    compoundDrawablePadding = 6.dpToPx()
                    alpha = if (on) 1f else 0.35f
                    setOnClickListener { setHidden(if (on) data.hiddenInGraph + stat.id else data.hiddenInGraph - stat.id) }
                    setOnLongClickListener {
                        Nav.open(this@StatsHomeFragment, R.id.statFragment, bundleOf(StatFragment.STAT_ID to stat.id))
                        true
                    }
                })
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8.dpToPx() })
        bubble.requestLayout()
    }

    /** The closed bubble, to snap to one of [Arrangement.BUBBLE_SPOTS] */
    private fun dragBubble(x: Float, y: Float): DragSession? {
        val page = bubble.parent as? View ?: return null
        val at = IntArray(2).also { page.getLocationOnScreen(it) }
        val w = bubble.width.toFloat()
        val h = bubble.height.toFloat()
        val slots = app.olauncher.helper.Arrangement.BUBBLE_SPOTS.mapIndexed { i, spot ->
            val left = at[0] + when (spot.side) {
                0 -> 16.dpToPx().toFloat()
                1 -> (page.width - w) / 2
                else -> page.width - 16.dpToPx() - w
            }
            val top = at[1] + if (spot.top) 44.dpToPx().toFloat() else page.height - 28.dpToPx() - h
            DragSession.Slot(i, android.graphics.RectF(left, top, left + w, top + h))
        }
        return DragSession(bubble, x, y, slots = slots) { drop ->
            if (drop is Int && isAdded) {
                app.olauncher.helper.Arrangement.setBubbleSpot(requireContext(), drop)
                renderBubble()
            }
        }
    }

    private fun closeBubble() {
        if (!bubbleOpen) return
        bubbleOpen = false
        bubble.setPadding(0, 0, 0, 0)
        renderBubble()
    }

        private fun openIfStat(id: String?) {
        if (id != null && id.startsWith(OverviewFigures.SUPPLEMENT_KEY)) return openSupplement(id.removePrefix(OverviewFigures.SUPPLEMENT_KEY).substringBefore(':'))
        stats.firstOrNull { it.id == id }?.let { openStat(it.id) }
    }

    private fun openSupplement(id: String) {
        Nav.open(this, R.id.statFragment, bundleOf(StatFragment.STAT_ID to MoodStore.SUPPLEMENTS, SupplementsFragment.SELECTED to id))
    }

    private fun showInCompare(x: String, y: String, lag: Int) {
        compareX = x
        compareY = y
        compareLag = lag
        compareRedraw?.invoke()
        compareRoot?.let { root -> scrollView.post { scrollView.smoothScrollTo(0, root.top - 16.dpToPx()) } }
    }

    private fun setHidden(ids: Set<String>) {
        figures.hide(ids)
        redrawPicked()
    }

    override fun onDestroyView() {
        compareRoot = null
        compareRedraw = null
        dayView = null
        redraws.clear()
        super.onDestroyView()
    }

    companion object {
        /** What the card kept as [key] is called */
        fun cardName(key: String): Int = when (key) {
            app.olauncher.helper.Arrangement.DAILY -> R.string.stat_daily
            app.olauncher.helper.Arrangement.TRENDS -> R.string.graph_trends
            app.olauncher.helper.Arrangement.REMEMBER -> R.string.remember
            app.olauncher.helper.Arrangement.INSIGHTS -> R.string.insights
            app.olauncher.helper.Arrangement.THIS_WEEK -> R.string.this_week
            else -> R.string.compare_two
        }

        private val WEEKS get() = app.olauncher.helper.Week.fields
        private const val GRID_DAYS = 18

        /** Pairs where one is counted from the other (time at work is time out), so a link is no news */
        private const val TREND_WEEKS = 0
        private const val TREND_MONTHS = 1
        private const val TREND_YEARS = 2

        /** Missed doses are fewer, so fewer days of them are enough */

        /** A dose counts as changed once it's been kept this many days; before and after are looked at this far */

        /** Compare's key for a supplement: this, then its id */

        /** Days logged in each fortnight, and in a week for it to count towards a record, and weeks to beat */
        private const val MIN_LINK_DAYS = 4
        private const val LINKS_SHOWN = 6
        private const val BUBBLE_ICONS = 6
        private const val PREFS = "stats_home"
        private const val NEW_ON_HOME = "new_on_home"

        /** Whether stats added later show here straight away (otherwise they start hidden) */
        fun showsNewStats(context: android.content.Context) = context.getSharedPreferences(PREFS, 0).getBoolean(NEW_ON_HOME, false)

        fun setShowsNewStats(context: android.content.Context, on: Boolean) =
            context.getSharedPreferences(PREFS, 0).edit().putBoolean(NEW_ON_HOME, on).apply()
    }
}
