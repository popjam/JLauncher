package app.olauncher.helper

import app.olauncher.ui.SettingsFragment

/**
 * Home on Home: what pressing Home does while already on the home screen, and the plain model of
 * "Where I was" (the last JLauncher page left by Home or an app switch, rebuilt on the next Home press).
 * Pure, so it can be tested; [app.olauncher.ui.WhereIWasPages] does the Android side.
 */
object WhereIWas {

    /** The setting (Settings › Gestures › Home on Home); stored as its [code] */
    enum class Choice(val code: Int) {
        NOTHING(0), RECENTS(1), WHERE_I_WAS(2);

        companion object {
            fun of(code: Int): Choice? = values().firstOrNull { it.code == code }
        }
    }

    /**
     * The setting from what's stored: [stored] (the new setting's code, null when never set), else the old
     * "Home button for recents" switch ([oldRecents], null when never set): on → Recent apps, off → Where I was.
     * Where I was is the default.
     */
    fun choice(stored: Int?, oldRecents: Boolean?): Choice {
        stored?.let { Choice.of(it) }?.let { return it }
        return if (oldRecents == true) Choice.RECENTS else Choice.WHERE_I_WAS
    }

    /** What a Home press does */
    enum class Action { NONE, RECENTS, RESTORE }

    fun onHome(homeShown: Boolean, resumed: Boolean, leftForAnother: Boolean, sentHome: Boolean): Boolean =
        homeShown && resumed && !leftForAnother && !sentHome

    private const val SENT_HOME_MS = 2_000L

    fun sentHome(sentAt: Long?, now: Long): Boolean = sentAt != null && now - sentAt in 0..SENT_HOME_MS

    fun action(choice: Choice, alreadyHome: Boolean, service: Boolean, remembered: Boolean): Action = when {
        !alreadyHome -> Action.NONE
        choice == Choice.RECENTS && service -> Action.RECENTS
        choice == Choice.WHERE_I_WAS && remembered -> Action.RESTORE
        else -> Action.NONE
    }

    /** One page on the stack (Home not included), bottom first */
    data class Page<A>(val destination: Int, val args: A)

    /** Whether a page is brought back */
    enum class Keep {
        /** Rebuilt */
        YES,

        /** Left out alone (the pause page, a quiz already sent) */
        SKIP,

        /** Left out with everything above it, which was opened from it (a page lockdown now locks) */
        CUT,
    }

    /** The pages to bring back from [pages] (bottom first), by [keep] */
    fun <A> pagesToRestore(pages: List<Page<A>>, keep: (Page<A>) -> Keep): List<Page<A>> {
        val out = ArrayList<Page<A>>()
        for (page in pages) when (keep(page)) {
            Keep.YES -> out += page
            Keep.SKIP -> {}
            Keep.CUT -> return out
        }
        return out
    }

    fun <A> anyCut(pages: List<Page<A>>, keep: (Page<A>) -> Keep): Boolean = pages.any { keep(it) == Keep.CUT }

    fun isHiddenApps(page: String?, open: String?): Boolean = (page ?: open) == SettingsFragment.HIDDEN_APPS

    /** Which way the top page comes back */
    enum class Edge { LEFT, RIGHT, UP }

    /**
     * The edge the pages come back from: the side the first page was swiped in from on Home ([swipeBack] of the
     * first page: 1 = a swipe left, so it came in from the right; -1 = from the left), else up from the bottom.
     */
    fun edge(swipeBack: Int?): Edge = when {
        swipeBack == null -> Edge.UP
        swipeBack > 0 -> Edge.RIGHT
        swipeBack < 0 -> Edge.LEFT
        else -> Edge.UP
    }

    /** Where a scrolled list or page was: a scroll offset, or a list's first row and how far it was scrolled past its top */
    sealed class Scroll {
        data class Offset(val y: Int) : Scroll()
        data class Row(val position: Int, val top: Int) : Scroll()
    }

    /**
     * Whether a saved [Scroll.Offset] can be put back on a page whose content is [contentHeight] tall in a view [viewHeight]
     * tall: once the content is long enough, or it has had [waitedMs] of [maxWaitMs] to load (then as far as it goes)
     */
    fun offsetReady(y: Int, contentHeight: Int, viewHeight: Int, waitedMs: Long, maxWaitMs: Long): Boolean =
        y <= 0 || contentHeight - viewHeight >= y || waitedMs >= maxWaitMs

    /** Whether a saved [Scroll.Row] can be put back: once the list has that row, or it has waited long enough */
    fun rowReady(position: Int, itemCount: Int, waitedMs: Long, maxWaitMs: Long): Boolean =
        position < itemCount || waitedMs >= maxWaitMs

    /**
     * The text left in a page's box goes back only into an empty box: a page that keeps its own draft (New update)
     * has put it back already, and doubling it would be worse than leaving it
     */
    fun textToRestore(saved: String?, current: String): String? =
        saved?.takeIf { it.isNotEmpty() && current.isEmpty() }
}
