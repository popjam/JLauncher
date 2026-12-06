package app.olauncher.ui

import android.widget.LinearLayout
import androidx.core.os.bundleOf
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.ItemIcons
import app.olauncher.helper.Spending
import app.olauncher.helper.dpToPx

/**
 * A shop's page, held from Top shops (or opened from a purchase's menu): what was spent there over time,
 * how it's usually shopped at, its purchases and its categories' shares. The names it goes by, with
 * "Merge with…" and "Split", are in its own settings ([ItemSettingsPage]): hold the header.
 */
class ShopPageFragment : DetailPageFragment() {

    companion object {
        const val SHOP = "shop"
        fun args(shop: String) = bundleOf(SHOP to shop)
    }

    private val shop get() = requireArguments().getString(SHOP).orEmpty()
    override val title get() = shop
    override val icon get() = StatIcons.MONEY
    override val arrangeName get() = "page.shop"
    override val parentRoute get() = Routes.list(this, ListPages.SHOPS)
    override val settingsRoute get() = Routes.itemSettings(this, SettingsFragment.MONEY, ItemSettingsPage.shop(shop))
    override val headerColor: Int get() = moneyGoldColor
    override val itemIcon: String get() = ItemIcons.icon(requireContext(), ItemIcons.Kind.SHOP, shop)
    override val onIconTap: () -> Unit get() = { pickItemIcon(ItemIcons.Kind.SHOP, shop) { if (view != null) refreshHeader() } }

    private val purchaseList = HoldList<Spending.Purchase>(tapOpensMenu = true)
    private var shown = LIST_SHOWN

    override fun render() {
        val all = Spending.purchases(requireContext())
        val purchases = all.filter { it.brand == shop }
        val here = MoneyHere(shop = shop)
        moneyTotalCard(purchases)
        moneyHabitsCard(purchases)
        spentCards(purchases, all)
        moneyListCard(purchases, purchaseList, here, { shown }, { shown += LIST_MORE }) { if (view != null) rebuild() }
        shopCategoriesCard(purchases, all)
    }

    override fun onPause() {
        purchaseList.end()
        super.onPause()
    }

}

/**
 * A category's page, held from Where it went (or opened from a purchase's menu): what was spent in it over
 * time, how it's usually spent, its purchases, and its shops.
 */
class CategoryPageFragment : DetailPageFragment() {

    companion object {
        const val CATEGORY = "category"
        fun args(category: String) = bundleOf(CATEGORY to category)
    }

    private val category get() = requireArguments().getString(CATEGORY).orEmpty()
    override val title get() = category
    override val icon get() = StatIcons.MONEY
    override val arrangeName get() = "page.category"
    override val parentRoute get() = Routes.list(this, ListPages.CATEGORIES)
    override val settingsRoute get() = Routes.itemSettings(this, SettingsFragment.MONEY, ItemSettingsPage.category(category))
    override val headerColor: Int get() = moneyGoldColor
    override val itemIcon: String get() = ItemIcons.icon(requireContext(), ItemIcons.Kind.CATEGORY, category)
    override val onIconTap: () -> Unit get() = { pickItemIcon(ItemIcons.Kind.CATEGORY, category) { if (view != null) refreshHeader() } }

    private val purchaseList = HoldList<Spending.Purchase>(tapOpensMenu = true)
    private var shown = LIST_SHOWN

    override fun render() {
        val other = getString(R.string.other)
        val all = Spending.purchases(requireContext())
        val purchases = all.filter { (it.category ?: other) == category }
        val here = MoneyHere(category = category)
        moneyTotalCard(purchases)
        moneyHabitsCard(purchases)
        spentCards(purchases, all)
        moneyListCard(purchases, purchaseList, here, { shown }, { shown += LIST_MORE }) { if (view != null) rebuild() }
        categoryShopsCard(purchases)
    }

    override fun onPause() {
        purchaseList.end()
        super.onPause()
    }
}

/**
 * Trends, All time, How often and By weekday of what was spent each day on [purchases], counted from
 * the first day purchases were read ([all]'s first)
 */
private fun DetailPageFragment.spentCards(purchases: List<Spending.Purchase>, all: List<Spending.Purchase>) {
    val first = all.minOfOrNull { it.date } ?: return
    val cents = purchases.groupBy { it.date }.mapValues { (_, list) -> list.sumOf { it.cents } }
    dailyCards(DailySeries.dollars(cents, first, moneyGoldColor))
}

/** How many purchases a shop's or category's page lists at first, and how many more each Show more adds */
private const val LIST_SHOWN = 10
private const val LIST_MORE = 10
