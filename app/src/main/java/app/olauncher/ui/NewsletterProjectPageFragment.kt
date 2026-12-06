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
 * The Newsletter project's page (the Reddit newsletter the PC makes), in bubbles: Run (Daily | Weekly,
 * which every bubble follows; run now or stop, and how far a run has got), Schedule (repeat and
 * one-off runs, done by the PC's bridge), Shelf (the issues as covers: tap to open, hold to pick some
 * to delete), Subreddits (the profile's list, to change future runs) and Settings; then its
 * vibecoding cards.
 *
 * The database is read when the page shows (at most every 2 minutes, or with Refresh), every few
 * seconds while a run goes, and for a while after asking the PC for something.
 */
class NewsletterProjectPageFragment : VibeProjectPageFragment() {

    companion object {
        /** The newsletter project's name ([ProjectRegistry]; vibecoding's "Reddit-Newsletter" is one of its aliases) */
        const val VIBE_NAME = "Newsletter"
        fun args() = bundleOf(PROJECT to VIBE_NAME)

        private const val PREFS = "newsletter_library"
        private const val SHELF_SHOWN = 6
        private const val COLUMNS = 3
        private const val REFRESH_MS = 2 * 60_000L

        /** When the database was last read, by any newsletter page */
        private var lastFetch = 0L
    }

    override val arrangeName = "page.project.newsletter"

    override fun onCreate(savedInstanceState: Bundle?) {
        // Opened as the Newsletter page (no project named): it's the newsletter's
        if (arguments?.containsKey(PROJECT) != true) arguments = (arguments ?: Bundle()).apply { putString(PROJECT, VIBE_NAME) }
        super.onCreate(savedInstanceState)
    }

    private val prefs by lazy { requireContext().getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE) }

    /** The profile every bubble shows: Daily or Weekly */
    private var profile: String
        get() = prefs.getString("profile", NewsletterSync.DAILY).takeIf { it in NewsletterSync.PROFILES } ?: NewsletterSync.DAILY
        set(value) = prefs.edit().putString("profile", value).apply()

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
        refresh(force = false)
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

    override fun ownCards() {
        own.clear()
        covers.clear()
        if (snapshot == null) snapshot = NewsletterSync.cached(requireContext())
        place("run") { runCard(it) }
        place("schedule") { scheduleCard(it) }
        place("shelf") { shelfCard(it) }
        place("subreddits") { subredditsCard(it) }
        place("settings") { settingsCard(it) }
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
        listOf("run" to ::runCard, "schedule" to ::scheduleCard, "shelf" to ::shelfCard, "subreddits" to ::subredditsCard,
            "settings" to ::settingsCard).forEach { (key, build) -> place(key) { build(it) } }
        arrangeCards()
        pageScroll()?.let { s -> s.post { s.scrollTo(0, y) } }
        if (NewsletterIssues.downloads.isNotEmpty()) {
            handler.removeCallbacks(downloadTick)
            handler.post(downloadTick)
        }
    }

    private val accent get() = Style.accent(darkPage)

    private fun profileName(profile: String) = when (profile) {
        NewsletterSync.DAILY -> getString(R.string.newsletter_daily)
        NewsletterSync.WEEKLY -> getString(R.string.newsletter_weekly)
        NewsletterSync.SHARED -> getString(R.string.newsletter_shared)
        else -> profile.replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }

    // --- Run ---

    private fun runCard(at: Int): Card {
        val card = Card(getString(R.string.newsletter_run), at)
        // Its toggle redraws other cards later: held at the tallest seen rather than measured ahead
        card.premeasure = false
        val profiles = NewsletterSync.PROFILES
        card.segmentText(profiles.map { profileName(it) }, profiles.indexOf(profile)) { picked ->
            profile = profiles[picked]
            endSelect()
            handler.post { redrawOwn() }
        }
        val context = requireContext()
        if (!NewsletterSync.paired(context)) {
            card.rowsList(listOf(line(getString(R.string.newsletter_needs_pairing)),
                row(getString(R.string.lockdown), null) { Nav.open(this, Routes.settings(this, SettingsFragment.LOCKDOWN)) }))
            return card
        }
        val snap = snapshot
        val status = snap?.status
        val running = status?.running == true
        val rows = mutableListOf<View?>()
        when {
            running && status?.profile == profile -> {
                rows.add(progressView(status))
                rows.add(row(getString(R.string.newsletter_stop), null) { askStop() })
            }
            running -> {
                rows.add(line(getString(R.string.nl_running_other, profileName(status?.profile.orEmpty()))))
                rows.add(row(getString(R.string.newsletter_stop), null, faded = true) { askStop() })
            }
            else -> {
                val settings = NewsletterSync.settingsOf(context, profile, snap)
                rows.add(row(getString(R.string.nl_run_now), settings?.let { describe(it) }, faded = settings == null) { askRun(profile) })
            }
        }
        lastRunText(status)?.let { rows.add(line(it)) }
        pcAwayText(snap)?.let { rows.add(line(it)) }
        if (failed) rows.add(line(getString(R.string.newsletter_cant_reach)))
        rows.add(row(getString(R.string.nl_refresh), null, faded = true) {
            fastUntil = 0L
            refresh(force = true)
        })
        card.rowsList(rows)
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
            addView(View(context).apply { background = GradientDrawable().apply { setColor(accent); cornerRadius = radius } },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, percent.coerceIn(0, 100).toFloat()))
        }
    }

    private fun progressText(status: Status): String {
        val where = NewsletterSync.fetching(status)?.let { (name, n, of) -> getString(R.string.newsletter_fetching, name, n, of) }
            ?: when (status.stage) {
                "book" -> getString(R.string.newsletter_stage_book)
                "send" -> getString(R.string.newsletter_stage_send)
                else -> getString(R.string.newsletter_stage_starting)
            }
        val minutes = if (status.startedAt > 0) ((System.currentTimeMillis() - status.startedAt) / 60_000L).coerceAtLeast(0) else 0
        return getString(R.string.newsletter_progress, where, Formats.minutes(minutes.toInt()))
    }

    private fun lastRunText(status: Status?): String? {
        if (status == null || status.running || status.profile == null) return null
        val name = profileName(status.profile).lowercase(Locale.getDefault())
        val at = if (status.finishedAt > 0) whenText(status.finishedAt) else ""
        return when (status.state) {
            "sent" -> getString(R.string.newsletter_last_sent, name, at)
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
        Sheet(requireContext())
            .setTitle(getString(R.string.newsletter_send_ask, profileName(profile).lowercase(Locale.getDefault())))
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
        return if (sort == "top" || sort == "controversial") "$subs · $sort · $timeframe" else if (sort.isNotEmpty()) "$subs · $sort" else subs
    }

    // --- Schedule ---

    private fun schedule(): NewsletterSchedule = snapshot?.schedules?.get(profile) ?: NewsletterSchedule()

    private fun scheduleCard(at: Int): Card {
        val card = Card(getString(R.string.nl_schedule), at)
        val context = requireContext()
        if (!NewsletterSync.paired(context)) {
            card.rowsList(listOf(line(getString(R.string.newsletter_needs_pairing))))
            return card
        }
        val s = schedule()
        val now = NewsletterSchedule.now()
        val rows = mutableListOf<View?>()
        rows.add(settingRow(getString(R.string.nl_repeat), repeatName(s.repeat), about = getString(R.string.info_nl_repeat)) { pickRepeat(s) })
        if (s.repeat == NewsletterSchedule.Repeat.WEEKLY) rows.add(settingRow(getString(R.string.nl_day), dayName(s.weekday), level = 1) {
            val days = DayOfWeek.values().toList()
            Sheet(context).setMascot(Mascot.SETTINGS).setTitle(getString(R.string.nl_day))
                .setSingleChoiceItems(days.map { dayName(it) }.toTypedArray(), days.indexOf(s.weekday)) { d, i ->
                    d.dismiss()
                    saveRepeat(s.copy(weekday = days[i]))
                }.show()
        })
        if (s.repeat != NewsletterSchedule.Repeat.OFF) rows.add(settingRow(getString(R.string.nl_time), clock(s.time), level = 1) {
            Sheet.pickTime(context, getString(R.string.nl_time), s.minutes) { saveRepeat(s.copy(minutes = it)) }
        })
        s.upcoming(now).forEach { (id, time) ->
            rows.add(settingRow(getString(R.string.nl_run_once), dateTimeText(time), about = getString(R.string.info_nl_once)) { askRemoveOnce(id, time) })
        }
        rows.add(row(getString(R.string.nl_add_run), null, faded = true) { addOnce() })
        s.next(now)?.let { rows.add(line(getString(R.string.nl_next_run) + " · " + dateTimeText(it))) }
        card.rowsList(rows)
        return card
    }

    private fun repeatName(repeat: NewsletterSchedule.Repeat) = getString(when (repeat) {
        NewsletterSchedule.Repeat.OFF -> R.string.nl_repeat_off
        NewsletterSchedule.Repeat.DAILY -> R.string.nl_repeat_daily
        NewsletterSchedule.Repeat.WEEKLY -> R.string.nl_repeat_weekly
    })

    private fun dayName(day: DayOfWeek) = day.getDisplayName(TextStyle.FULL, Locale.getDefault())

    private fun pickRepeat(s: NewsletterSchedule) {
        val options = NewsletterSchedule.Repeat.values().toList()
        Sheet(requireContext()).setMascot(Mascot.SETTINGS).setTitle(getString(R.string.nl_repeat))
            .setSingleChoiceItems(options.map { repeatName(it) }.toTypedArray(), options.indexOf(s.repeat)) { d, i ->
                d.dismiss()
                saveRepeat(s.copy(repeat = options[i]))
            }.show()
    }

    /** Shows [next] at once and writes it; on failure says so and reads the database again */
    private fun saveRepeat(next: NewsletterSchedule) {
        val profile = profile
        updateSchedule(profile) { next.copy(once = it.once) }
        write({ NewsletterSync.saveRepeat(it, profile, next) })
    }

    private fun addOnce() {
        val context = requireContext()
        val soon = ZonedDateTime.now().plusMinutes(10)
        Sheet.pickDate(context, getString(R.string.nl_run_on), soon.toLocalDate(), min = LocalDate.now(), max = LocalDate.now().plusYears(1)) { date ->
            Sheet.pickTime(context, getString(R.string.nl_run_at), soon.hour * 60 + soon.minute) { minutes ->
                val time = date.atTime(minutes / 60, minutes % 60).atZone(ZoneId.systemDefault())
                if (!time.isAfter(ZonedDateTime.now())) return@pickTime context.showToast(R.string.nl_in_past)
                val profile = profile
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

    private fun askRemoveOnce(id: String, time: ZonedDateTime) {
        Sheet(requireContext())
            .setMascot(Mascot.WARNING)
            .setTitle(R.string.nl_remove_run)
            .setMessage(dateTimeText(time))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.remove) { _, _ ->
                val profile = profile
                updateSchedule(profile) { it.copy(once = it.once - id) }
                if (!id.startsWith("new-")) write({ NewsletterSync.removeOnce(it, profile, id) })
            }
            .setDestructive()
            .show()
    }

    /** Changes the page's copy of [profile]'s schedule (until the database is read again) */
    private fun updateSchedule(profile: String, redraw: Boolean = true, change: (NewsletterSchedule) -> NewsletterSchedule) {
        val snap = snapshot ?: NewsletterSync.Snapshot(null, emptyMap(), emptyList(), 0L)
        val next = change(snap.schedules[profile] ?: NewsletterSchedule())
        snapshot = NewsletterSync.Snapshot(snap.status, snap.profiles, snap.issues, snap.pcSeen, snap.schedules + (profile to next))
        if (redraw) redrawOwn()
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

    /** Issues deleted here that the database may still list for a while */
    private var deleted: Set<String>
        get() = prefs.getStringSet("deleted", emptySet()).orEmpty()
        set(value) = prefs.edit().putStringSet("deleted", value).apply()

    /** Once the PC no longer lists an issue deleted here, it needn't be remembered */
    private fun forgetDeleted() {
        val listed = snapshot?.issues?.map { it.file }?.toSet() ?: return
        val still = deleted.filter { it in listed }.toSet()
        if (still != deleted) deleted = still
    }

    /** The profile's issues: Drive's list and any on the phone it doesn't have, newest first, without those deleted here */
    private fun issues(): List<NewsletterSync.Issue> {
        val onDrive = snapshot?.issues.orEmpty()
        val onPhone = NewsletterIssues.downloaded(requireContext()).filter { phone -> onDrive.none { it.file == phone.file } }
        val gone = deleted
        return (onDrive + onPhone).filter { it.profile == profile && it.file !in gone }.sortedByDescending { it.date }
    }

    private var shelfOpen = false
    private val covers = mutableMapOf<String, IssueCoverView>()
    private val picked = linkedSetOf<String>()
    private var selecting = false

    private fun shelfCard(at: Int): Card {
        val card = Card(getString(R.string.nl_shelf), at)
        val all = issues()
        if (all.isEmpty()) {
            card.rowsList(listOf(line(getString(if (failed) R.string.newsletter_cant_reach else R.string.newsletter_no_issues))))
            return card
        }
        val shown = if (shelfOpen || all.size <= SHELF_SHOWN) all else all.take(SHELF_SHOWN)
        card.addBody(shelf(shown))
        if (all.size > SHELF_SHOWN) card.addBody(row(getString(if (shelfOpen) R.string.nl_show_less else R.string.nl_show_more),
            if (shelfOpen) null else (all.size - SHELF_SHOWN).toString(), faded = true) {
            shelfOpen = !shelfOpen
            redrawOwn()
        })
        return card
    }

    /** The covers, three to a shelf, each shelf a ledge under its row */
    private fun shelf(issues: List<NewsletterSync.Issue>): View {
        val context = requireContext()
        val gap = 12.dpToPx()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            issues.chunked(COLUMNS).forEachIndexed { r, rowIssues ->
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(gap / 2, 0, gap / 2, 0)
                    (0 until COLUMNS).forEach { c ->
                        val issue = rowIssues.getOrNull(c)
                        val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (c > 0) marginStart = gap }
                        if (issue == null) addView(View(context), params) else addView(cover(issue), params)
                    }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (r > 0) topMargin = gap })
                // The ledge the row stands on
                addView(View(context).apply {
                    background = GradientDrawable().apply { setColor(faint(60)); cornerRadius = 2.dpToPx().toFloat() }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 4.dpToPx()))
            }
        }
    }

    private fun cover(issue: NewsletterSync.Issue): View {
        val context = requireContext()
        val date = parseDate(issue.date)
        val view = IssueCoverView(context).apply {
            kind = profileName(issue.profile).uppercase(Locale.getDefault())
            day = date?.dayOfMonth?.toString() ?: "?"
            month = date?.format(DateTimeFormatter.ofPattern("MMM", Locale.getDefault()))?.uppercase(Locale.getDefault()).orEmpty()
            weekday = date?.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())).orEmpty()
            time = issue.date.substringAfter(' ', "")
            downloaded = NewsletterIssues.isDownloaded(context, issue.file)
            read = NewsletterReaderFragment.readFraction(context, issue.file)
            finished = NewsletterReaderFragment.finished(context, issue.file)
            progress = NewsletterIssues.downloads[issue.file]
            ticked = if (selecting) issue.file in picked else null
            contentDescription = "${profileName(issue.profile)} ${issueDate(issue.date)}"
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
        Sheet.confirmDelete(requireContext(), resources.getQuantityString(R.plurals.nl_delete_issues, files.size, files.size),
            getString(R.string.nl_delete_detail)) {
            val context = requireContext().applicationContext
            files.forEach { NewsletterIssues.remove(context, it) }
            deleted = deleted + files
            endSelect()
            redrawOwn()
            thread {
                files.forEach { runCatching { NewsletterIssues.deleteFromDrive(context, it) } }
                // The PC deletes them too (whether or not the phone could), and lists the issues again
                if (NewsletterSync.paired(context)) runCatching { NewsletterSync.deleteIssues(context, files) }
            }
        }
    }

    // --- Subreddits ---

    private fun subredditsCard(at: Int): Card {
        val card = Card(getString(R.string.nl_subreddits), at)
        val settings = NewsletterSync.settingsOf(requireContext(), profile, snapshot)
        val subs = settings?.let { NewsletterSync.subreddits(it) }.orEmpty()
        val open = { Nav.open(this, R.id.newsletterSubredditsFragment, NewsletterSubredditsFragment.args(profile, null)) }
        // The card is the way in: its count beside the title, the icons (or why there are none) under it
        if (settings != null) card.subtitle(subs.size.toString())
        card.root.setOnClickListener { open() }
        if (subs.isNotEmpty()) card.addBody(iconStrip(subs.map { it.name }).apply { setOnClickListener { open() } })
        else card.rowsList(listOf(line(getString(R.string.nl_no_settings))))
        return card
    }

    /** [rows] in the card's body, split by thin lines, like the other outlined cards; returns their list */
    private fun Card.rowsList(rows: List<View?>): LinearLayout {
        val list = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            dividerDrawable = rowDivider()
            showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        }
        rows.filterNotNull().forEach { list.addView(it) }
        addBody(list)
        return list
    }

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
            setPadding(4.dpToPx(), 0, 4.dpToPx(), 8.dpToPx())
            names.take(24).forEach { name ->
                addView(View(context).apply { background = StatIcons.drawable(NewsletterArt.icon(name), NewsletterArt.color(name), size) },
                    LinearLayout.LayoutParams(size, size).apply { marginEnd = gap })
            }
        }
    }

    // --- Settings ---

    private fun settingsCard(at: Int): Card {
        val context = requireContext()
        val card = Card(getString(R.string.settings), at)
        val known = snapshot?.profiles.orEmpty()
        card.rowsList(listOf(
            settingRow(getString(R.string.nl_profile_settings, profileName(profile)), null, about = getString(R.string.info_nl_profile_settings),
                faded = profile !in known) {
                Nav.open(this, R.id.newsletterSettingsFragment, bundleOf(NewsletterSettingsFragment.PROFILE to profile))
            },
            settingRow(getString(R.string.nl_shared_settings), null, about = getString(R.string.info_nl_shared_settings),
                faded = NewsletterSync.SHARED !in known) {
                Nav.open(this, R.id.newsletterSettingsFragment, bundleOf(NewsletterSettingsFragment.PROFILE to NewsletterSync.SHARED))
            },
            settingRow(getString(R.string.newsletter_reader_mode), getString(
                if (NewsletterReaderFragment.paged(context)) R.string.newsletter_pages else R.string.newsletter_scrolling),
                about = getString(R.string.info_newsletter_reader)) {
                NewsletterReaderFragment.setPaged(context, !NewsletterReaderFragment.paged(context))
                redrawOwn()
            },
            settingRow(getString(R.string.newsletter_drive_folder),
                getString(if (NewsletterIssues.hasFolder(context)) R.string.newsletter_folder_set else R.string.newsletter_folder_none)) {
                afterFolder = null
                pickFolder.launch(null)
            },
        ))
        return card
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

    private fun parseDate(date: String): LocalDate? = runCatching { LocalDate.parse(date.take(10)) }.getOrNull()

    private fun issueDate(date: String): String =
        parseDate(date)?.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())) ?: date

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
