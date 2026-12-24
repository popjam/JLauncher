package app.olauncher.ui

import app.olauncher.helper.GoosepipeUpdates
import app.olauncher.t3.T3Held
import app.olauncher.t3.T3OldMail
import app.olauncher.t3.T3PhoneKey
import app.olauncher.t3.T3PhoneSettings
import app.olauncher.ui.t3ui.BackToApp
import android.content.Context
import android.widget.Toast
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.Arrangement
import app.olauncher.helper.copyToClipboard
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Card
import app.olauncher.t3.T3CardList
import app.olauncher.t3.T3CardWords
import app.olauncher.t3.machineWords
import app.olauncher.t3.T3Cards
import app.olauncher.t3.T3Tone
import app.olauncher.t3.T3Outbox
import app.olauncher.t3.T3OutState
import app.olauncher.t3.T3Outgoing
import app.olauncher.t3.T3Hints
import app.olauncher.t3.T3Pa
import app.olauncher.t3.T3HintWords
import app.olauncher.t3.T3Inbox
import app.olauncher.t3.T3InboxMeta
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3Lock
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Sync
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Project
import app.olauncher.t3.T3DraftRules
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3ProjectOrder
import app.olauncher.t3.T3Requests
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

    val ARCHIVE = icon(
        "...........",
        "XXXXXXXXXXX",
        "X.........X",
        "XXXXXXXXXXX",
        ".X.......X.",
        ".X..XXX..X.",
        ".X.......X.",
        ".X.......X.",
        ".XXXXXXXXX.",
        "...........",
        "...........",
    )

    val GAUGE = icon(
        "...........",
        "...XXXXX...",
        ".XX.....XX.",
        ".X.......X.",
        "X.......X.X",
        "X......X..X",
        "X.....X...X",
        "X....X....X",
        "X...XXX...X",
        "X...XXX...X",
        "...........",
    )

    val THERMOMETER = icon(
        "....XXX....",
        "....X.X....",
        "....X.X.XX.",
        "....XXX....",
        "....XXX.XX.",
        "....XXX....",
        "...XXXXX...",
        "..XXXXXXX..",
        "..XXXXXXX..",
        "...XXXXX...",
        "...........",
    )

    val CHIP = icon(
        "..X.X.X.X..",
        "...........",
        "XXXXXXXXXXX",
        "X.........X",
        "X.XX.XX.X.X",
        "X.XX.XX.X.X",
        "X.........X",
        "XXXXXXXXXXX",
        "...........",
        "..X.X.X.X..",
        "...........",
    )

    val DISK = icon(
        "...........",
        "...........",
        ".XXXXXXXXX.",
        ".X.......X.",
        ".X.......X.",
        ".XXXXXXXXX.",
        ".X.......X.",
        ".X.....X.X.",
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
    const val ADDED = "t3.added"
    const val SKILLS = "t3.skills"
    const val ORDER = "t3.order"
    const val STATS = "t3.stats"
    const val OLD = "t3.old"
    const val CHANGES = "t3.changes"

    fun sources(): Map<String, DataLists.Source> = mapOf(INBOX to inboxSource(), PROJECTS to projectsSource(),
        ADDED to T3DraftLists.addedSource(), SKILLS to T3DraftLists.skillsSource(), ORDER to T3OrderList.source(),
        STATS to statsSource(), OLD to oldSource(), T3SettingsLists.SETTINGS to T3SettingsLists.source(), CHANGES to AssistantChangesList.source()) + T3UsageLists.sources()

    private fun statsSource() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.t3_stats) },
        icon = { _, _ -> T3Icons.GAUGE },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, "t3") } },
        actions = { context, _ ->
            t3SignInAction(context).ifEmpty {
                listOf(ListAction(context.getString(R.string.project_refresh), StatIcons.LOOP, status = ::refreshStatus) { f ->
                    (f as? DataListPageFragment)?.reload()
                })
            }
        },
        searchable = { false },
        loadsWhenShown = { true },
        preloads = false,
        live = DataLists.Live({ T3PhoneSettings.statsSeconds(it) }, failed = { rows -> rows.singleOrNull()?.let { it.key == "offline" || it.key == "loadFailed" } == true }),
        reorder = { context, _, keys ->
            val shown = keys.filter { !it.startsWith("app:") && !it.startsWith("off:") }
            Arrangement.saveDragged(context, STATS_ORDER, shown)
        },
        load = { context, _ -> statsRows(context) },
    )

    private fun refreshStatus(page: DataListPageFragment): Pair<String, String?> {
        val context = page.requireContext()
        if (page.loading) return context.getString(R.string.project_refreshing) to null
        val at = page.loadedTime ?: return context.getString(R.string.project_refresh) to null
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(),
            if (android.text.format.DateFormat.is24HourFormat(context)) "Hms" else "hmsa")
        val time = android.text.format.DateFormat.format(pattern, at).toString()
        return context.getString(R.string.project_refresh) to context.getString(R.string.project_updated_at, time)
    }

    private const val STATS_ORDER = "t3.stats"

    private fun statsRows(context: Context): List<DataRow> {
        val offline = listOf(DataRow("offline", context.getString(R.string.t3_offline), section = true))
        val api = T3Api.from(context) ?: return offline
        val json = try {
            api.statsJson()
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Store(context).signOut()
            return offline
        }
        val amber = ProjectRegistry.T3_AMBER
        fun gb(bytes: Double) = if (app.olauncher.t3.T3Stats.underGb(bytes)) context.getString(R.string.t3_stats_mb, app.olauncher.t3.T3Stats.mb(bytes))
            else context.getString(R.string.t3_stats_gb, app.olauncher.t3.T3Stats.gb(bytes))
        fun ofTotal(a: app.olauncher.t3.T3StatAmount) =
            context.getString(R.string.t3_stats_of_gb, app.olauncher.t3.T3Stats.gb(a.used), app.olauncher.t3.T3Stats.wholeGb(a.total))
        val machines = app.olauncher.t3.T3Stats.parse(json)
        T3StatsPeak.save(context, app.olauncher.t3.T3Stats.peak(machines))
        return machines.flatMap { machine ->
            val id = machine.environmentId
            val header = DataRow("m:$id", machine.name, section = true)
            val stats = machine.stats ?: return@flatMap listOf(header,
                DataRow("off:$id", context.getString(R.string.t3_offline), StatIcons.SLEEP, amber))
            val meters = listOfNotNull(
                stats.cpuPercent?.let { DataRow("cpu:$id", context.getString(R.string.t3_stats_processor), T3Icons.GAUGE, amber,
                    context.getString(R.string.t3_stats_percent, it)) },
                stats.memory?.let { DataRow("mem:$id", context.getString(R.string.t3_stats_memory), T3Icons.CHIP, amber, ofTotal(it)) },
                stats.wsl?.let { DataRow("wsl:$id", context.getString(R.string.t3_stats_wsl), StatIcons.CODE, amber, ofTotal(it)) },
                stats.heat?.let { DataRow("heat:$id", context.getString(R.string.t3_stats_heat), T3Icons.THERMOMETER, amber, heatHint(context, it)) },
                stats.battery?.let { DataRow("bat:$id", context.getString(R.string.t3_stats_battery), StatIcons.BATTERY, amber, batteryHint(context, it)) },
            ) + stats.disks.map { d ->
                val letter = app.olauncher.t3.T3Stats.driveLetter(d.name)
                val name = if (letter != null) context.getString(R.string.t3_stats_drive, letter) else d.name.ifBlank { context.getString(R.string.t3_stats_disk) }
                DataRow("disk:$id:${d.name}", name, T3Icons.DISK, amber, if (app.olauncher.t3.T3Stats.overTb(d.free)) context.getString(R.string.t3_stats_tb_free, app.olauncher.t3.T3Stats.tb(d.free))
                    else context.getString(R.string.t3_stats_gb_free, app.olauncher.t3.T3Stats.gb(d.free)))
            }
            val byKey = meters.associateBy { it.key }
            val ordered = Arrangement.order(context, STATS_ORDER, meters.map { it.key }).mapNotNull { byKey[it] }
            listOf(header) + ordered + stats.programs.mapIndexed { i, p ->
                DataRow("app:$id:$i", p.name, StatIcons.SCREEN, amber, gb(p.bytes), fixed = true)
            }
        }.ifEmpty { offline }
    }

    private fun heatHint(context: Context, heat: app.olauncher.t3.T3StatHeat): String {
        val word = context.getString(when (heat.level) {
            app.olauncher.t3.T3HeatLevel.NORMAL -> R.string.t3_stats_heat_normal
            app.olauncher.t3.T3HeatLevel.WARM -> R.string.t3_stats_heat_warm
            app.olauncher.t3.T3HeatLevel.HOT -> R.string.t3_stats_heat_hot
            app.olauncher.t3.T3HeatLevel.CRITICAL -> R.string.t3_stats_heat_critical
        })
        val celsius = heat.celsius ?: return word
        return if (heat.level == app.olauncher.t3.T3HeatLevel.NORMAL) context.getString(R.string.t3_stats_celsius, celsius)
            else context.getString(R.string.t3_stats_celsius_level, celsius, word)
    }

    private fun batteryHint(context: Context, battery: app.olauncher.t3.T3StatBattery): String = context.getString(when {
        battery.onBattery -> R.string.t3_stats_battery_draining
        battery.charging -> R.string.t3_stats_battery_charging
        else -> R.string.t3_stats_percent
    }, battery.percent)

    /** The Inbox row's icon, colour and hint word for [item] */
    private fun look(item: T3Item): Triple<String, Int, Int> =
        if (item.ongoing) Triple(FolderIcons.CLOCK, ProjectRegistry.T3_AMBER, R.string.t3_kind_ongoing) else look(item.kind)

    private fun look(kind: T3Kind): Triple<String, Int, Int> = when (kind) {
        T3Kind.QUIZ -> Triple(T3Icons.QUESTION, ProjectRegistry.T3_AMBER, R.string.t3_kind_quiz)
        T3Kind.APPROVAL -> Triple(FolderIcons.KEY, ProjectRegistry.T3_AMBER, R.string.t3_kind_approve)
        T3Kind.STOPPED -> Triple(StatIcons.CROSS, Style.Palette.RED, R.string.t3_kind_stopped)
        T3Kind.DONE -> Triple(StatIcons.CHECK, Style.Palette.GREEN, R.string.t3_kind_done)
        T3Kind.WAITING -> Triple(FolderIcons.CLOCK, ProjectRegistry.T3_AMBER, R.string.t3_kind_waiting)
        T3Kind.SECRET -> Triple(FolderIcons.KEY, ProjectRegistry.T3_AMBER, R.string.t3_kind_password)
        T3Kind.YESNO -> Triple(T3Icons.QUESTION, ProjectRegistry.T3_AMBER, R.string.t3_kind_yesno)
    }

    /** The words of the rows' hints: "Quiz", "Mac offline", "Snoozed" */
    fun hintWords(context: Context) = T3HintWords(
        kind = { kind -> context.getString(look(kind).third) },
        offline = { machine -> context.getString(R.string.t3_machine_offline, machine) },
        offlineAlone = context.getString(R.string.t3_offline),
        snoozed = context.getString(R.string.t3_snoozed),
        ongoing = context.getString(R.string.t3_kind_ongoing),
    )

    fun cardWords(context: Context) = T3CardWords(
        question = context.getString(R.string.t3_card_question),
        questions = { n -> context.getString(R.string.t3_card_questions, n) },
        allow = context.getString(R.string.t3_kind_approve),
        allows = { n -> context.getString(R.string.t3_card_allows, n) },
        password = context.getString(R.string.t3_kind_password),
        passwords = { n -> context.getString(R.string.t3_card_passwords, n) },
        signIn = context.getString(R.string.t3_card_sign_in),
        done = context.getString(R.string.t3_kind_done),
        stopped = context.getString(R.string.t3_kind_stopped),
        ongoing = context.getString(R.string.t3_kind_ongoing),
        snoozed = context.getString(R.string.t3_snoozed),
        offline = { m -> context.getString(R.string.t3_machine_offline, m) },
        offlineAlone = context.getString(R.string.t3_offline),
        restarting = { m -> context.getString(R.string.t3_machine_restarting, m) },
        restartingAlone = context.getString(R.string.t3_restarting),
        sendsAfterRestart = context.getString(R.string.t3_sends_after_restart),
    )

    fun toneColor(tone: T3Tone): Int? = when (tone) {
        T3Tone.ASK -> ProjectRegistry.T3_AMBER
        T3Tone.INFO -> Style.Palette.BLUE_DEEP
        T3Tone.PLAIN -> null
    }

    private fun cardRow(context: Context, card: T3Card, items: List<T3Item>, meta: T3InboxMeta, list: T3CardList, words: T3HintWords,
                        cardWords: T3CardWords, held: List<T3Outgoing>): DataRow? {
        val item = T3Cards.primary(card, items) ?: return null
        val base = inboxRow(context, item, meta, words)
        val answer = T3Cards.heldAnswer(card, held)
        val hint = T3Cards.hint(card, list.machines, meta.machines.size > 1 || list.machines.size > 1, cardWords, answer != null,
            T3Held.words(context, item.environmentId))
        return DataRow(card.key, card.threadTitle.ifBlank { card.projectTitle }.ifBlank { base.name }, base.icon, base.color, hint.text,
            searchText = base.searchText, onTap = base.onTap,
            actions = base.actions + listOfNotNull(answer?.let { T3QueueRows.cancelAction(context, it) }), valueColor = toneColor(hint.tone))
    }

    fun inboxRow(context: Context, item: T3Item, meta: T3InboxMeta = T3Sync.meta(context), words: T3HintWords = hintWords(context)): DataRow {
        val (kindIcon, kindColor, _) = look(item)
        val icon = if (meta.icons.isEmpty()) null else T3Inbox.resolve(meta.icons, item.iconId, item.projectTitle)
        val snoozeActions = when {
            item.key.isBlank() || item.environmentId == null -> emptyList()
            T3Inbox.snoozed(item) -> listOf(DataAction(context.getString(R.string.t3_unsnooze)) { f -> snooze(f, item, null); false })
            else -> meta.snoozeMinutes.map { m ->
                DataAction(context.getString(R.string.t3_snooze_for, T3Inbox.duration(m))) { f -> snooze(f, item, m); false }
            }
        }
        val stoppable = item.key.isNotBlank() && item.requestId != null && (item.kind == T3Kind.QUIZ || item.kind == T3Kind.APPROVAL || item.kind == T3Kind.YESNO)
        val clearable = item.key.isNotBlank() && item.kind == T3Kind.WAITING
        val actions = if (item.kind == T3Kind.SECRET && item.requestId != null) snoozeActions + DataAction(context.getString(R.string.t3r_decline)) { f ->
            decline(f.requireContext().applicationContext, item)
            false
        } else if (clearable) snoozeActions + DataAction(context.getString(R.string.clear)) { f ->
            stopUpdate(f.requireContext().applicationContext, item)
            false
        } else if (!stoppable) snoozeActions else snoozeActions + DataAction(context.getString(R.string.t3_stop_update)) { f ->
            val app = f.requireContext().applicationContext
            Sheet(f.requireContext())
                .setMascot(Mascot.WARNING)
                .setTitle(R.string.t3_stop_update_title)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.t3_stop) { _, _ -> stopUpdate(app, item) }
                .setDestructive()
                .show()
            false
        }
        return DataRow(item.key, item.threadTitle.ifBlank { item.projectTitle }, icon?.grid ?: kindIcon, icon?.color ?: kindColor,
            T3Inbox.hint(item, meta.machines, words), searchText = item.title, onTap = { f -> T3Open.open(f, item) }, actions = actions)
    }

    private fun closedRow(context: Context, item: T3Item, meta: T3InboxMeta): DataRow {
        val icon = if (meta.icons.isEmpty()) null else T3Inbox.resolve(meta.icons, item.iconId, item.projectTitle)
        val requestId = item.requestId.orEmpty()
        val remove = DataAction(context.getString(R.string.t3_old_remove)) { f ->
            val c = f.requireContext()
            Sheet(c)
                .setMascot(Mascot.WARNING)
                .setTitle(c.getString(R.string.t3q_closed_remove_title))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.t3_old_remove) { _, _ ->
                    app.olauncher.ui.t3quiz.QuizSession.discard(c.applicationContext, item.threadId, requestId)
                    DataLists.changed()
                }
                .setDestructive()
                .show()
            false
        }
        return DataRow("closed:${item.threadId}/$requestId", item.threadTitle.ifBlank { item.projectTitle }, icon?.grid ?: T3Icons.QUESTION,
            icon?.color ?: ProjectRegistry.T3_AMBER, context.getString(R.string.t3q_closed_hint), searchText = item.title,
            onTap = { f -> Nav.open(f, Routes.t3Quiz(item.threadId, requestId)) }, actions = listOf(remove))
    }

    private fun stopUpdate(app: Context, item: T3Item) {
        thread(name = "t3-stop-update") {
            val failure = T3Sync.dismiss(app, item) ?: return@thread
            val text = if (failure.ownerOffline) failure.machineWords(app, item.machine)
                else app.getString(R.string.t3_cant_reach)
            android.os.Handler(android.os.Looper.getMainLooper()).post { app.showToast(text) }
        }
    }

    private fun decline(app: Context, item: T3Item) {
        val requestId = item.requestId ?: return
        thread(name = "t3-decline") {
            val text = try {
                T3Api.from(app)?.answerSecret(item.threadId, requestId, T3Requests.declineBody(), item.environmentId) ?: throw T3Failure(0, "")
                T3Sync.dropRequest(app, item.threadId, requestId)
                app.getString(R.string.t3r_declined)
            } catch (e: T3Failure) {
                if (e.unauthorized) T3Sync.signedOut(app)
                when (T3Requests.outcome(e.status, e.message, e.reason)) {
                    T3Requests.Outcome.OFFLINE -> if (e.status == 503) e.machineWords(app, item.machine) else app.getString(R.string.t3_cant_reach)
                    T3Requests.Outcome.OUTDATED -> app.getString(R.string.t3_machine_outdated, item.machine.ifBlank { "T3" })
                    T3Requests.Outcome.INSECURE -> app.getString(R.string.t3r_tailscale)
                    T3Requests.Outcome.FAILED -> e.message?.takeIf { it.isNotBlank() } ?: app.getString(R.string.t3q_send_failed)
                    else -> {
                        T3Sync.dropRequest(app, item.threadId, requestId)
                        app.getString(R.string.t3_item_gone)
                    }
                }
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post { app.showToast(text) }
        }
    }

    private fun clearInbox(app: Context) {
        thread(name = "t3-clear") {
            val failures = T3Sync.clearAll(app)
            val (item, failure) = failures.firstOrNull() ?: return@thread
            val text = if (failure.ownerOffline) failure.machineWords(app, item.machine)
                else app.getString(R.string.t3_cant_reach)
            android.os.Handler(android.os.Looper.getMainLooper()).post { app.showToast(text) }
        }
    }

    /** Snoozes [item] for [minutes] (null: wakes it) off the main thread; says so when it can't */
    private fun snooze(f: Fragment, item: T3Item, minutes: Int?) {
        val app = f.requireContext().applicationContext
        thread(name = "t3-snooze") {
            val failure = T3Sync.snooze(app, item.key, minutes) ?: return@thread
            val text = when {
                failure.answered -> app.getString(R.string.t3_item_gone)
                failure.ownerOffline -> failure.machineWords(app, item.machine)
                else -> app.getString(R.string.t3_cant_reach)
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post { app.showToast(text) }
        }
    }

    private fun inboxSource() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.t3_inbox) },
        icon = { _, _ -> T3Icons.INBOX },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, "t3") } },
        actions = { context, _ -> t3SignInAction(context) },
        headerAction = { context, _ ->
            val any = T3Lock.current(context) == null && T3Store(context).signedIn && (T3Sync.cached(context).isNotEmpty() || app.olauncher.t3.T3Outbox.list(context).any { !it.assistant })
            if (!any) null else ListAction(context.getString(R.string.clear)) { f -> clearInbox(f.requireContext().applicationContext) }
        },
        searchable = { false },
        load = { context, _ ->
            val all = T3Sync.refresh(context) ?: T3Sync.cached(context)
            val locked = T3Lock.current(context) != null
            val paLocked = T3Lock.assistantLocked(T3Lock.current(context))
            val items = if (locked) T3Inbox.duringLock(all, paLocked, T3Lock.current(context)?.held == true) else all
            val meta = T3Sync.meta(context)
            val words = hintWords(context)
            var failed: Throwable? = null
            val queued = if (locked) emptyList() else runCatching { T3QueueRows.rows(context, meta, all.map { it.key }.toSet()) }.getOrDefault(emptyList())
            val open = items.map { "${it.threadId}/${it.requestId}" }.toSet()
            val closed = if (locked) emptyList() else runCatching {
                app.olauncher.ui.t3quiz.QuizSession.closedItems(context).filter { "${it.threadId}/${it.requestId}" !in open }.map { closedRow(context, it, meta) }
            }.getOrDefault(emptyList())
            val list = T3Sync.cardList(context)
            val cards = T3Sync.cards(context)
            val itemRows = if (list != null && cards != null) {
                val raw = T3Sync.rawItems(context)
                val held = T3Outbox.list(context)
                val shown = T3Cards.newestFirst(if (locked) T3Cards.duringLock(cards, raw, paLocked, T3Lock.current(context)?.held == true) else cards)
                val cardWords = cardWords(context)
                shown.mapNotNull { card ->
                    runCatching { cardRow(context, card, raw, meta, list, words, cardWords, held) }.onFailure { e ->
                        android.util.Log.w("T3", "Inbox card ${card.key}", e)
                        if (failed == null) failed = e
                    }.getOrNull()
                }
            } else T3Inbox.newestFirst(items).mapNotNull { item ->
                runCatching { inboxRow(context, item, meta, words) }.onFailure { e ->
                    android.util.Log.w("T3", "Inbox row ${item.key}", e)
                    if (failed == null) failed = e
                }.getOrNull()
            }
            val rows = queued + closed + itemRows
            rows + listOfNotNull(failed?.let { DataRow("rowFailed", context.getString(R.string.list_load_failed, it.toString().take(120)), section = true, wrap = true) })
        },
    )

    private fun oldSource() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.t3_old_mail) },
        icon = { _, _ -> T3Icons.ARCHIVE },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, "t3") } },
        actions = { context, _ -> t3SignInAction(context) },
        loadsWhenShown = { true },
        load = { context, _ ->
            if (!T3Store(context).signedIn) emptyList()
            else {
                val fresh = T3OldMail.refresh(context)
                val list = fresh ?: T3OldMail.cached(context)
                val words = hintWords(context)
                val machines = list?.unavailable.orEmpty().map { m ->
                    DataRow("off:${m.name}", context.getString(if (m.outdated) R.string.t3_machine_outdated else R.string.t3_machine_offline, m.name), section = true)
                }
                val offline = if (fresh == null) listOf(DataRow("offline", context.getString(R.string.t3_offline), section = true)) else emptyList()
                offline + machines + list?.items.orEmpty().mapNotNull { item ->
                    runCatching { oldRow(context, item, list!!.icons, words) }.getOrNull()
                }
            }
        },
    )

    private fun oldRow(context: Context, item: T3Item, icons: List<app.olauncher.t3.T3Icon>, words: T3HintWords): DataRow {
        val (kindIcon, kindColor, _) = look(item.kind)
        val icon = if (icons.isEmpty()) null else T3Inbox.resolve(icons, item.iconId, item.projectTitle)
        val actions = if (item.turnId == null) emptyList() else listOf(
            DataAction(context.getString(R.string.t3_old_back_to_inbox)) { f -> oldAction(f, item, unread = true); false },
            DataAction(context.getString(R.string.t3_old_copy)) { f -> f.requireContext().copyToClipboard(T3OldMail.copyText(item)); false },
            DataAction(context.getString(R.string.t3_old_remove)) { f ->
                val c = f.requireContext()
                Sheet(c)
                    .setMascot(Mascot.WARNING)
                    .setTitle(c.getString(R.string.t3_old_remove_title))
                    .setMessage(c.getString(R.string.t3_old_remove_detail))
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.t3_old_remove) { _, _ -> oldAction(f, item, unread = false) }
                    .setDestructive()
                    .show()
                false
            },
        )
        return DataRow(item.key, item.threadTitle.ifBlank { item.projectTitle }, icon?.grid ?: kindIcon, icon?.color ?: kindColor,
            words.kind(item.kind), searchText = item.title, onTap = { f -> Nav.open(f, T3SummaryPageFragment.route(f.requireContext(), item, old = true)) },
            actions = actions)
    }

    private fun oldAction(f: Fragment, item: T3Item, unread: Boolean) {
        val app = f.requireContext().applicationContext
        val page = f as? DataListPageFragment
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        thread(name = "t3-old") {
            val failure = if (unread) T3OldMail.unread(app, item) else T3OldMail.remove(app, item)
            main.post {
                if (failure == null) {
                    if (page?.isAdded == true) page.reload()
                    return@post
                }
                app.showToast(when {
                    failure.answered -> app.getString(R.string.t3_old_gone)
                    failure.ownerOffline -> failure.machineWords(app, item.machine)
                    else -> app.getString(R.string.t3_cant_reach)
                })
            }
        }
    }

    /** The projects to start an update in, from T3 (the last list kept when it can't be reached) */
    private fun projectsSource() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.t3_new_update) },
        icon = { _, _ -> ADD_ICON },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, "t3") } },
        searchable = { false },
        // One hand-set order for every list of projects on the phone: dragged here
        // One hand-set order for every list of T3 projects, on every device (sent to T3 Mod's shared settings)
        reorder = { context, _, keys -> app.olauncher.t3.T3OrderSync.dragged(context, T3OrderList.kept(context), keys) },
        load = { context, _ ->
            val projects = projects(context)?.let { T3ProjectOrder.apply(it, T3Drafts.projectOrder(context)) }
            if (projects == null) listOf(DataRow("offline", context.getString(R.string.t3_offline), section = true))
            else if (projects.isEmpty()) listOf(DataRow("none", context.getString(R.string.t3_no_projects), section = true))
            else {
                // The shared icon set when the server sends one, else JLauncher's own project icons
                val icons = T3Store(context).projectsJson?.let { runCatching { T3Inbox.icons(org.json.JSONObject(it).optJSONArray("icons")) }.getOrNull() }.orEmpty()
                projects.map { p ->
                    val shared = if (icons.isEmpty()) null else T3Inbox.resolve(icons, p.iconId, p.title)
                    val project = ProjectRegistry.upgraded(p.title) ?: ProjectRegistry.upgraded(p.id)
                    DataRow(T3DraftRules.projectKey(p), p.title, shared?.grid ?: project?.icon ?: StatIcons.FOLDER, shared?.color ?: project?.color ?: ProjectRegistry.T3_AMBER,
                        onTap = { f -> Nav.open(f, T3NewUpdateFragment.route(p)) })
                }
            }
        },
    )

    /** Null when T3 can't be reached and nothing is kept (blocks) */
    fun projects(context: Context): List<T3Project>? {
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
    else listOf(ListAction(context.getString(R.string.t3_new_update),
        locked = T3Lock.lockedFor(context, T3Lock.Surface.NEW_UPDATE) != null) { f ->
        Nav.open(f, DataLists.route(f.requireContext(), T3Lists.PROJECTS))
    })

/** The hints, from what [T3Sync] and goosepipe's updates kept (they run off the main thread) */
private object T3FolderHints {

    /** The Projects list's: Offline, else the most urgent waiting kind with its count, else how many updates run */
    fun project(context: Context): String? {
        val store = T3Store(context)
        if (store.signedIn && store.online == false) return context.getString(R.string.t3_offline)
        if (store.signedIn) {
            val lock = T3Lock.current(context)
            val locked = lock != null
            T3Hints.top(T3Sync.cached(context).let { all -> if (locked) T3Inbox.duringLock(all, T3Lock.assistantLocked(lock), lock?.held == true) else all })?.let { (kind, count) -> return topText(context, kind, count) }
            if (locked) return null
        }
        return running(context)
    }

    private fun topText(context: Context, kind: T3Kind, count: Int): String = when (kind) {
        T3Kind.SECRET -> context.resources.getQuantityString(R.plurals.t3_hint_passwords, count, count)
        T3Kind.QUIZ -> context.resources.getQuantityString(R.plurals.t3_hint_quizzes, count, count)
        T3Kind.YESNO -> context.resources.getQuantityString(R.plurals.t3_hint_questions, count, count)
        T3Kind.APPROVAL -> context.resources.getQuantityString(R.plurals.t3_hint_approvals, count, count)
        T3Kind.STOPPED -> context.getString(R.string.t3_hint_stopped, count)
        T3Kind.DONE -> context.getString(R.string.t3_hint_done, count)
        T3Kind.WAITING -> context.getString(R.string.t3_hint_waiting, count)
    }

    fun running(context: Context): String? {
        val running = GoosepipeLists.updates(context).filter { !it.finished }
        running.filter { it.waiting == null }.maxByOrNull { it.percent }?.let { return context.getString(R.string.proj_hint_percent, it.percent) }
        return if (running.isEmpty()) null else context.getString(R.string.gp_waiting)
    }

    /** Where the Projects list's hint leads: the most urgent waiting item, else the running update closest to done */
    fun projectTarget(context: Context): HintTarget? {
        val store = T3Store(context)
        if (store.signedIn && store.online == false) return null
        if (store.signedIn) {
            val lock = T3Lock.current(context)
            val items = T3Sync.cached(context).let { all -> if (lock != null) T3Inbox.duringLock(all, T3Lock.assistantLocked(lock), lock?.held == true) else all }
            T3Hints.top(items)?.let { (kind, _) -> items.firstOrNull { it.kind == kind || (kind == T3Kind.QUIZ && it.kind == T3Kind.YESNO) }?.let { item -> return HintTarget("t3/inbox", open = { f -> T3Open.open(f, item) }) } }
        }
        return if (running(context) != null) GoosepipeLists.target(context) else null
    }

    fun assistant(context: Context): String? = app.olauncher.t3.T3AssistantStore.unread(context).takeIf { it > 0 }?.toString()

    fun old(context: Context): String? = T3Store(context).takeIf { it.signedIn }?.let {
        T3OldMail.cached(context)?.items?.size?.takeIf { n -> n > 0 }?.toString()
    }

    fun inbox(context: Context): String? = T3Store(context).takeIf { it.signedIn }?.let {
        val locked = T3Lock.current(context) != null
        if (!locked && T3Outbox.list(context).any { o -> o.state == T3OutState.NOT_SENT }) return context.getString(R.string.t3p_not_sent)
        val cards = T3Sync.cards(context)
        if (cards != null) {
            val shown = if (locked) T3Cards.duringLock(cards, T3Sync.rawItems(context), T3Lock.assistantLocked(T3Lock.current(context)), T3Lock.current(context)?.held == true) else cards
            return shown.count { card -> !T3Cards.snoozed(card) }.takeIf { n -> n > 0 }?.toString()
        }
        val items = T3Sync.cached(context).let { all -> if (locked) T3Inbox.duringLock(all, T3Lock.assistantLocked(T3Lock.current(context)), T3Lock.current(context)?.held == true) else all }
        items.count { item -> !T3Inbox.snoozed(item) }.takeIf { n -> n > 0 }?.toString()
    }
}

internal object T3StatsPeak {
    private const val PREFS = "t3stats"

    fun save(context: Context, peak: Int?) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (peak == null || prefs.getInt("peak", -1) == peak) return
        prefs.edit().putInt("peak", peak).apply()
        ProjectFolders.redoRows(context, ProjectRegistry.T3)
        DataLists.changed(DataLists.FOLDER)
    }

    fun hint(context: Context): String? {
        if (!T3Store(context).signedIn) return null
        val peak = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("peak", -1).takeIf { it >= 0 } ?: return null
        return context.getString(R.string.t3_stats_percent, peak)
    }
}

internal fun t3Folders(): Folder = with(ProjectFolders) {
    root(ProjectRegistry.T3, hint = T3FolderHints::project, hintTarget = T3FolderHints::projectTarget, actions = ::t3Actions, onShown = T3RowNumbers::shown, children = listOf(
        Folder("assistant", { app.olauncher.t3.T3AssistantStore.name(it) }, T3Pa.GRID, Folder.Kind.Page { AssistantPageFragment.route() },
            hint = T3FolderHints::assistant, shown = { app.olauncher.t3.T3AssistantStore.usable(it) && app.olauncher.t3.T3AssistantStore.chat(it)?.enabled != false }),
        data("inbox", R.string.t3_inbox, T3Icons.INBOX, T3Lists.INBOX, hint = T3FolderHints::inbox,
            settings = ::t3InboxSettingsRows),
        data("old", R.string.t3_old_mail, T3Icons.ARCHIVE, T3Lists.OLD, hint = T3FolderHints::old),
        data("updates", R.string.project_updates, FolderIcons.PROGRESS, GoosepipeLists.UPDATES, hint = T3FolderHints::running, hintTarget = GoosepipeLists::target),
        data("stats", R.string.t3_stats, T3Icons.GAUGE, T3Lists.STATS, hint = T3StatsPeak::hint),
        data("usage", R.string.t3_usage, T3UsageIcons.USAGE, T3UsageLists.USAGE, hint = T3UsageLists::hint, hintTarget = T3UsageLists::hintTarget,
            projectSettings = true),
    ))
}

internal object T3Open {

    fun route(context: Context, item: T3Item): NavRoute? = when (item.kind) {
        T3Kind.QUIZ -> item.requestId?.let { Routes.t3Quiz(item.threadId, it) }
        T3Kind.APPROVAL, T3Kind.SECRET, T3Kind.YESNO -> T3SummaryPageFragment.requestRoute(context, item)
        T3Kind.STOPPED, T3Kind.DONE, T3Kind.WAITING -> T3SummaryPageFragment.route(context, item)
    }

    fun open(from: Fragment, item: T3Item) {
        from.context?.let { if (T3Gate.refusesItem(it, item)) return }
        Nav.open(from, route(from.requireContext(), item))
    }

    fun thread(from: Fragment, environmentId: String, threadId: String) {
        val app = from.requireContext().applicationContext
        fun mine(i: T3Item) = i.threadId == threadId && (i.environmentId == null || i.environmentId == environmentId)
        fun openKept(): Boolean {
            val waiting = T3Sync.cached(app).filter(::mine).maxByOrNull { it.at }
            if (waiting != null) {
                open(from, waiting)
                return true
            }
            val old = T3OldMail.cached(app)?.items?.filter(::mine)?.maxByOrNull { it.at }
            if (old != null) {
                if (!T3Gate.refusesItem(from.requireContext(), old)) Nav.open(from, T3SummaryPageFragment.route(app, old, old = true))
                return true
            }
            val update = GoosepipeLists.updates(app).firstOrNull { it.threadId == threadId && (it.environmentId == null || it.environmentId == environmentId) } ?: return false
            Nav.open(from, GoosepipeUpdatePageFragment.route(update.name))
            return true
        }
        if (openKept()) return
        thread(name = "t3-open-thread") {
            T3Sync.refresh(app, force = true)
            T3OldMail.refresh(app)
            runCatching { GoosepipeUpdates.fetch(app, force = true) }
            from.view?.post { if (from.isResumed && !openKept()) app.showToast(app.getString(R.string.t3_item_gone)) }
        }
    }

    fun fromNotification(activity: androidx.fragment.app.FragmentActivity, nav: androidx.navigation.NavController, threadId: String, requestId: String?, turnId: String?,
                         key: String? = null, fromApp: String? = null) {
        val app = activity.applicationContext
        fun match(items: List<T3Item>) = key?.let { k -> items.firstOrNull { it.key == k } }
            ?: items.firstOrNull { it.threadId == threadId && (requestId == null || it.requestId == requestId) && (turnId == null || it.turnId == turnId) }
        fun show(item: T3Item?) {
            if (item == null) return app.showToast(app.getString(R.string.t3_item_gone))
            if (T3Gate.refusesItem(activity, item)) return
            val route = route(app, item) ?: return
            BackToApp.arm(fromApp?.takeIf { nav.currentDestination?.id == R.id.mainFragment })
            runCatching { nav.navigate(route.destination, route.args, Nav.FADE) }.onFailure { BackToApp.clear() }
        }
        match(T3Sync.cached(app))?.let { return show(it) }
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        thread(name = "t3-open") {
            val items = T3Sync.refresh(app, force = true)
            main.post { show(items?.let(::match)) }
        }
    }
}

/** From the digest's notification: Home, then the Inbox */
internal fun openT3Inbox(activity: androidx.fragment.app.FragmentActivity, nav: androidx.navigation.NavController) {
    if (T3Gate.refusesSurface(activity, T3Lock.Surface.INBOX)) return
    if (nav.currentDestination?.id != R.id.mainFragment) nav.popBackStack(R.id.mainFragment, false)
    // The T3 › Inbox folder itself, so holding its title opens its settings and swiping up climbs to T3
    val route = ProjectFolders.route(activity, app.olauncher.helper.FolderPaths.child(ProjectRegistry.T3, "inbox"))
    runCatching { nav.navigate(route.destination, route.args, Nav.FADE) }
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
        T3Kind.WAITING to R.string.t3_sound_waiting, T3Kind.STOPPED to R.string.t3_sound_stopped, T3Kind.DONE to R.string.t3_sound_done,
    ).map { (kind, label) ->
        page.switch("t3.sound.${kind.wire}", context.getString(label), R.string.info_t3_sound, store.sound(kind)) { on ->
            store.setSound(kind, on)
            page.render()
        }
    }
    val summaryCards = page.segment("t3.summaryCards", context.getString(R.string.t3p_summary_cards), R.string.info_t3p_summary_cards,
        listOf(context.getString(R.string.t3p_one_card), context.getString(R.string.t3p_per_heading)), if (T3Drafts.perHeading(context)) 1 else 0) {
        T3Drafts.setPerHeading(context, it == 1)
        page.render()
    }
    val shared = if (store.signedIn) listOf(
        page.row("t3.sharedInbox", context.getString(R.string.t3_shared_inbox), R.string.info_t3_shared_inbox, control = Control.Opens) {
            Nav.open(page, Routes.itemSettings(page, SettingsFragment.PROJECTS, "t3/inbox"))
        },
        page.row("t3.order", context.getString(R.string.t3s_project_order), R.string.info_t3s_project_order, control = Control.Opens) {
            Nav.open(page, DataLists.route(context, T3Lists.ORDER))
        },
    ) else emptyList()
    val assistant = page.row("t3.assistant", context.getString(R.string.t3_quick_sheet), R.string.info_t3s_open_settings, control = Control.Opens) {
        Nav.open(page, Routes.itemSettings(page, SettingsFragment.PROJECTS, QuickSheetSettings.PATH))
    }
    val menuOrder = page.row("t3.menuOrder", context.getString(R.string.t3_reset_menu_order), R.string.info_t3_reset_menu_order, control = Control.Opens) {
        Sheet(context).setMascot(Mascot.WARNING).setTitle(R.string.t3_reset_menu_order)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.t3_reset) { _, _ ->
                app.olauncher.ui.t3ui.HoldMenu.resetOrder(context)
                Toast.makeText(context, R.string.t3_menu_order_reset, Toast.LENGTH_SHORT).show()
            }
            .show()
    }
    val voice = page.switch("t3s.sendInBackground", context.getString(R.string.t3s_send_in_background), R.string.info_t3s_send_in_background,
        app.olauncher.t3.T3QuickStore.sendInBackground(context)) { on ->
        app.olauncher.t3.T3QuickStore.setSendInBackground(context, on)
        page.render()
    }
    val groups = if (store.signedIn) listOf(t3SettingsLinkRow(page)) else emptyList()
    val phoneOnly = T3PhoneSettingRows.rows(page, listOf(T3PhoneKey.SCREENSHOT_MINUTES, T3PhoneKey.BURST_SECONDS, T3PhoneKey.MEDIA_DAYS,
        T3PhoneKey.MEDIA_MEGABYTES, T3PhoneKey.IMAGE_PX, T3PhoneKey.DISCARD_SECONDS, T3PhoneKey.SECRET_MINUTES, T3PhoneKey.STATS_SECONDS, T3PhoneKey.ROW_MINUTES))
    return SettingsBaseFragment.Rows(
        listOf<SettingItem?>(SettingLabel(context.getString(R.string.t3_account))) + account + groups + shared + assistant + menuOrder + voice + phoneOnly +
            SettingLabel(context.getString(R.string.t3_sounds)) + sounds +
            SettingLabel(context.getString(R.string.t3_summary)) + summaryCards +
            (if (app.olauncher.t3.T3Fcm.available(context)) null else page.row("t3.push", context.getString(R.string.t3_push_off), R.string.info_t3_push, value = context.getString(R.string.off))),
    )
}

internal fun t3SettingsLinkRow(page: SettingsFragment): SettingItem =
    page.row("t3.settings", page.requireContext().getString(R.string.t3_settings_title), R.string.info_t3_settings_open, control = Control.Opens) {
        Nav.open(page, DataLists.route(page.requireContext(), T3SettingsLists.SETTINGS))
    }

/** "100.64.0.1:3773" out of an address */
private fun hostOf(server: String): String = server.substringAfter("://").substringBefore('/')
