package app.olauncher.ui

import android.content.Context
import androidx.fragment.app.Fragment
import app.olauncher.helper.AutoStats
import app.olauncher.helper.PageParents
import app.olauncher.helper.StatSettings

/**
 * How settings pages tie to the real pages they're the settings of, in one place.
 *
 * Holding a page's header opens its own settings ([CardPageFragment.settingsRoute], e.g.
 * `Routes.itemSettings(this, SettingsFragment.PLACES, id)`); holding that settings page's header goes back
 * to the page ([CardPageFragment.pageRoute], which [SettingsFragment] reads from [pages] here). Both go
 * through [Nav.open], so the page underneath is popped back to rather than pushed again.
 *
 * To give a kind of thing its own settings pages (Settings › Places › Beach house):
 * 1. its page: `override val settingsRoute get() = Routes.itemSettings(this, SettingsFragment.PLACES, id.toString())`
 * 2. here, in [pages]: the page for an item (`item != null -> NavRoute(R.id.placePageFragment, PlacePageFragment.args(item.toInt()))`)
 * 3. here, in [siblings]: the items in their pages' order, for swiping (`SettingsFragment.PLACES to { c, _ -> ListSources.placeKeys(c) }`)
 * 4. in [SettingsFragment]: the rows of an item's page (as `statId` / [StatSettingsPage] do for stats).
 */
object SettingsLinks {

    /** Each settings page's real page: the category's list page (no item), or the item's own page */
    private val pages: Map<String, (Fragment, String?) -> NavRoute?> = mapOf(
        SettingsFragment.STATS to { f, item ->
            when (item) {
                null -> Routes.list(f, ListPages.STATS)
                StatSettingsPage.NEW -> null
                else -> Routes.stat(item)
            }
        },
        SettingsFragment.PLACES to { f, item -> if (item == null) Routes.list(f, ListPages.PLACES) else ItemSettingsPage.pageOf(SettingsFragment.PLACES, item) },
        SettingsFragment.PEOPLE to { f, item -> if (item == null) Routes.list(f, ListPages.PEOPLE) else ItemSettingsPage.pageOf(SettingsFragment.PEOPLE, item) },
        SettingsFragment.PROJECTS to { f, item -> if (item == null) Routes.list(f, ListPages.PROJECTS) else ProjectSettingsPage.pageRoute(f, item) },
        SettingsFragment.MONEY to { f, item -> if (item == null) Routes.list(f, ListPages.SHOPS) else ItemSettingsPage.pageOf(SettingsFragment.MONEY, item) },
        SettingsFragment.APPS to { _, item -> item?.let { ItemSettingsPage.pageOf(SettingsFragment.APPS, it) } },
        // Settings › Lists › a list (its Search): that list
        SettingsFragment.LISTS to { f, item ->
            if (item == null) f.context?.let { ProjectFolders.route(it, ListPages.FOLDER) }
            else DataLists.fromSearchId(item).let { (id, key) -> if (id == DataLists.SNAPSHOT) null else f.context?.let { DataLists.route(it, id, key) } }
        },
        // Lockdown's settings are the Lockdown stat's
        SettingsFragment.LOCKDOWN to { f, _ -> f.context?.let { AutoStats.id(it, AutoStats.LOCKDOWN) }?.let { Routes.stat(it) } },
    )

    /** Things whose settings pages are swiped through side by side: every item of the kind, in its pages' order */
    private val siblings: Map<String, (Context, String) -> List<String>> = mapOf(
        // Not the Lockdown stat's: its settings are Lockdown's
        SettingsFragment.STATS to { c, _ -> StatSettings.swiped(StatFragment.pageIds(c), AutoStats.keyed(c, AutoStats.LOCKDOWN)) },
        SettingsFragment.PLACES to { c, item -> ItemSettingsPage.siblings(c, SettingsFragment.PLACES, item) },
        SettingsFragment.PEOPLE to { c, item -> ItemSettingsPage.siblings(c, SettingsFragment.PEOPLE, item) },
        SettingsFragment.MONEY to { c, item -> ItemSettingsPage.siblings(c, SettingsFragment.MONEY, item) },
        SettingsFragment.APPS to { c, item -> ItemSettingsPage.siblings(c, SettingsFragment.APPS, item) },
        SettingsFragment.PROJECTS to { c, item -> ProjectSettingsPage.siblings(c, item) },
        SettingsFragment.HOME to { c, item -> HomeSettingsPage.siblings(c, item) },
    )

    fun page(from: Fragment, page: String?, item: String?): NavRoute? =
        if (page.isNullOrEmpty()) Routes.list(from, ListPages.PROJECTS) else pages[page]?.invoke(from, item)

    /** The items whose settings pages are swiped through with [item]'s (always holding [item]) */
    fun siblings(context: Context, page: String, item: String): List<String> {
        if (item == StatSettingsPage.NEW) return listOf(item)
        val all = runCatching { siblings[page]?.invoke(context, item) }.getOrNull().orEmpty()
        return if (item in all) all else listOf(item)
    }

    fun parent(from: Fragment, page: String?, item: String?): NavRoute = if (page == SettingsFragment.PROJECTS && item != null && T3SettingsLists.isAvatar(item))
        Routes.settings(from, SettingsFragment.HOME)
    else if (page == SettingsFragment.PROJECTS && item != null && T3SettingsLists.isGroupPath(item))
        T3SettingsPage.parentRoute(from, item) ?: Routes.settings(from, page)
    else if (page == SettingsFragment.HOME && item != null && HomeSettingsPage.partOf(item) != null)
        Routes.itemSettings(from, SettingsFragment.HOME, HomeSettingsPage.PARTS) else when (val up = PageParents.settings(page, item)) {
        PageParents.JLAUNCHER -> from.context?.let { ProjectFolders.route(it, ProjectRegistry.JLAUNCHER) } ?: Routes.home()
        PageParents.SETTINGS_LIST -> Routes.settingsList(from)
        else -> Routes.settings(from, up)
    }
}
