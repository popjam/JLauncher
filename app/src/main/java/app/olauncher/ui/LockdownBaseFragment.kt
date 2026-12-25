package app.olauncher.ui

import android.net.Uri
import android.app.NotificationManager
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.InputType
import android.widget.EditText
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.os.bundleOf
import app.olauncher.helper.Formats
import app.olauncher.R
import app.olauncher.t3.T3Lock
import app.olauncher.t3.T3LockSync
import app.olauncher.t3.T3Store
import app.olauncher.helper.AppLocks
import app.olauncher.helper.Defensive
import app.olauncher.helper.DefensiveCheck
import app.olauncher.helper.DefensiveStore
import app.olauncher.helper.Spending
import app.olauncher.helper.BlockItems
import app.olauncher.helper.Breaks
import app.olauncher.helper.Challenge
import app.olauncher.helper.Limits
import app.olauncher.helper.Lists
import app.olauncher.helper.Lockdown
import app.olauncher.helper.LockdownSync
import app.olauncher.helper.LockdownSystem
import app.olauncher.helper.MacWatch
import app.olauncher.helper.NotificationHistory
import app.olauncher.helper.NotificationRules
import app.olauncher.helper.Places
import app.olauncher.helper.Social
import app.olauncher.helper.dpToPx
import app.olauncher.helper.InstalledApps
import app.olauncher.helper.isAccessServiceEnabled
import app.olauncher.helper.isPackageInstalled
import app.olauncher.helper.showToast
import app.olauncher.helper.AppPause
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/**
 * Lockdown's rows, for its pages ([LockdownFragment], [LockdownPageFragment]), its setup, and
 * Settings' search, which finds them too: the status and its actions, then a page of rows for each
 * of its sections ([SECTIONS]: Settings changes, Turns on, Screen time, Breaks, Unlock, On screen,
 * Devices). The apps and websites are a page of their own ([LockdownPageFragment]).
 *
 * Anything that makes lockdown stricter is done straight away; anything that loosens it goes through
 * the unlock ([LockdownGate.loosen]) while lockdown is on. Things added since the page opened can be
 * taken off again without it.
 */
abstract class LockdownBaseFragment : SettingsBaseFragment() {

    /** Lockdown's own pages (its lists, its setup) pull up to Lockdown */
    override val parentRoute: NavRoute? get() = Routes.settings(this, SettingsFragment.LOCKDOWN)

    companion object {
        const val BLOCKS = "blocks"
        const val SCHEDULES = "schedules"
        const val PLACES = "places"
        const val SCREEN_TIME = "screenTime"
        const val BREAKS = "breaks"
        const val UNLOCK = "unlock"
        const val SECRET = "secret"
        const val ON_SCREEN = "onScreen"
        const val DEVICES = "devices"
        const val DEFENSIVE = "defensive"

        /** Lockdown's sections, each a page, in the order they're on the Lockdown page */
        val SECTIONS = listOf(SCHEDULES, PLACES, SCREEN_TIME, DEFENSIVE, BLOCKS, UNLOCK, BREAKS, SECRET, ON_SCREEN, DEVICES)
    }

    internal val gate by lazy { LockdownGate(this) { render() } }

    /** Things added since the page opened, so a mistake can be taken off again without the unlock */
    internal val addedHere = mutableSetOf<String>()

    internal val scheduleList = HoldList<Lockdown.Schedule>(onRemove = { removeSchedules(it) }, tapOpensMenu = true)
    internal val placeList = HoldList<Int>(onRemove = { removePlaces(it) }, tapOpensMenu = true)
    internal val triggerList = HoldList<Lockdown.Trigger>(onRemove = { removeTriggers(it) }, tapOpensMenu = true)
    internal val breakOffList = HoldList<Lockdown.Schedule>(onRemove = { removeBreakOff(it) }, tapOpensMenu = true)

    override val holdLists: List<HoldList<*>> get() = listOf(scheduleList, placeList, triggerList, breakOffList)

    /** Whether turning notifications down for good opens the system's page for them straight away */
    internal open val openSettingsWhenDenied = true

    internal val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        prefs.lockdownNotification = granted
        render()
        // Turned down for good: only the system settings can allow it now
        if (openSettingsWhenDenied && !granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) runCatching {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName))
        }
    }

    override fun afterRender() = LockdownSystem.syncLater(requireContext())

    /** One of Lockdown's lists ([LockdownPageFragment]), lighting up [highlight] if given */
    internal fun open(page: String, pkg: String? = null, highlight: String? = null) {
        runCatching {
            Nav.open(this, R.id.lockdownPageFragment, bundleOf(LockdownPageFragment.PAGE to page, LockdownPageFragment.PKG to pkg, HIGHLIGHT to highlight))
        }
    }

    /** One of Lockdown's sections as a page, lighting up [highlight] if given */
    internal fun openSection(section: String, highlight: String? = null) {
        Nav.open(this, R.id.lockdownFragment, bundleOf(LockdownFragment.SECTION to section, HIGHLIGHT to highlight))
    }

    internal fun sectionTitle(section: String) = getString(when (section) {
        BLOCKS -> R.string.lockdown_phone_settings
        SCHEDULES -> R.string.lockdown_schedules
        PLACES -> R.string.lockdown_places
        SCREEN_TIME -> R.string.lockdown_after_screen_time
        BREAKS -> R.string.lockdown_breaks
        UNLOCK -> R.string.lockdown_ending_early
        SECRET -> R.string.lockdown_phrase_and_password
        ON_SCREEN -> R.string.lockdown_reminders
        DEFENSIVE -> R.string.defensive_mode
        else -> R.string.lockdown_devices
    })

    private fun sectionAbout(section: String) = when (section) {
        BLOCKS -> R.string.info_lockdown_settings_changes
        SCHEDULES -> R.string.info_lockdown_schedules
        PLACES -> R.string.info_lockdown_places
        SCREEN_TIME -> R.string.info_lockdown_triggers
        BREAKS -> R.string.info_lockdown_breaks
        UNLOCK -> R.string.info_lockdown_unlock
        SECRET -> R.string.info_lockdown_secret
        ON_SCREEN -> R.string.info_lockdown_on_screen
        DEFENSIVE -> R.string.info_defensive_mode
        else -> R.string.info_lockdown_devices
    }

    /** A section's rows */
    internal fun sectionRows(section: String): Rows = when (section) {
        BLOCKS -> blocksRows()
        SCHEDULES -> schedulesRows()
        PLACES -> placesRows()
        SCREEN_TIME -> screenTimeRows()
        BREAKS -> breaksRows()
        UNLOCK -> unlockRows(secrets = false)
        SECRET -> secretRows()
        ON_SCREEN -> onScreenRows()
        DEFENSIVE -> defensiveRows()
        else -> devicesRows()
    }

    /** A section in a few words, for its row on the Lockdown page */
    private fun sectionValue(section: String): String? {
        val context = requireContext()
        return when (section) {
            BLOCKS -> Lockdown.Lock.values().let { locks -> getString(R.string.n_of, locks.count { Lockdown.enabled(prefs, it) }, locks.size) }
            SCHEDULES -> Lockdown.schedules(prefs).let { s ->
                when (s.size) {
                    0 -> getString(R.string.off)
                    1 -> LockdownGate.scheduleName(context, s.first(), short = app.olauncher.helper.Lists.on(context))
                    else -> resources.getQuantityString(R.plurals.lockdown_schedules_count, s.size, s.size)
                }
            }
            PLACES -> prefs.lockdownPlaces.mapNotNull { LockdownGate.placeName(context, it) }.joinToString(", ").ifEmpty { getString(R.string.off) }
            SCREEN_TIME -> Lockdown.triggers(prefs).let { t -> if (t.size == 1) triggerName(context, t.first()) else if (t.isEmpty()) getString(R.string.off) else t.size.toString() }
            BREAKS -> breaksValue()
            UNLOCK -> unlockValue()
            SECRET -> listOfNotNull(getString(R.string.challenge_the_phrase).takeIf { prefs.lockdownPhrase.isNotEmpty() },
                getString(R.string.lockdown_password).takeIf { prefs.isLockdownPasswordSet }).joinToString(" · ").ifEmpty { getString(R.string.lockdown_not_set) }
            ON_SCREEN -> onScreenValue()
            DEFENSIVE -> when {
                !DefensiveStore.on(context) -> getString(R.string.off)
                !LockdownSync.isOn(context) -> getString(R.string.defensive_needs_link)
                else -> getString(R.string.on)
            }
            else -> LockdownGate.deviceName(context, Lockdown.deviceList(context).fold(0) { mask, device -> mask or device.bit })
        }
    }

    private fun sectionRow(section: String) =
        row("section.$section", sectionTitle(section), sectionAbout(section), value = sectionValue(section), control = Control.Opens) { openSection(section) }
            .copy(valueLines = if (app.olauncher.helper.Lists.on(requireContext())) 3 else 1)

    // --- The Lockdown page: now, then grouped by question ---

    /** Taps on the status, counting to 500 to show the password, when that way of getting it back is on */
    private var recoveryTaps = 0

    private fun appsRead(): Boolean {
        if (InstalledApps.isRead()) return true
        if (indexingSettings) return InstalledApps.packages(requireContext()).isNotEmpty()
        InstalledApps.readLater(requireContext()) { if (view != null) render() }
        return false
    }

    internal fun lockdownRows(): Rows {
        val context = requireContext()
        val limits = if (appsRead()) Limits.appsWithRules(context, prefs) else null
        return Rows(statusRows() + listOf(
            SettingLabel(getString(R.string.lockdown_when_it_turns_on)),
            sectionRow(SCHEDULES), sectionRow(PLACES), sectionRow(SCREEN_TIME), sectionRow(DEFENSIVE),
            SettingLabel(getString(R.string.lockdown_what_it_blocks)),
            appsRow(), sectionRow(BLOCKS),
            switch("blockNew", getString(R.string.lockdown_block_new_apps), R.string.info_lockdown_block_new_apps, prefs.lockdownBlockNew) {
                if (prefs.lockdownBlockNew) gate.loosen { app.olauncher.helper.NewApps.setOn(prefs, false); render() }
                else { app.olauncher.helper.NewApps.setOn(prefs, true); render() }
            },
            SettingLabel(getString(R.string.lockdown_getting_out)),
            sectionRow(UNLOCK), sectionRow(BREAKS), sectionRow(SECRET),
            SettingLabel(getString(R.string.lockdown_always_active)),
            row("limits", getString(R.string.lockdown_app_limits), R.string.info_app_limits, control = Control.Opens,
                value = limits?.let { if (it == 0) getString(R.string.off) else resources.getQuantityString(R.plurals.lockdown_apps_count, it, it) }) {
                open(LockdownPageFragment.LIMITS)
            },
            SettingLabel(getString(R.string.lockdown_more)),
            sectionRow(DEVICES), sectionRow(ON_SCREEN),
            row("setup", getString(R.string.lockdown_setup_again), R.string.info_lockdown_setup) { openSetup() },
            row("stats", getString(R.string.lockdown_stats), R.string.info_lockdown_stats, control = Control.Opens) {
                app.olauncher.helper.AutoStats.id(context, app.olauncher.helper.AutoStats.LOCKDOWN)?.let { openStat(it) }
                    ?: context.showToast(getString(R.string.no_data))
            },
        ))
    }

    /** Lockdown now (and why), each device's when there's more than the phone, and what can be done: Start, or Add time, End early, Keep on, a break */
    private fun statusRows(): List<SettingItem?> {
        val context = requireContext()
        val on = Lockdown.isOn(context, prefs)
        val endable = Lockdown.modeOn(prefs) || Lockdown.timedActive(context, prefs)
        val breaks = Lockdown.breaks(prefs)
        val left = Lockdown.activeUntil(context, prefs)?.let { it - System.currentTimeMillis() }?.takeIf { it > 0 }
        return listOf(
            if (Lists.on(context)) statusNow(on) else row("status", LockdownGate.status(context), R.string.info_lockdown_status,
                note = LockdownGate.whyText(context)?.takeIf { on }) { countRecoveryTap() },
        ) + (if (Lockdown.several(context)) Lockdown.deviceList(context).map { device ->
            row("device.${device.bit}", LockdownGate.deviceName(context, device.bit), R.string.info_lockdown_device_status,
                value = LockdownGate.deviceStatus(context, device), level = 1)
        } else emptyList()) + listOf(
            if (!on) row("start", getString(R.string.lockdown_start_now), R.string.info_lockdown_start) { askLockFor() } else null,
            if (on) row("addTime", getString(R.string.lockdown_add_time), R.string.info_lockdown_add_time,
                value = left?.let { getString(R.string.lockdown_time_left, Formats.duration(it)) }) { askLockFor() } else null,
            if (on && Lockdown.onBreak(prefs)) row("endBreak", getString(R.string.lockdown_end_break), R.string.info_lockdown_end_break,
                value = LockdownGate.deviceStatus(context, Lockdown.Device.PHONE)) { gate.endBreak() }
            else if (on && breaks.on) row("takeBreak", getString(R.string.lockdown_take_break), R.string.info_lockdown_take_break,
                value = getString(R.string.lockdown_saved_value, LockdownGate.poolText(Lockdown.updatePool(context, prefs).banked))) { gate.takeBreak() }
            else null,
            if (on && !Lockdown.modeOn(prefs)) row("keepOn", getString(R.string.lockdown_keep_on_row), R.string.info_lockdown_keep_on) { toggleManual() } else null,
            if (on && endable) row("endEarly", getString(R.string.lockdown_end_early), R.string.info_lockdown_end_early) { gate.endEarly() } else null,
        )
    }

    private fun statusNow(on: Boolean): SettingRow {
        val context = requireContext()
        val until = Lockdown.activeUntil(context, prefs)?.let { getString(R.string.settings_lockdown_until, LockdownGate.time(context, it)) }
        val timed = Lockdown.timedActive(context, prefs) || Lockdown.challenge(prefs).type != Challenge.Type.WAIT
        val wait = if (on && !timed) Lockdown.waitState(context, prefs) else null
        val title = when {
            !on -> R.string.off
            Lockdown.onBreak(prefs) -> R.string.settings_lockdown_break
            else -> R.string.settings_lockdown_on
        }
        val value = when {
            !on -> Lockdown.nextScheduled(prefs, DefensiveStore.windows(context))?.let { getString(R.string.settings_lockdown_next, LockdownGate.time(context, it)) }
            Lockdown.onBreak(prefs) -> getString(R.string.settings_lockdown_until, LockdownGate.time(context, Lockdown.breakUntil(prefs)))
            wait is Lockdown.WaitState.Waiting -> getString(R.string.lockdown_unlocks_in, Formats.duration(wait.msLeft))
            wait is Lockdown.WaitState.Ready -> getString(R.string.lockdown_unlocked_for, Formats.duration(wait.msLeft))
            else -> until
        }
        val row = row("status", getString(title), R.string.info_lockdown_status, value = value) { countRecoveryTap() }
        return row.copy(valueColor = if (on) cardColor() else null, valueLines = 2,
            about = listOfNotNull(LockdownGate.whyText(context)?.takeIf { on }, row.about).joinToString("\n\n"))
    }

    private fun countRecoveryTap() {
        if (!prefs.passwordRecoveryEnabled || !prefs.recoveryTap500 || !prefs.isLockdownPasswordSet) return
        recoveryTaps++
        if (recoveryTaps >= 500) {
            recoveryTaps = 0
            gate.showPassword()
        } else if (recoveryTaps % 50 == 0) requireContext().showToast(getString(R.string.recovery_tap_progress, recoveryTaps))
    }

    internal fun openSetup() {
        Nav.open(this, R.id.lockdownSetupFragment)
    }

    /** Turning it on while a timer, schedule, place or screen time has it on keeps it on past their end, so that's asked first */
    private fun toggleManual() {
        val context = requireContext()
        val until = Lockdown.activeUntil(context, prefs)
        Sheet(context)
            .setMascot(Mascot.WARNING)
            .setTitle(until?.let { getString(R.string.lockdown_keep_on_after, LockdownGate.time(context, it)) } ?: getString(R.string.lockdown_keep_on))
            .setMessage(R.string.lockdown_keep_on_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.lockdown_keep_on_button) { _, _ ->
                Lockdown.turnOn(requireContext(), prefs)
                render()
            }
            .show()
    }

    /** Starts a timed lockdown on every switched-on device, or adds to the one running. It can't be shortened. */
    internal fun askLockFor() {
        val context = requireContext()
        val running = Lockdown.isOn(context, prefs)
        val minutes = listOf(15, 30, 60, 120, 240, 480, 1440)
        val names = minutes.map { (if (running) "+" else "") + Formats.duration(it * 60_000L) } + getString(R.string.lockdown_until_a_time) +
            listOfNotNull(getString(R.string.lockdown_until_off).takeIf { !running })
        Sheet(context)
            .setMascot(Mascot.SETTINGS)
            .setTitle(if (running) getString(R.string.lockdown_add_time) else getString(R.string.lockdown_start_title))
            .setItems(names.toTypedArray()) { _, which ->
                if (which < minutes.size) {
                    val ms = minutes[which] * 60_000L
                    // Added to the end of whatever keeps it on now, on each device
                    if (running) {
                        Lockdown.addTime(context, ms, prefs)
                        return@setItems render()
                    }
                    return@setItems confirmLockFor(ms)
                }
                if (which > minutes.size) {
                    Lockdown.turnOn(requireContext(), prefs)
                    return@setItems render()
                }
                val now = java.time.LocalTime.now()
                Sheet.pickTime(context, getString(R.string.lockdown_until_a_time), ((now.hour + 1) % 24) * 60) { picked ->
                    val hour = picked / 60
                    val minute = picked % 60
                    val at = LocalDate.now().atTime(hour, minute).let { if (it.isAfter(LocalDateTime.now())) it else it.plusDays(1) }
                    val total = java.time.Duration.between(LocalDateTime.now(), at).toMillis()
                    val left = Lockdown.activeUntil(context, prefs)?.let { it - System.currentTimeMillis() } ?: 0L
                    if (total <= left) context.showToast(getString(R.string.lockdown_cant_shorten)) else confirmLockFor(total)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Asks before locking for [totalMs] from now, since it can't be undone */
    private fun confirmLockFor(totalMs: Long) {
        val context = requireContext()
        Sheet(context)
            .setMascot(Mascot.WARNING)
            .setTitle(getString(R.string.lockdown_lock_until_ask, LockdownGate.time(context, System.currentTimeMillis() + totalMs)))
            .setMessage(R.string.lockdown_lock_until_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.lockdown_lock) { _, _ ->
                Lockdown.lockForTotal(context, totalMs, prefs)
                render()
            }
            .show()
    }

    // --- What it blocks ---

    internal fun appsRow(): SettingRow {
        val context = requireContext()
        val items = BlockItems.effective(prefs.lockdownItems, LockdownSync.macInstalled(context), LockdownSync.tvInstalled(context))
        return row("appsAndSites", getString(R.string.lockdown_apps_and_sites), R.string.info_lockdown_blocks, value = if (appsRead()) blockedValue(items) else null,
            control = Control.Opens, note = getString(R.string.lockdown_nothing_blocked).takeIf { items.values.none { it.shown } }) {
            open(LockdownPageFragment.BLOCKS)
        }
    }

    internal fun blocksRows(): Rows {
        val context = requireContext()
        val serviceMissing = !isAccessServiceEnabled(context) && (prefs.lockdownProtect || prefs.lockdownSystemSettings || prefs.lockdownChangeLauncher ||
            prefs.lockdownBlockNew || blocksOnPhone(context) || appsRead() && Limits.appsWithRules(context, prefs) > 0)
        return Rows(Lockdown.Lock.values().flatMap { lock ->
            listOfNotNull(lockRow(lock),
                // Taking Home back hangs off the launcher lock
                if (lock == Lockdown.Lock.LAUNCHER) switch("keepHome", getString(R.string.lockdown_keep_home), R.string.info_lockdown_keep_home,
                    prefs.lockdownKeepHome, level = 2, enabled = prefs.lockdownChangeLauncher) {
                    if (prefs.lockdownKeepHome) gate.loosen { prefs.lockdownKeepHome = false; render() } else { prefs.lockdownKeepHome = true; render() }
                } else null)
        } + appLockRows() + listOf(
            if (serviceMissing) row("accessibility", getString(R.string.accessibility), R.string.info_lockdown_accessibility,
                value = onOff(false)) { runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } } else null,
        ))
    }

    private fun blocksOnPhone(context: android.content.Context) =
        BlockItems.effective(prefs.lockdownItems, LockdownSync.macInstalled(context), LockdownSync.tvInstalled(context)).values.any { it.phone }

    private fun appLockRows(): List<SettingItem?> {
        val context = requireContext()
        fun appLockSwitch(key: String, title: Int, info: Int) = switch("appLock.$key", getString(title), info, AppLocks.switch(context, key), level = 1) {
            val change = { AppLocks.setSwitch(context, key, !AppLocks.switch(context, key)); render() }
            if (AppLocks.switch(context, key) && AppLocks.active(context, prefs).isNotEmpty()) gate.loosen(change) else change()
        }
        return listOf(
            SettingLabel(getString(R.string.app_lock_group)),
            appLockSwitch(AppLocks.PHONE_SITES, R.string.app_lock_phone_sites, R.string.info_app_lock_phone_sites),
            appLockSwitch(AppLocks.MAC, R.string.app_lock_mac, R.string.info_app_lock_mac),
            appLockSwitch(AppLocks.TV, R.string.app_lock_tv, R.string.info_app_lock_tv),
        ) + t3LockRows()
    }

    private var t3Fetched = false

    override fun onStop() {
        t3Fetched = false
        super.onStop()
    }

    private fun t3LockRows(): List<SettingItem?> {
        val context = requireContext()
        val appContext = context.applicationContext
        val settings = T3Lock.settings(context)
        if (!indexingSettings && !t3Fetched && T3Store(appContext).signedIn) {
            t3Fetched = true
            kotlin.concurrent.thread(name = "t3-lock-settings") {
                runCatching { T3LockSync.pull(appContext) }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (view != null && T3Lock.settings(appContext) != settings) render()
                }
            }
        }
        fun change(next: T3Lock.Settings) {
            T3LockSync.change(context, next)
            render()
        }
        fun t3Switch(key: String, title: Int, info: Int, on: Boolean, next: (Boolean) -> T3Lock.Settings) =
            switch("t3Lock.$key", getString(title), info, on, level = 1) { change(next(!on)) }
        val notifyLabels = listOf(R.string.t3_lock_notify_normal, R.string.t3_lock_notify_silent, R.string.t3_lock_notify_hold,
            R.string.t3_lock_notify_urgent, R.string.t3_lock_notify_by_type).map { getString(it) }
        val notifyChoices = listOf(T3Lock.Notify.NORMAL, T3Lock.Notify.SILENT, T3Lock.Notify.HOLD, T3Lock.Notify.URGENT, T3Lock.Notify.BY_TYPE)
        val kindLabels = listOf(R.string.t3_lock_notify_normal, R.string.t3_lock_notify_silent, R.string.t3_lock_notify_hold).map { getString(it) }
        val kindChoices = listOf(T3Lock.KindRule.NORMAL, T3Lock.KindRule.SILENT, T3Lock.KindRule.HOLD)
        fun kindRow(key: String, title: Int, rule: T3Lock.KindRule, next: (T3Lock.KindRule) -> T3Lock.Settings) =
            picked(row("t3Lock.byType.$key", getString(title), R.string.info_t3_lock_by_type, value = kindLabels[kindChoices.indexOf(rule)], level = 2),
                kindLabels, kindChoices.indexOf(rule)) { i -> change(next(kindChoices[i])) }
        val notifyIndex = notifyChoices.indexOf(settings.notifications)
        return listOfNotNull(
            t3Switch("quickSheet", R.string.t3_lock_quick_sheet, R.string.info_t3_lock_quick_sheet, settings.quickSheet) { settings.copy(quickSheet = it) },
            t3Switch("paReplies", R.string.t3_lock_pa_replies, R.string.info_t3_lock_pa_replies, settings.paReplies) { settings.copy(paReplies = it) },
            t3Switch("browser", R.string.t3_lock_browser, R.string.info_t3_lock_browser, settings.browser) { settings.copy(browser = it) },
            t3Switch("raycast", R.string.t3_lock_raycast, R.string.info_t3_lock_raycast, settings.raycast) { settings.copy(raycast = it) },
            picked(row("t3Lock.notifications", getString(R.string.t3_lock_notifications), R.string.info_t3_lock_notifications,
                value = notifyLabels[notifyIndex], level = 1), notifyLabels, notifyIndex) { i -> change(settings.copy(notifications = notifyChoices[i])) },
        ) + if (settings.notifications == T3Lock.Notify.BY_TYPE) listOf(
            kindRow("finished", R.string.t3_lock_kind_finished, settings.finished) { settings.copy(finished = it) },
            kindRow("questions", R.string.t3_lock_kind_questions, settings.questions) { settings.copy(questions = it) },
            kindRow("approvals", R.string.t3_lock_kind_approvals, settings.approvals) { settings.copy(approvals = it) },
        ) else emptyList()
    }

    /** How many apps and sites each switched-on device blocks: "12", or "Phone 12 · Mac 5 · TV 2" */
    private fun blockedValue(items: Map<String, BlockItems.Item>): String {
        val context = requireContext()
        fun count(device: Lockdown.Device) = when (device) {
            Lockdown.Device.PHONE -> InstalledApps.packages(context).let { installed ->
                (BlockItems.phoneApps(items).count { it in installed } + BlockItems.phoneSites(items).size).toString()
            }
            Lockdown.Device.MAC -> (BlockItems.macApps(items).size + BlockItems.macSites(items).size).toString()
            Lockdown.Device.TV -> BlockItems.tvApps(items).size.toString()
        }
        return if (Lockdown.several(context)) Lockdown.deviceList(context).joinToString(" · ") { LockdownGate.deviceName(context, it.bit) + " " + count(it) }
            else count(Lockdown.Device.PHONE)
    }

    /** A settings change locked or not; unlocking it loosens */
    private fun lockRow(lock: Lockdown.Lock): SettingRow {
        val context = requireContext()
        return switch("lock.${lock.name}", lockName(lock), lockInfo(lock), Lockdown.enabled(prefs, lock), level = 1) {
            if (Lockdown.enabled(prefs, lock)) gate.loosen { Lockdown.setEnabled(prefs, lock, false); render() }
            else {
                Lockdown.setEnabled(prefs, lock, true)
                render()
                val needsService = lock == Lockdown.Lock.PROTECT || lock == Lockdown.Lock.SYSTEM_SETTINGS || lock == Lockdown.Lock.LAUNCHER
                if (needsService && !isAccessServiceEnabled(context)) runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }
        }
    }

    private fun lockName(lock: Lockdown.Lock) = getString(when (lock) {
        Lockdown.Lock.APP_LIST -> R.string.lockdown_lock_app_list
        Lockdown.Lock.APP_CHANGES -> R.string.lockdown_lock_app_changes
        Lockdown.Lock.HIDDEN_APPS -> R.string.lockdown_lock_hidden_apps
        Lockdown.Lock.LAUNCHER -> R.string.lockdown_lock_launcher
        Lockdown.Lock.PROTECT -> R.string.lockdown_lock_protect
        Lockdown.Lock.SYSTEM_SETTINGS -> R.string.lockdown_lock_system
    })

    private fun lockInfo(lock: Lockdown.Lock) = when (lock) {
        Lockdown.Lock.APP_LIST -> R.string.info_lock_app_list
        Lockdown.Lock.APP_CHANGES -> R.string.info_lock_app_changes
        Lockdown.Lock.HIDDEN_APPS -> R.string.info_lock_hidden
        Lockdown.Lock.LAUNCHER -> R.string.info_lock_launcher
        Lockdown.Lock.PROTECT -> R.string.info_lock_protect
        Lockdown.Lock.SYSTEM_SETTINGS -> R.string.info_lock_system
    }

    // --- When it turns on: schedules and places ---

    /** The schedules, each held or tapped for Edit / Remove / Select, with Add under them */
    internal fun schedulesRows(level: Int = 0): Rows {
        val context = requireContext()
        val schedules = Lockdown.schedules(prefs).mapIndexed { i, s -> s to row("schedule.$i", LockdownGate.scheduleName(context, s), R.string.info_lockdown_schedule_item, level = level) }
        val head = if (level > 0) listOf(row("schedules", getString(R.string.lockdown_schedules), R.string.info_lockdown_schedules)) else emptyList()
        val add = addRow("addSchedule", R.string.info_lockdown_add_schedule, level = level) { addSchedule() }
        val items = head + if (Lists.on(context)) listOf(add) + schedules.map { it.second }.ifEmpty { listOf(none("noSchedules", R.string.settings_no_schedules, level)) }
            else schedules.map { it.second } + add
        return Rows(items) { views ->
            views.listHolding(if (level > 0) "schedules" else "addSchedule")?.let { scheduleList.attach(it, scrollView()) }
            schedules.forEach { (schedule, row) ->
                val view = views[row.key] ?: return@forEach
                scheduleList.item(view, schedule, label = row.title, about = row.about, onTap = tapEdits { editSchedule(schedule) }, actions = listOf(
                    HoldList.Action(getString(R.string.edit)) { editSchedule(schedule) },
                    HoldList.Action(getString(R.string.remove)) { removeSchedules(setOf(schedule)) },
                ) + aboutAction(view, row.title, row.about))
            }
        }
    }

    /** The places, each held or tapped for Remove / Select, with Add under them */
    internal fun placesRows(level: Int = 0): Rows {
        val places = knownPlaces().filter { it.first in prefs.lockdownPlaces }.map { (id, name) -> Triple(id, name, row("place.$id", name, R.string.info_lockdown_place_item, level = level)) }
        val head = if (level > 0) listOf(row("places", getString(R.string.lockdown_places), R.string.info_lockdown_places)) else emptyList()
        val add = addRow("addPlace", R.string.info_lockdown_add_place, level = level) { addPlace() }
        val items = head + if (Lists.on(requireContext())) listOf(add) + places.map { it.third }.ifEmpty { listOf(none("noPlaces", R.string.settings_no_lock_places, level)) }
            else places.map { it.third } + add
        return Rows(items) { views ->
            views.listHolding(if (level > 0) "places" else "addPlace")?.let { placeList.attach(it, scrollView()) }
            places.forEach { (id, name, row) ->
                val view = views[row.key] ?: return@forEach
                placeList.item(view, id, label = name, about = row.about,
                    actions = listOf(HoldList.Action(getString(R.string.remove)) { removePlaces(setOf(id)) }) + aboutAction(view, name, row.about))
            }
        }
    }

    private fun none(key: String, title: Int, level: Int = 0): SettingItem = empty(key, title).let { if (it is SettingRow) it.copy(level = level) else it }

    private fun tapEdits(edit: () -> Unit): (() -> Unit)? = if (Lists.on(requireContext())) edit else null

    /** "Weekdays 10 pm–7 am · Home", "2 schedules", or Off */
    internal fun turnsOnValue(): String = listOf(sectionValue(SCHEDULES), sectionValue(PLACES)).filter { it != null && it != getString(R.string.off) }
        .joinToString(" · ").ifEmpty { getString(R.string.off) }

    /** For setup: the schedules and the places together */
    internal fun turnsOnRows(): Rows = schedulesRows(level = 1) + placesRows(level = 1)

    /** Homes, work and named places, by their id in [Social] */
    private fun knownPlaces(): List<Pair<Int, String>> {
        val context = requireContext()
        return buildList {
            Places.all(context).forEach { add(it.id to it.name) }
        }
    }

    private fun addSchedule() = pickSchedule(Lockdown.Schedule(Lockdown.WEEKDAYS, 22 * 60, 7 * 60)) { schedule ->
        val save = {
            prefs.lockdownSchedules = Lockdown.formatSchedules((Lockdown.schedules(prefs) + schedule).distinct())
            render()
        }
        if (schedule.covers(LocalDateTime.now()) && !Lockdown.isOn(requireContext(), prefs)) confirmStartsNow(adds = true, save = save) else save()
    }

    /** Changing a schedule so it covers less of the week loosens */
    private fun editSchedule(old: Lockdown.Schedule) = pickSchedule(old) { new ->
        if (new == old) return@pickSchedule
        val before = Lockdown.schedules(prefs)
        val after = before.map { if (it == old) new else it }.distinct()
        val save = { prefs.lockdownSchedules = Lockdown.formatSchedules(after); render() }
        when {
            Lockdown.coverageLost(before, after) -> gate.loosen(save)
            new.covers(LocalDateTime.now()) && !Lockdown.isOn(requireContext(), prefs) -> confirmStartsNow(save = save)
            else -> save()
        }
    }

    private fun removeSchedules(picked: Set<Lockdown.Schedule>) = gate.loosen {
        prefs.lockdownSchedules = Lockdown.formatSchedules(Lockdown.schedules(prefs) - picked)
        render()
    }

    /** A place not chosen yet; one that's where the phone is now asks first, as it starts lockdown */
    private fun addPlace() {
        val context = requireContext()
        val others = knownPlaces().filter { it.first !in prefs.lockdownPlaces }
        if (others.isEmpty()) return context.showToast(getString(R.string.lockdown_no_places))
        Sheet(context)
            .setMascot(Mascot.SETTINGS)
            .setTitle(R.string.lockdown_at_places)
            .setItems(others.map { it.second }.toTypedArray()) { _, which ->
                val id = others[which].first
                val save = { prefs.lockdownPlaces = prefs.lockdownPlaces + id; addedHere += "place:$id"; render() }
                val here = runCatching { Social.currentPlace(context) }.getOrNull() == id
                if (here && !Lockdown.isActive(context, prefs)) confirmStartsNow(adds = true, save = save) else save()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Taking places off loosens, unless they were all added while the page was open */
    private fun removePlaces(picked: Set<Int>) {
        val change = { prefs.lockdownPlaces = prefs.lockdownPlaces - picked; picked.forEach { addedHere -= "place:$it" }; render() }
        if (picked.all { "place:$it" in addedHere }) change() else gate.loosen(change)
    }

    /** The days, then when it starts and when it ends, starting from [initial] */
    internal fun pickSchedule(initial: Lockdown.Schedule, onPicked: (Lockdown.Schedule) -> Unit) {
        val context = requireContext()
        val days = java.time.DayOfWeek.values()
        val ticked = days.map { initial.on(it) }.toBooleanArray()
        Sheet(context)
            .setMascot(Mascot.SETTINGS)
            .setTitle(R.string.lockdown_schedule_days)
            .setMultiChoiceItems(days.map { it.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()) }.toTypedArray(), ticked) { _, i, on -> ticked[i] = on }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.next) { _, _ ->
                val bits = ticked.foldIndexed(0) { i, acc, on -> if (on) acc or (1 shl i) else acc }
                if (bits == 0) return@setPositiveButton context.showToast(getString(R.string.lockdown_choose_a_day))
                Sheet.pickTime(context, getString(R.string.lockdown_schedule_starts), initial.start) { start ->
                    Sheet.pickTime(context, getString(R.string.lockdown_schedule_ends), initial.end) { end ->
                        onPicked(Lockdown.Schedule(bits, start, end))
                    }
                }
            }
            .show()
    }

    /** Something that turns lockdown on straight away is asked about first */
    internal fun confirmStartsNow(adds: Boolean = false, save: () -> Unit) {
        Sheet(requireContext())
            .setMascot(Mascot.WARNING)
            .setTitle(R.string.lockdown_starts_now)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(if (adds && Lists.on(requireContext())) R.string.add else R.string.save) { _, _ -> save() }
            .show()
    }

    // --- After screen time ---

    /** Today's screen time, then each amount that turns lockdown on, with Add, and any running now */
    internal fun screenTimeRows(): Rows {
        val context = requireContext()
        val triggers = Lockdown.triggers(prefs)
        val used = Lockdown.screenTimeToday(context)
        val plain = Lists.on(context)
        val rows = triggers.mapIndexed { i, t -> t to row("trigger.$i", triggerName(context, t), R.string.info_lockdown_trigger_item, level = if (plain) 0 else 1) }
        val running = Lockdown.triggerWindows(prefs).mapIndexed { i, w ->
            row("running.$i", getString(R.string.lockdown_on_until, LockdownGate.time(context, Lockdown.epoch(w.end))), R.string.info_lockdown_trigger_running, level = if (plain) 0 else 1)
        }
        val add = addRow("addTrigger", R.string.info_lockdown_add_trigger) { pickTrigger(null) }
        val items = if (plain) listOf(add,
            row("today", getString(R.string.lockdown_today), R.string.info_lockdown_today, value = Formats.duration(used[Lockdown.Source.TOTAL] ?: 0L))) +
            sourcesShown().filter { it != Lockdown.Source.TOTAL }.map { row("today", sourceName(it), R.string.info_lockdown_today, value = Formats.duration(used[it] ?: 0L), level = 1).copy(key = "today." + it.name) } +
            rows.map { it.second }.ifEmpty { listOf(none("noTriggers", R.string.settings_no_triggers)) } + running
        else listOf(
            row("today", getString(R.string.lockdown_today), R.string.info_lockdown_today,
                value = sourcesShown().joinToString(" · ") { sourceName(it) + " " + Formats.duration(used[it] ?: 0L) }),
            row("lockAfter", getString(R.string.lockdown_lock_after), R.string.info_lockdown_triggers, value = if (triggers.isEmpty()) getString(R.string.off) else null),
        ) + rows.map { it.second } + add + running
        return Rows(items) { views ->
            views.listHolding(if (plain) "today" else "lockAfter")?.let { triggerList.attach(it, scrollView()) }
            rows.forEach { (trigger, row) ->
                val view = views[row.key] ?: return@forEach
                triggerList.item(view, trigger, label = row.title, about = row.about, onTap = tapEdits { pickTrigger(trigger) }, actions = listOf(
                    HoldList.Action(getString(R.string.edit)) { pickTrigger(trigger) },
                    HoldList.Action(getString(R.string.remove)) { removeTriggers(setOf(trigger)) },
                ) + aboutAction(view, row.title, row.about))
            }
        }
    }

    /** Total and phone always; the Mac and TV when they're switched on or their screen time comes in */
    private fun sourcesShown(): List<Lockdown.Source> {
        val context = requireContext()
        return listOfNotNull(
            Lockdown.Source.TOTAL, Lockdown.Source.PHONE,
            Lockdown.Source.MAC.takeIf { Lockdown.macPaired(context) || app.olauncher.helper.DeviceTime.updated(context, app.olauncher.helper.DeviceTime.Device.MAC) > 0 },
            Lockdown.Source.TV.takeIf { Lockdown.tvPaired(context) || app.olauncher.helper.DeviceTime.updated(context, app.olauncher.helper.DeviceTime.Device.TV) > 0 },
        )
    }

    private fun sourceName(source: Lockdown.Source) = getString(when (source) {
        Lockdown.Source.TOTAL -> R.string.lockdown_source_total
        Lockdown.Source.PHONE -> R.string.lockdown_device_phone
        Lockdown.Source.MAC -> R.string.lockdown_device_mac
        Lockdown.Source.TV -> R.string.device_tv
    })

    /**
     * How much total screen time, then until when: a new trigger, or [old] changed. A change that
     * lets more screen time through or ends at another time loosens, unless it was added here.
     */
    private fun pickTrigger(old: Lockdown.Trigger?) {
        val context = requireContext()
        val amounts = listOf(30, 60, 90, 120, 150, 180, 240, 300, 360, 480, 600)
        val start = amounts.indexOf(old?.minutes ?: 180)
        choose(getString(R.string.lockdown_trigger_amount), amounts.map { minutesName(it) }, start, suggested = true) { a ->
            val until = old?.until ?: (6 * 60)
            Sheet.pickTime(context, getString(R.string.lockdown_trigger_until), until) { picked ->
                val trigger = Lockdown.Trigger(amounts[a], picked)
                if (trigger == old) return@pickTime
                val save = {
                    val others = Lockdown.triggers(prefs).filter { it != old && it.key != trigger.key }
                    prefs.lockdownTriggers = Lockdown.formatTriggers(others + trigger)
                    if (old == null || old.key in addedHere) addedHere += trigger.key
                    Lockdown.checkTriggers(context, prefs)
                    render()
                }
                val now = Lockdown.totalScreenTimeToday(context) >= trigger.minutes * 60_000L
                when {
                    old != null && old.key !in addedHere && Lockdown.triggerLoosens(old, trigger) -> gate.loosen(save)
                    now && !Lockdown.isOn(context, prefs) -> confirmStartsNow(adds = old == null, save = save)
                    else -> save()
                }
            }
        }
    }

    /** Taking triggers off loosens, unless they were all added while the page was open */
    private fun removeTriggers(picked: Set<Lockdown.Trigger>) {
        val change = { prefs.lockdownTriggers = Lockdown.formatTriggers(Lockdown.triggers(prefs) - picked); render() }
        if (picked.all { it.key in addedHere }) change() else gate.loosen(change)
    }

    // --- Defensive mode ---

    private fun defensiveChange(change: () -> Unit) {
        val context = requireContext()
        if (Lockdown.isOn(context, prefs)) {
            Sheet(context).setMascot(Mascot.RESTRICTIVE).setTitle(R.string.defensive_locked_in_lockdown).setPositiveButton(R.string.okay, null).show()
            render()
            return
        }
        change()
        render()
    }

    internal fun defensiveRows(): Rows {
        val context = requireContext()
        val on = DefensiveStore.on(context)
        val habits = DefensiveStore.habits(context)
        fun habit(h: Defensive.Habit, title: Int, about: Int) =
            switch("defensive.${h.id}", getString(title), about, h in habits, enabled = on) { v ->
                defensiveChange {
                    DefensiveStore.setHabit(context, h, v)
                    if (v && h == Defensive.Habit.SPEND && !Spending.isEnabled(context)) Spending.openSettings(context)
                }
            }
        val spending = Defensive.Habit.SPEND in habits
        val shop = if (spending) DefensiveStore.shopApps(context) else emptySet()
        return Rows(listOf(
            switch("defensive.on", getString(R.string.defensive_mode), R.string.info_defensive_on, on) { v -> defensiveChange { DefensiveStore.setOn(context, v) } },
            SettingLabel(getString(R.string.defensive_watch)),
            habit(Defensive.Habit.SCREEN, R.string.defensive_screen_time, R.string.info_defensive_screen_time),
            habit(Defensive.Habit.LATE, R.string.defensive_late_nights, R.string.info_defensive_late_nights),
            habit(Defensive.Habit.MORNING, R.string.defensive_mornings, R.string.info_defensive_mornings),
            habit(Defensive.Habit.APP, R.string.defensive_one_app, R.string.info_defensive_one_app),
            habit(Defensive.Habit.SPEND, R.string.defensive_spending, R.string.info_defensive_spending),
            row("defensive.shop", getString(R.string.defensive_shopping_apps), R.string.info_defensive_shopping_apps,
                value = shop.size.toString(), level = 1, enabled = on && spending) { defensiveChange { pickShopApps() } },
        ))
    }

    private fun pickShopApps() {
        val context = requireContext()
        val chosen = DefensiveStore.shopApps(context)
        val apps = DefensiveCheck.launchable(context).entries.filter { AppLocks.canLock(context, it.value) }
            .sortedWith(compareBy({ it.value !in chosen }, { it.key.lowercase() }))
        val checked = BooleanArray(apps.size) { apps[it].value in chosen }
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.defensive_shopping_apps)
            .setMultiChoiceItems(apps.map { it.key }.toTypedArray(), checked) { _, i, v -> checked[i] = v }
            .setPositiveButton(R.string.okay) { _, _ ->
                defensiveChange { DefensiveStore.setShopApps(context, apps.indices.filter { checked[it] }.map { apps[it].value }.toSet()) }
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    // --- Limits' "Before opening" ---

    /** How long the pause before an app is, whether it grows, and the lengths "Use for" offers */
    internal fun beforeOpeningRows(): Rows {
        val context = requireContext()
        val pauses = listOf(5, 10, 15, 20, 30, 45, 60)
        fun setPause(seconds: Int) {
            if (seconds < prefs.pauseSeconds) gate.loosen { prefs.pauseSeconds = seconds; render() } else { prefs.pauseSeconds = seconds; render() }
        }
        val sets = AppPause.USE_FOR_SETS
        return Rows(
            SettingLabel(getString(R.string.lockdown_before_opening)),
            numbered(row("pauseLength", getString(R.string.pause_length), R.string.info_pause_length, value = getString(R.string.seconds_value, prefs.pauseSeconds)) {
                choose(getString(R.string.pause_length), pauses.map { getString(R.string.seconds_value, it) }, pauses.indexOf(prefs.pauseSeconds)) { setPause(pauses[it]) }
            }, prefs.pauseSeconds, pauses.first(), pauses.last()) { setPause(it) },
            switch("pauseGrows", getString(R.string.pause_grows), R.string.info_pause_grows, prefs.pauseGrows) {
                // Not growing any more is shorter, so it loosens
                if (prefs.pauseGrows) gate.loosen { prefs.pauseGrows = false; render() } else { prefs.pauseGrows = true; render() }
            },
            row("useFor", getString(R.string.use_for_lengths), R.string.info_use_for_lengths,
                value = AppPause.useForLengths(context).joinToString(", ") { getString(R.string.minutes_short, it) }) {
                choose(getString(R.string.use_for_lengths), sets.map { set -> set.joinToString(", ") { getString(R.string.minutes_short, it) } },
                    sets.indexOf(AppPause.useForLengths(context))) {
                    val change = { AppPause.setUseForSet(context, it); render() }
                    // Longer times loosen
                    if (sets[it].max() > AppPause.useForLengths(context).max()) gate.loosen(change) else change()
                }
            },
        )
    }

    // --- Breaks ---

    private fun breaksValue(): String {
        val config = Lockdown.breaks(prefs)
        if (!config.on && !config.autoOn) return getString(R.string.off)
        val banked = LockdownGate.poolText(Lockdown.updatePool(requireContext(), prefs).banked)
        return listOfNotNull(
            getString(R.string.lockdown_pooled, banked).takeIf { config.on },
            autoBreakName(config).takeIf { config.autoOn },
        ).joinToString(" · ")
    }

    /** Earning breaks and the rules for them (greyed while none are earned), what's banked, and automatic breaks */
    internal fun breaksRows(): Rows {
        val context = requireContext()
        val config = Lockdown.breaks(prefs)
        val on = config.on
        val now = System.currentTimeMillis()
        val pool = Lockdown.updatePool(context, prefs)
        val banked = LockdownGate.poolText(pool.banked)
        val earnOptions = listOf(0, 1, 2, 3, 5, 10, 15, 20, 30)
        val everyOptions = listOf(15, 30, 45, 60, 90, 120, 180, 240)
        val capOptions = listOf(0, 10, 15, 20, 30, 45, 60, 120)
        val types = listOf(Challenge.Type.NONE, Challenge.Type.HOLD, Challenge.Type.TAPS, Challenge.Type.PHRASE, Challenge.Type.RANDOM, Challenge.Type.PASSWORD)
        val poolRow = if (on) {
            val can = Lockdown.canBreak(context, prefs)
            val next = Breaks.nextEarn(config, pool, now)
            row("pool", getString(R.string.lockdown_break_pool), R.string.info_lockdown_break_pool, value = when {
                Lockdown.onBreak(prefs) -> banked + " · " + LockdownGate.deviceStatus(context, Lockdown.Device.PHONE)
                next == null -> getString(R.string.lockdown_break_pool_full, banked)
                can is Breaks.Can.NotLocked || can is Breaks.Can.OffNow -> banked + " · " + LockdownGate.cantBreakText(context, can)
                else -> getString(R.string.lockdown_break_pool_value, banked, Formats.minutes(config.minutes), Formats.duration(next - now))
            })
        } else null
        val offRows = config.off.mapIndexed { i, s -> s to row("off.$i", LockdownGate.scheduleName(context, s), R.string.info_lockdown_break_off_item, level = 2, enabled = on) }
        val cycles = listOf(0 to 0, 5 to 25, 5 to 50, 10 to 60, 15 to 90)
        val items = listOf(
            poolRow,
            numbered(row("earn", getString(R.string.lockdown_break_earn), R.string.info_break_earn, value = minutesName(config.minutes)) {
                choose(getString(R.string.lockdown_break_earn), earnOptions.map { minutesName(it) },
                    earnOptions.indexOf(config.minutes).coerceAtLeast(0)) { saveBreaks(config, config.copy(minutes = earnOptions[it])) }
            }, config.minutes, earnOptions.first(), earnOptions.last(), { saveBreaks(config, config.copy(minutes = 0)) }) { saveBreaks(config, config.copy(minutes = it)) },
            numbered(row("every", getString(R.string.lockdown_break_every), R.string.info_break_every, level = 1, enabled = on,
                value = getString(R.string.lockdown_break_every_value, Formats.minutes(config.every))) {
                choose(getString(R.string.lockdown_break_every), everyOptions.map { Formats.minutes(it) },
                    everyOptions.indexOf(config.every).coerceAtLeast(0)) { saveBreaks(config, config.copy(every = everyOptions[it])) }
            }, config.every, everyOptions.first(), everyOptions.last()) { saveBreaks(config, config.copy(every = it)) },
            numbered(row("cap", getString(R.string.lockdown_break_cap), R.string.info_break_cap, level = 1, enabled = on, value = minutesName(config.cap)) {
                choose(getString(R.string.lockdown_break_cap), capOptions.map { minutesName(it) },
                    capOptions.indexOf(config.cap).coerceAtLeast(0)) { saveBreaks(config, config.copy(cap = capOptions[it])) }
            }, config.cap, capOptions.first(), capOptions.last(), { saveBreaks(config, config.copy(cap = 0)) }) { saveBreaks(config, config.copy(cap = it)) },
            switch("reset", getString(R.string.lockdown_break_reset), R.string.info_break_reset, config.reset, level = 1, enabled = on) {
                saveBreaks(config, config.copy(reset = !config.reset))
            },
            row("needs", getString(R.string.lockdown_break_needs), R.string.info_break_needs, level = 1, enabled = on,
                value = challengeName(config.challenge) + " · " + difficultyName(difficultyOf(config.challenge))) {
                pickChallenge(getString(R.string.lockdown_break_needs), config.challenge, types) { picked ->
                    val apply = { saveBreaks(config, config.copy(challenge = picked)) }
                    if (picked.type == Challenge.Type.PASSWORD && !prefs.isLockdownPasswordSet) gate.setNewPassword(warn = true) { apply() } else apply()
                }
            },
            switch("makeUp", getString(R.string.lockdown_break_make_up), R.string.info_break_make_up, config.makeUp, level = 1, enabled = on) {
                saveBreaks(config, config.copy(makeUp = !config.makeUp))
            },
            // Changes freely either way: the break's length and pool still hold with the screen off
            switch("screenOff", getString(R.string.lockdown_break_screen_off), R.string.info_break_screen_off,
                prefs.lockdownBreakEndsOnScreenOff, level = 1, enabled = on) {
                prefs.lockdownBreakEndsOnScreenOff = !prefs.lockdownBreakEndsOnScreenOff
                render()
            },
            // Automatic breaks count down too, so this isn't greyed with manual breaks off
            switch("bubble", getString(R.string.lockdown_break_bubble), R.string.info_break_bubble, prefs.lockdownBreakBubble, level = 1) {
                prefs.lockdownBreakBubble = !prefs.lockdownBreakBubble
                app.olauncher.helper.MyAccessibilityService.refreshBreakBubble()
                render()
            },
            if (prefs.lockdownBreakBubble) cycle("bubbleSize", getString(R.string.lockdown_break_bubble_size), R.string.info_break_bubble_size,
                listOf(getString(R.string.size_small), getString(R.string.size_normal), getString(R.string.size_large)),
                prefs.lockdownBreakBubbleSize.coerceIn(0, 2), level = 2) {
                prefs.lockdownBreakBubbleSize = it
                app.olauncher.helper.MyAccessibilityService.refreshBreakBubble()
                render()
            } else null,
            row("noBreaks", getString(R.string.lockdown_no_breaks_during), R.string.info_break_off, level = 1, enabled = on),
        ) + offRows.map { it.second } + listOf(
            addRow("addOff", R.string.info_lockdown_add_break_off, level = 2, enabled = on) {
                pickSchedule(Lockdown.Schedule(Lockdown.EVERY_DAY, 22 * 60, 6 * 60)) { saveBreaks(config, config.copy(off = (config.off + it).distinct())) }
            },
            // Automatic breaks don't need manual ones to be on
            cycle("auto", getString(R.string.lockdown_auto_breaks), R.string.info_auto_breaks,
                cycles.map { (m, e) -> autoBreakName(config.copy(autoMinutes = m, autoEvery = e)) }, cycles.indexOf(config.autoMinutes to config.autoEvery)) {
                val (m, e) = cycles[it]
                saveBreaks(config, config.copy(autoMinutes = m, autoEvery = e))
            },
        )
        return Rows(items) { views ->
            if (!on) return@Rows
            views.listHolding("noBreaks")?.let { breakOffList.attach(it, scrollView()) }
            offRows.forEach { (schedule, row) ->
                val view = views[row.key] ?: return@forEach
                val edit = { pickSchedule(schedule) { new -> Lockdown.breaks(prefs).let { now -> saveBreaks(now, now.copy(off = now.off.map { if (it == schedule) new else it }.distinct())) } } }
                breakOffList.item(view, schedule, label = row.title, about = row.about, onTap = tapEdits(edit), actions = listOf(
                    HoldList.Action(getString(R.string.edit), run = edit),
                    HoldList.Action(getString(R.string.remove)) { removeBreakOff(setOf(schedule)) },
                ) + aboutAction(view, row.title, row.about))
            }
        }
    }

    private fun removeBreakOff(picked: Set<Lockdown.Schedule>) {
        val config = Lockdown.breaks(prefs)
        saveBreaks(config, config.copy(off = config.off - picked))
    }

    /** Saves breaks' settings, through the unlock when they make breaks easier to get */
    private fun saveBreaks(old: Breaks.Config, new: Breaks.Config) {
        val change = { prefs.lockdownBreaks = new.encode(); render() }
        if (old.loosensTo(new, prefs.lockdownPhrase.length)) gate.loosen(change) else change()
    }

    /** Automatic breaks in a few words: "5m every 50m", or Off */
    internal fun autoBreakName(config: Breaks.Config) = if (!config.autoOn) getString(R.string.off)
        else getString(R.string.lockdown_auto_break_value, Formats.duration(config.autoMinutes * 60_000L), Formats.duration(config.autoEvery * 60_000L))

    // --- Unlock ---

    /** "Type 200 random characters · Hard" */
    internal fun unlockValue(): String {
        val challenge = Lockdown.challenge(prefs)
        return challengeName(challenge) + " · " + difficultyName(difficultyOf(challenge))
    }

    /** What ending early needs; [secrets] adds the phrase or password and its recovery under it (for setup) */
    internal fun unlockRows(secrets: Boolean = true): Rows {
        val challenge = Lockdown.challenge(prefs)
        return Rows(
            row("needs", getString(R.string.lockdown_ending_early_needs), R.string.info_lockdown_unlock, value = unlockValue()) {
                pickChallenge(getString(R.string.lockdown_ending_early_needs), challenge, Challenge.Type.values().toList()) { setEndChallenge(it) }
            },
        ) + if (secrets) secretRows(level = 1, onlyUsed = true) else Rows()
    }

    /**
     * The phrase and the password, which ending early and breaks share, and the ways to get a forgotten
     * password back. [onlyUsed]: only what ending early uses now.
     */
    internal fun secretRows(level: Int = 0, onlyUsed: Boolean = false): Rows {
        val types = listOf(Lockdown.challenge(prefs).type, Lockdown.breaks(prefs).challenge.type)
        val phrase = !onlyUsed || types.first() == Challenge.Type.PHRASE
        val password = if (onlyUsed) types.first() == Challenge.Type.PASSWORD else prefs.isLockdownPasswordSet
        val recovery = prefs.passwordRecoveryEnabled
        fun method(key: String, title: Int, about: Int, get: () -> Boolean, toggle: () -> Unit) = if (password)
            switch(key, getString(title), about, get(), level = level + 1, enabled = recovery) { gate.loosen(toggle) } else null
        return Rows(
            if (phrase) row("phrase", getString(R.string.challenge_the_phrase), R.string.info_challenge_phrase,
                value = prefs.lockdownPhrase.ifEmpty { getString(R.string.lockdown_not_set) }, level = level) { editPhrase() } else null,
            if (password) row("changePassword", getString(R.string.change_lockdown_password), R.string.info_change_password, level = level) {
                gate.requirePassword { gate.setNewPassword(warn = false) { render() } }
            } else if (!onlyUsed) row("setPassword", getString(R.string.lockdown_password), R.string.info_lockdown_set_password,
                value = getString(R.string.lockdown_not_set), level = level) { gate.setNewPassword(warn = true) { render() } } else null,
            if (password) switch("recovery", getString(R.string.lockdown_password_recovery), R.string.info_recovery, recovery, level = level) {
                gate.loosen { prefs.passwordRecoveryEnabled = !prefs.passwordRecoveryEnabled; render() }
            } else null,
            method("tap500", R.string.recovery_tap_500, R.string.recovery_tap_500_info, { prefs.recoveryTap500 }) { prefs.recoveryTap500 = !prefs.recoveryTap500; render() },
            method("clue", R.string.recovery_clue, R.string.recovery_clue_info, { prefs.recoveryClue }) { toggleClue() },
            method("essay", R.string.recovery_essay, R.string.recovery_essay_info, { prefs.recoveryEssay }) { prefs.recoveryEssay = !prefs.recoveryEssay; render() },
        )
    }

    private fun toggleClue() {
        if (prefs.recoveryClue) {
            prefs.recoveryClue = false
            prefs.recoveryClueText = ""
            return render()
        }
        val input = EditText(requireContext()).apply { hint = getString(R.string.recovery_clue) }
        Sheet(requireContext())
            .setMascot(Mascot.SETTINGS)
            .setTitle(R.string.recovery_clue)
            .setView(input)
            .showKeyboard()
            .setPositiveButton(R.string.save) { _, _ ->
                val clue = input.text.toString().trim()
                if (clue.isNotEmpty()) {
                    prefs.recoveryClue = true
                    prefs.recoveryClueText = clue
                    render()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // --- On screen ---

    private fun onScreenValue(): String {
        val context = requireContext()
        val canGrey = LockdownSystem.canGrayscale(context)
        val canNotify = LockdownSystem.canNotify(context)
        if (app.olauncher.helper.Lists.on(context)) {
            val on = listOfNotNull(prefs.lockdownHomeWidget, prefs.lockdownGrayscale.takeIf { canGrey }, prefs.lockdownNotification.takeIf { canNotify })
            return if (on.none { it }) getString(R.string.off) else getString(R.string.n_of, on.count { it }, on.size)
        }
        return listOfNotNull(
            getString(R.string.lockdown_home_widget).takeIf { prefs.lockdownHomeWidget },
            getString(R.string.lockdown_greyscale).takeIf { canGrey && prefs.lockdownGrayscale },
            getString(R.string.lockdown_notification).takeIf { prefs.lockdownNotification && canNotify },
        ).joinToString(" · ").ifEmpty { getString(R.string.off) }
    }

    /** The home screen widget, greyscale and the notification */
    internal fun onScreenRows(): Rows {
        val context = requireContext()
        val canGrey = LockdownSystem.canGrayscale(context)
        val notifies = prefs.lockdownNotification && LockdownSystem.canNotify(context)
        fun tap(minutes: Int) = getString(R.string.lockdown_a_tap, Formats.duration(minutes * 60_000L))
        val widgetOptions = listOf(0, 15, 30, 60, 120)
        return Rows(
            cycle("widget", getString(R.string.lockdown_home_widget), R.string.info_lockdown_home_widget,
                widgetOptions.map { if (it == 0) getString(R.string.off) else tap(it) },
                if (prefs.lockdownHomeWidget) widgetOptions.indexOf(prefs.lockdownWidgetMinutes) else 0) {
                prefs.lockdownHomeWidget = widgetOptions[it] > 0
                if (widgetOptions[it] > 0) prefs.lockdownWidgetMinutes = widgetOptions[it]
                render()
            },
            if (!canGrey) row("greyscale", getString(R.string.lockdown_greyscale), R.string.info_lockdown_greyscale,
                value = getString(R.string.lockdown_needs_setup)) { greyscaleSetup() }
            else switch("greyscale", getString(R.string.lockdown_greyscale), R.string.info_lockdown_greyscale, prefs.lockdownGrayscale) {
                if (prefs.lockdownGrayscale) gate.loosen { prefs.lockdownGrayscale = false; render() } else { prefs.lockdownGrayscale = true; render() }
            },
            switch("notification", getString(R.string.lockdown_notification), R.string.info_lockdown_notification, notifies) {
                when {
                    !LockdownSystem.canNotify(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else -> { prefs.lockdownNotification = !prefs.lockdownNotification; render() }
                }
            },
        )
    }

    /** Greyscale needs a permission only a computer can give */
    internal fun greyscaleSetup() {
        val context = requireContext()
        val command = LockdownSystem.grantCommand(context)
        Sheet(context)
            .setMascot(Mascot.SETTINGS)
            .setTitle(R.string.lockdown_greyscale)
            .setMessage(getString(R.string.lockdown_greyscale_setup) + "\n\n" + command)
            .setNegativeButton(R.string.lockdown_copy) { _, _ ->
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(command, command))
            }
            .setPositiveButton(R.string.okay, null)
            .show()
    }

    // --- Devices ---

    /** The phone, always on, and the Mac and the TV, each switched on or off */
    internal fun devicesRows(): Rows = Rows(
        row("phone", getString(R.string.lockdown_device_phone), R.string.info_lockdown_phone, value = getString(R.string.on),
            note = getString(R.string.lockdown_blocks_phone)),
        row("mac", getString(R.string.lockdown_mac), R.string.info_lockdown_mac, value = deviceValue(Lockdown.Device.MAC),
            note = getString(R.string.lockdown_blocks_mac)) { deviceOptions(Lockdown.Device.MAC) },
        row("tv", getString(R.string.lockdown_tv), R.string.info_lockdown_tv, value = deviceValue(Lockdown.Device.TV),
            note = getString(R.string.lockdown_blocks_tv)) { deviceOptions(Lockdown.Device.TV) },
        row("assistant", getString(R.string.lockdown_assistant), R.string.info_lockdown_assistant,
            value = onOff(LockdownSync.assistantOn(requireContext())), note = getString(R.string.lockdown_assistant_note)) { assistantOptions() },
        rowText("screenPictures", getString(R.string.assistant_screen_pictures), null,
            control = Control.Switch(LockdownSync.screenPictures(requireContext())) { on ->
                LockdownSync.setScreenPictures(requireContext(), on)
                render()
            }),
        switch("notifications.on", getString(R.string.assistant_notifications), R.string.info_assistant_notifications,
            NotificationHistory.on(requireContext()) && Spending.isEnabled(requireContext())) { on ->
            NotificationHistory.setOn(requireContext(), on)
            if (on && !Spending.isEnabled(requireContext())) Spending.openSettings(requireContext())
            render()
        },
        row("notifications.leaveOut", getString(R.string.assistant_notifications_leave_out), R.string.info_assistant_notifications_leave_out,
            value = NotificationHistory.leftOut(requireContext()).size.toString(), level = 1,
            enabled = NotificationHistory.on(requireContext())) { pickLeftOutApps() },
        numbered(row("notifications.days", getString(R.string.assistant_notifications_days), R.string.info_assistant_notifications_days,
            value = daysText(NotificationHistory.days(requireContext())), level = 1, enabled = NotificationHistory.on(requireContext())) {
            val now = NotificationHistory.days(requireContext())
            val days = (listOf(1, 2, 3, 5, 7, 14) + now).distinct().sorted()
            choose(getString(R.string.assistant_notifications_days), days.map { daysText(it) }, days.indexOf(now)) {
                NotificationHistory.setDays(requireContext(), days[it])
                render()
            }
        }, NotificationHistory.days(requireContext()), NotificationRules.MIN_DAYS, NotificationRules.MAX_DAYS) {
            NotificationHistory.setDays(requireContext(), it)
            render()
        },
        rowText("modifySettings", getString(R.string.assistant_modify_settings), null, value = onOff(Settings.System.canWrite(requireContext()))) {
            allowFor(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + requireContext().packageName)))
        },
        rowText("dndAccess", getString(R.string.assistant_dnd_access), null,
            value = onOff(requireContext().getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted)) {
            allowFor(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        },
    )

    private fun daysText(days: Int) = resources.getQuantityString(R.plurals.assistant_notifications_days_value, days, days)

    private fun pickLeftOutApps() {
        val context = requireContext()
        val chosen = NotificationHistory.leftOut(context)
        val launchable = DefensiveCheck.launchable(context).entries.map { it.key to it.value }
        val apps = (launchable + (chosen - launchable.map { it.second }.toSet()).map { it to it })
            .sortedWith(compareBy({ it.second !in chosen }, { it.first.lowercase() }))
        val checked = BooleanArray(apps.size) { apps[it].second in chosen }
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.assistant_notifications_leave_out)
            .setMultiChoiceItems(apps.map { it.first }.toTypedArray(), checked) { _, i, v -> checked[i] = v }
            .setPositiveButton(R.string.okay) { _, _ ->
                NotificationHistory.setLeftOut(context, apps.indices.filter { checked[it] }.map { apps[it].second })
                render()
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun allowFor(intent: Intent) {
        runCatching { startActivity(intent) }
    }

    private fun assistantOptions() {
        val context = requireContext()
        if (!LockdownSync.linked(context)) return askServer(null)
        if (!LockdownSync.assistantOn(context)) return gate.setAssistantOn(true)
        Sheet(context)
            .setMascot(Mascot.SETTINGS)
            .setTitle(R.string.lockdown_assistant)
            .setItems(arrayOf(getString(R.string.lockdown_mac_code), getString(R.string.turn_off))) { _, which ->
                if (which == 0) showPairingCode() else gate.setAssistantOn(false)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Off, or On with when it last checked in */
    private fun deviceValue(device: Lockdown.Device): String {
        val context = requireContext()
        if (!Lockdown.paired(context, device)) return getString(R.string.off)
        // Stopped during lockdown (see MacWatch)
        if (device == Lockdown.Device.MAC) MacWatch.offlineSince(context)?.let {
            return getString(R.string.mac_offline_since, LockdownGate.time(context, it))
        }
        val seen =Lockdown.lastSeen(context, device)?.let { getString(R.string.lockdown_seen, LockdownGate.time(context, it)) }
        return listOfNotNull(getString(R.string.on), seen).joinToString(" · ")
    }

    /**
     * Switching the Mac or the TV on (the server the devices share is asked for the first time) or
     * off, which loosens; the pairing code stays to hand while either is on
     */
    private fun deviceOptions(device: Lockdown.Device) {
        val context = requireContext()
        if (!LockdownSync.linked(context)) return askServer(device)
        if (!Lockdown.paired(context, device)) return gate.setDeviceOn(device, true)
        Sheet(context)
            .setMascot(Mascot.SETTINGS)
            .setTitle(if (device == Lockdown.Device.TV) R.string.lockdown_tv else R.string.lockdown_mac)
            .setItems(arrayOf(getString(R.string.lockdown_mac_code), getString(R.string.turn_off))) { _, which ->
                if (which == 0) showPairingCode() else gate.setDeviceOn(device, false)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** The server the devices share, once; then the pairing code to type on the Mac or the TV's computer */
    private fun askServer(device: Lockdown.Device?) {
        val context = requireContext()
        val input = EditText(context).apply {
            hint = getString(R.string.lockdown_mac_url)
            setText(LockdownSync.url(context))
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        Sheet(context)
            .setMascot(Mascot.SETTINGS)
            .setTitle(R.string.lockdown_mac_url)
            .setView(input)
            .showKeyboard()
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                val url = input.text.toString().trim()
                if (!url.startsWith("https://")) return@setPositiveButton context.showToast(getString(R.string.lockdown_mac_bad_url))
                if (device == null) LockdownSync.link(context, url) else LockdownSync.turnOn(context, url, device)
                render()
                showPairingCode()
            }
            .show()
    }

    /** A QR code the Mac app scans, with the server and code under it for typing; Copy copies the whole link */
    private fun showPairingCode() {
        val context = requireContext()
        val code = LockdownSync.key(context)
        val url = LockdownSync.url(context)
        val link = app.olauncher.helper.PairingLink.make(url, code)
        val size = 200.dpToPx()
        val column = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            addView(android.widget.ImageView(context).apply {
                setImageBitmap(app.olauncher.helper.PairingLink.qr(link, size))
                contentDescription = getString(R.string.lockdown_mac_code)
            }, android.widget.LinearLayout.LayoutParams(size, size))
            fun field(label: Int, value: String) {
                addView(android.widget.TextView(context).apply {
                    text = getString(label)
                    alpha = 0.6f
                    textSize = 13f
                    setPadding(0, 14.dpToPx(), 0, 0)
                }, android.widget.LinearLayout.LayoutParams(-1, -2))
                addView(android.widget.TextView(context).apply {
                    text = value
                    textSize = 15f
                    setTextIsSelectable(true)
                }, android.widget.LinearLayout.LayoutParams(-1, -2))
            }
            field(R.string.lockdown_mac_url, url)
            field(R.string.lockdown_mac_code, code)
        }
        Sheet(context)
            .setMascot(Mascot.SETTINGS)
            .setTitle(R.string.lockdown_mac_code)
            .setView(column)
            .setNegativeButton(R.string.close, null)
            .setPositiveButton(R.string.copy) { _, _ ->
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(getString(R.string.lockdown_mac_code), link))
                context.showToast(getString(R.string.copied))
            }
            .show()
    }

    // --- What unlocking, loosening and breaks need ---

    /** A challenge in a few words: "100 taps", "Type 200 random characters", "15m wait" */
    internal fun challengeName(challenge: Challenge): String = when (challenge.type) {
        Challenge.Type.NONE -> getString(R.string.lockdown_unlock_nothing)
        Challenge.Type.HOLD -> getString(R.string.challenge_hold_n, if (challenge.amount < 60) getString(R.string.seconds_value, challenge.amount)
            else Formats.duration(challenge.amount * 1000L))
        Challenge.Type.TAPS -> resources.getQuantityString(R.plurals.challenge_taps, challenge.amount, challenge.amount)
        Challenge.Type.PHRASE -> if (challenge.amount <= 1) getString(R.string.challenge_phrase)
            else resources.getQuantityString(R.plurals.challenge_phrase_times, challenge.amount, challenge.amount)
        Challenge.Type.RANDOM -> resources.getQuantityString(R.plurals.challenge_random, challenge.amount, challenge.amount)
        Challenge.Type.PASSWORD -> getString(R.string.lockdown_password)
        Challenge.Type.WAIT -> getString(R.string.lockdown_unlock_wait, Formats.duration(challenge.amount * 60_000L))
        Challenge.Type.NEVER -> getString(R.string.challenge_never)
    }

    internal fun typeName(type: Challenge.Type) = getString(when (type) {
        Challenge.Type.NONE -> R.string.lockdown_unlock_nothing
        Challenge.Type.HOLD -> R.string.challenge_type_hold
        Challenge.Type.TAPS -> R.string.challenge_type_taps
        Challenge.Type.PHRASE -> R.string.challenge_type_phrase
        Challenge.Type.RANDOM -> R.string.challenge_type_random
        Challenge.Type.PASSWORD -> R.string.lockdown_password
        Challenge.Type.WAIT -> R.string.challenge_type_wait
        Challenge.Type.NEVER -> R.string.challenge_never
    })

    /** Very easy … Impossible */
    internal fun difficultyName(level: Int) = resources.getStringArray(R.array.challenge_difficulty).getOrElse(level) { "" }

    internal fun difficultyOf(challenge: Challenge) = challenge.difficulty(prefs.lockdownPhrase.length)

    /**
     * Picks a challenge from [types]: the type, then how much of it, each shown with how hard it is.
     * Choosing the password sets one if there isn't one. [onPicked] gets the choice.
     */
    internal fun pickChallenge(title: String, current: Challenge, types: List<Challenge.Type>, onPicked: (Challenge) -> Unit) {
        val selected = types.indexOf(current.type)
        choose(title, types.map { typeName(it) }, selected, suggested = true) { which ->
            val type = types[which]
            val amounts = Challenge.amount(type)
            if (amounts.isEmpty()) return@choose onPicked(Challenge(type))
            val start = if (type == current.type) current.amount else Challenge.defaultAmount(type)
            choose(typeName(type), amounts.map { amount ->
                val c = Challenge(type, amount)
                challengeName(c) + " · " + difficultyName(difficultyOf(c))
            }, amounts.indexOf(start), suggested = true) { onPicked(Challenge(type, amounts[it])) }
        }
    }

    /** Saves [new] as what unlocking needs, through the unlock when it's easier; a password is set first if there isn't one */
    internal fun setEndChallenge(new: Challenge) {
        val old = Lockdown.challenge(prefs)
        if (new == old) return
        val save = {
            val apply = {
                prefs.lockdownChallenge = new.encode()
                Lockdown.cancelWait(prefs)
                render()
            }
            if (new.type == Challenge.Type.PASSWORD && !prefs.isLockdownPasswordSet) gate.setNewPassword(warn = true) { apply() } else apply()
        }
        if (Challenge.loosens(old, new, prefs.lockdownPhrase.length)) gate.loosen(save) else save()
    }

    /** The phrase typed out; a shorter one loosens */
    internal fun editPhrase() {
        val context = requireContext()
        val input = EditText(context).apply {
            setText(prefs.lockdownPhrase)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 6
        }
        Sheet(context)
            .setMascot(Mascot.SETTINGS)
            .setTitle(R.string.challenge_the_phrase)
            .setView(input)
            .showKeyboard()
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                val phrase = input.text.toString().trim().replace(Regex("\\s+"), " ")
                if (phrase.length < 4) return@setPositiveButton
                val save = { prefs.lockdownPhrase = phrase; render() }
                if (phrase.length < prefs.lockdownPhrase.length) gate.loosen(save) else save()
            }
            .show()
    }

    /** Minutes as "30m", "1h", "1h 30m", or Off for 0 */
    internal fun minutesName(minutes: Int) = if (minutes <= 0) getString(R.string.off) else Formats.duration(minutes * 60_000L)
}
