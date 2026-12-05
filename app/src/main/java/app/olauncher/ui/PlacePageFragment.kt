package app.olauncher.ui

import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.updatePadding
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.ItemIcons
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.PlaceMath
import app.olauncher.helper.Places
import app.olauncher.helper.Social
import app.olauncher.helper.Spending
import app.olauncher.helper.dpToPx
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * One place (held anywhere on Social): time there over time, its visits, mood on days there, money
 * spent while there, a map, and its settings (name, icon, colour, range, Wi-Fi, home or work, remove).
 */
class PlacePageFragment : DetailPageFragment() {

    companion object {
        const val ID = "id"
        fun args(id: Int) = bundleOf(ID to id)

        /** The periods the Visits and Money spent here cards step through */
        private val PERIODS = listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL)
        private const val RECENT_PURCHASES = 3
    }

    private val placeId get() = requireArguments().getInt(ID)
    private val zone: ZoneId get() = ZoneId.systemDefault()

    override val title: String get() = Places.place(requireContext(), placeId)?.name.orEmpty()
    override val arrangeName get() = "page.place"
    override val parentRoute get() = Routes.list(this, ListPages.PLACES)
    override val settingsRoute get() = Routes.settings(this, SettingsFragment.PLACES)
    override val headerColor: Int? get() = Places.place(requireContext(), placeId)?.color ?: faint(60)
    override val itemIcon: String? get() = Places.place(requireContext(), placeId)?.icon
    override val onIconTap: (() -> Unit) get() = {
        Places.place(requireContext(), placeId)?.let { place -> pickPlaceIcon(place) { Places.update(requireContext(), place.copy(icon = it)); rebuild() } }
    }

    private var map: JMap? = null

    override fun render() {
        val context = requireContext()
        val place = Places.place(context, placeId) ?: run {
            findNavController().popBackStack()
            return
        }
        val days = Social.days(context)
        val stays = PlaceMath.joinStays(days.values.flatMap { d -> d.stretches.filter { it.place == placeId }.map { it.start to it.end } })
        timeCard(place, days)
        visitsCard(stays)
        hoursCards(place, days, stays)
        moodCard(days)
        moneyCard(stays)
        mapCard(place)
        editCard(place)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        map = null
    }

    /** Time there in the period chosen: the total, its share of the time tracked, and bars by day or by month */
    private fun timeCard(place: PlaceMath.Place, days: Map<LocalDate, Social.Day>) {
        val first = days.keys.minOrNull()
        val card = Card(getString(R.string.places_time_there))
        val headline = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        card.root.addView(headline, card.root.indexOfChild(card.scene))
        fun draw() {
            val shown = periodNav(card, listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), first, PeriodMode.MONTH, redraw = ::draw)
            val inPeriod = days.filterKeys { it in shown }
            fun at(day: Social.Day) = day.stretches.filter { it.place == place.id }.sumOf { it.ms }
            val total = inPeriod.values.sumOf { at(it) }
            val tracked = inPeriod.values.sumOf { it.trackedMs }
            val went = inPeriod.values.count { PlaceMath.wentTo(at(it)) }
            headline.removeAllViews()
            headline.addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = duration(total)
                textSize = Style.TEXT_FIGURE
                setTextColor(ink)
                gravity = Gravity.CENTER_HORIZONTAL
                includeFontPadding = false
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            headline.addView(card.textView(Style.TEXT_SMALL, 150).apply {
                text = listOfNotNull(
                    if (tracked > 0) getString(R.string.places_share_of, app.olauncher.helper.Formats.percent(total * 100f / tracked)) else null,
                    resources.getQuantityString(R.plurals.day_count, went, went),
                ).joinToString(" · ")
                gravity = Gravity.CENTER_HORIZONTAL
                updatePadding(top = 4.dpToPx(), bottom = 16.dpToPx())
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // By day for a week or a month; by month for longer
            val byMonth = shown.mode.span == PeriodMode.Span.YEAR || shown.mode.span == PeriodMode.Span.ALL
            val today = LocalDate.now()
            val buckets: List<Pair<String, Long>> = if (byMonth) {
                val months = generateSequence(YearMonth.from(shown.start)) { it.plusMonths(1) }.takeWhile { !it.atDay(1).isAfter(minOf(shown.end.minusDays(1), today)) }.toList()
                months.map { m -> m.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())) to inPeriod.filterKeys { YearMonth.from(it) == m }.values.sumOf { at(it) } }
            } else shown.days.map { d -> dateText(d) to (days[d]?.let { at(it) } ?: 0L) }
            val labels: List<String> = if (byMonth) generateSequence(YearMonth.from(shown.start)) { it.plusMonths(1) }.take(buckets.size)
                .map { it.month.getDisplayName(TextStyle.NARROW, Locale.getDefault()) }.toList()
            else shown.days.map { if (shown.mode.span == PeriodMode.Span.WEEK) it.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()) else it.dayOfMonth.toString() }
            card.describe = { key -> buckets[key as Int].let { (name, ms) -> listOf(name, getString(R.string.stat_label, getString(R.string.time), duration(ms))).joinToString("\n") } }
            val most = buckets.maxOfOrNull { it.second }?.takeIf { it > 0 } ?: 1L
            card.draw { s ->
                val bottom = s.dp(110f)
                val column = s.width / buckets.size
                val bar = minOf(column * 0.7f, s.dp(24f))
                buckets.forEachIndexed { i, (_, ms) ->
                    val cx = i * column + column / 2
                    if (ms > 0) s.rect(cx - bar / 2, bottom - maxOf(ms.toFloat() / most * bottom, s.dp(3f)), cx + bar / 2, bottom, place.color, s.dp(3f))
                    else s.rect(cx - bar / 2, bottom - s.dp(2f), cx + bar / 2, bottom, faint(40), s.dp(1f))
                    s.target(i, RectF(i * column, 0f, (i + 1) * column, bottom + s.dp(20f)))
                }
                labelIndices(buckets.size, if (buckets.size > 12) 5 else 1).forEach { i ->
                    s.text(labels[i], i * column + column / 2, bottom + s.dp(15f), faint(140), s.sp(11f))
                }
                s.height = bottom + s.dp(20f)
            }
        }
        draw()
    }

    /** Trends, All time, How often and By weekday of the hours there each day, with the usual days */
    private fun hoursCards(place: PlaceMath.Place, days: Map<LocalDate, Social.Day>, stays: List<Pair<Long, Long>>) {
        val first = days.keys.minOrNull() ?: return
        val hours = PlaceMath.dailyHours(stays, zone, first, LocalDate.now(zone)).mapValues { it.value.toFloat() }
        val visits = stays.filter { it.second - it.first >= PlaceMath.MIN_VISIT_MS }
        val usual = PlaceMath.usualDays(visits, zone).joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
        dailyCards(DailySeries(hours, first, DailyUnit.HOURS, place.color), usual)
    }

    /**
     * Visits in the period chosen: usual arrival and leaving times, average stay and how many, then the
     * latest one, with Show more for the rest (newest first)
     */
    private fun visitsCard(stays: List<Pair<Long, Long>>) {
        val visits = stays.filter { it.second - it.first >= PlaceMath.MIN_VISIT_MS }
        if (visits.isEmpty()) return
        val list = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(top = 10.dpToPx())
        }
        periodCard(getString(R.string.places_visits_title), PERIODS, PlaceMath.dayOf(visits.first().first, zone), PeriodMode.MONTH) { card, shown ->
            if (list.parent == null) card.root.addView(list, card.root.indexOfChild(card.scene) + 1)
            val inPeriod = visits.filter { it.first in shown }
            val summary = PlaceMath.summary(inPeriod, zone)
            fun time(seconds: Int?) = seconds?.let { clock(LocalTime.ofSecondOfDay(it.toLong())) } ?: "–"
            tileGrid(card, listOf(
                time(summary.arrive) to getString(R.string.places_arrive),
                time(summary.leave) to getString(R.string.places_leave),
                (summary.averageMs?.let { duration(it) } ?: "–") to getString(R.string.places_average_stay),
                summary.count.toString() to getString(R.string.places_tile_visits),
            ))
            val newest = inPeriod.reversed()
            latestThenMore(card, newest.size) { n ->
                list.removeAllViews()
                newest.take(n).forEach { (start, end) ->
                    val from = Instant.ofEpochMilli(start).atZone(zone)
                    val to = Instant.ofEpochMilli(end).atZone(zone)
                    list.addView(row(dateText(from.toLocalDate()),
                        "${clock(from.toLocalTime())} – ${clock(to.toLocalTime())}" + (if (to.toLocalDate() != from.toLocalDate()) " (${dateText(to.toLocalDate())})" else ""),
                        duration(end - start)))
                }
            }
        }
    }

    /** [count] rows drawn by [draw] with how many to show: the first alone, then Show more adds [TOP_SHOWN] at a time (kept across redraws) */
    private fun latestThenMore(card: Card, count: Int, draw: (Int) -> Unit) {
        var shown = card.topShown ?: 1
        fun show() {
            draw(minOf(shown, count))
            card.showMore(count > shown) {
                shown += TOP_SHOWN
                card.topShown = shown
                show()
            }
        }
        show()
    }

    /** Figures in tiles two to a row, a value over its label in each */
    private fun tileGrid(card: Card, tiles: List<Pair<String, String>>) {
        card.draw { s ->
            val gap = s.dp(8f)
            val tile = s.dp(64f)
            val width = (s.width - gap) / 2
            tiles.forEachIndexed { i, (value, label) ->
                val x = (i % 2) * (width + gap)
                val top = (i / 2) * (tile + gap)
                s.rect(x, top, x + width, top + tile, faint(18), s.dp(14f))
                s.text(value, x + width / 2, top + s.dp(30f), ink, s.sp(17f), bold = true)
                s.text(label, x + width / 2, top + s.dp(50f), faint(150), s.sp(12f))
            }
            val rows = (tiles.size + 1) / 2
            s.height = rows * tile + (rows - 1) * gap
        }
    }

    /** A row: [icon] (a drawable), [title] over [detail], with [value] on the right */
    private fun row(title: String, detail: String?, value: String?, icon: android.graphics.drawable.Drawable? = null, onTap: (() -> Unit)? = null): View = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        updatePadding(top = 8.dpToPx(), bottom = 8.dpToPx())
        if (icon != null) addView(View(context).apply { background = icon },
            LinearLayout.LayoutParams(18.dpToPx(), 18.dpToPx()).apply { marginEnd = 10.dpToPx() })
        val text = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        text.addView(TextView(context, null, 0, R.style.TextSmall).apply {
            this.text = title
            textSize = Style.TEXT_BODY
            setTextColor(ink)
        })
        if (detail != null) text.addView(TextView(context, null, 0, R.style.TextSmall).apply {
            this.text = detail
            textSize = Style.TEXT_SMALL
            setTextColor(faint(140))
            updatePadding(top = 2.dpToPx())
        })
        addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (value != null) addView(TextView(context, null, 0, R.style.TextSmall).apply {
            this.text = value
            textSize = Style.TEXT_BODY
            setTextColor(faint(140))
        })
        if (onTap != null) {
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { onTap() }
        }
    }

    /** Average mood on days you went there against the other days tracked */
    private fun moodCard(days: Map<LocalDate, Social.Day>) {
        val data = MoodStore(requireContext()).load()
        fun mood(date: LocalDate) = data.days[date.toString()]?.face(MoodStore.MOOD)?.let { MoodStore.score(it).toFloat() }
        val (there, other) = days.entries.filter { (_, d) -> d.trackedMs >= 12 * 3_600_000L }
            .partition { (_, d) -> PlaceMath.wentTo(d.stretches.filter { it.place == placeId }.sumOf { it.ms }) }
        val moodThere = there.mapNotNull { mood(it.key) }
        val moodOther = other.mapNotNull { mood(it.key) }
        if (moodThere.size < 2 || moodOther.size < 2) return
        val card = Card(getString(R.string.places_mood_there))
        tiles(card, null, listOf(
            decimal(moodThere.average().toFloat()) to getString(R.string.places_days_there),
            decimal(moodOther.average().toFloat()) to getString(R.string.places_other_days),
        ))
    }

    /**
     * Purchases made while you were there, in the period chosen: the total, its average a day over the
     * days you were there, and the 3 newest, each opening its shop's page
     */
    private fun moneyCard(stays: List<Pair<Long, Long>>) {
        if (stays.isEmpty()) return
        val purchases = runCatching { Spending.purchases(requireContext()) }.getOrDefault(emptyList())
            .filter { p -> stays.any { p.time in it.first until it.second } }.sortedByDescending { it.time }
        if (purchases.isEmpty()) return
        val daysThere = PlaceMath.daysThere(stays, zone)
        val context = requireContext()
        val headline = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        periodCard(getString(R.string.places_money_here), PERIODS, PlaceMath.dayOf(stays.first().first, zone), PeriodMode.ALL) { card, shown ->
            if (headline.parent == null) {
                card.scene.visibility = View.GONE
                card.root.addView(headline, card.root.indexOfChild(card.scene))
                card.root.addView(list, card.root.indexOfChild(card.scene) + 1)
            }
            val inPeriod = purchases.filter { it.time in shown }
            val total = inPeriod.sumOf { it.cents }
            headline.removeAllViews()
            headline.addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = money(total)
                textSize = Style.TEXT_FIGURE
                setTextColor(ink)
                gravity = Gravity.CENTER_HORIZONTAL
                includeFontPadding = false
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            headline.addView(card.textView(Style.TEXT_SMALL, 150).apply {
                text = if (inPeriod.isEmpty()) getString(R.string.places_no_purchases)
                else getString(R.string.places_avg_a_day, money(PlaceMath.perDay(total, daysThere.count { it in shown })))
                gravity = Gravity.CENTER_HORIZONTAL
                updatePadding(top = 4.dpToPx(), bottom = 8.dpToPx())
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            list.removeAllViews()
            inPeriod.take(RECENT_PURCHASES).forEach { p ->
                val open: (() -> Unit)? = if (p.manual) null else ({ openPage(R.id.shopPageFragment, ShopPageFragment.args(p.brand)) })
                list.addView(row(p.merchant, dateText(p.date) + " · " + clock(Instant.ofEpochMilli(p.time).atZone(zone).toLocalTime()), money(p.cents),
                    PlaceIcons.drawable(ItemIcons.icon(requireContext(), ItemIcons.Kind.SHOP, p.brand), moneyGoldColor, 18.dpToPx()), open))
            }
        }
    }

    /** A small map of it, opening the full map; and Google Maps */
    private fun mapCard(place: PlaceMath.Place) {
        val context = requireContext()
        val (lat, lon) = Places.whereIs(context, place) ?: return
        val card = Card(getString(R.string.places_map))
        val map = JMap.create(context, lat, lon, 15.0, interactive = false).also { this.map = it }
        map.bind(viewLifecycleOwner)
        if (place.hasLocation) map.range(lat, lon, place.range, place.color)
        map.pin(lat, lon, place.color, place.name)
        map.fit(map.everything(), 24)
        map.view.setOnClickListener { showPlaceOnMap(place) }
        card.addMap(map, 180)
        card.chipRow(listOf(getString(R.string.places_open_map) to place.color, getString(R.string.open_in_google_maps) to faint(160)), null) { i ->
            if (i == 0) showPlaceOnMap(place) else JMap.openInGoogleMaps(context, lat, lon, place.name)
        }
    }

    /** Its name, icon, colour, range, Wi-Fi, home or work, and remove */
    private fun editCard(place: PlaceMath.Place) {
        val context = requireContext()
        val card = Card(getString(R.string.edit))
        card.scene.visibility = View.GONE
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        card.root.addView(list, card.root.indexOfChild(card.scene) + 1)
        fun save(changed: PlaceMath.Place) {
            Places.update(context, changed)
            rebuild()
        }
        list.addView(row(getString(R.string.places_name), null, place.name) {
            askPlaceName(getString(R.string.rename), place.name) { save(place.copy(name = it)) }
        })
        list.addView(row(getString(R.string.places_icon), null, null) { pickPlaceIcon(place) { save(place.copy(icon = it)) } }.apply {
            (this as LinearLayout).addView(View(context).apply { background = PlaceIcons.drawable(place.icon, place.color, 22.dpToPx()) },
                LinearLayout.LayoutParams(22.dpToPx(), 22.dpToPx()))
        })
        list.addView(row(getString(R.string.places_color), null, getString(R.string.places_shuffle)) {
            Places.shuffleColor(context, place.id)
            rebuild()
        }.apply {
            (this as LinearLayout).addView(View(context).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(place.color)
                }
            }, 1, LinearLayout.LayoutParams(14.dpToPx(), 14.dpToPx()).apply { marginEnd = 10.dpToPx() })
        })
        list.addView(row(getString(R.string.places_range), null,
            if (place.hasLocation) getString(R.string.places_metres, place.range.roundToInt()) else getString(R.string.places_set_on_map)) {
            PlaceMapFragment.openFor(this, place)
        })
        // Wi-Fi: each network, tapped to take it off, then one to add
        place.ssids.sorted().forEach { ssid ->
            list.addView(row(getString(R.string.places_wifi), ssid, getString(R.string.remove)) {
                placeChange(place.id) { save(place.copy(ssids = place.ssids - ssid)) }
            })
        }
        list.addView(row(getString(R.string.places_add_network), null, null) {
            pickNetwork(Places.all(context).flatMap { it.ssids }.toSet()) { ssid -> save(place.copy(ssids = place.ssids + ssid)) }
        })
        // Home, work or neither
        val kinds = listOf(null, PlaceMath.Tag.HOME, PlaceMath.Tag.WORK)
        val kindRow = row(getString(R.string.places_kind), null, null) as LinearLayout
        kinds.forEachIndexed { i, tag ->
            kindRow.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = getString(listOf(R.string.places_kind_other, R.string.places_kind_home, R.string.work)[i])
                textSize = Style.TEXT_SMALL
                setTextColor(faint(if (tag == place.tag) 255 else 120))
                if (tag == place.tag) setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(10.dpToPx(), 6.dpToPx(), if (i == kinds.lastIndex) 0 else 2.dpToPx(), 6.dpToPx())
                setOnClickListener {
                    if (tag == place.tag) return@setOnClickListener
                    placeChange(place.id) {
                        save(place.copy(tag = tag))
                        if (tag == PlaceMath.Tag.WORK) runCatching { Social.refresh(context) }
                    }
                }
            })
        }
        list.addView(kindRow)
        list.addView(row(getString(R.string.places_remove), null, null) {
            removePlace(place) { if (isAdded) findNavController().popBackStack() }
        }.apply {
            ((this as LinearLayout).getChildAt(0) as LinearLayout).getChildAt(0).let { (it as TextView).setTextColor(Style.WARNING) }
        })
    }
}
