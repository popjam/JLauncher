package app.olauncher.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import app.olauncher.R
import app.olauncher.helper.PeriodMath
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.Week
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil

/** A card's period choice while its page is open: which mode, and how many steps back from the present */
data class PeriodState(val mode: PeriodMode, val back: Int)

/**
 * What a card's [periodNav] shows now: its [mode], the days [start] to [end] (end is the day after the
 * last), the same as [startMillis] to [endMillis] in the phone's time zone, how many steps back it is,
 * and the label shown between the arrows.
 */
data class PeriodShown(
    val mode: PeriodMode,
    val start: LocalDate,
    val end: LocalDate,
    val startMillis: Long,
    val endMillis: Long,
    val back: Int,
    val label: String,
) {
    /** Every day shown, in order */
    val days: List<LocalDate> get() = PeriodMath.days(start to end)

    /** Whether it's the present period (today is in it) */
    val isPresent: Boolean get() = back == 0

    operator fun contains(millis: Long) = millis in startMillis until endMillis
    operator fun contains(date: LocalDate) = date >= start && date < end
}

/** Where each card's last chosen period mode is kept, by "page/card" */
private const val PERIOD_PREFS = "period_modes"

/**
 * The period control of [card], drawn in the Card controls style picked in Settings ([ControlStyle]:
 * `Title   ‹ label ›` in the corner, a footer, a bar under the title, or the title itself). Tapping the
 * label (the footer's or bar's middle, the title) goes to the card's next mode (Day → Week → Month → Year → All, only those in [modes]) back at the present; the arrows
 * step back and on a whole period at a time, as far back as the period holding [first]. Day is a
 * calendar day; Week, Month and Year are the last 7, 30 and 365 days ending today ([PeriodMath.range]);
 * All runs from [first] to today and has no arrows (their room is kept, so nothing moves). A single
 * window of days ([PeriodMode.days], e.g. a 14-day chart) gets arrows only.
 *
 * The mode is saved per page ([CardPageFragment.periodPage]) and card ([key], its title by default) and
 * used next time; until then it's [default]. How far back it's stepped lasts only while the page is
 * open. Call it inside the card's draw function and pass that function as [redraw]: it runs again after
 * every change, with the page scrolled so the part holding the control stays where it was on screen.
 * Never draw a toggle of your own: use this (or [periodCard]) for periods, [CardPageFragment.Card.stepper]
 * for arrows alone, and [CardPageFragment.Card.segment] (or [toggleCard]) for plain choices.
 *
 * ```
 * val card = Card(getString(R.string.spent_each_day))
 * fun draw() {
 *     val shown = periodNav(card, listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), first = firstDay,
 *         default = PeriodMode.MONTH, redraw = ::draw)
 *     val inPeriod = purchases.filter { it.time in shown }
 *     ...
 * }
 * draw()
 * ```
 */
internal fun CardPageFragment.periodNav(
    card: CardPageFragment.Card,
    modes: List<PeriodMode>,
    first: LocalDate?,
    default: PeriodMode = modes.first(),
    key: String = card.cardTitle,
    redraw: () -> Unit,
): PeriodShown {
    require(modes.isNotEmpty())
    val context = requireContext()
    val ordered = PeriodMath.sortedModes(modes)
    val today = LocalDate.now()
    val weekStart = Week.first
    val prefsKey = "$periodPage/$key"
    val prefs = context.getSharedPreferences(PERIOD_PREFS, Context.MODE_PRIVATE)
    val kept = periodStates[key]
    val mode = kept?.mode?.takeIf { it in ordered } ?: PeriodMath.startMode(ordered, prefs.getString(prefsKey, null), default)
    val furthest = PeriodMath.furthestBack(mode, today, weekStart, first)
    val back = (kept?.back ?: 0).coerceIn(0, furthest)
    periodStates[key] = PeriodState(mode, back)

    val words = periodWords()
    val label = PeriodMath.label(mode, back, today, weekStart, words)
    val samples = PeriodMath.reachableSamples(ordered, today, weekStart, first, words)

    val cycle: (() -> Unit)? = if (ordered.size > 1) {
        {
            val next = PeriodMath.nextMode(ordered, mode)
            periodStates[key] = PeriodState(next, 0)
            prefs.edit().putString(prefsKey, next.span.name).apply()
            app.olauncher.data.BackupManager.requestSync(context)
            redraw()
        }
    } else null
    card.periodUi = PeriodUi(label, PeriodMath.name(mode, back, words), PeriodMath.dates(mode, back, today, weekStart, first, words), samples,
        arrows = mode.span != PeriodMode.Span.ALL, canBack = back < furthest, canForward = back > 0, onCycle = cycle) { by ->
        periodStates[key] = PeriodState(mode, (back - by).coerceIn(0, furthest))
        redraw()
    }
    // Each mode's measured at the present (before the card's first drawn) and one step back (once the page
    // is idle: a past day or week can be taller than today), so the card keeps the tallest one's height
    if (card.toggleUi == null) {
        val now = PeriodState(mode, back)
        card.states = CardStates(ordered.size, later = ordered.size, show = { i ->
            val m = ordered[i % ordered.size]
            periodStates[key] = PeriodState(m, if (i < ordered.size) 0 else minOf(1, PeriodMath.furthestBack(m, today, weekStart, first)))
            redraw()
        }, restore = {
            periodStates[key] = now
            redraw()
        })
    }
    card.renderControls()
    val range = PeriodMath.range(mode, back, today, weekStart, first)
    val (startMs, endMs) = PeriodMath.millis(range, ZoneId.systemDefault())
    return PeriodShown(mode, range.first, range.second, startMs, endMs, back, label)
}

/** The keys of cards whose period mode here differs from the one last chosen for them (on another page of the kind) */
internal fun CardPageFragment.stalePeriodKeys(): List<String> {
    val prefs = requireContext().getSharedPreferences(PERIOD_PREFS, Context.MODE_PRIVATE)
    return periodStates.filter { (key, state) ->
        val saved = prefs.getString("$periodPage/$key", null)
        saved != null && saved != state.mode.span.name && saved != PeriodMode.Span.DAYS.name
    }.keys.toList()
}

/**
 * A new card titled [title] with a period control ([periodNav]) in its header; [draw] fills it for the
 * period shown, first now and again after every change of period. Returns the card.
 *
 * ```
 * periodCard(getString(R.string.places_time_there), listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL),
 *     first = days.keys.minOrNull(), default = PeriodMode.MONTH) { card, shown ->
 *     val inPeriod = days.filterKeys { it in shown }
 *     ...
 * }
 * ```
 */
internal fun CardPageFragment.periodCard(
    title: String,
    modes: List<PeriodMode>,
    first: LocalDate?,
    default: PeriodMode = modes.first(),
    draw: (CardPageFragment.Card, PeriodShown) -> Unit,
): CardPageFragment.Card {
    val card = Card(title)
    fun redraw() {
        if (!isAdded) return
        draw(card, periodNav(card, modes, first, default, key = title, redraw = ::redraw))
    }
    redraw()
    return card
}

/** The words period labels use, from strings.xml */
internal fun CardPageFragment.periodWords() = PeriodMath.Words(
    today = getString(R.string.today),
    week = getString(R.string.period_week),
    month = getString(R.string.period_month),
    year = getString(R.string.period_year),
    all = getString(R.string.period_all),
    thisWeek = getString(R.string.period_this_week),
    lastDays = { getString(R.string.last_days, it) },
    day = getString(R.string.period_day),
    days = { getString(R.string.period_n_days, it) },
    untilToday = { getString(R.string.period_until_today, it) },
)

/**
 * Runs [change] (which redraws part of the page) and then scrolls the page so [anchor] (a card) is at
 * the same place on screen as before, whatever grew or shrank above or below it.
 */
internal fun CardPageFragment.keepingPlace(anchor: View, change: () -> Unit) {
    val scroll = pageScroll()
    if (scroll == null || !anchor.isAttachedToWindow) return change()
    fun top(): Int {
        val a = IntArray(2).also { anchor.getLocationInWindow(it) }
        val s = IntArray(2).also { scroll.getLocationInWindow(it) }
        return a[1] - s[1]
    }
    val before = top()
    change()
    val observer = scroll.viewTreeObserver
    observer.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            if (scroll.viewTreeObserver.isAlive) scroll.viewTreeObserver.removeOnPreDrawListener(this)
            if (anchor.isAttachedToWindow) {
                val moved = top() - before
                if (moved != 0) scroll.scrollBy(0, moved)
            }
            return true
        }
    })
    scroll.requestLayout()
}

/**
 * ‹ label › on the right of a card's header. The label sits in a slot as wide as the widest label it
 * can show, so the arrows never move; with [show]'s `arrows` off they're hidden but keep their room.
 * A label that can be tapped (to change the period) has a faint pill behind it.
 */
internal class PeriodControl(context: Context, private val ink: Int) : LinearLayout(context) {

    private fun arrow(symbol: String, description: Int) = TextView(context, null, 0, R.style.TextLarge).apply {
        text = symbol
        textSize = Style.TEXT_TITLE
        setTextColor(ink)
        includeFontPadding = false
        gravity = Gravity.CENTER
        contentDescription = context.getString(description)
        setPadding(9.dpToPx(), 4.dpToPx(), 9.dpToPx(), 6.dpToPx())
    }

    val back = arrow("‹", R.string.previous_period)
    val next = arrow("›", R.string.next_period)
    val label = TextView(context, null, 0, R.style.TextSmall).apply {
        textSize = Style.TEXT_SMALL
        gravity = Gravity.CENTER
        isSingleLine = true
        setPadding(LABEL_PAD.dpToPx(), 4.dpToPx(), LABEL_PAD.dpToPx(), 4.dpToPx())
    }

    /** The label slot's width now; it only grows, so stepping never moves the arrows */
    private var slot = 0

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(back)
        addView(label, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(next)
    }

    /**
     * Shows [text] between the arrows in a slot fitting every one of [widest] (and [text]); [onStep]
     * gets -1 for ‹ and 1 for ›. With [onCycle], tapping the label calls it.
     */
    fun show(text: String, widest: List<String>, arrows: Boolean, canGoBack: Boolean, canGoForward: Boolean, onCycle: (() -> Unit)?, onStep: (Int) -> Unit) {
        label.text = text
        fit(widest + text)
        listOf(back to canGoBack, next to canGoForward).forEach { (view, can) ->
            view.visibility = if (arrows) View.VISIBLE else View.INVISIBLE
            view.isEnabled = arrows && can
            view.alpha = if (can) 0.8f else 0.2f
        }
        back.setOnClickListener { onStep(-1) }
        next.setOnClickListener { onStep(1) }
        if (onCycle != null) {
            label.setTextColor(ColorUtils.setAlphaComponent(ink, 230))
            label.setTypeface(null, Typeface.BOLD)
            label.background = GradientDrawable().apply {
                cornerRadius = Style.radiusSmall
                setColor(ColorUtils.setAlphaComponent(ink, 22))
            }
            label.setOnClickListener { onCycle() }
            label.isClickable = true
        } else {
            label.setTextColor(ColorUtils.setAlphaComponent(ink, 150))
            label.setTypeface(null, Typeface.NORMAL)
            label.background = null
            label.setOnClickListener(null)
            label.isClickable = false
        }
    }

    /** Changes only the label's text (widening its slot if it has to) */
    fun relabel(text: String) {
        label.text = text
        fit(listOf(text))
    }

    private fun fit(texts: List<String>) {
        // Measured bold, as the tappable label is drawn, so it fits either way
        val paint = android.text.TextPaint(label.paint).apply { typeface = Typeface.DEFAULT_BOLD }
        val width = ceil(texts.maxOf { paint.measureText(it) }).toInt() + 2 * LABEL_PAD.dpToPx() + 2.dpToPx()
        if (width > slot) {
            slot = width
            label.layoutParams = (label.layoutParams as LayoutParams).apply { this.width = slot }
        }
    }

    private companion object {
        const val LABEL_PAD = 8
    }
}

/**
 * A card's header row: the title on the left and what's on its right ([CardPageFragment.Card.headerEnd])
 * on the same line when the title fits beside it; otherwise the right part goes under the title, on the
 * right, so the title never wraps because of it.
 */
internal class CardHeaderRow(context: Context) : ViewGroup(context) {

    private val gap = 4.dpToPx()
    private var stacked = false

    /** Title style Tag: the title's a tab at the top-left (the card draws it) and what's on its right goes under it, inside the bubble */
    var tabbed = false
        set(value) {
            field = value
            requestLayout()
        }

    /** Title style Divider: a line this colour under the title, 8dp below it */
    var divider: Int? = null
        set(value) {
            field = value
            setWillNotDraw(value == null)
            requestLayout()
            invalidate()
        }

    /** Title side Right (Settings › Cards): the title on the right, what was on its right on the left */
    var swapped = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** Lays [v] out at [left] (from the left, or mirrored from the right when [swapped]) */
    private fun place(v: View, left: Int, top: Int, width: Int) {
        val x = if (swapped) width - left - v.measuredWidth else left
        v.layout(x, top, x + v.measuredWidth, top + v.measuredHeight)
    }

    private val dividerGap get() = if (divider != null) 9.dpToPx() else 0
    private val tabGap = 12.dpToPx()
    private val linePaint = android.graphics.Paint()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val title = getChildAt(0)
        val end = getChildAt(1)
        val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        var endWidth = 0
        var endHeight = 0
        if (end != null && end.visibility != GONE) {
            end.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), unspecified)
            endWidth = end.measuredWidth
            endHeight = end.measuredHeight
            if (endWidth == 0) endHeight = 0
        }
        if (tabbed) {
            // The tab is as wide as its title, up to the row
            title.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), unspecified)
            val height = title.measuredHeight + if (endHeight > 0) tabGap + endHeight else 0
            setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
            return
        }
        // The title's width on one line
        title.measure(unspecified, unspecified)
        stacked = endWidth > 0 && title.measuredWidth + endWidth > width
        val height = if (stacked) {
            title.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), unspecified)
            title.measuredHeight + gap + endHeight
        } else {
            title.measure(MeasureSpec.makeMeasureSpec(width - endWidth, MeasureSpec.EXACTLY), unspecified)
            maxOf(title.measuredHeight, endHeight)
        }
        setMeasuredDimension(width, resolveSize(height + dividerGap, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        val title = getChildAt(0)
        val end = getChildAt(1)
        if (tabbed) {
            place(title, 0, 0, width)
            if (end != null && end.visibility != GONE) place(end, width - end.measuredWidth, title.measuredHeight + tabGap, width)
        } else if (stacked) {
            place(title, 0, 0, width)
            place(end, width - end.measuredWidth, title.measuredHeight + gap, width)
        } else {
            val height = b - t - dividerGap
            place(title, 0, (height - title.measuredHeight) / 2, width)
            if (end != null && end.visibility != GONE) place(end, width - end.measuredWidth, (height - end.measuredHeight) / 2, width)
        }
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        val color = divider ?: return
        if (tabbed) return
        linePaint.color = color
        canvas.drawRect(0f, (height - 1.dpToPx()).toFloat(), width.toFloat(), height.toFloat(), linePaint)
    }
}

/** A mode's name in a card's header */
internal fun CardPageFragment.modeName(mode: PeriodMode): String = when (mode.span) {
    PeriodMode.Span.DAY -> getString(R.string.period_day)
    PeriodMode.Span.WEEK, PeriodMode.Span.CALENDAR_WEEK -> getString(R.string.period_week)
    PeriodMode.Span.MONTH, PeriodMode.Span.CALENDAR_MONTH -> getString(R.string.period_month)
    PeriodMode.Span.YEAR -> getString(R.string.period_year)
    PeriodMode.Span.ALL -> getString(R.string.period_all)
    PeriodMode.Span.DAYS -> getString(R.string.period_days, mode.days)
}
