package app.olauncher.ui

import android.widget.LinearLayout
import androidx.core.os.bundleOf
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.Spending
import app.olauncher.helper.dpToPx

/**
 * A shop's page, held from Top shops (or opened from a purchase's menu): what was spent there over time,
 * how it's usually shopped at, its purchases, its categories' shares, and the names it goes by, with
 * "Merge with…" to add other shops to it and "Split" to take its names apart again.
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

    private val purchaseList = HoldList<Spending.Purchase>(tapOpensMenu = true)
    private var shown = LIST_SHOWN

    override fun render() {
        val all = Spending.purchases(requireContext())
        val purchases = all.filter { it.brand == shop }
        val here = MoneyHere(shop = shop)
        moneyTotalCard(purchases)
        moneyHabitsCard(purchases)
        moneyListCard(purchases, purchaseList, here, { shown }, { shown += LIST_MORE }) { if (view != null) rebuild() }
        shopCategoriesCard(purchases, all)
        namesCard(all)
    }

    /** The names counted as this shop, with Merge with… and Split */
    private fun namesCard(all: List<Spending.Purchase>) {
        val context = requireContext()
        val names = Spending.names(context, shop)
        if (names.isEmpty()) return
        val card = Card(getString(R.string.money_names))
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        names.forEach { name ->
            rows.addView(card.textView(Style.TEXT_BODY, 220).apply {
                text = name
                setPadding(0, 4.dpToPx(), 0, 4.dpToPx())
            })
        }
        card.addBody(rows)
        val chips = mutableListOf(getString(R.string.money_merge) to gold)
        if (names.size > 1) chips += getString(R.string.money_split) to faint(160)
        card.chipRow(chips, null) { i -> if (i == 0) askMerge(all, names) else split(names) }
    }

    /** Picks other shops to count as this one */
    private fun askMerge(all: List<Spending.Purchase>, names: List<String>) {
        val context = requireContext()
        val others = all.filter { it.brand != shop && !it.manual }.groupBy { it.brand }
            .entries.sortedByDescending { (_, list) -> list.sumOf { it.cents } }.map { it.key }
        if (others.isEmpty()) return
        val picked = BooleanArray(others.size)
        AppDialog(context)
            .setTitle(getString(R.string.money_merge_title, shop))
            .setMultiChoiceItems(others.toTypedArray(), picked) { _, i, on -> picked[i] = on }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                val brands = others.filterIndexed { i, _ -> picked[i] }.toSet()
                if (brands.isEmpty()) return@setPositiveButton
                val moving = all.filter { it.brand in brands }.map { it.merchant }.distinct()
                Spending.mergeShops(context, names.first(), moving)
                if (view != null) rebuild()
            }
            .show()
            .let { AppDialog.fitScreen(it) }
    }

    /** Each of its names a shop of its own again; this page goes, as the shop it was is no more */
    private fun split(names: List<String>) {
        Spending.splitShops(requireContext(), names)
        runCatching { findNavController().popBackStack() }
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

    private val purchaseList = HoldList<Spending.Purchase>(tapOpensMenu = true)
    private var shown = LIST_SHOWN

    override fun render() {
        val other = getString(R.string.other)
        val purchases = Spending.purchases(requireContext()).filter { (it.category ?: other) == category }
        val here = MoneyHere(category = category)
        moneyTotalCard(purchases)
        moneyHabitsCard(purchases)
        moneyListCard(purchases, purchaseList, here, { shown }, { shown += LIST_MORE }) { if (view != null) rebuild() }
        categoryShopsCard(purchases)
    }

    override fun onPause() {
        purchaseList.end()
        super.onPause()
    }
}

/** How many purchases a shop's or category's page lists at first, and how many more each Show more adds */
private const val LIST_SHOWN = 10
private const val LIST_MORE = 10
