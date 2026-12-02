package app.olauncher.ui

import android.Manifest
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.Places
import app.olauncher.helper.Social
import app.olauncher.helper.dpToPx
import app.olauncher.helper.setStatDot
import app.olauncher.helper.showToast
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
import kotlin.math.roundToInt

// Social and Work: time out, the homes and work from their Wi-Fi, and where the time went, as cards on [StatPageFragment]

/** What the Social cards were drawn with, so they're redrawn on coming back from a permission */
internal fun StatPageFragment.socialState(): String {
    val context = requireContext()
    return listOf(Social.hasLocation(context), Social.hasBackgroundLocation(context), Social.homes(context).map { it?.ssid }, Social.work(context)?.ssid).toString()
}

internal fun StatPageFragment.homeName(slot: Int) = when {
    Social.isNamed(slot) -> Places.place(requireContext(), slot)?.name ?: getString(R.string.social_out_place)
    slot == Social.WORK -> Social.work(requireContext())?.name ?: getString(R.string.work)
    else -> Social.homes(requireContext()).getOrNull(slot)?.name ?: getString(R.string.social_home_n, slot + 1)
}

/** A place's colour: a home's, work's, a named place's, out (the stat's) or unknown */
internal fun StatPageFragment.placeColor(place: Int) = when {
    place == Social.OUT -> stat.color
    place == Social.UNKNOWN -> faint(70)
    Social.isNamed(place) -> Places.place(requireContext(), place)?.color ?: stat.color
    else -> homeColors.getOrElse(place) { stat.color }
}

internal fun StatPageFragment.socialDayText(date: LocalDate, day: Social.Day) = listOfNotNull(
    dateText(date),
    getString(R.string.social_out, duration(day.outMs)),
    day.outings.takeIf { it.isNotEmpty() }?.let { o -> getString(R.string.social_left_at, o.joinToString(", ") { clock(it.startTime.toLocalTime()) }) },
    day.mainHome?.let { getString(R.string.social_at, homeName(it)) },
).joinToString(" · ")

/**
 * Where each of the last [SOCIAL_LONG_DAYS] days was spent: a calendar with a house in the colour of
 * the home most of the day was at. Under it the two homes' Wi-Fi, set from the Wi-Fi you're on.
 * Until location is allowed, a way to allow it.
 */
internal fun StatPageFragment.socialHomesCard(days: Map<LocalDate, Social.Day>) {
    val context = requireContext()
    val card = Card(getString(R.string.social_homes))
    socialShownState = socialState()
    if (!Social.hasLocation(context)) return card.needs(getString(R.string.social_need_location)) { askLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION) }
    card.scene.isVisible = false
    val homes = Social.homes(context)
    val today = LocalDate.now()
    val recent = days.filterKeys { it > today.minusDays(SOCIAL_LONG_DAYS.toLong()) }
    // Each day goes to the home most of it was spent at; days at neither are left plain
    val dates = (SOCIAL_LONG_DAYS - 1 downTo 0).map { today.minusDays(it.toLong()) }
    val stayed = dates.associateWith { days[it]?.mainHome }
    val nights = homes.indices.associateWith { slot -> stayed.values.count { it == slot } }
    val stayedWork = dates.count { (days[it]?.workMs ?: 0L) >= 60 * 60_000L }
    if (stayed.values.any { it != null }) {
        card.describe = { key ->
            val date = key as LocalDate
            val day = days[date]
            listOfNotNull(dateText(date), stayed[date]?.let { getString(R.string.social_at, homeName(it)) } ?: getString(R.string.social_neither),
                day?.let { d -> stayed[date]?.let { getString(R.string.stat_label, getString(R.string.time), duration(d.homeMs(it))) } }).joinToString("\n")
        }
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
                val place = i + lead
                val x = left + place % 7 * cell + gap
                val y = gridTop + place / 7 * cell + gap
                val size = cell - gap * 2
                val slot = stayed[date]
                if (slot != null) {
                    val icon = size * 0.6f
                    sc.icon(StatIcons.HOME, x + (size - icon) / 2, y + (size - icon) / 2 - sc.dp(3f), icon, homeColors[slot])
                    sc.text(date.dayOfMonth.toString(), x + size / 2, y + size - sc.dp(2f), faint(150), sc.sp(9.5f))
                } else {
                    sc.text(date.dayOfMonth.toString(), x + size / 2, y + size / 2 + sc.sp(4.5f), faint(70), sc.sp(12.5f))
                }
                sc.target(date, RectF(x - gap, y - gap, x + size + gap, y + size + gap), RectF(x - gap / 2, y - gap / 2, x + size + gap / 2, y + size + gap / 2), sc.dp(9f))
            }
            sc.height = gridTop + (dates.size + lead + 6) / 7 * cell + sc.dp(2f)
        }
    }
    val mood = stats.firstOrNull { it.id == MoodStore.MOOD }
    val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    card.root.addView(list, card.root.indexOfChild(card.scene) + 1)
    homeList.attach(list, pageScroll())
    // A home or work: tapping one not set sets it; tapping or holding one that is offers Edit and Remove
    fun homeRow(slot: Int, home: Social.Home?, name: String, detail: String, title: android.widget.TextView.() -> Unit) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            updatePadding(top = 8.dpToPx(), bottom = 8.dpToPx())
            setBackgroundResource(android.R.drawable.list_selector_background)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(card.textView(Style.TEXT_BODY, 255).apply {
                    text = name
                    title()
                })
                addView(card.textView(Style.TEXT_SMALL, 140).apply {
                    text = detail
                    updatePadding(top = 2.dpToPx())
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (home == null) addView(card.textView(Style.TEXT_SMALL, 255).apply {
                setText(R.string.social_set)
                setBackgroundResource(R.drawable.bg_stat_chip)
                setPadding(14.dpToPx(), 6.dpToPx(), 14.dpToPx(), 6.dpToPx())
                setOnClickListener { editHome(slot, null) }
            })
        }
        list.addView(row)
        homeList.item(row, slot, label = name, onTap = if (home == null) ({ editHome(slot, null) }) else null, actions = if (home == null) emptyList() else listOf(
            HoldList.Action(getString(R.string.edit)) { editHome(slot, home) },
            HoldList.Action(getString(R.string.remove)) { removeHome(slot) },
        ))
    }
    // The homes in order of time spent at them, ones not set last
    homes.indices.sortedByDescending { if (homes[it] == null) -1 else nights.getValue(it) }.forEach { slot ->
        val home = homes[slot]
        val dates = stayed.filterValues { it == slot }.keys
        val moodText = mood?.let { m -> dates.mapNotNull { valueOf(m, it) }.takeIf { it.size >= 2 }?.average()?.toFloat() }
            ?.let { getString(R.string.music_mood, decimal(it)) }
        homeRow(slot, home, home?.name ?: getString(R.string.social_home_n, slot + 1),
            if (home == null) getString(R.string.social_not_set)
            else listOfNotNull(home.ssid, resources.getQuantityString(R.plurals.day_count, dates.size, dates.size), moodText).joinToString(" · ")) {
            setStatDot(homeColors[slot])
        }
    }
    // Work, set the same way; it fills in the Work stat
    val work = Social.work(context)
    homeRow(Social.WORK, work, work?.name ?: getString(R.string.work),
        if (work == null) getString(R.string.social_work_not_set)
        else listOf(work.ssid, resources.getQuantityString(R.plurals.day_count, stayedWork, stayedWork)).joinToString(" · ")) {
        setCompoundDrawablesRelativeWithIntrinsicBounds(StatIcons.drawable(StatIcons.BRIEFCASE, homeColors[Social.WORK], 13.dpToPx()), null, null, null)
        compoundDrawablePadding = 8.dpToPx()
    }
    if (homes.any { it != null } || work != null) {
        val now = days[today]?.stretches?.lastOrNull()
        card.subtitle(when {
            now == null || now.place == Social.UNKNOWN -> getString(R.string.social_now_unknown)
            now.place == Social.OUT -> getString(R.string.social_now_out, clock(now.startTime.toLocalTime()))
            else -> getString(R.string.social_now_at, homeName(now.place))
        })
    }
    if (!Social.hasBackgroundLocation(context)) {
        card.chipRow(listOf(getString(R.string.tracking_fix) to ink), null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) askLocation.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        card.note.isVisible = true
        card.note.text = getString(R.string.social_need_always)
    }
}

/** Where the time went, home by home, at work, out and unknown, over the last week, month or year */
internal fun StatPageFragment.socialPlacesCard(days: Map<LocalDate, Social.Day>) {
    val context = requireContext()
    val first = Social.firstChange(context) ?: return
    val card = Card(getString(R.string.social_places))
    val named = Places.places(context).map { it.id }
    val places = listOf(0, 1, Social.WORK) + named + listOf(Social.OUT, Social.UNKNOWN)
    val names = places.map {
        when (it) {
            Social.OUT -> getString(if (named.isEmpty()) R.string.social_out_place else R.string.social_elsewhere)
            Social.UNKNOWN -> getString(R.string.social_unknown_place)
            else -> homeName(it)
        }
    }
    val colors = places.map { placeColor(it) }
    val unknown = places.lastIndex
    fun draw() {
        val now = System.currentTimeMillis()
        // All: from the first change on
        val wanted = SPAN_DAYS.getOrNull(placesPeriod)?.let { now - it * 24 * 3_600_000L } ?: first
        val start = maxOf(wanted, first)
        val totals = LongArray(places.size)
        days.values.forEach { day ->
            day.stretches.forEach { stretch ->
                val ms = minOf(stretch.end, now) - maxOf(stretch.start, start)
                if (ms > 0) places.indexOf(stretch.place).takeIf { it >= 0 }?.let { totals[it] += ms }
            }
        }
        // Untracked time counts as unknown
        val known = totals.sum() - totals[unknown]
        totals[unknown] = maxOf(0L, now - start - known)
        val all = totals.sum().toFloat()
        card.segment(SPAN_NAMES, placesPeriod) {
            placesPeriod = it
            draw()
        }
        card.key.removeAllViews()
        val shown = places.indices.filter { totals[it] > 0 }.sortedByDescending { totals[it] }
        fun share(i: Int) = (totals[i] * 100 / all).let { if (it < 1f) "<1%" else "${it.roundToInt()}%" }
        shown.forEach { i -> card.keyItem(colors[i], "${names[i]} · ${share(i)}") }
        card.describe = { key ->
            val i = key as Int
            listOf(names[i], getString(R.string.stat_label, getString(R.string.time), duration(totals[i])),
                getString(R.string.stat_label, getString(R.string.share), share(i))).joinToString("\n")
        }
        val top = shown.firstOrNull()
        card.draw { sc ->
            val size = minOf(sc.width, sc.dp(200f))
            val cx = sc.width / 2
            val cy = size / 2
            val width = sc.dp(26f)
            val radius = size / 2 - width / 2 - sc.dp(4f)
            var angle = -90f
            shown.forEach { i ->
                val sweep = totals[i] / all * 360f
                sc.arc(cx, cy, radius, angle + 0.8f, maxOf(sweep - 1.6f, 0.5f), colors[i], width)
                // A tap target on the middle of the slice
                val mid = Math.toRadians((angle + sweep / 2).toDouble())
                val tx = cx + Math.cos(mid).toFloat() * radius
                val ty = cy + Math.sin(mid).toFloat() * radius
                sc.target(i, RectF(tx - width, ty - width, tx + width, ty + width))
                angle += sweep
            }
            if (top != null) {
                sc.text("${(totals[top] * 100 / all).roundToInt()}%", cx, cy + sc.sp(4f), ink, sc.sp(26f), bold = true)
                sc.text(names[top], cx, cy + sc.sp(24f), faint(160), sc.sp(12f))
            }
            sc.height = size
        }
        // After drawing, which hides the note
        if (start > wanted) card.note.apply {
            isVisible = true
            text = getString(R.string.social_tracked_since, dateText(Instant.ofEpochMilli(first).atZone(ZoneId.systemDefault()).toLocalDate()))
        }
    }
    draw()
}

/**
 * Places you go, found from where the phone's been: ones to name (tap to see where on the map), and the
 * ones named, with their time this month. Tapping one shows it on the map; holding one opens its menu
 * (name or rename, recolour, open in map, not a place or remove, select several). Nothing without
 * location: [socialHomesCard] asks for it.
 */
internal fun StatPageFragment.socialSpotsCard(days: Map<LocalDate, Social.Day>) {
    val context = requireContext()
    // Without location the homes card above already asks for it
    if (!Social.hasLocation(context)) return
    // Finding places turned off in Settings: no card
    if (!Places.enabled(context)) return
    val suggestions = Places.suggestions(context)
    val named = Places.places(context)
    // None found yet: no card
    if (suggestions.isEmpty() && named.isEmpty()) return
    val card = Card(getString(R.string.places_title_short))
    // Suggestions and named places are separate lists, so selecting several only takes in one kind
    val suggestionRows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val namedRows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val list = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(suggestionRows)
        addView(namedRows)
    }
    suggestionList.attach(suggestionRows, pageScroll())
    placeList.attach(namedRows, pageScroll())
    fun openMap(lat: Double, lon: Double, label: String) {
        val uri = android.net.Uri.parse("geo:0,0?q=" + lat + "," + lon + "(" + android.net.Uri.encode(label) + ")")
        runCatching { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)) }
            .onFailure { context.showToast(R.string.places_no_map) }
    }
    fun row(into: LinearLayout, title: String, detail: String, color: Int?, buttons: List<Pair<Int, () -> Unit>>): Pair<View, android.widget.TextView> {
        val titleView = card.textView(Style.TEXT_BODY, 255).apply {
            text = title
            if (color != null) setStatDot(color)
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            updatePadding(top = 8.dpToPx(), bottom = 8.dpToPx())
            setBackgroundResource(android.R.drawable.list_selector_background)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(titleView)
                addView(card.textView(Style.TEXT_SMALL, 140).apply {
                    text = detail
                    updatePadding(top = 2.dpToPx())
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            buttons.forEach { (label, action) ->
                addView(card.textView(Style.TEXT_SMALL, 255).apply {
                    setText(label)
                    setBackgroundResource(R.drawable.bg_stat_chip)
                    setPadding(12.dpToPx(), 6.dpToPx(), 12.dpToPx(), 6.dpToPx())
                    setOnClickListener { action() }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = 6.dpToPx() })
            }
        }
        into.addView(row)
        return row to titleView
    }
    fun ask(title: String, start: String, onSave: (String) -> Unit) {
        val input = EditText(context).apply {
            setText(start)
            setSingleLine()
            setSelection(text.length)
        }
        AppDialog(context)
            .setTitle(title)
            .setView(android.widget.FrameLayout(context).apply {
                setPadding(24.dpToPx(), 8.dpToPx(), 24.dpToPx(), 0)
                addView(input)
            })
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ -> input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onSave) }
            .show()
    }
    // To name: where it is from the address lookup, filled in once known
    suggestions.forEach { suggestion ->
        var near: String? = null
        fun nameIt() = ask(getString(R.string.places_name_title), near.orEmpty()) { name ->
            Places.name(context, suggestion, name)
            if (_binding != null) render()
        }
        fun show() = openMap(suggestion.lat, suggestion.lon, near ?: getString(R.string.places_new))
        val (rowView, titleView) = row(suggestionRows, getString(R.string.places_new), listOf(
            resources.getQuantityString(R.plurals.places_visits, suggestion.visits, suggestion.visits),
            resources.getQuantityString(R.plurals.day_count, suggestion.days, suggestion.days),
            duration(suggestion.ms),
        ).joinToString(" · "), null,
            buttons = listOf(R.string.places_name to { nameIt() }))
        // Tapping shows it on the map; the menu names it, shows it, or says it's not a place
        suggestionList.item(rowView, suggestionKey(suggestion), label = getString(R.string.places_new), onTap = { show() }, actions = listOf(
            HoldList.Action(getString(R.string.places_name)) { nameIt() },
            HoldList.Action(getString(R.string.open_in_map)) { show() },
            HoldList.Action(getString(R.string.places_not)) { dismissSuggestions(setOf(suggestionKey(suggestion))) },
        ))
        Thread {
            val name = runCatching { Places.nearName(context, suggestion.lat, suggestion.lon) }.getOrNull() ?: return@Thread
            titleView.post {
                if (!isAdded) return@post
                near = name
                titleView.text = getString(R.string.places_new_near, name)
            }
        }.start()
    }
    // Named: time there this month
    val monthStart = LocalDate.now().withDayOfMonth(1)
    named.forEach { place ->
        val month = days.filterKeys { it >= monthStart }.values
        val ms = month.sumOf { d -> d.stretches.filter { it.place == place.id }.sumOf { it.ms } }
        val went = month.count { d -> d.stretches.any { it.place == place.id } }
        val (rowView, _) = row(namedRows, place.name, listOf(getString(R.string.places_this_month, duration(ms)),
            resources.getQuantityString(R.plurals.day_count, went, went)).joinToString(" · "), place.color, buttons = emptyList())
        // Tapping shows it on the map; the menu renames, recolours, shows or removes it
        placeList.item(rowView, place.id, label = place.name, onTap = { openMap(place.lat, place.lon, place.name) }, actions = listOf(
            HoldList.Action(getString(R.string.rename)) {
                ask(getString(R.string.places_rename), place.name) { name ->
                    Places.rename(context, place.id, name)
                    if (_binding != null) render()
                }
            },
            HoldList.Action(getString(R.string.places_recolor)) {
                Places.recolor(context, place.id)
                if (_binding != null) render()
            },
            HoldList.Action(getString(R.string.open_in_map)) { openMap(place.lat, place.lon, place.name) },
            HoldList.Action(getString(R.string.remove)) { removePlaces(setOf(place.id)) },
        ))
    }
    if (suggestions.isNotEmpty()) card.subtitle(resources.getQuantityString(R.plurals.places_to_name, suggestions.size, suggestions.size))
    card.root.addView(list, card.root.indexOfChild(card.scene))
    card.scene.isVisible = false
}

/** What a suggestion is kept by in [StatPageFragment.suggestionList], so it's the same one after the page is drawn again */
private fun suggestionKey(suggestion: Places.Suggestion) = "${suggestion.lat},${suggestion.lon}"

/** Says the suggestions kept as [keys] aren't places: they're not suggested again */
internal fun StatPageFragment.dismissSuggestions(keys: Set<String>) {
    val context = requireContext()
    Places.suggestions(context).filter { suggestionKey(it) in keys }.forEach { Places.dismiss(context, it) }
    if (_binding != null) render()
}

/** Removes the named places [ids], after asking, as their time goes back to being out; through the unlock if lockdown turns on at any */
internal fun StatPageFragment.removePlaces(ids: Set<Int>) {
    val context = requireContext()
    val places = Places.places(context).filter { it.id in ids }
    if (places.isEmpty()) return
    val title = if (places.size == 1) getString(R.string.delete_what, places.first().name)
    else resources.getQuantityString(R.plurals.places_delete_n, places.size, places.size)
    val detail = getString(if (places.size == 1) R.string.places_delete_detail else R.string.places_delete_n_detail)
    AppDialog.confirmDelete(context, title, detail) {
        val remove = {
            places.forEach { Places.remove(context, it.id) }
            if (_binding != null) render()
        }
        val locked = app.olauncher.data.Prefs(context).lockdownPlaces
        if (places.any { it.id in locked }) LockdownGate(this).loosen(remove) else remove()
    }
}

/** Takes away a home's or work's Wi-Fi; through the unlock if lockdown turns on there */
internal fun StatPageFragment.removeHome(slot: Int) {
    val context = requireContext()
    lockdownPlaceChange(slot) {
        if (slot == Social.WORK) Social.setWork(context, null) else Social.setHome(context, slot, null)
        if (_binding != null) render()
    }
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
        if (Social.work(context) == null) card.showNote(getString(R.string.work_set_wifi))
        return
    }
    val arrive = recent.mapNotNull { d -> d.stretches.firstOrNull { it.place == Social.WORK }?.startTime?.toLocalTime()?.toSecondOfDay() }.average()
    val leave = recent.mapNotNull { d -> d.stretches.lastOrNull { it.place == Social.WORK }?.endTime?.toLocalTime()?.toSecondOfDay() }.average()
    tiles(card, getString(R.string.work_usual), listOf(
        duration(recent.sumOf { it.workMs } / recent.size) to getString(R.string.work_a_day),
        clock(java.time.LocalTime.ofSecondOfDay(arrive.toLong())) to getString(R.string.work_arrive),
        clock(java.time.LocalTime.ofSecondOfDay(leave.toLong())) to getString(R.string.work_leave),
    ))
}

/** Sets a home to the Wi-Fi you're on now, with a name, or takes it away. */
internal fun StatPageFragment.editHome(slot: Int, home: Social.Home?) {
    val context = requireContext()
    val ssid = Social.currentSsid(context)
    if (ssid == null && home == null) {
        AppDialog(context).setMessage(R.string.social_connect_first).setPositiveButton(R.string.okay, null).show()
        return
    }
    val name = EditText(context).apply {
        setText(home?.name ?: if (slot == Social.WORK) getString(R.string.work) else ssid)
        setSingleLine()
        setSelection(text.length)
    }
    val box = android.widget.FrameLayout(context).apply {
        setPadding(24.dpToPx(), 8.dpToPx(), 24.dpToPx(), 0)
        addView(name)
    }
    AppDialog(context)
        .setTitle(if (slot == Social.WORK) getString(R.string.work) else getString(R.string.social_home_n, slot + 1))
        .setMessage(if (ssid != null) getString(R.string.social_uses_wifi, ssid) else getString(R.string.social_keeps_wifi, home!!.ssid))
        .setView(box)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.save) { _, _ ->
            val wifi = ssid ?: home!!.ssid
            val place = Social.Home(wifi, name.text.toString().trim().ifEmpty { wifi })
            val save = {
                if (slot == Social.WORK) Social.setWork(context, place) else Social.setHome(context, slot, place)
                if (slot == Social.WORK) runCatching { Social.refresh(context) }
                if (_binding != null) render()
            }
            // Only a new Wi-Fi changes where lockdown's place is; renaming doesn't
            if (home != null && home.ssid != wifi) lockdownPlaceChange(slot, save) else save()
        }
        .show()
}

/** Today's time out, when you left, and the usual of the last [SOCIAL_DAYS] days under it. */
internal fun StatPageFragment.socialTodayCard(days: Map<LocalDate, Social.Day>) {
    val today = LocalDate.now()
    val day = days[today] ?: return
    val card = Card(getString(R.string.social_today))
    card.headline(duration(day.outMs), listOfNotNull(
        getString(R.string.social_out_today),
        day.outings.firstOrNull()?.let { getString(R.string.social_left_at, clock(it.startTime.toLocalTime())) },
        day.mainHome?.let { getString(R.string.social_at, homeName(it)) },
    ).joinToString(" · "))
    val recent = days.filterKeys { it > today.minusDays(SOCIAL_DAYS.toLong()) && it < today }
    if (recent.size < 2) return
    val firstOut = recent.values.mapNotNull { d -> d.outings.firstOrNull()?.let { offset(it.startTime, it.startTime.toLocalDate()) } }
    tiles(card, getString(R.string.social_usual, recent.size), listOf(
        duration(recent.values.map { it.outMs }.average().toLong()) to getString(R.string.social_tile_out),
        recent.values.count { it.stayedIn }.toString() to getString(R.string.social_tile_stayed_in),
        (firstOut.takeIf { it.isNotEmpty() }?.average()?.roundToInt()?.let(::offsetClock) ?: "–") to getString(R.string.social_tile_first_out),
    ))
}

/** The last [SOCIAL_DAYS] days as a line each through the day: out, at each home, or not known. */
internal fun StatPageFragment.socialTimelineCard(days: Map<LocalDate, Social.Day>) {
    val today = LocalDate.now()
    val dates = (SOCIAL_DAYS - 1 downTo 0).map { today.minusDays(it.toLong()) }.filter { days.containsKey(it) }
    if (dates.isEmpty()) return
    val card = Card(getString(R.string.social_when_out))
    card.subtitle(getString(R.string.last_days, SOCIAL_DAYS))
    card.keyItem(stat.color, getString(R.string.social_key_out))
    Social.homes(requireContext()).forEachIndexed { slot, home -> if (home != null) card.keyItem(homeColors[slot], home.name) }
    Social.work(requireContext())?.let { card.keyItem(homeColors[Social.WORK], it.name) }
    Places.places(requireContext()).forEach { card.keyItem(it.color, it.name) }
    card.describe = { key -> socialDayText(key as LocalDate, days.getValue(key)) }
    val zone = java.time.ZoneId.systemDefault()
    card.draw { s ->
        val labelSize = s.sp(12f)
        val left = s.textWidth("Wed 30", labelSize) + s.dp(10f)
        val row = s.dp(26f)
        val bar = s.dp(12f)
        var top = s.dp(16f)
        fun x(date: LocalDate, ms: Long) = left + (ms - date.atStartOfDay(zone).toInstant().toEpochMilli()) / 86_400_000f * (s.width - left)
        listOf(0, 6, 12, 18, 24).forEach { h ->
            val hx = left + h / 24f * (s.width - left)
            s.text(if (h == 24) "" else offsetClock(h * 60).replace(":00", ""), hx, s.sp(11f), faint(130), s.sp(11f),
                if (h == 0) Paint.Align.LEFT else Paint.Align.CENTER)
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
                    else -> if (Social.isNamed(stretch.place)) placeColor(stretch.place) else ColorUtils.setAlphaComponent(placeColor(stretch.place), 120)
                } ?: return@forEach
                s.rect(x(date, stretch.start), mid - bar / 2, maxOf(x(date, stretch.end), x(date, stretch.start) + s.dp(2f)), mid + bar / 2, color, s.dp(3f))
            }
            s.target(date, RectF(0f, top, s.width, top + row))
            top += row
        }
        s.height = top
    }
}

/**
 * A calendar month of houses, filled blue on days you stayed in (under an hour out), with arrows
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
            dates.forEachIndexed { i, date ->
                val place = i + lead
                val x = left + place % 7 * cell
                val y = gridTop + place / 7 * cell
                val day = days[date]
                val known = day != null && date < today
                val house = android.graphics.Path().apply {
                    moveTo(x + cell * 0.5f, y + cell * 0.12f)
                    lineTo(x + cell * 0.86f, y + cell * 0.44f)
                    lineTo(x + cell * 0.78f, y + cell * 0.44f)
                    lineTo(x + cell * 0.78f, y + cell * 0.86f)
                    lineTo(x + cell * 0.22f, y + cell * 0.86f)
                    lineTo(x + cell * 0.22f, y + cell * 0.44f)
                    lineTo(x + cell * 0.14f, y + cell * 0.44f)
                    close()
                }
                val numberY = y + cell * 0.74f
                when {
                    known && day!!.stayedIn -> {
                        s.path(house, blue)
                        s.text(date.dayOfMonth.toString(), x + cell / 2, numberY, 0xFF10141C.toInt(), s.sp(10f), bold = true)
                    }
                    known -> {
                        s.path(house, faint(200), s.dp(1.5f))
                        s.text(date.dayOfMonth.toString(), x + cell / 2, numberY, faint(170), s.sp(10f))
                    }
                    else -> {
                        s.path(house, faint(45), s.dp(1.2f))
                        s.text(date.dayOfMonth.toString(), x + cell / 2, numberY, faint(70), s.sp(10f))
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
 * Where you went: the day's recorded route on a small map (fix to fix), with arrows stepping days, or
 * every day at once (each its own colour, older ones fainter). Tapping the map opens it full screen.
 * While nothing's recorded and recording is off, a button to turn it on.
 */
internal fun StatPageFragment.socialRoutesCard() {
    val context = requireContext()
    val card = Card(getString(R.string.routes))
    val zone = ZoneId.systemDefault()
    val byDay = app.olauncher.helper.RouteMath.byDay(app.olauncher.helper.Routes.fixes(context), zone)
        .mapValues { app.olauncher.helper.RouteMath.route(it.value) }.filterValues { it.isNotEmpty() }
    if (byDay.isEmpty() && !app.olauncher.helper.Routes.recording(context)) {
        card.showNote(getString(R.string.routes_off))
        card.chipRow(listOf(getString(R.string.routes_record) to ink), null) {
            app.olauncher.helper.Routes.setRecording(context, true)
            render()
        }
        return
    }
    // Six, so the same weekday doesn't get the same colour every week
    val colors = listOf(Style.Palette.BLUE, Style.Palette.CORAL, Style.Palette.LIME, Style.Palette.PURPLE, Style.Palette.AMBER, Style.Palette.CYAN)
    val map = JMap.create(context, interactive = false).bind(viewLifecycleOwner)
    card.addMap(map, 220)
    var lines: List<MapShapes.Line> = emptyList()
    var label = ""
    map.view.setOnClickListener {
        if (lines.isNotEmpty()) MapFragment.open(this, getString(R.string.routes) + " · " + label, MapShapes(lines = lines))
    }
    fun draw() {
        val shown = periodNav(card, listOf(app.olauncher.helper.PeriodMode.DAY, app.olauncher.helper.PeriodMode.ALL),
            first = byDay.keys.firstOrNull(), redraw = ::draw)
        label = shown.label
        val all = shown.mode.span == app.olauncher.helper.PeriodMode.Span.ALL
        val showing = byDay.filterKeys { it in shown }.entries.sortedByDescending { it.key }
        // Keeps the map (and the full map's arguments) to a size it can draw
        val each = maxOf(2, ROUTE_POINTS / maxOf(1, showing.size))
        lines = showing.mapIndexed { rank, (date, points) ->
            val color = if (all) ColorUtils.setAlphaComponent(app.olauncher.helper.RouteMath.colorOf(date, colors),
                app.olauncher.helper.RouteMath.fade(rank, showing.size)) else stat.color
            MapShapes.Line(app.olauncher.helper.RouteMath.thin(points, each), color)
        }
        map.view.overlays.clear()
        // Each line goes under the ones drawn before it, so the newest day ends up on top
        lines.forEach { map.line(it.points, it.color, 3f) }
        if (!all) lines.firstOrNull()?.points?.let { points ->
            map.pin(points.first().first, points.first().second, faint(220))
            if (points.size > 1) map.pin(points.last().first, points.last().second, stat.color)
        }
        map.view.invalidate()
        map.view.isVisible = lines.isNotEmpty()
        if (lines.isEmpty()) card.showNote(getString(R.string.routes_none)) else card.note.isVisible = false
        map.fit(lines.flatMap { it.points }, 24)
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

/** Removing or moving a place lockdown turns on at loosens lockdown, so it needs the unlock while lockdown is on */
private fun StatPageFragment.lockdownPlaceChange(id: Int, change: () -> Unit) {
    if (id in app.olauncher.data.Prefs(requireContext()).lockdownPlaces) LockdownGate(this).loosen(change) else change()
}
