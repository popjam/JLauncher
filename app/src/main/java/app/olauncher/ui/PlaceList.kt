package app.olauncher.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.lifecycle.LifecycleOwner
import app.olauncher.R
import app.olauncher.assistant.AssistantCards
import app.olauncher.data.MoodStore
import app.olauncher.helper.DayMapMath
import app.olauncher.helper.Formats
import app.olauncher.helper.MapMath
import app.olauncher.helper.PlaceMath
import app.olauncher.helper.Places
import app.olauncher.helper.Social
import app.olauncher.helper.dpToPx
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.WeakHashMap

private val maps = WeakHashMap<ListPageFragment, Pair<LifecycleOwner, JMap>>()

private const val MAP_DP = 170
private const val TRACKED_MS = 12 * 3_600_000L

internal fun mapPart(draw: (ListPageFragment, JMap) -> Unit, lat: Double, lon: Double, zoom: Double) = RowPart.Custom { page ->
    val owner = page.viewLifecycleOwner
    val map = maps[page]?.takeIf { it.first === owner }?.second ?: JMap.create(page.requireContext(), lat, lon, zoom, interactive = false).also {
        it.bind(owner)
        draw(page, it)
        maps[page] = owner to it
    }
    (map.view.parent as? ViewGroup)?.removeView(map.view)
    FrameLayout(page.requireContext()).apply {
        setPadding(16.dpToPx(), 4.dpToPx(), 16.dpToPx(), 12.dpToPx())
        clipToPadding = true
        addView(map.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, MAP_DP.dpToPx()))
    }
}

private fun moodRow(context: Context, key: String, with: List<LocalDate>, without: List<LocalDate>, there: Int, other: Int): DataRow? {
    val data = MoodStore(context).load()
    fun mood(date: LocalDate) = data.days[date.toString()]?.face(MoodStore.MOOD)?.let { MoodStore.score(it).toFloat() }
    val a = with.mapNotNull { mood(it) }
    val b = without.mapNotNull { mood(it) }
    if (a.size < 2 || b.size < 2) return null
    val first = Formats.decimal(a.average().toFloat())
    return DataRow(key, key, StatIcons.MOOD, null, first, page = RowPage {
        RowContent(RowPart.Rows(listOf(
            DataRow("with", context.getString(there), StatIcons.MOOD, null, first),
            DataRow("without", context.getString(other), StatIcons.MOOD, null, Formats.decimal(b.average().toFloat())),
        )))
    })
}

internal object PlaceList {

    const val SOURCE = "place"
    private const val ARRANGE = "page.place"

    private fun idOf(key: String) = key.toIntOrNull() ?: -1

    fun source() = DataLists.Source(
        title = { context, key -> Places.place(context, idOf(key))?.name.orEmpty() },
        icon = { _, _ -> ListIcons.PIN },
        iconColor = { context, key -> Places.place(context, idOf(key))?.color },
        parent = { f, _ -> Routes.list(f, ListPages.PLACES) },
        settings = { f, key -> Routes.itemSettings(f, SettingsFragment.PLACES, key) },
        arrangeName = { ARRANGE },
        searchable = { false },
        host = { context, key -> NavRoute(R.id.placePageFragment, PlacePageFragment.args(idOf(key)), Places.place(context, idOf(key))?.name.orEmpty()) },
        gone = { context, key -> Places.place(context, idOf(key)) == null },
        load = { context, key -> rows(context, idOf(key)) },
    )

    private fun rows(context: Context, id: Int): List<DataRow> {
        val place = Places.place(context, id) ?: return emptyList()
        val zone = ZoneId.systemDefault()
        val days = Social.days(context)
        val stays = PlaceMath.joinStays(days.values.flatMap { d -> d.stretches.filter { it.place == id }.map { it.start to it.end } })
        val visits = stays.filter { it.second - it.first >= PlaceMath.MIN_VISIT_MS }
        val rows = mutableListOf<DataRow>()
        fun at(date: LocalDate) = days[date]?.stretches?.filter { it.place == id }?.sumOf { it.ms } ?: 0L
        val first = days.keys.minOrNull()
        if (first != null) {
            val hours = PlaceMath.dailyHours(stays, zone, first, LocalDate.now(zone)).mapValues { it.value.toFloat() }
            val name = context.getString(R.string.places_time_there)
            val week = app.olauncher.helper.Week.start(LocalDate.now())
            val now = days.keys.filter { it >= week }.sumOf { at(it) }
            val series = DailySeries(hours, first, DailyUnit.HOURS, place.color)
            rows += DataRow(name, name, StatIcons.SCREEN, place.color, Formats.duration(now), page = RowPage {
                RowContent(RowPart.Bars(values = hours, color = place.color, name = name, icon = ListIcons.PIN,
                    text = { series.full(it) }, axis = { series.short(it) }, total = true))
            })
            val usual = PlaceMath.usualDays(visits, zone).joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
            rows += seriesRows(context, series, usual)
        }
        if (visits.isNotEmpty()) {
            rows += visitsRow(context, place, visits, zone)
            val last = Instant.ofEpochMilli(visits.last().first).atZone(zone).toLocalDate()
            val name = context.getString(R.string.places_last_visit)
            rows += DataRow(name, name, DayIcons.CALENDAR, place.color, Formats.date(last, LocalDate.now()), open = NavRoute(R.id.dayFragment, DayFragment.args(last)))
        }
        val (there, other) = days.entries.filter { it.value.trackedMs >= TRACKED_MS }.partition { PlaceMath.wentTo(at(it.key)) }
        moodRow(context, context.getString(R.string.places_mood_there), there.map { it.key }, other.map { it.key },
            R.string.things_days_there, R.string.things_other_days)?.let { rows += it }
        moneyRow(context, id, stays)?.let { rows += it }
        val spot = Places.whereIs(context, place)
        if (spot != null) {
            val name = context.getString(R.string.open_in_google_maps)
            rows += DataRow(name, name, ListIcons.PIN, place.color, onTap = { f -> JMap.openInGoogleMaps(f.requireContext(), spot.first, spot.second, place.name) })
        }
        AssistantCards.seen(context, ARRANGE, rows.map { it.key })
        if (spot == null) return rows
        val (lat, lon) = spot
        val map = mapPart({ page, map ->
            map.places(page.requireContext())
            if (place.hasLocation && map.bubbles.none { it.id == place.id }) map.range(lat, lon, place.range, place.color)
            map.pin(lat, lon, place.color, place.name)
            map.holdOpensPlaces(page)
            map.fit(MapMath.edges(DayMapMath.Bubble(place.id, lat, lon, if (place.hasLocation) place.range else 0.0)), 24)
            map.view.setOnClickListener { page.showPlaceOnMap(place) }
        }, lat, lon, 15.0)
        return listOf(DataRow("map", "", part = map)) + rows
    }

    private fun visitsRow(context: Context, place: PlaceMath.Place, visits: List<Pair<Long, Long>>, zone: ZoneId): DataRow {
        val name = context.getString(R.string.places_visits_title)
        return DataRow(name, name, StatIcons.STEPS, place.color, Formats.count(visits.size), page = RowPage { c ->
            val summary = PlaceMath.summary(visits, zone)
            fun time(seconds: Int?) = seconds?.let { Formats.time(c, LocalTime.ofSecondOfDay(it.toLong())) } ?: "–"
            fun fact(label: Int, value: String, open: NavRoute? = null) = DataRow(c.getString(label), c.getString(label), ListIcons.PIN, place.color, value, open = open)
            val format = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
            val recent = visits.takeLast(3).reversed().map { (start, end) ->
                val from = Instant.ofEpochMilli(start).atZone(zone)
                DataRow("$start", from.format(format) + " · " + Formats.time(c, from.toLocalTime()), DayIcons.CALENDAR, place.color, Formats.duration(end - start),
                    open = NavRoute(R.id.dayFragment, DayFragment.args(from.toLocalDate())))
            }
            val all = DataRow("all", c.getString(R.string.lists_all), StatIcons.STEPS, place.color, Formats.count(visits.size),
                open = DataLists.route(c, PlaceLists.VISITS, PlaceLists.key(place.id, 0L, Long.MAX_VALUE)))
            RowContent(RowPart.Rows(listOf(
                fact(R.string.things_usually_arrive, time(summary.arrive)),
                fact(R.string.things_usually_leave, time(summary.leave)),
                fact(R.string.places_avg_stay, summary.averageMs?.let { Formats.duration(it) } ?: "–"),
            ) + recent + all))
        })
    }

    private fun moneyRow(context: Context, id: Int, stays: List<Pair<Long, Long>>): DataRow? {
        if (stays.isEmpty()) return null
        val purchases = PlaceLists.purchasesThere(context, stays)
        if (purchases.isEmpty()) return null
        val name = context.getString(R.string.places_money_here)
        return DataRow(name, name, StatIcons.MONEY, moneyGoldColor, Formats.money(purchases.sumOf { it.cents }), page = RowPage {
            RowContent(spendBars(purchases, name, moneyGoldColor, MoneyHere(), context) { shown ->
                if (shown.isEmpty()) emptyList()
                else listOf(DataRow("all", context.getString(R.string.purchases), StatIcons.MONEY, moneyGoldColor, Formats.count(shown.size),
                    open = DataLists.route(context, PlaceLists.PURCHASES, PlaceLists.key(id, 0L, Long.MAX_VALUE))))
            })
        })
    }
}

internal object SuggestedPlaceList {

    const val SOURCE = "place.suggestion"

    fun source() = DataLists.Source(
        title = { context, key -> SuggestedPlaces.find(context, key)?.let { SuggestedPlaces.name(context, it) } ?: context.getString(R.string.places_suggested_single) },
        icon = { _, _ -> ListIcons.PIN },
        iconColor = { _, _ -> SuggestedPlaces.COLOR },
        parent = { f, _ -> DataLists.route(f.requireContext(), SuggestedPlaces.SOURCE) },
        settings = { f, _ -> Routes.settings(f, SettingsFragment.PLACES) },
        searchable = { false },
        host = { _, key -> NavRoute(R.id.suggestedPlaceFragment, SuggestedPlacePageFragment.args(key)) },
        gone = { context, key -> SuggestedPlaces.find(context, key) == null },
        load = { context, key -> rows(context, key) },
    )

    private fun rows(context: Context, key: String): List<DataRow> {
        val s = SuggestedPlaces.find(context, key) ?: return emptyList()
        SuggestedPlaces.name(context, s, lookUp = true)
        val color = SuggestedPlaces.COLOR
        val spot = DayMapMath.Bubble(-1, s.lat, s.lon, PlaceMath.DEFAULT_RANGE_M)
        val map = mapPart({ page, map ->
            val title = SuggestedPlaces.name(page.requireContext(), s)
            map.places(page.requireContext())
            map.range(s.lat, s.lon, spot.metres, color)
            map.pin(s.lat, s.lon, color, title)
            map.fit(MapMath.fitPoints(MapMath.edges(spot), map.bubbles), 24)
            map.holdOpensPlaces(page)
            map.view.setOnClickListener {
                MapFragment.open(page, title, MapShapes(
                    pins = listOf(MapShapes.Pin(s.lat, s.lon, color, title)),
                    circles = listOf(MapShapes.Circle(s.lat, s.lon, spot.metres, color))))
            }
        }, s.lat, s.lon, 16.0)
        val last = Instant.ofEpochMilli(s.last).atZone(ZoneId.systemDefault())
        fun fact(label: Int, value: String) = DataRow(context.getString(label), context.getString(label), ListIcons.PIN, color, value)
        return listOf(
            DataRow("map", "", part = map),
            fact(R.string.places_visits_title, Formats.count(s.visits)),
            fact(R.string.places_last_visit, Formats.date(last.toLocalDate(), LocalDate.now()) + " · " + Formats.time(context, last.toLocalTime())),
            fact(R.string.places_avg_stay, Formats.duration(s.ms / maxOf(1, s.visits))),
            DataRow("make", context.getString(R.string.places_make), ADD_ICON, color, onTap = { f -> SuggestedPlaces.make(f, s) }),
            DataRow("clear", context.getString(R.string.clear), StatIcons.CROSS, color, onTap = { f ->
                Places.dismiss(f.requireContext(), s)
                androidx.navigation.fragment.NavHostFragment.findNavController(f).popBackStack()
            }),
        )
    }
}
