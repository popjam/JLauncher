package app.olauncher.ui

import android.Manifest
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.provider.CallLog
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.assistant.AssistantCards
import app.olauncher.data.MoodStore
import app.olauncher.helper.AppHabits
import app.olauncher.helper.AutoStats
import app.olauncher.helper.DayMapMath
import app.olauncher.helper.DayTimeline
import app.olauncher.helper.DayTimes
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.Formats
import app.olauncher.helper.JournalSummaries
import app.olauncher.helper.MassageSync
import app.olauncher.helper.Music
import app.olauncher.helper.People
import app.olauncher.helper.PeopleList
import app.olauncher.helper.Places
import app.olauncher.helper.Routes as RouteLog
import app.olauncher.helper.Sleep
import app.olauncher.helper.Social
import app.olauncher.helper.Spending
import app.olauncher.helper.StatInfo
import app.olauncher.helper.StatKind
import app.olauncher.helper.Steps
import app.olauncher.helper.Together
import app.olauncher.helper.Took
import app.olauncher.helper.Vibecoding
import app.olauncher.helper.Walks
import app.olauncher.helper.allStats
import app.olauncher.helper.bindFaceLabels
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.statAmount
import app.olauncher.t3.T3PhoneSettings
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object DayList {

    const val SOURCE = "day"
    private const val ARRANGE = "page.day"
    private const val LOOK_BACK_MS = 6 * 3600_000L
    private val TOTALS = listOf("screen total", "sleep total", "places", "people total", "purchases", "music total", "more totals", "map")

    @Volatile var facesOpen: Pair<LocalDate, String>? = null

    private fun dateOf(key: String) = runCatching { LocalDate.parse(key) }.getOrNull() ?: LocalDate.now()

    fun title(context: Context, date: LocalDate): String {
        val today = LocalDate.now()
        return when (date) {
            today -> context.getString(R.string.today)
            today.minusDays(1) -> context.getString(R.string.yesterday)
            else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "EEEE d MMMM" else "EEE d MMM yyyy", Locale.getDefault()))
        }
    }

    fun source() = DataLists.Source(
        title = { context, key -> title(context, dateOf(key)) },
        icon = { _, _ -> DayIcons.CALENDAR },
        parent = { f, key -> Routes.days(f, dateOf(key)) },
        settings = { f, _ -> Routes.settings(f, SettingsFragment.STATS) },
        arrangeName = { ARRANGE },
        searchable = { false },
        host = { context, key -> NavRoute(R.id.dayFragment, DayFragment.args(dateOf(key)), title(context, dateOf(key))) },
        load = { context, key -> rows(context, dateOf(key)) },
    )

    fun faceName(context: Context, stat: StatInfo, face: Int): String {
        val place = stat.faces.indexOf(face)
        stat.labels.getOrNull(place)?.takeIf { it.isNotEmpty() }?.let { return it }
        val resources = context.resources
        return when {
            stat.id == MoodStore.MOOD -> resources.getStringArray(R.array.mood_names)[face]
            stat.id == MoodStore.USAGE -> resources.getStringArray(R.array.usage_faces)[face]
            stat.isBlank(face) -> context.getString(R.string.none_taken)
            else -> resources.getStringArray(R.array.mood_names)[face]
        }
    }

    internal class Timed(val at: Long?, val row: DataRow)

    private fun openStat(f: Fragment, id: String) {
        Nav.open(f, R.id.statFragment, bundleOf(StatFragment.STAT_ID to id))
    }

    private fun reload(f: Fragment) {
        (f as? DataListPageFragment)?.reload()
    }

    internal class Piece(val timed: List<Timed> = emptyList(), val totals: List<DataRow> = emptyList())

    internal fun timeline(pieces: List<Piece?>): List<Timed> = DayTimeline.ordered(pieces.flatMap { it?.timed.orEmpty() }) { it.at }

    internal fun totals(pieces: List<Piece?>): List<DataRow> = pieces.flatMap { it?.totals.orEmpty() }

    private fun rows(context: Context, date: LocalDate): List<DataRow> {
        val took = Took("day $date read")
        val store = MoodStore(context)
        val data = took.step("mood") { store.load() }
        val stats = took.step("stats") { context.allStats(data) }
        val day = data.days[date.toString()]
        val (start, end) = Social.dayBounds(context, date)
        val open = facesOpen?.takeIf { it.first == date }?.second
        fun timed(block: (MutableList<Timed>) -> Unit) = Piece(mutableListOf<Timed>().also(block))
        fun under(block: Totals.() -> Unit) = Piece(totals = Totals(context, date, stats).apply(block).rows)
        val reads = listOf<Pair<String, () -> Piece>>(
            "answers" to { timed { answers(context, date, data, stats, day, it) } },
            "note" to { timed { note(context, date, day, it) } },
            "sleep" to { timed { sleep(context, date, start, end, stats, it) } },
            "places" to { places(context, date, start, end, stats) },
            "purchases" to { purchases(context, date, stats) },
            "calls" to { timed { calls(context, start, end, it) } },
            "appointments" to { timed { appointments(context, start, end, it) } },
            "music" to { timed { music(context, date, stats, it) } },
            "walks" to { timed { walks(context, start, end, it) } },
            "apps" to { timed { apps(context, start, end, it) } },
            "screen total" to { under { screen(day) } },
            "sleep total" to { under { sleep() } },
            "people total" to { under { people() } },
            "music total" to { under { music() } },
            "more totals" to { under { more() } },
            "map" to { under { map() } },
        )
        val read = Together.read(reads.map { (name, block) -> { took.step(name, block) } })
        reads.zip(read).filter { it.second == null }.forEach { android.util.Log.w("DayList", it.first.first) }
        took.log()
        val pieces = reads.map { it.first }.zip(read).toMap()
        val moments = timeline(read).map { RowPart.Moment(it.at?.let { at -> Formats.time(context, at) }, it.row) }
        val totals = totals(TOTALS.map { pieces[it] })
        AssistantCards.seen(context, ARRANGE, totals.map { it.key })
        val split = open?.let { id -> moments.indexOfFirst { it.row.key == "stat/$id" } }?.takeIf { it >= 0 }
        val times = moments.mapNotNull { it.time }
        val parts = if (split == null) listOf(part("timeline", RowPart.Timeline(moments)))
        else {
            val stat = stats.first { it.id == open }
            listOfNotNull(
                part("timeline", RowPart.Timeline(moments.take(split + 1), times = times)),
                part("faces", faces(date, stat, day?.face(stat.id))),
                moments.drop(split + 1).takeIf { it.isNotEmpty() }?.let { part("timeline2", RowPart.Timeline(it, times = times)) },
            )
        }
        return parts + totals
    }

    private fun part(key: String, part: RowPart) = DataRow(key, "", part = part)

    private fun sleep(context: Context, date: LocalDate, start: Long, end: Long, stats: List<StatInfo>, into: MutableList<Timed>) {
        val woke = Sleep.night(context, date)
        val zone = ZoneId.systemDefault()
        val stat = stats.firstOrNull { it.kind == StatKind.SLEEP }
        val tap: ((Fragment) -> Unit)? = stat?.let { s -> { f: Fragment -> openStat(f, s.id) } }
        fun add(key: String, at: Long, name: Int, value: String?) {
            into += Timed(at, DataRow(key, context.getString(name), StatIcons.SLEEP, stat?.color, value, onTap = tap, stamp = stat?.id.orEmpty()))
        }
        woke?.let { night ->
            add("woke", night.wake.atZone(zone).toInstant().toEpochMilli(), R.string.things_woke, Formats.duration(night.asleepMs))
        }
        listOfNotNull(woke, Sleep.night(context, date.plusDays(1))).map { it.bedtime.atZone(zone).toInstant().toEpochMilli() }
            .filter { DayTimeline.within(it, start, end) }
            .forEach { add("bed/$it", it, R.string.things_bed, null) }
    }

    private fun placeName(context: Context, place: Int) = when (place) {
        Social.UNKNOWN -> context.getString(R.string.social_unknown_place)
        Social.OUT -> context.getString(R.string.social_out_place)
        else -> Places.place(context, place)?.name ?: context.getString(R.string.social_out_place)
    }

    private fun placeRow(context: Context, key: String, place: Int, value: String): DataRow {
        val known = if (place == Social.OUT || place == Social.UNKNOWN) null else Places.place(context, place)
        return DataRow(key, placeName(context, place), ListIcons.PIN, known?.color ?: Style.Palette.SKY, value,
            open = known?.let { NavRoute(R.id.placePageFragment, PlacePageFragment.args(place), it.name) })
    }

    private fun places(context: Context, date: LocalDate, start: Long, end: Long, stats: List<StatInfo>): Piece {
        val known = Social.day(context, date)?.stretches.orEmpty().filter { it.place != Social.UNKNOWN }
        val timed = DayTimeline.stays(known.map { DayTimeline.Span(it.start, it.end, it.place) }, start, end)
            .map { s -> Timed(s.from, placeRow(context, "place/${s.from}", s.of, Formats.duration(s.to - s.from))) }
        val places = known.groupBy { it.place }.map { (place, list) -> place to list.sumOf { it.ms } }.sortedByDescending { it.second }
        return Piece(timed, Totals(context, date, stats).apply { places(places) }.rows)
    }

    private fun purchases(context: Context, date: LocalDate, stats: List<StatInfo>): Piece {
        val bought = Spending.purchases(context).filter { it.date == date }
        if (bought.isEmpty()) return Piece()
        val rows = PurchaseRows(context, among = bought)
        return Piece(bought.map { Timed(it.time, rows.row(it)) }, Totals(context, date, stats).apply { money(bought.sortedBy { it.time }) }.rows)
    }

    private fun calls(context: Context, start: Long, end: Long, into: MutableList<Timed>) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return
        context.contentResolver.query(CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.TYPE, CallLog.Calls.CACHED_NAME),
            "${CallLog.Calls.DATE} >= ? AND ${CallLog.Calls.DATE} < ?", arrayOf(start.toString(), end.toString()), null)?.use { c ->
            while (c.moveToNext()) {
                val at = c.getLong(0)
                val seconds = c.getLong(1)
                val missed = c.getInt(2) == CallLog.Calls.MISSED_TYPE
                val name = c.getString(3)?.takeIf { it.isNotBlank() }
                val what = context.getString(if (missed) R.string.things_missed else R.string.things_call)
                val key = name?.let { People.nameKey(it) }
                into += Timed(at, DataRow("call/$at", name ?: what, StatIcons.PHONE, key?.let { ListSources.personColor(it) },
                    if (missed) what.takeIf { name != null } else Formats.duration(seconds * 1000),
                    open = key?.let { NavRoute(R.id.personPageFragment, PersonPageFragment.args(it), name) }))
            }
        }
    }

    private fun appointments(context: Context, start: Long, end: Long, into: MutableList<Timed>) {
        MassageSync.appointments(context).filter { !it.cancelled }.forEach { a ->
            val at = a.start.toEpochMilli()
            if (!DayTimeline.within(at, start, end)) return@forEach
            into += Timed(at, DataRow("appointment/${a.id}", a.clientName, DayIcons.CALENDAR, null, a.treatment,
                open = NavRoute(R.id.massageAppointmentFragment, MassageAppointmentPageFragment.args(a.id), a.clientName)))
        }
    }

    private fun apps(context: Context, start: Long, end: Long, into: MutableList<Timed>) {
        val usage = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return
        val until = minOf(end, System.currentTimeMillis())
        if (until <= start) return
        app.olauncher.helper.ReadInputs.live()
        val read = usage.queryEvents(start - LOOK_BACK_MS, until) ?: return
        val event = UsageEvents.Event()
        val events = mutableListOf<AppHabits.Event>()
        while (read.hasNextEvent()) {
            read.getNextEvent(event)
            val kind = when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> AppHabits.Kind.RESUMED
                UsageEvents.Event.ACTIVITY_PAUSED -> AppHabits.Kind.PAUSED
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> AppHabits.Kind.SCREEN_OFF
                else -> continue
            }
            events += AppHabits.Event(event.timeStamp, kind, event.packageName.orEmpty())
        }
        val pm = context.packageManager
        val labels = HashMap<String, String>()
        fun label(pkg: String) = labels.getOrPut(pkg) { runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg) }
        val home = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).map { it.activityInfo.packageName }.toSet()
        DayTimeline.sessions(events, start, until) { it == context.packageName || it in home || label(it) in StatPageFragment.NOT_APPS }.forEach { s ->
            val name = label(s.pkg)
            into += Timed(s.from, DataRow("app/${s.from}", name, StatIcons.SCREEN, null, Formats.duration(s.to - s.from),
                open = NavRoute(R.id.appPageFragment, AppPageFragment.args(name), name)))
        }
    }

    private fun music(context: Context, date: LocalDate, stats: List<StatInfo>, into: MutableList<Timed>) {
        val day = Music.day(context, date) ?: return
        val stat = stats.firstOrNull { it.kind == StatKind.MUSIC }
        val zone = ZoneId.systemDefault()
        DayTimeline.music(day.hours).forEach { block ->
            into += Timed(DayTimeline.hourStart(date, block.hour, zone), DataRow("music/${block.hour}", context.getString(R.string.day_music), StatIcons.MUSIC,
                stat?.color, Formats.duration(block.ms), onTap = stat?.let { s -> { f: Fragment -> openStat(f, s.id) } }, stamp = stat?.id.orEmpty()))
        }
    }

    private fun walks(context: Context, start: Long, end: Long, into: MutableList<Timed>) {
        DayTimeline.walks(Walks.samples(context, start - LOOK_BACK_MS, end + LOOK_BACK_MS), start, end).forEach { w ->
            into += Timed(w.from, DataRow("walk/${w.from}", context.getString(R.string.things_walk), StatIcons.STEPS, null,
                context.getString(R.string.things_steps, Formats.count(w.steps))))
        }
    }

    private fun answers(context: Context, date: LocalDate, data: MoodStore.Data, stats: List<StatInfo>, day: MoodStore.Day?, into: MutableList<Timed>) {
        stats.forEach { stat ->
            val face = day?.face(stat.id)
            val mood = stat.id == MoodStore.MOOD
            if (!mood) {
                if (stat.id == MoodStore.USAGE || AutoStats.keyOf(context, stat.id) != null || context.statAmount(stat, date, day) != null) return@forEach
                if (face == null && data.stat(stat.id)?.daily != true) return@forEach
            }
            val color = if (face != null && !stat.isBlank(face)) stat.faceColor(context, face) else stat.color
            into += Timed(face?.let { DayTimes.at(context, date, stat.id) }, DataRow("stat/${stat.id}", stat.name, StatIcons.forStat(stat), color,
                face?.let { faceName(context, stat, it) } ?: "–",
                onTap = { f ->
                    facesOpen = (date to stat.id).takeIf { facesOpen != it }
                    reload(f)
                },
                onHold = { f -> openStat(f, stat.id) }, stamp = "$date/$face"))
        }
    }

    private fun note(context: Context, date: LocalDate, day: MoodStore.Day?, into: MutableList<Timed>) {
        val note = day?.note.orEmpty()
        val text = if (note.isBlank()) null else JournalSummaries.get(context, date, note) ?: DayTimeline.shortNote(note, T3PhoneSettings.journalWords(context))
        into += Timed(text?.let { DayTimes.at(context, date, DayTimes.NOTE) }, DataRow("note", text ?: context.getString(R.string.things_note),
            StatIcons.BOOK, null, "–".takeIf { text == null }, wrap = true,
            stamp = note, onTap = { f -> f.openNote(date, fromDay = true) }, lock = { JournalRows.route(date) },
            actions = JournalRows.noteActions(context, date, note, ::reload)))
    }

    private fun faces(date: LocalDate, stat: StatInfo, chosen: Int?) = RowPart.Custom { page ->
        val context = page.requireContext()
        val levels = if (stat.wearsAvatar) Faces.levels(context) else null
        fun close() {
            facesOpen = null
            reload(page)
        }
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dpToPx(), 6.dpToPx(), 16.dpToPx(), 8.dpToPx())
            background = GradientDrawable().apply { setColor(ColorUtils.setAlphaComponent(context.getColorFromAttr(R.attr.primaryColor), 14)) }
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                stat.faces.forEach { face ->
                    addView(PixelFaceView(context).apply {
                        mood = face
                        if (!stat.wearsAvatar) color = stat.faceColor(context, face)
                        wear(levels)
                        alpha = if (chosen == null || chosen == face) 1f else 0.3f
                        contentDescription = faceName(context, stat, face)
                        setOnClickListener {
                            MoodStore(context).setFace(date, stat.id, if (chosen == face) null else face)
                            close()
                        }
                    }, LinearLayout.LayoutParams(0, (if (levels == null) 44 else 54).dpToPx(), 1f))
                }
            })
            if (stat.labels.any { it.isNotEmpty() }) {
                val labels = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                bindFaceLabels(labels, stat.faces.map { faceName(context, stat, it) }, stat.faces.map { if (chosen == null || chosen == it) 1f else 0.45f })
                addView(labels, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            tapAwayCloses(this, ::close)
        }
    }

    fun tapAwayCloses(view: View, close: () -> Unit) {
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            private var page: PullDismissLayout? = null
            private val away = { x: Float, y: Float ->
                val outside = page?.covers(view, x, y) == false
                if (outside) close()
                outside
            }

            override fun onViewAttachedToWindow(v: View) {
                page = generateSequence(v.parent) { it.parent }.filterIsInstance<PullDismissLayout>().firstOrNull()
                page?.tapAway = away
            }

            override fun onViewDetachedFromWindow(v: View) {
                if (page?.tapAway === away) page?.tapAway = null
                page = null
            }
        })
    }

    private fun listTap(id: String, title: Int, icon: String, rows: () -> List<DataRow>): (Fragment) -> Unit = { f ->
        val context = f.requireContext()
        Nav.open(f, DataLists.snapshot(context, id, context.getString(title), icon, rows()))
    }

    private class Totals(private val context: Context, private val date: LocalDate, private val stats: List<StatInfo>) {

        val rows = mutableListOf<DataRow>()

        private fun stat(kind: StatKind): ((Fragment) -> Unit)? = stats.firstOrNull { it.kind == kind }?.let { s -> { f: Fragment -> openStat(f, s.id) } }

        private fun key(title: Int, n: Int = 1) = context.getString(title) + if (n > 1) "#$n" else ""

        private fun add(key: String, name: String, icon: String, value: String?, stamp: Any = "", tap: ((Fragment) -> Unit)? = null) {
            rows += DataRow(key, name, icon, null, value, onTap = tap, stamp = stamp)
        }

        fun screen(day: MoodStore.Day?) {
            val total = day?.totalUsageMs ?: return
            val screen = stat(StatKind.SCREEN)
            add(key(R.string.screen_time), context.getString(R.string.screen_time), StatIcons.SCREEN, Formats.duration(total), tap = screen)
            day.deviceMs["mac"]?.takeIf { it > 0 }?.let { add(key(R.string.screen_time, 2), context.getString(R.string.device_mac), StatIcons.LAPTOP, Formats.duration(it), tap = screen) }
            day.deviceMs["tv"]?.takeIf { it > 0 }?.let { add(key(R.string.screen_time, 3), context.getString(R.string.device_tv), StatIcons.TV, Formats.duration(it), tap = screen) }
            day.topApp?.let { app ->
                rows += DataRow(key(R.string.screen_time, 4), app, StatIcons.PHONE, null, Formats.duration(day.topAppMs ?: 0),
                    open = NavRoute(R.id.appPageFragment, AppPageFragment.args(app), app))
            }
        }

        fun sleep() {
            Sleep.night(context, date)?.let { add(key(R.string.day_sleep), context.getString(R.string.day_sleep), StatIcons.SLEEP, Formats.duration(it.asleepMs), tap = stat(StatKind.SLEEP)) }
        }

        fun places(places: List<Pair<Int, Long>>) {
            if (places.isNotEmpty()) add(key(R.string.day_places), context.getString(R.string.day_places), ListIcons.PIN, Formats.count(places.size), places,
                listTap("day.places/$date", R.string.day_places, ListIcons.PIN) { places.map { (place, ms) -> placeRow(context, place.toString(), place, Formats.duration(ms)) } })
        }

        fun people() {
            val day = People.day(context, date) ?: return
            val one = PeopleList.byPerson(mapOf(date to day))
                .mapNotNull { (who, d) -> d[date]?.takeIf { it.total > 0 }?.let { who to it.total } }.sortedByDescending { it.second }
            if (one.isNotEmpty()) {
                add(key(R.string.day_people), context.getString(R.string.day_people), ListIcons.PERSON, Formats.count(one.size), one,
                    listTap("day.people/$date", R.string.day_people, StatIcons.CHAT) {
                        val names = PeopleList.names(ListSources.peopleDays(context))
                        one.map { (who, total) -> DataRow(who, names[who] ?: who, ListIcons.PERSON, ListSources.personColor(who), Formats.count(total),
                            open = NavRoute(R.id.personPageFragment, PersonPageFragment.args(who))) }
                    })
            }
            day.messages.takeIf { it > 0 }?.let {
                add(key(R.string.day_people, 2), context.getString(R.string.things_messages), StatIcons.CHAT, Formats.count(it), tap = stat(StatKind.PEOPLE))
            }
        }

        fun money(bought: List<Spending.Purchase>) {
            val which = bought.map { listOf(it.time, it.cents, it.text, it.brandName, it.essential, it.manualCategory) }
            val list = listTap("day.money/$date", R.string.day_money, StatIcons.MONEY) { PurchaseRows(context).let { rows -> bought.map { rows.row(it) } } }
            add(key(R.string.day_money), context.getString(R.string.day_money), StatIcons.MONEY, Formats.money(bought.filter { !it.essential }.sumOf { it.cents }), which, list)
            bought.filter { it.essential }.sumOf { it.cents }.takeIf { it > 0 }?.let {
                add(key(R.string.day_money, 2), context.getString(R.string.things_essentials), StatIcons.MONEY, Formats.money(it), which, list)
            }
        }

        fun music() {
            val music = Music.day(context, date) ?: return
            add(key(R.string.day_music), context.getString(R.string.day_music), StatIcons.MUSIC, Formats.duration(music.ms), music.plays to music.artists,
                listTap("day.music/$date", R.string.day_music, StatIcons.MUSIC) {
                    music.plays.entries.sortedByDescending { it.value }.map { (track, n) ->
                        val (title, artist) = Music.splitTrack(track)
                        DataRow(track, listOf(title, artist).filter { it.isNotEmpty() }.joinToString(" · "), StatIcons.MUSIC, null,
                            context.resources.getQuantityString(R.plurals.music_plays, n, n))
                    }.ifEmpty { music.artists.entries.sortedByDescending { it.value }.map { (a, ms) -> DataRow(a, a, StatIcons.MUSIC, null, Formats.duration(ms)) } }
                })
        }

        fun more() {
            Steps.days(context)[date]?.let { add(key(R.string.day_more), context.getString(R.string.steps_title), StatIcons.STEPS, Formats.count(it)) }
            Vibecoding.day(context, date)?.takeIf { it.minutes > 0 }?.let { v ->
                add(key(R.string.day_more, 2), context.getString(R.string.day_vibecoding), StatIcons.CODE, Formats.duration(v.minutes * 60_000L), tap = stat(StatKind.VIBECODING))
            }
            DeviceTime.day(context, DeviceTime.Device.MAC, date)?.takeIf { it.first != null }?.let { d ->
                val times = listOfNotNull(d.first, d.last).joinToString("–") { runCatching { Formats.time(context, LocalTime.parse(it)) }.getOrDefault(it) }
                add(key(R.string.day_more, 3), context.getString(R.string.day_mac_from), StatIcons.LAPTOP, times)
            }
        }

        fun map() {
            if (!RouteLog.recording(context)) return
            val zone = ZoneId.systemDefault()
            val fixes = RouteLog.fixes(context, date.atStartOfDay(zone).toInstant().toEpochMilli(), date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            val route = DayMapMath.route(fixes, date, zone)
            if (route.isNotEmpty()) add(key(R.string.day_where), context.getString(R.string.things_map), ListIcons.PIN, null, route.size) { f ->
                MapFragment.open(f, f.getString(R.string.day_where) + " · " + title(f.requireContext(), date),
                    MapShapes(lines = listOf(MapShapes.Line(route, Style.Palette.SKY))))
            }
        }
    }
}
