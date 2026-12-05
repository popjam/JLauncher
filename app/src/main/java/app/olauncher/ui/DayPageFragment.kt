package app.olauncher.ui

import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.updatePadding
import androidx.navigation.fragment.findNavController
import app.olauncher.helper.Formats
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.Music
import app.olauncher.helper.Sleep
import app.olauncher.helper.Social
import app.olauncher.helper.Spending
import app.olauncher.helper.StatInfo
import app.olauncher.helper.StatKind
import app.olauncher.helper.Steps
import app.olauncher.helper.Vibecoding
import app.olauncher.helper.allStats
import app.olauncher.helper.bindFaceLabels
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.statAmount
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Everything about one day together, and a way to change it: the top card edits the mood (or the stat
 * tapped in the list under it) and the note, then what was filled in by itself (screen time on each
 * device, sleep, where the day went, purchases, music, steps and vibecoding). One of [DayFragment]'s
 * pages; holding a stat opens its page.
 */
class DayPageFragment : CardPageFragment() {

    private lateinit var cardList: LinearLayout
    override val cards: LinearLayout get() = cardList

    /** Its cards can be moved and hidden, the same on every day */
    override val arrangeName = "page.day"
    private lateinit var title: TextView
    private lateinit var store: MoodStore
    private lateinit var date: LocalDate
    private lateinit var scroll: ScrollView

    /** The stat the top card edits: Mood until another is tapped */
    private var editing: String = MoodStore.MOOD

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        store = MoodStore(context)
        date = arguments?.getString(DayFragment.DATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        cardList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(top = 4.dpToPx(), bottom = 64.dpToPx())
        }
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val header = pageHeader(context, null, "") { findNavController().popBackStack() }.also { h ->
            // The day's name goes in the header's title
            title = (h as LinearLayout).getChildAt(h.childCount - 1) as TextView
            title.textSize = Style.TEXT_LARGE
        }
        return FrameLayout(context).apply {
            isClickable = true
            addView(ScrollView(context).also { scroll = it }.apply {
                overScrollMode = View.OVER_SCROLL_NEVER
                isVerticalScrollBarEnabled = false
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    updatePadding(top = 40.dpToPx())
                    addView(header)
                    addView(cardList)
                })
            })
        }
    }

    /** Drawn as soon as it's made, so a day swiped to (built beside the one showing) is already there */
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        app.olauncher.helper.VoiceNotes.addListener(voiceAdded)
        render()
    }

    /** Drawn again on coming back only if the stats changed meanwhile (on a stat's page, say) */
    override fun onResume() {
        super.onResume()
        // Cards moved on another day meanwhile are put the same way
        if (store.lastSaved() != renderedAt) render() else arrangeCards()
        showWhereMap()
    }

    /** When the stats it was drawn from were saved */
    private var renderedAt = -1L

    override fun onDestroyView() {
        whereMap = null
        whereHolder = null
        app.olauncher.helper.VoiceNotes.removeListener(voiceAdded)
        super.onDestroyView()
    }

    private fun render() {
        renderedAt = store.lastSaved()
        val data = store.load()
        val stats = requireContext().allStats(data)
        val day = data.days[date.toString()]
        val today = LocalDate.now()
        title.text = when (date) {
            today -> getString(R.string.today)
            today.minusDays(1) -> getString(R.string.yesterday)
            else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "EEEE d MMMM" else "EEE d MMM yyyy", Locale.getDefault()))
        }
        cardList.removeAllViews()
        shownStats = stats
        topCard(stats, day)
        statsCard(stats, day)
        screenCard(day)
        sleepCard()
        placesCard()
        whereCard()
        moneyCard()
        musicCard()
        moreCard()
        arrangeCards()
    }

    // --- What was written down, and can be changed ---

    /**
     * The picked stat's faces (Mood's at first), the one that day standing out, with their labels;
     * tapping one sets it, tapping it again clears it. The day's note under them.
     */
    private fun topCard(stats: List<StatInfo>, day: MoodStore.Day?) {
        val context = requireContext()
        val stat = stats.firstOrNull { it.id == editing } ?: stats.firstOrNull { it.id == MoodStore.MOOD } ?: return
        val card = Card(stat.name, icon = StatIcons.forStat(stat), iconColor = stat.color)
        // Back to Mood from another stat
        if (stat.id != MoodStore.MOOD) {
            card.subtitle(getString(R.string.day_back_to_mood))
            card.headerEnd.getChildAt(0)?.setOnClickListener {
                editing = MoodStore.MOOD
                render()
            }
        }
        card.scene.visibility = View.GONE
        val chosen = day?.face(stat.id)
        val faces = stat.faces
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            faces.forEach { face ->
                addView(PixelFaceView(context).apply {
                    mood = face
                    // Counted stats (medicines, coffee and the like) in their own shades
                    if (stat.medicine || stat.kind == StatKind.SLEEP) color = stat.faceColor(context, face)
                    alpha = if (chosen == null || chosen == face) 1f else 0.3f
                    contentDescription = faceName(stat, face)
                    setOnClickListener {
                        store.setFace(date, stat.id, if (chosen == face) null else face)
                        render()
                    }
                }, LinearLayout.LayoutParams(0, 44.dpToPx(), 1f))
            }
        })
        if (stat.labels.any { it.isNotEmpty() } || stat.id != MoodStore.MOOD) {
            val labels = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            bindFaceLabels(labels, faces.map { faceName(stat, it) }, faces.map { if (chosen == null || chosen == it) 1f else 0.45f })
            body.addView(labels, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 4.dpToPx() })
        }
        card.addBody(body)
        val note = day?.note.orEmpty()
        // The note, in a box that scrolls once it's long; tapping it opens the note on its own page to
        // read and write, holding it records
        val noteText = TextView(context, null, 0, R.style.TextSmall).apply {
            text = note
            hint = getString(R.string.day_note_hint)
            textSize = Style.TEXT_TITLE
            setTextColor(ink)
            setHintTextColor(faint(110))
            setLineSpacing(3.dpToPx().toFloat(), 1.05f)
            setPadding(14.dpToPx(), 12.dpToPx(), 14.dpToPx(), 12.dpToPx())
            isClickable = true
            setOnClickListener {
                openNote(date, fromDay = true)
            }
            setOnLongClickListener {
                recordVoiceNote(date)
                true
            }
        }
        card.root.addView(CappedScrollView(context, 280.dpToPx()).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
            background = GradientDrawable().apply {
                cornerRadius = Style.radiusSmall
                setColor(faint(18))
            }
            clipToOutline = true
            addView(noteText)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 14.dpToPx()
        })
        card.root.addView(endRow(voiceButton(ink) { recordVoiceNote(date) }), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 8.dpToPx()
        })
    }

    /** Spoken words, already added to the day's note in the store ([VoiceNotes.writeOut]): shown here too */
    private val voiceAdded: (LocalDate, String) -> Unit = { day, _ -> if (day == date && view != null) render() }

    /** Every stat with its face that day; tapping one edits it in the top card, holding one opens its page */
    private fun statsCard(stats: List<StatInfo>, day: MoodStore.Day?) {
        val context = requireContext()
        val card = Card(getString(R.string.day_stats))
        card.scene.visibility = View.GONE
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        stats.forEach { stat ->
            val face = day?.face(stat.id)
            // Screen time is counted, not picked
            val editable = stat.id != MoodStore.USAGE
            val value = when {
                stat.id == MoodStore.USAGE -> day?.totalUsageMs?.let { duration(it) }
                else -> context.statAmount(stat, date, day) ?: face?.let { faceName(stat, it) }
            }
            list.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 9.dpToPx(), 0, 9.dpToPx())
                if (stat.id == editing) background = GradientDrawable().apply {
                    cornerRadius = Style.radiusSmall
                    setColor(faint(22))
                } else if (editable) setBackgroundResource(android.R.drawable.list_selector_background)
                setPadding(8.dpToPx(), 9.dpToPx(), 8.dpToPx(), 9.dpToPx())
                addView(View(context).apply { background = StatIcons.drawable(StatIcons.forStat(stat), stat.color, 16.dpToPx()) },
                    LinearLayout.LayoutParams(16.dpToPx(), 16.dpToPx()).apply { marginEnd = 12.dpToPx() })
                addView(card.textView(Style.TEXT_BODY, 235).apply { text = stat.name }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (face != null && stat.id != MoodStore.USAGE && !stat.isBlank(face)) addView(View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(stat.faceColor(context, face))
                    }
                }, LinearLayout.LayoutParams(9.dpToPx(), 9.dpToPx()).apply { marginEnd = 8.dpToPx() })
                addView(card.textView(Style.TEXT_BODY, if (value == null) 90 else 190).apply { text = value ?: "–" })
                if (editable) setOnClickListener {
                    editing = stat.id
                    render()
                    scroll.post { scroll.smoothScrollTo(0, 0) }
                }
                setOnLongClickListener {
                    openStat(stat.id)
                    true
                }
            })
        }
        card.root.addView(list, card.root.indexOfChild(card.scene))
    }

    private fun faceName(stat: StatInfo, face: Int): String {
        val place = stat.faces.indexOf(face)
        stat.labels.getOrNull(place)?.takeIf { it.isNotEmpty() }?.let { return it }
        return when {
            stat.id == MoodStore.MOOD -> resources.getStringArray(R.array.mood_names)[face]
            stat.id == MoodStore.USAGE -> resources.getStringArray(R.array.usage_faces)[face]
            stat.isBlank(face) -> getString(R.string.none_taken)
            else -> resources.getStringArray(R.array.mood_names)[face]
        }
    }

    // --- What filled itself in ---

    /** The stats as last drawn, for the cards below to open their stat's page */
    private var shownStats = emptyList<StatInfo>()

    /** Tapping the card opens the page of the stat of [kind], if it's one of the stats */
    private fun Card.opensStat(kind: StatKind) {
        val id = shownStats.firstOrNull { it.kind == kind }?.id ?: return
        root.setOnClickListener { openStat(id) }
    }

    /** Screen time on each device, and the phone's top app */
    private fun screenCard(day: MoodStore.Day?) {
        val total = day?.totalUsageMs ?: return
        val card = Card(getString(R.string.screen_time), icon = StatIcons.SCREEN, iconColor = faint(200))
        card.opensStat(StatKind.SCREEN)
        card.headline(duration(total), day.topApp?.let { app -> getString(R.string.day_top_app, app, duration(day.topAppMs ?: 0)) } ?: "")
        val rows = listOfNotNull(
            day.usageMs?.let { Triple(StatIcons.PHONE, getString(R.string.device_phone), it) },
            day.deviceMs["mac"]?.takeIf { it > 0 }?.let { Triple(StatIcons.LAPTOP, getString(R.string.device_mac), it) },
            day.deviceMs["tv"]?.takeIf { it > 0 }?.let { Triple(StatIcons.TV, getString(R.string.device_tv), it) },
        )
        rows(card, rows.map { (icon, name, ms) -> Triple(icon, name, duration(ms)) })
    }

    /** The night that ended this morning */
    private fun sleepCard() {
        val night = Sleep.nights(requireContext())[date] ?: return
        val card = Card(getString(R.string.day_sleep), icon = StatIcons.SLEEP, iconColor = faint(200))
        card.opensStat(StatKind.SLEEP)
        card.headline(duration(night.asleepMs), getString(R.string.sleep_span, clock(night.bedtime.toLocalTime()), clock(night.wake.toLocalTime())))
        card.scene.visibility = View.GONE
    }

    /** Where the day went: a bar from midnight to midnight in each place's colour, and the time at each */
    private fun placesCard() {
        val context = requireContext()
        val day = Social.days(context)[date] ?: return
        fun name(place: Int) = when (place) {
            Social.UNKNOWN -> getString(R.string.social_unknown_place)
            Social.OUT -> getString(R.string.social_out_place)
            else -> app.olauncher.helper.Places.place(context, place)?.name ?: getString(R.string.social_out_place)
        }
        fun color(place: Int) = when (place) {
            Social.UNKNOWN -> faint(50)
            Social.OUT -> Style.Palette.SKY
            else -> app.olauncher.helper.Places.place(context, place)?.color ?: Style.Palette.SKY
        }
        val card = Card(getString(R.string.day_places), icon = StatIcons.SOCIAL, iconColor = faint(200))
        card.opensStat(StatKind.SOCIAL)
        val (start, end) = Social.dayBounds(context, date)
        val length = (end - start).toFloat()
        val stretches = day.stretches
        card.describe = { key ->
            val s = stretches[key as Int]
            listOf(name(s.place), Formats.timeRange(context, s.startTime.toLocalTime(), s.endTime.toLocalTime()), duration(s.ms)).joinToString("\n")
        }
        card.draw { sc ->
            val h = sc.dp(22f)
            sc.rect(0f, 0f, sc.width, h, faint(18), sc.dp(6f))
            stretches.forEachIndexed { i, s ->
                val x1 = (s.start - start) / length * sc.width
                val x2 = (s.end - start) / length * sc.width
                sc.rect(x1, 0f, maxOf(x2, x1 + sc.dp(2f)), h, color(s.place), sc.dp(4f))
                sc.target(i, RectF(x1, 0f, maxOf(x2, x1 + sc.dp(8f)), h + sc.dp(6f)))
            }
            listOf(0, 6, 12, 18).map { h -> h to Formats.hour(requireContext(), h) }.forEach { (hour, label) ->
                sc.text(label, hour / 24f * sc.width + sc.dp(2f), h + sc.dp(16f), faint(140), sc.sp(11f), android.graphics.Paint.Align.LEFT)
            }
            sc.height = h + sc.dp(22f)
        }
        val totals = stretches.groupBy { it.place }.mapValues { (_, list) -> list.sumOf { it.ms } }.entries.sortedByDescending { it.value }
        totals.forEach { (place, ms) -> card.keyItem(color(place), "${name(place)} · ${duration(ms)}") }
    }

    // --- Where you went: the day's route on a map, with the places' ranges ---

    /** The map, made the first time the page shows (a day only built beside the one showing loads no tiles) */
    private var whereMap: JMap? = null
    /** Where the map goes in the card, and what it draws */
    private var whereHolder: FrameLayout? = null
    private var whereRoute: List<Pair<Double, Double>> = emptyList()
    private var whereBubbles: List<Pair<app.olauncher.helper.DayMapMath.Bubble, Int>> = emptyList()

    /**
     * While Record routes is on, the day's route on a map, and each place with a location as its range.
     * Tapping the map opens it full screen; holding a place's range opens that place's page.
     */
    private fun whereCard() {
        whereHolder = null
        val context = requireContext()
        if (!app.olauncher.helper.Routes.recording(context)) return
        val route = app.olauncher.helper.DayMapMath.route(app.olauncher.helper.Routes.fixes(context), date, ZoneId.systemDefault())
        if (route.isEmpty()) return
        whereRoute = route
        whereBubbles = if (!app.olauncher.helper.Routes.placesOnDayMap(context)) emptyList()
        else app.olauncher.helper.Places.all(context).mapNotNull { p ->
            val lat = p.lat ?: return@mapNotNull null
            val lon = p.lon ?: return@mapNotNull null
            app.olauncher.helper.DayMapMath.Bubble(p.id, lat, lon, p.range) to p.color
        }
        val card = Card(getString(R.string.day_where), icon = StatIcons.STEPS, iconColor = faint(200))
        card.scene.visibility = View.GONE
        val holder = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = 12f * resources.displayMetrics.density
                setColor(faint(16))
            }
            clipToOutline = true
            contentDescription = getString(R.string.day_where)
        }
        card.root.addView(holder, card.root.indexOfChild(card.scene), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 200.dpToPx()).apply { topMargin = 4.dpToPx() })
        whereHolder = holder
        if (isResumed) showWhereMap()
    }

    /** Puts the map in the card (making it the first time) and draws the day on it */
    private fun showWhereMap() {
        val holder = whereHolder ?: return
        val context = context ?: return
        val map = whereMap ?: JMap.create(context, interactive = false).bind(viewLifecycleOwner).also { whereMap = it }
        if (map.view.parent === holder) return
        (map.view.parent as? ViewGroup)?.removeView(map.view)
        map.view.overlays.clear()
        whereBubbles.forEach { (b, color) -> map.range(b.lat, b.lon, b.metres, color) }
        // The route over the ranges, the pins over both
        map.line(whereRoute, ROUTE_COLOR, 3f).also { line -> map.view.overlays.remove(line); map.view.overlays.add(line) }
        whereRoute.first().let { map.pin(it.first, it.second, faint(220)) }
        if (whereRoute.size > 1) whereRoute.last().let { map.pin(it.first, it.second, ROUTE_COLOR) }
        map.fit(whereRoute, 24)
        map.view.setOnClickListener {
            MapFragment.open(this, getString(R.string.day_where) + " · " + title.text, MapShapes(
                circles = whereBubbles.map { (b, color) -> MapShapes.Circle(b.lat, b.lon, b.metres, color) },
                lines = listOf(MapShapes.Line(whereRoute, ROUTE_COLOR))))
        }
        map.onHold = { at ->
            // A finger's width around each centre counts, however small the range is drawn
            val perMetre = map.view.projection.metersToPixels(1f, at.latitude, map.view.zoomLevelDouble).toDouble()
            val touch = if (perMetre > 0) 24.dpToPx() / perMetre else 0.0
            val bubble = app.olauncher.helper.DayMapMath.bubbleAt(whereBubbles.map { it.first }, at.latitude, at.longitude, touch)
            if (bubble != null) Nav.open(this, R.id.placePageFragment, PlacePageFragment.args(bubble.id))
            bubble != null
        }
        holder.addView(map.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** What was bought, with what counts towards Money spent */
    private fun moneyCard() {
        val purchases = Spending.purchases(requireContext()).filter { it.date == date }
        if (purchases.isEmpty()) return
        val card = Card(getString(R.string.day_money), icon = StatIcons.MONEY, iconColor = faint(200))
        card.opensStat(StatKind.MONEY)
        val spent = purchases.filter { !it.essential }.sumOf { it.cents }
        val essentials = purchases.filter { it.essential }.sumOf { it.cents }
        card.headline(money(spent), listOfNotNull(getString(R.string.spent).lowercase(Locale.getDefault()),
            essentials.takeIf { it > 0 }?.let { getString(R.string.plus_essentials, money(it)) }).joinToString(" · "))
        rows(card, purchases.sortedBy { it.time }.map { p ->
            val time = clock(Instant.ofEpochMilli(p.time).atZone(ZoneId.systemDefault()).toLocalTime())
            Triple(null, p.merchant + (if (p.essential) " · " + getString(R.string.essential) else ""), money(p.cents) + "  " + time)
        })
    }

    /** How long, and who */
    private fun musicCard() {
        val day = Music.days(requireContext())[date] ?: return
        val card = Card(getString(R.string.day_music), icon = StatIcons.MUSIC, iconColor = faint(200))
        card.opensStat(StatKind.MUSIC)
        card.headline(duration(day.ms), day.artists.maxByOrNull { it.value }?.key?.let { getString(R.string.day_mostly, it) } ?: "")
        val tracks = day.plays.entries.sortedByDescending { it.value }.take(3).map { (key, n) ->
            val (title, artist) = Music.splitTrack(key)
            Triple(null, listOf(title, artist).filter { it.isNotEmpty() }.joinToString(" · "), resources.getQuantityString(R.plurals.music_plays, n, n))
        }
        val artists = day.artists.entries.sortedByDescending { it.value }.take(3).map { (a, ms) -> Triple(null, a, duration(ms)) }
        rows(card, tracks.ifEmpty { artists })
    }

    /** Steps, the Mac's and TV's first and last use, and vibecoding */
    private fun moreCard() {
        val context = requireContext()
        val rows = listOfNotNull(
            Steps.days(context)[date]?.let { Triple(StatIcons.STEPS, getString(R.string.steps_title), String.format(Locale.getDefault(), "%,d", it)) },
            Vibecoding.days(context)[date]?.takeIf { it.minutes > 0 }?.let { v ->
                Triple(StatIcons.CODE, getString(R.string.day_vibecoding), duration(v.minutes * 60_000L) + " · " + resources.getQuantityString(R.plurals.day_prompts, v.prompts, v.prompts))
            },
            DeviceTime.days(context, DeviceTime.Device.MAC)[date]?.takeIf { it.first != null }?.let { d ->
                Triple(StatIcons.LAPTOP, getString(R.string.day_mac_from), listOfNotNull(d.first, d.last).joinToString("–") { runCatching { clock(java.time.LocalTime.parse(it)) }.getOrDefault(it) })
            },
        )
        if (rows.isEmpty()) return
        val card = Card(getString(R.string.day_more))
        rows(card, rows)
    }

    /** Rows of an icon (or none), a name and a value on the right, in place of a drawing */
    private fun rows(card: Card, rows: List<Triple<String?, String, String>>) {
        if (rows.isEmpty()) {
            card.scene.visibility = View.GONE
            return
        }
        val context = requireContext()
        card.scene.visibility = View.GONE
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        rows.forEach { (icon, name, value) ->
            list.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 6.dpToPx(), 0, 6.dpToPx())
                if (icon != null) addView(View(context).apply { background = StatIcons.drawable(icon, faint(190), 15.dpToPx()) },
                    LinearLayout.LayoutParams(15.dpToPx(), 15.dpToPx()).apply { marginEnd = 12.dpToPx() })
                addView(card.textView(Style.TEXT_BODY, 230).apply {
                    text = name
                    isSingleLine = true
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(card.textView(Style.TEXT_SMALL, 160).apply {
                    text = value
                    updatePadding(left = 10.dpToPx())
                })
            })
        }
        card.root.addView(list, card.root.indexOfChild(card.scene))
    }
}

/** The colour of the route on a day's map */
private val ROUTE_COLOR get() = Style.Palette.SKY
