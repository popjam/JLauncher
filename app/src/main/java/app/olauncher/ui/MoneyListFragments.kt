package app.olauncher.ui

import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.ItemIcons
import app.olauncher.helper.Spending

/**
 * The Shops list page: every shop with its icon and this month's spend there, most recently shopped at
 * first until rows are dragged. Tap opens its page; the hold menu has Hide and Merge with….
 */
class ShopListFragment : ListPageFragment() {

    override val title: String get() = getString(R.string.list_shops)
    override val titleIcon: String get() = ListIcons.BAG
    override val settingsRoute: NavRoute get() = Routes.settings(this, SettingsFragment.MONEY)
    override val arrangeName: String get() = ListSources.arrangeName(ListPages.SHOPS)

    private var keys = emptyList<String>()

    override val loadsOffMain = true

    override fun load(context: android.content.Context): Any = Bought(runCatching { Spending.purchases(context) }.getOrDefault(emptyList()))

    private val shops = holdList<String>(
        onReorder = { shown -> saveOrder(shown, keys) },
        onRemove = { picked -> hideAll(ListPages.SHOPS, picked) },
        removeLabel = R.string.hide,
    )

    override fun render() {
        val context = requireContext()
        val purchases = (loaded as? Bought)?.purchases ?: return
        keys = ListSources.shopKeys(purchases)
        val month = ListSources.thisMonth(purchases) { it.brand }
        shops.attach(rows, scroll)
        val shown = ordered(keys)
        if (shown.isEmpty()) rows.addView(emptyRow(getString(R.string.list_no_purchases)))
        shown.forEach { shop ->
            val row = placeIconRow(shop, ItemIcons.icon(context, ItemIcons.Kind.SHOP, shop), moneyGoldColor, ListSources.money(month[shop] ?: 0L))
            rows.addView(row)
            shops.item(row, shop, label = shop, open = NavRoute(R.id.shopPageFragment, ShopPageFragment.args(shop)), onTap = { openPage(R.id.shopPageFragment, ShopPageFragment.args(shop)) }, actions = listOf(
                HoldList.Action(getString(R.string.hide)) { hideItem(shop) },
                HoldList.Action(getString(R.string.money_merge)) { mergeShops(shop, purchases) { if (view != null) rebuild() } },
            ))
        }
    }
}

/**
 * The Categories list page: every spending category with its icon and this month's spend in it, most
 * recently spent in first until rows are dragged. Tap opens its page; the hold menu has Hide.
 */
class CategoryListFragment : ListPageFragment() {

    override val title: String get() = getString(R.string.list_categories)
    override val titleIcon: String get() = ListIcons.TAG
    override val settingsRoute: NavRoute get() = Routes.settings(this, SettingsFragment.MONEY)
    override val arrangeName: String get() = ListSources.arrangeName(ListPages.CATEGORIES)

    private var keys = emptyList<String>()

    override val loadsOffMain = true

    override fun load(context: android.content.Context): Any = Bought(runCatching { Spending.purchases(context) }.getOrDefault(emptyList()))

    private val categories = holdList<String>(
        onReorder = { shown -> saveOrder(shown, keys) },
        onRemove = { picked -> hideAll(ListPages.CATEGORIES, picked) },
        removeLabel = R.string.hide,
    )

    override fun render() {
        val context = requireContext()
        val purchases = (loaded as? Bought)?.purchases ?: return
        keys = ListSources.categoryKeys(context, purchases)
        val month = ListSources.thisMonth(purchases) { ListSources.categoryOf(context, it) }
        categories.attach(rows, scroll)
        val shown = ordered(keys)
        if (shown.isEmpty()) rows.addView(emptyRow(getString(R.string.list_no_purchases)))
        shown.forEach { category ->
            val row = placeIconRow(category, ItemIcons.icon(context, ItemIcons.Kind.CATEGORY, category), moneyGoldColor, ListSources.money(month[category] ?: 0L))
            rows.addView(row)
            categories.item(row, category, label = category, open = NavRoute(R.id.categoryPageFragment, CategoryPageFragment.args(category)), onTap = { openPage(R.id.categoryPageFragment, CategoryPageFragment.args(category)) },
                actions = listOf(HoldList.Action(getString(R.string.hide)) { hideItem(category) }))
        }
    }
}

/** Picks other shops to count as [shop] (as its page's Merge with… does) */
internal fun Fragment.mergeShops(shop: String, all: List<Spending.Purchase>, onMerged: () -> Unit) {
    val context = requireContext()
    val names = Spending.names(context, shop)
    val others = all.filter { it.brand != shop && !it.manual }.groupBy { it.brand }
        .entries.sortedByDescending { (_, list) -> list.sumOf { it.cents } }.map { it.key }
    if (others.isEmpty() || names.isEmpty()) return
    val picked = BooleanArray(others.size)
    Sheet(context)
        .setMascot(Mascot.QUESTION)
        .setTitle(getString(R.string.money_merge_title, shop))
        .setMultiChoiceItems(others.toTypedArray(), picked) { _, i, on -> picked[i] = on }
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.save) { _, _ ->
            val brands = others.filterIndexed { i, _ -> picked[i] }.toSet()
            if (brands.isEmpty()) return@setPositiveButton
            Spending.mergeShops(context, names.first(), all.filter { it.brand in brands }.map { it.merchant }.distinct())
            onMerged()
        }
        .show()
}

/** The purchases a money list shows, read off the main thread; the same when every purchase's shop, category, amount and time are */
internal class Bought(val purchases: List<Spending.Purchase>) {
    private val shown = purchases.map { listOf(it.brand, it.category, it.cents, it.time, it.merchant) }
    override fun equals(other: Any?) = other is Bought && other.shown == shown
    override fun hashCode() = shown.hashCode()
}
