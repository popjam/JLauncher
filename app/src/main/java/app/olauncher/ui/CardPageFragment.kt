package app.olauncher.ui

import android.os.Bundle
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.helper.Formats
import app.olauncher.R
import app.olauncher.helper.Arrangement
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.setStatDot
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A page of cards, each a title with options on its right, a drawing ([StatSceneView]) and what's
 * picked in it. Stat pages and Home build theirs from these.
 */
abstract class CardPageFragment : Fragment() {

    private companion object {
        const val HIDE_CARD = "hideCard"
    }

    /** Where cards go, in order */
    internal abstract val cards: LinearLayout

    /** Each card's period choice ([periodNav]) by its key, kept while the page is open */
    internal val periodStates = mutableMapOf<String, PeriodState>()

    /** Each [toggleCard]'s choice by its key, kept while the page is open */
    internal val toggleStates = mutableMapOf<String, Int>()

    /** What [periodNav] saves this page's cards' period modes by: the same for every page of a kind */
    internal open val periodPage: String get() = arrangeName ?: javaClass.simpleName

    // --- Moving cards: holding a card's title and dragging it to another place, or to Hide ---

    /** Where this page's card order is kept in [Arrangement]; null when its cards don't move */
    internal open val arrangeName: String? = null

    /** The key a new card titled [title] is kept by: its title, numbered if the page has two */
    internal open fun keyForCard(title: String): String? {
        val same = (0 until cards.childCount).count { cardKeys[cards.getChildAt(it)]?.substringBefore('#') == title }
        return if (same == 0) title else "$title#${same + 1}"
    }

    /** What a hidden card is called, to bring it back */
    internal open fun cardLabel(key: String): String = key.substringBefore('#')

    /** Hides the card kept as [key]; by default it's just kept hidden in [Arrangement] and taken off */
    internal open fun hideCard(key: String, root: View) {
        val name = arrangeName ?: return
        val context = requireContext()
        Arrangement.save(context, name, savedOrder(name), Arrangement.hidden(context, name) + key)
        root.isVisible = false
        hiddenFooter()
    }

    /** Brings back the hidden cards in [keys] */
    internal open fun unhideCards(keys: Set<String>) {
        val name = arrangeName ?: return
        val context = requireContext()
        Arrangement.save(context, name, savedOrder(name), Arrangement.hidden(context, name) - keys)
        (0 until cards.childCount).map { cards.getChildAt(it) }.forEach { if (cardKeys[it] in keys) it.isVisible = true }
        hiddenFooter()
    }

    /** The hidden cards this page could bring back */
    internal open fun hiddenKeys(): List<String> {
        val name = arrangeName ?: return emptyList()
        val hidden = Arrangement.hidden(requireContext(), name)
        return (0 until cards.childCount).mapNotNull { cardKeys[cards.getChildAt(it)] }.filter { it in hidden }
    }

    internal val cardKeys = java.util.WeakHashMap<android.view.View, String>()

    /** The cards with keys, in their order now */
    private fun keyedCards() = (0 until cards.childCount).map { cards.getChildAt(it) }.filter { cardKeys[it] != null }

    /** What's saved for [name], with the page's cards as they are now put in it */
    private fun savedOrder(name: String): List<String> {
        val context = requireContext()
        val old = prefsOrder(name)
        val now = keyedCards().map { cardKeys.getValue(it) }
        // Cards not on the page now keep their place among the others
        return Arrangement.merge(old + now.filter { it !in old }, now)
    }

    private fun prefsOrder(name: String): List<String> =
        requireContext().also { app.olauncher.helper.Arrangement.applyRenames(it) }.getSharedPreferences(Arrangement.PREFS, android.content.Context.MODE_PRIVATE).getString("$name.order", null)
            ?.split(',')?.filter { it.isNotEmpty() }.orEmpty()

    /**
     * Puts the page's cards in their kept order and hides the hidden ones; call once they're all
     * there. New cards turn up where they'd naturally be.
     */
    internal fun arrangeCards() {
        val name = arrangeName ?: return
        val context = requireContext()
        val keyed = keyedCards()
        if (keyed.isEmpty()) return
        val byKey = keyed.associateBy { cardKeys.getValue(it) }
        val order = Arrangement.merge(keyed.map { cardKeys.getValue(it) }, prefsOrder(name))
        val hidden = Arrangement.hidden(context, name)
        app.olauncher.assistant.AssistantCards.seen(context, name, keyed.map { cardKeys.getValue(it) })
        val places = keyed.map { cards.indexOfChild(it) }.sorted()
        if (order != keyed.map { cardKeys.getValue(it) }) {
            keyed.forEach { cards.removeView(it) }
            order.forEachIndexed { i, key -> cards.addView(byKey.getValue(key), places[i]) }
        }
        keyed.forEach { it.isVisible = cardKeys[it] !in hidden }
        hiddenFooter()
    }

    private var footer: TextView? = null

    /** At the bottom, while any cards are hidden: how many, and tapping brings them back */
    internal fun hiddenFooter() {
        footer?.let { (it.parent as? ViewGroup)?.removeView(it) }
        footer = null
        val hidden = hiddenKeys()
        if (hidden.isEmpty()) return
        val context = requireContext()
        footer = TextView(context, null, 0, R.style.TextSmall).apply {
            text = resources.getQuantityString(R.plurals.hidden_cards, hidden.size, hidden.size)
            textSize = Style.TEXT_SMALL
            setTextColor(faint(150))
            gravity = Gravity.CENTER
            setPadding(16.dpToPx(), 20.dpToPx(), 16.dpToPx(), 8.dpToPx())
            setOnClickListener {
                val picked = BooleanArray(hidden.size)
                Sheet(context)
                    .setMascot(Mascot.SETTINGS)
                    .setTitle(R.string.hidden_cards_title)
                    .setMultiChoiceItems(hidden.map { cardLabel(it) }.toTypedArray(), picked) { _, i, on -> picked[i] = on }
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.save) { _, _ -> unhideCards(hidden.filterIndexed { i, _ -> picked[i] }.toSet()) }
                    .show()
            }
        }
        cards.addView(footer)
    }

    /** The scroll view the cards are in, for a [HoldList] or a dragged card to scroll near its edges */
    internal fun pageScroll(): android.widget.ScrollView? {
        var scroll: android.view.ViewParent? = cards.parent
        while (scroll != null && scroll !is android.widget.ScrollView) scroll = scroll.parent
        return scroll as? android.widget.ScrollView
    }

    /** A card picked up by its title: moved among the others, or hidden */
    private fun dragCard(root: android.view.View, x: Float, y: Float): DragSession? {
        val name = arrangeName ?: return null
        val key = cardKeys[root] ?: return null
        val list = ListDrag(cards, pageScroll()) { cardKeys[it] != null }
        list.start(root)
        return DragSession(root, x, y, zones = listOf(DragSession.Zone(HIDE_CARD, getString(R.string.hide), Gravity.TOP or Gravity.CENTER_HORIZONTAL)),
            onMove = { _, fingerY -> list.move(fingerY) }, onEnd = { list.stop() }, onCancel = { list.restore() }) { drop ->
            if (!isAdded) return@DragSession
            if (drop == HIDE_CARD) {
                hideCard(key, root)
                undoHide(1, { app -> Arrangement.setHidden(app, name, Arrangement.hidden(app, name) - key) }) { if (view != null) unhideCards(setOf(key)) }
            }
            else Arrangement.save(requireContext(), name, savedOrder(name), Arrangement.hidden(requireContext(), name))
        }
    }

    /** Colours for the dots before details rows whose label is a stat's name, and the stat's icon to use instead */
    internal open fun colorOfLabel(label: String): Int? = null
    internal open fun iconOfLabel(label: String): String? = null

    /** The day page for [date], from wherever a day was held */
    internal open fun openDay(date: LocalDate) {
        Nav.open(this, R.id.dayFragment, DayFragment.args(date))
    }

    /** A stat's page, from wherever it was held */
    internal fun openStat(id: String) {
        Nav.open(this, R.id.statFragment, androidx.core.os.bundleOf(StatFragment.STAT_ID to id))
    }

    /**
     * Where pulling up from the bottom of this page goes: its parent (its list, [Routes.list]; Settings'
     * category for a settings page). Every page has one: Home when nothing else fits. Read by the page's
     * [PullDismissLayout] (or its pager's).
     */
    internal open val parentRoute: NavRoute? get() = Routes.home()

    /** Where holding the page's header goes: its own settings page ([Routes.itemSettings], [Routes.statSettings]); null for none */
    internal open val settingsRoute: NavRoute? get() = null

    /**
     * For a settings page: the real page it's the settings of, where holding its header goes back to (the
     * inverse of [settingsRoute]; see [SettingsLinks]). Null for none.
     */
    internal open val pageRoute: NavRoute? get() = null

    /** Makes holding [header] open [settingsRoute], or [pageRoute] on a settings page (read when held, so it follows the page) */
    internal fun holdForSettings(header: View) {
        header.setOnLongClickListener {
            val route = settingsRoute ?: pageRoute ?: return@setOnLongClickListener false
            header.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            Nav.open(this, route)
            true
        }
    }

    /**
     * The page's own colour (a stat's, a place's, a project's): what its cards' buttons ([Card.button])
     * are filled with. Null for none: they're then in the app's accent.
     */
    internal open val pageColor: Int? get() = null

    internal val openSetting = OpenSetting()

    /** [pageColor], or the accent */
    internal fun cardColor(): Int = pageColor ?: Style.accent(darkPage)

    /**
     * The theme's ink: looked up once for each time the page's view is made (and after a configuration
     * change), so a page kept under another still follows a change of theme
     */
    internal val ink: Int
        get() {
            val root = view
            if (root != null && root === inkView) return lastInk
            val looked = context?.getColorFromAttr(R.attr.primaryColor) ?: return lastInk
            if (looked != lastInk || darkInk == null) darkInk = ColorUtils.calculateLuminance(looked) > 0.5
            lastInk = looked
            inkView = root
            return looked
        }

    /** The view [lastInk] was looked up for */
    private var inkView: View? = null
    /** Whether [lastInk] is light (text on a dark page) */
    private var darkInk: Boolean? = null

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        inkView = null
        super.onConfigurationChanged(newConfig)
    }

    /** The ink last looked up: a card still drawn while its page goes (swiped past, popped) has no context left */
    private var lastInk: Int = android.graphics.Color.WHITE
    internal fun faint(alpha: Int) = ColorUtils.setAlphaComponent(ink, alpha)

    // --- The settings look: solid sections headed in coloured capitals, rows split by thin lines ---

    /** Whether the page is light text on dark */
    internal val darkPage: Boolean get() = ink.let { darkInk ?: (ColorUtils.calculateLuminance(it) > 0.5) }

    /** The solid colour behind each section and the search boxes */
    internal val panelColor get() = Style.panel(darkPage)

    /** A card as a settings section: the same card look as every page's (Settings › Cards), its name the title over its rows */
    internal fun Card.panel() {
        scene.visibility = View.GONE
        (root.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            it.topMargin = 24.dpToPx()
            root.layoutParams = it
        }
    }

    /** Makes [this] card a settings section ([panel]) holding [rows] ([settingRow]s) split by thin lines; returns the rows' list */
    internal fun Card.rowsSection(rows: List<View?>): LinearLayout {
        panel()
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            dividerDrawable = rowDivider()
            showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        }
        rows.filterNotNull().forEach { list.addView(it) }
        root.addView(list, root.indexOfChild(scene))
        return list
    }

    override fun onDestroyView() {
        openSetting.letGo()
        inkView = null
        runCatching { pageScroll()?.scrollY }.getOrNull()?.let { keptScroll = it }
        super.onDestroyView()
    }

    // --- Scroll memory: coming back to the page (from a stat or a day, swiped down or Back) finds it where it was ---

    /** What the page's place is kept by among its pager's pages ([ScrollKeeper]), which keep them while they're open; null keeps its own */
    internal open val scrollKey: String? get() = arguments?.getString(StatFragment.STAT_ID)

    private var ownScroll = 0
    private var scrollPending = false

    private var keptScroll: Int
        get() {
            val pages = parentFragment as? ScrollKeeper
            val key = scrollKey
            return if (pages != null && key != null) pages.scrolls[key] ?: 0 else ownScroll
        }
        set(value) {
            val pages = parentFragment as? ScrollKeeper
            val key = scrollKey
            if (pages != null && key != null) pages.scrolls[key] = value else ownScroll = value
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        scrollPending = true
    }

    /** Call once the page is drawn: puts it back where it was scrolled to when its view last went (once per view) */
    internal fun restoreScroll() {
        if (!scrollPending) return
        scrollPending = false
        val y = keptScroll
        if (y > 0) pageScroll()?.restoreScroll(y)
    }

    /** The thin line between two settings */
    internal fun rowDivider() = GradientDrawable().apply {
        setColor(faint(30))
        setSize(0, 1.dpToPx())
    }

    internal fun dateText(date: LocalDate) = date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))
    /** A time in the phone's own style, 24-hour or not */
    internal fun clock(time: java.time.LocalTime): String = Formats.time(requireContext(), time)
    internal fun duration(ms: Long) = Formats.duration(ms)
    internal fun decimal(value: Float) = Formats.decimal(value)
    internal fun money(cents: Long): String = Formats.money(cents)

    /** Whole dollars when it's at least $100, else dollars and cents */
    internal fun moneyShort(cents: Long): String = Formats.moneyShort(cents)

    // --- One rhythm down the page: with bottom tags on some cards, the others get extra room below them ---

    private var spacedCards: LinearLayout? = null

    /** Keeps [cards]' gaps even before each frame ([app.olauncher.helper.TagFit.extraBelow]); once per view */
    private fun watchSpacing() {
        val column = cards
        if (spacedCards === column) return
        spacedCards = column
        column.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (spacedCards !== column || !column.isAttachedToWindow) {
                    if (column.viewTreeObserver.isAlive) column.viewTreeObserver.removeOnPreDrawListener(this)
                    return true
                }
                // Drawn again with the new gaps, so no frame shows the old ones
                return !spaceCards(column)
            }
        })
    }

    /** Sets each card's room below it; true if any changed */
    private fun spaceCards(column: LinearLayout): Boolean {
        var pageHasTags = false
        for (i in 0 until column.childCount) {
            val card = column.getChildAt(i) as? CardRoot ?: continue
            if (card.visibility == View.VISIBLE && card.tags.isNotEmpty()) { pageHasTags = true; break }
        }
        val gap = if (pageHasTags) CardLook.tagSize(column.context).gapBelowDp.dpToPx() else 0
        var changed = false
        for (i in 0 until column.childCount) {
            val card = column.getChildAt(i) as? CardRoot ?: continue
            val params = card.layoutParams as? ViewGroup.MarginLayoutParams ?: continue
            val below = app.olauncher.helper.TagFit.extraBelow(pageHasTags, card.tags.isNotEmpty(), gap)
            if (params.bottomMargin != below) {
                params.bottomMargin = below
                card.layoutParams = params
                changed = true
            }
        }
        return changed
    }

    /** A card with its title, anything on the right of it, its drawing, a key, and the tapped point's details. */
    internal inner class Card(title: String, at: Int = -1, icon: String? = null, iconColor: Int? = null) {
        val context = requireContext()
        val root: LinearLayout = CardRoot(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.rounded_rect_shade_color)
            setPadding(16.dpToPx(), 16.dpToPx(), 16.dpToPx(), 14.dpToPx())
        }
        val headerEnd = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = textView(Style.TEXT_BODY, 255).apply {
            this.text = title
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            if (icon != null) {
                setCompoundDrawablesRelativeWithIntrinsicBounds(StatIcons.drawable(icon, iconColor ?: ink, 15.dpToPx()), null, null, null)
                compoundDrawablePadding = 8.dpToPx()
            }
        }

        /** The title's row (the title and anything on its right) */
        val headerRow = CardHeaderRow(context)

        /** Whether the title has a line under it (Settings › Cards › Title style: Divider) */
        internal var dividerTitle = false
            private set

        /**
         * Draws the title in [style] (Settings › Cards unless given) at the size picked there: Divider, a
         * line under it; Plain, the title alone; Tag, in a grey tab out of the top-left of the bubble.
         * Cards that aren't cards (a settings section, a link) call it with [TitleStyle.PLAIN].
         */
        fun titleLook(style: TitleStyle = CardLook.titleStyle(context)) {
            titleView.textSize = CardLook.titleSize(context).sp
            titleView.setTypeface(Typeface.DEFAULT_BOLD)
            val cardRoot = root as? CardRoot
            val params = headerRow.layoutParams as? LinearLayout.LayoutParams
            dividerTitle = style == TitleStyle.DIVIDER
            headerRow.divider = if (dividerTitle) faint(31) else null
            headerRow.tabbed = style == TitleStyle.TAG
            // Title side Right moves a Tag title (Divider and Plain titles stay on the left)
            val swapped = style == TitleStyle.TAG && CardLook.swapped(context)
            headerRow.swapped = swapped
            if (style == TitleStyle.TAG) {
                root.setPadding(root.paddingLeft, 0, root.paddingRight, root.paddingBottom)
                titleView.setPadding(10.dpToPx(), 4.dpToPx(), 10.dpToPx(), 4.dpToPx())
                // The tab's in from the bubble's side, clear of its round corner
                params?.leftMargin = if (swapped) 0 else CardLook.tabInset - root.paddingLeft
                params?.rightMargin = if (swapped) CardLook.tabInset - root.paddingRight else 0
                cardRoot?.titleTab = titleView
            } else {
                root.setPadding(root.paddingLeft, if (dividerTitle) 14.dpToPx() else 16.dpToPx(), root.paddingRight, root.paddingBottom)
                titleView.setPadding(0, 0, 0, 0)
                params?.leftMargin = 0
                params?.rightMargin = 0
                cardRoot?.titleTab = null
            }
            params?.bottomMargin = if (dividerTitle) 10.dpToPx() else if (style == TitleStyle.TAG) 12.dpToPx() else 14.dpToPx()
            headerRow.requestLayout()
        }

        /** What fills a shorter toggle state's room ([CardFill]): spread evenly unless set */
        var fill: CardFill
            get() = (root as? CardRoot)?.fill ?: CardFill.SPREAD
            set(value) {
                (root as? CardRoot)?.fill = value
            }

        /** What gets the room with [CardFill.STRETCH] or [CardFill.ROWS]: the drawing unless set (a map, a list's body) */
        var grow: View?
            get() = (root as? CardRoot)?.grow
            set(value) {
                (root as? CardRoot)?.grow = value
            }

        /**
         * The card's toggle states, to measure each when it's drawn: how many, and how to show the
         * [count] -th; [restore] puts back the one picked. Set by [segment], [toggleCard] and [periodNav].
         */
        internal var states: CardStates? = null

        /** Off for a card whose toggles do more than redraw it (load, post): it's then only held at the tallest seen */
        var premeasure = true

        private var fitted = false
        private var fitting = false
        private var fitScheduled = false

        /** Whether [CardStates.later] states have been measured too */
        private var fittedAll = false

        /** Whether the height held came from an earlier visit ([CardHeights]), not measured here yet */
        private var heldFromCache = false

        /**
         * The card has toggles: it keeps one height across them. A card on screen as the page opens is
         * measured before it's first drawn (or takes the height it had last time and is measured again
         * once the page is idle); a card off screen (further down, or on a page beside this one) is
         * measured when the main thread is idle, one card at a time, so opening a page draws at once.
         */
        internal fun holdHeight() {
            (root as? CardRoot)?.holds = true
            if (fitted || fitScheduled || fitting) return
            fitScheduled = true
            root.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (root.width == 0) return true
                    root.viewTreeObserver.removeOnPreDrawListener(this)
                    fitScheduled = false
                    val cardRoot = root as? CardRoot ?: return true
                    val st = states
                    if (st == null || st.count < 2 || !premeasure) {
                        fitted = true
                        return true
                    }
                    val key = heightKey(st.count)
                    val known = CardHeights.get(key)
                    if (known != null && cardRoot.held == 0) {
                        // As tall as last time at once; checked again when idle
                        cardRoot.held = known
                        cardRoot.heldWidth = root.width
                        heldFromCache = true
                        fitLater()
                        root.requestLayout()
                        return false
                    }
                    if (root.getGlobalVisibleRect(android.graphics.Rect())) {
                        fitStates(all = false)
                        if (st.later > 0) fitLater()
                        // Drawn again at the held height, so the first frame is already right
                        return false
                    }
                    fitLater()
                    return true
                }
            })
        }

        /** What this card's held height is kept by between visits: the page (kind and what it's of), the card, its width and states */
        private fun heightKey(count: Int): String {
            val page = this@CardPageFragment
            val args = page.arguments?.let { a -> @Suppress("DEPRECATION") a.keySet().sorted().joinToString("&") { "$it=${a.get(it)}" } }.orEmpty()
            return "${page.javaClass.name}?$args/$cardTitle/${root.width}/$count"
        }

        /** Measures the card's states when the main thread is next idle (one card per idle moment) */
        private fun fitLater() {
            IdleWork.add { if (!fittedAll && !fitting && isAdded && root.isAttachedToWindow) fitStates() }
        }

        /** The card's data changed (drawn again in place): measures its states again */
        fun refit() {
            (root as? CardRoot)?.held = 0
            fitted = false
            fittedAll = false
            heldFromCache = false
            holdHeight()
        }

        /** Shows each state off screen, measures it at the card's width, and holds the card at the tallest */
        private fun fitStates(all: Boolean = true) {
            val cardRoot = root as? CardRoot ?: return
            val st = states
            fitted = true
            if (all) fittedAll = true
            val width = root.width
            if (st == null || st.count < 2 || !premeasure || width == 0 || !isAdded) return
            val heights = mutableListOf<Int>()
            fitting = true
            cardRoot.measuring = true
            val spec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
            val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            try {
                for (i in 0 until st.count + if (all) st.later else 0) {
                    st.show(i)
                    root.measure(spec, free)
                    heights += cardRoot.natural
                }
            } catch (e: Exception) {
                android.util.Log.w("Card", "Couldn't measure ${cardTitle}'s states", e)
            } finally {
                runCatching { st.restore() }
                cardRoot.measuring = false
                fitting = false
            }
            // A height from an earlier visit is only a first guess: measured now, it may be less
            val before = if (cardRoot.heldWidth == width && !heldFromCache) cardRoot.held else 0
            heldFromCache = false
            cardRoot.held = app.olauncher.helper.CardFit.held(heights, before)
            cardRoot.heldWidth = width
            if (heights.size == st.count + st.later) CardHeights.put(heightKey(st.count), cardRoot.held)
            root.requestLayout()
        }

        /** Where the bottom tags go (Tags style), under everything */
        internal var tagRow: TagRow? = null

        /** Each toggle label slot's width so far (px), so slots only grow ([fixedWidth]) */
        internal val slots = mutableMapOf<String, Int>()

        /**
         * The standard card button: filled in the page's colour ([pageColor]) with text that reads on it;
         * [secondary] outlines it instead. Put one or more on the card with [buttons].
         */
        fun button(text: String, secondary: Boolean = false, color: Int = page.cardColor(), onTap: () -> Unit): TextView =
            cardButton(context, color, text, secondary, onTap)

        /** [button] with [secondary] on: outlined in the page's colour, for the less important action */
        fun secondaryButton(text: String, color: Int = page.cardColor(), onTap: () -> Unit): TextView =
            button(text, secondary = true, color = color, onTap = onTap)

        /**
         * Puts [buttons] ([button]s) in a row at the card's bottom, sharing its width (three to a row), kept
         * at the bottom when a shorter toggle state spreads; returns the row.
         */
        fun buttons(vararg buttons: View): View {
            val row = cardButtonRow(context, buttons.toList())
            root.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 14.dpToPx()
            })
            (root as? CardRoot)?.anchored?.add(row)
            return row
        }
        /** The card's title; set it rather than [titleView]'s text, which Title-style controls add to */
        var cardTitle: String = title
            set(value) {
                field = value
                if (toggleUi != null || periodUi != null) renderControls() else titleView.text = value
            }

        /** The page the card is on */
        internal val page: CardPageFragment get() = this@CardPageFragment

        /** The card's plain choice and period control, drawn by [renderControls] in the style picked in Settings */
        internal var toggleUi: ToggleUi? = null
        internal var periodUi: PeriodUi? = null

        /** Where Bar-style controls (and Title style's dates) go, under the header, and the Footer-style bar */
        internal var controlBar: LinearLayout? = null
        internal var controlFooter: LinearLayout? = null

        val scene = StatSceneView(context)
        val note = textView(Style.TEXT_SMALL, 150).apply {
            gravity = Gravity.CENTER
            updatePadding(top = 20.dpToPx(), bottom = 20.dpToPx())
            isVisible = false
        }
        val chips = FlowLayout(context).apply { isVisible = false }
        val key = FlowLayout(context).apply { isVisible = false }
        val details = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = Style.radiusSmall
                setColor(faint(16))
            }
            setPadding(14.dpToPx(), 10.dpToPx(), 14.dpToPx(), 10.dpToPx())
            isVisible = false
        }

        /** What the tapped point's details say: a title, then " · " or new lines between parts, "Name: value" for a row */
        var describe: (Any) -> String = { "" }

        /** The stat a held target stands for, if any, to open its page */
        var statOf: (Any) -> String? = { null }

        /** What holding a target opens instead of its day or stat (a shop's page, say) */
        var opens: ((Any) -> Unit)? = null

        /** What the card's kept by when cards move, if they do */
        val arrangeKey: String? = if (arrangeName != null) keyForCard(title) else null

        init {
            if (arrangeKey != null) {
                cardKeys[root] = arrangeKey
                titleView.setOnTouchListener(HoldToDrag(onHold = {}) { _, x, y -> dragCard(root, x, y) })
            }
            root.addView(headerRow.apply {
                addView(titleView)
                addView(headerEnd)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 14.dpToPx()
            })
            titleLook()
            (root as? CardRoot)?.let {
                it.grow = scene
                it.transient = details
            }
            root.addView(scene)
            root.addView(note)
            root.addView(chips, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 14.dpToPx()
            })
            root.addView(key, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 12.dpToPx()
            })
            root.addView(details, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 12.dpToPx()
            })
            scene.onPicked = { picked -> showDetails(picked?.let(describe)) }
            scene.onHeld = { key -> opens?.invoke(key) ?: if (key is LocalDate) openDay(key) else statOf(key)?.let { openStat(it) } }
            val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(12.dpToPx(), 12.dpToPx(), 12.dpToPx(), 0)
            }
            // Before the hidden cards' line, if it's there
            val end = footer?.let { cards.indexOfChild(it) }?.takeIf { it >= 0 }
            if (at >= 0) cards.addView(root, at, params) else if (end != null) cards.addView(root, end, params) else cards.addView(root, params)
            watchSpacing()
        }

        fun textView(size: Float, alpha: Int) = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = size
            setTextColor(faint(alpha))
        }

        /**
         * The picked point's details as a small panel: the first part bold as its title, then a row per
         * part, "Name: value" ones with the name on the left (and its stat's dot) and the value on the right.
         */
        fun showDetails(text: String?) {
            details.removeAllViews()
            details.isVisible = !text.isNullOrBlank()
            if (text.isNullOrBlank()) return
            val parts = text.split("\n").flatMap { it.split(" · ") }.map { it.trim() }.filter { it.isNotEmpty() }
            details.addView(textView(Style.TEXT_BODY, 255).apply {
                this.text = parts.first()
                setTypeface(null, Typeface.BOLD)
            })
            parts.drop(1).forEach { part ->
                val split = part.indexOf(": ")
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    updatePadding(top = 5.dpToPx())
                }
                if (split > 0) {
                    val label = part.substring(0, split)
                    row.addView(textView(Style.TEXT_SMALL, 170).apply {
                        this.text = label
                        colorOfLabel(label)?.let { color ->
                            val icon = iconOfLabel(label)
                            if (icon != null) {
                                setCompoundDrawablesRelativeWithIntrinsicBounds(StatIcons.drawable(icon, color, 13.dpToPx()), null, null, null)
                                compoundDrawablePadding = 8.dpToPx()
                            } else setStatDot(color)
                        }
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    row.addView(textView(Style.TEXT_SMALL, 255).apply {
                        this.text = part.substring(split + 2)
                        setTypeface(null, Typeface.BOLD)
                        gravity = Gravity.END
                    })
                } else row.addView(textView(Style.TEXT_SMALL, 200).apply { this.text = part })
                details.addView(row)
            }
        }

        fun subtitle(text: String) {
            headerEnd.removeAllViews()
            headerEnd.addView(textView(Style.TEXT_SMALL, 150).apply { this.text = text })
        }

        /** A big figure with a line under it, between the title and the drawing; returns it (figure, then the line) */
        fun headline(figure: String, caption: String): LinearLayout {
            val view = LinearLayout(context)
            root.addView(view.apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(TextView(context, null, 0, R.style.TextLarge).apply {
                    text = figure
                    textSize = Style.TEXT_FIGURE
                    setTextColor(ink)
                    includeFontPadding = false
                })
                if (caption.isNotEmpty()) addView(textView(Style.TEXT_SMALL, 150).apply {
                    text = caption
                    updatePadding(top = 4.dpToPx())
                })
            }, root.indexOfChild(scene), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 16.dpToPx()
            })
            return view
        }

        /**
         * The card's plain choice (Places | Suggested, Weeks / Months / Years): [options], the [selected]
         * one, and [onSelect] with the one picked, which redraws the card (calling this again). Drawn in the
         * Card controls style picked in Settings; a change keeps the controls where they were on screen.
         */
        fun segment(options: List<Int>, selected: Int, onSelect: (Int) -> Unit) =
            segmentText(options.map { getString(it) }, selected, onSelect)

        /** [segment] with its options as text */
        fun segmentText(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
            toggleUi = ToggleUi(options, selected, onSelect)
            // Each option is measured once, so the card keeps the tallest one's height
            states = CardStates(options.size, show = { onSelect(it) }, restore = { onSelect(selected) })
            renderControls()
        }

        /**
         * ‹ [text] › arrows only (no modes to cycle), stepping with [onStep] (-1 back, 1 on) where
         * [canGoBack] and [canGoForward]; [name] and [dates] are what styles with room for two lines show
         * (by default [text] alone). With [after] it's kept beside the card's [segment]; otherwise that
         * goes. [widest] sizes the corner label's slot so the arrows don't move. [days] is no longer used.
         * For days, weeks, months or years use [periodNav] rather than this.
         */
        fun stepper(text: String, canGoBack: Boolean, canGoForward: Boolean, days: Int = 0, after: Boolean = false, widest: List<String> = emptyList(),
                    name: String = text, dates: String? = null, onStep: (Int) -> Unit) {
            if (!after) toggleUi = null
            periodUi = PeriodUi(text, name, dates, widest, arrows = true, canBack = canGoBack, canForward = canGoForward, onCycle = null, onStep = onStep)
            renderControls()
        }

        /** The corner's ‹ label › control, once [periodNav] or [stepper] has put it there */
        internal var periodView: PeriodControl? = null

        /** How many rows [topList] shows, kept across redraws of the card */
        internal var topShown: Int? = null

        /**
         * A chip per option, each with its colour's dot. The [selected] one stands out and the rest fade;
         * with none selected they're all as they are.
         */
        fun chipRow(options: List<Pair<String, Int>>, selected: Int?, onTap: (Int) -> Unit) {
            chips.isVisible = true
            chips.removeAllViews()
            options.forEachIndexed { i, (name, color) ->
                chips.addView(textView(Style.TEXT_SMALL, 255).apply {
                    text = name
                    setBackgroundResource(R.drawable.bg_stat_chip)
                    setPadding(10.dpToPx(), 6.dpToPx(), 12.dpToPx(), 6.dpToPx())
                    setStatDot(color)
                    alpha = when (selected) {
                        null -> 0.8f
                        i -> 1f
                        else -> 0.35f
                    }
                    if (i == selected) setTypeface(null, Typeface.BOLD)
                    setOnClickListener { onTap(i) }
                })
            }
        }

        /** A key entry: a dot (or ring, or [icon]) in [color] and what it stands for */
        fun keyItem(color: Int, text: String, ring: Boolean = false, icon: String? = null) {
            key.isVisible = true
            key.addView(textView(Style.TEXT_SMALL, 150).apply {
                this.text = text
                gravity = Gravity.CENTER_VERTICAL
                val size = 11.dpToPx()
                val mark = if (icon != null) StatIcons.drawable(icon, color, 13.dpToPx()) else GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setSize(size, size)
                    if (ring) setStroke(2.dpToPx(), color) else setColor(color)
                }
                setCompoundDrawablesRelativeWithIntrinsicBounds(mark, null, null, null)
                compoundDrawablePadding = 6.dpToPx()
                setPadding(0, 2.dpToPx(), 16.dpToPx(), 2.dpToPx())
            })
        }

        fun draw(build: (StatSceneView.Scene) -> Unit) {
            note.isVisible = false
            scene.isVisible = true
            details.isVisible = false
            scene.setScene(build = build)
        }

        /** Instead of a drawing, when there's too little to draw */
        fun showNote(text: String) {
            scene.isVisible = false
            chips.isVisible = false
            details.isVisible = false
            moreButton?.isVisible = false
            note.isVisible = true
            note.text = text
        }

        private var moreButton: TextView? = null

        /**
         * A "Show more" button under a list cut off at a few, while [visible]; tapping it does [onTap].
         * Kept at the card's bottom. A card never grows to show more: [onTap] should open a list page
         * (use the [showMore] that takes a route, or [topList] with `more`).
         */
        fun showMore(visible: Boolean, onTap: () -> Unit) {
            val button = moreButton ?: pillButton(context, ink, getString(R.string.journal_more), null) {}.also {
                moreButton = it
                root.addView(it, root.indexOfChild(note) + 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = 12.dpToPx()
                })
                (root as? CardRoot)?.anchored?.add(it)
            }
            button.isVisible = visible
            button.setOnClickListener { onTap() }
        }

        /** "Show more" opening [route] (a list page with all of it: [DataLists.route], [Routes.list]); hidden when null */
        fun showMore(route: NavRoute?) = showMore(route != null) { Nav.open(this@CardPageFragment, route) }

        /** The last view given to [addBody], which a [CardFill.ROWS] list grows by default */
        internal var lastBody: View? = null

        /** Where a list on the card is: the drawing, else the last [addBody] view, else the tallest part of its body */
        internal fun listBody(): View? {
            if (scene.isVisible) return scene
            lastBody?.takeIf { it.isVisible && it.parent === root }?.let { return it }
            val cardRoot = root as? CardRoot
            return (1 until root.childCount).map { root.getChildAt(it) }
                .filter { it.isVisible && it !== cardRoot?.bar && it !== cardRoot?.footer && it !== note && it !== details && it !== key && it !== chips && cardRoot?.anchored?.contains(it) != true }
                .maxByOrNull { (it as? ViewGroup)?.childCount ?: 0 }
        }

        /** A short note on what's missing (a permission, say) with a Fix button doing [fix], in place of the drawing */
        fun needs(text: String, fix: () -> Unit) {
            showNote(text)
            chipRow(listOf(getString(R.string.tracking_fix) to ink), null) { fix() }
        }

        /** A view of its own under the title, in place of the drawing */
        fun addBody(view: android.view.View) {
            scene.isVisible = false
            root.addView(view, root.indexOfChild(scene), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            lastBody = view
        }
    }

    /**
     * A list cut off at [batch] of its [count] rows, drawn by [draw] with how many to show, and a
     * "Show more" under it. With [more] (the standard) Show more opens the list page it gives (all the
     * rows: [DataLists.route], or a list like [Routes.list]) and the card never grows; without it (old
     * cards not converted yet) it shows the next [batch]. Top lists start at [TOP_SHOWN].
     *
     * A shorter list in another toggle state keeps the card's height with blank rows under it ([CardFill.ROWS]).
     */
    internal fun Card.topList(count: Int, batch: Int = TOP_SHOWN, more: (() -> NavRoute?)? = null, draw: (Int) -> Unit) {
        if (fill == CardFill.SPREAD) fill = CardFill.ROWS
        if (more != null) {
            draw(minOf(batch, count))
            grow = listBody()
            showMore(if (count > batch) more() else null)
            return
        }
        // Shown more before (the card redrawn for another period, say): still shown
        var shown = maxOf(batch, topShown ?: batch)
        fun show() {
            draw(minOf(shown, count))
            showMore(count > shown) {
                shown += batch
                topShown = shown
                show()
            }
        }
        show()
        grow = listBody()
    }

    /**
     * Show more for a card whose list is worked out on the card (this period's top apps): [rows] (all of
     * them) on a list page of their own ([DataLists.snapshot]) titled as the card, [id] telling this card's
     * lists apart (the period shown). Pass it as [topList]'s more.
     */
    internal fun Card.moreList(id: String, icon: String = StatIcons.DIAMOND, iconColor: Int? = null, rows: () -> List<DataRow>): () -> NavRoute? = {
        val page = (arguments?.keySet()?.sorted()?.joinToString(",") { "$it=${@Suppress("DEPRECATION") arguments?.get(it)}" }).orEmpty()
        DataLists.snapshot(requireContext(), "${javaClass.simpleName}/$page/$cardTitle/$id", cardTitle, icon, rows(), iconColor)
    }

    /** Three (or so) figures side by side under [caption] */
    internal fun tiles(card: Card, caption: String?, tiles: List<Pair<String, String>>) {
        card.draw { s ->
            var top = 0f
            if (caption != null) {
                s.text(caption, 0f, s.sp(12f), faint(140), s.sp(12f), Paint.Align.LEFT)
                top = s.dp(22f)
            }
            val gap = s.dp(8f)
            val width = (s.width - gap * (tiles.size - 1)) / tiles.size
            tiles.forEachIndexed { i, (value, label) ->
                val x = i * (width + gap)
                s.rect(x, top, x + width, top + s.dp(64f), faint(18), s.dp(14f))
                s.text(value, x + width / 2, top + s.dp(30f), ink, s.sp(17f), bold = true)
                s.text(label, x + width / 2, top + s.dp(50f), faint(150), s.sp(12f))
            }
            s.height = top + s.dp(64f)
        }
    }

    /**
     * A bar per row, as long as its count, with the count after it; [icons] go before the names: stat icons,
     * or with [iconColor] place-set icons ([PlaceIcons]) in that colour.
     */
    internal fun horizontalBars(card: Card, rows: List<Triple<String, Int, Int>>, icons: List<String?>? = null, iconColor: Int? = null, countText: (Int) -> String) {
        val most = rows.maxOfOrNull { it.second } ?: 0
        if (most == 0) return card.showNote(getString(R.string.no_data))
        // A shorter list in another state keeps the longest one's rows: empty ones under it
        if (card.fill == CardFill.SPREAD) card.fill = CardFill.ROWS
        card.grow = card.scene
        card.draw { s ->
            val nameSize = s.sp(13f)
            val textPaint = TextPaint().apply { textSize = nameSize }
            val iconSpace = if (icons == null) 0f else if (iconColor != null) s.dp(24f) else s.dp(20f)
            val countWidth = rows.maxOf { s.textWidth(countText(it.second), s.sp(12f)) } + s.dp(10f)
            val left = minOf(maxOf(s.dp(60f), rows.maxOf { s.textWidth(it.first, nameSize) } + s.dp(12f)), s.width * 0.42f) + iconSpace
            val longest = s.width - left - countWidth
            val rowHeight = s.dp(28f)
            rows.forEachIndexed { i, (name, count, color) ->
                val y = i * rowHeight
                icons?.getOrNull(i)?.let {
                    if (iconColor != null) PlaceIcons.draw(s, it, 0f, y + s.dp(3f), s.dp(18f), iconColor)
                    else s.icon(it, 0f, y + s.dp(4f), s.dp(14f), faint(190))
                }
                val shown = TextUtils.ellipsize(name, textPaint, left - iconSpace - s.dp(8f), TextUtils.TruncateAt.END).toString()
                s.text(shown, iconSpace, y + s.dp(16f), faint(220), nameSize, Paint.Align.LEFT)
                val length = maxOf(longest * count / most, s.dp(3f))
                s.rect(left, y + s.dp(5f), left + length, y + s.dp(19f), color, s.dp(5f))
                s.text(countText(count), left + length + s.dp(8f), y + s.dp(16.5f), faint(150), s.sp(12f), Paint.Align.LEFT)
                s.target(i, RectF(0f, y, s.width, y + rowHeight))
            }
            s.height = rows.size * rowHeight
            // Room held for a longer list: empty data points (a faint stub where each bar would start)
            val blanks = app.olauncher.helper.CardFit.placeholderRows(s.room, rowHeight, rows.size)
            (0 until blanks).forEach { b ->
                val y = (rows.size + b) * rowHeight
                s.rect(left, y + s.dp(11f), left + s.dp(3f), y + s.dp(13f), faint(40), s.dp(1f))
            }
            s.height = maxOf(s.height, s.room)
        }
    }

    /** Every [step]th of [count] points, and the last, dropping one that would crowd it. */
    internal fun labelIndices(count: Int, step: Int): List<Int> {
        if (count <= 0) return emptyList()
        val indices = (0 until count step step).toMutableList()
        if (indices.last() != count - 1) {
            if (count - 1 - indices.last() <= step / 2 && indices.size > 1) indices.removeAt(indices.lastIndex)
            indices.add(count - 1)
        }
        return indices
    }
}

/** A card's toggle states, to measure each: how many, how to show the n-th, and how to put back the one picked */
/** Cards' held heights from earlier visits ([CardPageFragment.Card.holdHeight]), so a page opened again is drawn at its heights at once */
internal object CardHeights {
    private val heights = object : LinkedHashMap<String, Int>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?) = size > 400
    }
    fun get(key: String): Int? = heights[key]
    fun put(key: String, height: Int) { heights[key] = height }
}

/**
 * Small jobs run on the main thread when it's idle, one per idle moment, so work that can wait (measuring
 * cards off screen) never holds up a frame.
 */
internal object IdleWork {
    private val jobs = ArrayDeque<() -> Unit>()
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var armed = false

    fun add(job: () -> Unit) {
        jobs.addLast(job)
        arm()
    }

    private fun arm() {
        if (armed || jobs.isEmpty()) return
        armed = true
        android.os.Looper.getMainLooper().queue.addIdleHandler {
            armed = false
            jobs.removeFirstOrNull()?.let { runCatching(it).onFailure { e -> android.util.Log.w("IdleWork", "job failed", e) } }
            // The next job waits for the next idle moment (a frame can come in between)
            if (jobs.isNotEmpty()) handler.post { arm() }
            false
        }
    }
}

/**
 * A card's toggle states to measure: [count] of them before its first draw, then [later] more (shown as
 * count until count + later) once the page is idle; [show] the i-th, [restore] the one picked.
 */
internal class CardStates(val count: Int, val show: (Int) -> Unit, val restore: () -> Unit, val later: Int = 0)

/** How many rows a top list (top apps, artists, shops…) shows before "Show more" */
internal const val TOP_SHOWN = 5
