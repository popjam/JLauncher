package app.olauncher.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.SwipeTargets
import app.olauncher.helper.getColorFromAttr

/**
 * The list pages side by side ([ListPages], in the order set in Settings), swiped between: it's the
 * nav graph's `statListFragment`, opened by a swipe on Home (on the first list), by the face, and by
 * [Routes.list] (on the list asked for, [LIST]).
 *
 * Opened by a swipe on Home the lists go away from Home: the next list is further the way the swipe
 * went, and swiping back past the first returns Home. Pulling down goes back. While a list is in select
 * mode ([lock]) neither the swipes nor the pulls move it.
 */
class ListCarouselFragment : Fragment() {

    companion object {
        /** Argument: the list to show (a [ListPages] id); kept as the list swiped to, so [Nav] knows which is showing */
        const val LIST = "list"
    }

    private var ids = emptyList<String>()
    private var pager: ViewPager2? = null
    private var pull: PullDismissLayout? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val args = arguments ?: Bundle().also { arguments = it }
        val swipeBack = args.getInt(SwipeTargets.SWIPE_BACK)
        // From a swipe to the right on Home the lists lie to the left of it, so they run right to left: the
        // first is the last page, and the next list is the one to its left
        if (ids.isEmpty()) ids = expectedIds(context, swipeBack)
        val start = ids.indexOf(args.getString(LIST)).takeIf { it >= 0 } ?: if (swipeBack < 0) ids.lastIndex else 0
        args.putString(LIST, ids[start])
        val pages = ViewPager2(context).apply {
            // With an id its pages are kept while a page opened from it is on top, and reused coming back
            id = R.id.siblingPager
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            neighboursAfterFirstFrame()
            adapter = object : FragmentStateAdapter(this@ListCarouselFragment) {
                override fun getItemCount() = ids.size
                override fun createFragment(position: Int): Fragment = ListPages.entry(ids[position])!!.create()
                // Keyed by list, so a list turned off or moved in Settings › Lists keeps the right page
                override fun getItemId(position: Int) = ids[position].hashCode().toLong()
                override fun containsItem(itemId: Long) = ids.any { it.hashCode().toLong() == itemId }
            }
            (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
            setCurrentItem(start, false)
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    ids.getOrNull(position)?.let { arguments?.putString(LIST, it) }
                }
            })
        }
        pager = pages
        return PullDismissLayout(context).apply {
            addView(pages)
            pull = this
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            // Swiping back past the first list returns Home
            sideDismiss = swipeBack
            // The lists have no parent of their own: pulling up goes Home
            pullUpTo(this@ListCarouselFragment, Routes.home())
        }
    }

    /** The lists in the order they're swiped through (see [onCreateView]) */
    private fun expectedIds(context: android.content.Context, swipeBack: Int) =
        ListPages.order(context).let { if (swipeBack < 0) it.reversed() else it }

    /** Back from Settings › Lists: follows a list turned on or off or moved, staying on the list shown if it's still on */
    override fun onResume() {
        super.onResume()
        val pages = pager ?: return
        val args = arguments ?: return
        val swipeBack = args.getInt(SwipeTargets.SWIPE_BACK)
        val expected = expectedIds(requireContext(), swipeBack)
        if (expected == ids || expected.isEmpty()) return
        val showing = args.getString(LIST)
        ids = expected
        pages.adapter?.notifyDataSetChanged()
        val at = ids.indexOf(showing).takeIf { it >= 0 } ?: if (swipeBack < 0) ids.lastIndex else 0
        pages.setCurrentItem(at, false)
        args.putString(LIST, ids[at])
    }

    /** Locks the swipes and pulls (a list in select mode) or frees them */
    fun lock(on: Boolean) {
        pager?.isUserInputEnabled = !on
        pull?.locked = on
    }

    override fun onDestroyView() {
        pager = null
        pull = null
        super.onDestroyView()
    }
}
