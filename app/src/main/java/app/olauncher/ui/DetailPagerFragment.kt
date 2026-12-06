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
abstract class DetailPagerFragment : Fragment(), ScrollKeeper {

    /** Where each page (by key) was scrolled to when its view went, so coming back finds it there; kept while the pages are open */
    override val scrolls = mutableMapOf<String, Int>()

    /** A new page of this kind, and the arguments that make it [key]'s */
    internal abstract fun newPage(): DetailPageFragment

    /** A new page for [key]; pages of one kind by default (projects make each its own kind) */
    internal open fun newPage(key: String): DetailPageFragment = newPage()
    internal abstract fun args(key: String): Bundle

    /** The key of the page [args] (the arguments it was opened with) asks for */
    internal abstract fun keyOf(args: Bundle): String

    /** The list page ([ListPages] id) whose order the pages go in */
    internal abstract val listId: String

    /** Every key on that list in its natural order (before any drag), hidden ones included ([ListSources]) */
    internal abstract fun listKeys(context: Context): List<String>

    /** A page's key as its list knows it, and back (the same but for projects); null: no page here */
    internal open fun listKeyOf(pageKey: String): String = pageKey
    internal open fun pageKeyOf(listKey: String): String? = listKey

    /** The order swiped through, worked out once when the pages open */
    private var order: List<String>? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val opened = keyOf(requireArguments())
        val keys = order ?: runCatching {
            val openedInList = listKeyOf(opened)
            ListSources.pagerOrder(context, listId, listKeys(context), openedInList)
                .mapNotNull { if (it == openedInList) opened else pageKeyOf(it) }.distinct()
        }.getOrDefault(emptyList()).ifEmpty { listOf(opened) }.also { order = it }
        return ViewPager2(context).apply {
            // With an id its pages are kept while a page opened from it is on top, and reused coming back
            id = R.id.siblingPager
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            neighboursAfterFirstFrame()
            adapter = object : FragmentStateAdapter(this@DetailPagerFragment) {
                override fun getItemCount() = keys.size
                override fun createFragment(position: Int) = newPage(keys[position]).apply { arguments = args(keys[position]) }
            }
            setCurrentItem(keys.indexOf(opened).coerceAtLeast(0), false)
            // The pages own their scrolling; the pager's own overscroll glow only gets in the way
            (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
            // Remembered, so coming back (from a day's page, say) returns to the page swiped to
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    keys.getOrNull(position)?.let { arguments?.putAll(args(it)) }
                }
            })
        }
    }
}

class PlacePagerFragment : DetailPagerFragment() {
    override val listId = ListPages.PLACES
    override fun newPage() = PlacePageFragment()
    override fun args(key: String) = PlacePageFragment.args(key.toInt())
    override fun keyOf(args: Bundle) = args.getInt(PlacePageFragment.ID).toString()
    override fun listKeys(context: Context) = ListSources.placeKeys(context)
}

class ShopPagerFragment : DetailPagerFragment() {
    override val listId = ListPages.SHOPS
    override fun newPage() = ShopPageFragment()
    override fun args(key: String) = ShopPageFragment.args(key)
    override fun keyOf(args: Bundle) = args.getString(ShopPageFragment.SHOP).orEmpty()
    override fun listKeys(context: Context) = ListSources.shopKeys(Spending.purchases(context))
}

class CategoryPagerFragment : DetailPagerFragment() {
    override val listId = ListPages.CATEGORIES
    override fun newPage() = CategoryPageFragment()
    override fun args(key: String) = CategoryPageFragment.args(key)
    override fun keyOf(args: Bundle) = args.getString(CategoryPageFragment.CATEGORY).orEmpty()
    override fun listKeys(context: Context) = ListSources.categoryKeys(context, Spending.purchases(context))
}

/**
 * The generic project pages, in the Projects list's order: the list's keys are project ids, the pages'
 * the vibecoding name each shows; projects with a page of their own aren't among them.
 */
class VibeProjectPagerFragment : DetailPagerFragment() {
    override val listId = ListPages.PROJECTS
    override fun newPage() = VibeProjectPageFragment()
    override fun newPage(key: String): DetailPageFragment = ProjectRegistry.newPage(key)
    override fun args(key: String) = VibeProjectPageFragment.args(key)
    override fun keyOf(args: Bundle) = args.getString(VibeProjectPageFragment.PROJECT).orEmpty()

    private var projects: Map<String, Project> = emptyMap()

    /** Every project shares the one project page destination (keyed by name); [newPage] makes the upgraded ones their own kind */
    override fun listKeys(context: Context): List<String> =
        ListSources.projects(context).map { it.project }.also { list -> projects = list.associateBy { it.id } }.map { it.id }

    override fun listKeyOf(pageKey: String): String = ProjectRegistry.named(pageKey).id
    override fun pageKeyOf(listKey: String): String? = projects[listKey]?.name
}

/** A pager whose pages ([CardPageFragment]s) keep where they were scrolled to, by [CardPageFragment.scrollKey], while it's open */
interface ScrollKeeper {
    val scrolls: MutableMap<String, Int>
}
