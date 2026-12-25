package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.Spending
import app.olauncher.helper.getColorFromAttr

/**
 * The pages of one kind (places, people, shops, categories, projects) side by side, swiped left and
 * right like the days, in the order of their list page ([listId]: the order rows were dragged to there,
 * skipping hidden ones, the same order wherever a page is opened from): opened on the one asked for, the
 * ones either side built ahead so a swipe is smooth, and stopping at either end. The order is fixed
 * while it's open. It's what the nav graph opens for each kind's page, with that page's own arguments,
 * so `openPage(R.id.placePageFragment, PlacePageFragment.args(id))` opens the place's page among the others.
 */
abstract class DetailPagerFragment : Fragment(), PageHost {

    /** Where each page (by key) was scrolled to when its view went, so coming back finds it there; kept while the pages are open */
    override val scrolls = mutableMapOf<String, Int>()

    /** A new page of this kind, and the arguments that make it [key]'s */
    internal abstract fun newPage(): DetailPageFragment

    /** A new page for [key]; pages of one kind by default (projects make each its own kind) */
    internal open fun newPage(key: String): Fragment = newPage()
    internal abstract fun args(key: String): Bundle

    internal open val listSource: String? get() = null

    private fun page(key: String, lists: Boolean): Fragment {
        val source = listSource?.takeIf { lists } ?: return newPage(key).apply { arguments = args(key) }
        return DataListPageFragment.of(source, key).apply { requireArguments().putAll(args(key)) }
    }

    /** The key of the page [args] (the arguments it was opened with) asks for */
    internal abstract fun keyOf(args: Bundle): String

    /** The list page ([ListPages] id) whose order the pages go in */
    internal abstract val listId: String

    private val pageDestination: Int? get() = runCatching { androidx.navigation.fragment.NavHostFragment.findNavController(this).currentDestination?.id }.getOrNull()

    /** Every key on that list in its natural order (before any drag), hidden ones included ([ListSources]) */
    internal abstract fun listKeys(context: Context): List<String>

    /** A page's key as its list knows it, and back (the same but for projects); null: no page here */
    internal open fun listKeyOf(pageKey: String): String = pageKey
    internal open fun pageKeyOf(listKey: String): String? = listKey

    private var pager: ViewPager2? = null

    override fun lock(on: Boolean) {
        pager?.isUserInputEnabled = !on
    }

    override fun onDestroyView() {
        pager = null
        super.onDestroyView()
    }

    /** The order swiped through, worked out once when the pages open */
    private var order: List<String>? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val opened = keyOf(requireArguments())
        val all = order ?: runCatching {
            val openedInList = listKeyOf(opened)
            ListSources.pagerOrder(context, listId, listKeys(context), openedInList)
                .mapNotNull { if (it == openedInList) opened else pageKeyOf(it) }.distinct()
        }.getOrDefault(emptyList()).ifEmpty { listOf(opened) }.also { order = it }
        val list = listId.takeIf { DataLists.source(it) != null }?.let { DataLists.route(context, it) }
        val keys = RowGate.siblings(context, list, all, opened) { key -> pageDestination?.let { NavRoute(it, args(key)) } }
        val lists = app.olauncher.helper.Lists.pages(context)
        return ViewPager2(context).apply {
            pager = this
            catchQuickSwipes()
            // With an id its pages are kept while a page opened from it is on top, and reused coming back
            id = R.id.siblingPager
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            neighboursAfterFirstFrame()
            adapter = object : FragmentStateAdapter(this@DetailPagerFragment) {
                override fun getItemCount() = keys.size
                override fun createFragment(position: Int) = page(keys[position], lists)
            }
            setCurrentItem(keys.indexOf(opened).coerceAtLeast(0), false)
            // The pages own their scrolling; the pager's own overscroll glow only gets in the way
            (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
            // Remembered, so coming back (from a day's page, say) returns to the page swiped to
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                private var at = keys.indexOf(opened).coerceAtLeast(0)
                override fun onPageSelected(position: Int) {
                    val key = keys.getOrNull(position) ?: return
                    if (position != at && pageDestination?.let { RowGate.refusesSwipe(context, list, it, args(key)) } == true) {
                        post { setCurrentItem(at, true) }
                        return
                    }
                    at = position
                    arguments?.putAll(args(key))
                }
            })
        }
    }
}

class PlacePagerFragment : DetailPagerFragment() {
    override val listId = ListPages.PLACES
    override val listSource = PlaceList.SOURCE
    override fun newPage() = PlacePageFragment()
    override fun args(key: String) = PlacePageFragment.args(key.toInt())
    override fun keyOf(args: Bundle) = args.getInt(PlacePageFragment.ID).toString()
    override fun listKeys(context: Context) = ListSources.placeKeys(context)
}

class ShopPagerFragment : DetailPagerFragment() {
    override val listId = ListPages.SHOPS
    override val listSource = MoneyLists.SHOP
    override fun newPage() = ShopPageFragment()
    override fun args(key: String) = ShopPageFragment.args(key)
    override fun keyOf(args: Bundle) = args.getString(ShopPageFragment.SHOP).orEmpty()
    override fun listKeys(context: Context) = ListSources.shopKeys(Spending.purchases(context))
}

class CategoryPagerFragment : DetailPagerFragment() {
    override val listId = ListPages.CATEGORIES
    override val listSource = MoneyLists.CATEGORY
    override fun newPage() = CategoryPageFragment()
    override fun args(key: String) = CategoryPageFragment.args(key)
    override fun keyOf(args: Bundle) = args.getString(CategoryPageFragment.CATEGORY).orEmpty()
    override fun listKeys(context: Context) = ListSources.categoryKeys(context, Spending.purchases(context))
}

/** A pager whose pages ([CardPageFragment]s) keep where they were scrolled to, by [CardPageFragment.scrollKey], while it's open */
interface ScrollKeeper {
    val scrolls: MutableMap<String, Int>
}
