package app.olauncher.ui

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr

/**
 * Opens the page [destination] (a `<fragment>` in nav_graph.xml) with [args] by [Nav.open]'s rule: back
 * to it if it's already on the back stack, else pushed, fading in like the stat pages. Does nothing if
 * navigation is busy (a double tap) or the page isn't in the graph.
 */
internal fun Fragment.openPage(destination: Int, args: Bundle? = null) = Nav.open(this, destination, args)

/**
 * A page about one thing held on another page: a shop, a category, a place, an app. Its cards are built
 * like a stat page's (this is a [CardPageFragment], so `Card(...)`, [periodNav], hold menus and card
 * moving all work), under a header with [icon] and [title] and a back arrow; it's swiped down (or Back)
 * to go back. The page is rebuilt with [render] each time it starts.
 *
 * To add one:
 * 1. Subclass it, reading what it's about from `requireArguments()`; give it a companion `args(...)`
 *    that makes the Bundle, so callers can't get the keys wrong:
 *    ```
 *    class ShopPageFragment : DetailPageFragment() {
 *        companion object {
 *            const val SHOP = "shop"
 *            fun args(shop: String) = bundleOf(SHOP to shop)
 *        }
 *        private val shop get() = requireArguments().getString(SHOP).orEmpty()
 *        override val title get() = shop
 *        override val icon get() = StatIcons.MONEY
 *        override fun render() { totalCard(); breakdownCard() }
 *    }
 *    ```
 * 2. Add it to res/navigation/nav_graph.xml, beside the other detail pages:
 *    `<fragment android:id="@+id/shopPageFragment" android:name="app.olauncher.ui.ShopPageFragment" android:label="ShopPageFragment" />`
 * 3. Open it from a row's hold menu (or a tap) with
 *    `openPage(R.id.shopPageFragment, ShopPageFragment.args(name))`.
 *
 * A card over a period: [periodCard] (or [periodNav] inside a card's own draw function) puts the
 * `Title   ‹ label ›` control in its header; the period mode chosen is saved per kind of page
 * ([periodPage]: [arrangeName], or the class's name) and card, so every place page opens a card on
 * the same mode. Stepping or changing the period keeps the control where it was on screen. A card with
 * a plain choice (Places | Suggested): [toggleCard], or [CardPageFragment.Card.segment] in its draw
 * function. Both follow the Card controls style picked in Settings, so never draw toggles of your own.
 *
 * Optional: [arrangeName] to let its cards be moved and hidden (kept per kind of page, e.g. "page.shop");
 * [headerColor] (with [itemIcon] and [onIconTap]) for a coloured header band like a stat page's.
 * [dailyCards] adds Trends, All time, How often and By weekday from one number a day.
 *
 * Places, shops, categories and projects open in a [DetailPagerFragment] (the nav graph names it for
 * their destinations), so they're swiped through like days; a page of another kind needs no pager.
 */
abstract class DetailPageFragment : CardPageFragment() {

    /** The header's title and icon (a [StatIcons] name, or null for none) */
    internal abstract val title: String
    internal open val icon: String? = null

    /** Adds the page's cards to [cards]; it's emptied before each call */
    internal abstract fun render()

    /**
     * The colour of the band behind the header, as on stat pages (a place's own colour, Money gold,
     * Vibecoding's colour); null for the plain header. Read again each time the page is rebuilt.
     */
    internal open val headerColor: Int? = null

    /** Cards' buttons are in the header's colour */
    override val pageColor: Int? get() = headerColor

    /** Draws the band behind the header over [headerColor] (a project's pixel banner); null for the plain band */
    internal open val headerBanner: ((android.graphics.Canvas, android.graphics.Rect) -> Unit)? = null

    /** The header's icon from the place icon set ([PlaceIcons]), drawn instead of [icon] */
    internal open val itemIcon: String? = null

    /** What tapping the header's icon does (the icon picker); null when it can't be changed */
    internal open val onIconTap: (() -> Unit)? = null

    private var cardList: LinearLayout? = null
    internal var headerSlot: LinearLayout? = null
        private set
    override val cards: LinearLayout get() = cardList!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(bottom = 64.dpToPx())
        }
        cardList = list
        val slot = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        headerSlot = slot
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(top = if (headerColor != null) 40.dpToPx() else 48.dpToPx())
            addView(slot)
            addView(list)
        }
        val page = FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            addView(ScrollView(context).apply {
                overScrollMode = View.OVER_SCROLL_NEVER
                isVerticalScrollBarEnabled = false
                addView(content)
            })
        }
        return PullDismissLayout(context).apply {
            addView(page)
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            // Pulling up from the bottom: the page's list
            pullUpTo(this@DetailPageFragment) { parentRoute }
        }
    }

    override fun onStart() {
        super.onStart()
        rebuild()
        restoreScroll()
    }

    // Pages either side of the one shown are built ahead; cards moved or hidden on that one meanwhile
    // (the order is kept per kind of page) are put the same way here as it comes to the front, and
    // cards whose period mode was changed there are drawn again in it
    override fun onResume() {
        super.onResume()
        if (cardList == null) return
        val stale = stalePeriodKeys()
        if (stale.isEmpty()) return arrangeCards()
        stale.forEach { periodStates.remove(it) }
        val y = pageScroll()?.scrollY ?: 0
        rebuild()
        if (y > 0) pageScroll()?.restoreScroll(y)
    }

    /** Where the page was scrolled to is kept by its pager, by the page's key */
    override val scrollKey: String?
        get() = arguments?.let { args -> (parentFragment as? DetailPagerFragment)?.keyOf(args) }

    /** Empties the page and builds it again, e.g. after an edit on it */
    internal fun rebuild() {
        val list = cardList ?: return
        refreshHeader()
        list.removeAllViews()
        render()
        arrangeCards()
    }

    /** Draws the header again, with the title, icon and colour the page has now */
    internal fun refreshHeader() {
        val slot = headerSlot ?: return
        val context = requireContext()
        slot.removeAllViews()
        val color = headerColor
        val look = RowLooks.page(this, title)
        val header = if (color == null) pageHeader(context, look?.grid ?: icon, look?.name ?: title) { findNavController().popBackStack() } else bandHeader(color, look)
        holdForSettings(header)
        slot.addView(header)
    }

    /** Back, the icon and the title on a band of [color], like a stat page's header; tapping the icon does [onIconTap] */
    private fun bandHeader(color: Int, look: RowLook?): View {
        val context = requireContext()
        val onColor = if (ColorUtils.calculateLuminance(color) > 0.45) Style.INK_ON_LIGHT else android.graphics.Color.WHITE
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(4.dpToPx(), 14.dpToPx(), 14.dpToPx(), 14.dpToPx())
            val banner = headerBanner?.let { ProjectArt.BannerDrawable(color, Style.radiusLarge, it) }
            background = banner ?: GradientDrawable().apply {
                cornerRadius = Style.radiusLarge
                setColor(color)
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = 12.dpToPx()
                marginEnd = 12.dpToPx()
            }
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = "‹"
                textSize = Style.TEXT_LARGE
                setTextColor(onColor)
                setPadding(12.dpToPx(), 4.dpToPx(), 12.dpToPx(), 4.dpToPx())
                contentDescription = getString(R.string.back)
                setOnClickListener { findNavController().popBackStack() }
            })
            val drawable = look?.grid?.let { StatIcons.drawable(it, onColor, 26.dpToPx(), liftDark = false) } ?: itemIcon?.let { PlaceIcons.drawable(it, onColor, 26.dpToPx()) } ?: icon?.let { StatIcons.drawable(it, onColor, 26.dpToPx(), liftDark = false) }
            if (drawable != null) addView(FrameLayout(context).apply {
                contentDescription = getString(R.string.places_icon)
                addView(View(context).apply { background = drawable }, FrameLayout.LayoutParams(26.dpToPx(), 26.dpToPx(), Gravity.CENTER))
                onIconTap?.let { tap ->
                    background = GradientDrawable().apply {
                        cornerRadius = Style.radiusSmall
                        setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(onColor, 90))
                    }
                    setOnClickListener { tap() }
                }
            }, LinearLayout.LayoutParams(38.dpToPx(), 38.dpToPx()).apply {
                marginStart = (-6).dpToPx()
                marginEnd = 8.dpToPx()
            })
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = look?.name ?: title
                textSize = Style.TEXT_LARGE
                setTextColor(onColor)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                // A banner keeps clear of the title
                if (banner != null) addOnLayoutChangeListener { v, left, _, _, _, _, _, _, _ ->
                    val text = (v as TextView).layout?.getLineWidth(0) ?: 0f
                    banner.clearUntil = left + v.paddingLeft + text.toInt() + 12.dpToPx()
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        cardList = null
        headerSlot = null
    }
}
