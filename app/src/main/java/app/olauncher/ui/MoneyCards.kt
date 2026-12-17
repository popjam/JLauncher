package app.olauncher.ui

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.content.DialogInterface
import androidx.core.graphics.ColorUtils
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.Formats
import app.olauncher.helper.ItemIcons
import app.olauncher.helper.MoneyMath
import app.olauncher.helper.PeriodMath
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.Spending
import app.olauncher.helper.Subscriptions
import app.olauncher.helper.Week
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.ui.CardPageFragment.Card
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

// Money's pieces shared by its stat page and the shop and category pages: a purchase's row and menu,
// deleting with Undo, adding by hand, and the cards of a shop's or a category's page.

/** The periods the Where it went, Top shops and shop/category cards step through */
internal val MONEY_PERIODS = listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL)

/** Money's gold, as on its stat page */
internal val CardPageFragment.gold get() = app.olauncher.helper.StatKind.MONEY.shades!!.let { ColorUtils.blendARGB(it.first, it.second, 0.3f) }

/** Where a purchase's menu was opened from, so it doesn't offer the page it's on */
internal class MoneyHere(val shop: String? = null, val category: String? = null)

/**
 * A purchase as a row: amount, shop, its category (or when) and when. Tapping or holding opens its menu
 * ([purchaseActions]); [redraw] draws the page again after a change.
 */
internal fun CardPageFragment.purchaseRow(card: Card, list: HoldList<Spending.Purchase>, purchase: Spending.Purchase, subscriptions: List<Subscriptions.Subscription>,
                                          here: MoneyHere, redraw: () -> Unit): LinearLayout {
    val context = requireContext()
    val today = LocalDate.now()
    val `when` = if (purchase.date == today) Formats.time(context, purchase.time) else dateText(purchase.date)
    val subscription = subscriptions.any { it.merchant == purchase.merchant && abs(it.cents - purchase.cents) <= maxOf(50L, it.cents / 4) }
    return LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        updatePadding(top = 7.dpToPx(), bottom = 7.dpToPx())
        alpha = if (purchase.essential) 0.6f else 1f
        setBackgroundResource(android.R.drawable.list_selector_background)
        list.item(this, purchase, label = getString(R.string.essential_title, purchase.brand, money(purchase.cents)), actions = purchaseActions(purchase, here, redraw))
        addView(View(context).apply {
            background = PlaceIcons.drawable(ItemIcons.icon(context, ItemIcons.Kind.SHOP, purchase.brand), gold, 16.dpToPx())
        }, LinearLayout.LayoutParams(16.dpToPx(), 16.dpToPx()).apply { marginEnd = 8.dpToPx() })
        addView(card.textView(Style.TEXT_BODY, 255).apply {
            text = money(purchase.cents)
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (purchase.essential) faint(255) else gold)
            isSingleLine = true
            minWidth = 72.dpToPx()
            updatePadding(right = 6.dpToPx())
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(card.textView(Style.TEXT_BODY, 235).apply {
                text = purchase.merchant
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(card.textView(Style.TEXT_SMALL, 140).apply {
                text = listOfNotNull(purchase.category, getString(R.string.essential).takeIf { purchase.essential },
                    getString(R.string.subscription).takeIf { subscription }).joinToString(" · ").ifEmpty { `when` }
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(card.textView(Style.TEXT_SMALL, 130).apply {
            text = `when`
            updatePadding(left = 10.dpToPx())
        })
    }
}

/**
 * A purchase's menu: its shop's and category's pages, count it (or everything in its category, or at its
 * shop without one) as an essential or not, put it back to how it would go by itself, mark it as a
 * subscription or not, or delete it (with Undo for a few seconds).
 */
internal fun CardPageFragment.purchaseActions(purchase: Spending.Purchase, here: MoneyHere, redraw: () -> Unit): List<HoldList.Action> {
    val context = requireContext()
    val group = purchase.group
    val rule = Spending.groupRule(context, group)
    val actions = mutableListOf<HoldList.Action>()
    fun action(label: String, run: () -> Unit) { actions += HoldList.Action(label) { run(); if (isAdded) redraw() } }
    if (here.shop != purchase.brand && !purchase.manual) actions += HoldList.Action(getString(R.string.money_open, purchase.brand)) {
        openPage(R.id.shopPageFragment, ShopPageFragment.args(purchase.brand))
    }
    val category = purchase.category
    if (category != null && here.category != category) actions += HoldList.Action(getString(R.string.money_open, category)) {
        openPage(R.id.categoryPageFragment, CategoryPageFragment.args(category))
    }
    action(getString(if (purchase.essential) R.string.essential_not_this else R.string.essential_this)) {
        Spending.setEssential(context, purchase, !purchase.essential)
    }
    val groupEssential = rule ?: purchase.usuallyEssential
    action(getString(if (groupEssential) R.string.essential_not_group else R.string.essential_group, group)) {
        Spending.setGroupEssential(context, group, !groupEssential)
    }
    if (purchase.mark != null) action(getString(R.string.essential_reset_this)) { Spending.setEssential(context, purchase, null) }
    if (rule != null) action(getString(R.string.essential_reset_group, group)) { Spending.setGroupEssential(context, group, null) }
    if (!purchase.manual) {
        if (Subscriptions.of(context, purchase) != null) action(getString(R.string.subscription_not)) { Subscriptions.remove(context, purchase.merchant) }
        // Asks how often, then draws the page again itself
        else actions += HoldList.Action(getString(R.string.subscription_is)) { askPeriod(purchase.merchant, purchase.cents, null, redraw) }
    }
    actions += HoldList.Action(getString(R.string.action_delete)) {
        Spending.delete(context, purchase)
        if (isAdded) redraw()
        undoBar(getString(R.string.money_deleted, purchase.brand, money(purchase.cents))) {
            Spending.restore(context, purchase)
            if (isAdded) redraw()
        }
    }
    return actions
}

/** How often [merchant] charges, to mark it as a subscription; [current] ticked */
internal fun CardPageFragment.askPeriod(merchant: String, cents: Long, current: Subscriptions.Period?, redraw: () -> Unit) {
    val context = requireContext()
    val periods = Subscriptions.Period.values()
    Sheet(context)
        .setTitle(getString(R.string.subscription_how_often, merchant))
        .setSingleChoiceItems(periods.map { getString(periodName(it)) }.toTypedArray(), current?.ordinal ?: Subscriptions.Period.MONTHLY.ordinal) { dialog, which ->
            Subscriptions.mark(context, merchant, cents, periods[which])
            dialog.dismiss()
            if (isAdded) redraw()
        }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

/** A bar at the bottom saying [text] with Undo, for [UNDO_MS]; Undo does [onUndo] */
internal fun Fragment.undoBar(text: String, onUndo: () -> Unit) {
    val activity = activity ?: return
    val root = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
    root.findViewWithTag<android.view.View>(UNDO_TAG)?.let { root.removeView(it) }
    val context = root.context
    val ink = context.getColorFromAttr(R.attr.primaryColor)
    val dark = ColorUtils.calculateLuminance(ink) > 0.5
    val bar = LinearLayout(context).apply {
        tag = UNDO_TAG
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = Style.radiusLarge
            setColor(Style.panel(dark))
            setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, 60))
        }
        elevation = 8.dpToPx().toFloat()
        setPadding(18.dpToPx(), 2.dpToPx(), 4.dpToPx(), 2.dpToPx())
        isClickable = true
    }
    val gone = Runnable { root.removeView(bar) }
    bar.addView(TextView(context, null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = Style.TEXT_BODY
        setTextColor(ink)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    bar.addView(TextView(context, null, 0, R.style.TextSmall).apply {
        this.text = context.getString(R.string.undo)
        textSize = Style.TEXT_BODY
        setTextColor(ink)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(16.dpToPx(), 12.dpToPx(), 16.dpToPx(), 12.dpToPx())
        setBackgroundResource(android.R.drawable.list_selector_background)
        setOnClickListener {
            bar.removeCallbacks(gone)
            root.removeView(bar)
            onUndo()
        }
    })
    root.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
        setMargins(12.dpToPx(), 0, 12.dpToPx(), 48.dpToPx())
    })
    bar.postDelayed(gone, UNDO_MS)
}

private const val UNDO_TAG = "undoBar"

/** Takes the undo bar away at once, if one is showing */
internal fun Fragment.dismissUndoBar() {
    val root = activity?.findViewById<FrameLayout>(android.R.id.content) ?: return
    root.findViewWithTag<android.view.View>(UNDO_TAG)?.let { root.removeView(it) }
}
internal const val UNDO_MS = 5000L

/**
 * Adding (or, as a refund, taking off) an amount by hand: amount, spent or refund, a title, a category
 * from those purchases have had, and the day (today unless changed). "Add another" saves it and stays
 * open for the next; Save saves it and closes. [redraw] runs after each one is saved.
 */
internal fun CardPageFragment.addEntrySheet(redraw: () -> Unit) {
    val context = requireContext()
    val ink = context.getColorFromAttr(R.attr.primaryColor)
    var refund = false
    var category: String? = null
    var date = LocalDate.now()
    fun box(view: TextView) = view.apply { Sheet.box(this) }
    val amount = EditText(context).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        hint = getString(R.string.money_amount)
        textSize = Style.TEXT_BODY
    }
    val kind = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    fun drawKind() {
        kind.removeAllViews()
        listOf(getString(R.string.money_spent) to false, getString(R.string.money_refund) to true).forEach { (label, isRefund) ->
            kind.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = label
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                alpha = if (refund == isRefund) 1f else 0.45f
                if (refund == isRefund) setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = if (refund == isRefund) GradientDrawable().apply {
                    cornerRadius = Style.radiusSmall
                    setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, 120))
                } else null
                setPadding(14.dpToPx(), 8.dpToPx(), 14.dpToPx(), 8.dpToPx())
                setOnClickListener { refund = isRefund; drawKind() }
            })
        }
    }
    drawKind()
    val title = EditText(context).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        hint = getString(R.string.money_title)
        textSize = Style.TEXT_BODY
        isSingleLine = true
    }
    val categories = Spending.categories(context)
    val categoryField = box(TextView(context, null, 0, R.style.TextSmall).apply { textSize = Style.TEXT_BODY })
    fun drawCategory() {
        categoryField.text = category ?: getString(R.string.money_category)
        categoryField.alpha = if (category == null) 0.6f else 1f
    }
    categoryField.setOnClickListener {
        val names = listOf(getString(R.string.none)) + categories
        Sheet(context)
            .setTitle(R.string.money_category)
            .setSingleChoiceItems(names.toTypedArray(), category?.let { categories.indexOf(it) + 1 } ?: 0) { sheet, which ->
                category = if (which == 0) null else categories[which - 1]
                drawCategory()
                sheet.dismiss()
            }
            .show()
    }
    drawCategory()
    val dateField = box(TextView(context, null, 0, R.style.TextSmall).apply { textSize = Style.TEXT_BODY })
    fun drawDate() { dateField.text = if (date == LocalDate.now()) getString(R.string.today) else dateText(date) }
    dateField.setOnClickListener {
        Sheet.pickDate(context, getString(R.string.money_day), date, max = LocalDate.now()) { date = it; drawDate() }
    }
    drawDate()
    val form = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            addView(amount, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 8.dpToPx() })
            addView(kind)
        })
        listOf(title, categoryField, dateField).forEach {
            addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 10.dpToPx() })
        }
    }
    Sheet.boxFields(form)
    // Centred in its row, a top margin alone would push its box's bottom edge out of the row
    (amount.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin = 0

    /** Saves what's typed; false (and nothing saved) without an amount */
    fun save(): Boolean {
        val dollars = amount.text.toString().replace("$", "").replace(",", "").trim().toDoubleOrNull()
        if (dollars == null || dollars <= 0) {
            amount.error = getString(R.string.money_amount)
            return false
        }
        val cents = Math.round(dollars * 100) * if (refund) -1 else 1
        val name = title.text.toString().trim().ifEmpty { category ?: getString(if (refund) R.string.money_refund else R.string.money_spent) }
        val now = LocalDate.now()
        val time = if (date == now) System.currentTimeMillis()
        else date.atTime(LocalTime.NOON).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        Spending.addManual(context, cents, name, category, time)
        if (isAdded) redraw()
        return true
    }
    // The sheet stands on the keyboard, its buttons always above it
    val dialog = Sheet(context)
        .setMascot(Mascot.SETTINGS)
        .setTitle(R.string.money_add)
        .setView(form)
        .showKeyboard()
        .setPositiveButton(R.string.save, null)
        .setNeutralButton(R.string.money_add_another, null)
        .setNegativeButton(R.string.cancel, null)
        .show()
    dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener { if (save()) dialog.dismiss() }
    dialog.getButton(DialogInterface.BUTTON_NEUTRAL)?.setOnClickListener {
        if (save()) {
            amount.text.clear()
            title.text.clear()
            category = null
            drawCategory()
            amount.requestFocus()
        }
    }
}

// --- A shop's or a category's page ---

/**
 * What [purchases] came to in each period (week, month, year or everything, with arrows), as a total
 * against the period before and a bar per day or month, the period before's bars faint behind.
 */
internal fun CardPageFragment.moneyTotalCard(purchases: List<Spending.Purchase>) {
    if (purchases.isEmpty()) return
    val card = Card(getString(R.string.total))
    val head = card.headline("", " ")
    val figure = head.getChildAt(0) as TextView
    val caption = head.getChildAt(1) as TextView
    val first = purchases.minOf { it.date }
    card.keyItem(gold, getString(R.string.spent))
    card.keyItem(faint(70), getString(R.string.money_before_key))
    fun draw() {
        val shown = periodNav(card, MONEY_PERIODS, first = first, default = PeriodMode.MONTH, redraw = ::draw)
        val span = shown.mode.span
        val inPeriod = purchases.filter { it.time in shown }
        val total = inPeriod.sumOf { it.cents }
        val previous = if (span == PeriodMode.Span.ALL) null
            else PeriodMath.range(shown.mode, shown.back + 1, LocalDate.now(), Week.first, first)
        val prevList = previous?.let { (from, to) -> purchases.filter { it.date >= from && it.date < to } }
        figure.text = money(total)
        caption.text = listOfNotNull(resources.getQuantityString(R.plurals.money_purchases, inPeriod.size, inPeriod.size),
            prevList?.let { getString(when (span) {
                PeriodMode.Span.WEEK -> R.string.money_week_before
                PeriodMode.Span.YEAR -> R.string.money_year_before
                else -> R.string.money_month_before
            }, money(it.sumOf { p -> p.cents })) }).joinToString(" · ")
        val buckets = MoneyMath.buckets(span, shown.start, shown.end)
        val sums = MoneyMath.sums(buckets, inPeriod.map { it.date to it.cents })
        val prevSums = previous?.let { (from, to) -> MoneyMath.sums(MoneyMath.buckets(span, from, to), prevList!!.map { it.date to it.cents }) }
        val byYear = buckets.size > 1 && buckets[0].first.plusYears(1) == buckets[0].second
        val byMonth = !byYear && buckets.size > 0 && buckets[0].first.plusMonths(1) == buckets[0].second
        fun bucketName(i: Int): String {
            val d = buckets[i].first
            return when {
                byYear -> d.year.toString()
                byMonth -> d.format(DateTimeFormatter.ofPattern(if (d.year == LocalDate.now().year) "MMMM" else "MMMM yyyy", Locale.getDefault()))
                else -> dateText(d)
            }
        }
        card.describe = { key ->
            val i = key as Int
            listOfNotNull(bucketName(i), getString(R.string.stat_label, getString(R.string.spent), money(sums[i])),
                prevSums?.getOrNull(i)?.let { getString(R.string.stat_label, getString(R.string.money_before_key), money(it)) }).joinToString("\n")
        }
        val most = maxOf(sums.maxOrNull() ?: 0L, prevSums?.maxOrNull() ?: 0L, 1L).toFloat()
        card.draw { s ->
            val top = s.dp(6f)
            val bottom = top + s.dp(96f)
            val column = s.width / buckets.size
            val inset = minOf(s.dp(3f), column * 0.15f)
            s.line(0f, bottom, s.width, bottom, faint(30), s.dp(1f))
            buckets.indices.forEach { i ->
                val x = i * column
                prevSums?.getOrNull(i)?.takeIf { it > 0 }?.let { p ->
                    s.rect(x + inset / 2, bottom - p / most * (bottom - top), x + column - inset / 2, bottom, faint(35), s.dp(3f))
                }
                val cents = sums[i]
                if (cents > 0) s.rect(x + inset, bottom - cents / most * (bottom - top), x + column - inset, bottom, gold, s.dp(3f))
                s.target(i, RectF(x, 0f, x + column, bottom + s.dp(20f)), RectF(x, top - s.dp(2f), x + column, bottom + s.dp(2f)))
            }
            val step = when {
                byYear -> 1
                byMonth -> if (buckets.size > 12) 6 else 3
                buckets.size <= 7 -> 1
                else -> 7
            }
            labelIndices(buckets.size, step).forEach { i ->
                val d = buckets[i].first
                val label = when {
                    byYear -> d.year.toString()
                    byMonth -> d.format(DateTimeFormatter.ofPattern(if (buckets.size > 12) "MMM yy" else "MMM", Locale.getDefault()))
                    buckets.size <= 7 -> d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
                    else -> d.dayOfMonth.toString()
                }
                s.text(label, i * column + column / 2, bottom + s.dp(16f), faint(140), s.sp(11f))
            }
            s.height = bottom + s.dp(22f)
        }
    }
    draw()
}

/** How [purchases] usually go: how many, the usual spend, and the usual day and time */
internal fun CardPageFragment.moneyHabitsCard(purchases: List<Spending.Purchase>) {
    val habits = MoneyMath.habits(purchases.map { Instant.ofEpochMilli(it.time).atZone(ZoneId.systemDefault()).toLocalDateTime() to it.cents })
    if (habits.visits == 0) return
    val card = Card(getString(R.string.money_habits))
    tiles(card, null, listOfNotNull(
        habits.visits.toString() to getString(R.string.money_visits),
        moneyShort(habits.averageCents) to getString(R.string.money_per_visit),
        habits.usualDay?.let { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) to getString(R.string.money_usual_day) },
        habits.usualHour?.let { clock(LocalTime.of(it, 0)) to getString(R.string.money_usual_time) },
    ))
}

/** [purchases], newest first, a few at a time with Show more; each row's menu as on Money's page */
internal fun CardPageFragment.moneyListCard(purchases: List<Spending.Purchase>, list: HoldList<Spending.Purchase>, here: MoneyHere,
                                            shown: () -> Int, more: () -> Unit, redraw: () -> Unit) {
    if (purchases.isEmpty()) return
    val card = Card(getString(R.string.purchases))
    val rows = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
    card.addBody(rows)
    val subscriptions = Subscriptions.all(requireContext())
    fun fill() {
        rows.removeAllViews()
        list.attach(rows, pageScroll())
        purchases.take(shown()).forEach { rows.addView(purchaseRow(card, list, it, subscriptions, here, redraw)) }
        card.showMore(purchases.size > shown()) {
            more()
            fill()
        }
    }
    fill()
}

/** Bars for [rows] (name, cents) as dollars, each with its [kind]'s icon, holding one doing [open] with its name */
internal fun CardPageFragment.moneyBars(card: Card, rows: List<Pair<String, Long>>, color: Int, kind: ItemIcons.Kind, describe: (Int) -> String, open: (String) -> Unit) {
    val context = requireContext()
    card.topList(rows.size, more = card.moreList("${kind.key}/${periodStates[card.cardTitle]}", StatIcons.MONEY, moneyGoldColor) {
        rows.map { (name, cents) ->
            DataRow(name, name, ItemIcons.icon(context, kind, name), color, "$" + (cents / 100), placeIcon = true, open = when (kind) {
                ItemIcons.Kind.SHOP -> NavRoute(R.id.shopPageFragment, ShopPageFragment.args(name))
                ItemIcons.Kind.CATEGORY -> NavRoute(R.id.categoryPageFragment, CategoryPageFragment.args(name))
                else -> null
            })
        }
    }) { n ->
        val shown = rows.take(n)
        card.describe = { key -> describe(key as Int) }
        card.opens = { key -> shown.getOrNull(key as Int)?.let { open(it.first) } }
        horizontalBars(card, shown.map { (name, cents) -> Triple(name, (cents / 100).toInt().coerceAtLeast(1), color) },
            icons = shown.map { ItemIcons.icon(context, kind, it.first) }, iconColor = moneyGoldColor) { "$$it" }
    }
}

/** The shops in a category ([purchases] are its purchases), by what was spent, per period */
internal fun CardPageFragment.categoryShopsCard(purchases: List<Spending.Purchase>) {
    if (purchases.isEmpty()) return
    val card = Card(getString(R.string.money_breakdown))
    val first = purchases.minOf { it.date }
    fun draw() {
        val shown = periodNav(card, MONEY_PERIODS, first = first, default = PeriodMode.MONTH, redraw = ::draw)
        val inPeriod = purchases.filter { it.time in shown }
        if (inPeriod.isEmpty()) return card.showNote(getString(R.string.no_data))
        val shops = inPeriod.groupBy { it.brand }.mapValues { (_, list) -> list.sumOf { it.cents } }.entries.sortedByDescending { it.value }.map { it.key to it.value }
        moneyBars(card, shops, gold, ItemIcons.Kind.SHOP, { i ->
            val (shop, cents) = shops[i]
            listOf(shop, getString(R.string.stat_label, getString(R.string.spent), money(cents)),
                getString(R.string.stat_label, getString(R.string.purchases), inPeriod.count { it.brand == shop }.toString())).joinToString("\n")
        }) { openPage(R.id.shopPageFragment, ShopPageFragment.args(it)) }
    }
    draw()
}

/**
 * A shop's categories, each as its share of everything spent in that category, per period ([purchases]
 * are the shop's, [all] every purchase)
 */
internal fun CardPageFragment.shopCategoriesCard(purchases: List<Spending.Purchase>, all: List<Spending.Purchase>) {
    if (purchases.isEmpty()) return
    val card = Card(getString(R.string.money_breakdown))
    val other = getString(R.string.other)
    val first = purchases.minOf { it.date }
    fun draw() {
        val shown = periodNav(card, MONEY_PERIODS, first = first, default = PeriodMode.MONTH, redraw = ::draw)
        val inPeriod = purchases.filter { it.time in shown }
        if (inPeriod.isEmpty()) return card.showNote(getString(R.string.no_data))
        val everything = all.filter { it.time in shown }
        val rows = inPeriod.groupBy { it.category ?: other }.map { (name, list) ->
            val here = list.sumOf { it.cents }
            val whole = everything.filter { (it.category ?: other) == name }.sumOf { it.cents }
            Triple(name, here, whole)
        }.sortedByDescending { it.second }
        val icons = rows.map { ItemIcons.icon(requireContext(), ItemIcons.Kind.CATEGORY, it.first) }
        fun share(here: Long, whole: Long) = if (whole > 0) (here * 100 / whole).toInt().coerceIn(0, 100) else 100
        card.describe = { key ->
            val (name, here, whole) = rows[key as Int]
            listOf(name, getString(R.string.stat_label, title(), money(here)),
                getString(R.string.stat_label, getString(R.string.money_in_category, name), money(whole))).joinToString("\n")
        }
        card.opens = { key -> rows.getOrNull(key as Int)?.first?.takeIf { it != other }?.let { openPage(R.id.categoryPageFragment, CategoryPageFragment.args(it)) } }
        // Each bar out of the whole category, so a faint track shows the rest of it
        card.draw { s ->
            val nameSize = s.sp(13f)
            val countWidth = s.textWidth(getString(R.string.money_share, 100), s.sp(12f)) + s.dp(10f)
            val iconSpace = s.dp(24f)
            val left = minOf(maxOf(s.dp(60f), rows.maxOf { s.textWidth(it.first, nameSize) } + s.dp(12f)), s.width * 0.42f) + iconSpace
            val longest = s.width - left - countWidth
            val rowHeight = s.dp(28f)
            rows.forEachIndexed { i, (name, here, whole) ->
                val y = i * rowHeight
                val percent = share(here, whole)
                PlaceIcons.draw(s, icons[i], 0f, y + s.dp(3f), s.dp(18f), gold)
                val shown = TextUtils.ellipsize(name, android.text.TextPaint().apply { textSize = nameSize }, left - iconSpace - s.dp(8f), TextUtils.TruncateAt.END).toString()
                s.text(shown, iconSpace, y + s.dp(16f), faint(220), nameSize, Paint.Align.LEFT)
                s.rect(left, y + s.dp(5f), left + longest, y + s.dp(19f), faint(25), s.dp(5f))
                s.rect(left, y + s.dp(5f), left + maxOf(longest * percent / 100f, s.dp(3f)), y + s.dp(19f), gold, s.dp(5f))
                s.text(getString(R.string.money_share, percent), s.width, y + s.dp(16.5f), faint(150), s.sp(12f), Paint.Align.RIGHT)
                s.target(i, RectF(0f, y, s.width, y + rowHeight))
            }
            s.height = rows.size * rowHeight
        }
    }
    draw()
}

/** The page's title, for a details row */
private fun CardPageFragment.title(): String = (this as? DetailPageFragment)?.title ?: ""
