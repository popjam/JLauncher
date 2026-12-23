package app.olauncher.ui

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.allStats

/**
 * The stat pages, opened on the stat tapped in the list, swiping sideways to the others in its order
 * (Supplements among them, where it sits in the list) and pulling down from the top to go back. The
 * pages either side are built ahead so the swipe stays smooth.
 */
class StatFragment : Fragment(R.layout.fragment_stat), ScrollKeeper {

    /** The stats in tab order, kept while the pages are open so swiping doesn't jump about */
    private var ids = emptyList<String>()

    /** Where each page (by stat id) was scrolled to when its view went, so coming back finds it there; kept while the pages are open */
    override val scrolls = mutableMapOf<String, Int>()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Hidden stats aren't swiped to, unless it's the one opened
        if (ids.isEmpty()) ids = app.olauncher.helper.HiddenItems.visiblePages(pageIds(requireContext()),
            app.olauncher.helper.Arrangement.hidden(requireContext(), app.olauncher.helper.Arrangement.STATS_LIST), requireArguments().getString(STAT_ID))
        view.findViewById<PullDismissLayout>(R.id.pull).apply {
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            // Pulling up from the bottom of any stat page: the Stats list
            pullUpTo(this@StatFragment, Routes.list(this@StatFragment, ListPages.STATS))
        }
        val pager = view.findViewById<ViewPager2>(R.id.statPager)
        pager.neighboursAfterFirstFrame()
        pager.catchQuickSwipes()
        pager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount() = ids.size
            override fun createFragment(position: Int): Fragment =
                if (ids[position] == MoodStore.SUPPLEMENTS) SupplementsFragment().apply {
                    // A supplement to show first, when opened from one
                    arguments = bundleOf(SupplementsFragment.IN_PAGER to true,
                        SupplementsFragment.SELECTED to this@StatFragment.arguments?.getString(SupplementsFragment.SELECTED))
                }
                else StatPageFragment().apply { arguments = bundleOf(STAT_ID to ids[position]) }
        }
        // The pages own their scrolling; the pager's own overscroll glow only gets in the way
        (pager.getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
        if (savedInstanceState == null) {
            val start = ids.indexOf(requireArguments().getString(STAT_ID)).coerceAtLeast(0)
            pager.setCurrentItem(start, false)
        }
        // Kept as the stat swiped to, so [Nav] knows which is showing (its settings page's header comes back to it)
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                ids.getOrNull(position)?.let { arguments?.putString(STAT_ID, it) }
            }
        })
    }

    companion object {
        const val STAT_ID = "statId"

        /** The pages in the stats list's order: every stat, and Supplements where it was dragged to (at the top until then); hidden ones too */
        fun pageIds(context: Context): List<String> {
            val data = MoodStore(context).load()
            val ids = context.allStats(data).map { it.id }.toMutableList()
            val place = data.order.indexOf(MoodStore.SUPPLEMENTS).takeIf { it >= 0 }
                ?.let { at -> ids.count { data.order.indexOf(it) in 0 until at } } ?: 0
            ids.add(place, MoodStore.SUPPLEMENTS)
            return ids
        }
    }
}
