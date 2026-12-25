package app.olauncher.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.assistant.AssistantCards
import app.olauncher.helper.Formats
import app.olauncher.helper.ItemIcons
import app.olauncher.helper.MoneyMath
import app.olauncher.helper.Spending
import app.olauncher.helper.Subscriptions
import app.olauncher.helper.Week
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

internal fun redrawn(f: Fragment) {
    if (f is DataListPageFragment) f.reload() else (f as? ListPageFragment)?.rebuild()
}

internal class PurchaseRows(private val context: Context, private val here: MoneyHere = MoneyHere(), among: List<Spending.Purchase>? = null) {

    private val rules = Spending.groupRules(context)
    private val subscriptions = among?.let { list -> Subscriptions.among(context, list.map { it.merchant }.toSet()) } ?: Subscriptions.all(context)
    private val icons = HashMap<String, String>()
    private val things = HashMap<String, RowThing?>()
    private val labels = HashMap<List<Any?>, List<String>>()

    fun row(p: Spending.Purchase, name: String = p.merchant): DataRow {
        val shop = if (p.manual || here.shop == p.brand) null else NavRoute(R.id.shopPageFragment, ShopPageFragment.args(p.brand), p.brand)
        return DataRow(buyKey(p), name, icons.getOrPut(p.brand) { ItemIcons.icon(context, ItemIcons.Kind.SHOP, p.brand) }, moneyGoldColor, Formats.money(p.cents),
            placeIcon = true,
            open = shop,
            thing = if (name == p.merchant || shop == null) null else things.getOrPut(p.brand) { RowLooks.thing(context, shop) }?.inside(p.merchant),
            dim = p.essential,
            stamp = listOf(p.time, p.cents, p.source, p.text, p.key, p.mark, p.groupRule, p.manualCategory, p.brandName),
            actions = labels(p).map { label ->
                DataAction(label) { f ->
                    f.purchaseChoices(p, here) { redrawn(f) }.firstOrNull { it.label == label }?.run?.invoke()
                    false
                }
            })
    }

    private fun labels(p: Spending.Purchase): List<String> {
        val rule = rules[p.group]
        val usually = rule ?: p.usuallyEssential
        val charged = !p.manual && Subscriptions.of(subscriptions, p) != null
        return labels.getOrPut(listOf(p.brand, p.category, p.group, p.manual, p.essential, usually, p.mark != null, rule != null, charged)) {
            listOfNotNull(
                context.getString(R.string.money_open, p.brand).takeIf { !p.manual && here.shop != p.brand },
                p.category?.takeIf { it != here.category }?.let { context.getString(R.string.money_open_category, it) },
                context.getString(if (p.essential) R.string.essential_not_this else R.string.essential_this),
                context.getString(if (usually) R.string.essential_not_group else R.string.essential_group, p.group),
                context.getString(R.string.essential_reset_this).takeIf { p.mark != null },
                context.getString(R.string.essential_reset_group, p.group).takeIf { rule != null },
                if (p.manual) null else context.getString(if (charged) R.string.subscription_not else R.string.subscription_is),
                context.getString(R.string.action_delete),
            )
        }
    }
}

private fun buyKey(p: Spending.Purchase) = "buy/${p.time}/${p.cents}/${p.merchant}"

internal fun Fragment.deletePurchases(keys: Set<String>) {
    val app = requireContext().applicationContext
    val picked = Spending.purchases(app).filter { buyKey(it) in keys }
    if (picked.isEmpty()) return
    picked.forEach { Spending.delete(app, it) }
    redrawn(this)
    undoBar(resources.getQuantityString(R.plurals.ahead_purchases_deleted, picked.size, picked.size)) {
        picked.forEach { Spending.restore(app, it) }
        if (isAdded && view != null) redrawn(this)
    }
}

private class DayNames {
    private val today = LocalDate.now()
    private val thisYear = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
    private val before = DateTimeFormatter.ofPattern("d MMM yy", Locale.getDefault())
    private val names = HashMap<LocalDate, String>()

    fun of(date: LocalDate): String = names.getOrPut(date) { date.format(if (date.year == today.year) thisYear else before) }
}

private fun purchasesRoute(context: Context, key: String = "") = DataLists.route(context, MoneyLists.PURCHASES, key)

private fun addAction(context: Context) = DataAction(context.getString(R.string.money_add)) { f ->
    f.addEntrySheet { redrawn(f) }
    false
}

private fun categoryRows(context: Context, purchases: List<Spending.Purchase>, color: Int): List<DataRow> {
    val other = context.getString(R.string.other)
    val sorted = purchases.groupBy { it.category ?: other }.map { (name, list) -> name to list.sumOf { it.cents } }.sortedByDescending { it.second }
    return ListRows.ranked(sorted.map { (name, cents) ->
        DataRow(name, name, ItemIcons.icon(context, ItemIcons.Kind.CATEGORY, name), color, Formats.money(cents), placeIcon = true,
            open = NavRoute(R.id.categoryPageFragment, CategoryPageFragment.args(name), name))
    }, sorted.map { it.second.toFloat() })
}

private fun shopRows(context: Context, purchases: List<Spending.Purchase>): List<DataRow> {
    val sorted = purchases.groupBy { it.brand }.map { (name, list) -> name to list.sumOf { it.cents } }.sortedByDescending { it.second }
    return ListRows.ranked(sorted.map { (name, cents) ->
        DataRow(name, name, ItemIcons.icon(context, ItemIcons.Kind.SHOP, name), moneyGoldColor, Formats.money(cents), placeIcon = true,
            open = NavRoute(R.id.shopPageFragment, ShopPageFragment.args(name), name))
    }, sorted.map { it.second.toFloat() })
}

internal fun spendBars(purchases: List<Spending.Purchase>, name: String, color: Int, here: MoneyHere, context: Context, rows: (List<Spending.Purchase>) -> List<DataRow>): RowPart {
    val byDay = purchases.groupBy { it.date }
    return RowPart.Bars(
        values = byDay.mapValues { (_, list) -> list.sumOf { it.cents } / 100f },
        color = color,
        name = name,
        icon = StatIcons.MONEY,
        text = { Formats.money(Math.round(it * 100.0)) },
        axis = { Formats.moneyShort(Math.round(it * 100.0)) },
        total = true,
        dayRows = { date -> byDay[date].orEmpty().sortedBy { it.time }.let { list -> PurchaseRows(context, here).let { r -> list.map { r.row(it) } } } },
        rows = { days -> rows(days.flatMap { byDay[it].orEmpty() }) },
    )
}

private fun spentRow(context: Context, key: String, purchases: List<Spending.Purchase>, color: Int, rows: (List<Spending.Purchase>) -> List<DataRow>): DataRow {
    val week = Week.start(LocalDate.now())
    val now = purchases.filter { it.date >= week }.sumOf { it.cents }
    return DataRow(key, key, StatIcons.MONEY, color, Formats.money(now), page = RowPage {
        RowContent(spendBars(purchases, key, color, MoneyHere(), context, rows))
    })
}

internal fun moneyRows(f: StatFigures): List<DataRow> {
    val context = f.context
    val today = LocalDate.now()
    val on = Spending.isEnabled(context)
    val all = Spending.purchases(context)
    val daily = Spending.dailyCents(context)
    val limit = Spending.weekLimitCents(context)
    val week = Week.start(today)
    val spentWeek = Spending.weekSpentCents(daily, week)
    val rows = mutableListOf(headline(limit, spentWeek, if (limit > 0) Spending.allowanceCents(context, week, daily) else 0L))
    val todayName = context.getString(R.string.today)
    rows += if (!on) ListRows.missing(todayName, todayName, StatIcons.MONEY, moneyGoldColor, context.getString(R.string.lists_needs_access)) { p -> p.context?.let { Spending.openSettings(it) } }
    else DataRow(todayName, todayName, StatIcons.MONEY, moneyGoldColor, Formats.money(daily[today] ?: 0L), open = purchasesRoute(context), actions = listOf(addAction(context)))
    rows += limitRow(context, limit, daily, week)
    if (all.isEmpty()) return rows
    rows += calendarRow(f, all, daily, limit)
    rows += monthRow(context, daily, today)
    subscriptionRow(context)?.let { rows += it }
    val plain = all.filter { !it.essential }
    val essential = all.filter { it.essential }
    if (plain.isNotEmpty()) rows += spentRow(context, context.getString(R.string.where_it_went), plain, moneyGoldColor) { categoryRows(context, it, moneyGoldColor) }
    if (plain.size > 1) rows += spentRow(context, context.getString(R.string.top_shops), plain, moneyGoldColor) { shopRows(context, it) }
    if (essential.isNotEmpty()) rows += spentRow(context, context.getString(R.string.essentials), essential, Style.Palette.GREY) { categoryRows(context, it, Style.Palette.GREY) }
    return rows
}

private fun headline(limit: Long, spent: Long, allowance: Long) = DataRow("headline", "", part = RowPart.Custom { page ->
    val context = page.requireContext()
    val ink = context.getColorFromAttr(R.attr.primaryColor)
    val over = limit > 0 && spent > allowance
    val color = if (over) StatPageFragment.LIMIT_OVER_COLOR else moneyGoldColor
    LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(24.dpToPx(), 8.dpToPx(), 24.dpToPx(), 16.dpToPx())
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = Formats.money(if (limit <= 0) spent else if (over) spent - allowance else allowance - spent)
            textSize = 40f
            setTextColor(if (over) color else ink)
            isSingleLine = true
        })
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = when {
                limit <= 0 -> context.getString(R.string.things_spent_week)
                over -> context.getString(R.string.things_over_week, Formats.money(allowance))
                else -> context.getString(R.string.things_left_week, Formats.money(allowance))
            }
            textSize = Style.TEXT_SMALL
            setTextColor(ink)
            alpha = 0.6f
        })
        if (limit > 0) {
            val share = if (allowance <= 0) 1f else (spent.toFloat() / allowance).coerceIn(0f, 1f)
            fun rounded(tint: Int) = GradientDrawable().apply {
                cornerRadius = 5.dpToPx().toFloat()
                setColor(tint)
            }
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                background = rounded(ColorUtils.setAlphaComponent(ink, 30))
                clipToOutline = true
                addView(View(context).apply { background = rounded(color) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, share))
                addView(View(context), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - share))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 10.dpToPx()).apply { topMargin = 10.dpToPx() })
        }
        setOnLongClickListener {
            page.addEntrySheet { redrawn(page) }
            true
        }
    }
})

private fun limitRow(context: Context, limit: Long, daily: Map<LocalDate, Long>, week: LocalDate): DataRow {
    val name = context.getString(R.string.week_limit)
    if (limit <= 0) return DataRow(name, name, DayIcons.CALENDAR, moneyGoldColor, context.getString(R.string.off), onTap = { f -> f.openMoneySettings() })
    return DataRow(name, name, DayIcons.CALENDAR, moneyGoldColor, Formats.money(limit), page = RowPage {
        val first = daily.keys.minOrNull()?.let { Week.start(it) } ?: week
        val weeks = generateSequence(week) { it.minusWeeks(1) }.takeWhile { it >= first }.take(StatPageFragment.LIMIT_WEEKS).toList()
        val spent = weeks.associateWith { Spending.weekSpentCents(daily, it) }
        val allowed = weeks.associateWith { Spending.allowanceCents(context, it, daily) }
        fun color(of: LocalDate) = if (spent.getValue(of) > allowed.getValue(of)) StatPageFragment.LIMIT_OVER_COLOR else moneyGoldColor
        val format = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
        val change = DataRow("change", context.getString(R.string.things_change_limit), StatIcons.MONEY, moneyGoldColor, Formats.money(limit), onTap = { f -> f.openMoneySettings() })
        RowContent(RowPart.Groups(
            weeks.reversed().map { RowPart.Group(it.dayOfMonth.toString(), spent.getValue(it) / 100f, null, color(it)) },
            moneyGoldColor,
            rows = weeks.map { w ->
                DataRow(w.toString(), context.getString(R.string.week_of, w.format(format)), DayIcons.CALENDAR, color(w), Formats.money(spent.getValue(w)),
                    open = NavRoute(R.id.dayFragment, DayFragment.args(w)))
            } + change,
        ))
    })
}

private fun calendarRow(f: StatFigures, all: List<Spending.Purchase>, daily: Map<LocalDate, Long>, limit: Long): DataRow {
    val context = f.context
    val name = context.getString(R.string.spent_each_day)
    val first = all.minOf { it.date }
    val days = java.time.temporal.ChronoUnit.DAYS.between(first, LocalDate.now()) + 1
    val usual = daily.values.sum() / days.coerceAtLeast(1)
    return DataRow(name, name, DayIcons.CALENDAR, moneyGoldColor, Formats.money(usual), page = RowPage {
        val perDay = if (limit > 0) MoneyMath.dayShare(limit) else Long.MAX_VALUE
        RowContent(RowPart.Calendar(
            daily.filter { it.value > 0 }.mapValues { RowPart.Day(if (it.value > perDay) StatPageFragment.LIMIT_OVER_COLOR else moneyGoldColor) },
            name, StatIcons.MONEY,
            dayText = { date -> daily[date]?.let { Formats.money(it) } },
            totals = { month ->
                listOf(DataRow("total", context.getString(R.string.total), StatIcons.MONEY, moneyGoldColor,
                    Formats.money(daily.filterKeys { YearMonth.from(it) == month }.values.sum())))
            },
        ))
    })
}

private fun monthRow(context: Context, daily: Map<LocalDate, Long>, today: LocalDate): DataRow {
    val name = context.getString(R.string.money_30_days)
    fun window(back: Long) = (0L until 30L).map { today.minusDays(back + it) }
    val spent = window(0).sumOf { daily[it] ?: 0L }
    return DataRow(name, name, StatIcons.MONEY, moneyGoldColor, Formats.money(spent), page = RowPage {
        val before = window(30).sumOf { daily[it] ?: 0L }
        val tracked = daily.keys.minOrNull()
        val counted = if (tracked == null) 1 else (java.time.temporal.ChronoUnit.DAYS.between(maxOf(tracked, today.minusDays(29)), today) + 1).coerceAtLeast(1)
        RowContent(RowPart.Rows(listOfNotNull(
            DataRow("spent", context.getString(R.string.spent), StatIcons.MONEY, moneyGoldColor, Formats.money(spent)),
            if (tracked != null && tracked < today.minusDays(29)) DataRow("before", context.getString(R.string.things_thirty_before), DayIcons.CALENDAR, moneyGoldColor, Formats.money(before)) else null,
            DataRow("usual", context.getString(R.string.lists_stats_usual_day), FolderIcons.CHART, moneyGoldColor, Formats.money(spent / counted)),
        )))
    })
}

private fun subscriptionRow(context: Context): DataRow? {
    val subscriptions = Subscriptions.all(context)
    if (subscriptions.isEmpty()) return null
    val name = context.getString(R.string.subscriptions)
    return DataRow(name, name, StatIcons.LOOP, moneyGoldColor, Formats.money(subscriptions.sumOf { it.monthlyCents }), page = RowPage { c ->
        val brands = Spending.purchases(c).associate { it.merchant to it.brand }
        val rows = Subscriptions.all(c).map { sub ->
            val notIt = c.getString(R.string.subscription_not)
            val change = c.getString(R.string.subscription_change)
            DataRow(sub.merchant, sub.merchant, ItemIcons.icon(c, ItemIcons.Kind.SHOP, brands[sub.merchant] ?: sub.merchant), moneyGoldColor,
                Formats.money(sub.cents) + " · " + c.getString(periodName(sub.period)), placeIcon = true,
                actions = listOf(
                    DataAction(notIt) { f -> Subscriptions.remove(f.requireContext(), sub.merchant); true },
                    DataAction(change) { f -> f.askPeriod(sub.merchant, sub.cents, sub.period) { redrawn(f) }; false },
                ))
        }
        RowContent(RowPart.Rows(rows))
    })
}

internal object MoneyLists {

    const val PURCHASES = "money.purchases"
    const val SHOP = "money.shop"
    const val CATEGORY = "money.category"
    private const val SHOP_KEY = "shop/"
    private const val CATEGORY_KEY = "category/"

    private fun chosen(context: Context, key: String): Pair<List<Spending.Purchase>, MoneyHere> {
        val all = Spending.purchases(context)
        val other = context.getString(R.string.other)
        return when {
            key.startsWith(SHOP_KEY) -> key.removePrefix(SHOP_KEY).let { shop -> all.filter { it.brand == shop } to MoneyHere(shop = shop) }
            key.startsWith(CATEGORY_KEY) -> key.removePrefix(CATEGORY_KEY).let { category -> all.filter { (it.category ?: other) == category } to MoneyHere(category = category) }
            else -> all to MoneyHere()
        }
    }

    fun purchases() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.purchases) },
        icon = { _, _ -> StatIcons.MONEY },
        iconColor = { _, _ -> moneyGoldColor },
        actions = { context, key ->
            if (key.isNotEmpty()) emptyList() else listOf(ListAction(context.getString(R.string.money_add)) { f -> f.addEntrySheet { redrawn(f) } })
        },
        deletes = { f, keys -> f.deletePurchases(keys) },
        load = { context, key ->
            val (purchases, here) = chosen(context, key)
            val days = DayNames()
            val rows = PurchaseRows(context, here)
            purchases.map { p ->
                app.olauncher.helper.OnPhone.goOn()
                val day = days.of(p.date)
                rows.row(p, if (here.shop != null) day else day + " · " + p.merchant)
            }
        },
    )

    fun shop() = DataLists.Source(
        title = { _, shop -> shop },
        icon = { _, _ -> ListIcons.BAG },
        iconColor = { _, _ -> moneyGoldColor },
        parent = { f, _ -> Routes.list(f, ListPages.SHOPS) },
        settings = { f, shop -> Routes.itemSettings(f, SettingsFragment.MONEY, ItemSettingsPage.shop(shop)) },
        arrangeName = { "page.shop" },
        searchable = { false },
        host = { _, shop -> NavRoute(R.id.shopPageFragment, ShopPageFragment.args(shop), shop) },
        load = { context, shop -> itemRows(context, SHOP_KEY + shop) },
    )

    fun category() = DataLists.Source(
        title = { _, category -> category },
        icon = { _, _ -> ListIcons.TAG },
        iconColor = { _, _ -> moneyGoldColor },
        parent = { f, _ -> Routes.list(f, ListPages.CATEGORIES) },
        settings = { f, category -> Routes.itemSettings(f, SettingsFragment.MONEY, ItemSettingsPage.category(category)) },
        arrangeName = { "page.category" },
        searchable = { false },
        host = { _, category -> NavRoute(R.id.categoryPageFragment, CategoryPageFragment.args(category), category) },
        load = { context, category -> itemRows(context, CATEGORY_KEY + category) },
    )

    private fun itemRows(context: Context, key: String): List<DataRow> {
        val (purchases, here) = chosen(context, key)
        val arrange = if (here.shop != null) "page.shop" else "page.category"
        if (purchases.isEmpty()) return emptyList()
        val all = Spending.purchases(context)
        val total = context.getString(R.string.total)
        val rows = mutableListOf(DataRow(total, total, StatIcons.MONEY, moneyGoldColor, Formats.money(purchases.sumOf { it.cents }), page = RowPage {
            RowContent(spendBars(purchases, total, moneyGoldColor, here, context) { emptyList() })
        }))
        habitsRow(context, purchases)?.let { rows += it }
        val cents = purchases.groupBy { it.date }.mapValues { (_, list) -> list.sumOf { it.cents } }
        rows += seriesRows(context, DailySeries.dollars(cents, all.minOf { it.date }, moneyGoldColor))
        val bought = context.getString(R.string.purchases)
        rows += DataRow(bought, bought, StatIcons.MONEY, moneyGoldColor, Formats.count(purchases.size), open = purchasesRoute(context, key))
        val breakdown = context.getString(R.string.money_breakdown)
        val other = context.getString(R.string.other)
        val top = if (here.shop != null) purchases.groupBy { it.category ?: other } else purchases.groupBy { it.brand }
        val most = top.maxBy { (_, l) -> l.sumOf { it.cents } }.key
        val mostRoute = if (here.shop != null) NavRoute(R.id.categoryPageFragment, CategoryPageFragment.args(most)) else NavRoute(R.id.shopPageFragment, ShopPageFragment.args(most))
        rows += DataRow(breakdown, breakdown, FolderIcons.CHART, moneyGoldColor, most, valueThing = RowLooks.thing(context, mostRoute), page = RowPage {
            val bars = spendBars(purchases, breakdown, moneyGoldColor, here, context) { shown ->
                if (here.shop != null) categoryRows(context, shown, moneyGoldColor) else shopRows(context, shown)
            }
            RowContent(bars)
        })
        AssistantCards.seen(context, arrange, rows.map { it.key })
        return rows
    }

    private fun habitsRow(context: Context, purchases: List<Spending.Purchase>): DataRow? {
        val habits = MoneyMath.habits(purchases.map { Instant.ofEpochMilli(it.time).atZone(ZoneId.systemDefault()).toLocalDateTime() to it.cents })
        if (habits.visits == 0) return null
        val name = context.getString(R.string.money_habits)
        return DataRow(name, name, StatIcons.LOOP, moneyGoldColor, Formats.count(habits.visits), page = RowPage {
            fun row(label: Int, value: String, icon: String) = DataRow(context.getString(label), context.getString(label), icon, moneyGoldColor, value)
            RowContent(RowPart.Rows(listOfNotNull(
                row(R.string.things_visits, Formats.count(habits.visits), StatIcons.LOOP),
                row(R.string.things_per_visit, Formats.money(habits.averageCents), StatIcons.MONEY),
                habits.usualDay?.let { row(R.string.things_usual_day, it.getDisplayName(TextStyle.FULL, Locale.getDefault()), DayIcons.CALENDAR) },
                habits.usualHour?.let { row(R.string.things_usual_time, Formats.hour(context, it), StatIcons.SUNRISE) },
            )))
        })
    }
}
