package app.olauncher.ui

import android.content.Context
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.Formats
import app.olauncher.helper.NewsletterSchedule
import app.olauncher.helper.NewsletterShelf
import app.olauncher.helper.NewsletterShelf.CardKind
import app.olauncher.helper.NewsletterSync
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

internal object NewsletterRows {
    const val RUN = "newsletter.run"
    const val SCHEDULE = "newsletter.schedule"

    @Volatile private var askedAt = 0L
    @Volatile private var failed = false

    private val color get() = NewsletterArt.COLOR

    private fun source(title: Int, path: String, live: DataLists.Live, actions: (Context) -> List<ListAction> = { emptyList() }, load: (Context, Boolean) -> List<DataRow>) = DataLists.Source(
        title = { c, _ -> c.getString(title) },
        icon = { _, _ -> NewsletterArt.ICON },
        iconColor = { _, _ -> NewsletterArt.COLOR },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, ProjectRegistry.NEWSLETTER) } },
        settings = { f, _ -> f.context?.let { ProjectFolders.settingsRoute(f, path) } },
        actions = { c, _ -> actions(c) },
        searchable = { false },
        loadsWhenShown = { true },
        preloads = false,
        live = live,
        kept = { c, _ -> if (NewsletterSync.paired(c) && NewsletterSync.cached(c) == null) null else load(c, false) },
        load = { c, _ -> load(c, true) },
    )

    fun sources(): Map<String, DataLists.Source> = mapOf(
        RUN to source(R.string.folder_run, "newsletter/run", DataLists.Live({ c ->
            if (NewsletterSync.cached(c)?.status?.running == true || System.currentTimeMillis() - askedAt < 45_000L) 5 else 30
        }, failed = { failed }), load = ::runRows),
        SCHEDULE to source(R.string.folder_schedule, "newsletter/schedule", DataLists.Live({ 30 }, failed = { failed }), { c ->
            if (!NewsletterSync.paired(c)) emptyList()
            else listOf(ListAction(c.getString(R.string.nl_add_run)) { f -> addOnce(f, profile(f.requireContext())) })
        }, ::scheduleRows),
    )

    private fun snapshot(context: Context, fresh: Boolean): NewsletterSync.Snapshot? {
        if (!fresh) return NewsletterSync.cached(context)
        val result = runCatching { NewsletterSync.fetch(context) }
        failed = result.isFailure
        return result.getOrNull() ?: NewsletterSync.cached(context)
    }

    private fun name(context: Context, profile: String) = NewsletterPageFragment.profileName(context, profile)

    private fun pairing(context: Context) = listOf(
        ListRows.status(context.getString(R.string.lists_short_mac), StatIcons.WARNING, null),
        DataRow("pair", context.getString(R.string.lockdown), StatIcons.LOCK, color, onTap = { f -> Nav.open(f, Routes.settings(f, SettingsFragment.LOCKDOWN)) }),
    )

    private fun text(key: String, words: String, icon: String) = DataRow(key, words, icon, color, wrap = true)

    private fun runRows(context: Context, fresh: Boolean): List<DataRow> {
        if (!NewsletterSync.paired(context)) return pairing(context)
        val snap = snapshot(context, fresh)
        val status = snap?.status
        val running = status?.running == true
        val rows = mutableListOf<DataRow>()
        if (failed) rows += ListRows.status(context.getString(R.string.lists_short_offline), StatIcons.WARNING, context.getString(R.string.lists_try_again), { it.reload() })
        if (running && status != null) rows += progress(context, status)
        lastRun(context, status)?.let { rows += text("last", it, FolderIcons.HISTORY) }
        away(context, snap)?.let { rows += text("away", it, StatIcons.LAPTOP) }
        if (running) rows += DataRow("stop", context.getString(R.string.newsletter_stop), StatIcons.CROSS, Style.Palette.RED, onTap = { f -> askStop(f) }, nameColor = Style.Palette.RED)
        else {
            listOf(NewsletterSync.DAILY to FolderIcons.DAILY, NewsletterSync.WEEKLY to FolderIcons.WEEKLY).forEach { (profile, icon) ->
                rows += DataRow(profile, name(context, profile), icon, color, onTap = { f -> askRun(f, profile) })
            }
            rows += DataRow(NewsletterSync.CUSTOM, context.getString(R.string.newsletter_custom), FolderIcons.SLIDERS, color,
                onTap = { f -> Nav.open(f, NewsletterCustomRunFragment.route(f.requireContext())) })
        }
        return rows
    }

    private fun progress(context: Context, status: NewsletterSync.Status): List<DataRow> {
        val at = when (status.stage) {
            "subreddits" -> 1
            "book" -> 2
            "send" -> 3
            else -> 0
        }
        val fetching = NewsletterSync.fetching(status)
        val steps = listOf(
            context.getString(R.string.newsletter_stage_starting) to null,
            context.getString(R.string.nl_subreddits) to fetching?.let { (sub, n, of) -> context.getString(R.string.newsletter_fetching, sub, n, of) },
            context.getString(R.string.newsletter_stage_book) to null,
            context.getString(R.string.newsletter_stage_send) to null,
        ).mapIndexed { i, (label, detail) ->
            DataRow("step:$i", if (i == at && detail != null) detail else label,
                if (i < at) StatIcons.CHECK else if (i == at) FolderIcons.PLAY else FolderIcons.LIST,
                if (i < at) Style.Palette.GREEN else if (i == at) color else Style.Palette.GREY,
                if (i == at) "${status.percent}%" else null, wrap = true, dim = i > at)
        }
        val minutes = if (status.startedAt > 0) ((System.currentTimeMillis() - status.startedAt) / 60_000L).coerceAtLeast(0) else 0
        val profile = status.profile?.let { name(context, it) } ?: context.getString(R.string.folder_run)
        return steps + DataRow("running", profile, FolderIcons.CLOCK, color, Formats.minutes(minutes.toInt()))
    }

    private fun whenText(context: Context, ms: Long): String {
        val time = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())
        val clock = Formats.time(context, time.toLocalTime())
        return if (time.toLocalDate() == LocalDate.now()) clock else "${time.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))} $clock"
    }

    private fun lastRun(context: Context, status: NewsletterSync.Status?): String? {
        if (status == null || status.running || status.profile == null) return null
        val name = name(context, status.profile).lowercase(Locale.getDefault())
        val at = if (status.finishedAt > 0) whenText(context, status.finishedAt) else ""
        return when (status.state) {
            "sent" -> when {
                status.waitingForDrive -> context.getString(R.string.newsletter_last_waiting_drive, name)
                status.emailed -> context.getString(R.string.newsletter_last_sent, name, at)
                else -> context.getString(R.string.newsletter_last_made, name, at)
            }
            "failed" -> context.getString(R.string.newsletter_last_failed, name, at) + (status.message?.let { "\n$it" } ?: "")
            "stopped" -> context.getString(R.string.newsletter_last_stopped, name, at)
            "expired" -> context.getString(R.string.newsletter_last_expired, name)
            else -> null
        }
    }

    private fun away(context: Context, snap: NewsletterSync.Snapshot?): String? {
        val seen = snap?.pcSeen ?: return null
        if (seen > 0 && System.currentTimeMillis() - seen < NewsletterSync.PC_AWAY_MS) return null
        return if (seen > 0) context.getString(R.string.newsletter_pc_away, whenText(context, seen)) else context.getString(R.string.newsletter_pc_never)
    }

    private fun askRun(f: Fragment, profile: String) {
        val context = f.requireContext()
        val settings = NewsletterSync.settingsOf(context, profile)
        Sheet(context)
            .setTitle(context.getString(R.string.newsletter_send_ask, name(context, profile).lowercase(Locale.getDefault())))
            .apply { settings?.let { setMessage(describe(context, it)) } }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.newsletter_send) { _, _ -> send(f) { NewsletterSync.run(it, profile) } }
            .show()
    }

    private fun askStop(f: Fragment) {
        Sheet(f.requireContext())
            .setMascot(Mascot.WARNING)
            .setTitle(R.string.newsletter_stop_ask)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.newsletter_stop) { _, _ -> send(f) { NewsletterSync.stop(it) } }
            .show()
    }

    private fun describe(context: Context, settings: org.json.JSONObject): String {
        val count = NewsletterSync.subreddits(settings).size
        val defaults = settings.optJSONObject("reddit")?.optJSONObject("defaults")
        val sort = defaults?.optString("sort").orEmpty()
        val timeframe = defaults?.optString("timeframe").orEmpty()
        val subs = context.resources.getQuantityString(R.plurals.newsletter_subreddits, count, count)
        return when {
            sort == "top" || sort == "controversial" -> "$subs · ${NewsletterSync.choiceLabel(context, "sort", sort)} · ${NewsletterSync.choiceLabel(context, "timeframe", timeframe)}"
            sort.isNotEmpty() -> "$subs · ${NewsletterSync.choiceLabel(context, "sort", sort)}"
            else -> subs
        }
    }

    private fun send(f: Fragment, action: (Context) -> Unit) {
        val app = f.requireContext().applicationContext
        thread {
            val ok = runCatching { action(app) }.isSuccess
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (!ok) app.showToast(R.string.newsletter_cant_reach) else askedAt = System.currentTimeMillis()
                if (f.isAdded) (f as? DataListPageFragment)?.reload()
            }
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(NewsletterPageFragment.PREFS, Context.MODE_PRIVATE)

    private fun profile(context: Context) = NewsletterShelf.profileOf(CardKind.SCHEDULE, prefs(context).getString(NewsletterShelf.prefKey(CardKind.SCHEDULE), null))

    private fun repeatName(context: Context, repeat: NewsletterSchedule.Repeat) = context.getString(when (repeat) {
        NewsletterSchedule.Repeat.OFF -> R.string.nl_repeat_off
        NewsletterSchedule.Repeat.DAILY -> R.string.nl_repeat_daily
        NewsletterSchedule.Repeat.WEEKLY -> R.string.nl_repeat_weekly
    })

    private fun dayName(day: DayOfWeek) = day.getDisplayName(TextStyle.FULL, Locale.getDefault())

    private fun dateTime(context: Context, time: ZonedDateTime): String {
        val local = time.withZoneSameInstant(ZoneId.systemDefault())
        val day = if (local.toLocalDate() == LocalDate.now()) context.getString(R.string.today)
            else local.toLocalDate().format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))
        return "$day, ${Formats.time(context, local.toLocalTime())}"
    }

    private fun scheduleRows(context: Context, fresh: Boolean): List<DataRow> {
        if (!NewsletterSync.paired(context)) return pairing(context)
        val snap = snapshot(context, fresh)
        val profile = profile(context)
        val s = snap?.schedules?.get(profile) ?: NewsletterSchedule()
        val now = NewsletterSchedule.now()
        val rows = mutableListOf<DataRow>()
        if (failed) rows += ListRows.status(context.getString(R.string.lists_short_offline), StatIcons.WARNING, context.getString(R.string.lists_try_again), { it.reload() })
        rows += DataRow("profile", context.getString(R.string.folder_issues), StatIcons.NEWSPAPER, color, name(context, profile), onTap = { f ->
            val options = CardKind.SCHEDULE.options
            val next = options[(options.indexOf(profile) + 1) % options.size]
            prefs(f.requireContext()).edit().putString(NewsletterShelf.prefKey(CardKind.SCHEDULE), next).apply()
            (f as? DataListPageFragment)?.reload()
        })
        rows += DataRow("repeat", context.getString(R.string.nl_repeat), StatIcons.LOOP, color, repeatName(context, s.repeat), onTap = { f ->
            val options = NewsletterSchedule.Repeat.values().toList()
            Sheet(f.requireContext()).setMascot(Mascot.SETTINGS).setTitle(R.string.nl_repeat)
                .setSingleChoiceItems(options.map { repeatName(f.requireContext(), it) }.toTypedArray(), options.indexOf(s.repeat)) { d, i ->
                    d.dismiss()
                    send(f) { NewsletterSync.saveRepeat(it, profile, s.copy(repeat = options[i])) }
                }.show()
        })
        if (s.repeat == NewsletterSchedule.Repeat.WEEKLY) rows += DataRow("day", context.getString(R.string.nl_day), DayIcons.CALENDAR, color, dayName(s.weekday), onTap = { f ->
            val days = DayOfWeek.values().toList()
            Sheet(f.requireContext()).setMascot(Mascot.SETTINGS).setTitle(R.string.nl_day)
                .setSingleChoiceItems(days.map { dayName(it) }.toTypedArray(), days.indexOf(s.weekday)) { d, i ->
                    d.dismiss()
                    send(f) { NewsletterSync.saveRepeat(it, profile, s.copy(weekday = days[i])) }
                }.show()
        })
        if (s.repeat != NewsletterSchedule.Repeat.OFF) rows += DataRow("time", context.getString(R.string.nl_time), FolderIcons.CLOCK, color,
            Formats.time(context, s.time), onTap = { f ->
                Sheet.pickTime(f.requireContext(), f.getString(R.string.nl_time), s.minutes) { minutes ->
                    send(f) { NewsletterSync.saveRepeat(it, profile, s.copy(minutes = minutes)) }
                }
            })
        s.upcoming(now).forEach { (id, time) ->
            rows += DataRow("once:$id", context.getString(R.string.nl_run_once), FolderIcons.PLAY, color, dateTime(context, time),
                onTap = { f -> askRemove(f, profile, id, time) },
                actions = listOf(DataAction(context.getString(R.string.remove)) { f -> askRemove(f, profile, id, time); false }))
        }
        s.next(now)?.let { rows += DataRow("next", context.getString(R.string.nl_next_run), FolderIcons.HISTORY, color, dateTime(context, it)) }
        return rows
    }

    private fun askRemove(f: Fragment, profile: String, id: String, time: ZonedDateTime) {
        val context = f.requireContext()
        Sheet(context)
            .setMascot(Mascot.WARNING)
            .setTitle(R.string.nl_remove_run)
            .setMessage(dateTime(context, time))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.remove) { _, _ -> send(f) { NewsletterSync.removeOnce(it, profile, id) } }
            .setDestructive()
            .show()
    }

    private fun addOnce(f: Fragment, profile: String) {
        val context = f.requireContext()
        val soon = ZonedDateTime.now().plusMinutes(10)
        Sheet.pickDate(context, f.getString(R.string.nl_run_on), soon.toLocalDate(), min = LocalDate.now(), max = LocalDate.now().plusYears(1)) { date ->
            Sheet.pickTime(context, f.getString(R.string.nl_run_at), soon.hour * 60 + soon.minute) { minutes ->
                val time = date.atTime(minutes / 60, minutes % 60).atZone(ZoneId.systemDefault())
                if (!time.isAfter(ZonedDateTime.now())) return@pickTime context.showToast(R.string.nl_in_past)
                send(f) { NewsletterSync.addOnce(it, profile, time.toInstant().toEpochMilli()) }
            }
        }
    }
}
