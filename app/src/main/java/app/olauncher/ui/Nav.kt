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
 * A page to jump to: its nav graph [destination] with [args], and [label], the name the swipe-up cue
 * shows ("↑ Places"). Made by [Routes].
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
        R.id.vibeProjectPageFragment to VibeProjectPageFragment.PROJECT,
        R.id.appPageFragment to AppPageFragment.APP,
        R.id.statListFragment to ListCarouselFragment.LIST,
        R.id.personPageFragment to PersonPageFragment.PERSON,
    )

    /** Arguments that never make two pages different (which way a swipe came from, a row to light up) */
    private val ignored = setOf(SwipeTargets.SWIPE_BACK, SettingsBaseFragment.HIGHLIGHT, SupplementsFragment.SELECTED, NewsletterStoriesFragment.ORDER)

    /** [destination]'s key in [args] */
    fun keyOf(destination: Int, args: Bundle?): String {
        // A settings page is the same page whether it was asked for by OPEN or PAGE
        if (destination == R.id.settingsFragment) {
            val page = args?.getString(SettingsFragment.PAGE) ?: args?.getString(SettingsFragment.OPEN) ?: return ""
            return page + "/" + args?.getString(Routes.STAT).orEmpty()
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

    /** How pages fade in and out */
    val FADE: NavOptions = NavOptions.Builder()
        .setEnterAnim(R.anim.fade_enter).setExitAnim(R.anim.fade_exit)
        .setPopEnterAnim(R.anim.fade_enter).setPopExitAnim(R.anim.fade_exit)
        .build()
}

/**
 * Where pages lead: the list pages (in the [ListCarouselFragment]) and the settings pages. Pages say
 * where they swipe up to ([CardPageFragment.parentRoute]) and where holding their header goes
 * ([CardPageFragment.settingsRoute]) with these.
 */
object Routes {

    /** Argument for the per-stat settings page (Settings › Stats › stat), built by the settings pages */
    const val STAT = "stat"

    /** Settings pages added by this update (the settings pages register them) */
    const val SETTINGS_PEOPLE = "people"
    const val SETTINGS_PROJECTS = "projects"
    const val SETTINGS_LISTS = "lists"

    /** The list page [id] ([ListPages]); null when that list isn't there (not built yet, or turned off) */
    fun list(from: Fragment, id: String): NavRoute? {
        val context = from.context ?: return null
        if (id !in ListPages.order(context)) return null
        val entry = ListPages.entry(id) ?: return null
        return NavRoute(R.id.statListFragment, bundleOf(ListCarouselFragment.LIST to id), context.getString(entry.title))
    }

    /** Settings › [page] (a [SettingsFragment] page key, or one of the SETTINGS_ keys above) */
    fun settings(from: Fragment, page: String): NavRoute {
        val label = from.context?.getString(R.string.settings).orEmpty()
        return if (page == SettingsFragment.LOCKDOWN) NavRoute(R.id.lockdownFragment, Bundle(), label)
        else NavRoute(R.id.settingsFragment, bundleOf(SettingsFragment.PAGE to page), label)
    }

    /** A stat's own settings page: Settings › Stats, told which stat ([STAT]) */
    fun statSettings(from: Fragment, statId: String): NavRoute =
        settings(from, SettingsFragment.STATS).also { it.args.putString(STAT, statId) }
}
