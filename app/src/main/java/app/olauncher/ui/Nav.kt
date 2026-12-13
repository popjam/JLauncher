package app.olauncher.ui

import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraph
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.NavStack
import app.olauncher.helper.SwipeTargets

/**
 * A page to jump to: its nav graph [destination] with [args], and [label], its name (not shown on
 * screen; kept for logs and tests). Made by [Routes].
 */
class NavRoute(val destination: Int, val args: Bundle = Bundle(), val label: String = "")

/**
 * Every page-to-page jump goes through [open] (list → page, hold a thing → its page, header → settings,
 * swipe up → parent list): if the page asked for (same destination and same key — the same place, the
 * same list) is already on the back stack, it goes back to it, handing it the new arguments; otherwise
 * it pushes it. Loops never pile pages up and Back always unwinds what's on screen.
 *
 * A destination's key is what [keyOf] reads from its arguments (a stat's id, a place's id, a list's id,
 * a settings page); destinations without one are keyed by all their arguments. A pager page keeps its
 * own `arguments` up to date as it's swiped (as [DetailPagerFragment] and [ListCarouselFragment] do), so
 * the key of a page on the stack is the thing it shows now.
 */
object Nav {

    /** The key argument of each destination that has one */
    private val keyArgs: Map<Int, String> = mapOf(
        R.id.statFragment to StatFragment.STAT_ID,
        R.id.dayFragment to DayFragment.DATE,
        R.id.placePageFragment to PlacePageFragment.ID,
        R.id.shopPageFragment to ShopPageFragment.SHOP,
        R.id.categoryPageFragment to CategoryPageFragment.CATEGORY,
        R.id.goosepipeUpdateFragment to GoosepipeUpdatePageFragment.UPDATE,
        R.id.meowfiaCardFragment to MeowfiaCardPageFragment.CARD,
        R.id.appPageFragment to AppPageFragment.APP,
        R.id.statListFragment to ListCarouselFragment.LIST,
        R.id.personPageFragment to PersonPageFragment.PERSON,
        R.id.massageAppointmentFragment to MassageAppointmentPageFragment.APPOINTMENT,
        R.id.massageClientFragment to MassageClientPageFragment.CLIENT,
        // An issue's stories pager is the same page whichever subreddit it shows (the reader goes back to it at another)
        R.id.newsletterStoriesFragment to NewsletterStoriesFragment.FILE,
        R.id.tamaEncyclopediaPageFragment to TamaEncyclopediaPageFragment.SLUG,
        R.id.tamaViewerFragment to TamaViewerFragment.SLUG,
    )

    /** Arguments that never make two pages different (which way a swipe came from, a row to light up) */
    private val ignored = setOf(SwipeTargets.SWIPE_BACK, SettingsBaseFragment.HIGHLIGHT, SupplementsFragment.SELECTED, NewsletterStoriesFragment.ORDER,
        Routes.FOCUS, LockdownFragment.LOCK_FOR)

    /** Destinations there's only ever one of: whatever their arguments, asking for one goes back to it */
    private val single = setOf(R.id.mainFragment)

    /** [destination]'s key in [args] */
    fun keyOf(destination: Int, args: Bundle?): String {
        if (destination in single) return ""
        // A settings page is the same page whether it was asked for by OPEN or PAGE
        if (destination == R.id.settingsFragment) {
            val page = args?.getString(SettingsFragment.PAGE) ?: args?.getString(SettingsFragment.OPEN) ?: return ""
            return page + "/" + args?.getString(Routes.ITEM).orEmpty()
        }
        keyArgs[destination]?.let { name ->
            @Suppress("DEPRECATION") return args?.get(name)?.toString().orEmpty()
        }
        if (args == null) return ""
        @Suppress("DEPRECATION") val map = args.keySet().associateWith { args.get(it) }
        return NavStack.argsKey(map, ignored)
    }

    /** Opens [route] from [from] by the rule above */
    fun open(from: Fragment, route: NavRoute?) {
        if (route == null) return
        open(from, route.destination, route.args)
    }

    /** Opens [destination] with [args] from [from] by the rule above, fading like the stat pages */
    fun open(from: Fragment, destination: Int, args: Bundle? = null, options: NavOptions? = null) {
        val nav = runCatching { from.findNavController() }.getOrNull() ?: return
        runCatching { open(nav, from.navHost(), destination, args, options) }
    }

    /**
     * Opens [routes] one after another, each by the rule above, as if each had been tapped in turn, so
     * Back unwinds them one at a time (a hint's jump: Projects › Goosepipe › Updates › the update). Only
     * the last page fades in; the ones under it are made when Back reaches them. [then] gets the page
     * landed on once it's there (to show a sheet over it, say).
     */
    fun openAll(from: Fragment, routes: List<NavRoute>, then: ((Fragment) -> Unit)? = null) {
        val nav = runCatching { from.findNavController() }.getOrNull() ?: return
        val host = from.navHost()
        runCatching {
            routes.forEachIndexed { i, r -> open(nav, host, r.destination, r.args, if (i == routes.lastIndex) FADE else STILL) }
        }
        if (then == null || host == null) return
        runCatching {
            val manager = host.childFragmentManager
            manager.executePendingTransactions()
            val top = nav.currentBackStackEntry?.id?.let { manager.findFragmentByTag(it) } ?: return
            then(top)
        }
    }

    private fun open(nav: NavController, host: NavHostFragment?, destination: Int, args: Bundle?, options: NavOptions?) {
        val entries = nav.currentBackStack.value.filter { it.destination !is NavGraph }
        val pages = entries.map { NavStack.Page(it.destination.id, keyOf(it.destination.id, currentArgs(host, it))) }
        when (val step = NavStack.step(pages, NavStack.Page(destination, keyOf(destination, args)))) {
            NavStack.Step.Push -> nav.navigate(destination, args, options ?: FADE)
            is NavStack.Step.PopTo -> {
                val target = entries[step.index]
                // Hand it the arguments asked for (a supplement to show, say); its view is built again from them
                if (args != null) host?.childFragmentManager?.findFragmentByTag(target.id)?.arguments?.putAll(args)
                while (nav.currentBackStackEntry?.id != target.id) if (!nav.popBackStack()) break
            }
        }
    }

    /** The arguments the page of [entry] has now (a pager updates its own as it's swiped), else the ones it opened with */
    private fun currentArgs(host: NavHostFragment?, entry: NavBackStackEntry): Bundle? =
        host?.childFragmentManager?.findFragmentByTag(entry.id)?.arguments ?: entry.arguments

    private fun Fragment.navHost(): NavHostFragment? {
        var f: Fragment? = this
        while (f != null) {
            if (f is NavHostFragment) return f
            f = f.parentFragment
        }
        return null
    }

    /** Pages pushed under the one shown ([openAll]): no animation going in, the usual fade going back */
    private val STILL: NavOptions = NavOptions.Builder()
        .setPopEnterAnim(R.anim.fade_enter).setPopExitAnim(R.anim.fade_exit)
        .build()

    /** How pages fade in and out */
    val FADE: NavOptions = NavOptions.Builder()
        .setEnterAnim(R.anim.fade_enter).setExitAnim(R.anim.fade_exit)
        .setPopEnterAnim(R.anim.fade_enter).setPopExitAnim(R.anim.fade_exit)
        .build()
}

/**
 * Where pages lead: Home, the list pages (in the [ListCarouselFragment]), the stat and day pages and the
 * settings pages. Pages say where they swipe up to ([CardPageFragment.parentRoute],
 * [ListPageFragment.parentRoute]), where holding their header goes ([CardPageFragment.settingsRoute]) and,
 * for a settings page, the real page it's the settings of ([CardPageFragment.pageRoute]) with these.
 */
object Routes {

    /**
     * Argument: the one thing a settings page is about (Settings › Stats › Steps: the stat's id; a place's
     * id on Settings › Places › Beach house...). Part of the page's key, so each thing's page is its own.
     */
    const val ITEM = "item"

    /** The per-stat settings page's [ITEM] (Settings › Stats › stat) */
    const val STAT = ITEM

    /** Argument: a row to bring into view on the page opened (the day on the Days list); not part of its key */
    const val FOCUS = "focus"

    /** Settings pages added by this update (the settings pages register them) */
    const val SETTINGS_PEOPLE = "people"
    const val SETTINGS_PROJECTS = "projects"
    const val SETTINGS_LISTS = "lists"

    /** Home: the parent of pages that have no other */
    fun home(): NavRoute = NavRoute(R.id.mainFragment, Bundle(), "Home")

    /** The list page [id] ([ListPages]); null when that list isn't there (not built yet, or turned off) */
    fun list(from: Fragment, id: String, focus: String? = null): NavRoute? {
        val context = from.context ?: return null
        if (id !in ListPages.order(context)) return null
        val entry = ListPages.entry(id) ?: return null
        val args = bundleOf(ListCarouselFragment.LIST to id)
        if (focus != null) args.putString(FOCUS, focus)
        return NavRoute(R.id.statListFragment, args, context.getString(entry.title))
    }

    /** A stat's page (Supplements' too, by its id) */
    fun stat(id: String): NavRoute = NavRoute(R.id.statFragment, bundleOf(StatFragment.STAT_ID to id), id)

    /**
     * Where a day's page swipes up to: the Days list on that day's row ([FOCUS]) once the list is there
     * ([ListPages.DAYS]); until then the Stats list, else Home.
     */
    fun days(from: Fragment, date: java.time.LocalDate): NavRoute =
        list(from, ListPages.DAYS, date.toString()) ?: list(from, ListPages.STATS) ?: home()

    /** Settings › [page] (a [SettingsFragment] page key, or one of the SETTINGS_ keys above); Lockdown's too */
    fun settings(from: Fragment, page: String): NavRoute {
        val label = from.context?.getString(R.string.settings).orEmpty()
        return NavRoute(R.id.settingsFragment, bundleOf(SettingsFragment.PAGE to page), label)
    }

    /** The Settings list (every category) */
    fun settingsList(from: Fragment): NavRoute =
        NavRoute(R.id.settingsFragment, Bundle(), from.context?.getString(R.string.settings).orEmpty())

    /**
     * One thing's own settings page: Settings › [page] › [item] (a stat, a place, a shop...). What it shows
     * is built by [SettingsFragment] for that page; swiping goes through the [SettingsLinks.siblings].
     */
    fun itemSettings(from: Fragment, page: String, item: String): NavRoute =
        settings(from, page).also { it.args.putString(ITEM, item) }

    /** A stat's own settings page: Settings › Stats › the stat (the Lockdown stat's is Settings › Lockdown) */
    fun statSettings(from: Fragment, statId: String): NavRoute {
        // The Lockdown stat's settings are Lockdown's own
        val lockdown = from.context?.let { app.olauncher.helper.AutoStats.keyed(it, app.olauncher.helper.AutoStats.LOCKDOWN) }
        if (app.olauncher.helper.StatSettings.isLockdown(statId, lockdown)) return settings(from, SettingsFragment.LOCKDOWN)
        return itemSettings(from, SettingsFragment.STATS, statId)
    }
}
