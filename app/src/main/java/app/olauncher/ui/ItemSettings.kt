package app.olauncher.ui

import android.content.Context
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.AppGroups
import app.olauncher.helper.Arrangement
import app.olauncher.helper.ItemIcons
import app.olauncher.helper.Lists
import app.olauncher.helper.PlaceMath
import app.olauncher.helper.Places
import app.olauncher.helper.SettingsPages
import app.olauncher.helper.Social
import app.olauncher.helper.Spending
import app.olauncher.ui.StatPageFragment.Companion.NOT_APPS

/**
 * One thing's own settings page (Settings › Places › Beach house, Settings › Money › Woolworths,
 * Settings › People › Mum, Settings › Apps › Instagram): what its page's header hold opens, and holding
 * this page's header goes back to it ([SettingsLinks]). Items are kept as [Routes.ITEM]:
 * - [SettingsFragment.PLACES]: the place's id
 * - [SettingsFragment.MONEY]: `shop:<shop>` or `category:<category>` ([shop], [category])
 * - [SettingsFragment.PEOPLE]: the person's key
 * - [SettingsFragment.APPS]: the app's name (as its page has it)
 */
internal class ItemSettingsPage(private val page: SettingsFragment) {

    companion object {
        /** Settings pages that have a page per thing here */
        val KINDS = setOf(SettingsFragment.PLACES, SettingsFragment.MONEY, SettingsFragment.PEOPLE, SettingsFragment.APPS)

        private const val SHOP = "shop:"
        private const val CATEGORY = "category:"

        fun shop(name: String) = SHOP + name
        fun category(name: String) = CATEGORY + name

        /** A Money item's shop, or null */
        fun shopOf(item: String): String? = item.takeIf { it.startsWith(SHOP) }?.removePrefix(SHOP)
        fun categoryOf(item: String): String? = item.takeIf { it.startsWith(CATEGORY) }?.removePrefix(CATEGORY)

        /** The page [item] of [kind] is the settings of */
        fun pageOf(kind: String, item: String): NavRoute? = when (kind) {
            SettingsFragment.PLACES -> item.toIntOrNull()?.let { NavRoute(R.id.placePageFragment, PlacePageFragment.args(it)) }
            SettingsFragment.MONEY -> shopOf(item)?.let { NavRoute(R.id.shopPageFragment, ShopPageFragment.args(it)) }
                ?: categoryOf(item)?.let { NavRoute(R.id.categoryPageFragment, CategoryPageFragment.args(it)) }
            SettingsFragment.PEOPLE -> NavRoute(R.id.personPageFragment, PersonPageFragment.args(item))
            SettingsFragment.APPS -> NavRoute(R.id.appPageFragment, AppPageFragment.args(item))
            else -> null
        }

        /** The things whose settings pages swipe with [item]'s: the same as their pages do ([DetailPagerFragment]'s order) */
        fun siblings(context: Context, kind: String, item: String): List<String> {
            fun order(list: String, keys: List<String>, opened: String) = ListSources.pagerOrder(context, list, keys, opened)
            return when (kind) {
                SettingsFragment.PLACES -> order(ListPages.PLACES, ListSources.placeKeys(context), item)
                SettingsFragment.PEOPLE -> order(ListPages.PEOPLE, ListSources.people(context).map { it.key }, item)
                SettingsFragment.MONEY -> {
                    val purchases = Spending.purchases(context)
                    shopOf(item)?.let { s -> order(ListPages.SHOPS, ListSources.shopKeys(purchases), s).map { shop(it) } }
                        ?: categoryOf(item)?.let { c -> order(ListPages.CATEGORIES, ListSources.categoryKeys(context, purchases), c).map { category(it) } }
                        ?: listOf(item)
                }
                SettingsFragment.APPS -> {
                    val usage = AppGroups.usage(context, NOT_APPS)
                    val totals = AppGroups.totals(usage)
                    val resolved = AppGroups.resolve(totals, AppGroups.manual(context))
                    val apps = resolved.entries.groupBy({ it.value }, { totals[it.key] ?: 0L })
                        .mapValues { it.value.sum() }.filterValues { it >= 60_000L }
                        .entries.sortedByDescending { it.value }.map { it.key }
                    if (item in apps) apps else listOf(item) + apps
                }
                else -> listOf(item)
            }
        }
    }

    private val context: Context get() = page.requireContext()
    private fun getString(id: Int) = context.getString(id)

    fun title(kind: String, item: String): String = when (kind) {
        SettingsFragment.PLACES -> item.toIntOrNull()?.let { Places.place(context, it)?.name }
        SettingsFragment.MONEY -> shopOf(item) ?: categoryOf(item)
        SettingsFragment.PEOPLE -> app.olauncher.helper.PeopleList.names(ListSources.peopleDays(context))[item]
        else -> item
    } ?: item

    fun icon(kind: String): String = when (kind) {
        SettingsFragment.PLACES -> ListIcons.PIN
        SettingsFragment.MONEY -> StatIcons.MONEY
        SettingsFragment.PEOPLE -> ListIcons.PERSON
        else -> StatIcons.SCREEN
    }

    fun color(kind: String, item: String): Int? = when (kind) {
        SettingsFragment.PLACES -> item.toIntOrNull()?.let { Places.place(context, it)?.color }
        SettingsFragment.MONEY -> moneyGoldColor
        SettingsFragment.PEOPLE -> ListSources.personColor(item)
        else -> null
    }

    fun rows(kind: String, item: String): SettingsBaseFragment.Rows = when (kind) {
        SettingsFragment.PLACES -> item.toIntOrNull()?.let { Places.place(context, it) }?.let { placeRows(it) }
        SettingsFragment.MONEY -> shopOf(item)?.let { shopRows(it) } ?: categoryOf(item)?.let { categoryRows(it) }
        SettingsFragment.PEOPLE -> SettingsBaseFragment.Rows(showInList(ListPages.PEOPLE, item))
        SettingsFragment.APPS -> appRows(item)
        else -> null
    } ?: SettingsBaseFragment.Rows(page.noneRow("none"))

    /** Whether [key] shows on list [listId] (a switch; off hides it there, as the list's Hide does) */
    private fun showInList(listId: String, key: String): SettingItem {
        val name = SettingsPages.listArrangement(listId)
        val hidden = Arrangement.hidden(context, name)
        return page.switch("showInList", getString(R.string.item_show_in_list), R.string.info_item_show_in_list, key !in hidden) { on ->
            val now = Arrangement.hidden(context, name)
            Arrangement.setHidden(context, name, if (on) now - key else now + key)
            page.render()
        }
    }

    // --- A place: what its page's Edit card had ---

    private fun placeRows(place: PlaceMath.Place): SettingsBaseFragment.Rows {
        val on = Lists.on(context)
        val app = context.applicationContext
        fun save(changed: PlaceMath.Place) {
            val typed = if (on) Places.place(context, place.id)?.name else null
            Places.update(context, if (typed != null) changed.copy(name = typed) else changed)
            page.render()
        }
        val items = mutableListOf<SettingItem?>()
        if (on) items += page.textRow(TextRow("name", getString(R.string.places_name), place.name, getString(R.string.info_item_name)) { text ->
            val now = Places.place(app, place.id)
            if (now != null && text.isNotBlank()) Places.update(app, now.copy(name = text.trim()))
        })
        else items += page.row("name", getString(R.string.places_name), R.string.info_item_name, place.name) {
            page.askPlaceName(getString(R.string.rename), place.name) { save(place.copy(name = it)) }
        }
        items += page.row("icon", getString(R.string.places_icon), R.string.info_item_icon, control = Control.Opens) {
            page.pickPlaceIcon(place) { save(place.copy(icon = it)) }
        }
        items += page.row("colour", getString(R.string.places_color), R.string.info_place_shuffle, getString(R.string.places_shuffle)) {
            Places.shuffleColor(context, place.id)
            page.render()
        }.let { row ->
            if (!on) row
            else row.copy(onTap = null, hold = listOf(HoldList.Action(getString(R.string.places_shuffle), R.drawable.ic_hold_refresh, "shuffle-colour") { row.onTap?.invoke() }),
                control = Control.Colour(place.color) { c -> save((Places.place(context, place.id) ?: place).copy(color = c)) })
        }
        items += page.row("bubbleSize", getString(R.string.places_bubble_size), R.string.info_place_bubble_size,
            if (place.hasLocation) page.bubbleSizeOf(place.range) else getString(R.string.places_set_on_map)) {
            if (!place.hasLocation) PlaceMapFragment.openFor(page, place)
            else page.pickBubbleSize(place.range) { radius -> page.placeChange(place.id) { save(place.copy(range = radius)) } }
        }
        items += page.row("map", getString(R.string.places_set_on_map), R.string.info_place_map, control = Control.Opens) {
            PlaceMapFragment.openFor(page, place)
        }
        items += SettingLabel(getString(R.string.places_wifi))
        val wifi = mutableListOf<SettingItem?>()
        place.ssids.sorted().forEach { ssid ->
            wifi += page.row("wifi.$ssid", ssid, R.string.info_place_wifi, getString(R.string.remove)) {
                page.placeChange(place.id) { save(place.copy(ssids = place.ssids - ssid)) }
            }
        }
        val add = page.row("addWifi", getString(R.string.places_add_network), R.string.info_place_add_wifi, faded = true) {
            page.pickNetwork(Places.all(context).flatMap { it.ssids }.toSet()) { ssid -> save(place.copy(ssids = place.ssids + ssid)) }
        }
        items += page.grouped(if (on) listOf(add) + wifi else wifi + add)
        items += SettingLabel("")
        val kinds = listOf(null, PlaceMath.Tag.HOME, PlaceMath.Tag.WORK)
        items += page.segment("kind", getString(R.string.places_kind), R.string.info_place_kind,
            listOf(getString(R.string.places_kind_other), getString(R.string.places_kind_home), getString(R.string.work)), kinds.indexOf(place.tag)) { i ->
            val tag = kinds[i]
            if (tag != place.tag) page.placeChange(place.id) {
                save(place.copy(tag = tag))
                if (tag == PlaceMath.Tag.WORK) runCatching { Social.refresh(context) }
            }
        }
        items += showInList(ListPages.PLACES, place.id.toString())
        items += SettingLabel("")
        items += page.row("remove", getString(R.string.places_remove), R.string.info_place_remove, danger = true) {
            page.removePlace(place) { gone() }
        }
        return SettingsBaseFragment.Rows(items)
    }

    // --- A shop: its icon, the names it goes by, Merge with… and Split (what its page's Names card had) ---

    private fun shopRows(shop: String): SettingsBaseFragment.Rows {
        val names = Spending.names(context, shop)
        val items = mutableListOf<SettingItem?>()
        items += iconRow(ItemIcons.Kind.SHOP, shop)
        items += showInList(ListPages.SHOPS, shop)
        items += SettingLabel(getString(R.string.money_names))
        items += page.grouped(names.map { name -> page.row("name.$name", name, R.string.info_item_names) })
        items += page.row("merge", getString(R.string.money_merge), R.string.info_money_merge, control = Control.Opens) { askMerge(shop, names) }
        if (names.size > 1) items += page.row("split", getString(R.string.money_split), R.string.info_item_split) {
            Spending.splitShops(context, names)
            gone()
        }
        return SettingsBaseFragment.Rows(items)
    }

    private fun categoryRows(category: String): SettingsBaseFragment.Rows =
        SettingsBaseFragment.Rows(iconRow(ItemIcons.Kind.CATEGORY, category), showInList(ListPages.CATEGORIES, category))

    private fun iconRow(kind: ItemIcons.Kind, name: String) =
        page.row("icon", getString(R.string.places_icon), R.string.info_item_icon, control = Control.Opens) {
            page.pickItemIcon(kind, name) { page.render() }
        }

    /** Picks other shops to count as [shop] */
    private fun askMerge(shop: String, names: List<String>) {
        val all = Spending.purchases(context)
        val others = all.filter { it.brand != shop && !it.manual }.groupBy { it.brand }
            .entries.sortedByDescending { (_, list) -> list.sumOf { it.cents } }.map { it.key }
        if (others.isEmpty()) return
        val picked = BooleanArray(others.size)
        Sheet(context)
            .setTitle(context.getString(R.string.money_merge_title, shop))
            .setMultiChoiceItems(others.toTypedArray(), picked) { _, i, on -> picked[i] = on }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                val brands = others.filterIndexed { i, _ -> picked[i] }.toSet()
                if (brands.isEmpty()) return@setPositiveButton
                val moving = all.filter { it.brand in brands }.map { it.merchant }.distinct()
                Spending.mergeShops(context, names.first(), moving)
                page.render()
            }
            .show()
    }

    // --- An app: the names it goes by, Combine with… and Split (what its page's Names card had) ---

    private fun appRows(app: String): SettingsBaseFragment.Rows {
        val usage = AppGroups.usage(context, NOT_APPS)
        val totals = AppGroups.totals(usage)
        val manual = AppGroups.manual(context)
        val members = AppGroups.members(totals, manual, app).ifEmpty { listOf(app) }
        val items = mutableListOf<SettingItem?>()
        items += SettingLabel(getString(R.string.app_names))
        items += page.grouped(members.map { name -> page.row("name.$name", name, R.string.info_item_names) })
        items += page.row("combine", getString(R.string.app_combine), R.string.info_app_combine, control = Control.Opens) { combine(app, totals, manual) }
        if (AppGroups.isCombined(manual, app)) items += page.row("split", getString(R.string.app_split), R.string.info_item_split) {
            AppGroups.setManual(context, AppGroups.split(manual, app))
            if (AppGroups.members(totals, AppGroups.manual(context), app).isEmpty()) gone() else page.render()
        }
        return SettingsBaseFragment.Rows(items)
    }

    /** Picks apps to combine with [app], then the name they're shown under; then the combined app's page */
    private fun combine(app: String, totals: Map<String, Long>, manual: Map<String, String>) {
        val resolved = AppGroups.resolve(totals, manual)
        val others = resolved.entries.groupBy({ it.value }, { totals[it.key] ?: 0L }).mapValues { it.value.sum() }
            .filterKeys { it != app }.entries.sortedByDescending { it.value }.map { it.key }
        if (others.isEmpty()) return
        val picked = BooleanArray(others.size)
        Sheet(context)
            .setTitle(R.string.app_combine)
            .setMultiChoiceItems(others.toTypedArray(), picked) { _, i, on -> picked[i] = on }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.next) { _, _ ->
                val names = listOf(app) + others.filterIndexed { i, _ -> picked[i] }
                if (names.size < 2) return@setPositiveButton
                Sheet(context)
                    .setTitle(R.string.app_shown_name)
                    .setItems(names.toTypedArray()) { _, i ->
                        AppGroups.setManual(context, AppGroups.combine(manual, names, names[i]))
                        if (names[i] == app) page.render() else gone()
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            .show()
    }

    /** The thing this page was about is gone (removed, split): back to where it was opened from, past its own page */
    private fun gone() {
        if (!page.isAdded) return
        val nav = page.findNavController()
        nav.popBackStack()
        // Its page, if it was under these settings, is about nothing now too
        val below = nav.currentDestination?.id
        if (below == R.id.placePageFragment || below == R.id.shopPageFragment || below == R.id.appPageFragment) nav.popBackStack()
    }
}
