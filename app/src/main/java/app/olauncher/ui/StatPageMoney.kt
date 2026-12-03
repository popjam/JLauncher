package app.olauncher.ui

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.LinearLayout

import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.updatePadding
import androidx.navigation.fragment.findNavController
import app.olauncher.helper.ItemIcons
import app.olauncher.helper.MoneyMath
import app.olauncher.helper.PeriodMode
import app.olauncher.R
import app.olauncher.helper.Spending
import app.olauncher.helper.StatKind
import app.olauncher.helper.Subscriptions
import app.olauncher.helper.dpToPx
import app.olauncher.ui.CardPageFragment.Card
import app.olauncher.ui.StatPageFragment.Companion.CUPS_HOT
import app.olauncher.ui.StatPageFragment.Companion.CUP_DAYS
import app.olauncher.ui.StatPageFragment.Companion.LIMIT_OVER_COLOR
import app.olauncher.ui.StatPageFragment.Companion.LIMIT_WEEKS
import app.olauncher.ui.StatPageFragment.Companion.RECENT_DAYS
import app.olauncher.ui.StatPageFragment.Companion.SPENDING_MORE
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// Money and Coffee: what was spent, the weekly limit, and cups, as cards on [StatPageFragment]

/**
 * Coffee's days as stacks of little cups, one per cup: its place in the row, so the faces go 0 to 4
 * cups. Cups past the [CUPS_HOT]rd stand out. A dot is a day with none; a gap, a day not logged.
 */
internal fun StatPageFragment.cupsCard() {
    val card = Card(getString(R.string.stat_cups))
    card.keyItem(coffeeCup, getString(R.string.a_cup))
    card.keyItem(hotCup, getString(R.string.cup_past, CUPS_HOT + 1))
    fun cupsOn(date: LocalDate): Int? = dayOf(date)?.face(stat.id)?.let { stat.faces.indexOf(it).coerceAtLeast(0) }
    fun draw() {
        val days = dailyDates(card, CUP_DAYS, ::draw)
        val cups = days.map { cupsOn(it) }
        card.describe = { key ->
            val date = key as LocalDate
            val count = cupsOn(date)
            listOf(dateText(date), count?.let { resources.getQuantityString(R.plurals.cup_count, it, it) } ?: "–").joinToString(" · ")
        }
        card.draw { s ->
            val column = s.width / days.size
            val cup = minOf(column * 0.6f, s.dp(24f))
            val cupHeight = cup * 0.72f
            val gap = s.dp(4f)
            val most = maxOf(cups.maxOf { it ?: 0 }, stat.faces.size - 1)
            val base = s.dp(4f) + most * (cupHeight + gap)
            s.line(0f, base + s.dp(2f), s.width, base + s.dp(2f), faint(40), s.dp(1.5f))
            cups.forEachIndexed { i, count ->
                val x = i * column + (column - cup) / 2 - cup * 0.06f
                if (count == 0) s.circle(x + cup / 2, base - s.dp(4f), s.dp(2f), faint(110))
                repeat(count ?: 0) { k ->
                    val y = base - (k + 1) * (cupHeight + gap) + gap
                    val color = if (k >= CUPS_HOT) hotCup else coffeeCup
                    s.path(Path().apply {
                        moveTo(x, y)
                        lineTo(x + cup, y)
                        lineTo(x + cup * 0.88f, y + cupHeight)
                        lineTo(x + cup * 0.12f, y + cupHeight)
                        close()
                    }, color)
                    s.path(Path().apply {
                        moveTo(x + cup * 0.94f, y + cupHeight * 0.18f)
                        quadTo(x + cup * 1.3f, y + cupHeight * 0.3f, x + cup * 0.94f, y + cupHeight * 0.78f)
                    }, color, cup * 0.12f)
                }
                s.text(days[i].dayOfMonth.toString(), i * column + column / 2, base + s.dp(22f), faint(140), s.sp(12f))
            }
            s.height = base + s.dp(28f)
            days.forEachIndexed { i, date ->
                val x = i * column
                s.target(date, RectF(x, 0f, x + column, s.height), RectF(x, 0f, x + column, base + s.dp(6f)))
            }
        }
    }
    draw()
}

/**
 * Purchases read from CommBank's and Google Wallet's notifications, which fill in Money spent: a day's
 * total (leaving out essentials), stepping back a day at a time, and today the latest [SPENDING_SHOWN]
 * and more with Show more (another day, that day's). Holding the total adds or takes off an amount by
 * hand. Until notification access is on, a way to turn it on.
 */
internal fun StatPageFragment.spendingCard() {
    val context = requireContext()
    val on = Spending.isEnabled(context)
    spendingShownOn = on
    if (!on) return Card(getString(R.string.today)).needs(getString(R.string.needs_notification_access)) { Spending.openSettings(context) }
    val card = Card(getString(R.string.today))
    val redraw = { if (_binding != null) render() }
    val head = card.headline("", " ")
    val figure = head.getChildAt(0) as TextView
    val caption = head.getChildAt(1) as TextView
    head.setOnLongClickListener {
        addEntrySheet(redraw)
        true
    }
    val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    card.addBody(list)
    val subscriptions = Subscriptions.all(context)
    fun draw() {
        val purchases = Spending.purchases(context)
        val shown = periodNav(card, listOf(PeriodMode.DAY), first = Spending.trackedSince(context), redraw = ::draw)
        val days = purchases.filter { it.date == shown.start }
        val spent = days.filter { !it.essential }
        val essentials = days.filter { it.essential }.sumOf { it.cents }
        figure.text = money(spent.sumOf { it.cents })
        caption.text = listOfNotNull(
            resources.getQuantityString(if (shown.isPresent) R.plurals.spending_today else R.plurals.spending_day, spent.size, spent.size),
            essentials.takeIf { it != 0L }?.let { getString(R.string.plus_essentials, money(it)) },
        ).joinToString(" · ")
        list.removeAllViews()
        purchaseList.attach(list, pageScroll())
        // Today, the latest few whatever their day; another day, all of that day's
        val rows = if (shown.isPresent) purchases.take(purchasesShown) else days
        card.showMore(shown.isPresent && purchases.size > purchasesShown) {
            purchasesShown += SPENDING_MORE
            draw()
        }
        rows.forEach { list.addView(purchaseRow(card, purchaseList, it, subscriptions, MoneyHere(), redraw)) }
    }
    draw()
}

/**
 * The weekly limit: what's left of it in the week shown (this one first, stepping back a week at a time),
 * and the weeks up to it spent (leaving out essentials) as bars against it, the ones over it in red.
 * Without a limit, a way to set one.
 */
internal fun StatPageFragment.weekLimitCard() {
    val context = requireContext()
    val spent = real ?: return
    val card = Card(getString(R.string.week_limit))
    val limit = Spending.weekLimitCents(context)
    if (limit <= 0) {
        card.chipRow(listOf(getString(R.string.week_limit_change, getString(R.string.off)) to moneyGold), null) { openMoneySettings() }
        return
    }
    val today = LocalDate.now()
    val firstWeek = spent.keys.minOrNull()?.let { app.olauncher.helper.Week.start(it) } ?: app.olauncher.helper.Week.start(today)
    val daily = Spending.dailyCents(context)
    val carry = Spending.carryOver(context)
    val over = LIMIT_OVER_COLOR
    val head = card.headline("", " ")
    val figure = head.getChildAt(0) as TextView
    val caption = head.getChildAt(1) as TextView
    card.keyItem(moneyGold, getString(R.string.week_limit_under))
    card.keyItem(over, getString(R.string.week_limit_over_key))
    card.chipRow(listOf(getString(R.string.week_limit_change, moneyShort(limit)) to moneyGold), null) { openMoneySettings() }
    fun dollars(cents: Long) = if (cents % 100 == 0L) "$" + String.format(Locale.getDefault(), "%,d", cents / 100) else money(cents)
    fun draw() {
        val shown = periodNav(card, listOf(PeriodMode.CALENDAR_WEEK), first = firstWeek, redraw = ::draw)
        val selected = shown.start
        val weeks = generateSequence(maxOf(firstWeek, selected.minusWeeks(LIMIT_WEEKS - 1L))) { it.plusWeeks(1) }.takeWhile { it <= selected }.toList()
        val weekCents = weeks.map { Spending.weekSpentCents(daily, it) }
        // With carry-over each week has its own allowance
        val allowances = weeks.map { Spending.allowanceCents(context, it, daily) }
        val thisWeek = weekCents.last()
        val allowance = allowances.last()
        val carried = (allowance - limit).takeIf { carry && it != 0L }?.let {
            getString(if (it > 0) R.string.week_limit_carried else R.string.week_limit_debt, dollars(abs(it)))
        }
        val pastOver = weekCents.indices.count { it < weeks.lastIndex && weekCents[it] > allowances[it] }
        val broken = if (weeks.size > 1) getString(R.string.week_limit_broken, pastOver, weeks.size - 1) else null
        if (thisWeek <= allowance) {
            figure.text = money(allowance - thisWeek)
            caption.text = listOfNotNull(listOfNotNull(getString(R.string.week_limit_left, dollars(allowance)), carried).joinToString(" · "), broken).joinToString("\n")
        } else {
            figure.text = money(thisWeek - allowance)
            caption.text = listOfNotNull(listOfNotNull(getString(R.string.week_limit_over, dollars(allowance)), carried).joinToString(" · "), broken).joinToString("\n")
        }
        card.describe = { key ->
            val i = key as Int
            val cents = weekCents[i]
            val allowed = allowances[i]
            listOfNotNull(getString(R.string.week_of, weeks[i].format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))),
                getString(R.string.stat_label, getString(R.string.spent), money(cents)),
                if (allowed != limit) getString(R.string.stat_label, getString(R.string.week_limit_allowed), money(allowed)) else null,
                if (cents > allowed) getString(R.string.stat_label, getString(R.string.week_limit_over_by), money(cents - allowed))
                else getString(R.string.stat_label, getString(R.string.week_limit_under_by), money(allowed - cents))).joinToString("\n")
        }
        val most = maxOf(weekCents.maxOrNull() ?: 0L, limit) * 1.1f
        card.draw { s ->
            val top = s.dp(14f)
            val bottom = top + s.dp(96f)
            val column = s.width / LIMIT_WEEKS
            val left = s.width - column * weeks.size
            s.line(0f, bottom, s.width, bottom, faint(30), s.dp(1f))
            weeks.forEachIndexed { i, _ ->
                val x = left + i * column
                val cents = weekCents[i]
                val color = if (cents > allowances[i]) over else moneyGold
                val h = cents / most * (bottom - top)
                if (cents <= 0L) s.rect(x + s.dp(3f), bottom - s.dp(2f), x + column - s.dp(3f), bottom, faint(45), s.dp(1f))
                else s.rect(x + s.dp(3f), bottom - h, x + column - s.dp(3f), bottom,
                    if (i == weeks.lastIndex) color else ColorUtils.setAlphaComponent(color, 170), s.dp(4f))
                s.target(i, RectF(x, 0f, x + column, bottom + s.dp(20f)), RectF(x + s.dp(1f), top - s.dp(2f), x + column - s.dp(1f), bottom + s.dp(2f)))
            }
            // The limit across them all
            val y = bottom - limit / most * (bottom - top)
            var x = 0f
            while (x < s.width) {
                s.line(x, y, minOf(x + s.dp(5f), s.width), y, faint(150), s.dp(1.5f))
                x += s.dp(9f)
            }
            s.text(moneyShort(limit), 0f, y - s.dp(5f), faint(170), s.sp(11f), Paint.Align.LEFT)
            labelIndices(weeks.size, 3).forEach { i ->
                s.text(weeks[i].format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())), left + i * column + column / 2, bottom + s.dp(16f), faint(140), s.sp(11f))
            }
            s.height = bottom + s.dp(22f)
        }
    }
    draw()
}

/** The weekly limit, carry-over and showing it on home are set in Settings: opens it at the Money section */
internal fun androidx.fragment.app.Fragment.openMoneySettings() {
    runCatching {
        findNavController().navigate(R.id.action_global_settingsFragment, bundleOf(SettingsFragment.OPEN to SettingsFragment.MONEY))
    }
}

internal fun periodName(period: Subscriptions.Period) = when (period) {
    Subscriptions.Period.WEEKLY -> R.string.weekly
    Subscriptions.Period.FORTNIGHTLY -> R.string.fortnightly
    Subscriptions.Period.MONTHLY -> R.string.monthly
    Subscriptions.Period.YEARLY -> R.string.yearly
}

/**
 * Subscriptions: what they come to a month, then each with what it charges, how often and when next.
 * Found from charges that repeat, or marked from a purchase's menu; tapping or holding one here
 * removes it or changes how often it charges.
 */
internal fun StatPageFragment.subscriptionsCard() {
    val context = requireContext()
    if (!Spending.isEnabled(context) || Spending.purchases(context).isEmpty()) return
    val subscriptions = Subscriptions.all(context)
    // None found yet: no card
    if (subscriptions.isEmpty()) return
    val redraw = { if (_binding != null) render() }
    val card = Card(getString(R.string.subscriptions))
    card.headline(money(subscriptions.sumOf { it.monthlyCents }),
        resources.getQuantityString(R.plurals.subscriptions_a_month, subscriptions.size, subscriptions.size))
    val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val brands = Spending.purchases(context).associate { it.merchant to it.brand }
    subscriptionList.attach(list, pageScroll())
    subscriptions.forEach { sub ->
        list.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            updatePadding(top = 7.dpToPx(), bottom = 7.dpToPx())
            setBackgroundResource(android.R.drawable.list_selector_background)
            // Found by the app, so tapping or holding only offers what can be done with it
            subscriptionList.item(this, sub.merchant, label = getString(R.string.essential_title, sub.merchant, money(sub.cents)), actions = listOf(
                HoldList.Action(getString(R.string.subscription_not)) { Subscriptions.remove(context, sub.merchant); redraw() },
                HoldList.Action(getString(R.string.subscription_change)) { askPeriod(sub.merchant, sub.cents, sub.period, redraw) },
            ))
            addView(View(context).apply {
                background = PlaceIcons.drawable(ItemIcons.icon(context, ItemIcons.Kind.SHOP, brands[sub.merchant] ?: sub.merchant), moneyGold, 16.dpToPx())
            }, LinearLayout.LayoutParams(16.dpToPx(), 16.dpToPx()).apply { marginEnd = 8.dpToPx() })
            addView(card.textView(Style.TEXT_BODY, 255).apply {
                text = money(sub.cents)
                setTypeface(null, Typeface.BOLD)
                setTextColor(moneyGold)
                isSingleLine = true
                minWidth = 72.dpToPx()
                updatePadding(right = 6.dpToPx())
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(card.textView(Style.TEXT_BODY, 235).apply {
                    text = sub.merchant
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(card.textView(Style.TEXT_SMALL, 140).apply {
                    text = getString(periodName(sub.period)) + " · " + getString(R.string.subscription_next, dateText(sub.next))
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (sub.period != Subscriptions.Period.MONTHLY) addView(card.textView(Style.TEXT_SMALL, 130).apply {
                text = getString(R.string.subscription_per_month, money(sub.monthlyCents))
                updatePadding(left = 10.dpToPx())
            })
        })
    }
    card.addBody(list)
}

/** Dollars short enough for a day's jar: "$4.50", "$45", "$1.2k" */
internal fun StatPageFragment.squareMoney(cents: Long): String = when {
    cents < 0 -> "−" + squareMoney(-cents)
    cents < 1000 -> String.format(Locale.getDefault(), "$%.2f", cents / 100.0)
    cents < 100_000 -> "$" + (cents + 50) / 100
    else -> String.format(Locale.getDefault(), "$%.1fk", cents / 100_000.0)
}

/**
 * The days as jars in a calendar, each filled with gold as far as what was spent (leaving out essentials)
 * goes into a day's share of the weekly limit (a seventh of it; without a limit, the most spent in a day
 * shown fills one). Over its share, a jar is full and spilling over, its amount in red. The amount is on
 * a white label on the jar; the day's letter is under it. Days from before purchases were read show
 * their face's label instead.
 */
internal fun StatPageFragment.moneyCalendarCard() {
    val card = Card(getString(R.string.spent_each_day))
    val context = requireContext()
    fun draw() {
        val days = periodNav(card, listOf(PeriodMode.days(StatPageFragment.DAILY_DAYS)), first = firstDate, redraw = ::draw).days
        val cents = days.associateWith { date -> real?.get(date)?.let { (it * 100).roundToInt().toLong() } }
        val limit = Spending.weekLimitCents(context)
        val perDay = if (limit > 0) MoneyMath.dayShare(limit) else cents.values.filterNotNull().maxOrNull()?.coerceAtLeast(1) ?: 1
        card.describe = { key ->
            val date = key as LocalDate
            val amount = cents[date]
            val purchases = Spending.purchases(context).filter { it.date == date }
            (listOfNotNull(dateText(date), amount?.let { getString(R.string.stat_label, getString(R.string.spent), money(it)) } ?: dayText(stat, date) ?: "–",
                if (limit > 0 && amount != null) getString(R.string.stat_label, getString(R.string.money_day_share), money(perDay)) else null) +
                purchases.take(4).map { getString(R.string.stat_label, it.brand, money(it.cents)) }).joinToString("\n")
        }
        val gold = moneyGold
        card.draw { s ->
            val cell = minOf(s.width / 7.2f, s.dp(50f))
            val left = (s.width - cell * 7) / 2
            val jarW = cell * 0.74f
            val jarH = cell * 0.96f
            val neckH = jarH * 0.13f
            val rowH = jarH + s.dp(34f)
            val firstTop = s.dp(10f)
            val lead = app.olauncher.helper.Week.column(days.first())
            val line = s.dp(1.5f)
            days.forEachIndexed { i, date ->
                val place = i + lead
                val cx = left + place % 7 * cell + cell / 2
                val top = firstTop + place / 7 * rowH
                val x0 = cx - jarW / 2
                val x1 = cx + jarW / 2
                val bodyTop = top + neckH
                val bottom = top + jarH
                val corner = jarW * 0.24f
                val amount = cents[date]
                val face = dayOf(date)?.face(stat.id)
                val (level, over) = amount?.let { MoneyMath.jar(it, perDay) } ?: (0f to false)
                val outline = if (amount != null || face != null) faint(150) else faint(60)
                // The gold inside, rounded at the bottom like the jar
                if (level > 0f) {
                    val inset = s.dp(2.5f)
                    val height = (bottom - bodyTop - inset * 2) * level
                    val r = minOf(corner - inset, height)
                    s.path(Path().apply {
                        addRoundRect(RectF(x0 + inset, bottom - inset - height, x1 - inset, bottom - inset),
                            floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r), Path.Direction.CW)
                    }, gold)
                }
                s.outline(x0, bodyTop, x1, bottom, outline, corner, line)
                s.outline(x0 + jarW * 0.16f, top, x1 - jarW * 0.16f, bodyTop + line, outline, s.dp(2f), line)
                if (over) {
                    val neckLeft = x0 + jarW * 0.16f
                    val neckRight = x1 - jarW * 0.16f
                    val inset = s.dp(2.5f)
                    // Full to the top and brimming over: the neck gold, a dome over its rim
                    s.rect(neckLeft - s.dp(1.5f), top + s.dp(1f), neckRight + s.dp(1.5f), bodyTop + inset, gold, s.dp(2f))
                    s.path(Path().apply {
                        moveTo(neckLeft - s.dp(1.5f), top + s.dp(3f))
                        cubicTo(neckLeft - s.dp(1f), top - s.dp(4f), neckRight + s.dp(1f), top - s.dp(4f), neckRight + s.dp(1.5f), top + s.dp(3f))
                        close()
                    }, gold)
                    // Spilt over the shoulders, running down the outside in drips that end in drops
                    val over1 = s.dp(1.5f)
                    val glaze = bodyTop + corner * 0.9f
                    s.path(Path().apply {
                        addRoundRect(RectF(x0 - over1, bodyTop - s.dp(0.5f), x1 + over1, glaze),
                            floatArrayOf(corner + over1, corner + over1, corner + over1, corner + over1, 0f, 0f, 0f, 0f), Path.Direction.CW)
                    }, gold)
                    val drip = s.dp(2.6f)
                    fun drip(x: Float, length: Float) {
                        val endY = bodyTop + (bottom - bodyTop) * length
                        s.line(x, glaze - s.dp(1f), x, endY, gold, drip)
                        s.circle(x, endY + s.dp(1.2f), s.dp(2.2f), gold)
                    }
                    drip(x0 + line / 2, 0.4f)
                    drip(x1 - line / 2, 0.68f)
                    s.circle(x1 - line / 2, bodyTop + (bottom - bodyTop) * 0.9f, s.dp(1.5f), gold)
                }
                val text = when {
                    amount != null -> squareMoney(amount)
                    face != null && !stat.isBlank(face) -> faceName(stat, face)
                    face != null -> "$0"
                    else -> null
                }
                if (text != null) {
                    val size = if (text.length > 5) s.sp(8.5f) else s.sp(9.5f)
                    val bandH = s.sp(14f)
                    val bandY = bodyTop + (bottom - bodyTop) * 0.52f - bandH / 2
                    val bandW = jarW - line * 3
                    s.rect(cx - bandW / 2, bandY, cx + bandW / 2, bandY + bandH, android.graphics.Color.WHITE, s.dp(2.5f))
                    s.text(text, cx, bandY + bandH / 2 + size * 0.36f, if (over) Style.DANGER else Style.INK_ON_LIGHT, size, bold = true)
                }
                s.text(date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), cx, bottom + s.dp(18f),
                    if (date == LocalDate.now()) ink else faint(140), s.sp(11f), bold = date == LocalDate.now())
                s.target(date, RectF(cx - cell / 2, top - s.dp(6f), cx + cell / 2, top + rowH - s.dp(6f)),
                    RectF(x0 - s.dp(4f), top - s.dp(4f), x1 + s.dp(4f), bottom + s.dp(24f)))
            }
            val rows = (days.size + lead + 6) / 7
            s.height = firstTop + rows * rowH - s.dp(6f)
        }
    }
    draw()
}

/** The 30 days shown (the last 30 first, stepping back 30 at a time) against the 30 before them, and the usual day in them */
internal fun StatPageFragment.moneyMonthCard() {
    val spent = real ?: return
    val card = Card(getString(R.string.money_30_days))
    fun total(map: Map<LocalDate, Float>) = (map.values.sum() * 100).roundToInt().toLong()
    fun draw() {
        val shown = periodNav(card, listOf(PeriodMode.MONTH), first = spent.keys.minOrNull(), redraw = ::draw)
        val today = LocalDate.now()
        val inMonth = spent.filterKeys { it in shown && it <= today }
        val before = shown.start.minusDays(shown.mode.length.toLong())
        val previous = spent.filterKeys { it >= before && it < shown.start }
        tiles(card, null, listOfNotNull(
            moneyShort(total(inMonth)) to getString(R.string.spent).lowercase(Locale.getDefault()),
            if (previous.isNotEmpty()) moneyShort(total(previous)) to getString(R.string.money_30_days_before) else null,
            if (inMonth.isNotEmpty()) moneyShort((inMonth.values.average() * 100).roundToInt().toLong()) to getString(R.string.a_usual_day) else null,
        ))
    }
    draw()
}

/** What went on each category (or on essentials alone) in the week, month or year shown, or ever */
internal fun StatPageFragment.moneyCategoriesCard(essential: Boolean) {
    val context = requireContext()
    val all = Spending.purchases(context).filter { it.essential == essential }
    if (all.isEmpty()) return
    val card = Card(getString(if (essential) R.string.essentials else R.string.where_it_went))
    val other = getString(R.string.other)
    val color = if (essential) faint(150) else moneyGold
    val figure = if (essential) card.headline("", getString(R.string.essentials_note)).getChildAt(0) as TextView else null
    fun draw() {
        val shown = periodNav(card, MONEY_PERIODS, first = all.minOf { it.date }, default = PeriodMode.WEEK, redraw = ::draw)
        val purchases = all.filter { it.time in shown }
        figure?.text = money(purchases.sumOf { it.cents })
        if (purchases.isEmpty()) return card.showNote(getString(R.string.no_data))
        val groups = purchases.groupBy { it.category ?: other }.mapValues { (_, list) -> list.sumOf { it.cents } }
            .entries.sortedByDescending { it.value }.map { it.key to it.value }
        moneyBars(card, groups, color, ItemIcons.Kind.CATEGORY, { i ->
            val (name, cents) = groups[i]
            listOf(name, getString(R.string.stat_label, getString(R.string.spent), money(cents)),
                getString(R.string.stat_label, getString(R.string.purchases), purchases.count { (it.category ?: other) == name }.toString())).joinToString("\n")
        }) { openPage(R.id.categoryPageFragment, CategoryPageFragment.args(it)) }
    }
    draw()
}

/** The shops spent at most in the week, month or year shown, or ever, leaving out essentials */
internal fun StatPageFragment.moneyShopsCard() {
    val all = Spending.purchases(requireContext()).filter { !it.essential }
    if (all.size < 2) return
    val card = Card(getString(R.string.top_shops))
    fun draw() {
        val shown = periodNav(card, MONEY_PERIODS, first = all.minOf { it.date }, default = PeriodMode.WEEK, redraw = ::draw)
        val purchases = all.filter { it.time in shown }
        if (purchases.isEmpty()) return card.showNote(getString(R.string.no_data))
        val shops = purchases.groupBy { it.brand }.entries.sortedByDescending { (_, list) -> list.sumOf { it.cents } }
        moneyBars(card, shops.map { (shop, list) -> shop to list.sumOf { it.cents } }, moneyGold, ItemIcons.Kind.SHOP, { i ->
            val (shop, list) = shops[i]
            listOf(shop, getString(R.string.stat_label, getString(R.string.spent), money(list.sumOf { it.cents })),
                getString(R.string.stat_label, getString(R.string.purchases), list.size.toString()),
                getString(R.string.stat_label, getString(R.string.last_time), dateText(list.maxOf { it.date }))).joinToString("\n")
        }) { openPage(R.id.shopPageFragment, ShopPageFragment.args(it)) }
    }
    draw()
}
