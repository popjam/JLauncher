package app.olauncher.ui

import android.content.Context
import app.olauncher.R
import app.olauncher.helper.Formats
import app.olauncher.helper.ItemIcons
import app.olauncher.helper.PlaceMath
import app.olauncher.helper.Places
import app.olauncher.helper.Social
import app.olauncher.helper.Spending
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A place page's Show more lists ([DataLists]): its visits and the purchases made while there, in the
 * period its card shows. Keyed `<place id>|<start ms>|<end ms>` ([key]).
 */
internal object PlaceLists {

    const val VISITS = "places.visits"
    const val PURCHASES = "places.purchases"

    /** The key of place [id]'s list over [startMs] to [endMs] */
    fun key(id: Int, startMs: Long, endMs: Long) = "$id|$startMs|$endMs"

    private class Key(val id: Int, val start: Long, val end: Long)

    private fun parse(key: String): Key? = key.split('|').takeIf { it.size == 3 }?.let { p ->
        Key(p[0].toIntOrNull() ?: return null, p[1].toLongOrNull() ?: return null, p[2].toLongOrNull() ?: return null)
    }

    /** Every stay at place [id], joined where they touch, oldest first */
    fun stays(context: Context, id: Int): List<Pair<Long, Long>> =
        PlaceMath.joinStays(Social.days(context).values.flatMap { d -> d.stretches.filter { it.place == id }.map { it.start to it.end } })

    private fun title(context: Context, key: String, title: Int): String {
        val place = parse(key)?.let { Places.place(context, it.id) }
        return listOfNotNull(place?.name, context.getString(title)).joinToString(" · ")
    }

    private fun day(date: LocalDate) = date.format(DateTimeFormatter.ofPattern(if (date.year == LocalDate.now().year) "EEE d MMM" else "EEE d MMM yyyy", Locale.getDefault()))

    private fun money(cents: Long): String =
        if (cents < 0) "−" + money(-cents) else String.format(Locale.getDefault(), "$%,d.%02d", cents / 100, cents % 100)

    /** The visits (long enough to count), newest first; tapping one opens its day */
    fun visitsSource() = DataLists.Source(
        title = { context, key -> title(context, key, R.string.places_visits_title) },
        icon = { _, _ -> ListIcons.PIN },
        iconColor = { context, key -> parse(key)?.let { Places.place(context, it.id)?.color } },
        parent = { _, key -> parse(key)?.let { NavRoute(R.id.placePageFragment, PlacePageFragment.args(it.id)) } },
        settings = { f, key -> parse(key)?.let { Routes.itemSettings(f, SettingsFragment.PLACES, it.id.toString()) } },
        load = { context, key ->
            val k = parse(key)
            val zone = ZoneId.systemDefault()
            val color = k?.let { Places.place(context, it.id)?.color }
            if (k == null) emptyList() else stays(context, k.id).filter { it.second - it.first >= PlaceMath.MIN_VISIT_MS && it.first in k.start until k.end }.reversed().map { (start, end) ->
                val from = Instant.ofEpochMilli(start).atZone(zone)
                val to = Instant.ofEpochMilli(end).atZone(zone)
                val times = Formats.timeRange(context, from.toLocalTime(), to.toLocalTime()) +
                    (if (to.toLocalDate() != from.toLocalDate()) " (" + day(to.toLocalDate()) + ")" else "")
                DataRow("$start", day(from.toLocalDate()) + " · " + times, ListIcons.PIN, color, value = Formats.duration(end - start), wrap = true,
                    open = NavRoute(R.id.dayFragment, DayFragment.args(from.toLocalDate())))
            }
        },
    )

    /** What was bought while there, newest first; tapping one opens its shop */
    fun purchasesSource() = DataLists.Source(
        title = { context, key -> title(context, key, R.string.places_money_here) },
        icon = { _, _ -> StatIcons.MONEY },
        iconColor = { _, _ -> moneyGoldColor },
        parent = { _, key -> parse(key)?.let { NavRoute(R.id.placePageFragment, PlacePageFragment.args(it.id)) } },
        settings = { f, key -> parse(key)?.let { Routes.itemSettings(f, SettingsFragment.PLACES, it.id.toString()) } },
        deletes = { f, keys -> f.deletePurchases(keys) },
        load = { context, key ->
            val k = parse(key)
            val rows = PurchaseRows(context)
            if (k == null) emptyList() else purchasesThere(context, stays(context, k.id)).filter { it.time in k.start until k.end }.map { p ->
                if (app.olauncher.helper.Lists.on(context)) rows.row(p, p.merchant + " · " + day(p.date))
                else DataRow(p.key + "@" + p.time, p.merchant + " · " + day(p.date), ItemIcons.icon(context, ItemIcons.Kind.SHOP, p.brand), moneyGoldColor,
                    value = money(p.cents), placeIcon = true, wrap = true,
                    open = if (p.manual) null else NavRoute(R.id.shopPageFragment, ShopPageFragment.args(p.brand)))
            }
        },
    )

    /** Purchases made during [stays], newest first */
    fun purchasesThere(context: Context, stays: List<Pair<Long, Long>>): List<Spending.Purchase> =
        runCatching { Spending.purchases(context) }.getOrDefault(emptyList())
            .filter { p -> stays.any { p.time in it.first until it.second } }.sortedByDescending { it.time }
}
