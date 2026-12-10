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
import app.olauncher.helper.getColorFromAttr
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
 * - [TAGS]: grey tabs hanging off the bubble's bottom-right edge: one tab holding every option, or a tab
 *   per option ([CardLook.tagMode]); a period is always one `‹ Month ›` tab.
 */
enum class ControlStyle(val label: Int) {
    CORNER(R.string.card_controls_corner),
    FOOTER(R.string.card_controls_footer),
    BAR(R.string.card_controls_bar),
    TITLE(R.string.card_controls_title),
    TAGS(R.string.card_controls_tags),
}

/** The [ControlStyle] picked in Settings (Corner unless changed) */
object CardControls {
    private const val KEY = "style"

    /** Kept in memory with Settings › Cards' other choices (same prefs) */
    fun style(context: Context): ControlStyle = CardLook.read(context, KEY, ControlStyle.CORNER)

    fun set(context: Context, style: ControlStyle) = CardLook.write(context, KEY, style)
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
    tagRow?.let { it.removeAllViews(); it.isVisible = false }
    (root as? CardRoot)?.tags = emptyList()
    if (toggle == null && period == null) return
    // A card with toggles keeps one height across them
    holdHeight()

    when (style) {
        ControlStyle.CORNER -> {
            headerEnd.isVisible = true
            toggle?.let { t ->
                t.options.forEachIndexed { i, option ->
                    val view = textView(Style.TEXT_SMALL, if (i == t.selected) 255 else 120).apply {
                        text = option
                        isSingleLine = true
                        gravity = Gravity.CENTER
                        if (i == t.selected) setTypeface(null, Typeface.BOLD)
                        setPadding(8.dpToPx(), 4.dpToPx(), if (i == t.options.lastIndex && period == null) 0 else 2.dpToPx(), 4.dpToPx())
                        setOnClickListener { if (i != t.selected) act { t.onSelect(i) } }
                    }
                    // As wide as when it's picked (bold), so picking never moves the others
                    headerEnd.addView(view, LinearLayout.LayoutParams(fixedWidth(view, "corner$i", listOf(option)), ViewGroup.LayoutParams.WRAP_CONTENT))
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
        ControlStyle.TAGS -> renderTags(toggle, period, ink, ::act)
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
    (root as? CardRoot)?.bar = this
    // Right under the header
    root.addView(this, 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
}

private fun CardPageFragment.Card.setBarMargins(bar: View, top: Int, bottom: Int) {
    // Under a divider the header ends in its own gap
    @Suppress("NAME_SHADOWING") val top = if (dividerTitle) 0 else top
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

/**
 * Tags style: grey tabs along the bubble's bottom edge, on the side away from the title (Settings › Cards):
 * One tab holding every option (a period one ‹ Week › tab), Separate tabs per option with a period as
 * ‹ | Week | › (the picked tab in the bubble's own colour), or Spread, those tabs across the whole bottom
 * edge; Normal or Large. No tag ever changes width or place when a toggle is pressed or a period
 * stepped: each label sits in a slot fitting every label it can show ([fixedWidth]), Spread's tabs share
 * the edge evenly, and hidden arrows (All) keep their room.
 */
private fun CardPageFragment.Card.renderTags(toggle: ToggleUi?, period: PeriodUi?, ink: Int, act: (() -> Unit) -> Unit) {
    val size = CardLook.tagSize(context)
    val row = ensureTagRow(size)
    row.isVisible = true
    val mode = CardLook.tagMode(context)
    val spread = mode == TagMode.SPREAD
    val split = mode != TagMode.ONE
    row.spread = spread
    val many = (toggle?.options?.size ?: 0) >= 4
    val pad = (if (many) 7 else size.padDp).dpToPx()
    val innerPad = size.innerPadDp.dpToPx()
    val textSp = if (many) size.manyTextSp else size.textSp
    row.gap = (if (many) 4 else 6).dpToPx()
    val tabs = mutableListOf<View>()
    val picked = mutableSetOf<View>()
    val fixed = mutableSetOf<View>()
    fun tab(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(pad, 0, pad, 0)
    }
    fun option(text: String, on: Boolean, onTap: (() -> Unit)?) = textView(textSp, if (on) 255 else 140).apply {
        this.text = text
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
        gravity = Gravity.CENTER
        if (on) setTypeface(null, Typeface.BOLD)
        setPadding(innerPad, 0, innerPad, 0)
        if (onTap != null) setOnClickListener { onTap() }
    }
    // A label as wide as the widest it can show (centred in it), so pressing or stepping never resizes it;
    // in a Spread tab the tab's width is fixed already and the label fills it
    fun slot(view: TextView, key: String, labels: List<String>) = LinearLayout.LayoutParams(
        if (spread && split) ViewGroup.LayoutParams.MATCH_PARENT else fixedWidth(view, key, labels), ViewGroup.LayoutParams.MATCH_PARENT)
    fun add(view: View, width: Int = ViewGroup.LayoutParams.WRAP_CONTENT) {
        row.addView(view, LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            if (tabs.isNotEmpty()) marginStart = row.gap
        })
        tabs += view
    }
    toggle?.let { t ->
        if (split) t.options.forEachIndexed { i, o ->
            val on = i == t.selected
            add(tab().apply {
                val view = option(o, on) { if (!on) act { t.onSelect(i) } }
                addView(view, slot(view, "option$i", listOf(o)))
            }.also { if (on) picked += it })
        } else add(tab().apply {
            t.options.forEachIndexed { i, o ->
                val on = i == t.selected
                val view = option(o, on) { if (!on) act { t.onSelect(i) } }
                addView(view, slot(view, "option$i", listOf(o)).apply {
                    if (i > 0) marginStart = 4.dpToPx()
                })
            }
        })
    }
    period?.let { p ->
        fun arrow(symbol: String, description: Int) = option(symbol, true, null).apply {
            textSize = size.arrowSp
            // ‹ › sit low in the font: lift them to the label's middle
            includeFontPadding = false
            setPadding(6.dpToPx(), 0, 6.dpToPx(), (if (size == TagSize.LARGE) 3 else 2).dpToPx())
            contentDescription = context.getString(description)
        }
        val back = arrow("‹", R.string.previous_period)
        val next = arrow("›", R.string.next_period)
        val label = option(p.label, true, p.onCycle?.let { c -> { act(c) } }).apply { setTypeface(null, Typeface.BOLD) }
        val labelParams = slot(label, "period", p.widest + p.label)
        fun wrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        if (split) {
            // [‹] [Week] [›]: the arrows' own tags (a fixed width) take the taps; the label's is the picked one
            val arrowWidth = (if (spread) size.spreadArrowWidthDp else size.arrowWidthDp).dpToPx()
            fun arrowTab(arrow: TextView) = tab().apply {
                setPadding(0, 0, 0, 0)
                addView(arrow, wrap())
                contentDescription = arrow.contentDescription
                arrow.isClickable = false
                arrow.isFocusable = false
            }
            val backTab = arrowTab(back)
            val nextTab = arrowTab(next)
            add(backTab, arrowWidth)
            add(tab().apply { addView(label, labelParams) }.also { picked += it })
            add(nextTab, arrowWidth)
            setArrows(backTab, nextTab, p, act)
            fixed += backTab
            fixed += nextTab
        } else add(tab().apply {
            setArrows(back, next, p, act)
            addView(back, wrap())
            addView(label, labelParams)
            addView(next, wrap())
        })
    }
    row.fixed = fixed
    (root as? CardRoot)?.let {
        it.pickedTags = picked
        it.tags = tabs
    }
}

/**
 * The width (px) of a toggle label's slot: the widest of [labels] in [view]'s text drawn bold, with its
 * padding, and never less than this card's slot [key] has been (so stepping to a longer label once
 * keeps the slot from shrinking back). Kept per card in [CardPageFragment.Card.slots].
 */
internal fun CardPageFragment.Card.fixedWidth(view: TextView, key: String, labels: List<String>): Int {
    val paint = android.text.TextPaint(view.paint).apply { typeface = Typeface.create(view.typeface, Typeface.BOLD) }
    val width = app.olauncher.helper.TagFit.widest(labels, view.paddingLeft + view.paddingRight + 1.dpToPx(),
        slots["$key@${view.textSize}"] ?: 0) { paint.measureText(it) }
    slots["$key@${view.textSize}"] = width
    return width
}

/** The bottom tags' row: last in the card, its top the bubble's bottom edge, the tags on the side away from the title */
private fun CardPageFragment.Card.ensureTagRow(size: TagSize): TagRow {
    val row = tagRow ?: TagRow(context).apply {
        tagRow = this
        root.updatePaddingBottom(0)
        root.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, CardLook.tagHeight(context)).apply {
            topMargin = 14.dpToPx()
            // Clear of the bubble's round corners
            rightMargin = CardLook.tabInset - root.paddingRight
            leftMargin = CardLook.tabInset - root.paddingLeft
        })
        (root as? CardRoot)?.footer = this
    }
    row.gravity = if (CardLook.swapped(context)) Gravity.START else Gravity.END
    val params = row.layoutParams as LinearLayout.LayoutParams
    val height = size.heightDp.dpToPx()
    if (params.height != height) {
        params.height = height
        row.layoutParams = params
    }
    return row
}

/**
 * The bottom tags' row. Packed, the tags keep their own widths at one side; [spread], they split the
 * whole width evenly ([app.olauncher.helper.TagFit.spread]) with [gap] between, except [fixed] ones
 * (arrow tags), which keep their set width while the rest share what's left.
 */
internal class TagRow(context: Context) : LinearLayout(context) {
    var spread = false
    var gap = 0
    var fixed: Set<View> = emptySet()

    init {
        orientation = HORIZONTAL
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (spread && childCount > 0) {
            val total = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
            var fixedWidth = 0
            var fixedCount = 0
            for (i in 0 until childCount) {
                val kid = getChildAt(i)
                if (kid in fixed) {
                    fixedWidth += (kid.layoutParams as LayoutParams).width
                    fixedCount++
                }
            }
            val shared = childCount - fixedCount
            val widths = app.olauncher.helper.TagFit.spread(total - fixedWidth - gap * fixedCount, shared, gap)
            var w = 0
            for (i in 0 until childCount) {
                val kid = getChildAt(i)
                if (kid in fixed) continue
                (kid.layoutParams as LayoutParams).width = widths[w++]
            }
        } else if (childCount > 0 && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            // Too wide for the bubble's flat edge (a long period label on a small screen): the widest tag that
            // isn't an arrow gives up the overflow and its label ellipsizes, rather than running into the corner
            val total = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
            val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            var used = 0
            var widest: View? = null
            for (i in 0 until childCount) {
                val kid = getChildAt(i)
                kid.measure(free, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(heightMeasureSpec), MeasureSpec.AT_MOST))
                used += kid.measuredWidth + (kid.layoutParams as LayoutParams).marginStart
                if (kid !in fixed && (widest == null || kid.measuredWidth > widest.measuredWidth)) widest = kid
            }
            val over = used - total
            if (over > 0 && widest != null) {
                (widest.layoutParams as LayoutParams).width = maxOf(0, widest.measuredWidth - over)
                (widest as? ViewGroup)?.let { tab ->
                    for (i in 0 until tab.childCount) {
                        val label = tab.getChildAt(i)
                        if (label is TextView && label.layoutParams.width > 0) {
                            (label.layoutParams as LinearLayout.LayoutParams).apply { width = 0; weight = 1f }
                        }
                    }
                }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

private fun View.updatePaddingBottom(bottom: Int) = setPadding(paddingLeft, paddingTop, paddingRight, bottom)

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
        view.alpha = if (can) 0.85f else 0.22f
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
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0f
        this.color = this@DottedUnderline.color
    }

    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        fm?.let { paint.getFontMetricsInt(it) }
        return paint.measureText(text, start, end).roundToInt()
    }

    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        canvas.drawText(text, start, end, x, y.toFloat(), paint)
        val stroke = paint.textSize / 11f
        // One paint, its dashes made again only when the text size changes
        if (stroke != line.strokeWidth) {
            line.strokeWidth = stroke
            line.pathEffect = DashPathEffect(floatArrayOf(stroke * 1.2f, stroke * 1.6f), 0f)
        }
        val lineY = y + paint.descent() * 0.6f
        canvas.drawLine(x, lineY, x + paint.measureText(text, start, end), lineY, line)
    }
}


/**
 * What a card in a shorter toggle state does with the room its held height leaves ([CardRoot.held]):
 * - [SPREAD] (the default): its parts are spaced evenly down the card, not all the gap at the bottom.
 * - [STRETCH]: the [CardRoot.grow] view (a chart's [StatSceneView], a map) gets the room; a scene reads
 *   it as [StatSceneView.Scene.room] and grows into it (a builder that doesn't is centred in it).
 * - [ROWS]: as [STRETCH], for lists: the list keeps its rows at the top and the room under them is blank
 *   rows of the same height (a scene list draws them as empty data points, as [CardPageFragment.horizontalBars]).
 */
enum class CardFill { SPREAD, STRETCH, ROWS }

/**
 * A card's outer layout: a column that keeps its control footer (once there is one) last, whatever's
 * added later, and in Title style takes taps on the left and right edges of its body (under the header)
 * to step the period, with faint ‹ › there while they can.
 *
 * It also holds the card at one height across its toggle states: once a card has toggles ([holds]), it
 * never gets shorter than [held] (the tallest state, measured by [CardPageFragment.Card] when it's
 * drawn, and any taller one seen since), and a shorter state fills the room as [fill] says. The picked
 * point's details ([transient]) come and go on top of that.
 *
 * With a Tag title ([titleTab]) or bottom Tags ([tags]) it draws the bubble itself: the body with grey
 * tabs joined to its top-left and bottom-right edges, one outline round them all.
 */
internal class CardRoot(context: Context) : LinearLayout(context) {

    /** The control footer (or the bottom tags' row), kept last */
    var footer: View? = null

    /** Under the header and staying with it at the top (a bar of controls) */
    var bar: View? = null

    /** Title style's tap strips: which way each can go, and what a tap does (-1 back, 1 on) */
    class Edges(val canBack: Boolean, val canForward: Boolean, val ink: Int, val onStep: (Int) -> Unit)

    var edges: Edges? = null
        set(value) {
            field = value
            updateWillNotDraw()
            invalidate()
        }

    // --- One height across toggle states ---

    /** Whether the card holds its height (it has toggles) */
    var holds = false

    /** The height held (px, at [heldWidth]); 0 until measured */
    var held = 0
    var heldWidth = 0

    var fill = CardFill.SPREAD

    /** What gets the room with [CardFill.STRETCH] and [CardFill.ROWS] */
    var grow: View? = null

    /** Shown over and above the held height (the picked point's details) */
    var transient: View? = null

    /** Parts that stay at the bottom when the room's spread (a Show more, the card's buttons) */
    val anchored = java.util.Collections.newSetFromMap(java.util.WeakHashMap<View, Boolean>())

    /** While each state is measured off screen: nothing's held */
    var measuring = false

    /** The card's own height at the last measure, without the room or [transient] */
    var natural = 0
        private set

    private var spreadExtra = 0

    private fun outer(v: View): Int {
        if (v.visibility == GONE) return 0
        val p = v.layoutParams as? MarginLayoutParams
        return v.measuredHeight + (p?.topMargin ?: 0) + (p?.bottomMargin ?: 0)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        spreadExtra = 0
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val width = measuredWidth
        val extraTransient = transient?.takeIf { it.parent === this }?.let(::outer) ?: 0
        natural = measuredHeight - extraTransient
        if (measuring || !holds) return
        if (width != heldWidth) {
            heldWidth = width
            held = 0
        }
        held = app.olauncher.helper.CardFit.held(listOf(natural), held)
        val extra = held - natural
        if (extra <= 0) return
        val g = grow?.takeIf { fill != CardFill.SPREAD && it.visibility != GONE && it.parent === this }
        if (g != null) {
            g.measure(MeasureSpec.makeMeasureSpec(g.measuredWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(g.measuredHeight + extra, MeasureSpec.EXACTLY))
        } else spreadExtra = extra
        setMeasuredDimension(width, measuredHeight + extra)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val extra = spreadExtra
        if (extra <= 0) return
        val header = getChildAt(0)
        val children = (0 until childCount).map(::getChildAt).filter { it.visibility != GONE }
        val bottom = children.filter { it === footer || it in anchored }
        val body = children.filter { it !== header && it !== bar && it !in bottom }
        val offsets = app.olauncher.helper.CardFit.spread(extra, body.size)
        body.forEachIndexed { i, v -> v.offsetTopAndBottom(offsets[i]) }
        bottom.forEach { it.offsetTopAndBottom(extra) }
    }

    // --- Tag title and bottom tags ---

    /** The title, when it's drawn in a tab out of the bubble's top */
    var titleTab: View? = null
        set(value) {
            field = value
            updateWillNotDraw()
            invalidate()
        }

    /** The bottom tags, and which of them stand out as picked (Separate tags: in the bubble's own colour) */
    var tags: List<View> = emptyList()
        set(value) {
            field = value
            updateWillNotDraw()
            invalidate()
        }
    var pickedTags: Set<View> = emptySet()

    /** Whether the bubble is drawn here rather than by the background */
    private val shaped get() = titleTab != null || tags.isNotEmpty()

    private var plainBackground: android.graphics.drawable.Drawable? = null

    private fun updateWillNotDraw() {
        if (shaped && background != null) {
            plainBackground = background
            background = null
        } else if (!shaped && background == null && plainBackground != null) {
            background = plainBackground
            plainBackground = null
        }
        setWillNotDraw(edges == null && !shaped)
    }

    private val bubbleColor = context.getColorFromAttr(R.attr.primaryShadeDarkColor)
    private val strokeColor = context.getColorFromAttr(R.attr.primaryColorTrans50)
    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.5f * context.resources.displayMetrics.density
    }

    private fun rectOf(v: View): android.graphics.RectF {
        val r = android.graphics.Rect(0, 0, v.width, v.height)
        offsetDescendantRectToMyCoords(v, r)
        return android.graphics.RectF(r)
    }

    override fun onDraw(canvas: Canvas) {
        if (shaped) drawBubble(canvas)
        super.onDraw(canvas)
    }

    private fun drawBubble(canvas: Canvas) {
        val w = width.toFloat()
        val radius = Style.radiusLarge
        val tabR = CardLook.tabRadius
        val tagR = if (tags.isEmpty()) tabR else CardLook.tagRadius(context)
        val title = titleTab?.takeIf { it.isShown || it.visibility == VISIBLE }?.let(::rectOf)
        val tagRects = tags.filter { it.visibility == VISIBLE && it.parent != null }.map { it to rectOf(it) }
        val top = title?.bottom ?: 0f
        val bottom = tagRects.minOfOrNull { it.second.top } ?: height.toFloat()
        if (bottom <= top) return
        // The shapes only change with the card's size, its tabs and which tags are picked
        val key = listOf(w, height, radius, tabR, tagR, title, tagRects.map { (view, r) -> r to (view in pickedTags) })
        val outline = if (key == bubbleKey) bubbleOutline!! else buildBubble(w, top, bottom, radius, tabR, tagR, title, tagRects).also { bubbleKey = key }
        fillPaint.color = bubbleColor
        canvas.drawPath(outline, fillPaint)
        if (bubbleOutsides.isNotEmpty()) {
            fillPaint.color = CardLook.tabColor(ink)
            bubbleOutsides.forEach { canvas.drawPath(it, fillPaint) }
        }
        strokePaint.color = strokeColor
        canvas.drawPath(outline, strokePaint)
    }

    /** The last bubble's outline and the unpicked tabs' parts outside its body, and what they were made for */
    private var bubbleKey: List<Any?>? = null
    private var bubbleOutline: android.graphics.Path? = null
    private var bubbleOutsides: List<android.graphics.Path> = emptyList()

    private fun buildBubble(w: Float, top: Float, bottom: Float, radius: Float, tabR: Float, tagR: Float, title: android.graphics.RectF?,
                            tagRects: List<Pair<View, android.graphics.RectF>>): android.graphics.Path {
        val body = android.graphics.Path().apply {
            addRoundRect(android.graphics.RectF(0f, top, w, bottom), radius, radius, android.graphics.Path.Direction.CW)
        }
        // Tabs overlap the body by a corner's worth, so their union with it is one smooth outline
        val tabs = mutableListOf<Pair<android.graphics.Path, Boolean>>()
        title?.let { t ->
            tabs += android.graphics.Path().apply {
                addRoundRect(android.graphics.RectF(t.left, t.top, t.right, top + tabR),
                    floatArrayOf(tabR, tabR, tabR, tabR, 0f, 0f, 0f, 0f), android.graphics.Path.Direction.CW)
            } to false
        }
        tagRects.forEach { (view, t) ->
            tabs += android.graphics.Path().apply {
                addRoundRect(android.graphics.RectF(t.left, bottom - tagR, t.right, t.bottom),
                    floatArrayOf(0f, 0f, 0f, 0f, tagR, tagR, tagR, tagR), android.graphics.Path.Direction.CW)
            } to (view in pickedTags)
        }
        val outline = android.graphics.Path(body)
        tabs.forEach { (path, _) -> outline.op(path, android.graphics.Path.Op.UNION) }
        bubbleOutsides = tabs.filter { !it.second }.map { (path, _) -> android.graphics.Path(path).apply { op(body, android.graphics.Path.Op.DIFFERENCE) } }
        bubbleOutline = outline
        return outline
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

