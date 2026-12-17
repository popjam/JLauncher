package app.olauncher.ui

import android.content.Context
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Hints
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Sync
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Project
import app.olauncher.ui.t3quiz.T3ApprovalSheet
import app.olauncher.ui.t3quiz.t3Quiz
import kotlin.concurrent.thread

// The T3 project: starting updates on the PC, its Inbox (quizzes, approvals, stopped and finished updates) and the
// goosepipe updates. Folders: New update (pinned action), Inbox, Updates. The data is T3Sync's (the phone API of T3 Mod).

/** The T3 project's pixel icons that aren't in [StatIcons] or [FolderIcons] */
internal object T3Icons {
    private fun icon(vararg rows: String) = rows.joinToString("\n")

    /** An inbox tray */
    val INBOX = icon(
        "...........",
        ".XXXXXXXXX.",
        ".X.......X.",
        ".X.......X.",
        ".X.......X.",
        ".XX.....XX.",
        ".X.XXXXX.X.",
        ".X.......X.",
        ".XXXXXXXXX.",
        "...........",
        "...........",
    )

    /** A question mark */
    val QUESTION = icon(
        "...........",
        "...XXXXX...",
        "..XX...XX..",
        "..XX...XX..",
        "......XX...",
        ".....XX....",
        "....XX.....",
        "....XX.....",
        "...........",
        "....XX.....",
        "....XX.....",
    )
}

/** Lists the T3 project shows: the Inbox, and the projects a new update can start in */
internal object T3Lists {
    const val INBOX = "t3.inbox"
    const val PROJECTS = "t3.projects"

    fun sources(): Map<String, DataLists.Source> = mapOf(INBOX to inboxSource(), PROJECTS to projectsSource())

    /** The Inbox row's icon, colour and hint word for [item] */
    private fun look(item: T3Item): Triple<String, Int, Int> = when (item.kind) {
        T3Kind.QUIZ -> Triple(T3Icons.QUESTION, ProjectRegistry.T3_AMBER, R.string.t3_kind_quiz)
        T3Kind.APPROVAL -> Triple(FolderIcons.KEY, ProjectRegistry.T3_AMBER, R.string.t3_kind_approve)
        T3Kind.STOPPED -> Triple(StatIcons.CROSS, Style.Palette.RED, R.string.t3_kind_stopped)
        T3Kind.DONE -> Triple(StatIcons.CHECK, Style.Palette.GREEN, R.string.t3_kind_done)
    }

    fun inboxRow(context: Context, item: T3Item): DataRow {
        val (icon, color, word) = look(item)
        return DataRow(item.id, item.threadTitle.ifBlank { item.projectTitle }, icon, color, context.getString(word),
            searchText = item.title, onTap = { f -> T3Open.open(f, item) })
    }

    private fun inboxSource() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.t3_inbox) },
        icon = { _, _ -> T3Icons.INBOX },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, "t3") } },
        actions = { context, _ -> t3SignInAction(context) },
        searchable = { false },
        load = { context, _ ->
            val items = T3Sync.refresh(context) ?: T3Sync.cached(context)
            items.map { inboxRow(context, it) }
        },
    )

    /** The projects to start an update in, from T3 (the last list kept when it can't be reached) */
    private fun projectsSource() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.t3_new_update) },
        icon = { _, _ -> ADD_ICON },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, "t3") } },
        searchable = { false },
        load = { context, _ ->
            val projects = projects(context)
            if (projects == null) listOf(DataRow("offline", context.getString(R.string.t3_offline), section = true))
            else if (projects.isEmpty()) listOf(DataRow("none", context.getString(R.string.t3_no_projects), section = true))
            else projects.map { p ->
                val project = ProjectRegistry.upgraded(p.title) ?: ProjectRegistry.upgraded(p.id)
                DataRow(p.id, p.title, project?.icon ?: StatIcons.FOLDER, project?.color ?: ProjectRegistry.T3_AMBER,
                    onTap = { f -> Nav.open(f, T3NewUpdateFragment.route(p)) })
            }
        },
    )

    /** Null when T3 can't be reached and nothing is kept */
    private fun projects(context: Context): List<T3Project>? {
        val store = T3Store(context)
        val api = T3Api.from(context) ?: return null
        try {
            val json = api.projectsJson()
            store.projectsJson = json
            store.online = true
            return app.olauncher.t3.T3Models.projects(json)
        } catch (e: T3Failure) {
            if (e.unauthorized) {
                store.signOut()
                return null
            }
            store.online = false
        }
        return store.projectsJson?.let { runCatching { app.olauncher.t3.T3Models.projects(it) }.getOrNull() }
    }
}

/** "Sign in" pinned at the top of T3 and its Inbox while not signed in */
internal fun t3SignInAction(context: Context): List<ListAction> =
    if (T3Store(context).signedIn) emptyList()
    else listOf(ListAction(context.getString(R.string.t3_sign_in), FolderIcons.KEY) { f ->
        f.t3SignIn { (f as? DataListPageFragment)?.reload() }
    })

/** T3's pinned actions: New update once signed in, else Sign in */
private fun t3Actions(context: Context): List<ListAction> =
    if (!T3Store(context).signedIn) t3SignInAction(context)
    else listOf(ListAction(context.getString(R.string.t3_new_update)) { f -> Nav.open(f, DataLists.route(f.requireContext(), T3Lists.PROJECTS)) })

/** The hints, from what [T3Sync] and goosepipe's updates kept (they run off the main thread) */
private object T3FolderHints {

    /** The Projects list's: Offline, else the most urgent waiting kind with its count, else how many updates run */
    fun project(context: Context): String? {
        val store = T3Store(context)
        if (store.signedIn && store.online == false) return context.getString(R.string.t3_offline)
        if (store.signedIn) {
            T3Hints.top(T3Sync.cached(context))?.let { (kind, count) -> return topText(context, kind, count) }
        }
        return running(context)
    }

    private fun topText(context: Context, kind: T3Kind, count: Int): String = when (kind) {
        T3Kind.QUIZ -> context.resources.getQuantityString(R.plurals.t3_hint_quizzes, count, count)
        T3Kind.APPROVAL -> context.resources.getQuantityString(R.plurals.t3_hint_approvals, count, count)
        T3Kind.STOPPED -> context.getString(R.string.t3_hint_stopped, count)
        T3Kind.DONE -> context.getString(R.string.t3_hint_done, count)
    }

    /** "55%": the running goosepipe update closest to done, the one [projectTarget] opens */
    fun running(context: Context): String? = GoosepipeLists.updates(context).filter { !it.finished }.maxByOrNull { it.percent }
        ?.let { context.getString(R.string.proj_hint_percent, it.percent) }

    /** Where the Projects list's hint leads: the most urgent waiting item, else the running update closest to done */
    fun projectTarget(context: Context): HintTarget? {
        val store = T3Store(context)
        if (store.signedIn && store.online == false) return null
        if (store.signedIn) {
            val items = T3Sync.cached(context)
            T3Hints.top(items)?.let { (kind, _) -> items.firstOrNull { it.kind == kind }?.let { item -> return HintTarget("t3/inbox", open = { f -> T3Open.open(f, item) }) } }
        }
        return if (running(context) != null) GoosepipeLists.target(context) else null
    }

    fun inbox(context: Context): String? = T3Store(context).takeIf { it.signedIn }?.let { T3Sync.cached(context).size.takeIf { n -> n > 0 }?.toString() }
}

internal fun t3Folders(): Folder = with(ProjectFolders) {
    root(ProjectRegistry.T3, hint = T3FolderHints::project, hintTarget = T3FolderHints::projectTarget, actions = ::t3Actions, children = listOf(
        data("inbox", R.string.t3_inbox, T3Icons.INBOX, T3Lists.INBOX, hint = T3FolderHints::inbox, actions = ::t3SignInAction),
        data("updates", R.string.project_updates, FolderIcons.PROGRESS, GoosepipeLists.UPDATES, hint = T3FolderHints::running, hintTarget = GoosepipeLists::target),
    ))
}

/** Opens inbox items: a quiz's pages, an approval's sheet, a stopped or finished update's summary */
internal object T3Open {

    /** The page that opens for [item]; null for an approval (a sheet) */
    fun route(item: T3Item): NavRoute? = when (item.kind) {
        T3Kind.QUIZ -> item.requestId?.let { Routes.t3Quiz(item.threadId, it) }
        T3Kind.APPROVAL -> null
        T3Kind.STOPPED, T3Kind.DONE -> T3SummaryPageFragment.route(item)
    }

    fun open(from: Fragment, item: T3Item) {
        if (item.kind == T3Kind.APPROVAL) {
            val activity = from.activity ?: return
            T3ApprovalSheet.show(activity, item)
        } else Nav.open(from, route(item))
    }

    /**
     * From a notification (via MainActivity): pops to Home and opens the item for [threadId] and [requestId] or [turnId], read
     * from the kept inbox or, if it isn't there, from the server. An item that's no longer waiting says so.
     */
    fun fromNotification(activity: androidx.fragment.app.FragmentActivity, nav: androidx.navigation.NavController, threadId: String, requestId: String?, turnId: String?) {
        val app = activity.applicationContext
        fun match(items: List<T3Item>) = items.firstOrNull { it.threadId == threadId && (requestId == null || it.requestId == requestId) && (turnId == null || it.turnId == turnId) }
        fun show(item: T3Item?) {
            if (item == null) return app.showToast(app.getString(R.string.t3_item_gone))
            if (nav.currentDestination?.id != R.id.mainFragment) nav.popBackStack(R.id.mainFragment, false)
            if (item.kind == T3Kind.APPROVAL) return T3ApprovalSheet.show(activity, item)
            val route = route(item) ?: return
            runCatching { nav.navigate(route.destination, route.args, Nav.FADE) }
        }
        match(T3Sync.cached(app))?.let { return show(it) }
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        thread(name = "t3-open") {
            val items = T3Sync.refresh(app, force = true)
            main.post { show(items?.let(::match)) }
        }
    }
}

/** Settings › Projects › T3: the account, and which notifications make a sound */
internal fun t3SettingsRows(page: SettingsFragment): SettingsBaseFragment.Rows {
    val context = page.requireContext()
    val store = T3Store(context)
    val account = if (store.signedIn) listOf(
        page.row("t3.status", context.getString(R.string.t3_status), R.string.info_t3_status,
            value = context.getString(if (store.online == false) R.string.t3_offline else R.string.t3_online)),
        page.row("t3.account", context.getString(R.string.t3_sign_out), R.string.info_t3_account, value = store.server?.let { hostOf(it) }, control = Control.Opens) {
            Sheet(context).setMascot(Mascot.WARNING).setTitle(R.string.t3_sign_out)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.t3_sign_out) { _, _ ->
                    val app = context.applicationContext
                    thread(name = "t3-sign-out") {
                        runCatching { T3Api.from(app)?.signOut() }
                        T3Store(app).signOut()
                        page.view?.post { if (page.isAdded) page.render() }
                    }
                }.show()
        },
    ) else listOf(
        page.row("t3.account", context.getString(R.string.t3_sign_in), R.string.info_t3_account, control = Control.Opens) {
            page.t3SignIn { page.render() }
        },
    )
    val sounds = listOf(
        T3Kind.QUIZ to R.string.t3_sound_quiz, T3Kind.APPROVAL to R.string.t3_sound_approval,
        T3Kind.STOPPED to R.string.t3_sound_stopped, T3Kind.DONE to R.string.t3_sound_done,
    ).map { (kind, label) ->
        page.switch("t3.sound.${kind.wire}", context.getString(label), R.string.info_t3_sound, store.sound(kind)) { on ->
            store.setSound(kind, on)
            page.render()
        }
    }
    val optionStyle = page.segment("t3.optionStyle", context.getString(R.string.t3_option_style), R.string.info_t3_option_style,
        listOf(R.string.t3_option_plain, R.string.t3_option_lines, R.string.t3_option_boxes).map { context.getString(it) }, store.optionStyle) {
        store.optionStyle = it
        page.render()
    }
    return SettingsBaseFragment.Rows(
        listOf<SettingItem?>(SettingLabel(context.getString(R.string.t3_account))) + account +
            SettingLabel(context.getString(R.string.t3_sounds)) + sounds +
            SettingLabel(context.getString(R.string.t3_quiz)) + optionStyle +
            (if (app.olauncher.t3.T3Fcm.available(context)) null else page.row("t3.push", context.getString(R.string.t3_push_off), R.string.info_t3_push, value = context.getString(R.string.off))),
    )
}

/** "100.64.0.1:3773" out of an address */
private fun hostOf(server: String): String = server.substringAfter("://").substringBefore('/')
