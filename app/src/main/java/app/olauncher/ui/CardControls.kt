package app.olauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import app.olauncher.R
import app.olauncher.helper.dpToPx
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * How every card draws its toggles (its period control and plain choices like Places | Suggested),
 * picked in Settings as "Card controls":
 * - [CORNER]: `Title   ‹ label ›` in the header; plain choices as small tabs on its right.
 * - [FOOTER]: a bar along the card's bottom edge, `‹ | Week / 27 Nov – today | ›`; plain choices split it.
 * - [BAR]: a rounded bar under the title, big ‹ › at its ends, the period and its dates between;
 *   plain choices as a segmented control there.
 * - [TITLE]: the title is the toggle, `Apps · Week`; tapping it changes; the card body's edges step.
 */
enum class ControlStyle(val label: Int) {
    CORNER(R.string.card_controls_corner),
    FOOTER(R.string.card_controls_footer),
    BAR(R.string.card_controls_bar),
    TITLE(R.string.card_controls_title),
}

/** The [ControlStyle] picked in Settings (Corner unless changed) */
object CardControls {
    private const val PREFS = "card_controls"
    private const val KEY = "style"

    fun style(context: Context): ControlStyle =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?.let { name -> ControlStyle.entries.firstOrNull { it.name == name } } ?: ControlStyle.CORNER

    fun set(context: Context, style: ControlStyle) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, style.name).apply()
        app.olauncher.data.BackupManager.requestSync(context)
    }
}

/**
 * What a card's period control shows: [label] between the arrows in the corner (the period's name on
 * the present one, else its dates); [name] and [dates] where there's room for both (a bar, the footer,
 * the title). [widest] sizes the corner's label slot. With [arrows] off (All) the arrows are hidden.
 * [onCycle], if any, goes to the next mode; [onStep] gets -1 for ‹ and 1 for ›.
 */
internal data class PeriodUi(
    val label: String,
    val name: String,
    val dates: String?,
    val widest: List<String>,
    val arrows: Boolean,
    val canBack: Boolean,
    val canForward: Boolean,
    val onCycle: (() -> Unit)?,
    val onStep: (Int) -> Unit,
)

/** A card's plain choice: [options], the [selected] one, and what picking one does */
internal data class ToggleUi(val options: List<String>, val selected: Int, val onSelect: (Int) -> Unit)

/**
 * A new card titled [title] with a plain choice of [options] (drawn in the Card controls style picked in
 * Settings); [draw] fills it for the option picked, first now and again after every change. The choice
 * is kept by [key] (the title by default) while the page is open; it starts on [default]. Returns the card.
 *
 * ```
 * toggleCard(getString(R.string.places), listOf(getString(R.string.places), getString(R.string.suggested))) { card, picked ->
 *     if (picked == 0) drawPlaces(card) else drawSuggested(card)
 * }
 * ```
 */
internal fun CardPageFragment.toggleCard(
    title: String,
    options: List<String>,
    default: Int = 0,
    key: String = title,
    draw: (CardPageFragment.Card, Int) -> Unit,
): CardPageFragment.Card {
    val card = Card(title)
    fun redraw() {
        if (!isAdded) return
        val picked = (toggleStates[key] ?: default).coerceIn(0, options.lastIndex)
        card.segmentText(options, picked) {
            toggleStates[key] = it
            redraw()
        }
        draw(card, picked)
    }
    redraw()
    return card
}

/** The part of the card holding its controls, which stays put on screen when they change something */
internal fun CardPageFragment.Card.controlAnchor(): View =
    controlFooter?.takeIf { it.isVisible && CardControls.style(context) == ControlStyle.FOOTER } ?: root

/**
 * Draws the card's [CardPageFragment.Card.toggleUi] and [CardPageFragment.Card.periodUi] in the style
 * picked in Settings. Every change made through them keeps the part holding them where it was on screen.
 */
internal fun CardPageFragment.Card.renderControls() {
    val style = CardControls.style(context)
    val toggle = toggleUi
    val period = periodUi
    val page = page
    // Runs a change, then scrolls the page so the controls are where they were
    fun act(change: () -> Unit) = page.keepingPlace(controlAnchor(), change)
    val ink = page.ink

    // Clear every place, then fill the one in use
    if (style != ControlStyle.TITLE) {
        titleView.text = cardTitle
        titleView.setOnClickListener(null)
        titleView.isClickable = false
    }
    (root as? CardRoot)?.edges = null
    headerEnd.removeAllViews()
    controlBar?.let { it.removeAllViews(); it.isVisible = false }
    controlFooter?.let { it.removeAllViews(); it.isVisible = false }
    if (toggle == null && period == null) return

    when (style) {
        ControlStyle.CORNER -> {
            headerEnd.isVisible = true
            toggle?.let { t ->
                t.options.forEachIndexed { i, option ->
                    headerEnd.addView(textView(Style.TEXT_SMALL, if (i == t.selected) 255 else 120).apply {
                        text = option
                        if (i == t.selected) setTypeface(null, Typeface.BOLD)
                        setPadding(8.dpToPx(), 4.dpToPx(), if (i == t.options.lastIndex && period == null) 0 else 2.dpToPx(), 4.dpToPx())
                        setOnClickListener { if (i != t.selected) act { t.onSelect(i) } }
                    })
                }
            }
            period?.let { p ->
                val control = periodView ?: PeriodControl(context, ink).also { periodView = it }
                (control.parent as? ViewGroup)?.removeView(control)
                headerEnd.addView(control)
                control.show(p.label, p.widest, p.arrows, p.canBack, p.canForward, p.onCycle?.let { c -> { act(c) } }) { by -> act { p.onStep(by) } }
            }
        }
        ControlStyle.BAR -> {
            val bar = ensureBar()
            bar.isVisible = true
            setBarMargins(bar, top = (-6).dpToPx(), bottom = 12.dpToPx())
            toggle?.let { bar.addView(segmentedBar(it, ink) { i -> act { it.onSelect(i) } }) }
            period?.let { p ->
                bar.addView(periodBar(p, ink, ::act), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 48.dpToPx()).apply {
                    if (toggle != null) topMargin = 8.dpToPx()
                })
            }
        }
        ControlStyle.FOOTER -> {
            val footer = ensureFooter()
            footer.isVisible = true
            footer.addView(hairline(ink), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dpToPx()))
            toggle?.let { footer.addView(footerToggle(it, ink) { i -> act { it.onSelect(i) } }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 48.dpToPx())) }
            if (toggle != null && period != null) footer.addView(hairline(ink), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dpToPx()))
            period?.let { footer.addView(footerPeriod(it, ink, ::act), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 48.dpToPx())) }
        }
        ControlStyle.TITLE -> {
            val value: String?
            val tap: (() -> Unit)?
            if (toggle != null) {
                value = toggle.options.getOrNull(toggle.selected)
                tap = if (toggle.options.size > 1) ({ act { toggle.onSelect((toggle.selected + 1) % toggle.options.size) } }) else null
            } else {
                value = period?.name
                tap = period?.onCycle?.let { c -> { act(c) } }
            }
            titleView.text = SpannableStringBuilder(cardTitle).apply {
                // Not when the title already says it ("Last 14 days · 14 days")
                if (value != null && !cardTitle.contains(value, ignoreCase = true)) {
                    append(" · ")
                    val start = length
                    append(value)
                    if (tap != null) setSpan(DottedUnderline(ColorUtils.setAlphaComponent(ink, 150)), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            if (tap != null) titleView.setOnClickListener { tap() } else {
                titleView.setOnClickListener(null)
                titleView.isClickable = false
            }
            // Dates, small under the title, once stepped back (or the period's label beside a plain choice)
            val sub = when {
                period == null -> null
                toggle != null -> period.label
                period.canForward -> period.dates
                else -> null
            }
            if (sub != null) {
                val bar = ensureBar()
                bar.isVisible = true
                setBarMargins(bar, top = (-12).dpToPx(), bottom = 12.dpToPx())
                bar.addView(textView(Style.TEXT_SMALL, 150).apply { text = sub })
            }
            if (period != null && period.arrows) {
                (root as? CardRoot)?.edges = CardRoot.Edges(period.canBack, period.canForward, ink) { by -> act { period.onStep(by) } }
            }
        }
    }
}

private fun CardPageFragment.Card.ensureBar(): LinearLayout = controlBar ?: LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    controlBar = this
    // Right under the header
    root.addView(this, 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
}

private fun setBarMargins(bar: View, top: Int, bottom: Int) {
    val params = bar.layoutParams as LinearLayout.LayoutParams
    if (params.topMargin != top || params.bottomMargin != bottom) {
        params.topMargin = top
        params.bottomMargin = bottom
        bar.layoutParams = params
    }
}

private fun CardPageFragment.Card.ensureFooter(): LinearLayout = controlFooter ?: LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    controlFooter = this
    // Edge to edge along the card's bottom, past its padding
    root.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = 12.dpToPx()
        leftMargin = -root.paddingLeft
        rightMargin = -root.paddingRight
        bottomMargin = -root.paddingBottom
    })
    (root as? CardRoot)?.footer = this
    // It's drawn over the card's padding
    root.clipToPadding = false
}

private fun hairline(context: Context, ink: Int) = View(context).apply { setBackgroundColor(ColorUtils.setAlphaComponent(ink, 40)) }
private fun CardPageFragment.Card.hairline(ink: Int) = hairline(context, ink)

private fun CardPageFragment.Card.arrowView(symbol: String, size: Float, description: Int, ink: Int) = TextView(context, null, 0, R.style.TextLarge).apply {
    text = symbol
    textSize = size
    setTextColor(ink)
    includeFontPadding = false
    gravity = Gravity.CENTER
    contentDescription = context.getString(description)
}

/** ‹ and › for [p]: hidden on All (keeping their room), faded where they can't go */
private fun setArrows(back: View, next: View, p: PeriodUi, act: (() -> Unit) -> Unit) {
    listOf(Triple(back, p.canBack, -1), Triple(next, p.canForward, 1)).forEach { (view, can, by) ->
        view.visibility = if (p.arrows) View.VISIBLE else View.INVISIBLE
        view.isEnabled = p.arrows && can
        view.alpha = if (can) 0.85f else 0.2f
        view.setOnClickListener { act { p.onStep(by) } }
    }
}

/** The period's name over its dates; tapping it cycles when the card has more than one mode */
private fun CardPageFragment.Card.nameAndDates(p: PeriodUi, ink: Int, act: (() -> Unit) -> Unit) = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER
    addView(textView(Style.TEXT_BODY, 255).apply {
        text = p.name
        gravity = Gravity.CENTER
        isSingleLine = true
        setTypeface(null, Typeface.BOLD)
        includeFontPadding = false
    })
    p.dates?.let {
        addView(textView(12f, 150).apply {
            text = it
            gravity = Gravity.CENTER
            isSingleLine = true
            setPadding(0, 2.dpToPx(), 0, 0)
        })
    }
    p.onCycle?.let { cycle -> setOnClickListener { act(cycle) } }
    contentDescription = listOfNotNull(p.name, p.dates).joinToString(", ")
}

/** Bar style: a rounded bar, big ‹ and › at its ends, the period between */
private fun CardPageFragment.Card.periodBar(p: PeriodUi, ink: Int, act: (() -> Unit) -> Unit) = LinearLayout(context).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    background = GradientDrawable().apply {
        cornerRadius = 14.dpToPx().toFloat()
        setColor(ColorUtils.setAlphaComponent(ink, 20))
    }
    val back = arrowView("‹", 26f, R.string.previous_period, ink)
    val next = arrowView("›", 26f, R.string.next_period, ink)
    setArrows(back, next, p, act)
    addView(back, LinearLayout.LayoutParams(48.dpToPx(), ViewGroup.LayoutParams.MATCH_PARENT))
    addView(nameAndDates(p, ink, act), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
    addView(next, LinearLayout.LayoutParams(48.dpToPx(), ViewGroup.LayoutParams.MATCH_PARENT))
}

/** Bar style for a plain choice: a full-width segmented control */
private fun CardPageFragment.Card.segmentedBar(t: ToggleUi, ink: Int, pick: (Int) -> Unit) = LinearLayout(context).apply {
    orientation = LinearLayout.HORIZONTAL
    background = GradientDrawable().apply {
        cornerRadius = 12.dpToPx().toFloat()
        setColor(ColorUtils.setAlphaComponent(ink, 20))
    }
    setPadding(3.dpToPx(), 3.dpToPx(), 3.dpToPx(), 3.dpToPx())
    t.options.forEachIndexed { i, option ->
        val on = i == t.selected
        addView(textView(Style.TEXT_SMALL, if (on) 255 else 150).apply {
            text = option
            gravity = Gravity.CENTER
            isSingleLine = true
            setPadding(4.dpToPx(), 9.dpToPx(), 4.dpToPx(), 9.dpToPx())
            if (on) {
                setTypeface(null, Typeface.BOLD)
                background = GradientDrawable().apply {
                    cornerRadius = 9.dpToPx().toFloat()
                    setColor(ColorUtils.setAlphaComponent(ink, 42))
                }
            }
            setOnClickListener { if (!on) pick(i) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
}

/** Footer style: ‹ | the period | › along the card's bottom edge */
private fun CardPageFragment.Card.footerPeriod(p: PeriodUi, ink: Int, act: (() -> Unit) -> Unit) = LinearLayout(context).apply {
    orientation = LinearLayout.HORIZONTAL
    val back = arrowView("‹", 24f, R.string.previous_period, ink)
    val next = arrowView("›", 24f, R.string.next_period, ink)
    setArrows(back, next, p, act)
    addView(back, LinearLayout.LayoutParams(56.dpToPx(), ViewGroup.LayoutParams.MATCH_PARENT))
    addView(hairline(ink), LinearLayout.LayoutParams(1.dpToPx(), ViewGroup.LayoutParams.MATCH_PARENT))
    addView(nameAndDates(p, ink, act), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
    addView(hairline(ink), LinearLayout.LayoutParams(1.dpToPx(), ViewGroup.LayoutParams.MATCH_PARENT))
    addView(next, LinearLayout.LayoutParams(56.dpToPx(), ViewGroup.LayoutParams.MATCH_PARENT))
}

/** Footer style for a plain choice: the footer split into equal parts */
private fun CardPageFragment.Card.footerToggle(t: ToggleUi, ink: Int, pick: (Int) -> Unit) = LinearLayout(context).apply {
    orientation = LinearLayout.HORIZONTAL
    t.options.forEachIndexed { i, option ->
        if (i > 0) addView(hairline(ink), LinearLayout.LayoutParams(1.dpToPx(), ViewGroup.LayoutParams.MATCH_PARENT))
        val on = i == t.selected
        addView(textView(Style.TEXT_BODY, if (on) 255 else 110).apply {
            text = option
            gravity = Gravity.CENTER
            isSingleLine = true
            if (on) setTypeface(null, Typeface.BOLD)
            setOnClickListener { if (!on) pick(i) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
    }
}

/** A dotted line under text that can be tapped (Title style's choice) */
private class DottedUnderline(private val color: Int) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        fm?.let { paint.getFontMetricsInt(it) }
        return paint.measureText(text, start, end).roundToInt()
    }

    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        canvas.drawText(text, start, end, x, y.toFloat(), paint)
        val stroke = paint.textSize / 11f
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            this.color = this@DottedUnderline.color
            pathEffect = DashPathEffect(floatArrayOf(stroke * 1.2f, stroke * 1.6f), 0f)
        }
        val lineY = y + paint.descent() * 0.6f
        canvas.drawLine(x, lineY, x + paint.measureText(text, start, end), lineY, line)
    }
}

/**
 * A card's outer layout: a column that keeps its control footer (once there is one) last, whatever's
 * added later, and in Title style takes taps on the left and right edges of its body (under the header)
 * to step the period, with faint ‹ › there while they can.
 */
internal class CardRoot(context: Context) : LinearLayout(context) {

    /** The control footer, kept last */
    var footer: View? = null

    /** Title style's tap strips: which way each can go, and what a tap does (-1 back, 1 on) */
    class Edges(val canBack: Boolean, val canForward: Boolean, val ink: Int, val onStep: (Int) -> Unit)

    var edges: Edges? = null
        set(value) {
            field = value
            setWillNotDraw(value == null && background == null)
            invalidate()
        }

    override fun addView(child: View, index: Int, params: ViewGroup.LayoutParams) {
        val last = footer
        var at = index
        if (last != null && child !== last && last.parent === this) {
            val footerAt = indexOfChild(last)
            if (at < 0 || at > footerAt) at = footerAt
        }
        super.addView(child, at, params)
    }

    private val strip = 40.dpToPx()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downSide = 0
    private var downX = 0f
    private var downY = 0f

    /** Where the body starts: under the header row (and anything right under it, like Title style's dates) */
    private fun bodyTop(): Int = getChildAt(0)?.bottom ?: 0

    private fun sideAt(x: Float, y: Float): Int {
        val e = edges ?: return 0
        if (y < bodyTop() || y > height - paddingBottom) return 0
        return when {
            x < strip && e.canBack -> -1
            x > width - strip && e.canForward -> 1
            else -> 0
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            downSide = sideAt(ev.x, ev.y)
            downX = ev.x
            downY = ev.y
            return downSide != 0
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (downSide == 0) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (hypot(ev.x - downX, ev.y - downY) > slop) downSide = 0
            MotionEvent.ACTION_UP -> {
                val side = downSide
                downSide = 0
                edges?.onStep?.invoke(side)
            }
            MotionEvent.ACTION_CANCEL -> downSide = 0
        }
        return true
    }

    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 26 * context.resources.displayMetrics.scaledDensity
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val e = edges ?: return
        arrowPaint.color = ColorUtils.setAlphaComponent(e.ink, 80)
        val top = bodyTop()
        val bottom = (footer?.takeIf { it.isVisible }?.top ?: height) - paddingBottom
        if (bottom <= top) return
        val y = (top + bottom) / 2f - (arrowPaint.descent() + arrowPaint.ascent()) / 2
        val inset = paddingLeft / 2f
        if (e.canBack) canvas.drawText("‹", inset, y, arrowPaint)
        if (e.canForward) canvas.drawText("›", width - inset, y, arrowPaint)
    }
}
