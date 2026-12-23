package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.getColorFromAttr

/**
 * The settings pages side by side, swiped between like the stat pages (the pages either side built
 * ahead): it's the nav graph's `settingsFragment`, with [SettingsFragment]'s arguments.
 * - A category ([SettingsFragment.PAGE]): every category in the Settings list's order, Lockdown's own
 *   page ([LockdownFragment]) first among them.
 * - One thing's page (PAGE and [Routes.ITEM], e.g. Settings › Stats › Steps): every thing of its kind
 *   ([SettingsLinks.siblings]).
 * - The Settings list and Apps' hidden apps: one page, no swiping.
 *
 * Its arguments follow the page swiped to, so [Nav] keys it by the page showing.
 */
class SettingsPagerFragment : Fragment() {

    /** What's swiped through: category keys, or item keys of [itemPage]; null for a single page */
    private var keys: List<String>? = null
    private var itemPage: String? = null
    private var pager: ViewPager2? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val args = arguments ?: Bundle().also { arguments = it }
        // Opened at a page by OPEN: kept as PAGE, so going back to it finds it ([Nav])
        args.getString(SettingsFragment.OPEN)?.let { open ->
            args.remove(SettingsFragment.OPEN)
            if (args.getString(SettingsFragment.PAGE) == null) args.putString(SettingsFragment.PAGE, open)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val args = requireArguments()
        if (keys == null) plan(context, args)
        val shown = keys
        val start = shown?.indexOf(current(args))?.coerceAtLeast(0) ?: 0
        val pages = ViewPager2(context).apply {
            catchQuickSwipes()
            // With an id its pages are kept while a page opened from it is on top, and reused coming back
            id = R.id.siblingPager
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            neighboursAfterFirstFrame()
            adapter = Pages()
            (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
            setCurrentItem(start, false)
            isUserInputEnabled = (shown?.size ?: 1) > 1
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    val key = keys?.getOrNull(position) ?: return
                    if (itemPage != null) arguments?.putString(Routes.ITEM, key) else arguments?.putString(SettingsFragment.PAGE, key)
                }
            })
        }
        pager = pages
        return Holder(context).apply { addView(pages) }
    }

    /** Works out what's swiped through from [args] */
    private fun plan(context: Context, args: Bundle) {
        val page = args.getString(SettingsFragment.PAGE)?.takeIf { it in SettingsFragment.CATEGORIES || it == SettingsFragment.HIDDEN_APPS }
        val item = args.getString(Routes.ITEM)?.takeIf { page != null && it.isNotEmpty() }
        itemPage = if (item != null) page else null
        keys = when {
            page == null || page == SettingsFragment.HIDDEN_APPS -> null
            item != null -> SettingsLinks.siblings(context, page, item)
            else -> SettingsFragment.CATEGORIES
        }
    }

    /** The key of the page asked for in [args] */
    private fun current(args: Bundle): String? =
        if (itemPage != null) args.getString(Routes.ITEM) else args.getString(SettingsFragment.PAGE)

    /**
     * Shows Settings › [page] (› [item]) here instead, swiping through its own kind (a new stat once it's
     * added, or the category once a stat's deleted)
     */
    internal fun show(page: String, item: String?) {
        val args = arguments ?: return
        args.putString(SettingsFragment.PAGE, page)
        if (item == null) args.remove(Routes.ITEM) else args.putString(Routes.ITEM, item)
        plan(requireContext(), args)
        val pages = pager ?: return
        pages.adapter = Pages()
        pages.setCurrentItem(keys?.indexOf(current(args))?.coerceAtLeast(0) ?: 0, false)
        pages.isUserInputEnabled = (keys?.size ?: 1) > 1
    }

    override fun onDestroyView() {
        pager = null
        super.onDestroyView()
    }

    /** The pages: each a [SettingsFragment] (or Lockdown's page) for one key */
    private inner class Pages : FragmentStateAdapter(this@SettingsPagerFragment) {
        private val shown = keys
        private val page = itemPage

        override fun getItemCount() = shown?.size ?: 1

        override fun getItemId(position: Int): Long = (page.orEmpty() + "/" + shown?.getOrNull(position).orEmpty()).hashCode().toLong()
        override fun containsItem(itemId: Long) = (0 until itemCount).any { getItemId(it) == itemId }

        override fun createFragment(position: Int): Fragment {
            val asked = requireArguments()
            val key = shown?.getOrNull(position)
            val opened = key == null || key == current(asked)
            val child = Bundle()
            // A row to light up, or Lockdown's "lock for", only on the page they were asked for, once
            if (opened) {
                asked.getString(SettingsBaseFragment.HIGHLIGHT)?.let { child.putString(SettingsBaseFragment.HIGHLIGHT, it) }
                if (asked.getBoolean(LockdownFragment.LOCK_FOR)) child.putBoolean(LockdownFragment.LOCK_FOR, true)
                asked.remove(SettingsBaseFragment.HIGHLIGHT)
                asked.remove(LockdownFragment.LOCK_FOR)
            }
            if (page == null && key == SettingsFragment.LOCKDOWN) return LockdownFragment().apply { arguments = child }
            when {
                key == null -> asked.getString(SettingsFragment.PAGE)?.let { child.putString(SettingsFragment.PAGE, it) }
                page != null -> child.putAll(bundleOf(SettingsFragment.PAGE to page, Routes.ITEM to key))
                else -> child.putString(SettingsFragment.PAGE, key)
            }
            return SettingsFragment().apply { arguments = child }
        }
    }

    /** No swiping while a page is picking several rows (its select mode) */
    private inner class Holder(context: Context) : FrameLayout(context) {
        @SuppressLint("ClickableViewAccessibility")
        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                val pages = pager
                if (pages != null && (keys?.size ?: 1) > 1) {
                    val showing = childFragmentManager.findFragmentByTag("f" + pages.adapter?.getItemId(pages.currentItem)) as? SettingsBaseFragment
                    pages.isUserInputEnabled = showing?.holdLists?.none { it.selecting } ?: true
                }
            }
            return false
        }
    }
}
