package app.olauncher.ui

import androidx.core.view.doOnPreDraw
import androidx.viewpager2.widget.ViewPager2

/**
 * Builds the pages either side of the one shown ([limit] each way) only once the pager's first frame is
 * drawn and the page's opening slide (110 ms) is over, so opening a page draws that page alone and the
 * neighbours are ready a moment later, well before a swipe to them (a swipe that comes sooner builds
 * them as it goes, as a pager always can). Use instead of `offscreenPageLimit = 1` on a sibling pager.
 */
internal fun ViewPager2.neighboursAfterFirstFrame(limit: Int = 1) {
    if (offscreenPageLimit == limit) return
    offscreenPageLimit = ViewPager2.OFFSCREEN_PAGE_LIMIT_DEFAULT
    doOnPreDraw {
        postDelayed({ if (offscreenPageLimit != limit) offscreenPageLimit = limit }, NEIGHBOURS_DELAY_MS)
    }
}

/** After the first frame: the open slide's length and a little more, so building the neighbours never stalls it */
private const val NEIGHBOURS_DELAY_MS = 150L
