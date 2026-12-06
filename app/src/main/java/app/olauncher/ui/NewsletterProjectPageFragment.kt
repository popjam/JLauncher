package app.olauncher.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.updatePadding
import app.olauncher.R
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.Formats
import app.olauncher.helper.NewsletterIssues
import app.olauncher.helper.NewsletterSchedule
import app.olauncher.helper.NewsletterShelf
import app.olauncher.helper.NewsletterShelf.CardKind
import app.olauncher.helper.NewsletterSync
import app.olauncher.helper.NewsletterSync.Status
import app.olauncher.helper.dpToPx
import app.olauncher.helper.showToast
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.concurrent.thread

/**
 * The Newsletter project's page (the Reddit newsletter the PC makes), in bubbles: Run (how a run is
 * going or the last one went, and buttons to run Daily, Weekly or a Custom run), Schedule (repeat and
 * one-off runs, done by the PC's bridge), Shelf (the newest issues as books: tap to open, hold to pick
 * some to delete, Show more for all of them) and Subreddits (the profile's list, to change future
 * runs); then its vibecoding cards. Schedule, Shelf and Subreddits each have their own Daily / Weekly
 * (/ Custom) toggle. Its settings are in Settings › Projects › Newsletter (hold the header).
 *
 * The database is read when the page shows (at most every 30 seconds), every few seconds while a run
 * goes, and for a while after asking the PC for something.
 */
class NewsletterProjectPageFragment : VibeProjectPageFragment() {

    companion object {
        /** The newsletter project's name ([ProjectRegistry]; vibecoding's "Reddit-Newsletter" is one of its aliases) */
        const val VIBE_NAME = "Newsletter"
        fun args() = bundleOf(PROJECT to VIBE_NAME)

        internal const val PREFS = "newsletter_library"
        private const val REFRESH_MS = 30_000L

        /** When the database was last read, by any newsletter page */
        private var lastFetch = 0L

        /** When the PC was last asked for something from another page (the Custom run): the page then looks often for a while */
        private var askedAt = 0L

        fun asked() {
            askedAt = System.currentTimeMillis()
        }

        /** "Daily", "Weekly", "Custom" */
        fun profileName(context: android.content.Context, profile: String?) = when (profile) {
            NewsletterSync.DAILY -> context.getString(R.string.newsletter_daily)
            NewsletterSync.WEEKLY -> context.getString(R.string.newsletter_weekly)
            NewsletterSync.CUSTOM -> context.getString(R.string.newsletter_custom)
            NewsletterSync.SHARED -> context.getString(R.string.newsletter_shared)
            null -> ""
            else -> profile.replaceFirstChar { it.titlecase(Locale.getDefault()) }
        }

        /** Issues deleted on the phone that the database may still list for a while */
        internal fun deleted(context: android.content.Context): Set<String> =
            context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getStringSet("deleted", emptySet()).orEmpty()

        internal fun setDeleted(context: android.content.Context, files: Set<String>) =
            context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().putStringSet("deleted", files).apply()

        /** [profile]'s issues on the shelf, newest first ([NewsletterShelf.issues]) */
        internal fun issues(context: android.content.Context, profile: String, snapshot: NewsletterSync.Snapshot? = NewsletterSync.cached(context)) =
            NewsletterShelf.issues(snapshot?.issues.orEmpty(), NewsletterIssues.downloaded(context), deleted(context), profile)
    }

    override val arrangeName = "page.project.newsletter"

    /** Holding the header: Settings › Projects › Newsletter */
    override val settingsRoute get() = Routes.itemSettings(this, SettingsFragment.PROJECTS, ProjectRegistry.NEWSLETTER)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Opened as the Newsletter page (no project named): it's the newsletter's
        if (arguments?.containsKey(PROJECT) != true) arguments = (arguments ?: Bundle()).apply { putString(PROJECT, VIBE_NAME) }
        super.onCreate(savedInstanceState)
    }

    private val prefs by lazy { requireContext().getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE) }

    /** The profile [card] is on: each card has its own toggle */
    private fun profileOf(card: CardKind) = NewsletterShelf.profileOf(card, prefs.getString(NewsletterShelf.prefKey(card), null))

    private fun setProfile(card: CardKind, profile: String) = prefs.edit().putString(NewsletterShelf.prefKey(card), profile).apply()

    private var snapshot: NewsletterSync.Snapshot? = null
    private var failed = false

    private val handler = Handler(Looper.getMainLooper())
    private val poll = Runnable { refresh(force = true) }
    private var fastUntil = 0L

    // --- Reading the database ---

    override fun onResume() {
        super.onResume()
        // What any newsletter page last read (a settings change reads it again)
        NewsletterSync.cached(requireContext())?.let { snapshot = it }
        val now = System.currentTimeMillis()
        if (now - askedAt < 45_000L) {
            fastUntil = askedAt + 45_000L
            handler.postDelayed(poll, 3_000L)
        } else refresh(force = false)
    }

    override fun onPause() {
        handler.removeCallbacks(poll)
        handler.removeCallbacks(downloadTick)
        endSelect()
        super.onPause()
    }

    private fun refresh(force: Boolean) {
        handler.removeCallbacks(poll)
        val context = context?.applicationContext ?: return
        if (!NewsletterSync.paired(context)) return
        val running = snapshot?.status?.running == true
        if (!force && !running && System.currentTimeMillis() - lastFetch < REFRESH_MS) return
        lastFetch = System.currentTimeMillis()
        thread {
            val result = runCatching { NewsletterSync.fetch(context) }
            handler.post {
                result.onSuccess { snapshot = it; failed = false }.onFailure { failed = true }
                if (!isResumed) return@post
                forgetDeleted()
                redrawOwn()
                val now = snapshot?.status?.running == true
                val fast = System.currentTimeMillis() < fastUntil
                if (now || fast) handler.postDelayed(poll, if (fast) 4_000L else 10_000L)
            }
        }
    }

    // --- The cards ---

    /** Each of this page's own cards, by name, to draw one again in its place */
    private val own = mutableMapOf<String, View>()

    private val builders: List<Pair<String, (Int) -> Card>>
        get() = listOf("run" to ::runCard, "schedule" to ::scheduleCard, "shelf" to ::shelfCard, "subreddits" to ::subredditsCard)

    override fun ownCards() {
        own.clear()
        covers.clear()
        if (snapshot == null) snapshot = NewsletterSync.cached(requireContext())
        builders.forEach { (key, build) -> place(key, build) }
    }

    /** Draws the card [key] with [build] where it was (or at the end), replacing it */
    private fun place(key: String, build: (Int) -> Card) {
        val old = own[key]
        val at = old?.let { cards.indexOfChild(it) } ?: -1
        if (old != null) cards.removeView(old)
        own[key] = build(at).root
    }

    /** Draws this page's own cards again (after reading the database, or a change), the vibecoding ones staying */
    private fun redrawOwn() {
        if (view == null || own.isEmpty()) return
        val y = pageScroll()?.scrollY ?: 0
        covers.clear()
        builders.forEach { (key, build) -> place(key, build) }
        arrangeCards()
        pageScroll()?.let { s -> s.post { s.scrollTo(0, y) } }
        if (NewsletterIssues.downloads.isNotEmpty()) {
            handler.removeCallbacks(downloadTick)
            handler.post(downloadTick)
        }
    }

    /** Draws just the card [key] again in its place */
    private fun redrawCard(key: String) {
        if (view == null) return
        builders.firstOrNull { it.first == key }?.let { (k, build) -> place(k, build) }
    }

    /**
     * A card with its own Daily / Weekly (/ Custom) toggle ([kind]): [fill] draws its [body] for the
     * profile picked, now and after each change; only this card changes.
     */
    private fun profileCard(title: String, at: Int, kind: CardKind, premeasure: Boolean = true, fill: (Card, LinearLayout, String) -> Unit): Card {
        val card = Card(title, at)
        card.premeasure = premeasure
        val body = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        card.addBody(body)
        fun show(profile: String) {
            if (!isAdded) return
            body.removeAllViews()
            fill(card, body, profile)
        }
        fun draw() {
            if (!isAdded) return
            val profile = profileOf(kind)
            card.segmentText(kind.options.map { profileName(requireContext(), it) }, kind.options.indexOf(profile)) { picked ->
                setProfile(kind, kind.options[picked])
                if (kind == CardKind.SHELF) endSelect()
                draw()
            }
            // Pre-measuring only redraws the body — never writes prefs or cancels Shelf selection
            card.states = CardStates(kind.options.size, show = { show(kind.options[it]) }, restore = { show(profileOf(kind)) })
            show(profile)
        }
        draw()
        return card
    }

    // --- Run ---

    private fun runCard(at: Int): Card {
        val context = requireContext()
        val card = Card(getString(R.string.newsletter_run), at)
        if (!NewsletterSync.paired(context)) {
            card.rowsList(listOf(line(getString(R.string.newsletter_needs_pairing)),
                row(getString(R.string.lockdown), null) { Nav.open(this, Routes.settings(this, SettingsFragment.LOCKDOWN)) }))
            return card
        }
        val snap = snapshot
        val status = snap?.status
        val running = status?.running == true
        val rows = mutableListOf<View?>()
        if (running && status != null) rows.add(progressView(status))
        lastRunText(status)?.let { rows.add(line(it)) }
        pcAwayText(snap)?.let { rows.add(line(it)) }
        if (failed) rows.add(line(getString(R.string.newsletter_cant_reach)))
        if (rows.isNotEmpty()) card.rowsList(rows)
        if (running) card.buttons(card.secondaryButton(getString(R.string.newsletter_stop)) { askStop() })
        else card.buttons(
            card.button(getString(R.string.newsletter_daily)) { askRun(NewsletterSync.DAILY) },
            card.button(getString(R.string.newsletter_weekly)) { askRun(NewsletterSync.WEEKLY) },
            card.button(getString(R.string.newsletter_custom)) { Nav.open(this, NewsletterCustomRunFragment.route(context)) },
        )
        return card
    }

    /** The bar and where it's got, while [status]'s run goes */
    private fun progressView(status: Status): View {
        val context = requireContext()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4.dpToPx(), 12.dpToPx(), 4.dpToPx(), 12.dpToPx())
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(small(progressText(status), 220).apply { textSize = Style.TEXT_BODY },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(small("${status.percent}%", 220))
            })
            addView(bar(status.percent), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 4.dpToPx()).apply { topMargin = 10.dpToPx() })
        }
    }

    private fun bar(percent: Int): View {
        val context = requireContext()
        val radius = 2.dpToPx().toFloat()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 100f
            background = GradientDrawable().apply { setColor(faint(40)); cornerRadius = radius }
            addView(View(context).apply { background = GradientDrawable().apply { setColor(cardColor()); cornerRadius = radius } },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, percent.coerceIn(0, 100).toFloat()))
        }
    }

    /** "Daily · r/news · 3 of 20 · 4m" */
    private fun progressText(status: Status): String {
        val where = NewsletterSync.fetching(status)?.let { (name, n, of) -> getString(R.string.newsletter_fetching, name, n, of) }
            ?: when (status.stage) {
                "book" -> getString(R.string.newsletter_stage_book)
                "send" -> getString(R.string.newsletter_stage_send)
                else -> getString(R.string.newsletter_stage_starting)
            }
        val minutes = if (status.startedAt > 0) ((System.currentTimeMillis() - status.startedAt) / 60_000L).coerceAtLeast(0) else 0
        val text = getString(R.string.newsletter_progress, where, Formats.minutes(minutes.toInt()))
        return if (status.profile != null) "${profileName(requireContext(), status.profile)} · $text" else text
    }

    private fun lastRunText(status: Status?): String? {
        if (status == null || status.running || status.profile == null) return null
        val name = profileName(requireContext(), status.profile).lowercase(Locale.getDefault())
        val at = if (status.finishedAt > 0) whenText(status.finishedAt) else ""
        return when (status.state) {
            // Made, but the PC's Google Drive hasn't taken it yet (emailed or not)
            "sent" -> when {
                status.waitingForDrive -> getString(R.string.newsletter_last_waiting_drive, name)
                status.emailed -> getString(R.string.newsletter_last_sent, name, at)
                else -> getString(R.string.newsletter_last_made, name, at)
            }
            "failed" -> getString(R.string.newsletter_last_failed, name, at) + (status.message?.let { "\n$it" } ?: "")
            "stopped" -> getString(R.string.newsletter_last_stopped, name, at)
            "expired" -> getString(R.string.newsletter_last_expired, name)
            else -> null
        }
    }

    private fun pcAwayText(snap: NewsletterSync.Snapshot?): String? {
        val seen = snap?.pcSeen ?: return null
        if (seen > 0 && System.currentTimeMillis() - seen < NewsletterSync.PC_AWAY_MS) return null
        return if (seen > 0) getString(R.string.newsletter_pc_away, whenText(seen)) else getString(R.string.newsletter_pc_never)
    }

    private fun askRun(profile: String) {
        val context = requireContext()
        val settings = NewsletterSync.settingsOf(context, profile, snapshot)
        Sheet(context)
            .setTitle(getString(R.string.newsletter_send_ask, profileName(context, profile).lowercase(Locale.getDefault())))
            .apply { settings?.let { setMessage(describe(it)) } }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.newsletter_send) { _, _ -> send { NewsletterSync.run(it, profile) } }
            .show()
    }

    private fun askStop() {
        Sheet(requireContext())
            .setMascot(Mascot.WARNING)
            .setTitle(R.string.newsletter_stop_ask)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.newsletter_stop) { _, _ -> send { NewsletterSync.stop(it) } }
            .show()
    }

    /** Does [action] with the database off the main thread, then looks again often for a while (the PC looks every 10 seconds) */
    private fun send(action: (android.content.Context) -> Unit) {
        val context = requireContext().applicationContext
        thread {
            val ok = runCatching { action(context) }.isSuccess
            handler.post {
                if (!ok) context.showToast(R.string.newsletter_cant_reach)
                fastUntil = System.currentTimeMillis() + 45_000L
                if (isResumed) handler.postDelayed(poll, 4_000L)
            }
        }
    }

    /** "61 subreddits · top · day" */
    private fun describe(settings: org.json.JSONObject): String {
        val count = NewsletterSync.subreddits(settings).size
        val defaults = settings.optJSONObject("reddit")?.optJSONObject("defaults")
        val sort = defaults?.optString("sort").orEmpty()
        val timeframe = defaults?.optString("timeframe").orEmpty()
        val subs = resources.getQuantityString(R.plurals.newsletter_subreddits, count, count)
        val context = requireContext()
        return when {
            sort == "top" || sort == "controversial" -> "$subs · ${NewsletterSync.choiceLabel(context, "sort", sort)} · ${NewsletterSync.choiceLabel(context, "timeframe", timeframe)}"
            sort.isNotEmpty() -> "$subs · ${NewsletterSync.choiceLabel(context, "sort", sort)}"
            else -> subs
        }
    }

    // --- Schedule ---

    private fun schedule(profile: String): NewsletterSchedule = snapshot?.schedules?.get(profile) ?: NewsletterSchedule()

    private fun scheduleCard(at: Int): Card {
        val context = requireContext()
        if (!NewsletterSync.paired(context)) {
            val card = Card(getString(R.string.nl_schedule), at)
            card.rowsList(listOf(line(getString(R.string.newsletter_needs_pairing))))
            return card
        }
        val card = profileCard(getString(R.string.nl_schedule), at, CardKind.SCHEDULE) { _, body, profile -> fillSchedule(body, profile) }
        card.buttons(card.secondaryButton(getString(R.string.nl_add_run)) { addOnce(profileOf(CardKind.SCHEDULE)) })
        return card
    }

    private fun fillSchedule(body: LinearLayout, profile: String) {
        val context = requireContext()
        val s = schedule(profile)
        val now = NewsletterSchedule.now()
        val rows = mutableListOf<View?>()
        rows.add(settingRow(getString(R.string.nl_repeat), repeatName(s.repeat), about = getString(R.string.info_nl_repeat)) { pickRepeat(profile, s) })
        if (s.repeat == NewsletterSchedule.Repeat.WEEKLY) rows.add(settingRow(getString(R.string.nl_day), dayName(s.weekday), level = 1) {
            val days = DayOfWeek.values().toList()
            Sheet(context).setMascot(Mascot.SETTINGS).setTitle(getString(R.string.nl_day))
                .setSingleChoiceItems(days.map { dayName(it) }.toTypedArray(), days.indexOf(s.weekday)) { d, i ->
                    d.dismiss()
                    saveRepeat(profile, s.copy(weekday = days[i]))
                }.show()
        })
        if (s.repeat != NewsletterSchedule.Repeat.OFF) rows.add(settingRow(getString(R.string.nl_time), clock(s.time), level = 1) {
            Sheet.pickTime(context, getString(R.string.nl_time), s.minutes) { saveRepeat(profile, s.copy(minutes = it)) }
        })
        s.upcoming(now).forEach { (id, time) ->
            rows.add(settingRow(getString(R.string.nl_run_once), dateTimeText(time), about = getString(R.string.info_nl_once)) { askRemoveOnce(profile, id, time) })
        }
        s.next(now)?.let { rows.add(line(getString(R.string.nl_next_run) + " · " + dateTimeText(it))) }
        body.addView(rowsView(rows))
    }

    private fun repeatName(repeat: NewsletterSchedule.Repeat) = getString(when (repeat) {
        NewsletterSchedule.Repeat.OFF -> R.string.nl_repeat_off
        NewsletterSchedule.Repeat.DAILY -> R.string.nl_repeat_daily
        NewsletterSchedule.Repeat.WEEKLY -> R.string.nl_repeat_weekly
    })

    private fun dayName(day: DayOfWeek) = day.getDisplayName(TextStyle.FULL, Locale.getDefault())

    private fun pickRepeat(profile: String, s: NewsletterSchedule) {
        val options = NewsletterSchedule.Repeat.values().toList()
        Sheet(requireContext()).setMascot(Mascot.SETTINGS).setTitle(getString(R.string.nl_repeat))
            .setSingleChoiceItems(options.map { repeatName(it) }.toTypedArray(), options.indexOf(s.repeat)) { d, i ->
                d.dismiss()
                saveRepeat(profile, s.copy(repeat = options[i]))
            }.show()
    }

    /** Shows [next] at once and writes it; on failure says so and reads the database again */
    private fun saveRepeat(profile: String, next: NewsletterSchedule) {
        updateSchedule(profile) { next.copy(once = it.once) }
        write({ NewsletterSync.saveRepeat(it, profile, next) })
    }

    private fun addOnce(profile: String) {
        val context = requireContext()
        val soon = ZonedDateTime.now().plusMinutes(10)
        Sheet.pickDate(context, getString(R.string.nl_run_on), soon.toLocalDate(), min = LocalDate.now(), max = LocalDate.now().plusYears(1)) { date ->
            Sheet.pickTime(context, getString(R.string.nl_run_at), soon.hour * 60 + soon.minute) { minutes ->
                val time = date.atTime(minutes / 60, minutes % 60).atZone(ZoneId.systemDefault())
                if (!time.isAfter(ZonedDateTime.now())) return@pickTime context.showToast(R.string.nl_in_past)
                val at = time.toInstant().toEpochMilli()
                val temp = "new-$at"
                updateSchedule(profile) { it.copy(once = it.once + (temp to at)) }
                write({ c ->
                    val id = NewsletterSync.addOnce(c, profile, at)
                    handler.post { updateSchedule(profile, redraw = false) { it.copy(once = it.once - temp + (id to at)) } }
                })
            }
        }
    }

    private fun askRemoveOnce(profile: String, id: String, time: ZonedDateTime) {
        Sheet(requireContext())
            .setMascot(Mascot.WARNING)
            .setTitle(R.string.nl_remove_run)
            .setMessage(dateTimeText(time))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.remove) { _, _ ->
                updateSchedule(profile) { it.copy(once = it.once - id) }
                if (!id.startsWith("new-")) write({ NewsletterSync.removeOnce(it, profile, id) })
            }
            .setDestructive()
            .show()
    }

    /** Changes the page's copy of [profile]'s schedule (until the database is read again), drawing the Schedule card again */
    private fun updateSchedule(profile: String, redraw: Boolean = true, change: (NewsletterSchedule) -> NewsletterSchedule) {
        val snap = snapshot ?: NewsletterSync.Snapshot(null, emptyMap(), emptyList(), 0L)
        val next = change(snap.schedules[profile] ?: NewsletterSchedule())
        snapshot = NewsletterSync.Snapshot(snap.status, snap.profiles, snap.issues, snap.pcSeen, snap.schedules + (profile to next))
        if (redraw) redrawCard("schedule")
    }

    /** Writes something to the database off the main thread; on failure says so and reads it again */
    private fun write(action: (android.content.Context) -> Unit) {
        val context = requireContext().applicationContext
        thread {
            if (runCatching { action(context) }.isFailure) handler.post {
                context.showToast(R.string.newsletter_cant_reach)
                if (isResumed) refresh(force = true)
            }
        }
    }

    // --- Shelf ---

    /** Once the PC no longer lists an issue deleted here, it needn't be remembered */
    private fun forgetDeleted() {
        val context = context ?: return
        val listed = snapshot?.issues?.map { it.file }?.toSet() ?: return
        val gone = deleted(context)
        val still = gone.filter { it in listed }.toSet()
        if (still != gone) setDeleted(context, still)
    }

    private val covers = mutableMapOf<String, IssueCoverView>()
    private val picked = linkedSetOf<String>()
    private var selecting = false

    private fun shelfCard(at: Int): Card = profileCard(getString(R.string.nl_shelf), at, CardKind.SHELF, premeasure = false) { card, body, profile ->
        val all = issues(requireContext(), profile, snapshot)
        val (shown, more) = NewsletterShelf.shelf(all)
        covers.clear()
        if (shown.isEmpty()) {
            body.addView(line(getString(if (failed) R.string.newsletter_cant_reach else R.string.newsletter_no_issues)).apply { gravity = Gravity.CENTER })
        } else body.addView(shelf(shown))
        card.showMore(if (more) DataLists.route(requireContext(), NewsletterIssueList.SOURCE, profile) else null)
    }

    /** The newest books standing on a shelf, three to the shelf */
    private fun shelf(issues: List<NewsletterSync.Issue>): View {
        val context = requireContext()
        val gap = 10.dpToPx()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 4.dpToPx(), 0, 6.dpToPx())
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(gap, 0, gap, 0)
                (0 until NewsletterShelf.SHOWN).forEach { c ->
                    val issue = issues.getOrNull(c)
                    val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (c > 0) marginStart = gap }
                    // An empty place keeps the books the same size
                    if (issue == null) addView(View(context), params) else addView(cover(issue), params)
                }
            })
            addView(View(context).apply { background = IssueCoverView.shelfDrawable(context, darkPage) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, IssueCoverView.SHELF_DP.dpToPx()))
        }
    }

    private fun cover(issue: NewsletterSync.Issue): View {
        val context = requireContext()
        val view = IssueCoverView(context).apply {
            shelved = true
            fillFrom(context, issue)
            progress = NewsletterIssues.downloads[issue.file]
            ticked = if (selecting) issue.file in picked else null
            setOnClickListener { if (selecting) toggle(issue.file) else openIssue(issue) }
            setOnLongClickListener {
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                if (selecting) toggle(issue.file) else startSelect(issue.file)
                true
            }
        }
        covers[issue.file] = view
        return view
    }

    /** Downloads under way move their covers' bars */
    private val downloadTick = object : Runnable {
        override fun run() {
            if (!isAdded) return
            covers.forEach { (file, cover) -> NewsletterIssues.downloads[file]?.let { if (cover.progress != it) cover.progress = it } }
            if (NewsletterIssues.downloads.isNotEmpty()) handler.postDelayed(this, 150L)
        }
    }

    /** The issue to open once the Drive folder has been picked */
    private var afterFolder: NewsletterSync.Issue? = null
    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        val context = requireContext().applicationContext
        // Write too, so issues deleted here go from Drive as well
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            .onFailure { runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        DeviceTime.setFolder(context, uri)
        afterFolder?.let { download(it) }
        afterFolder = null
        if (isResumed) redrawOwn()
    }

    /** Opens [issue]'s subreddit list, downloading it first if it's only on Drive */
    private fun openIssue(issue: NewsletterSync.Issue) {
        val context = requireContext()
        if (NewsletterIssues.isDownloaded(context, issue.file)) {
            Nav.open(this, R.id.newsletterSubredditsFragment, NewsletterSubredditsFragment.args(issue.profile, issue.file))
            return
        }
        if (NewsletterIssues.downloads.containsKey(issue.file)) return
        download(issue)
    }

    private fun download(issue: NewsletterSync.Issue) {
        val context = requireContext()
        if (!NewsletterIssues.hasFolder(context)) {
            afterFolder = issue
            context.showToast(R.string.newsletter_pick_folder)
            pickFolder.launch(null)
            return
        }
        NewsletterIssues.download(context, issue.file, issue.size) { ok ->
            if (!isResumed) return@download
            if (ok) openIssue(issue) else {
                context.showToast(R.string.newsletter_not_on_drive)
                redrawOwn()
            }
        }
        covers[issue.file]?.progress = -1f
        handler.removeCallbacks(downloadTick)
        handler.post(downloadTick)
    }

    // --- Picking issues to delete ---

    private var bar: View? = null
    private var barCount: TextView? = null

    private fun startSelect(first: String) {
        selecting = true
        picked.clear()
        picked.add(first)
        selectLock(true)
        showBar()
        tickCovers()
    }

    /** While selecting covers nothing else moves the page: its own pull, and the pager of projects around it */
    private fun selectLock(on: Boolean) {
        (view as? PullDismissLayout)?.locked = on
        var parent = view?.parent
        while (parent != null) {
            if (parent is androidx.viewpager2.widget.ViewPager2) parent.isUserInputEnabled = !on
            if (parent is PullDismissLayout) parent.locked = on
            parent = parent.parent
        }
    }

    private fun toggle(file: String) {
        if (!picked.add(file)) picked.remove(file)
        if (picked.isEmpty()) return endSelect()
        tickCovers()
        updateBar()
    }

    private fun endSelect() {
        if (!selecting) return
        selecting = false
        picked.clear()
        selectLock(false)
        (bar?.parent as? ViewGroup)?.removeView(bar)
        bar = null
        tickCovers()
    }

    private fun tickCovers() = covers.forEach { (file, cover) -> cover.ticked = if (selecting) file in picked else null }

    /** "2 selected   Delete   ✕" at the top of the screen, like a list's select bar */
    private fun showBar() {
        val activity = activity as? Activity ?: return
        val root = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
        (bar?.parent as? ViewGroup)?.removeView(bar)
        val context = requireContext()
        fun action(text: String, onTap: () -> Unit) = TextView(context, null, 0, R.style.TextSmall).apply {
            this.text = text
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            gravity = Gravity.CENTER
            setPadding(14.dpToPx(), 10.dpToPx(), 14.dpToPx(), 10.dpToPx())
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { onTap() }
        }
        val label = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            setTypeface(typeface, Typeface.BOLD)
        }
        barCount = label
        val view = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = Style.radiusLarge
                setColor(Style.panel(darkPage))
                setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, 60))
            }
            elevation = 8.dpToPx().toFloat()
            setPadding(18.dpToPx(), 2.dpToPx(), 4.dpToPx(), 2.dpToPx())
            isClickable = true
            addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(action(getString(R.string.action_delete)) { askDelete(picked.toList()) })
            addView(action("✕") { endSelect() }.apply { contentDescription = getString(R.string.cancel) })
        }
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
            setMargins(12.dpToPx(), 40.dpToPx(), 12.dpToPx(), 0)
        })
        bar = view
        updateBar()
    }

    private fun updateBar() {
        barCount?.text = getString(R.string.n_selected, picked.size)
    }

    private fun askDelete(files: List<String>) {
        if (files.isEmpty()) return
        NewsletterIssueList.confirmDelete(requireContext(), files) {
            endSelect()
            redrawCard("shelf")
        }
    }

    // --- Subreddits ---

    private fun subredditsCard(at: Int): Card {
        val card = profileCard(getString(R.string.nl_subreddits), at, CardKind.SUBREDDITS) { _, body, profile ->
            val settings = NewsletterSync.settingsOf(requireContext(), profile, snapshot)
            val subs = settings?.let { NewsletterSync.subreddits(it) }.orEmpty()
            val open = { Nav.open(this, R.id.newsletterSubredditsFragment, NewsletterSubredditsFragment.args(profile, null)) }
            // The icons (or why there are none), and how many, under the title; tapped for the list
            if (subs.isNotEmpty()) {
                body.addView(iconStrip(subs.map { it.name }).apply { setOnClickListener { open() } })
                body.addView(line(resources.getQuantityString(R.plurals.newsletter_subreddits, subs.size, subs.size)).apply {
                    setPadding(4.dpToPx(), 0, 4.dpToPx(), 4.dpToPx())
                    setOnClickListener { open() }
                })
            } else body.addView(line(getString(R.string.nl_no_settings)))
        }
        card.root.setOnClickListener { Nav.open(this, R.id.newsletterSubredditsFragment, NewsletterSubredditsFragment.args(profileOf(CardKind.SUBREDDITS), null)) }
        return card
    }

    /** [rows] split by thin lines, like the other outlined cards */
    private fun rowsView(rows: List<View?>): LinearLayout = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        dividerDrawable = rowDivider()
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        rows.filterNotNull().forEach { addView(it) }
    }

    /** [rows] in the card's body, split by thin lines; returns their list */
    private fun Card.rowsList(rows: List<View?>): LinearLayout = rowsView(rows).also { addBody(it) }

    /** The first subreddits' icons in a row, as many as fit */
    private fun iconStrip(names: List<String>): View {
        val context = requireContext()
        val size = 22.dpToPx()
        val gap = 10.dpToPx()
        return object : LinearLayout(context) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                // Only whole icons: as many as the width takes
                val fits = ((MeasureSpec.getSize(widthSpec) - paddingLeft - paddingRight + gap) / (size + gap)).coerceAtLeast(0)
                for (i in 0 until childCount) getChildAt(i).visibility = if (i < fits) View.VISIBLE else View.GONE
                super.onMeasure(widthSpec, heightSpec)
            }
        }.apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(4.dpToPx(), 4.dpToPx(), 4.dpToPx(), 8.dpToPx())
            names.take(24).forEach { name ->
                addView(View(context).apply { background = StatIcons.drawable(NewsletterArt.icon(name), NewsletterArt.color(name), size) },
                    LinearLayout.LayoutParams(size, size).apply { marginEnd = gap })
            }
        }
    }

    // --- Pieces ---

    private fun whenText(ms: Long): String {
        val time = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())
        val clock = clock(time.toLocalTime())
        return if (time.toLocalDate() == LocalDate.now()) clock else "${time.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))} $clock"
    }

    /** "Sat 6 Dec, 14:30" (or "Today, 14:30") */
    private fun dateTimeText(time: ZonedDateTime): String {
        val local = time.withZoneSameInstant(ZoneId.systemDefault())
        val day = if (local.toLocalDate() == LocalDate.now()) getString(R.string.today) else dateText(local.toLocalDate())
        return "$day, ${clock(local.toLocalTime())}"
    }

    private fun small(text: String, alpha: Int) = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = Style.TEXT_SMALL
        setTextColor(faint(alpha))
        updatePadding(top = 2.dpToPx())
    }

    private fun line(text: String) = small(text, 150).apply {
        textSize = Style.TEXT_BODY
        setLineSpacing(0f, 1.15f)
        setPadding(4.dpToPx(), 12.dpToPx(), 4.dpToPx(), 12.dpToPx())
    }

    private fun row(title: String, value: String?, faded: Boolean = false, onTap: () -> Unit): View =
        settingRow(title, value, faded = faded, onTap = onTap)
}
