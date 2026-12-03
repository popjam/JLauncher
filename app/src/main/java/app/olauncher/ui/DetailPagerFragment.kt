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
import app.olauncher.helper.DetailMath
import app.olauncher.helper.Places
import app.olauncher.helper.Social
import app.olauncher.helper.Spending
import app.olauncher.helper.VibeProjects
import app.olauncher.helper.Vibecoding
import app.olauncher.helper.getColorFromAttr
import java.time.ZoneId

/**
 * The pages of one kind (places, shops, categories, projects) side by side, swiped left and right like
 * the days: most recent activity first, opened on the one asked for, the ones either side built ahead so
 * a swipe is smooth, and stopping at either end. The order is fixed while it's open. It's what the nav
 * graph opens for each kind's page, with that page's own arguments, so `openPage(R.id.placePageFragment,
 * PlacePageFragment.args(id))` opens the place's page among the others.
 */
abstract class DetailPagerFragment : Fragment(), ScrollKeeper {

    /** Where each page (by key) was scrolled to when its view went, so coming back finds it there; kept while the pages are open */
    override val scrolls = mutableMapOf<String, Int>()

    /** A new page of this kind, and the arguments that make it [key]'s */
    internal abstract fun newPage(): DetailPageFragment
    internal abstract fun args(key: String): Bundle

    /** The key of the page [args] (the arguments it was opened with) asks for */
    internal abstract fun keyOf(args: Bundle): String

    /** Every page's key with when it last had anything (a visit, a purchase, a day worked on it) */
    internal abstract fun lastActive(context: Context): Map<String, Long>

    /** The order swiped through, worked out once when the pages open */
    private var order: List<String>? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val opened = keyOf(requireArguments())
        val keys = order ?: runCatching { lastActive(context) }.getOrDefault(emptyMap())
            .let { DetailMath.swipeOrder(it.keys, it, opened) }.also { order = it }
        return ViewPager2(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            offscreenPageLimit = 1
            adapter = object : FragmentStateAdapter(this@DetailPagerFragment) {
                override fun getItemCount() = keys.size
                override fun createFragment(position: Int) = newPage().apply { arguments = args(keys[position]) }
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
    override fun newPage() = PlacePageFragment()
    override fun args(key: String) = PlacePageFragment.args(key.toInt())
    override fun keyOf(args: Bundle) = args.getInt(PlacePageFragment.ID).toString()
    override fun lastActive(context: Context): Map<String, Long> {
        val last = HashMap<Int, Long>()
        Social.days(context).values.forEach { day ->
            day.stretches.forEach { s -> if (s.place >= 0 && s.ms >= app.olauncher.helper.PlaceMath.MIN_VISIT_MS) last[s.place] = maxOf(last[s.place] ?: 0L, s.end) }
        }
        return Places.all(context).associate { it.id.toString() to (last[it.id] ?: Long.MIN_VALUE) }
    }
}

class ShopPagerFragment : DetailPagerFragment() {
    override fun newPage() = ShopPageFragment()
    override fun args(key: String) = ShopPageFragment.args(key)
    override fun keyOf(args: Bundle) = args.getString(ShopPageFragment.SHOP).orEmpty()
    override fun lastActive(context: Context): Map<String, Long> =
        Spending.purchases(context).groupBy { it.brand }.mapValues { (_, list) -> list.maxOf { it.time } }
}

class CategoryPagerFragment : DetailPagerFragment() {
    override fun newPage() = CategoryPageFragment()
    override fun args(key: String) = CategoryPageFragment.args(key)
    override fun keyOf(args: Bundle) = args.getString(CategoryPageFragment.CATEGORY).orEmpty()
    override fun lastActive(context: Context): Map<String, Long> {
        val other = context.getString(R.string.other)
        return Spending.purchases(context).groupBy { it.category ?: other }.mapValues { (_, list) -> list.maxOf { it.time } }
    }
}

class VibeProjectPagerFragment : DetailPagerFragment() {
    override fun newPage() = VibeProjectPageFragment()
    override fun args(key: String) = VibeProjectPageFragment.args(key)
    override fun keyOf(args: Bundle) = args.getString(VibeProjectPageFragment.PROJECT).orEmpty()
    override fun lastActive(context: Context): Map<String, Long> {
        val zone = ZoneId.systemDefault()
        val last = HashMap<String, Long>()
        Vibecoding.days(context).forEach { (date, day) ->
            val at = date.atStartOfDay(zone).toInstant().toEpochMilli()
            day.projects.forEach { (name, p) -> if (VibeProjects.worked(p)) last[name] = maxOf(last[name] ?: Long.MIN_VALUE, at) }
        }
        return last
    }
}

/** A pager whose pages ([CardPageFragment]s) keep where they were scrolled to, by [CardPageFragment.scrollKey], while it's open */
interface ScrollKeeper {
    val scrolls: MutableMap<String, Int>
}
