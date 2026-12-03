package app.olauncher.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr

/**
 * Pushes the page [destination] (a `<fragment>` in nav_graph.xml) with [args], fading in like the stat
 * pages. Does nothing if navigation is busy (a double tap) or the page isn't in the graph.
 */
internal fun Fragment.openPage(destination: Int, args: Bundle? = null) {
    val options = NavOptions.Builder()
        .setEnterAnim(R.anim.fade_enter).setExitAnim(R.anim.fade_exit)
        .setPopEnterAnim(R.anim.fade_enter).setPopExitAnim(R.anim.fade_exit)
        .build()
    runCatching { findNavController().navigate(destination, args, options) }
}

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
 * Optional: [arrangeName] to let its cards be moved and hidden (kept per kind of page, e.g. "page.shop").
 */
abstract class DetailPageFragment : CardPageFragment() {

    /** The header's title and icon (a [StatIcons] name, or null for none) */
    internal abstract val title: String
    internal open val icon: String? = null

    /** Adds the page's cards to [cards]; it's emptied before each call */
    internal abstract fun render()

    private var cardList: LinearLayout? = null
    override val cards: LinearLayout get() = cardList!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(bottom = 64.dpToPx())
        }
        cardList = list
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(top = 48.dpToPx())
            addView(pageHeader(context, icon, title) { findNavController().popBackStack() })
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
        }
    }

    override fun onStart() {
        super.onStart()
        rebuild()
        restoreScroll()
    }

    /** Empties the page and builds it again, e.g. after an edit on it */
    internal fun rebuild() {
        val list = cardList ?: return
        list.removeAllViews()
        render()
        arrangeCards()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        cardList = null
    }
}
