package app.olauncher.ui

import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ScrollView
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraph
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.olauncher.R
import app.olauncher.helper.Lockdown
import app.olauncher.helper.SwipeTargets
import app.olauncher.helper.WhereIWas

/**
 * "Where I was" on the phone: [snapshot] keeps the pages on the stack (their routes and arguments as they are now, the
 * top page's scroll and the text in its box) right before Home pops them, and [restore] pushes them again on the next
 * Home press on Home. Only routes and a few numbers are kept, in memory: nothing is drawn or loaded until it is asked
 * for, the pages under the top one aren't even built until Back reaches them, and nothing runs on start or on Home.
 */
object WhereIWasPages {

    private class Box(val id: Int, val text: String, val cursor: Int)

    private class Snap(
        val pages: List<WhereIWas.Page<Bundle>>,
        val scroll: WhereIWas.Scroll?,
        val scrollerId: Int,
        val scrollerClass: String?,
        val box: Box?,
    )

    private var snap: Snap? = null

    val keepsText: Boolean get() = !snap?.box?.text.isNullOrBlank()
    private var restoring = false

    /** Restored scroll and text wait this long at most for a page's rows to load */
    private const val SETTLE_MS = 1500L

    /** Whether there is a page to go back to */
    val remembered: Boolean get() = snap != null

    /** Pages on the stack at the last change, to tell an opened page from Back */
    private var depth = 0

    /**
     * Forgets it once another page is opened (restoring's own pages, Back and the way back Home don't count). The back
     * stack is brought up to date after the listener runs, so it's read a moment later.
     */
    fun watch(nav: NavController) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        nav.addOnDestinationChangedListener { controller, _, _ ->
            val during = restoring
            main.post {
                val now = controller.currentBackStack.value.count { it.destination !is NavGraph }
                if (!during && now > depth) snap = null
                depth = now
            }
        }
    }

    /** Keeps the pages above Home, right before they're popped. Does nothing on Home. */
    fun snapshot(activity: FragmentActivity, nav: NavController) {
        val host = host(activity) ?: return
        val entries = entries(nav)
        if (entries.isEmpty()) return
        val pages = pages(host, entries)
        val top = host.childFragmentManager.findFragmentByTag(entries.last().id)?.view
        var scroll: WhereIWas.Scroll? = null
        var scrollerId = View.NO_ID
        var scrollerClass: String? = null
        var box: Box? = null
        if (top != null) {
            scroller(top, View.NO_ID, null)?.let { v ->
                scroll = scrollOf(v)
                scrollerId = v.id
                scrollerClass = v.javaClass.name
            }
            box = boxOf(activity, top)
        }
        snap = Snap(pages, scroll, scrollerId, scrollerClass, box)
    }

    private fun entries(nav: NavController) =
        nav.currentBackStack.value.filter { it.destination !is NavGraph && it.destination.id != R.id.mainFragment }

    private fun pages(host: NavHostFragment, entries: List<NavBackStackEntry>) = entries.map { entry ->
        val args = host.childFragmentManager.findFragmentByTag(entry.id)?.arguments ?: entry.arguments
        WhereIWas.Page(entry.destination.id, Bundle(args ?: Bundle()))
    }

    fun openLocked(activity: FragmentActivity, nav: NavController): Boolean {
        val host = host(activity) ?: return false
        return WhereIWas.anyCut(pages(host, entries(nav))) { keep(activity, it) }
    }

    fun clear() {
        snap = null
    }

    /** Pushes the kept pages again: those below without animation, the top one from the edge it left by */
    fun restore(activity: FragmentActivity, nav: NavController, still: Boolean = false): Boolean {
        val s = snap ?: return false
        val pages = WhereIWas.pagesToRestore(s.pages) { keep(activity, it) }
        if (pages.isEmpty()) {
            snap = null
            return false
        }
        val edge = WhereIWas.edge(pages.first().args.takeIf { it.containsKey(SwipeTargets.SWIPE_BACK) }?.getInt(SwipeTargets.SWIPE_BACK))
        val below = NavOptions.Builder()
            .setEnterAnim(0).setExitAnim(0)
            .setPopEnterAnim(R.anim.fade_enter).setPopExitAnim(R.anim.fade_exit)
            .build()
        val last = NavOptions.Builder()
            .setEnterAnim(when (edge) {
                WhereIWas.Edge.LEFT -> R.anim.slide_in_left
                WhereIWas.Edge.RIGHT -> R.anim.slide_in_right
                WhereIWas.Edge.UP -> R.anim.slide_in_bottom
            })
            .setExitAnim(R.anim.quick_fade_exit)
            .setPopEnterAnim(R.anim.fade_enter).setPopExitAnim(R.anim.fade_exit)
            .build()
        restoring = true
        try {
            for ((i, page) in pages.withIndex()) {
                // Each gets its own copy, so the kept snapshot stays as it was if this page changes its arguments
                val ok = runCatching { nav.navigate(page.destination, Bundle(page.args), if (i == pages.lastIndex && !still) last else below) }.isSuccess
                if (!ok) break
            }
        } finally {
            restoring = false
        }
        settle(activity, nav, s)
        return true
    }

    fun settleNow(activity: FragmentActivity, nav: NavController) {
        val s = snap ?: return
        val view = nav.currentBackStackEntry?.let { host(activity)?.childFragmentManager?.findFragmentByTag(it.id) }?.view ?: return
        if (s.scroll != null) applyScroll(view, s, 0)
        s.box?.let { applyBox(view, it, 0) }
    }

    fun settleAgain(activity: FragmentActivity, nav: NavController) {
        snap?.let { settle(activity, nav, it) }
    }

    private fun keep(activity: FragmentActivity, page: WhereIWas.Page<Bundle>): WhereIWas.Keep = when {
        T3Gate.lockedPage(activity, page.destination, page.args) != null -> WhereIWas.Keep.CUT
        RowGate.locked(activity, page.destination, page.args) || T3Gate.pageShut(activity, page.destination) -> WhereIWas.Keep.CUT
        hiddenAppsPage(page.args) && LockdownGate.stopIfLocked(activity, Lockdown.Lock.HIDDEN_APPS) -> WhereIWas.Keep.CUT
        else -> keepOpen(activity, page)
    }

    private fun hiddenAppsPage(args: Bundle) =
        WhereIWas.isHiddenApps(args.getString(SettingsFragment.PAGE), args.getString(SettingsFragment.OPEN))

    private fun keepOpen(activity: FragmentActivity, page: WhereIWas.Page<Bundle>): WhereIWas.Keep = when (page.destination) {
        R.id.pauseFragment -> WhereIWas.Keep.SKIP
        R.id.t3RequestFragment -> {
            val thread = page.args.getString(T3SummaryPageFragment.THREAD)
            val waiting = thread != null && app.olauncher.t3.T3Requests.pendingFor(app.olauncher.t3.T3Sync.cached(activity), thread) != null
            if (waiting) WhereIWas.Keep.YES else WhereIWas.Keep.SKIP
        }
        R.id.t3QuizFragment -> {
            val thread = page.args.getString(app.olauncher.ui.t3quiz.T3QuizFragment.THREAD)
            val request = page.args.getString(app.olauncher.ui.t3quiz.T3QuizFragment.REQUEST)
            val session = if (thread != null && request != null) app.olauncher.ui.t3quiz.QuizSession.existing(thread, request) else null
            val open = session?.phase == app.olauncher.ui.t3quiz.QuizPhase.IDLE || session?.phase == app.olauncher.ui.t3quiz.QuizPhase.FAILED
            if (open) WhereIWas.Keep.YES else WhereIWas.Keep.SKIP
        }
        R.id.appListFragment -> if (LockdownGate.stopIfLocked(activity, Lockdown.Lock.APP_LIST)) WhereIWas.Keep.CUT else WhereIWas.Keep.YES
        R.id.hiddenFragment -> if (LockdownGate.stopIfLocked(activity, Lockdown.Lock.HIDDEN_APPS)) WhereIWas.Keep.CUT else WhereIWas.Keep.YES
        else -> WhereIWas.Keep.YES
    }

    /**
     * Puts the scroll and the box's text back once the top page is up and its rows have loaded (a list reads them off the
     * main thread), checking each frame for [SETTLE_MS] at most
     */
    private fun settle(activity: FragmentActivity, nav: NavController, s: Snap) {
        if (s.scroll == null && s.box == null) return
        val entryId = nav.currentBackStackEntry?.id ?: return
        val started = SystemClock.uptimeMillis()
        var scrollDone = s.scroll == null
        var boxDone = s.box == null
        val root = activity.window.decorView
        val step = object : Runnable {
            override fun run() {
                if (activity.isFinishing || activity.isDestroyed) return
                if (nav.currentBackStackEntry?.id != entryId) return
                val waited = SystemClock.uptimeMillis() - started
                val view = host(activity)?.childFragmentManager?.findFragmentByTag(entryId)?.view
                if (view != null && view.isLaidOut) {
                    if (!scrollDone) scrollDone = applyScroll(view, s, waited)
                    if (!boxDone) boxDone = applyBox(view, s.box!!, waited)
                }
                if ((!scrollDone || !boxDone) && waited < SETTLE_MS) root.postOnAnimation(this)
            }
        }
        root.postOnAnimation(step)
    }

    private fun applyScroll(page: View, s: Snap, waited: Long): Boolean {
        val v = scroller(page, s.scrollerId, s.scrollerClass) ?: return waited >= SETTLE_MS
        when (val scroll = s.scroll) {
            is WhereIWas.Scroll.Offset -> {
                val content = (v as? ViewGroup)?.getChildAt(0)?.height ?: 0
                if (!WhereIWas.offsetReady(scroll.y, content, v.height, waited, SETTLE_MS)) return false
                v.scrollTo(0, scroll.y)
            }
            is WhereIWas.Scroll.Row -> {
                val list = v as? RecyclerView ?: return true
                val count = list.adapter?.itemCount ?: 0
                if (!WhereIWas.rowReady(scroll.position, count, waited, SETTLE_MS)) return false
                if (count == 0) return true
                val at = scroll.position.coerceAtMost(count - 1)
                when (val lm = list.layoutManager) {
                    is LinearLayoutManager -> lm.scrollToPositionWithOffset(at, scroll.top)
                    else -> list.scrollToPosition(at)
                }
            }
            null -> {}
        }
        return true
    }

    private fun applyBox(page: View, box: Box, waited: Long): Boolean {
        val boxes = ArrayList<EditText>()
        collect(page) { if (it is EditText && it.isShown && !KeptText.secret(it)) boxes += it }
        val field = boxes.firstOrNull { box.id != View.NO_ID && it.id == box.id } ?: boxes.singleOrNull()
            ?: return waited >= SETTLE_MS
        val text = WhereIWas.textToRestore(box.text, field.text?.toString().orEmpty()) ?: return true
        field.setText(text)
        runCatching { field.setSelection(box.cursor.coerceIn(0, text.length)) }
        return true
    }

    private fun boxOf(activity: FragmentActivity, page: View): Box? {
        val focused = (activity.currentFocus as? EditText)?.takeIf { !KeptText.secret(it) }
        val field = focused?.takeIf { isInside(it, page) && it.text.isNotEmpty() } ?: run {
            var found: EditText? = null
            collect(page) { if (found == null && it is EditText && it.isShown && it.text.isNotEmpty() && !KeptText.secret(it)) found = it }
            found
        } ?: return null
        return Box(field.id, field.text.toString(), field.selectionEnd.coerceAtLeast(0))
    }

    private fun scrollOf(v: View): WhereIWas.Scroll? = when (v) {
        is RecyclerView -> {
            val lm = v.layoutManager as? LinearLayoutManager
            val first = lm?.findFirstVisibleItemPosition() ?: RecyclerView.NO_POSITION
            if (lm == null || first == RecyclerView.NO_POSITION) null
            else WhereIWas.Scroll.Row(first, (lm.findViewByPosition(first)?.top ?: 0) - v.paddingTop)
        }
        else -> v.scrollY.takeIf { it > 0 }?.let { WhereIWas.Scroll.Offset(it) }
    }

    /**
     * The page's main vertical scroller: the one with [id] and [cls] when given, else the biggest one on screen that holds
     * the middle of the screen (a pager's other pages are off screen, so only the page shown counts)
     */
    private fun scroller(page: View, id: Int, cls: String?): View? {
        val candidates = ArrayList<View>()
        val rect = Rect()
        val middle = page.resources.displayMetrics.widthPixels / 2
        collect(page) { v ->
            val vertical = when (v) {
                is RecyclerView -> v.layoutManager?.canScrollVertically() == true
                is ScrollView, is NestedScrollView -> true
                else -> false
            }
            if (vertical && v.isShown && v.getGlobalVisibleRect(rect) && middle in rect.left until rect.right) candidates += v
        }
        if (id != View.NO_ID) candidates.firstOrNull { it.id == id && it.javaClass.name == cls }?.let { return it }
        return candidates.maxByOrNull { it.width.toLong() * it.height }
    }

    private fun collect(v: View, each: (View) -> Unit) {
        each(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i), each)
    }

    private fun isInside(v: View, parent: View): Boolean {
        var p: Any? = v
        while (p is View) {
            if (p === parent) return true
            p = p.parent
        }
        return false
    }

    fun argsOf(activity: FragmentActivity, entry: NavBackStackEntry): Bundle? =
        host(activity)?.childFragmentManager?.findFragmentByTag(entry.id)?.arguments ?: entry.arguments

    private fun host(activity: FragmentActivity): NavHostFragment? =
        activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
}
