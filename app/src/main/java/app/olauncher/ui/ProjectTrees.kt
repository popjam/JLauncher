package app.olauncher.ui

import android.content.Context
import android.content.Intent
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.UpdateSections
import app.olauncher.helper.Lists
import app.olauncher.helper.Arrangement
import app.olauncher.helper.Changelog
import app.olauncher.helper.DayRange
import app.olauncher.helper.Formats
import app.olauncher.helper.GoosepipeUpdates
import app.olauncher.helper.MeowfiaData
import app.olauncher.helper.NewsletterSchedule
import app.olauncher.helper.NewsletterSync
import app.olauncher.helper.OwnUse
import app.olauncher.helper.ProjectHints
import app.olauncher.helper.Spending
import app.olauncher.helper.Tracking
import app.olauncher.helper.WebCache
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// The folder trees of Newsletter, Goosepipe, JLauncher and Meowfia ([ProjectFolders]), their lists'
// sources and their rows' hints. Massage's tree is in MassageFolders.kt.

/** "88%", "Today", "Yesterday", "3d ago", "14 Nov": a project hint ([ProjectHints]) as text */
internal fun projectHintText(context: Context, hint: ProjectHints.Hint, today: LocalDate = LocalDate.now()): String =
    when (val text = ProjectHints.text(hint, today)) {
        is ProjectHints.Text.Percent -> context.getString(R.string.proj_hint_percent, text.percent)
        ProjectHints.Text.Today -> context.getString(R.string.today)
        ProjectHints.Text.Yesterday -> context.getString(R.string.yesterday)
        is ProjectHints.Text.DaysAgo -> context.getString(R.string.proj_hint_days_ago, text.days)
        is ProjectHints.Text.Date -> text.date.format(DateTimeFormatter.ofPattern(if (text.withYear) "d MMM yyyy" else "d MMM", Locale.getDefault()))
    }

/** What's kept from the web under [key], fetched again first if it's due (lists read off the main thread) */
private fun fresh(context: Context, key: String, sources: List<WebCache.Source>, minMs: Long = WebCache.MIN_MS): WebCache.Entry =
    runCatching { WebCache.fetch(context, key, sources, false, minMs) }.getOrElse { WebCache.cached(context, key) }

// --- Newsletter ---

internal object NewsletterLists {
    /** A profile's subreddits (key: the profile), in the order its runs use; dragged to change it */
    const val SUBREDDITS = "newsletter.subreddits"

    fun subredditsSource() = DataLists.Source(
        title = { context, key -> NewsletterPageFragment.profileName(context, key) },
        icon = { _, _ -> FolderIcons.BUBBLES },
        iconColor = { _, _ -> NewsletterArt.COLOR },
        parent = { f, key -> f.context?.let { ProjectFolders.route(it, "newsletter/subreddits/$key") } },
        actions = { context, key ->
            if (NewsletterSync.settingsOf(context, key, NewsletterSync.cached(context)) == null) emptyList()
            else listOf(ListAction(context.getString(R.string.action_add_subreddit)) { f ->
                NewsletterSubredditSheet.add(f, key) { (f as? DataListPageFragment)?.reload() }
            })
        },
        reorder = { context, key, keys ->
            val settings = NewsletterSync.settingsOf(context, key, NewsletterSync.cached(context))
            if (settings != null) {
                val list = NewsletterSync.subreddits(settings)
                val next = app.olauncher.helper.NewsletterContents.reorder(list, keys) { it.name }
                if (next.map { it.name } != list.map { it.name }) NewsletterSync.change(context, key, NewsletterSync.withSubreddits(settings, next)) {}
            }
        },
        load = { context, key ->
            val settings = NewsletterSync.settingsOf(context, key, NewsletterSync.cached(context))
            settings?.let { NewsletterSync.subreddits(it) }.orEmpty().map { sub ->
                val open: (Fragment) -> Unit = { f -> NewsletterSubredditSheet.show(f, key, sub.name) { (f as? DataListPageFragment)?.reload() } }
                DataRow(sub.name, sub.name, NewsletterArt.icon(sub.name), NewsletterArt.color(sub.name), onTap = open, onHold = open.takeIf { !Lists.on(context) },
                    actions = if (!Lists.on(context)) emptyList() else listOf(
                        DataAction(context.getString(R.string.settings)) { f -> open(f); false },
                        DataAction(context.getString(R.string.remove)) { f -> NewsletterSubredditSheet.remove(f, key, sub.name) { (f as? DataListPageFragment)?.reload() }; false },
                    ))
            }
        },
    )

    fun issueCount(context: Context, profile: String): Int = NewsletterPageFragment.issues(context, profile).size

    fun subredditCount(context: Context, profile: String): Int? =
        NewsletterSync.settingsOf(context, profile, NewsletterSync.cached(context))?.let { NewsletterSync.subreddits(it).size }

    /** "Sat 6 Dec": the newest issue's day */
    fun latestIssue(context: Context): String? {
        val newest = NewsletterSync.cached(context)?.issues.orEmpty().maxByOrNull { it.date }?.date ?: return null
        val date = runCatching { LocalDate.parse(newest.take(10)) }.getOrNull() ?: return null
        return ListSources.agoText(context, date)
    }

    /** "Thu 7:00": the next run on any profile's schedule */
    fun nextRun(context: Context): String? {
        val now = NewsletterSchedule.now()
        val next = NewsletterSync.cached(context)?.schedules?.values.orEmpty().mapNotNull { it.next(now) }.minOrNull() ?: return null
        val local = next.withZoneSameInstant(ZoneId.systemDefault())
        val day = if (local.toLocalDate() == LocalDate.now()) context.getString(R.string.today)
            else local.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault()))
        return "$day ${Formats.time(context, local.toLocalTime())}"
    }

    /** Where the Issues hint (the newest issue) leads: that issue, from its profile's list */
    fun latestIssueTarget(context: Context): HintTarget? {
        val issue = NewsletterSync.cached(context)?.issues.orEmpty().maxByOrNull { it.date } ?: return null
        val path = "newsletter/issues/${issue.profile}".takeIf { ProjectFolders.find(it) != null } ?: "newsletter/issues"
        return HintTarget(path, open = { f -> NewsletterIssueList.open(f, issue) })
    }

    /** Where the Projects row's hint leads: the run while one is being made (its percent), else the newest issue */
    fun projectTarget(context: Context): HintTarget? =
        if (NewsletterSync.cached(context)?.status?.running == true) HintTarget(ProjectRegistry.NEWSLETTER, NewsletterRunPageFragment.route(context))
        else latestIssueTarget(context)

    /** The run going ("42%") or when the last issue was made */
    fun runState(context: Context): String? =
        NewsletterSync.cached(context)?.let { ProjectHints.newsletter(it.status, it.issues) }?.let { projectHintText(context, it) }
}

internal fun newsletterFolders(): Folder = with(ProjectFolders) {
    fun issues(profile: String, title: Int, icon: String) =
        data(profile, title, icon, NewsletterIssueList.SOURCE, profile, hint = { c -> Formats.folderCount(NewsletterLists.issueCount(c, profile)) })
    fun subreddits(profile: String, title: Int, icon: String) =
        data(profile, title, icon, NewsletterLists.SUBREDDITS, profile, hint = { c -> NewsletterLists.subredditCount(c, profile)?.let { Formats.folderCount(it) } })
    root(ProjectRegistry.NEWSLETTER, hintTarget = NewsletterLists::projectTarget, children = listOf(
        folder("issues", R.string.folder_issues, StatIcons.NEWSPAPER, hint = NewsletterLists::latestIssue, hintTarget = NewsletterLists::latestIssueTarget, children = listOf(
            issues(NewsletterSync.DAILY, R.string.folder_daily, FolderIcons.DAILY),
            issues(NewsletterSync.WEEKLY, R.string.folder_weekly, FolderIcons.WEEKLY),
            issues(NewsletterSync.CUSTOM, R.string.folder_custom, FolderIcons.SLIDERS),
        )),
        folder("subreddits", R.string.folder_subreddits, FolderIcons.BUBBLES, hint = { c -> NewsletterLists.subredditCount(c, NewsletterSync.DAILY)?.let { Formats.folderCount(it) } },
            children = listOf(
                subreddits(NewsletterSync.DAILY, R.string.folder_daily, FolderIcons.DAILY),
                subreddits(NewsletterSync.WEEKLY, R.string.folder_weekly, FolderIcons.WEEKLY),
            )),
        page("run", R.string.folder_run, FolderIcons.PLAY, hint = NewsletterLists::runState) { f -> NewsletterRunPageFragment.route(f.requireContext()) },
        page("schedule", R.string.folder_schedule, FolderIcons.CLOCK, hint = NewsletterLists::nextRun) { f -> NewsletterSchedulePageFragment.route(f.requireContext()) },
    ))
}

// --- Goosepipe ---

internal object GoosepipeLists {
    const val UPDATES = "goosepipe.updates"

    fun updates(context: Context): List<GoosepipeUpdates.Update> = GoosepipeUpdates.kept(context)

    fun source() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.project_updates) },
        icon = { _, _ -> FolderIcons.PROGRESS },
        iconColor = { _, _ -> Style.Palette.SKY },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, "t3/updates") } },
        load = { context, _ ->
            val entry = runCatching { GoosepipeUpdates.fetch(context, minMs = FRESH_MS) }.getOrElse { GoosepipeUpdates.cached(context) }
            movable = UpdateActions.controls(context) != null
            ListRows.unreached(context, entry.text == null && app.olauncher.t3.T3Store(context).signedIn, rows(context, updates(context)))
        },
        reorders = { movable },
        moved = { context, _, keys, moved -> UpdateActions.moved(context, keys, moved) },
    )

    @Volatile private var movable = false

    private const val FRESH_MS = 20_000L

    fun rows(context: Context, updates: List<GoosepipeUpdates.Update>): List<DataRow> {
        val looks = looks(context)
        val words = waitWords(context)
        val controls = UpdateActions.controls(context)
        return UpdateSections.grouped(updates).flatMap { (section, list) ->
            listOf(DataRow("head/$section", context.getString(sectionName(section)), section = true, filled = list.any { it.yourTurn })) +
                list.map { u -> updateRow(context, u, section, looks(u), words, controls) }
        }
    }

    fun key(u: GoosepipeUpdates.Update): String = u.id ?: u.name

    private fun sectionName(section: GoosepipeUpdates.Section) = when (section) {
        GoosepipeUpdates.Section.WORKING -> R.string.gp_working
        GoosepipeUpdates.Section.PLANNING -> R.string.gp_planning
        GoosepipeUpdates.Section.WAITING -> R.string.gp_waiting
        GoosepipeUpdates.Section.PAUSED -> R.string.gp_paused
        GoosepipeUpdates.Section.DONE -> R.string.project_done
    }

    fun waitingFor(context: Context, u: GoosepipeUpdates.Update, words: app.olauncher.t3.T3WaitWords = waitWords(context)): String? =
        u.waiting ?: u.waitingFor ?: app.olauncher.t3.T3Waits.hint(u.wait, u.build, words) { clock(context, it) }
            ?.let { UpdateSections.underWaiting(it, words.waiting) }

    private fun updateRow(context: Context, u: GoosepipeUpdates.Update, section: GoosepipeUpdates.Section, look: Look?, words: app.olauncher.t3.T3WaitWords, controls: GoosepipeUpdates.Controls?): DataRow {
        val done = section == GoosepipeUpdates.Section.DONE
        val acts = UpdateActions.of(context, u, controls)
        val under = under(context, u, words)
        return DataRow(key(u), shownName(u, look), look?.icon ?: if (done) StatIcons.CHECK else FolderIcons.PROGRESS,
            look?.color ?: if (done) Style.Palette.GREY else ProjectRegistry.T3_AMBER, value = if (done) null else context.getString(R.string.proj_hint_percent, u.percent),
            open = GoosepipeUpdatePageFragment.route(u.name), searchText = u.name, dim = done, fixed = u.rank == null, nameColor = Style.Palette.RED.takeIf { u.urgent && !done },
            actions = acts.map { a -> DataAction(context.getString(a.label), a.id, a.hold) { f -> a.run(f); false } },
            stamp = listOf(u.id, acts.map { it.id }), under = under, rank = u.rank?.let { context.getString(R.string.gp_rank, it) },
            underColor = when {
                u.yourTurn -> ProjectRegistry.T3_AMBER
                u.urgent -> Style.Palette.RED
                else -> null
            })
    }

    private fun under(context: Context, u: GoosepipeUpdates.Update, words: app.olauncher.t3.T3WaitWords): String? {
        val why = when (UpdateSections.section(u)) {
            GoosepipeUpdates.Section.DONE -> return null
            GoosepipeUpdates.Section.PAUSED -> if (u.behindUrgent) context.getString(R.string.gp_after_urgent) else UpdateActions.resumes(context, u)
            GoosepipeUpdates.Section.WAITING -> if (u.yourTurn) waitingFor(context, u, words) else offline(context, u) ?: u.queueText ?: waitingFor(context, u, words)
            GoosepipeUpdates.Section.WORKING, GoosepipeUpdates.Section.PLANNING -> offline(context, u) ?: u.queueText
        }
        return listOfNotNull(context.getString(R.string.gp_urgent).takeIf { u.urgent }, why).joinToString(" · ").ifEmpty { null }
    }

    private fun offline(context: Context, u: GoosepipeUpdates.Update): String? =
        u.activity.takeIf { it.isNotEmpty() && it.all { a -> a.offline } }?.let { context.getString(R.string.gp_machine_offline, it.first().machine) }

    fun waitWords(context: Context) = app.olauncher.t3.T3WaitWords(
        waiting = context.getString(R.string.gp_waiting),
        usage = { t -> context.getString(R.string.t3_wait_usage, t) },
        building = context.getString(R.string.t3_wait_building),
        nextToBuild = context.getString(R.string.t3_wait_next_to_build),
        waitingToBuild = { n -> context.getString(R.string.t3_wait_to_build_n, n) },
        waitingFor = { m -> context.getString(R.string.t3_waiting_for) + " " + m },
    )

    fun clock(context: Context, iso: String?): String? =
        app.olauncher.t3.T3Inbox.millis(iso)?.let { Formats.time(context, it) }

    fun threadRoute(context: Context, u: GoosepipeUpdates.Update): NavRoute? {
        val threadId = u.threadId ?: return null
        fun mine(i: app.olauncher.t3.T3Item) = i.threadId == threadId && (u.environmentId == null || i.environmentId == null || i.environmentId == u.environmentId)
        val opens = setOf(app.olauncher.t3.T3Kind.DONE, app.olauncher.t3.T3Kind.STOPPED, app.olauncher.t3.T3Kind.WAITING)
        val item = app.olauncher.t3.T3Sync.cached(context).filter { it.kind in opens && mine(it) }.maxByOrNull { it.at }
            ?: app.olauncher.t3.T3OldMail.cached(context)?.items?.filter(::mine)?.maxByOrNull { it.at }
            ?: run {
                val (project, rest) = GoosepipeUpdates.split(u.name) ?: ("" to u.name)
                app.olauncher.t3.T3Item(id = "update:${u.environmentId.orEmpty()}/$threadId", kind = app.olauncher.t3.T3Kind.DONE, threadId = threadId,
                    projectId = "", projectTitle = project, threadTitle = rest, shortName = u.shortName, at = u.updated.orEmpty(),
                    message = listOfNotNull(u.summary, u.waiting?.takeIf { !u.finished }?.let { context.getString(R.string.t3_waiting_body, it) })
                        .joinToString("\n\n").ifBlank { u.name },
                    environmentId = u.environmentId, machine = u.machine.orEmpty(), ongoing = !u.finished)
            }
        return T3SummaryPageFragment.route(context, item)
    }

    class Look(val name: String, val icon: String, val color: Int)

    fun shownName(u: GoosepipeUpdates.Update, look: Look?): String = u.shortName ?: look?.name ?: u.name

    fun looks(context: Context): (GoosepipeUpdates.Update) -> Look? {
        val store = app.olauncher.t3.T3Store(context)
        val projectsJson = store.projectsJson
        val icons = app.olauncher.t3.T3Sync.meta(context).icons.ifEmpty {
            projectsJson?.let { runCatching { app.olauncher.t3.T3Inbox.icons(org.json.JSONObject(it).optJSONArray("icons")) }.getOrNull() }.orEmpty()
        }
        val projects = projectsJson?.let { runCatching { app.olauncher.t3.T3Models.projects(it) }.getOrNull() }.orEmpty()
        return { u ->
            GoosepipeUpdates.split(u.name)?.takeIf { !u.finished }?.let { (project, rest) ->
                val iconId = projects.firstOrNull { it.title.trim().equals(project, ignoreCase = true) }?.iconId
                val shared = if (icons.isEmpty()) null else app.olauncher.t3.T3Inbox.resolve(icons, iconId, project)
                    ?.takeIf { it.id != app.olauncher.t3.T3Inbox.FALLBACK_ICON || iconId == it.id }
                val local = ProjectRegistry.upgraded(project)
                val own = if (u.ownName) u.name else rest
                when {
                    shared != null -> Look(own, shared.grid, shared.color)
                    local != null -> Look(own, local.icon, local.color)
                    else -> null
                }
            }
        }
    }

    /** The updates still running (under 100%) */
    fun running(context: Context): Int = updates(context).count { !it.finished && !it.paused }

    /** Where the Updates hint leads (T3 › Updates): the update it's about ([ProjectHints.goosepipeUpdate]) */
    fun target(context: Context): HintTarget? =
        ProjectHints.goosepipeUpdate(updates(context))?.let { HintTarget("t3/updates", GoosepipeUpdatePageFragment.route(it.name)) }
}

// The updates list moved to T3 (T3 › Updates); Goosepipe keeps its website
internal fun goosepipeFolders(): Folder = with(ProjectFolders) {
    root(ProjectRegistry.GOOSEPIPE, children = listOf(
        website(GoosepipeUpdates.SITE),
    ))
}

// --- JLauncher ---

/** "Today", "3d ago": when JLauncher last changed */
private fun lastChange(context: Context): String? = Changelog.read(context).firstOrNull()?.first?.let { ListSources.agoText(context, it) }

/** Where the last change's hint leads: its sheet, over Changes */
private fun lastChangeTarget(context: Context): HintTarget? {
    val (date, subjects) = Changelog.read(context).firstOrNull() ?: return null
    val subject = subjects.firstOrNull() ?: return null
    return HintTarget("jlauncher/changes", open = { f -> changeSheet(f.requireContext(), changeDay(date), subject) })
}

internal fun jlauncherFolders(): Folder = with(ProjectFolders) {
    root(ProjectRegistry.JLAUNCHER, hint = { c -> AlarmPages.next(c) ?: lastChange(c) },
        hintTarget = { c -> if (AlarmPages.next(c) != null) HintTarget(AlarmPages.PATH) else lastChangeTarget(c) }, children = listOf(
        data("workout", R.string.workout_title, StatIcons.DUMBBELL, WorkoutPages.SOURCE, "", hint = WorkoutPages::next, settings = ::workoutSettingsRows),
        page("settings", R.string.settings, StatIcons.GEAR, hint = ::trackingProblems,
            hintTarget = { HintTarget("jlauncher/settings", open = { f -> Nav.open(f, Routes.settings(f, SettingsFragment.TRACKING)) }) }) { f -> Routes.settingsList(f) },
        Folder("almanac", { it.getString(R.string.almanac) }, StatIcons.BOOK, Folder.Kind.Custom({ AlmanacFragment() }), color = Style.WARNING,
            hint = { c -> Formats.folderCount(app.olauncher.t3.AlmanacStore.count(c)) }, settings = ::almanacSettingsRows),
        Folder("alarms", { it.getString(R.string.alarms) }, RowIcons.BELL, Folder.Kind.Custom({ AlarmListFragment() }), hint = AlarmPages::next, settings = ::alarmSettingsRows),
        data("changes", R.string.project_changes, FolderIcons.LIST, DataLists.JLAUNCHER_CHANGES, hint = ::lastChange, hintTarget = ::lastChangeTarget),
        page("use", R.string.project_your_use, FolderIcons.CHART, hint = { c -> OwnUse.time(c)[LocalDate.now()]?.let { Formats.duration(it) } }) { f ->
            JLauncherUsePageFragment.route(f.requireContext())
        },
    ))
}

private fun trackingProblems(context: Context): String? =
    Tracking.problems(context).size.takeIf { it > 0 }?.let { context.resources.getQuantityString(R.plurals.tracking_problems, it, it) }

// --- Stats ---

internal fun statsFolders(): Folder {
    fun list(id: String, icon: String, count: (Context) -> Int, make: () -> Fragment) =
        ProjectFolders.custom(id, ListPages.title(id)!!, icon, hint = { c -> Formats.folderCount(count(c)) }, make = make)
    fun shown(context: Context, id: String, keys: List<String>) = ListSources.hidden(context, id).let { hidden -> keys.count { it !in hidden } }
    fun days(context: Context): Int {
        val today = LocalDate.now()
        return DayRange.days(DayRange.earliest(MoodStore(context).load().days.keys, today), today).size
    }
    val lists = Folder("lists", { it.getString(R.string.settings_lists) }, SettingsIcons.LISTS, Folder.Kind.Children(listOf(
        list(ListPages.DAYS, DayIcons.CALENDAR, ::days) { DayListFragment() },
        list(ListPages.PLACES, ListIcons.PIN, { c -> shown(c, ListPages.PLACES, ListSources.placeKeys(c)) }) { PlaceListFragment() },
        list(ListPages.PEOPLE, StatIcons.SOCIAL, { c -> shown(c, ListPages.PEOPLE, ListSources.people(c).map { it.key }) }) { PeopleListFragment() },
        list(ListPages.SHOPS, ListIcons.BAG, { c -> shown(c, ListPages.SHOPS, ListSources.shopKeys(Spending.purchases(c))) }) { ShopListFragment() },
        list(ListPages.CATEGORIES, ListIcons.TAG, { c -> shown(c, ListPages.CATEGORIES, ListSources.categoryKeys(c, Spending.purchases(c))) }) { CategoryListFragment() },
    )), settingsPage = SettingsFragment.LISTS)
    val project = ProjectRegistry.upgraded.first { it.id == ProjectRegistry.STATS }
    return Folder(project.id, { project.name }, project.icon, Folder.Kind.Custom({ StatListFragment() }, listOf(lists)), hint = { c ->
        val hidden = Arrangement.hidden(c, Arrangement.STATS_LIST)
        StatListFragment.rowIds(c).count { it !in hidden }.let { Formats.folderCount(it) }
    })
}

// --- Meowfia ---

/** What Meowfia's lists read from goosepipe.com/meowfia, kept in [WebCache] */
internal object MeowfiaWeb {
    const val CARDS = "meowfia_cards"
    const val HEALTH = "meowfia_health"

    /** The health file is large: fetched no more than every few hours */
    const val HEALTH_MS = 3 * 60 * 60_000L

    val cardSources = listOf(WebCache.Source(MeowfiaData.CARDS_URL) { it.takeIf(MeowfiaData::isCards) })
    val healthSources = listOf(WebCache.Source(MeowfiaData.HEALTH_URL, MeowfiaData::healthSummary))

    fun cards(context: Context, fetch: Boolean): List<MeowfiaData.Card> =
        MeowfiaData.cards((if (fetch) fresh(context, CARDS, cardSources) else WebCache.cached(context, CARDS)).text)

    fun health(context: Context, fetch: Boolean, minMs: Long = HEALTH_MS): MeowfiaData.Health? =
        MeowfiaData.health((if (fetch) fresh(context, HEALTH, healthSources, minMs) else WebCache.cached(context, HEALTH)).text)

    /** A role's or flower's pixel icon ([MeowfiaIcons]); a diamond for one drawn since */
    fun icon(card: MeowfiaData.Card): String = MeowfiaIcons.BY_NAME[card.name] ?: StatIcons.DIAMOND

    /** Flowers lavender, Meowfia red, the Farm green */
    fun color(card: MeowfiaData.Card): Int = when {
        card.flower -> Style.Palette.LAVENDER
        card.meowfia -> Style.Palette.RED
        else -> Style.Palette.GREEN
    }

    /** Opens the game, or its site when it isn't on the phone */
    fun play(from: Fragment) {
        val launch = from.requireContext().packageManager.getLaunchIntentForPackage(MeowfiaData.PACKAGE)
        if (launch == null) return from.openLink(MeowfiaData.SITE)
        runCatching { from.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/** "7/12": the Lab's measures met, of all; also Meowfia's hint on the Projects list */
private fun labHint(context: Context): String? = MeowfiaWeb.health(context, false)?.let { "${it.met}/${it.measures.size}" }

internal fun meowfiaFolders(): Folder = with(ProjectFolders) {
    root(ProjectRegistry.MEOWFIA, hint = ::labHint, hintTarget = { HintTarget("meowfia/lab") }, children = listOf(
        link("play", R.string.project_play, FolderIcons.PLAY) { f -> MeowfiaWeb.play(f) },
        data("roles", R.string.project_roles, FolderIcons.CARDS, DataLists.MEOWFIA_ROLES, "roles",
            hint = { c -> MeowfiaWeb.cards(c, false).count { !it.flower }.let { Formats.folderCount(it) } }),
        data("flowers", R.string.project_flowers, FolderIcons.FLOWER, DataLists.MEOWFIA_ROLES, "flowers",
            hint = { c -> MeowfiaWeb.cards(c, false).count { it.flower }.let { Formats.folderCount(it) } }),
        data("lab", R.string.project_lab, FolderIcons.FLASK, DataLists.MEOWFIA_LAB, hint = ::labHint),
        website(MeowfiaData.SITE),
    ))
}
