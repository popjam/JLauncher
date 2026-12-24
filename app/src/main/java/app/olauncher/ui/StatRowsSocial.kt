package app.olauncher.ui

import android.Manifest
import android.os.Build
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.Formats
import app.olauncher.helper.MapMath
import app.olauncher.helper.PlaceList
import app.olauncher.helper.PlaceMath
import app.olauncher.helper.Places
import app.olauncher.helper.RouteMath
import app.olauncher.helper.Social
import app.olauncher.helper.StatRanks
import app.olauncher.helper.StayIn
import app.olauncher.helper.dpToPx
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

private const val HOUR = 3_600_000L
private const val ROUTE_DAYS = 7L
private const val ROUTE_POINTS = 20_000

private fun StatFigures.length(ms: Long) = Formats.duration(ms)

private fun StatFigures.placeName(place: Int, places: Map<Int, PlaceMath.Place>) = when (place) {
    Social.UNKNOWN -> text(R.string.social_unknown_place)
    Social.OUT -> text(if (places.isEmpty()) R.string.social_out_place else R.string.social_elsewhere)
    else -> places[place]?.name ?: text(R.string.social_out_place)
}

private fun StatFigures.placeRow(key: String, place: PlaceMath.Place, value: String) =
    DataRow(key, place.name, place.icon, place.color, value, placeIcon = true, open = NavRoute(R.id.placePageFragment, PlacePageFragment.args(place.id), place.name))

private fun openPlaces(page: Fragment) {
    Routes.list(page, ListPages.PLACES)?.let { Nav.open(page, it) }
}

private fun pickNight(page: Fragment, date: LocalDate, now: Int?) {
    val context = page.context ?: return
    val places = Places.all(context)
    val names = places.map { it.name } + context.getString(R.string.places_night_none) + context.getString(R.string.places_night_tracked)
    Sheet(context)
        .setTitle(context.getString(R.string.places_night_of, date.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.getDefault()))))
        .setSingleChoiceItems(names.toTypedArray(), places.indexOfFirst { it.id == now }) { dialog, which ->
            Places.setNight(context, date, when (which) {
                places.size -> Places.NOWHERE
                places.size + 1 -> null
                else -> places[which].id
            })
            dialog.dismiss()
            if (page.view != null) (page as? ListPageFragment)?.rebuild()
        }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

private fun locationStatus(f: StatFigures): DataRow? {
    if (!Social.hasLocation(f.context) || Social.hasBackgroundLocation(f.context)) return null
    return ListRows.status(f.text(R.string.social_need_always), StatIcons.WARNING, f.text(R.string.tracking_fix), { page ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) page.ask(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    }, Style.WARNING)
}

internal fun socialRows(f: StatFigures): List<DataRow> {
    val context = f.context
    val days = Social.days(context)
    val places = Places.all(context).associateBy { it.id }
    val icon = StatIcons.SOCIAL
    val today = LocalDate.now()
    val zone = ZoneId.systemDefault()
    val location = Social.hasLocation(context)
    val askLocation: (Fragment) -> Unit = { page -> (page as? DataListPageFragment)?.ask(Manifest.permission.ACCESS_FINE_LOCATION) }
    val noDays = f.text(if (location) R.string.lists_stats_no_days else R.string.lists_needs_access)
    val fix = askLocation.takeUnless { location }
    val firstMs = Social.firstChange(context)
    val sig = days.map { (date, day) -> Triple(date, day.outMs, day.mainHome) }
    val outHours = days.mapValues { it.value.outMs / HOUR.toFloat() }
    fun hours(value: Float) = f.length((value * HOUR).toLong())
    fun open(date: LocalDate) = NavRoute(R.id.dayFragment, DayFragment.args(date))
    fun dayLine(date: LocalDate, day: Social.Day) = listOfNotNull(
        day.outings.firstOrNull()?.let { f.text(R.string.social_left_at, Formats.time(context, it.startTime.toLocalTime())) },
        f.text(R.string.social_out, f.length(day.outMs)),
    ).joinToString(" · ")
    fun dayRow(date: LocalDate, day: Social.Day) = DataRow("day$date", f.shortDate(date), icon, f.stat.themeColor, dayLine(date, day), open = open(date))

    fun usual(until: LocalDate): List<DataRow> {
        val recent = days.filterKeys { it > until.minusDays(StatPageFragment.SOCIAL_DAYS.toLong()) && it < until }.values
        if (recent.size < 2) return emptyList()
        val firstOut = recent.mapNotNull { d -> d.outings.firstOrNull()?.let { ChronoUnit.MINUTES.between(it.startTime.toLocalDate().atStartOfDay(), it.startTime) } }
        return listOfNotNull(
            f.line("usualOut", f.text(R.string.lists_stats_usual_out), f.length(recent.map { it.outMs }.average().toLong()), icon),
            f.line("usualIn", f.text(R.string.social_stayed_in), Formats.count(recent.count { it.stayedIn }), StatIcons.SLEEP),
            firstOut.takeIf { it.isNotEmpty() }?.let { f.line("firstOut", f.text(R.string.lists_stats_first_out), Formats.time(context, LocalTime.MIDNIGHT.plusMinutes(it.average().toLong())), FolderIcons.CLOCK) },
        )
    }

    val now = if (days.isEmpty()) f.missingRow(R.string.social_today, icon, noDays, fix)
    else f.barsRow(R.string.social_today, icon, f.length(days[today]?.outMs ?: 0L), outHours, ::hours, same = sig,
        dayRows = { date -> days[date]?.let { listOf(dayRow(date, it)) }.orEmpty() },
        rows = { usual(today) })

    val nights = Places.nights(context)
    fun stayed(date: LocalDate): Int? = if (date in nights) nights.getValue(date).takeIf { it != Places.NOWHERE } else nightPlace(days, date)
    val month = (0L until StatPageFragment.SOCIAL_DAYS.toLong().coerceAtLeast(30L)).map { today.minusDays(it) }.filter { it in days || it in nights }
    val homes = if (!location) f.missingRow(R.string.social_stayed_at, StatIcons.SLEEP, f.text(R.string.lists_needs_access), askLocation)
    else if (month.isEmpty()) f.missingRow(R.string.social_stayed_at, StatIcons.SLEEP, f.text(R.string.lists_stats_no_nights))
    else {
        val last = stayed(today.minusDays(1))?.let { places[it] }
        f.pageRow(R.string.social_stayed_at, StatIcons.SLEEP, last?.name, month.map { it to stayed(it) }) {
            val found = month.associateWith(::stayed)
            val mood = f.stats.firstOrNull { it.id == MoodStore.MOOD }
            val summary = found.values.filterNotNull().groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.mapNotNull { (id, count) ->
                val place = places[id] ?: return@mapNotNull null
                val average = mood?.let { m -> found.filterValues { it == id }.keys.mapNotNull { f.valueOf(m, it) }.takeIf { it.size >= 2 }?.average()?.toFloat() }
                f.placeRow("place$id", place, listOfNotNull(context.resources.getQuantityString(R.plurals.places_nights, count, count),
                    average?.let { f.text(R.string.music_mood, Formats.decimal(it)) }).joinToString(" · "))
            }
            val each = month.map { date ->
                val place = found[date]?.let { places[it] }
                DataRow("night$date", f.shortDate(date), place?.icon ?: StatIcons.SLEEP, place?.color ?: f.stat.themeColor,
                    place?.name ?: f.text(R.string.social_not_set), placeIcon = place != null, onTap = { page -> pickNight(page, date, found[date]) })
            }
            listOf(RowPart.Rows(summary + each))
        }
    }

    val split = if (firstMs == null) f.missingRow(R.string.social_time_split, FolderIcons.CHART, noDays, fix) else {
        val known = places.keys.toList() + Social.OUT + Social.UNKNOWN
        fun totals(shown: List<LocalDate>): List<Pair<Int, Long>> {
            val start = maxOf(shown.min().atStartOfDay(zone).toInstant().toEpochMilli(), firstMs)
            val end = minOf(shown.max().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), System.currentTimeMillis())
            val sums = known.associateWith { 0L }.toMutableMap()
            days.values.forEach { day ->
                day.stretches.forEach { stretch ->
                    val ms = minOf(stretch.end, end) - maxOf(stretch.start, start)
                    if (ms > 0 && stretch.place in sums) sums[stretch.place] = sums.getValue(stretch.place) + ms
                }
            }
            sums[Social.UNKNOWN] = maxOf(0L, end - start - (sums.values.sum() - sums.getValue(Social.UNKNOWN)))
            return sums.entries.filter { it.value > 0 }.map { it.key to it.value }.sortedByDescending { it.second }
        }
        val since = Instant.ofEpochMilli(firstMs).atZone(zone).toLocalDate()
        val week = totals((0L until 7L).map { today.minusDays(it) }.filter { it >= since }.ifEmpty { listOf(today) })
        f.barsRow(R.string.social_time_split, FolderIcons.CHART, week.firstOrNull()?.let { f.placeName(it.first, places) }, outHours, ::hours, same = sig,
            rows = { shown ->
                val found = totals(shown.ifEmpty { listOf(today) })
                val all = found.sumOf { it.second }.coerceAtLeast(1L)
                ListRows.ranked(found.map { (id, ms) ->
                    val value = f.length(ms) + " · " + Formats.percent(ms * 100f / all)
                    places[id]?.let { f.placeRow("place$id", it, value) }
                        ?: DataRow("place$id", f.placeName(id, places), StatIcons.HOME, f.stat.themeColor, value)
                }, found.map { it.second.toFloat() })
            })
    }

    val last = places.values.associate { p ->
        p.id to PlaceList.lastVisit(days.values.flatMap { d -> d.stretches.filter { it.place == p.id }.map { it.start to it.end } })
    }
    fun ago(ms: Long?) = ms?.let { Formats.date(Instant.ofEpochMilli(it).atZone(zone).toLocalDate(), today) } ?: f.text(R.string.places_not_visited)
    val spots = if (!location) f.missingRow(R.string.places_title_short, StatIcons.HOME, f.text(R.string.lists_needs_access), askLocation) else {
        val suggestions = if (Places.enabled(context)) Places.suggestions(context) else emptyList()
        f.pageRow(R.string.places_title_short, StatIcons.HOME, Formats.count(places.size), listOf(places.values.map { it.name to last[it.id] }, suggestions.size)) {
            val add = DataRow("add", f.text(R.string.places_add), ADD_ICON, f.stat.themeColor, onTap = { page ->
                page.addPlace { if (page.view != null) (page as? ListPageFragment)?.rebuild() }
            })
            val all = DataRow("all", f.text(R.string.social_places), StatIcons.HOME, f.stat.themeColor, onTap = ::openPlaces)
            val ordered = PlaceList.byRecent(places.values.toList(), { last[it.id] }, { it.name }).map { f.placeRow("place${it.id}", it, ago(last[it.id])) }
            val suggested = suggestions.map { s ->
                DataRow("spot${s.lat},${s.lon}", SuggestedPlaces.name(context, s), StatIcons.BULB, f.stat.themeColor,
                    context.resources.getQuantityString(R.plurals.places_visits, s.visits, s.visits) + " · " + f.length(s.ms), open = SuggestedPlaces.route(s))
            }
            listOf(RowPart.Rows(listOf(add) + ordered + suggested + all))
        }
    }

    val timeline = if (days.isEmpty()) f.missingRow(R.string.social_when_out, FolderIcons.CLOCK, noDays, fix) else {
        val shown = days.keys.sortedDescending().take(StatPageFragment.SOCIAL_DAYS)
        f.pageRow(R.string.social_when_out, FolderIcons.CLOCK, days[today]?.outings?.firstOrNull()?.let { Formats.time(context, it.startTime.toLocalTime()) }, sig) {
            listOf(RowPart.Rows(shown.map { dayRow(it, days.getValue(it)) }))
        }
    }

    val past = days.keys.filter { it < today }
    val stayIn = if (past.size < 3) f.missingRow(R.string.social_staying_in, StatIcons.SLEEP, f.text(R.string.lists_after_days, 3)) else {
        fun run(dates: List<LocalDate>, want: Boolean) = StayIn.longestRun(dates, want) { days[it]?.stayedIn }
        fun dayCount(n: Int) = context.resources.getQuantityString(R.plurals.day_count, n, n)
        val calendar = past.associateWith { date -> RowPart.Day(Style.Palette.BLUE, hollow = days[date]?.stayedIn != true) }
        val thisMonth = past.count { YearMonth.from(it) == YearMonth.now() && days[it]?.stayedIn == true }
        f.calendarRow(R.string.social_staying_in, StatIcons.SLEEP, context.getString(R.string.lists_days_short, thisMonth), calendar,
            dayText = { date -> days[date]?.let { f.text(if (it.stayedIn) R.string.social_stayed_in else R.string.social_went_out) } },
            totals = { month ->
                val dates = generateSequence(month.atDay(1)) { it.plusDays(1) }.takeWhile { it <= month.atEndOfMonth() && it < today }.toList()
                listOf(
                    f.line("in", f.text(R.string.social_longest_in), dayCount(run(dates, true)), StatIcons.SLEEP),
                    f.line("out", f.text(R.string.social_longest_out), dayCount(run(dates, false)), StatIcons.SOCIAL),
                )
            })
    }

    val routes = routesRow(f)

    val mood = f.moodByRow(R.string.social_and_mood, days.keys, listOf(
        listOf(R.string.social_under_1, R.string.social_1_3, R.string.social_3_6, R.string.social_6_plus).map { f.text(it) } to { date: LocalDate ->
            days[date]?.let { day -> (day.outMs / HOUR.toDouble()).let { if (it < 1) 0 else if (it < 3) 1 else if (it < 6) 2 else 3 } }
        }))

    return listOfNotNull(locationStatus(f), now, homes, split, spots, timeline, stayIn, routes, mood, f.dailyRow())
}

private fun routesRow(f: StatFigures): DataRow {
    val context = f.context
    val title = R.string.routes
    val zone = ZoneId.systemDefault()
    val recording = app.olauncher.helper.Routes.recording(context)
    val byDay = RouteMath.byDay(app.olauncher.helper.Routes.fixes(context), zone).mapValues { RouteMath.route(it.value) }.filterValues { it.isNotEmpty() }
    if (byDay.isEmpty() && !recording) return f.missingRow(title, StatIcons.STEPS, f.text(R.string.routes_record)) { page ->
        page.context?.let { app.olauncher.helper.Routes.setRecording(it, true) }
        (page as? DataListPageFragment)?.reload()
    }
    val start = LocalDate.now().minusDays(ROUTE_DAYS - 1)
    val count = byDay.keys.count { it >= start }
    return f.pageRow(title, StatIcons.STEPS, context.getString(R.string.lists_days_short, count), byDay.mapValues { it.value.size }) {
        listOf(RowPart.Custom { page -> routesMap(page, f, byDay, start) })
    }
}

private fun routesMap(page: ListPageFragment, f: StatFigures, byDay: Map<LocalDate, List<Pair<Double, Double>>>, start: LocalDate): android.view.View {
    val context = page.requireContext()
    val colors = listOf(Style.Palette.BLUE, Style.Palette.CORAL, Style.Palette.LIME, Style.Palette.PURPLE, Style.Palette.AMBER, Style.Palette.CYAN)
    val showing = MapMath.routesIn(byDay, start, LocalDate.now().plusDays(1), ROUTE_POINTS)
    val lines = showing.mapIndexed { rank, (date, points) ->
        MapShapes.Line(points, ColorUtils.setAlphaComponent(RouteMath.colorOf(date, colors), RouteMath.fade(rank, showing.size)))
    }
    val map = JMap.create(context, interactive = false).bind(page.viewLifecycleOwner)
    map.places(context)
    lines.forEach { map.line(it.points, it.color, 3f) }
    map.view.setOnClickListener { if (lines.isNotEmpty()) MapFragment.open(page, f.text(R.string.routes), MapShapes(lines = lines)) }
    map.fit(MapMath.fitPoints(lines.flatMap { it.points }, map.bubbles).ifEmpty { byDay.values.lastOrNull().orEmpty() }, 24)
    return LinearLayout(context).apply {
        setPadding(20.dpToPx(), 12.dpToPx(), 20.dpToPx(), 12.dpToPx())
        addView(map.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 280.dpToPx()))
    }
}
