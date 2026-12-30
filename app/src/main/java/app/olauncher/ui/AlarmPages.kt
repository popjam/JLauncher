package app.olauncher.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.IntentCompat
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.alarm.Alarm
import app.olauncher.alarm.AlarmActivity
import app.olauncher.alarm.AlarmCheck
import app.olauncher.alarm.AlarmFiles
import app.olauncher.alarm.AlarmLook
import app.olauncher.alarm.AlarmPhone
import app.olauncher.alarm.AlarmRunner
import app.olauncher.alarm.AlarmSaveActivity
import app.olauncher.alarm.AlarmStore
import app.olauncher.alarm.AlarmTask
import app.olauncher.alarm.AlarmTimes
import app.olauncher.alarm.AlarmWords
import app.olauncher.data.Prefs
import app.olauncher.helper.FilePicking
import app.olauncher.helper.Formats
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

internal object AlarmPages {

    const val PATH = AlarmActivity.FOLDER

    fun route(id: String, label: String = "") = NavRoute(R.id.alarmFragment, bundleOf(AlarmFragment.ID to id), label)

    fun list(context: Context) = ProjectFolders.route(context, PATH)

    fun settings(from: Fragment) = Routes.itemSettings(from, SettingsFragment.PROJECTS, PATH)

    fun time(context: Context, minute: Int): String = Formats.time(context, LocalTime.of(minute / 60, minute % 60))

    private fun short(day: DayOfWeek) = day.getDisplayName(TextStyle.SHORT, Locale.getDefault())

    fun days(context: Context, days: Set<DayOfWeek>): String = when (AlarmTimes.kind(days)) {
        AlarmTimes.Days.ONCE -> context.getString(R.string.alarm_once)
        AlarmTimes.Days.EVERY -> context.getString(R.string.lockdown_every_day)
        AlarmTimes.Days.WEEKDAYS -> context.getString(R.string.lockdown_weekdays)
        AlarmTimes.Days.WEEKENDS -> context.getString(R.string.lockdown_weekends)
        AlarmTimes.Days.SOME -> days.sorted().joinToString(" ") { short(it) }
    }

    fun under(context: Context, alarm: Alarm, now: ZonedDateTime): String {
        val days = if (AlarmTimes.skips(alarm, now)) context.getString(R.string.alarm_skips, short(DayOfWeek.from(java.time.LocalDate.ofEpochDay(alarm.skip!!)))) else days(context, alarm.days)
        return if (alarm.name.isEmpty()) days else alarm.name + ", " + days
    }

    fun next(context: Context): String? = AlarmStore.soonest(context)?.first?.let { time(context, it.minute) }

    fun homeLine(context: Context): Pair<Alarm, String>? {
        if (!AlarmStore.onHome(context)) return null
        val now = ZonedDateTime.now()
        val (alarm, at) = AlarmStore.soonest(context, now) ?: return null
        return if (AlarmTimes.shows(at, now)) alarm to time(context, alarm.minute) else null
    }

    fun openClock(from: Fragment): Boolean {
        val context = from.requireContext()
        if (AlarmRunner.run(context)?.live == true) {
            runCatching { from.startActivity(AlarmActivity.intent(context)) }
            return true
        }
        if (AlarmStore.clockOpens(context) == AlarmStore.OPENS_CLOCK) return false
        Nav.open(from, list(context))
        return true
    }
}

class AlarmListFragment : ListPageFragment() {

    override val title get() = getString(R.string.alarms)
    override val titleIcon = RowIcons.BELL
    override val settingsRoute: NavRoute? get() = AlarmPages.settings(this)

    private val list = holdList<String>()
    private val stored: () -> Unit = { if (view != null && !HoldRow.isOpen()) redrawLocks() }
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    override fun onStart() {
        super.onStart()
        AlarmStore.listen(stored)
    }

    override fun onStop() {
        AlarmStore.unlisten(stored)
        super.onStop()
    }

    override fun render() {
        val context = requireContext()
        val now = ZonedDateTime.now()
        rows.addView(quick(context, now))
        list.attach(rows, scroll)
        AlarmTimes.ordered(AlarmStore.all(context), now).forEach { alarm ->
            val row = alarmRow(context, alarm, now)
            rows.addView(row)
            val route = AlarmPages.route(alarm.id, AlarmPages.time(context, alarm.minute))
            val skips = AlarmTimes.skips(alarm, now)
            val skip = if (alarm.on && !alarm.once) HoldList.Action(getString(if (skips) R.string.alarm_unskip else R.string.alarm_skip)) {
                kept(alarm.id, AlarmStore.change(context, alarm.id) { if (skips) it.copy(skip = null) else AlarmTimes.skipNext(it, ZonedDateTime.now()) })
            } else null
            list.item(row, alarm.id, label = AlarmPages.time(context, alarm.minute), selectable = false, open = route, onTap = { Nav.open(this, route) },
                actions = listOfNotNull(skip, HoldList.Action(getString(R.string.action_delete)) { delete(alarm) }))
        }
    }

    private fun kept(id: String, done: Boolean) {
        if (!done) refused(id)
        rebuild()
    }

    private fun refused(id: String) {
        val context = context ?: return
        AlarmStore.lockedUntil(context, id)?.let { return RowGate.showBlock(context, it) }
        AlarmStore.refusal(context, id)?.let { context.showToast(it) }
    }

    private fun delete(alarm: Alarm) {
        if (AlarmStore.refusal(requireContext(), alarm.id) != null) return refused(alarm.id)
        deleteWithUndo(getString(R.string.same_deleted, AlarmPages.time(requireContext(), alarm.minute)), listOf(UndoDelete.step("alarm.delete", "alarm" to alarm.id))) { rebuild() }
    }

    private fun set(minute: Int) {
        val context = requireContext()
        val added = AlarmStore.add(context, minute)
        AlarmStore.use(context, minute)
        rebuild()
        val at = AlarmTimes.next(added.alarm, ZonedDateTime.now()) ?: return
        val app = context.applicationContext
        undoBar(getString(R.string.alarm_in, Formats.duration(at.toInstant().toEpochMilli() - System.currentTimeMillis() + 59_999))) {
            if (AlarmStore.undo(app, added)) AlarmStore.use(app, minute, -1)
            if (isAdded && view != null) rebuild()
        }
        val wanted = AlarmPages.permissions(context, added.alarm.tasks)
        if (wanted.isNotEmpty()) {
            FilePicking.active = true
            ask.launch(wanted.toTypedArray())
        }
    }

    private fun quick(context: Context, now: ZonedDateTime) = LinearLayout(context).apply {
        setPadding(18.dpToPx(), 0, 18.dpToPx(), 10.dpToPx())
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val accent = Style.accent(ColorUtils.calculateLuminance(ink) > 0.5)
        fun pill(words: String, said: String, filled: Boolean, share: Float, onTap: () -> Unit) = addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = words
            contentDescription = said
            textSize = Style.TEXT_BODY
            gravity = Gravity.CENTER
            isSingleLine = true
            setTextColor(if (filled) ColorUtils.setAlphaComponent(context.getColorFromAttr(R.attr.primaryShadeDarkColor), 255) else ink)
            background = GradientDrawable().apply {
                cornerRadius = 100.dpToPx().toFloat()
                if (filled) setColor(accent) else setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, 120))
            }
            setOnClickListener { onTap() }
        }, LinearLayout.LayoutParams(0, 44.dpToPx(), share).apply { marginStart = 3.dpToPx(); marginEnd = 3.dpToPx() })
        AlarmTimes.quick(AlarmStore.used(context)).forEach { minute ->
            val full = AlarmPages.time(context, minute)
            pill(clock(context, minute), full, false, 1.15f) { set(minute) }
        }
        val hours = AlarmStore.number(context, AlarmStore.IN_HOURS)
        pill(getString(R.string.alarm_hours, hours), getString(R.string.alarm_in, getString(R.string.alarm_hours, hours)), false, 0.9f) {
            set(AlarmTimes.inHours(AlarmStore.number(context, AlarmStore.IN_HOURS), ZonedDateTime.now()))
        }
        pill("+", getString(R.string.add), true, 0.75f) {
            val start = AlarmStore.soonest(context, now)?.first?.minute ?: AlarmTimes.QUICK.first()
            Sheet.pickTime(context, getString(R.string.alarm), start) { if (isAdded) set(it) }
        }
    }

    private fun clock(context: Context, minute: Int) =
        if (android.text.format.DateFormat.is24HourFormat(context)) "%02d:%02d".format(minute / 60, minute % 60)
        else "%d:%02d".format((minute / 60 + 11) % 12 + 1, minute % 60)

    private fun alarmRow(context: Context, alarm: Alarm, now: ZonedDateTime): View {
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val seen = if (alarm.on) ink else ColorUtils.setAlphaComponent(ink, 110)
        val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(StatListFragment.ROW_SIDE_DP.dpToPx(), StatListFragment.ROW_PAD_DP.dpToPx(), 16.dpToPx(), StatListFragment.ROW_PAD_DP.dpToPx())
            setBackgroundResource(ripple)
            addView(View(context).apply { background = StatIcons.drawable(RowIcons.BELL, seen, StatListFragment.ROW_ICON_DP.dpToPx()) },
                LinearLayout.LayoutParams(StatListFragment.ROW_ICON_DP.dpToPx(), StatListFragment.ROW_ICON_DP.dpToPx()).apply { marginEnd = StatListFragment.ROW_GAP_DP.dpToPx() })
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = AlarmPages.time(context, alarm.minute)
                textSize = Style.TEXT_TITLE
                isSingleLine = true
                setTextColor(seen)
            })
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = AlarmPages.under(context, alarm, now)
                textSize = Style.TEXT_SMALL
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(if (AlarmTimes.skips(alarm, now)) Style.WARNING else ColorUtils.setAlphaComponent(ink, if (alarm.on) 150 else 100))
                setPadding(10.dpToPx(), 0, 8.dpToPx(), 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(switch(context, alarm, ink))
        }
    }

    private fun switch(context: Context, alarm: Alarm, ink: Int) = SwitchCompat(context).apply {
        isChecked = alarm.on
        minHeight = 48.dpToPx()
        minWidth = 52.dpToPx()
        contentDescription = AlarmPages.time(context, alarm.minute)
        val accent = Style.accent(ColorUtils.calculateLuminance(ink) > 0.5)
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = ColorStateList(states, intArrayOf(accent, ColorUtils.blendARGB(ink, android.graphics.Color.GRAY, 0.5f)))
        trackTintList = ColorStateList(states, intArrayOf(ColorUtils.setAlphaComponent(accent, 110), ColorUtils.setAlphaComponent(ink, 60)))
        setOnClickListener {
            val on = isChecked
            if (AlarmStore.turn(context, alarm.id, on)) {
                if (on) AlarmStore.get(context, alarm.id)?.let { a -> AlarmTimes.next(a, ZonedDateTime.now()) }?.let { at ->
                    context.showToast(getString(R.string.alarm_in, Formats.duration(at.toInstant().toEpochMilli() - System.currentTimeMillis() + 59_999)))
                }
            } else {
                isChecked = !on
                refused(alarm.id)
            }
        }
    }
}

internal fun AlarmPages.permissions(context: Context, tasks: List<AlarmTask>): List<String> =
    (tasks.mapNotNull { AlarmPhone.permission(it) } + listOfNotNull(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null))
        .distinct().filter { !AlarmPhone.allowed(context, it) }

class AlarmPagerFragment : DetailPagerFragment() {
    override val listId = "alarms"
    override fun newPage(): Fragment = AlarmFragment()
    override fun args(key: String) = bundleOf(AlarmFragment.ID to key)
    override fun keyOf(args: Bundle) = args.getString(AlarmFragment.ID).orEmpty()
    override fun listKeys(context: Context) = AlarmTimes.ordered(AlarmStore.all(context), ZonedDateTime.now()).map { it.id }
}

class AlarmFragment : SettingsBaseFragment() {

    private val alarmId get() = arguments?.getString(ID).orEmpty()

    override fun title(): String = context?.let { c -> AlarmStore.get(c, alarmId)?.let { AlarmPages.time(c, it.minute) } } ?: getString(R.string.alarm)
    override fun icon(): String = RowIcons.BELL
    override val parentRoute: NavRoute? get() = context?.let { AlarmPages.list(it) }
    override val settingsRoute: NavRoute? get() = AlarmPages.settings(this)

    private var asking: AlarmTask? = null

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val task = asking
        asking = null
        if (task != null && AlarmPhone.works(requireContext(), task)) save(task)
        else if (task != null) requireContext().showToast(getString(R.string.alarm_camera_needed))
    }

    private val ringtone = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data ?: return@registerForActivityResult
        if (result.resultCode != android.app.Activity.RESULT_OK) return@registerForActivityResult
        val uri = IntentCompat.getParcelableExtra(data, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        val name = uri?.let { runCatching { RingtoneManager.getRingtone(context, it)?.getTitle(context) }.getOrNull() }
        edit { it.copy(sound = uri?.toString(), soundName = name) }
    }

    private val file = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val app = context?.applicationContext ?: return@registerForActivityResult
        if (uri == null) return@registerForActivityResult
        val id = alarmId
        Thread {
            val kept = AlarmFiles.copy(app, uri)
            val name = ownName(app, uri)
            main.post {
                if (kept == null) app.showToast(app.getString(R.string.alarm_sound_failed))
                else AlarmStore.change(app, id) { it.copy(sound = kept, soundName = name) }
                AlarmFiles.tidy(app)
                render()
            }
        }.start()
    }

    private fun ownName(app: Context, uri: Uri): String = runCatching {
        app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0).substringBeforeLast('.') else null }
    }.getOrNull() ?: app.getString(R.string.alarm_sound_own)

    private fun edit(by: (Alarm) -> Alarm) {
        val context = context ?: return
        if (!AlarmStore.change(context, alarmId, by)) refused()
        render()
    }

    private fun refused() {
        val context = context ?: return
        AlarmStore.lockedUntil(context, alarmId)?.let { return RowGate.showBlock(context, it) }
        AlarmStore.refusal(context, alarmId)?.let { context.showToast(it) }
    }

    private fun save(task: AlarmTask) {
        val context = requireContext()
        if (AlarmStore.refusal(context, alarmId) != null) return refused()
        val wanted = listOfNotNull(AlarmPhone.permission(task)).filter { !AlarmPhone.allowed(context, it) }
        FilePicking.active = true
        if (wanted.isNotEmpty()) {
            asking = task
            ask.launch(wanted.toTypedArray())
        } else startActivity(AlarmSaveActivity.intent(context, alarmId, task))
    }

    override fun build() {
        val context = requireContext()
        val alarm = AlarmStore.get(context, alarmId) ?: run {
            view?.post { if (isAdded && isResumed) findNavController().popBackStack() }
            return
        }
        val items = mutableListOf<SettingItem?>()
        items += switch("alarm.on", getString(R.string.on), R.string.info_alarm_on, alarm.on) { on ->
            if (!AlarmStore.turn(context, alarmId, on)) refused()
            render()
        }
        items += row("alarm.time", getString(R.string.alarm_time), R.string.info_alarm_time, AlarmPages.time(context, alarm.minute)) {
            Sheet.pickTime(context, getString(R.string.alarm_time), alarm.minute) { m -> edit { AlarmTimes.timed(it, m, it.days, ZonedDateTime.now()) } }
        }
        items += row("alarm.days", getString(R.string.days), R.string.info_alarm_days, AlarmPages.days(context, alarm.days)) { pickDays(alarm) }
        items += row("alarm.tasks", getString(R.string.alarm_tasks), R.string.info_alarm_tasks,
            if (alarm.surprise) getString(R.string.alarm_surprise) else alarm.tasks.joinToString { AlarmPages.word(context, it) }) { pickTasks(alarm) }
        alarm.tasks.forEach { items += taskRows(alarm, it) }
        items += numbered(row("alarm.snoozes", getString(R.string.alarm_snoozes), R.string.info_alarm_snoozes, alarm.snoozes.toString()), alarm.snoozes, Alarm.SNOOZES.first, Alarm.SNOOZES.last) { n -> edit { it.copy(snoozes = n) } }
        if (alarm.snoozes > 0) items += numbered(row("alarm.snoozeMinutes", getString(R.string.alarm_snooze_minutes), R.string.info_alarm_snooze_minutes, alarm.snoozeMinutes.toString(), level = 1),
            alarm.snoozeMinutes, Alarm.SNOOZE_MINUTES.first, Alarm.SNOOZE_MINUTES.last) { n -> edit { it.copy(snoozeMinutes = n) } }
        items += switch("alarm.check", getString(R.string.alarm_check), R.string.info_alarm_check, alarm.check != AlarmCheck.OFF) { on ->
            edit { it.copy(check = if (on) AlarmCheck.TAP else AlarmCheck.OFF) }
        }
        if (alarm.check != AlarmCheck.OFF) items += cycle("alarm.checkBy", getString(R.string.alarm_check_by), R.string.info_alarm_check_by, AlarmPages.CHECKS.map { getString(it.second) },
            AlarmPages.CHECKS.indexOfFirst { it.first == alarm.check }, level = 1) { i -> edit { it.copy(check = AlarmPages.CHECKS[i].first) } }
        items += row("alarm.sound", getString(R.string.alarm_sound), R.string.info_alarm_sound, alarm.soundName ?: getString(R.string.alarm_sound_default)) { pickSound(alarm) }
        items += row("alarm.volume", getString(R.string.alarm_volume), R.string.info_alarm_volume,
            control = Control.Slider(alarm.volume, Alarm.VOLUME.first, Alarm.VOLUME.last, 5, { "$it%" }) { v -> edit { it.copy(volume = v) } })
        items += switch("alarm.louder", getString(R.string.alarm_louder), R.string.info_alarm_louder, alarm.louder) { on -> edit { it.copy(louder = on) } }
        items += switch("alarm.vibrate", getString(R.string.alarm_vibrate), R.string.info_alarm_vibrate, alarm.vibrate) { on -> edit { it.copy(vibrate = on) } }
        items += picked(row("alarm.look", getString(R.string.alarm_look), R.string.info_alarm_look, getString(AlarmPages.LOOKS.first { it.first == alarm.look }.second)),
            AlarmPages.LOOKS.map { getString(it.second) }, AlarmPages.LOOKS.indexOfFirst { it.first == alarm.look }) { i -> edit { it.copy(look = AlarmPages.LOOKS[i].first) } }
        val app = context.applicationContext
        val id = alarmId
        items += textRow(TextRow("alarm.name", getString(R.string.alarm_name), alarm.name, icon = SettingsIcons.NOTES, hint = getString(R.string.alarm_name), maxLength = Alarm.NAME_MOST) { text ->
            if (!AlarmStore.change(app, id) { it.copy(name = text.trim()) }) refused()
        })
        items += row("alarm.delete", getString(R.string.action_delete), R.string.info_alarm_delete, danger = true) {
            if (AlarmStore.refusal(context, alarmId) != null) refused()
            else deleteWithUndo(getString(R.string.same_deleted, AlarmPages.time(context, alarm.minute)), listOf(UndoDelete.step("alarm.delete", "alarm" to alarmId))) {
                if (isAdded && AlarmStore.get(app, id) == null) findNavController().popBackStack()
            }
        }
        present(Rows(items))
    }

    private fun taskRows(alarm: Alarm, task: AlarmTask): List<SettingItem?> {
        fun number(key: String, title: Int, now: Int, range: IntRange, set: (Alarm, Int) -> Alarm) =
            numbered(row("alarm.$key", getString(title), R.string.info_alarm_amount, now.toString(), level = 1), now, range.first, range.last) { n -> edit { set(it, n) } }
        fun saved(key: String, title: Int, has: Boolean) = row("alarm.$key", getString(title), R.string.info_alarm_saved,
            getString(if (has) R.string.alarm_saved else R.string.lockdown_none), level = 1) { save(task) }.copy(valueColor = if (has) null else Style.WARNING)
        return when (task) {
            AlarmTask.STEPS -> listOf(number("steps", R.string.alarm_steps_row, alarm.steps, Alarm.STEPS) { a, n -> a.copy(steps = n) })
            AlarmTask.SHAKE -> listOf(number("shakes", R.string.alarm_shakes_row, alarm.shakes, Alarm.SHAKES) { a, n -> a.copy(shakes = n) })
            AlarmTask.SUMS -> listOf(number("sums", R.string.alarm_sums_row, alarm.sums, Alarm.SUMS) { a, n -> a.copy(sums = n) },
                segment("alarm.hard", getString(R.string.alarm_hard), R.string.info_alarm_hard, AlarmPages.HARD.map { getString(it) }, alarm.hard, level = 1) { i -> edit { it.copy(hard = i) } })
            AlarmTask.SCAN -> listOf(saved("code", R.string.alarm_code_row, alarm.code != null))
            AlarmTask.PHOTO -> listOf(saved("photo", R.string.alarm_photo_row, alarm.photo != null))
            AlarmTask.TAG -> listOf(saved("tag", R.string.alarm_tag_row, alarm.tag != null))
            AlarmTask.TYPE -> emptyList()
        }
    }

    private fun pickDays(alarm: Alarm) {
        val days = DayOfWeek.entries
        val ticked = BooleanArray(days.size) { days[it] in alarm.days }
        Sheet(requireContext()).setMascot(Mascot.SETTINGS).setTitle(R.string.days)
            .setMultiChoiceItems(days.map { it.getDisplayName(TextStyle.FULL, Locale.getDefault()) }.toTypedArray(), ticked) { _, i, on -> ticked[i] = on }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.okay) { _, _ -> edit { AlarmTimes.timed(it, it.minute, days.filterIndexed { i, _ -> ticked[i] }.toSet(), ZonedDateTime.now()) } }
            .show()
    }

    private fun pickTasks(alarm: Alarm) {
        val context = requireContext()
        val all = AlarmTask.entries.filter { it in alarm.tasks || AlarmPhone.has(context, it) }
        val ticked = BooleanArray(all.size + 1) { i -> if (i < all.size) all[i] in alarm.tasks else alarm.surprise }
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.alarm_tasks)
            .setMultiChoiceItems((all.map { AlarmWords.name(context, it) } + getString(R.string.alarm_surprise_row)).toTypedArray(), ticked) { _, i, on -> ticked[i] = on }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.okay) { _, _ ->
                val now = all.filterIndexed { i, _ -> ticked[i] }
                val tasks = alarm.tasks.filter { it in now } + now.filter { it !in alarm.tasks }
                edit { it.copy(tasks = tasks.ifEmpty { listOf(AlarmTask.STEPS) }, surprise = ticked.last() && tasks.size > 1) }
                val wanted = AlarmPages.permissions(context, tasks)
                if (wanted.isNotEmpty() && isAdded) {
                    FilePicking.active = true
                    ask.launch(wanted.toTypedArray())
                }
            }.show()
    }

    private fun pickSound(alarm: Alarm) {
        val context = requireContext()
        if (AlarmStore.refusal(context, alarmId) != null) return refused()
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.alarm_sound)
            .setItems(arrayOf(getString(R.string.alarm_sound_default), getString(R.string.alarm_sound_phone), getString(R.string.alarm_sound_own))) { _, i ->
                when (i) {
                    0 -> edit { it.copy(sound = null, soundName = null) }
                    1 -> runCatching {
                        FilePicking.active = true
                        ringtone.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, alarm.sound?.takeIf { !it.startsWith(AlarmFiles.OWN) }?.let(Uri::parse)))
                    }.onFailure { FilePicking.active = false }
                    else -> runCatching {
                        FilePicking.active = true
                        file.launch("audio/*")
                    }.onFailure { FilePicking.active = false }
                }
            }.setNegativeButton(R.string.cancel, null).show()
    }

    companion object {
        const val ID = "alarmId"
    }
}

internal val AlarmPages.CHECKS get() = listOf(AlarmCheck.TAP to R.string.alarm_check_tap, AlarmCheck.STEPS to R.string.alarm_check_steps, AlarmCheck.STILL to R.string.alarm_check_still)

internal val AlarmPages.LOOKS get() = listOf(AlarmLook.CHARACTER to R.string.alarm_look_character, AlarmLook.PLAIN to R.string.alarm_look_plain, AlarmLook.SUNRISE to R.string.alarm_look_sunrise,
    AlarmLook.RED to R.string.alarm_look_red, AlarmLook.CHECKLIST to R.string.alarm_look_checklist)

internal val AlarmPages.HARD get() = listOf(R.string.alarm_easy, R.string.alarm_medium, R.string.alarm_difficult)

internal fun AlarmPages.word(context: Context, task: AlarmTask): String = context.getString(when (task) {
    AlarmTask.SCAN -> R.string.alarm_word_scan
    AlarmTask.PHOTO -> R.string.alarm_word_photo
    AlarmTask.SUMS -> R.string.alarm_sums_row
    AlarmTask.STEPS -> R.string.alarm_steps_row
    AlarmTask.SHAKE -> R.string.alarm_word_shake
    AlarmTask.TYPE -> R.string.alarm_word_type
    AlarmTask.TAG -> R.string.alarm_word_tag
})
