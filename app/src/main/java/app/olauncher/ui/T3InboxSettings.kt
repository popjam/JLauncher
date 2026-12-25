package app.olauncher.ui

import app.olauncher.t3.T3ServerSettingsRules
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.olauncher.R
import app.olauncher.helper.Lists
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.t3.T3AlertRule
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Clock
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Icon
import app.olauncher.t3.T3Inbox
import app.olauncher.t3.T3InboxPatch
import app.olauncher.t3.T3InboxProject
import app.olauncher.t3.T3InboxSettings
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3OptionStyleMigration
import app.olauncher.t3.T3ProjectRule
import app.olauncher.t3.T3QuizSettings
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Sync
import app.olauncher.t3.T3WatchdogSettings
import org.json.JSONObject
import kotlin.concurrent.thread

// Settings › Projects › T3 › Inbox: the shared inbox's settings, the same copy the PC, the Mac and T3 Mod's settings page
// edit (T3 Mod spec `.dev/updates/shared-inbox.md`, decision 13). Read with GET /inbox/settings and kept (T3Store), so the page
// draws at once; each change goes out as a PATCH of only what changed, shown before the PC answers and replaced by its copy.
// Editing an icon's pixels stays on T3 Mod's settings page; here a project picks one from the set.

/** The last read, so a page built again within a few seconds doesn't read again (and a failed read isn't retried in a loop) */
private object T3InboxSettingsLoad {
    const val FRESH_MS = 5_000L
    @Volatile var at = 0L
    @Volatile var loading = false
    @Volatile var failed = false
}

private val main = Handler(Looper.getMainLooper())

/** Reads the settings from the PC off the main thread, then draws [page] again */
private fun fetch(page: SettingsFragment) {
    val app = page.requireContext().applicationContext
    if (T3InboxSettingsLoad.loading) return
    T3InboxSettingsLoad.loading = true
    T3InboxSettingsLoad.at = System.currentTimeMillis()
    thread(name = "t3-inbox-settings") {
        try {
            val json = T3Api.from(app)?.inboxSettingsJson() ?: return@thread
            T3Store(app).inboxSettingsJson = json
            T3InboxSettingsLoad.failed = false
            T3OptionStyleMigration.run(app)
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Sync.signedOut(app)
            T3InboxSettingsLoad.failed = true
        } finally {
            T3InboxSettingsLoad.loading = false
            main.post { if (page.isAdded) page.render() }
        }
    }
}

/** Sends [patch]: shown at once, then the PC's copy; a failure says so and reads the PC's copy back */
private fun change(page: SettingsFragment, patch: JSONObject, redraw: Boolean = true) {
    val app = page.requireContext().applicationContext
    val store = T3Store(app)
    store.inboxSettingsJson?.let { kept -> runCatching { store.inboxSettingsJson = T3InboxPatch.applied(JSONObject(kept), patch).toString() } }
    if (redraw) page.render()
    thread(name = "t3-inbox-settings-patch") {
        try {
            val json = T3Api.from(app)?.patchInboxSettings(patch) ?: return@thread
            store.inboxSettingsJson = json
            // The snooze choices and icons show in the Inbox: read it again
            T3Sync.refresh(app, force = true)
        } catch (e: T3Failure) {
            if (e.unauthorized) T3Sync.signedOut(app)
            T3InboxSettingsLoad.at = 0
            main.post { app.showToast(e.message?.takeIf { e.status != 0 } ?: app.getString(R.string.t3_cant_reach)) }
        } finally {
            main.post { if (page.isAdded) page.render() }
        }
    }
}

/** The rows of Settings › Projects › T3 › Inbox */
internal fun t3InboxSettingsRows(page: SettingsFragment): SettingsBaseFragment.Rows {
    val context = page.requireContext()
    val store = T3Store(context)
    if (!store.signedIn) return SettingsBaseFragment.Rows(
        page.row("t3.inbox.signIn", context.getString(R.string.t3_sign_in), R.string.info_t3_account, control = Control.Opens) {
            page.t3SignIn { page.render() }
        },
    )
    if (System.currentTimeMillis() - T3InboxSettingsLoad.at > T3InboxSettingsLoad.FRESH_MS) fetch(page)
    val settings = T3InboxSettings.parse(store.inboxSettingsJson)
        ?: return SettingsBaseFragment.Rows(
            SettingLabel(context.getString(R.string.t3_shared_inbox)),
            page.row("t3.inbox.status", context.getString(R.string.t3_status), R.string.info_t3_status,
                value = context.getString(if (T3InboxSettingsLoad.failed) R.string.t3_offline else R.string.t3_loading)),
        )
    val severalMachines = settings.machines.size > 1
    val sharedQuiet = T3ServerSettingsRules.hasSharedQuiet(app.olauncher.t3.T3Settings.kept(context))
    return SettingsBaseFragment.Rows(listOf<SettingItem?>(t3SettingsLinkRow(page)) + rules(page, settings) + timing(page, settings) + (if (sharedQuiet) emptyList() else quiet(page, settings)) + more(page, settings) +
        summary(page, settings) + quizzes(page, settings) + watchdog(page, settings).filterNot { sharedQuiet && it is SettingRow && it.key.startsWith("t3.inbox.wd.quiet") } + desktop(page, settings) + machines(page, settings) + projects(page, settings, severalMachines) + icons(page, settings, severalMachines))
}

private fun ruleLabel(context: Context, rule: T3AlertRule) = context.getString(when (rule) {
    T3AlertRule.ALWAYS -> R.string.t3_rule_always
    T3AlertRule.PRESENT -> R.string.t3_rule_present
    T3AlertRule.AWAY -> R.string.t3_rule_away
    T3AlertRule.STARTER -> R.string.t3_rule_starter
    T3AlertRule.NEVER -> R.string.t3_rule_never
})

/** Per kind, when the phone and the desktop alert */
private fun rules(page: SettingsFragment, settings: T3InboxSettings): List<SettingItem?> {
    val context = page.requireContext()
    val kinds = listOf(T3Kind.QUIZ to R.string.t3_inbox_quizzes, T3Kind.APPROVAL to R.string.t3_inbox_approvals,
        T3Kind.WAITING to R.string.t3_inbox_waiting, T3Kind.STOPPED to R.string.t3_inbox_stopped, T3Kind.DONE to R.string.t3_inbox_done)
    return kinds.flatMap { (kind, label) ->
        listOf<SettingItem?>(SettingLabel(context.getString(label))) +
            listOf(T3InboxSettings.PHONE to R.string.t3_inbox_phone, T3InboxSettings.DESKTOP to R.string.t3_inbox_desktop).map { (device, title) ->
                val now = settings.rule(kind, device)
                val offered = (if (device == T3InboxSettings.PHONE) listOf(T3AlertRule.ALWAYS, T3AlertRule.AWAY, T3AlertRule.STARTER, T3AlertRule.NEVER)
                else listOf(T3AlertRule.ALWAYS, T3AlertRule.PRESENT, T3AlertRule.STARTER, T3AlertRule.NEVER)).let { if (now in it) it else it + now }
                val name = if (Lists.on(context)) context.getString(R.string.settings_rule_title, context.getString(label), context.getString(title)) else context.getString(title)
                page.picked(page.row("t3.inbox.rule.${kind.wire}.$device", name, R.string.info_t3_inbox_rule, value = ruleLabel(context, now)),
                    offered.map { ruleLabel(context, it) }, offered.indexOf(now)) { i -> change(page, T3InboxPatch.rule(kind, device, offered[i])) }
            }
    }
}

private fun minutesText(context: Context, minutes: Int) =
    if (minutes <= 0) context.getString(R.string.off) else context.getString(R.string.t3_minutes, minutes)

/** A row whose value is a number of minutes, picked from [choices] */
private fun minutesRow(page: SettingsFragment, key: String, title: Int, about: Int, now: Int, choices: List<Int>, most: Int, patch: (Int) -> JSONObject): SettingRow {
    val context = page.requireContext()
    val offered = if (now in choices) choices else (choices + now).sorted()
    return page.numbered(page.row(key, context.getString(title), about, value = minutesText(context, now)) {
        page.choose(context.getString(title), offered.map { minutesText(context, it) }, offered.indexOf(now)) { i -> change(page, patch(offered[i])) }
    }, now, choices.first(), most) { change(page, patch(it)) }
}

private fun timing(page: SettingsFragment, settings: T3InboxSettings): List<SettingItem?> = listOf(
    SettingLabel(page.getString(R.string.t3_inbox_timing)),
    minutesRow(page, "t3.inbox.idle", R.string.t3_idle_after, R.string.info_t3_inbox_idle, settings.presenceMinutes, listOf(1, 2, 3, 5, 10, 15), 120,
        T3InboxPatch::presenceMinutes),
    minutesRow(page, "t3.inbox.escalate", R.string.t3_escalate_after, R.string.info_t3_inbox_escalate, settings.escalateMinutes, listOf(0, 5, 10, 15, 30, 60), 1440,
        T3InboxPatch::escalateMinutes),
)

private fun clock(context: android.content.Context, saved: String) =
    app.olauncher.helper.Formats.time(context, app.olauncher.helper.Formats.minutesOfDay(T3Clock.minutes(saved)))

private fun quiet(page: SettingsFragment, settings: T3InboxSettings): List<SettingItem?> {
    val context = page.requireContext()
    val on = settings.quietEnabled
    fun time(key: String, title: Int, now: String, patch: (String) -> JSONObject) =
        page.row(key, context.getString(title), R.string.info_t3_inbox_quiet_times, value = clock(context, now), level = 1, enabled = on) {
            Sheet.pickTime(context, context.getString(title), T3Clock.minutes(now)) { picked -> change(page, patch(T3Clock.text(picked))) }
        }
    return listOf(
        SettingLabel(context.getString(R.string.t3_quiet_hours)),
        page.switch("t3.inbox.quiet", context.getString(R.string.t3_quiet_hours), R.string.info_t3_inbox_quiet, on) { change(page, T3InboxPatch.quiet(enabled = it)) },
        time("t3.inbox.quiet.start", R.string.t3_quiet_start, settings.quietStart) { T3InboxPatch.quiet(start = it) },
        time("t3.inbox.quiet.end", R.string.t3_quiet_end, settings.quietEnd) { T3InboxPatch.quiet(end = it) },
    )
}

/** The snooze choices offered (each a set of buttons) */
private val SNOOZE_SETS = listOf(listOf(15, 60), listOf(5, 15, 60), listOf(10, 30), listOf(30, 120), listOf(15, 60, 240))

private fun more(page: SettingsFragment, settings: T3InboxSettings): List<SettingItem?> {
    val context = page.requireContext()
    val now = settings.snoozeMinutes
    val sets = if (now in SNOOZE_SETS) SNOOZE_SETS else SNOOZE_SETS + listOf(now)
    fun text(set: List<Int>) = set.joinToString(", ") { T3Inbox.duration(it) }
    return listOf(
        SettingLabel(context.getString(R.string.t3_inbox_more)),
        page.row("t3.inbox.snooze", context.getString(R.string.t3_snooze_times), R.string.info_t3_inbox_snooze, value = text(now)).let { row ->
            page.picked(row, sets.map(::text), sets.indexOf(now)) { i -> change(page, T3InboxPatch.snoozeMinutes(sets[i])) }
        },
        page.switch("t3.inbox.digest", context.getString(R.string.t3_digest), R.string.info_t3_inbox_digest, settings.digest) {
            change(page, T3InboxPatch.digest(it))
        },
    )
}

private fun summary(page: SettingsFragment, settings: T3InboxSettings): List<SettingItem?> {
    val context = page.requireContext()
    val sizes = listOf("sentence", "paragraphs", "off")
    val styles = listOf("chat", "report", "bullets")
    val models = listOf("opus", "sonnet", "haiku")
    return listOf(
        SettingLabel(context.getString(R.string.t3p_summaries)),
        page.segment("t3.inbox.summarySize", context.getString(R.string.t3p_summary_size), R.string.info_t3p_summary_size,
            listOf(R.string.t3p_size_sentence, R.string.t3p_size_paragraphs, R.string.t3p_size_off).map { context.getString(it) },
            sizes.indexOf(settings.summarySize).coerceAtLeast(0)) { i -> change(page, T3InboxPatch.summarySize(sizes[i])) },
        page.segment("t3.inbox.summaryStyle", context.getString(R.string.t3p_summary_style), R.string.info_t3p_summary_style,
            listOf(R.string.t3p_style_chat, R.string.t3p_style_report, R.string.t3p_style_bullets).map { context.getString(it) },
            styles.indexOf(settings.summaryStyle).coerceAtLeast(0)) { i -> change(page, T3InboxPatch.summaryStyle(styles[i])) },
        page.segment("t3.inbox.summaryModel", context.getString(R.string.t3p_summary_model), R.string.info_t3p_summary_model,
            listOf(R.string.t3p_model_opus, R.string.t3p_model_sonnet, R.string.t3p_model_haiku).map { context.getString(it) },
            models.indexOf(settings.summaryModel).coerceAtLeast(0)) { i -> change(page, T3InboxPatch.summaryModel(models[i])) },
        t3TextSizeRow(page),
    )
}

/** T3 text size (this phone only): T3's pages read it as they're built, so a change shows on the next one opened */
internal fun t3TextSizeRow(page: SettingsFragment, key: String = "t3.textSize"): SettingItem {
    val context = page.requireContext()
    val prefs = app.olauncher.data.Prefs(context)
    return page.cycle(key, context.getString(R.string.t3_text_size), R.string.info_t3_text_size,
        app.olauncher.ui.t3ui.T3TextContext.NAMES.map { context.getString(it) }, app.olauncher.ui.t3ui.T3TextContext.index(prefs.t3TextScale)) { i ->
        prefs.t3TextScale = app.olauncher.ui.t3ui.T3TextContext.SIZES[i]
        page.render()
    }
}

/** The shared quiz settings: what a shuffle and Mock it up do, an unfinished shuffle at send, follow-up questions */
private fun quizzes(page: SettingsFragment, settings: T3InboxSettings): List<SettingItem?> {
    val context = page.requireContext()
    val q = settings.quiz
    val stayMove = listOf(context.getString(R.string.t3p_stay), context.getString(R.string.t3p_move_on))
    return listOf(
        SettingLabel(context.getString(R.string.t3p_quizzes)),
        page.segment("t3.inbox.quiz.shuffle", context.getString(R.string.t3p_after_shuffle), R.string.info_t3p_after_shuffle, stayMove,
            if (q.shuffleStays) 0 else 1) { i -> change(page, T3InboxPatch.quiz("shuffle", if (i == 0) "stay" else "move")) },
        page.segment("t3.inbox.quiz.mockups", context.getString(R.string.t3p_after_mock), R.string.info_t3p_after_mock, stayMove,
            if (q.mockupsStay) 0 else 1) { i -> change(page, T3InboxPatch.quiz("mockups", if (i == 0) "stay" else "move")) },
        page.segment("t3.inbox.quiz.unfinished", context.getString(R.string.t3p_unfinished_shuffle), R.string.info_t3p_unfinished_shuffle,
            listOf(context.getString(R.string.t3p_wait), context.getString(R.string.t3p_send_rest)),
            if (q.sendRest) 1 else 0) { i -> change(page, T3InboxPatch.quiz("unfinishedShuffle", if (i == 0) "wait" else "sendRest")) },
        page.switch("t3.inbox.quiz.followUps", context.getString(R.string.t3p_follow_ups), R.string.info_t3p_follow_ups, q.followUps) {
            change(page, T3InboxPatch.quiz("followUps", it))
        },
        page.segment("t3.inbox.quiz.optionStyle", context.getString(R.string.t3_option_style), R.string.info_t3p_option_style,
            listOf(R.string.t3_option_plain, R.string.t3_option_lines, R.string.t3_option_boxes).map { context.getString(it) },
            T3QuizSettings.OPTION_STYLES.indexOf(q.optionStyle).coerceAtLeast(0)) { i -> change(page, T3InboxPatch.quiz("optionStyle", T3QuizSettings.OPTION_STYLES[i])) },
        quizSwitch(page, "showRecommended", R.string.t3p_show_recommended, R.string.info_t3p_show_recommended, q.showRecommended),
        quizSwitch(page, "notes", R.string.t3p_notes, R.string.info_t3p_notes, q.notes),
        quizSwitch(page, "youDecide", R.string.t3p_you_decide, R.string.info_t3p_you_decide, q.youDecide),
        quizChoice(page, "questionPictures", R.string.t3p_question_pictures, R.string.info_t3p_question_pictures, T3QuizSettings.PICTURES,
            listOf(R.string.t3p_pictures_never, R.string.t3p_pictures_when_needed, R.string.t3p_pictures_screens, R.string.t3p_pictures_always)
                .map { context.getString(it) }, q.questionPictures),
        quizSwitch(page, "explanations", R.string.t3p_explanations, R.string.info_t3p_explanations, q.explanations),
        page.segment("t3.inbox.quiz.mockupEagerness", context.getString(R.string.t3p_show_mockups), R.string.info_t3p_show_mockups,
            listOf(R.string.t3p_less, R.string.t3p_normal, R.string.t3p_more).map { context.getString(it) },
            T3QuizSettings.EAGERNESS.indexOf(q.mockupEagerness).coerceAtLeast(0)) { i -> change(page, T3InboxPatch.quiz("mockupEagerness", T3QuizSettings.EAGERNESS[i])) },
        quizChoice(page, "defaultMockupCount", R.string.t3p_mockups_per_question, R.string.info_t3p_mockups_per_question, (1..12).toList(),
            (1..12).map { it.toString() }, q.defaultMockupCount),
        quizChoice(page, "maxQuestionsPerRound", R.string.t3p_questions_per_round, R.string.info_t3p_questions_per_round,
            listOf<Int?>(null) + (1..10).toList(), listOf(context.getString(R.string.t3p_no_limit)) + (1..10).map { it.toString() }, q.maxQuestionsPerRound),
        quizSwitch(page, "writeConventionsToAgentsMd", R.string.t3p_save_rules, R.string.info_t3p_save_rules, q.writeConventionsToAgentsMd),
        quizSwitch(page, "forwardChildQuizzes", R.string.t3p_child_quizzes, R.string.info_t3p_child_quizzes, q.forwardChildQuizzes),
    )
}

private fun watchdog(page: SettingsFragment, settings: T3InboxSettings): List<SettingItem?> {
    val w = settings.watchdog ?: return emptyList()
    val context = page.requireContext()
    val checkNames = listOf(R.string.t3_wd_idle, R.string.t3_wd_stuck, R.string.t3_wd_usage, R.string.t3_wd_outages,
        R.string.t3_wd_machines, R.string.t3_wd_alarms, R.string.t3_wd_errors, R.string.t3_wd_updates)
    fun time(key: String, title: Int, now: String, enabled: Boolean, patch: (String) -> JSONObject) =
        page.row(key, context.getString(title), R.string.info_t3_wd_time, value = clock(context, now), level = 1, enabled = enabled) {
            Sheet.pickTime(context, context.getString(title), T3Clock.minutes(now)) { picked -> change(page, patch(T3Clock.text(picked))) }
        }
    return listOf(
        SettingLabel(context.getString(R.string.t3_watchdog)),
        page.switch("t3.inbox.wd", context.getString(R.string.t3_watchdog), R.string.info_t3_watchdog, w.enabled) {
            change(page, T3InboxPatch.watchdog(enabled = it))
        },
    ) + T3WatchdogSettings.CHECKS.zip(checkNames).map { (id, name) ->
        page.switch("t3.inbox.wd.$id", context.getString(name), R.string.info_t3_wd_check, w.checkOn(id), level = 1, enabled = w.enabled) {
            change(page, T3InboxPatch.watchdog(check = id, checkOn = it))
        }
    } + listOf(
        page.switch("t3.inbox.wd.quiet", context.getString(R.string.t3_quiet_hours), R.string.info_t3_wd_quiet, w.quietEnabled, level = if (Lists.on(context)) 1 else 0, enabled = w.enabled) {
            change(page, T3InboxPatch.watchdog(quietEnabled = it))
        },
        time("t3.inbox.wd.quiet.start", R.string.t3_quiet_start, w.quietStart, w.enabled && w.quietEnabled) { T3InboxPatch.watchdog(quietStart = it) },
        time("t3.inbox.wd.quiet.end", R.string.t3_quiet_end, w.quietEnd, w.enabled && w.quietEnabled) { T3InboxPatch.watchdog(quietEnd = it) },
        page.switch("t3.inbox.wd.digest", context.getString(R.string.t3_wd_digest), R.string.info_t3_wd_digest, w.digestEnabled, level = if (Lists.on(context)) 1 else 0, enabled = w.enabled) {
            change(page, T3InboxPatch.watchdog(digestEnabled = it))
        },
        time("t3.inbox.wd.digest.time", R.string.t3_wd_digest_time, w.digestTime, w.enabled && w.digestEnabled) { T3InboxPatch.watchdog(digestTime = it) },
    )
}

private fun quizSwitch(page: SettingsFragment, key: String, title: Int, about: Int, on: Boolean): SettingItem =
    page.switch("t3.inbox.quiz.$key", page.getString(title), about, on) { change(page, T3InboxPatch.quiz(key, it)) }

private fun <T> quizChoice(page: SettingsFragment, key: String, title: Int, about: Int, values: List<T>, labels: List<String>, now: T): SettingItem {
    val offered = if (now in values) values else values + now
    val names = if (now in values) labels else labels + now.toString()
    val at = offered.indexOf(now)
    val row = page.row("t3.inbox.quiz.$key", page.getString(title), about, value = names[at])
    val numbers = values.filterIsInstance<Int>()
    if (numbers.isEmpty()) return page.picked(row, names, at) { i -> change(page, T3InboxPatch.quiz(key, offered[i])) }
    val clear = if (values.any { it == null }) ({ change(page, T3InboxPatch.quiz(key, null)) }) else null
    return page.numbered(row.copy(onTap = {
        page.choose(page.getString(title), names, at) { i -> if (offered[i] != now) change(page, T3InboxPatch.quiz(key, offered[i])) }
    }), now as? Int, numbers.min(), numbers.max(), clear) { change(page, T3InboxPatch.quiz(key, it)) }
}

private fun desktop(page: SettingsFragment, settings: T3InboxSettings): List<SettingItem?> {
    val context = page.requireContext()
    val targets = listOf("raycast", "app")
    val scopes = listOf("all", "own")
    return listOf(
        SettingLabel(context.getString(R.string.t3_inbox_desktop)),
        page.switch("t3.inbox.desktop", context.getString(R.string.t3_desktop_notifications), R.string.info_t3_inbox_desktop, settings.desktopNotifications) {
            change(page, T3InboxPatch.desktopNotifications(it))
        },
        page.segment("t3.inbox.click", context.getString(R.string.t3_click_opens), R.string.info_t3_inbox_click,
            listOf(context.getString(R.string.t3_click_raycast), context.getString(R.string.t3_click_app)),
            targets.indexOf(settings.clickOpensOnMac).coerceAtLeast(0)) { i -> change(page, T3InboxPatch.clickOpensOnMac(targets[i])) },
        page.segment("t3.inbox.raycast", context.getString(R.string.t3_raycast_shows), R.string.info_t3_inbox_raycast,
            listOf(context.getString(R.string.t3_raycast_all), context.getString(R.string.t3_raycast_own)),
            scopes.indexOf(settings.raycastScope).coerceAtLeast(0)) { i -> change(page, T3InboxPatch.raycastScope(scopes[i])) },
    )
}

/** Each machine's name, renamed in a sheet */
private fun machines(page: SettingsFragment, settings: T3InboxSettings): List<SettingItem?> {
    if (settings.machines.isEmpty()) return emptyList()
    val context = page.requireContext()
    return listOf<SettingItem?>(SettingLabel(context.getString(R.string.t3_machines))) + settings.machines.map { machine ->
        if (Lists.on(context)) return@map page.textRow(TextRow("t3.inbox.machine.${machine.environmentId}", context.getString(R.string.t3_machine_name), machine.name,
            context.getString(R.string.info_t3_inbox_machine), type = InputType.TYPE_TEXT_FLAG_CAP_WORDS) { text ->
            val name = text.trim()
            if (name.isNotEmpty() && name != machine.name) change(page, T3InboxPatch.machineName(machine.environmentId, name), redraw = false)
        })
        page.row("t3.inbox.machine.${machine.environmentId}", machine.name, R.string.info_t3_inbox_machine, control = Control.Opens) {
            val field = EditText(context).apply {
                setText(machine.name)
                setSelection(text.length)
                isSingleLine = true
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            }
            Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.t3_machine_name).setView(field).showKeyboard()
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.okay) { _, _ ->
                    val name = field.text.toString().trim()
                    if (name.isNotEmpty() && name != machine.name) change(page, T3InboxPatch.machineName(machine.environmentId, name))
                }.show()
        }
    }
}

private fun projectTitle(project: T3InboxProject, severalMachines: Boolean) =
    if (severalMachines && project.machine.isNotBlank()) "${project.title} · ${project.machine}" else project.title

private fun projectRuleLabel(context: Context, rule: T3ProjectRule) = context.getString(when (rule) {
    T3ProjectRule.DEFAULT -> R.string.t3_project_default
    T3ProjectRule.MUTE -> R.string.t3_project_mute
    T3ProjectRule.PHONE -> R.string.t3_project_phone
    T3ProjectRule.DESKTOP -> R.string.t3_project_desktop
})

/** Each project's override */
private fun projects(page: SettingsFragment, settings: T3InboxSettings, severalMachines: Boolean): List<SettingItem?> {
    if (settings.projects.isEmpty()) return emptyList()
    val context = page.requireContext()
    val rules = T3ProjectRule.entries
    return listOf<SettingItem?>(SettingLabel(context.getString(R.string.t3_inbox_projects))) + settings.projects.map { project ->
        val now = settings.projectRule(project.key)
        val title = projectTitle(project, severalMachines)
        page.row("t3.inbox.project.${project.key}", title, R.string.info_t3_inbox_project, value = projectRuleLabel(context, now),
            faded = now == T3ProjectRule.DEFAULT).let { row ->
            val made = page.picked(row, rules.map { projectRuleLabel(context, it) }, rules.indexOf(now)) { i -> change(page, T3InboxPatch.project(project.key, rules[i])) }
            if (!Lists.on(context)) return@let made
            val icon = settings.iconOf(project)
            made.copy(icon = icon?.grid ?: StatIcons.FOLDER, color = icon?.color, faded = false,
                hold = if (settings.icons.isEmpty()) emptyList() else listOf(HoldList.Action(context.getString(R.string.home_icon)) {
                    pickIcon(context, title, settings.icons, icon?.id) { id -> change(page, T3InboxPatch.projectIcon(project.key, id)) }
                }))
        }
    }
}

/** Each project's icon, picked from the set */
private fun icons(page: SettingsFragment, settings: T3InboxSettings, severalMachines: Boolean): List<SettingItem?> {
    val set = settings.icons
    if (settings.projects.isEmpty() || set.isEmpty() || Lists.on(page.requireContext())) return emptyList()
    val context = page.requireContext()
    return listOf<SettingItem?>(SettingLabel(context.getString(R.string.t3_project_icons))) + settings.projects.map { project ->
        val icon = settings.iconOf(project)
        val title = projectTitle(project, severalMachines)
        page.row("t3.inbox.icon.${project.key}", title, R.string.info_t3_inbox_icon, value = icon?.name, faded = settings.chosenIcon(project.key) == null) {
            pickIcon(context, title, set, icon?.id) { id -> change(page, T3InboxPatch.projectIcon(project.key, id)) }
        }
    }
}

/** The icon set in a grid, four to a row, [selected] outlined; [onPick] gets the picked icon's id */
private fun pickIcon(context: Context, title: String, set: List<T3Icon>, selected: String?, onPick: (String) -> Unit) {
    val ink = context.getColorFromAttr(R.attr.primaryColor)
    val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    var sheet: Sheet? = null
    set.chunked(4).forEach { row ->
        val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.forEach { icon ->
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(2.dpToPx(), 8.dpToPx(), 2.dpToPx(), 8.dpToPx())
                if (icon.id == selected) background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = Style.radiusSmall
                    setStroke(1.dpToPx(), androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 120))
                }
                addView(ImageView(context).apply { setImageDrawable(StatIcons.drawable(icon.grid, icon.color, 30.dpToPx())) },
                    LinearLayout.LayoutParams(30.dpToPx(), 30.dpToPx()))
                addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = icon.name
                    textSize = Style.TEXT_SMALL
                    setTextColor(ink)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    setPadding(0, 4.dpToPx(), 0, 0)
                })
                setOnClickListener {
                    sheet?.dismiss()
                    if (icon.id != selected) onPick(icon.id)
                }
            }
            line.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        repeat(4 - row.size) { line.addView(android.view.View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
        grid.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    sheet = Sheet(context).setMascot(Mascot.SETTINGS).setTitle(title).setView(grid).setNegativeButton(R.string.cancel, null).show()
}
