package app.olauncher.ui

import android.Manifest
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.Arrangement
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.PlaceList
import app.olauncher.helper.PlaceMath
import app.olauncher.helper.Places
import app.olauncher.helper.Social
import app.olauncher.helper.dpToPx
import app.olauncher.ui.CardPageFragment.Card
import app.olauncher.ui.StatPageFragment.Companion.SLEEP_MIN_NIGHTS
import app.olauncher.ui.StatPageFragment.Companion.SOCIAL_DAYS
import app.olauncher.ui.StatPageFragment.Companion.SOCIAL_LONG_DAYS
import app.olauncher.ui.StatPageFragment.Companion.WORK_TREND_WEEKS
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

// Social and Work: time out, your places (by Wi-Fi or where they are), where the nights and the time went, as cards on [StatPageFragment]

/** What the Social cards were drawn with, so they're redrawn on coming back from a permission */
internal fun StatPageFragment.socialState(): String {
    val context = requireContext()
    return listOf(Social.hasLocation(context), Social.hasBackgroundLocation(context), Places.all(context).map { it.id to it.ssids }).toString()
}

/** A place's name, or out or unknown */
internal fun StatPageFragment.homeName(place: Int) = when (place) {
    Social.UNKNOWN -> getString(R.string.social_unknown_place)
    Social.OUT -> getString(R.string.social_out_place)
    else -> Places.place(requireContext(), place)?.name ?: getString(R.string.social_out_place)
}

/** A place's colour: its own, out (the stat's) or unknown */
internal fun StatPageFragment.placeColor(place: Int) = when (place) {
    Social.OUT -> stat.color
    Social.UNKNOWN -> faint(70)
    else -> Places.place(requireContext(), place)?.color ?: stat.color
}

internal fun StatPageFragment.socialDayText(date: LocalDate, day: Social.Day) = listOfNotNull(
    dateText(date),
    getString(R.string.social_out, duration(day.outMs)),
    day.outings.takeIf { it.isNotEmpty() }?.let { o -> getString(R.string.social_left_at, o.joinToString(", ") { clock(it.startTime.toLocalTime()) }) },
    day.mainHome?.let { getString(R.string.social_at, homeName(it)) },
).joinToString(" · ")

/** When Social started tracking, as a date */
private fun StatPageFragment.socialFirst(): LocalDate? =
    Social.firstChange(requireContext())?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }

/** A key entry that opens its place's page when held */
private fun StatPageFragment.placeKeyItem(card: Card, place: Int, color: Int, text: String, onTap: (() -> Unit)? = null) {
    card.keyItem(color, text)
    val item = card.key.getChildAt(card.key.childCount - 1)
    if (place >= 0) item.setOnLongClickListener {
        it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        openPlace(place)
        true
    }
    if (onTap != null) item.setOnClickListener { onTap() }
}

/** A fresh list under a card's drawing, emptied each time it's asked for again */
private fun Card.body(): LinearLayout {
    (root.findViewWithTag<View>(BODY_TAG) as? LinearLayout)?.let {
        it.removeAllViews()
        return it
    }
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        tag = BODY_TAG
        root.addView(this, root.indexOfChild(scene) + 1)
    }
}

/** A headline that replaces the one before it */
private fun Card.headlineAgain(figure: String, caption: String) {
    root.findViewWithTag<View>(HEADLINE_TAG)?.let { root.removeView(it) }
    headline(figure, caption)
    root.getChildAt(root.indexOfChild(scene) - 1).tag = HEADLINE_TAG
}

private const val BODY_TAG = "socialBody"
private const val HEADLINE_TAG = "socialHeadline"

/** A place's row: its icon (tap to change it), name and [detail]; [onTap] for the rest of the row, and held opens its page */
private fun StatPageFragment.placeRow(card: Card, place: PlaceMath.Place, detail: String, onTap: () -> Unit): View {
    val context = requireContext()
    return LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        updatePadding(top = 6.dpToPx(), bottom = 6.dpToPx())
        setBackgroundResource(android.R.drawable.list_selector_background)
        addView(android.widget.FrameLayout(context).apply {
            contentDescription = getString(R.string.places_icon)
            addView(View(context).apply { background = PlaceIcons.drawable(place.icon, place.color, 22.dpToPx()) },
                android.widget.FrameLayout.LayoutParams(22.dpToPx(), 22.dpToPx(), Gravity.CENTER))
            setOnClickListener {
                pickPlaceIcon(place) { icon ->
                    Places.update(context, place.copy(icon = icon))
                    if (_binding != null) render()
                }
            }
        }, LinearLayout.LayoutParams(40.dpToPx(), 40.dpToPx()).apply { marginEnd = 8.dpToPx() })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(card.textView(Style.TEXT_BODY, 255).apply { text = place.name })
            addView(card.textView(Style.TEXT_SMALL, 140).apply {
                text = detail
                updatePadding(top = 2.dpToPx())
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        setOnClickListener { onTap() }
        setOnLongClickListener {
            it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            openPlace(place.id)
            true
        }
    }
}

/** The place the night of [date] (10pm to 6am) was spent at, from what was tracked */
internal fun nightPlace(days: Map<LocalDate, Social.Day>, date: LocalDate): Int? {
    val zone = ZoneId.systemDefault()
    val from = date.atTime(PlaceMath.NIGHT_FROM_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
    val to = date.plusDays(1).atTime(PlaceMath.NIGHT_TO_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
    val stretches = listOfNotNull(days[date], days[date.plusDays(1)]).flatMap { d -> d.stretches.map { Triple(it.start, it.end, it.place) } }
    return PlaceMath.nightPlace(stretches, from, to)
}

/**
 * Where each night of the last 30 days was spent (10pm to 6am, at any place), as the place's icon on a
 * calendar; tapping a day sets or corrects it. Under it each place stayed at, with its nights and mood.
 * Until location is allowed, a way to allow it.
 */
internal fun StatPageFragment.socialHomesCard(days: Map<LocalDate, Social.Day>) {
    val context = requireContext()
    val card = Card(getString(R.string.social_stayed_at))
    socialShownState = socialState()
    if (!Social.hasLocation(context)) return card.needs(getString(R.string.social_need_location)) { askLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION) }
    val first = socialFirst()
    val mood = stats.firstOrNull { it.id == MoodStore.MOOD }
    fun draw() {
        val shown = periodNav(card, listOf(PeriodMode.MONTH), first, redraw = ::draw)
        val today = LocalDate.now()
        val set = Places.nights(context)
        val dates = shown.days
        // Set by hand first, else what was tracked
        val stayed = dates.filter { it <= today }.associateWith { date ->
            if (date in set) set.getValue(date).takeIf { it != Places.NOWHERE } else nightPlace(days, date)
        }
        val places = Places.all(context).associateBy { it.id }
        card.describe = { "" }
        card.draw { sc ->
            val cell = minOf(sc.width / 7.4f, sc.dp(48f))
            val left = (sc.width - cell * 7) / 2
            val gap = sc.dp(3f)
            var weekday = app.olauncher.helper.Week.first
            repeat(7) { i ->
                sc.text(weekday.getDisplayName(TextStyle.NARROW, Locale.getDefault()), left + i * cell + cell / 2, sc.sp(12f), faint(140), sc.sp(12f))
                weekday = weekday.plus(1)
            }
            val gridTop = sc.dp(24f)
            val lead = app.olauncher.helper.Week.column(dates.first())
            dates.forEachIndexed { i, date ->
                val slot = i + lead
                val x = left + slot % 7 * cell + gap
                val y = gridTop + slot / 7 * cell + gap
                val size = cell - gap * 2
                val place = stayed[date]?.let { places[it] }
                if (place != null) {
                    val icon = size * 0.62f
                    PlaceIcons.draw(sc, place.icon, x + (size - icon) / 2, y + (size - icon) / 2 - sc.dp(4f), icon, place.color)
                    sc.text(date.dayOfMonth.toString(), x + size / 2, y + size - sc.dp(1f), faint(150), sc.sp(9.5f))
                } else {
                    sc.text(date.dayOfMonth.toString(), x + size / 2, y + size / 2 + sc.sp(4.5f), faint(if (date > today) 40 else 70), sc.sp(12.5f))
                }
                if (date <= today) sc.target(date, RectF(x - gap, y - gap, x + size + gap, y + size + gap), RectF(x - gap / 2, y - gap / 2, x + size + gap / 2, y + size + gap / 2), sc.dp(9f))
            }
            sc.height = gridTop + (dates.size + lead + 6) / 7 * cell + sc.dp(2f)
        }
        // Tapping a day sets where its night was
        card.scene.onPicked = { key -> if (key is LocalDate) pickNight(key, stayed[key]) }
        // Each place stayed at this month, most nights first
        val list = card.body()
        stayed.values.filterNotNull().groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.forEach { (id, nights) ->
            val place = places[id] ?: return@forEach
            val nightDates = stayed.filterValues { it == id }.keys
            val moodText = mood?.let { m -> nightDates.mapNotNull { valueOf(m, it) }.takeIf { it.size >= 2 }?.average()?.toFloat() }
                ?.let { getString(R.string.music_mood, decimal(it)) }
            list.addView(placeRow(card, place, listOfNotNull(resources.getQuantityString(R.plurals.places_nights, nights, nights), moodText).joinToString(" · ")) {
                openPlace(place.id)
            })
        }
    }
    draw()
    if (!Social.hasBackgroundLocation(context)) {
        card.chipRow(listOf(getString(R.string.tracking_fix) to ink), null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) askLocation.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        card.note.isVisible = true
        card.note.text = getString(R.string.social_need_always)
    }
}

/** Sets where the night of [date] was spent: one of the places, none of them, or back to what was tracked */
private fun StatPageFragment.pickNight(date: LocalDate, now: Int?) {
    val context = requireContext()
    val places = Places.all(context)
    val names = places.map { it.name } + getString(R.string.places_night_none) + getString(R.string.places_night_tracked)
    Sheet(context)
        .setTitle(getString(R.string.places_night_of, dateText(date)))
        .setSingleChoiceItems(names.toTypedArray(), places.indexOfFirst { it.id == now }) { dialog, which ->
            Places.setNight(context, date, when (which) {
                places.size -> Places.NOWHERE
                places.size + 1 -> null
                else -> places[which].id
            })
            dialog.dismiss()
            if (_binding != null) render()
        }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

/**
 * Where the time went in the period chosen: each place, out elsewhere and unknown, as a ring. Tapping a
 * slice (or its key) picks it: it stays full and a little thicker while the rest fade. Holding a place's
 * slice or key opens its page.
 */
internal fun StatPageFragment.socialPlacesCard(days: Map<LocalDate, Social.Day>) {
    val context = requireContext()
    val firstMs = Social.firstChange(context) ?: return
    val card = Card(getString(R.string.social_time_split))
    val all = Places.all(context)
    val places = all.map { it.id } + listOf(Social.OUT, Social.UNKNOWN)
    val names = places.map {
        when (it) {
            Social.OUT -> getString(if (all.isEmpty()) R.string.social_out_place else R.string.social_elsewhere)
            else -> homeName(it)
        }
    }
    val colors = places.map { placeColor(it) }
    val unknown = places.lastIndex
    var selected: Int? = null
    fun draw() {
        val shown = periodNav(card, listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), socialFirst(), PeriodMode.WEEK, redraw = ::draw)
        val now = System.currentTimeMillis()
        val start = maxOf(shown.startMillis, firstMs)
        val end = minOf(shown.endMillis, now)
        val totals = LongArray(places.size)
        days.values.forEach { day ->
            day.stretches.forEach { stretch ->
                val ms = minOf(stretch.end, end) - maxOf(stretch.start, start)
                if (ms > 0) places.indexOf(stretch.place).takeIf { it >= 0 }?.let { totals[it] += ms }
            }
        }
        // Untracked time counts as unknown
        val known = totals.sum() - totals[unknown]
        totals[unknown] = maxOf(0L, end - start - known)
        val all = totals.sum().toFloat().coerceAtLeast(1f)
        val shownSlices = places.indices.filter { totals[it] > 0 }.sortedByDescending { totals[it] }
        fun share(i: Int) = (totals[i] * 100 / all).let { if (it < 1f) "<1%" else "${it.roundToInt()}%" }
        card.describe = { key ->
            val i = places.indexOf(key as Int)
            listOf(names[i], getString(R.string.stat_label, getString(R.string.time), duration(totals[i])),
                getString(R.string.stat_label, getString(R.string.share), share(i))).joinToString("\n")
        }
        selected = null
        fun scene() = card.scene.setScene(keepPicked = true) { sc ->
            val size = minOf(sc.width, sc.dp(200f))
            val cx = sc.width / 2
            val cy = size / 2
            val width = sc.dp(24f)
            val radius = size / 2 - width / 2 - sc.dp(6f)
            var angle = -90f
            val arcs = mutableListOf<Triple<Int, Float, Float>>()
            shownSlices.forEach { i ->
                val sweep = totals[i] / all * 360f
                val picked = selected == places[i]
                val faded = selected != null && !picked
                val color = if (faded) ColorUtils.setAlphaComponent(colors[i], 77) else colors[i]
                sc.arc(cx, cy, radius, angle + 0.8f, maxOf(sweep - 1.6f, 0.5f), color, if (picked) width * 1.3f else width)
                arcs += Triple(places[i], angle, angle + sweep)
                angle += sweep
            }
            val top = selected?.let { places.indexOf(it) } ?: shownSlices.firstOrNull()
            if (top != null) {
                sc.text("${(totals[top] * 100 / all).roundToInt()}%", cx, cy + sc.sp(4f), ink, sc.sp(26f), bold = true)
                sc.text(names[top], cx, cy + sc.sp(24f), faint(160), sc.sp(12f))
            }
            // A tap on the ring picks the slice under it
            sc.hit = { x, y ->
                val distance = hypot(x - cx, y - cy)
                if (distance < radius - width || distance > radius + width) null
                else {
                    val a = Math.toDegrees(atan2((y - cy).toDouble(), (x - cx).toDouble())).toFloat().let { if (it < -90f) it + 360f else it }
                    arcs.firstOrNull { a >= it.second && a < it.third }?.first
                }
            }
            sc.height = size
        }
        fun pick(id: Int?) {
            selected = id
            card.showDetails(id?.let(card.describe))
            scene()
        }
        card.key.removeAllViews()
        shownSlices.forEach { i -> placeKeyItem(card, places[i], colors[i], "${names[i]} · ${share(i)}") { pick(if (selected == places[i]) null else places[i]) } }
        card.draw { }
        scene()
        card.scene.onPicked = { key -> pick(key as Int?) }
        card.scene.onHeld = { key -> (key as? Int)?.takeIf { it >= 0 }?.let { openPlace(it) } }
        // After drawing, which hides the note
        if (firstMs > shown.startMillis) card.note.apply {
            isVisible = true
            text = getString(R.string.social_tracked_since, dateText(Instant.ofEpochMilli(firstMs).atZone(ZoneId.systemDefault()).toLocalDate()))
        }
    }
    draw()
}

/**
 * Places | Suggested. Places: every place however it's found, the most recently visited first, each with
 * when that was; tapping one shows it on the map, its icon changes it, holding one opens its page, and
 * "Add place" under them. Suggested: spots you've spent time at that aren't places yet, by their street,
 * with Clear (not a place, for good) and Make a place. Both show five and "Show more". Nothing without
 * location: [socialHomesCard] asks for it.
 */
internal fun StatPageFragment.socialSpotsCard(days: Map<LocalDate, Social.Day>) {
    val context = requireContext()
    if (!Social.hasLocation(context)) return
    forgetOldSuggestedCard()
    val places = Places.all(context)
    val zone = ZoneId.systemDefault()
    val last = places.associate { p ->
        p.id to PlaceList.lastVisit(days.values.flatMap { d -> d.stretches.filter { it.place == p.id }.map { it.start to it.end } })
    }
    val ordered = PlaceList.byRecent(places, { last[it.id] }, { it.name })
    val today = LocalDate.now()
    fun agoText(ms: Long?): String {
        val date = ms?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: return getString(R.string.places_not_visited)
        return when (val ago = PlaceList.ago(date, today)) {
            PlaceList.Ago.Today -> getString(R.string.today)
            PlaceList.Ago.Yesterday -> getString(R.string.yesterday)
            is PlaceList.Ago.Days -> resources.getQuantityString(R.plurals.places_days_ago, ago.days, ago.days)
            is PlaceList.Ago.On -> ago.date.format(DateTimeFormatter.ofPattern(if (ago.withYear) "d MMM yy" else "d MMM", Locale.getDefault()))
        }
    }
    var add: View? = null
    var lastPicked: Int? = null
    toggleCard(getString(R.string.places_title_short), listOf(getString(R.string.places_title_short), getString(R.string.places_tab_suggested))) { card, picked ->
        // Each list starts at its first five
        if (lastPicked != null && lastPicked != picked) card.topShown = null
        lastPicked = picked
        card.scene.isVisible = false
        card.note.isVisible = false
        val button = add ?: pillButton(context, ink, getString(R.string.places_add), null) { addPlace { if (_binding != null) render() } }.also {
            add = it
            card.root.addView(it, card.root.indexOfChild(card.note) + 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = 12.dpToPx()
            })
        }
        button.isVisible = picked == 0
        val list = card.body()
        if (picked == 0) {
            // All of them: the Places list
            card.topList(ordered.size, more = { Routes.list(this, ListPages.PLACES) }) { n ->
                list.removeAllViews()
                ordered.take(n).forEach { place -> list.addView(placeRow(card, place, agoText(last[place.id])) { showPlaceOnMap(place) }) }
            }
        } else {
            val suggestions = if (Places.enabled(context)) Places.suggestions(context) else emptyList()
            if (suggestions.isEmpty()) {
                card.showNote(getString(R.string.places_no_suggestions))
            } else card.topList(suggestions.size, more = { DataLists.route(context, SuggestedPlaces.SOURCE) }) { n ->
                list.removeAllViews()
                suggestions.take(n).forEach { list.addView(suggestionRow(card, it)) }
            }
        }
    }
}

/**
 * A suggested place's row: its street (looked up once, off the main thread), visits and time there.
 * Tapping opens its page (map, Make a place, Clear); holding offers Make a place and Clear.
 */
private fun StatPageFragment.suggestionRow(card: Card, s: Places.Suggestion): View {
    val context = requireContext()
    val title = card.textView(Style.TEXT_BODY, 255).apply { text = SuggestedPlaces.name(context, s) }
    val row = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        updatePadding(top = 8.dpToPx(), bottom = 8.dpToPx())
        setBackgroundResource(android.R.drawable.list_selector_background)
        addView(title)
        addView(card.textView(Style.TEXT_SMALL, 140).apply {
            text = listOf(resources.getQuantityString(R.plurals.places_visits, s.visits, s.visits), duration(s.ms)).joinToString(" · ")
            updatePadding(top = 2.dpToPx())
        })
        setOnClickListener { Nav.open(this@suggestionRow, SuggestedPlaces.route(s)) }
        setOnLongClickListener {
            it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            Sheet(context)
                .setTitle(title.text)
                .setItems(arrayOf(getString(R.string.places_make), getString(R.string.clear))) { _, which ->
                    if (which == 0) SuggestedPlaces.make(this@suggestionRow, s)
                    else {
                        Places.dismiss(context, s)
                        if (_binding != null) render()
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            true
        }
    }
    if (Places.knownNearName(context, s.lat, s.lon) == null) Thread {
        runCatching { Places.nearName(context, s.lat, s.lon) }.getOrNull() ?: return@Thread
        title.post { if (isAdded) title.text = SuggestedPlaces.name(context, s) }
    }.start()
    return row
}

/** "Suggested places" is part of the Places card now: takes it out of the saved card order and hidden cards */
private fun StatPageFragment.forgetOldSuggestedCard() {
    val name = arrangeName ?: return
    val prefs = requireContext().getSharedPreferences(Arrangement.PREFS, android.content.Context.MODE_PRIVATE)
    val order = prefs.getString("$name.order", null)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
    val hidden = Arrangement.hidden(requireContext(), name)
    if (PlaceList.OLD_SUGGESTED !in order && PlaceList.OLD_SUGGESTED !in hidden) return
    val (newOrder, newHidden) = PlaceList.withoutOldSuggested(order, hidden)
    Arrangement.save(requireContext(), name, newOrder, newHidden)
}

/** Says the suggestions kept as [keys] aren't places: they're not suggested again */
internal fun StatPageFragment.dismissSuggestions(keys: Set<String>) {
    val context = requireContext()
    Places.suggestions(context).filter { "${it.lat},${it.lon}" in keys }.forEach { Places.dismiss(context, it) }
    if (_binding != null) render()
}

/** Removes the places [ids], each after asking */
internal fun StatPageFragment.removePlaces(ids: Set<Int>) {
    Places.all(requireContext()).filter { it.id in ids }.forEach { place -> removePlace(place) { if (_binding != null) render() } }
}

/** This week at work: days, hours, and when you usually get there and leave, from work's Wi-Fi */
internal fun StatPageFragment.workCard() {
    val context = requireContext()
    val card = Card(getString(R.string.this_week))
    val days = Social.days(context)
    val today = LocalDate.now()
    val monday = app.olauncher.helper.Week.start(today)
    val week = days.filterKeys { it >= monday }
    val worked = week.values.count { it.workMs >= 60 * 60_000L }
    card.headline(resources.getQuantityString(R.plurals.work_days_count, worked, worked), getString(R.string.work_hours_week, duration(week.values.sumOf { it.workMs })))
    val recent = days.filterKeys { it > today.minusDays(30) }.values.filter { it.workMs >= 60 * 60_000L }
    if (recent.isEmpty()) {
        if (Places.works(context).isEmpty()) card.showNote(getString(R.string.work_set_wifi))
        return
    }
    val arrive = recent.mapNotNull { d -> d.stretches.firstOrNull { it.place in d.works }?.startTime?.toLocalTime()?.toSecondOfDay() }
    val leave = recent.mapNotNull { d -> d.stretches.lastOrNull { it.place in d.works }?.endTime?.toLocalTime()?.toSecondOfDay() }
    tiles(card, getString(R.string.work_usual), listOf(
        duration(recent.sumOf { it.workMs } / recent.size) to getString(R.string.work_a_day),
        (arrive.takeIf { it.isNotEmpty() }?.let { clock(java.time.LocalTime.ofSecondOfDay(it.average().toLong())) } ?: "–") to getString(R.string.work_arrive),
        (leave.takeIf { it.isNotEmpty() }?.let { clock(java.time.LocalTime.ofSecondOfDay(it.average().toLong())) } ?: "–") to getString(R.string.work_leave),
    ))
}

/** A day's time out (today's at first, ‹ › for others), when you left, and the usual of the [SOCIAL_DAYS] days before it under it. */
internal fun StatPageFragment.socialTodayCard(days: Map<LocalDate, Social.Day>) {
    if (days.isEmpty()) return
    val card = Card(getString(R.string.social_today))
    fun draw() {
        val shown = periodNav(card, listOf(PeriodMode.DAY), socialFirst(), redraw = ::draw)
        val date = shown.start
        val day = days[date]
        card.headlineAgain(duration(day?.outMs ?: 0L), listOfNotNull(
            getString(if (shown.isPresent) R.string.social_out_today else R.string.social_out_day),
            day?.outings?.firstOrNull()?.let { getString(R.string.social_left_at, clock(it.startTime.toLocalTime())) },
            day?.mainHome?.let { getString(R.string.social_at, homeName(it)) },
        ).joinToString(" · "))
        val recent = days.filterKeys { it > date.minusDays(SOCIAL_DAYS.toLong()) && it < date }
        if (recent.size < 2) {
            card.scene.isVisible = false
            return
        }
        val firstOut = recent.values.mapNotNull { d -> d.outings.firstOrNull()?.let { offset(it.startTime, it.startTime.toLocalDate()) } }
        tiles(card, getString(R.string.social_usual, recent.size), listOf(
            duration(recent.values.map { it.outMs }.average().toLong()) to getString(R.string.social_tile_out),
            recent.values.count { it.stayedIn }.toString() to getString(R.string.social_tile_stayed_in),
            (firstOut.takeIf { it.isNotEmpty() }?.average()?.roundToInt()?.let(::offsetClock) ?: "–") to getString(R.string.social_tile_first_out),
        ))
    }
    draw()
}

/** [SOCIAL_DAYS] days as a line each from 7am to midnight: out, or at each place, or not known; ‹ › steps [SOCIAL_DAYS] days. */
internal fun StatPageFragment.socialTimelineCard(days: Map<LocalDate, Social.Day>) {
    if (days.isEmpty()) return
    val card = Card(getString(R.string.social_when_out))
    val places = Places.all(requireContext()).associateBy { it.id }
    card.describe = { key -> socialDayText(key as LocalDate, days.getValue(key)) }
    val zone = java.time.ZoneId.systemDefault()
    fun draw() {
        val shown = periodNav(card, listOf(PeriodMode.days(SOCIAL_DAYS)), socialFirst(), redraw = ::draw)
        val dates = shown.days.filter { days.containsKey(it) }
        card.key.removeAllViews()
        if (dates.isEmpty()) return card.showNote(getString(R.string.no_data))
        card.keyItem(stat.color, getString(R.string.social_key_out))
        val there = dates.flatMap { d -> days.getValue(d).stretches.map { it.place } }.toSet()
        places.values.filter { it.id in there }.forEach { placeKeyItem(card, it.id, it.color, it.name) }
        card.draw { s ->
            val labelSize = s.sp(12f)
            val left = s.textWidth("Wed 30", labelSize) + s.dp(10f)
            val row = s.dp(26f)
            val bar = s.dp(12f)
            var top = s.dp(16f)
            // 7am to midnight
            fun from(date: LocalDate) = date.atTime(PlaceList.DAY_FROM_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
            fun to(date: LocalDate) = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            PlaceList.HOUR_LABELS.forEach { h ->
                val hx = left + PlaceList.hourAt(h) * (s.width - left)
                s.text(app.olauncher.helper.Formats.hour(requireContext(), h).replace(" ", ""), hx, s.sp(11f), faint(130), s.sp(11f),
                    when (h) {
                        PlaceList.HOUR_LABELS.first() -> Paint.Align.LEFT
                        PlaceList.HOUR_LABELS.last() -> Paint.Align.RIGHT
                        else -> Paint.Align.CENTER
                    })
            }
            dates.reversed().forEach { date ->
                val mid = top + row / 2
                val dayLabel = date.format(DateTimeFormatter.ofPattern("EEE d", Locale.getDefault()))
                s.text(dayLabel, 0f, mid + labelSize * 0.35f, faint(170), labelSize, Paint.Align.LEFT)
                s.rect(left, mid - bar / 2, s.width, mid + bar / 2, faint(14), bar / 2)
                days.getValue(date).stretches.forEach { stretch ->
                    val color = when (stretch.place) {
                        Social.UNKNOWN -> null
                        Social.OUT -> stat.color
                        else -> places[stretch.place]?.let { if (it.isHome) ColorUtils.setAlphaComponent(it.color, 120) else it.color } ?: stat.color
                    } ?: return@forEach
                    val (a, b) = PlaceList.span(stretch.start, stretch.end, from(date), to(date)) ?: return@forEach
                    val x0 = left + a * (s.width - left)
                    s.rect(x0, mid - bar / 2, maxOf(left + b * (s.width - left), x0 + s.dp(2f)), mid + bar / 2, color, s.dp(3f))
                }
                s.target(date, RectF(0f, top, s.width, top + row))
                top += row
            }
            s.height = top
        }
    }
    draw()
}

/**
 * The last 30 days of houses, filled blue on days you stayed in (under an hour out), with arrows
 * stepping months, and the month's longest streaks out and in under it.
 */
internal fun StatPageFragment.socialStayInCard(days: Map<LocalDate, Social.Day>) {
    val today = LocalDate.now()
    if (days.keys.count { it < today } < 3) return
    val card = Card(getString(R.string.social_staying_in))
    val blue = Style.Palette.BLUE
    card.keyItem(blue, getString(R.string.social_stayed_in))
    card.keyItem(faint(200), getString(R.string.social_went_out), ring = true)
    card.describe = { key -> socialDayText(key as LocalDate, days.getValue(key)) }
    fun draw() {
        val shown = periodNav(card, listOf(app.olauncher.helper.PeriodMode.MONTH), first = days.keys.minOrNull(), redraw = ::draw)
        val dates = shown.days
        // Today isn't over, so it's in no streak yet
        val past = dates.filter { it < today }
        val stayedIn = { date: LocalDate -> days[date]?.stayedIn }
        val runs = listOf(
            app.olauncher.helper.StayIn.longestRun(past, false, stayedIn) to getString(R.string.social_longest_out),
            app.olauncher.helper.StayIn.longestRun(past, true, stayedIn) to getString(R.string.social_longest_in),
        )
        card.draw { s ->
            val cell = minOf(s.width / 7.4f, s.dp(48f))
            val left = (s.width - cell * 7) / 2
            var weekday = app.olauncher.helper.Week.first
            repeat(7) { i ->
                s.text(weekday.getDisplayName(TextStyle.NARROW, Locale.getDefault()), left + i * cell + cell / 2, s.sp(12f), faint(140), s.sp(12f))
                weekday = weekday.plus(1)
            }
            val gridTop = s.dp(24f)
            val lead = app.olauncher.helper.Week.column(dates.first())
            // Two digits fit inside the house on a small screen too
            val numberSize = minOf(s.sp(10f), cell * 0.24f)
            dates.forEachIndexed { i, date ->
                val place = i + lead
                val x = left + place % 7 * cell
                val y = gridTop + place / 7 * cell
                val day = days[date]
                val known = day != null && date < today
                val house = android.graphics.Path().apply {
                    // As wide as it's tall: a low roof over a square-ish front
                    moveTo(x + cell * 0.5f, y + cell * 0.18f)
                    lineTo(x + cell * 0.84f, y + cell * 0.44f)
                    lineTo(x + cell * 0.76f, y + cell * 0.44f)
                    lineTo(x + cell * 0.76f, y + cell * 0.84f)
                    lineTo(x + cell * 0.24f, y + cell * 0.84f)
                    lineTo(x + cell * 0.24f, y + cell * 0.44f)
                    lineTo(x + cell * 0.16f, y + cell * 0.44f)
                    close()
                }
                val numberY = y + cell * 0.75f
                when {
                    known && day!!.stayedIn -> {
                        s.path(house, blue)
                        s.text(date.dayOfMonth.toString(), x + cell / 2, numberY, 0xFF10141C.toInt(), numberSize, bold = true)
                    }
                    known -> {
                        s.path(house, faint(200), s.dp(1.5f))
                        s.text(date.dayOfMonth.toString(), x + cell / 2, numberY, faint(170), numberSize)
                    }
                    else -> {
                        s.path(house, faint(45), s.dp(1.2f))
                        s.text(date.dayOfMonth.toString(), x + cell / 2, numberY, faint(70), numberSize)
                    }
                }
                if (day != null) s.target(date, RectF(x, y, x + cell, y + cell),
                    RectF(x + s.dp(2f), y + s.dp(2f), x + cell - s.dp(2f), y + cell - s.dp(2f)), s.dp(9f))
            }
            var top = gridTop + (dates.size + lead + 6) / 7 * cell + s.dp(12f)
            val gap = s.dp(8f)
            val width = (s.width - gap) / 2
            runs.forEachIndexed { i, (value, label) ->
                val tx = i * (width + gap)
                s.rect(tx, top, tx + width, top + s.dp(56f), faint(18), s.dp(14f))
                s.text(resources.getQuantityString(R.plurals.day_count, value, value), tx + width / 2, top + s.dp(26f), ink, s.sp(17f), bold = true)
                s.text(label, tx + width / 2, top + s.dp(45f), faint(150), s.sp(12f))
            }
            top += s.dp(56f)
            s.height = top
        }
    }
    draw()
}

/**
 * Where you went: every route recorded in the period chosen (Day, Week, Month or Year, stepped back with
 * the arrows) on a small map over the places' bubbles: one day's in the stat's colour with its start and
 * end, several days each in its own colour, older ones fainter. Tapping the map opens it full screen;
 * holding a place's bubble opens its page. While nothing's recorded and recording is off, a button to turn it on.
 */
internal fun StatPageFragment.socialRoutesCard() {
    val context = requireContext()
    val card = Card(getString(R.string.routes))
    val zone = ZoneId.systemDefault()
    val byDay = app.olauncher.helper.RouteMath.byDay(app.olauncher.helper.Routes.fixes(context), zone)
        .mapValues { app.olauncher.helper.RouteMath.route(it.value) }.filterValues { it.isNotEmpty() }
    if (byDay.isEmpty() && !app.olauncher.helper.Routes.recording(context)) {
        card.showNote(getString(R.string.routes_off))
        card.buttons(card.button(getString(R.string.routes_record)) {
            app.olauncher.helper.Routes.setRecording(context, true)
            render()
        })
        return
    }
    // Six, so the same weekday doesn't get the same colour every week
    val colors = listOf(Style.Palette.BLUE, Style.Palette.CORAL, Style.Palette.LIME, Style.Palette.PURPLE, Style.Palette.AMBER, Style.Palette.CYAN)
    val map = JMap.create(context, interactive = false).bind(viewLifecycleOwner)
    card.addMap(map, 220)
    map.holdOpensPlaces(this)
    var lines: List<MapShapes.Line> = emptyList()
    var label = ""
    map.view.setOnClickListener {
        if (lines.isNotEmpty()) MapFragment.open(this, getString(R.string.routes) + " · " + label, MapShapes(lines = lines))
    }
    val modes = listOf(app.olauncher.helper.PeriodMode.DAY, app.olauncher.helper.PeriodMode.WEEK, app.olauncher.helper.PeriodMode.MONTH, app.olauncher.helper.PeriodMode.YEAR)
    fun draw() {
        val shown = periodNav(card, modes, first = byDay.keys.firstOrNull(), default = app.olauncher.helper.PeriodMode.WEEK, redraw = ::draw)
        label = shown.label
        val oneDay = shown.mode.span == app.olauncher.helper.PeriodMode.Span.DAY
        // Keeps the map (and the full map's arguments) to a size it can draw
        val showing = app.olauncher.helper.MapMath.routesIn(byDay, shown.start, shown.end, ROUTE_POINTS)
        lines = showing.mapIndexed { rank, (date, points) ->
            val color = if (oneDay) stat.color else ColorUtils.setAlphaComponent(app.olauncher.helper.RouteMath.colorOf(date, colors),
                app.olauncher.helper.RouteMath.fade(rank, showing.size))
            MapShapes.Line(points, color)
        }
        map.view.overlays.clear()
        map.places(context)
        // Each line goes under the ones drawn before it, so the newest day ends up on top
        lines.forEach { map.line(it.points, it.color, 3f) }
        if (oneDay) lines.firstOrNull()?.points?.let { points ->
            map.pin(points.first().first, points.first().second, faint(220))
            if (points.size > 1) map.pin(points.last().first, points.last().second, stat.color)
        }
        map.view.invalidate()
        if (lines.isEmpty()) card.showNote(getString(R.string.routes_none)) else card.note.isVisible = false
        val points = lines.flatMap { it.points }
        // Nothing that period: the places, where it's been before
        map.fit(app.olauncher.helper.MapMath.fitPoints(points, map.bubbles).ifEmpty { byDay.values.lastOrNull().orEmpty() }, 24)
    }
    draw()
}

/** Most points drawn on the Routes map at once, shared between the days shown */
private const val ROUTE_POINTS = 20_000

/** Mood by how long you were out that day. */
internal fun StatPageFragment.socialMoodCard(days: Map<LocalDate, Social.Day>) {
    moodByCard(getString(R.string.social_and_mood), days.keys, listOf(MoodGroups(
        listOf(R.string.social_under_1, R.string.social_1_3, R.string.social_3_6, R.string.social_6_plus).map { getString(it) }) { date ->
        val hours = (days[date] ?: return@MoodGroups null).outMs / 3_600_000.0
        when {
            hours < 1 -> 0
            hours < 3 -> 1
            hours < 6 -> 2
            else -> 3
        }
    }))
}

/** Work's trend: days worked each week, as bars, with the hours there on tapping one */
internal fun StatPageFragment.workTrendCard() {
    val first = firstDate ?: return
    val card = Card(getString(R.string.stat_trend))
    val today = LocalDate.now()
    val monday = app.olauncher.helper.Week.start(today)
    val count = minOf(WORK_TREND_WEEKS.toLong(), ChronoUnit.WEEKS.between(app.olauncher.helper.Week.start(first), monday) + 1).toInt()
    val weeks = (count - 1 downTo 0).map { monday.minusWeeks(it.toLong()) }
    val social = Social.days(requireContext())
    fun daysIn(start: LocalDate) = (0..6L).map { start.plusDays(it) }.filter { it <= today }
    val worked = weeks.map { start -> daysIn(start).count { date -> dayOf(date)?.face(stat.id)?.let { !stat.isBlank(it) } == true } }
    val hours = weeks.map { start -> daysIn(start).sumOf { social[it]?.workMs ?: 0L } }
    card.subtitle(getString(R.string.work_days_a_week))
    card.describe = { key ->
        val i = key as Int
        listOf(getString(R.string.week_of, weeks[i].format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))),
            getString(R.string.stat_label, getString(R.string.days), worked[i].toString()),
            getString(R.string.stat_label, getString(R.string.time), duration(hours[i]))).joinToString("\n")
    }
    val color = stat.themeColor
    card.draw { s ->
        val top = s.dp(18f)
        val bottom = top + s.dp(100f)
        val axis = s.dp(18f)
        val column = (s.width - axis) / weeks.size
        fun yOf(days: Int) = bottom - days / 7f * (bottom - top)
        listOf(0, 5, 7).forEach { d ->
            s.line(axis, yOf(d), s.width, yOf(d), faint(if (d == 0) 40 else 22), s.dp(1f))
            s.text(d.toString(), 0f, yOf(d) + s.sp(4f), faint(130), s.sp(11f), Paint.Align.LEFT)
        }
        weeks.forEachIndexed { i, _ ->
            val x = axis + i * column
            val bar = minOf(column * 0.6f, s.dp(26f))
            val cx = x + column / 2
            if (worked[i] == 0) s.rect(cx - bar / 2, bottom - s.dp(2f), cx + bar / 2, bottom, faint(45), s.dp(1f))
            else {
                s.rect(cx - bar / 2, yOf(worked[i]), cx + bar / 2, bottom, if (i == weeks.lastIndex) color else ColorUtils.setAlphaComponent(color, 170), s.dp(5f))
                s.text(worked[i].toString(), cx, yOf(worked[i]) - s.dp(5f), faint(170), s.sp(11f))
            }
            s.target(i, RectF(x, 0f, x + column, bottom + s.dp(20f)))
        }
        labelIndices(weeks.size, 3).forEach { i ->
            s.text(weeks[i].format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())), axis + i * column + column / 2, bottom + s.dp(16f), faint(140), s.sp(11f))
        }
        s.height = bottom + s.dp(22f)
    }
}
