package app.olauncher.ui

import android.os.SystemClock
import android.view.View
import android.widget.ScrollView

/**
 * Scrolls back to [y], where the page was before going into a stat (or a day) and coming back. Pages
 * fill in over a moment (cards drawn after the first layout), so it tries again as the content grows,
 * for up to [RESTORE_MS], and stops as soon as the finger moves the page.
 */
internal fun ScrollView.restoreScroll(y: Int) {
    if (y <= 0) return
    val content = getChildAt(0) ?: return
    val started = SystemClock.uptimeMillis()
    var placed = -1
    val listener = object : View.OnLayoutChangeListener {
        override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
            if (!ScrollRestore.keepTrying(placed, scrollY, y, SystemClock.uptimeMillis() - started)) {
                content.removeOnLayoutChangeListener(this)
                return
            }
            post {
                if (placed >= 0 && scrollY != placed) return@post
                scrollTo(0, y)
                placed = scrollY
            }
        }
    }
    content.addOnLayoutChangeListener(listener)
    scrollTo(0, y)
    placed = scrollY
    post {
        if (scrollY == placed) {
            scrollTo(0, y)
            placed = scrollY
        }
    }
}

/** When [restoreScroll] stops trying */
internal object ScrollRestore {
    const val RESTORE_MS = 1500L

    /**
     * Whether to scroll to [target] again: not once it's there, not after the finger moved the page
     * (it's no longer at [placed], where it was last put), and not after [RESTORE_MS].
     */
    fun keepTrying(placed: Int, now: Int, target: Int, elapsedMs: Long): Boolean = when {
        elapsedMs > RESTORE_MS -> false
        placed >= 0 && now != placed -> false
        now >= target -> false
        else -> true
    }
}
