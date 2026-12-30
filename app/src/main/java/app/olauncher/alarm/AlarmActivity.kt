package app.olauncher.alarm

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.format.DateFormat
import android.view.ActionMode
import android.view.Gravity
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import app.olauncher.MainActivity
import app.olauncher.R
import app.olauncher.alarm.AlarmRun.Phase
import app.olauncher.helper.Formats
import app.olauncher.helper.OwnIntents
import app.olauncher.helper.dpToPx
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Push
import app.olauncher.ui.AvatarNow
import app.olauncher.ui.ProjectFolders
import app.olauncher.ui.RowIcons
import app.olauncher.ui.StatIcons
import app.olauncher.ui.Style
import app.olauncher.ui.t3ui.AssistantDrawingView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AlarmActivity : AppCompatActivity() {

    private val main = Handler(Looper.getMainLooper())
    private var drawn: Any? = null
    private var refreshed: (AlarmRun) -> Unit = {}
    private var clock: TextView? = null
    private var camera: AlarmCamera? = null
    private var tag = false
    private var sum: AlarmTasks.Sum? = null
    private var misses = 0
    private var missesFor = -1

    private val changed: () -> Unit = { draw() }
    private val beat = object : Runnable {
        override fun run() {
            draw()
            main.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (listAsked(intent)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars())
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (AlarmRunner.run(this@AlarmActivity)?.phase !in LOUD) finish()
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        listAsked(intent)
    }

    private fun listAsked(intent: Intent?): Boolean {
        if (intent?.getBooleanExtra(LIST, false) != true) return false
        val route = runCatching { ProjectFolders.route(this, FOLDER) }.getOrNull()
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (route != null) OwnIntents.marked(this, open.putExtra(T3Push.EXTRA_OPEN, true).putExtra(T3Push.EXTRA_PAGE, route.destination).putExtra(T3Push.EXTRA_PAGE_ARGS, route.args))
        runCatching { startActivity(open) }
        finish()
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) true
        else super.dispatchKeyEvent(event)

    override fun onResume() {
        super.onResume()
        AlarmStore.listen(changed)
        inFront = true
        AlarmHold.back()
        AlarmStore.tell()
        drawn = null
        beat.run()
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        inFront = isTopResumedActivity
        if (!isTopResumedActivity) AlarmStore.tell()
    }

    override fun onPause() {
        AlarmStore.unlisten(changed)
        inFront = false
        AlarmStore.tell()
        main.removeCallbacks(beat)
        leave()
        super.onPause()
    }

    private fun leave() {
        camera?.stop()
        camera = null
        if (tag) runCatching { NfcAdapter.getDefaultAdapter(this)?.disableReaderMode(this) }
        tag = false
    }

    private fun draw() {
        if (isFinishing) return
        val run = AlarmRunner.run(this) ?: return finish()
        clock?.text = time()
        val key = listOf(run.phase, run.up, run.done, run.task, run.fallback, run.snoozed, run.tasks, run.phase == Phase.WATCHING && close(run))
        if (key != drawn) {
            val first = drawn == null
            drawn = key
            leave()
            refreshed = {}
            clock = null
            when (run.phase) {
                Phase.RINGING -> if (run.up) task(run) else ringing(run)
                Phase.SNOOZED -> if (first) waiting(run, StatIcons.SLEEP) else return leaveScreen(run)
                Phase.WAITING -> if (first) waiting(run, RowIcons.EYE) else return leaveScreen(run)
                Phase.ASKING -> asking(run)
                Phase.WALKING -> walking(run)
                Phase.WATCHING -> watching(run)
                else -> return finish()
            }
        }
        refreshed(run)
    }

    private fun leaveScreen(run: AlarmRun) {
        showToast(AlarmNotices.words(this, run))
        finish()
    }

    private fun close(run: AlarmRun) = run.stillLeft(AlarmStore.now()) <= WARN_MS

    private fun time() = SimpleDateFormat(if (DateFormat.is24HourFormat(this)) "H:mm" else "h:mm", Locale.getDefault()).format(Date())

    private fun date() = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date())

    private fun AlarmKit.time(size: Float) = text(time(), size, thin = true, lines = 1).also { clock = it }

    private fun change(by: (AlarmRun) -> AlarmRun) = AlarmRunner.change(this, by)

    private fun ringing(run: AlarmRun) {
        val look = run.alarm.look
        val kit = when (look) {
            AlarmLook.SUNRISE -> AlarmKit(this, ink = SUN_INK, paper = SUN_TOP, accent = SUN_INK, onAccent = SUN_LIGHT)
            AlarmLook.RED -> AlarmKit(this, paper = RED, accent = Color.WHITE, onAccent = Style.INK_ON_LIGHT)
            else -> AlarmKit(this)
        }
        with(kit) {
            val under = text(run.alarm.name.ifEmpty { date() }, Style.TEXT_BODY, faint(180), lines = 2)
            val jobs = text(AlarmWords.list(context, run), Style.TEXT_BODY, faint(190), lines = 3)
            val middle = when (look) {
                AlarmLook.CHARACTER -> column(character(), time(64f).gap(14), jobs.gap(8))
                AlarmLook.PLAIN -> column(time(84f), under.gap(6), jobRows(run, boxes = false).gap(36))
                AlarmLook.SUNRISE -> column(time(80f), under.gap(4), icon(StatIcons.SUN, SUN_LIGHT, 110).gap(18), jobs.gap(18))
                AlarmLook.RED -> column(icon(RowIcons.BELL, Color.WHITE, 110), time(76f).gap(18), text(getString(R.string.alarm_get_up_loud), 34f, bold = true, lines = 1).gap(10))
                AlarmLook.CHECKLIST -> column(time(56f), jobRows(run, boxes = true).gap(28))
            }
            val left = run.snoozesLeft
            val first = if (look == AlarmLook.RED || look == AlarmLook.CHECKLIST) AlarmWords.name(context, run.task ?: AlarmTask.STEPS) else getString(R.string.alarm_get_up)
            val bottom = column(button(first, true) { change { it.getUp(AlarmStore.now()) } })
            if (left > 0) bottom.addView(button(getString(R.string.alarm_snooze_left, run.alarm.snoozeMinutes, left), false) { change { it.snooze(AlarmStore.now()) } })
            val sky = if (look == AlarmLook.SUNRISE) GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(SUN_TOP, SUN_LOW)) else null
            setContentView(page(middle, bottom, sky))
        }
    }

    private fun AlarmKit.character(): View {
        val portrait = runCatching { AvatarNow.awake(context) ?: AvatarNow.onHome(context) }.getOrNull()
        if (portrait == null) return icon(RowIcons.BELL, Style.WARNING, 120)
        return AssistantDrawingView(context, ink).apply {
            show(app.olauncher.t3.AssistantFace.DEFAULT, 0, "off", null, portrait)
            layoutParams = LinearLayout.LayoutParams(192.dpToPx(), 192.dpToPx())
        }
    }

    private fun AlarmKit.jobRows(run: AlarmRun, boxes: Boolean) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        fun line(icon: View, words: String, color: Int) = addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(8.dpToPx(), 11.dpToPx(), 8.dpToPx(), 11.dpToPx())
            addView(icon)
            addView(text(words, 17f, color, lines = 2).apply { gravity = Gravity.START; setPadding(14.dpToPx(), 0, 0, 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
        fun box(color: Int) = View(context).apply {
            background = GradientDrawable().apply { setStroke(2.dpToPx(), color) }
            layoutParams = LinearLayout.LayoutParams(22.dpToPx(), 22.dpToPx())
        }
        run.tasks.forEachIndexed { i, t ->
            val color = if (i == run.done) accent else ink
            line(if (boxes) box(color) else icon(AlarmWords.icon(t), color, 22), AlarmWords.amount(context, run, i), color)
        }
        if (boxes && run.alarm.check != AlarmCheck.OFF) line(box(faint(110)), getString(R.string.alarm_check_after), faint(110))
    }

    private fun task(run: AlarmRun) {
        val task = run.task ?: return
        if (missesFor != run.done) {
            missesFor = run.done
            misses = 0
            sum = null
        }
        with(AlarmKit(this)) {
            val part = if (run.tasks.size > 1) text(getString(R.string.alarm_task_nth, run.done + 1, run.tasks.size), Style.TEXT_BODY, faint(160)) else null
            val middle = when (task) {
                AlarmTask.STEPS -> counting(run, StatIcons.STEPS, Style.ACCENT_ON_DARK, getString(R.string.alarm_walk))
                AlarmTask.SHAKE -> counting(run, StatIcons.PHONE_SMALL, Style.WARNING, getString(R.string.alarm_task_shake))
                AlarmTask.SUMS -> sums()
                AlarmTask.TYPE -> typing()
                AlarmTask.SCAN -> scanning(run)
                AlarmTask.PHOTO -> photo(run)
                AlarmTask.TAG -> touching(run)
            }
            part?.let { middle.addView(it.gap(16)) }
            setContentView(page(middle, null))
        }
    }

    private fun AlarmKit.counting(run: AlarmRun, grid: String, color: Int, word: String): LinearLayout {
        val count = text("", 34f, bold = true, lines = 1)
        val bar = bar(color)
        val goal = AlarmGoal.of(run)
        refreshed = {
            count.text = getString(R.string.alarm_part, it.progress, goal)
            bar.share = it.progress.toFloat() / goal
        }
        return column(time(56f), icon(grid, color, 88).gap(18), count.gap(20), bar, text(word, Style.TEXT_TITLE, faint(170)).gap(18))
    }

    private fun AlarmKit.sums(): LinearLayout {
        val nth = text("", Style.TEXT_BODY, faint(160))
        val ask = text("", 32f, bold = true, lines = 1)
        val answer = text("", 28f, lines = 1).apply { minWidth = 130.dpToPx(); minHeight = 44.dpToPx() }
        var typed = ""
        fun show() {
            val run = AlarmRunner.run(context) ?: return
            val now = sum ?: AlarmTasks.sum(run.alarm.hard).also { sum = it }
            nth.text = getString(R.string.alarm_part, run.progress + 1, run.alarm.sums)
            ask.text = now.text
            answer.text = typed.ifEmpty { " " }
        }
        show()
        val keys = keypad { key ->
            when (key) {
                "⌫" -> typed = typed.dropLast(1)
                "✓" -> {
                    val right = typed.toIntOrNull() == sum?.answer
                    if (typed.isNotEmpty()) sum = null
                    typed = ""
                    if (right) change { if (it.progress + 1 >= it.alarm.sums) it.taskDone(AlarmStore.now()) else it.progressed(it.progress + 1) }
                    answer.setTextColor(ink)
                }
                else -> if (typed.length < 5) typed += key
            }
            show()
        }
        return column(time(44f), nth.gap(4), ask.gap(8), answer.gap(6), line(130), keys.gap(10))
    }

    private fun AlarmKit.line(dp: Int) = View(context).apply {
        setBackgroundColor(accent)
        layoutParams = LinearLayout.LayoutParams(dp.dpToPx(), 2.dpToPx())
    }

    private fun AlarmKit.typing(): LinearLayout {
        val all = resources.getStringArray(R.array.alarm_sentences)
        val sentence = all[(System.currentTimeMillis() / 86_400_000L % all.size).toInt()]
        val box = EditText(context, null, 0, R.style.TextSmall).apply {
            textSize = 18f
            setTextColor(ink)
            background = null
            isLongClickable = false
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 3
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            contentDescription = getString(R.string.alarm_task_type)
            val none = object : ActionMode.Callback {
                override fun onCreateActionMode(mode: ActionMode, menu: Menu) = false
                override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
                override fun onActionItemClicked(mode: ActionMode, item: MenuItem) = false
                override fun onDestroyActionMode(mode: ActionMode) = Unit
            }
            customSelectionActionModeCallback = none
            customInsertionActionModeCallback = none
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        var last = ""
        box.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val now = s?.toString().orEmpty()
                if (AlarmTasks.pasted(last, now)) {
                    box.setText(last)
                    box.setSelection(last.length)
                    return
                }
                last = now
                if (AlarmTasks.typed(sentence, now)) {
                    getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(box.windowToken, 0)
                    change { it.taskDone(AlarmStore.now()) }
                }
            }
        })
        box.postDelayed({
            box.requestFocus()
            getSystemService(InputMethodManager::class.java).showSoftInput(box, 0)
        }, 300)
        val under = line(0).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2.dpToPx()) }
        return column(time(44f), text(sentence, Style.TEXT_TITLE, bold = true, lines = 5).gap(16), box.gap(14).apply { layoutParams.width = ViewGroup.LayoutParams.MATCH_PARENT }, under)
    }

    private fun failedTo(from: AlarmTask) = change { it.replaced(from, AlarmTask.STEPS).copy(fallback = false) }

    private fun AlarmKit.scanning(run: AlarmRun): LinearLayout {
        val wrong = text("", Style.TEXT_BODY, Style.DANGER)
        val view = AlarmCamera(context, { frame ->
            val code = CodeReader.read(frame)
            if (code != null) main.post {
                if (code == run.alarm.code) change { if (it.task == AlarmTask.SCAN) it.taskDone(AlarmStore.now()) else it }
                else wrong.text = getString(R.string.alarm_wrong_code)
            }
        }) { failedTo(AlarmTask.SCAN) }
        camera = view
        return column(time(48f), text(getString(R.string.alarm_scan_yours), Style.TEXT_TITLE, bold = true).gap(10), framed(view, 220, accent).gap(16), wrong.gap(12))
    }

    private fun AlarmKit.photo(run: AlarmRun): LinearLayout {
        val saved = PhotoMatch.unpack(run.alarm.photo) ?: IntArray(PhotoMatch.SIDE * PhotoMatch.SIDE)
        val note = text(if (misses > 0) getString(R.string.alarm_photo_miss, misses, AlarmTasks.PHOTO_TRIES) else "", Style.TEXT_BODY, Style.DANGER)
        var frame: GrayFrame? = null
        var busy = false
        val view = AlarmCamera(context, { frame = it }) { failedTo(AlarmTask.PHOTO) }
        camera = view
        val shot = shutter {
            val now = frame
            if (busy || now == null) return@shutter
            busy = true
            Thread {
                val seen = PhotoMatch.shades(now.pixels, now.width, now.height)
                val plain = PhotoMatch.plain(seen)
                val same = !plain && PhotoMatch.same(saved, seen)
                main.post {
                    busy = false
                    when {
                        same -> change { if (it.task == AlarmTask.PHOTO) it.taskDone(AlarmStore.now()) else it }
                        plain -> note.text = getString(R.string.alarm_photo_plain)
                        ++misses >= AlarmTasks.PHOTO_TRIES -> change { it.replaced(AlarmTask.PHOTO, AlarmTask.STEPS) }
                        else -> note.text = getString(R.string.alarm_photo_miss, misses, AlarmTasks.PHOTO_TRIES)
                    }
                }
            }.start()
        }
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            addView(picture(saved, 64))
            addView(shot, LinearLayout.LayoutParams(56.dpToPx(), 56.dpToPx()).apply { marginStart = 24.dpToPx(); marginEnd = 88.dpToPx() })
        }
        return column(time(44f), text(getString(R.string.alarm_photo_yours), Style.TEXT_TITLE, bold = true).gap(8), framed(view, 210, accent).gap(12), row.gap(14), note.gap(8))
    }

    private fun AlarmKit.touching(run: AlarmRun): LinearLayout {
        val nfc = NfcAdapter.getDefaultAdapter(context)
        val words = text("", Style.TEXT_TITLE, bold = true)
        val button = button("", false) {
            if (nfc?.isEnabled == false) {
                AlarmHold.allow(AlarmHold.Errand.NFC)
                runCatching { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }.onFailure { AlarmHold.back() }
            } else {
                AlarmHold.allow(AlarmHold.Errand.UNLOCK)
                getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this@AlarmActivity, null)
            }
        }
        var wrong = false
        fun read() {
            if (tag || nfc == null) return
            tag = true
            nfc.enableReaderMode(this@AlarmActivity, { t: Tag ->
                val id = AlarmTags.word(t.id)
                main.post {
                    if (id == run.alarm.tag) change { if (it.task == AlarmTask.TAG) it.taskDone(AlarmStore.now()) else it } else wrong = true
                }
            }, AlarmTags.FLAGS, null)
        }
        refreshed = {
            val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
            val off = nfc?.isEnabled == false
            button.visibility = if (off || locked) View.VISIBLE else View.GONE
            button.text = getString(if (off) R.string.alarm_nfc_on else R.string.alarm_unlock)
            words.text = getString(if (wrong) R.string.alarm_wrong_tag else R.string.alarm_touch_yours)
            if (!off && !locked) read()
        }
        return column(time(56f), icon(RowIcons.WIFI, Style.LOCKDOWN_ON_DARK, 96).gap(22), words.gap(20), button)
    }

    private fun waiting(run: AlarmRun, grid: String) = with(AlarmKit(this)) {
        val bottom = if (run.phase == Phase.SNOOZED) button(getString(R.string.alarm_get_up), true) { change { it.getUp(AlarmStore.now()) } } else null
        setContentView(page(column(time(72f), icon(grid, Style.WARNING, 88).gap(20), text(AlarmNotices.words(context, run), Style.TEXT_TITLE, bold = true).gap(18)), bottom))
    }

    private fun asking(run: AlarmRun) = with(AlarmKit(this)) {
        val bar = bar(Style.WARNING)
        val left = text("", Style.TEXT_BODY, Style.WARNING)
        refreshed = {
            val ms = (it.until - AlarmStore.now()).coerceAtLeast(0)
            bar.share = ms.toFloat() / it.rules.answerMs
            left.text = getString(R.string.alarm_seconds, (ms + 999) / 1000)
        }
        setContentView(page(column(time(80f), text(getString(R.string.alarm_are_you_up), 28f, bold = true).gap(10), bar, left.gap(12)),
            button(getString(R.string.alarm_im_up), true) { change { it.answered(AlarmStore.now()) } }))
    }

    private fun walking(run: AlarmRun) = with(AlarmKit(this)) {
        val bar = bar()
        val count = text("", Style.TEXT_BODY, faint(170))
        refreshed = {
            bar.share = it.progress.toFloat() / it.rules.checkSteps
            count.text = getString(R.string.alarm_part, it.progress, it.rules.checkSteps)
        }
        setContentView(page(column(time(72f), icon(StatIcons.STEPS, accent, 80).gap(20), text(AlarmNotices.words(context, run), Style.TEXT_TITLE, bold = true).gap(18), bar, count.gap(12)),
            button(getString(R.string.close), false) { finish() }))
    }

    private fun watching(run: AlarmRun) = with(AlarmKit(this)) {
        val near = close(run)
        val color = if (near) Style.DANGER else accent
        val left = text("", Style.TEXT_BODY, color)
        refreshed = {
            left.text = if (near) getString(R.string.alarm_rings_in, ((it.stillLeft(AlarmStore.now())).coerceAtLeast(0) + 999) / 1000) else ""
        }
        val words = if (near) getString(R.string.alarm_lying_still) else AlarmNotices.words(context, run)
        setContentView(page(column(time(72f), icon(StatIcons.PHONE_SMALL, color, 96).gap(20), text(words, Style.TEXT_TITLE, bold = true).gap(18), left.gap(10)),
            button(getString(if (near) R.string.alarm_im_up else R.string.close), near) { if (near) change { it.moved(AlarmStore.now()) } else finish() }))
    }

    companion object {
        private const val LIST = "list"

        @Volatile var inFront = false
            private set

        const val FOLDER = "jlauncher/alarms"
        private val LOUD = setOf(Phase.RINGING, Phase.ASKING)
        private const val WARN_MS = 20_000L
        private val SUN_TOP = 0xFFFFD27A.toInt()
        private val SUN_LOW = 0xFFF47C4C.toInt()
        private val SUN_INK = 0xFF2B1A10.toInt()
        private val SUN_LIGHT = 0xFFFFF3D6.toInt()
        private val RED = 0xFFC62828.toInt()

        fun intent(c: Context): Intent = Intent(c, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_USER_ACTION)

        fun list(c: Context): Intent = Intent(c, AlarmActivity::class.java).putExtra(LIST, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

internal object AlarmTags {
    const val FLAGS = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V

    fun word(id: ByteArray) = id.joinToString("") { "%02x".format(it) }
}
