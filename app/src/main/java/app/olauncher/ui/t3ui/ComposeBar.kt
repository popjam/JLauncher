package app.olauncher.ui.t3ui

import app.olauncher.t3.T3PhoneSettings
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import app.olauncher.helper.Dictation
import app.olauncher.helper.VoiceNotes
import app.olauncher.QuickSheetActivity
import app.olauncher.t3.LeaveRules
import app.olauncher.t3.OnLeave
import app.olauncher.ui.LevelBars
import app.olauncher.ui.Sheet
import app.olauncher.ui.clockOf
import app.olauncher.ui.showSaid
import app.olauncher.ui.styleSaid
import app.olauncher.ui.startDictation
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.T3VoiceSend
import app.olauncher.ui.StatIcons
import app.olauncher.ui.Style

class ComposeBar(context: Context, doneKey: Boolean = false) : LinearLayout(context) {

    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private var binding = false

    val box: EditText = WholeLineBox(context)

    var onBack: (() -> Boolean)?
        get() = (box as WholeLineBox).onBack
        set(value) { (box as WholeLineBox).onBack = value }

    val send = ImageView(context)

    val mic = ImageView(context)
    private val strip = LinearLayout(context)
    private val said = TextView(context)
    private val recordArea = LinearLayout(context)
    private val dot = ImageView(context)
    private val timer = TextView(context, null, 0, R.style.TextSmall)
    private val bars = LevelBars(context, T3Colors.AMBER)
    private val fieldArea = FrameLayout(context)
    private var mine = false
    private val main = Handler(Looper.getMainLooper())
    private var backCall: OnBackPressedCallback? = null
    private val clear = ImageView(context)
    private val line = View(context)

    val boxArea = LinearLayout(context)

    var onSend: () -> Unit = {}

    var actions: () -> List<HoldAction> = { emptyList() }

    var onTextChanged: (String) -> Unit = {}

    var onClear: (() -> Unit)? = null

    var onDone: () -> Unit = {}

    var onMenuClosed: () -> Unit = {}

    var menuNames: () -> Boolean = { true }
    var onHoldRecording: () -> Unit = {}

    var micHost: Fragment? = null

    var onMic: (() -> Unit)? = null

    var onStopAndSend: (() -> Unit)? = null

    var onWriting: (Boolean) -> Unit = {}

    var quietKeyboard = false

    fun glass(field: android.graphics.drawable.Drawable, heard: android.graphics.drawable.Drawable, hintColor: Int) {
        boxArea.background = field
        said.background = heard
        box.setHintTextColor(hintColor)
    }

    fun unglass() {
        said.background = null
    }

    var busy = false
        set(value) {
            field = value
            send.alpha = if (value) 0.4f else 1f
        }

    val transcribing: Boolean get() = writing

    private var picking = false

    private var writing = false

    var dropOnDetach = false

    var dropsOnLeave = false

    private var spoken: java.io.File? = null

    @Volatile
    private var asking = false

    private var pauseCheck: java.util.concurrent.atomic.AtomicBoolean? = null

    private fun paused(host: Fragment) {
        unpause()
        val back = java.util.concurrent.atomic.AtomicBoolean(false).also { pauseCheck = it }
        val activity = host.activity ?: return
        val recorder = Dictation.recorder ?: return
        val ctx = context.applicationContext
        val page = activity !is QuickSheetActivity
        kotlin.concurrent.thread(name = "t3-left") {
            Thread.sleep(PAUSE_MS)
            val left = LeaveRules.leftOnPause(
                discards = dropsOnLeave && !activity.isChangingConfigurations,
                resumed = back.get(),
                opened = app.olauncher.helper.FilePicking.active || asking,
                away = away,
                sideButton = page && app.olauncher.ui.AssistantPageFragment.takesSideButton(ctx) && QuickSheetActivity.opening(ctx),
            )
            if (!left) return@thread
            recorder.release()
            main.post { if (Dictation.recorder === recorder) endLeft() }
        }
    }

    private fun unpause() {
        pauseCheck?.set(true)
        pauseCheck = null
    }

    var onLeft: (() -> Unit)? = null

    var onWordsGone: ((String) -> Unit)? = null

    private var leaving: Pair<androidx.lifecycle.Lifecycle, androidx.lifecycle.LifecycleObserver>? = null

    fun keepsWords(key: () -> String, page: () -> Pair<Int, android.os.Bundle>?) {
        val to = context.applicationContext
        onLeft = { T3VoiceSend.left(to, key(), page()) }
        onWordsGone = { T3VoiceSend.arrived(to, key(), it) }
    }

    @Volatile
    private var away = false
    private var pausedByLeaving = false
    private val endAway = Runnable { endAway() }

    private fun endAway() {
        away = false
        main.removeCallbacks(endAway)
        endLeft()
    }

    fun goAway() {
        val r = Dictation.recorder
        if (!recording || writing || r == null) return
        away = true
        pausedByLeaving = !r.paused
        if (pausedByLeaving) Dictation.togglePause()
        main.removeCallbacks(endAway)
        main.postDelayed(endAway, AWAY_MS)
    }

    fun comeBack() {
        if (!away) return
        away = false
        main.removeCallbacks(endAway)
        if (pausedByLeaving && recording && Dictation.recorder?.paused == true) Dictation.togglePause()
    }

    private fun activity(): ComponentActivity? {
        var x: Context? = context
        while (x is android.content.ContextWrapper && x !is ComponentActivity) x = x.baseContext
        return x as? ComponentActivity
    }

    private fun endLeft() {
        val discards = dropsOnLeave && activity()?.isChangingConfigurations != true
        if (LeaveRules.quiet(discards, away)) hush()
        when (LeaveRules.onLeave(discards, away, recording, writing)) {
            OnLeave.DISCARD -> Dictation.cancel(context)
            OnLeave.WRITE -> {
                val end = onLeft ?: return
                end()
                if (recording) Dictation.done(context)
            }
            OnLeave.NOTHING -> {}
        }
    }

    fun leave() {
        away = false
        main.removeCallbacks(endAway)
        endLeft()
    }

    private fun hush() {
        spoken?.let(VoiceNotes::hush)
    }

    private fun watchLeaving(host: Fragment) {
        leaving?.let { (lifecycle, observer) -> lifecycle.removeObserver(observer) }
        val lifecycle = host.viewLifecycleOwnerLiveData.value?.lifecycle ?: return
        val observer = object : androidx.lifecycle.DefaultLifecycleObserver {
            private var interrupted = false

            override fun onResume(owner: androidx.lifecycle.LifecycleOwner) {
                if (interrupted) asking = false
                unpause()
            }

            override fun onPause(owner: androidx.lifecycle.LifecycleOwner) {
                if (host.activity?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) == true) return endLeft()
                interrupted = true
                paused(host)
            }

            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) {
                unpause()
                endLeft()
            }

            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                unpause()
                endAway()
            }
        }
        lifecycle.addObserver(observer)
        leaving = lifecycle to observer
        recorder = java.lang.ref.WeakReference(this)
    }

    val recording: Boolean get() = mine && Dictation.active

    var canClear: (() -> Boolean)? = null

    var menu: HoldMenu? = null
        private set

    var text: String
        get() = box.text?.toString().orEmpty()
        set(value) = show(value)

    var hint: CharSequence?
        get() = box.hint
        set(value) { box.hint = value }

    var accent: Int = T3Colors.AMBER
        set(value) { field = value; line.setBackgroundColor(value) }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.BOTTOM or Gravity.END
        setPadding(18.dpToPx(), 8.dpToPx(), 18.dpToPx(), 24.dpToPx())
        mic.apply {
            contentDescription = context.getString(R.string.t3_mic)
            scaleType = ImageView.ScaleType.CENTER
            setOnClickListener {
                when {
                    recording -> Dictation.done(context)
                    Dictation.active -> android.widget.Toast.makeText(context, R.string.t3_mic_busy, android.widget.Toast.LENGTH_SHORT).show()
                    else -> onMic?.invoke() ?: record()
                }
            }
            setOnLongClickListener {
                if (!recording) return@setOnLongClickListener false
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                Dictation.togglePause()
                true
            }
        }
        strip.apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12.dpToPx(), 0, 10.dpToPx(), 0)
            background = GradientDrawable().apply {
                cornerRadius = 22.dpToPx().toFloat()
                setColor(0xFF2A1A05.toInt())
                setStroke(1.dpToPx(), T3Colors.AMBER)
            }
            isClickable = true
            setOnClickListener { throwAway(keyboard = true) }
            timer.apply {
                textSize = Style.TEXT_BODY
                setTextColor(Style.INK_ON_DARK)
                fontFeatureSettings = "tnum"
                setPadding(8.dpToPx(), 0, 10.dpToPx(), 0)
            }
            addView(dot, LayoutParams(9.dpToPx(), 9.dpToPx()))
            addView(timer, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(bars, LayoutParams(0, 22.dpToPx(), 1f))
            contentDescription = context.getString(R.string.voice_recording)
        }
        box.apply {
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            setHintTextColor(ColorUtils.setAlphaComponent(ink, 110))
            if (doneKey) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                imeOptions = EditorInfo.IME_ACTION_DONE
                setHorizontallyScrolling(false)
                setOnEditorActionListener { _, action, _ ->
                    if (action != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
                    onDone()
                    true
                }
            } else {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            }
            maxLines = if (textSize > MANY_LINES_DP * resources.displayMetrics.density) 2 else 3
            isVerticalScrollBarEnabled = true
            background = null
            setPadding(2.dpToPx(), 10.dpToPx(), 2.dpToPx(), 10.dpToPx())
            minHeight = 44.dpToPx()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    showClear()
                    if (!binding) onTextChanged(s?.toString().orEmpty())
                }
            })
        }
        clear.apply {
            contentDescription = context.getString(R.string.t3q_clear)
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(StatIcons.drawable(CLEAR, ColorUtils.setAlphaComponent(ink, 170), 16.dpToPx()))
            visibility = GONE
            setOnClickListener {
                val own = onClear
                if (own != null) own() else box.text?.clear()
            }
        }
        send.apply {
            contentDescription = context.getString(R.string.t3q_next)
            scaleType = ImageView.ScaleType.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(T3Colors.RED) }
            setImageDrawable(StatIcons.drawable(ARROW, Color.WHITE, 22.dpToPx(), liftDark = false))
            setOnClickListener {
                if (writing || busy) return@setOnClickListener
                if (!recording) return@setOnClickListener onSend()
                val own = onStopAndSend
                if (own != null) own() else stopThenSend()
            }
            setOnLongClickListener {
                if (writing) return@setOnLongClickListener true
                if (recording) {
                    onHoldRecording()
                    return@setOnLongClickListener true
                }
                val list = actions()
                if (list.isEmpty()) return@setOnLongClickListener false
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                menu = HoldMenu.show(this, list, menuNames()) { menu = null; picking = false; onMenuClosed() }
                picking = menu != null
                if (picking) it.parent?.requestDisallowInterceptTouchEvent(true)
                true
            }
            setOnTouchListener { _, e ->
                val m = menu
                if (!picking || m == null) return@setOnTouchListener false
                when (e.actionMasked) {
                    MotionEvent.ACTION_MOVE -> m.track(e.rawX, e.rawY, false)
                    MotionEvent.ACTION_UP -> { picking = false; m.track(e.rawX, e.rawY, true) }
                    MotionEvent.ACTION_CANCEL -> { picking = false; m.track(-1f, -1f, false, cancel = true) }
                }
                true
            }
        }
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(box, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(clear, LayoutParams(34.dpToPx(), 44.dpToPx()))
        boxArea.orientation = VERTICAL
        boxArea.addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        line.setBackgroundColor(accent)
        boxArea.addView(line, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2.dpToPx()))
        fieldArea.minimumHeight = ARROW_DP.dpToPx()
        fieldArea.addView(boxArea, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        styleSaid(said, ink, lines = 3)
        recordArea.orientation = VERTICAL
        recordArea.visibility = GONE
        recordArea.isClickable = true
        recordArea.addView(said, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8.dpToPx() })
        recordArea.addView(strip, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 44.dpToPx()).apply { bottomMargin = 1.dpToPx() })
        fieldArea.addView(recordArea, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        addView(fieldArea, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(mic, LayoutParams(ARROW_DP.dpToPx(), ARROW_DP.dpToPx()).apply { marginStart = 8.dpToPx() })
        addView(send, LayoutParams(ARROW_DP.dpToPx(), ARROW_DP.dpToPx()).apply { marginStart = 8.dpToPx() })
    }

    fun dress(fill: Int?, words: Int, edge: Int?, corner: Int) {
        setPadding(16.dpToPx(), 4.dpToPx(), 16.dpToPx(), 16.dpToPx())
        line.visibility = GONE
        boxArea.background = GradientDrawable().apply {
            cornerRadius = corner.dpToPx().toFloat()
            setColor(fill ?: Color.TRANSPARENT)
            if (edge != null) setStroke(1.dpToPx(), edge)
        }
        boxArea.setPadding(14.dpToPx(), 0, 4.dpToPx(), 0)
        box.setTextColor(words)
        box.setHintTextColor(ColorUtils.setAlphaComponent(words, 130))
        clear.setImageDrawable(StatIcons.drawable(CLEAR, ColorUtils.setAlphaComponent(words, 170), 16.dpToPx()))
    }

    private fun show(value: String) {
        if (box.text?.toString() == value) return
        binding = true
        box.setText(value)
        box.setSelection(box.length())
        binding = false
        showClear()
    }

    fun append(words: String) {
        val now = text.trimEnd()
        box.setText(if (now.isEmpty()) words else "$now $words")
        box.setSelection(box.length())
    }

    fun setUsable(usable: Boolean, arrow: Boolean = true) {
        val views = if (arrow) listOf(box, mic, clear, send) else listOf(box, mic, clear)
        for (v in views) {
            v.alpha = if (usable) 1f else 0.4f
            v.isEnabled = usable
        }
    }

    fun showField(show: Boolean) {
        boxArea.visibility = if (show) VISIBLE else INVISIBLE
        mic.visibility = if (show || recording) VISIBLE else GONE
        showClear()
    }

    private fun showClear() {
        val something = canClear?.invoke() ?: (box.text?.isNotEmpty() == true)
        clear.visibility = if (boxArea.visibility == VISIBLE && something) VISIBLE else GONE
    }

    fun refreshClear() = showClear()

    fun showMenu() {
        send.performLongClick()
    }

    fun record(onWords: ((String) -> Unit)? = null): Boolean {
        val host = micHost ?: runCatching { FragmentManager.findFragment<Fragment>(this) }.getOrNull() ?: return false
        if (!host.isAdded || Dictation.active) return false
        if (dropsOnLeave && host.activity?.let { it.isFinishing || (it as? QuickSheetActivity)?.left == true } == true) return false
        val ask = app.olauncher.ui.missingForRecording(context).isNotEmpty()
        if (ask) {
            app.olauncher.helper.FilePicking.active = true
            host.viewLifecycleOwnerLiveData.value?.lifecycle?.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
                override fun onResume(owner: androidx.lifecycle.LifecycleOwner) {
                    app.olauncher.helper.FilePicking.active = false
                    owner.lifecycle.removeObserver(this)
                }
            })
        }
        val gone = onWordsGone
        val started = host.startDictation { words ->
            when {
                onWords != null -> onWords(words)
                words.isBlank() -> {}
                isAttachedToWindow && !host.isRemoving && activity()?.isFinishing != true -> append(words.trim())
                else -> gone?.invoke(words.trim())
            }
        }
        if (!started) return false
        mine = true
        asking = ask
        spoken = Dictation.recorder?.file
        watchLeaving(host)
        if ((host.activity as? QuickSheetActivity)?.paused == true) paused(host)
        showRecording()
        return true
    }

    fun type() {
        box.requestFocus()
        val keys = { box.post { (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(box, 0) } }
        if (box.hasWindowFocus()) {
            keys()
            return
        }
        box.viewTreeObserver.addOnWindowFocusChangeListener(object : android.view.ViewTreeObserver.OnWindowFocusChangeListener {
            override fun onWindowFocusChanged(has: Boolean) {
                if (!has) return
                box.viewTreeObserver.removeOnWindowFocusChangeListener(this)
                keys()
            }
        })
    }

    fun stopThenSend(action: () -> Unit = { onSend() }) {
        if (!recording) return
        writing = true
        onWriting(true)
        Dictation.onEnded = { ok ->
            writing = false
            onWriting(false)
            if (ok && isAttachedToWindow) action()
        }
        Dictation.done(context)
    }

    fun stopKeeping() {
        if (recording) Dictation.done(context)
    }

    fun holdArrow() {
        writing = true
    }

    fun throwAway(keyboard: Boolean, then: () -> Unit = {}) {
        val r = Dictation.recorder ?: return
        val drop = {
            Dictation.cancel(context)
            then()
            if (keyboard && !quietKeyboard && isAttachedToWindow) {
                box.requestFocus()
                box.post { (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(box, InputMethodManager.SHOW_IMPLICIT) }
            }
        }
        if (r.recordedMs < T3PhoneSettings.discardAskMs(context)) return drop()
        r.paused = true
        Sheet.confirmDelete(context, context.getString(R.string.voice_discard_ask), context.getString(R.string.voice_discard_detail)) { drop() }
    }

    private val onDictation: () -> Unit = {
        if (!Dictation.active) mine = false
        if (!Dictation.active && Dictation.onEnded == null) writing = false
        showRecording()
    }

    private val tick = object : Runnable {
        override fun run() {
            val r = Dictation.recorder
            if (!recording || r == null) return
            timer.text = clockOf(r.recordedMs)
            showSaid(said)
            bars.paused = r.paused
            bars.push(if (r.paused) 0f else r.level)
            dot.alpha = if (r.paused || System.currentTimeMillis() / 600 % 2 == 0L) 1f else 0.25f
            main.postDelayed(this, 80)
        }
    }

    private fun showRecording() {
        val on = recording
        val paused = Dictation.recorder?.paused == true
        recordArea.visibility = if (on) VISIBLE else GONE
        showSaid(said)
        boxArea.alpha = if (on) 0f else 1f
        strip.alpha = if (on && paused) 0.55f else 1f
        dot.setImageDrawable(StatIcons.drawable(if (paused) StatIcons.PAUSE else StatIcons.RECORD, if (paused) T3Colors.AMBER else T3Colors.RED, 9.dpToPx()))
        mic.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (on) T3Colors.AMBER else T3Colors.CIRCLE)
            if (!on) setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(Style.INK_ON_DARK, 40))
        }
        mic.setImageDrawable(StatIcons.drawable(if (on) STOP else StatIcons.MIC, if (on) T3Colors.ON_AMBER else T3Colors.AMBER, 20.dpToPx()))
        backCall?.isEnabled = on && !dropsOnLeave
        main.removeCallbacks(tick)
        if (on) main.post(tick)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Dictation.addListener(onDictation)
        if (backCall == null) {
            activity()?.let { act ->
                backCall = object : OnBackPressedCallback(false) {
                    override fun handleOnBackPressed() = throwAway(keyboard = false)
                }.also { act.onBackPressedDispatcher.addCallback(it) }
            }
        }
        showRecording()
    }

    override fun onDetachedFromWindow() {
        menu?.dismiss()
        if (dropOnDetach && recording && !writing) Dictation.cancel(context)
        Dictation.removeListener(onDictation)
        backCall?.remove()
        backCall = null
        main.removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    companion object {
        const val ARROW_DP = 46
        private const val AWAY_MS = 5 * 60_000L
        private const val PAUSE_MS = 100L
        private const val MANY_LINES_DP = 25.5f

        private var recorder: java.lang.ref.WeakReference<ComposeBar>? = null

        fun leaveRecording() {
            recorder?.get()?.endLeft()
        }

        val STOP = listOf(
            "...........",
            "...........",
            "..XXXXXXX..",
            "..XXXXXXX..",
            "..XXXXXXX..",
            "..XXXXXXX..",
            "..XXXXXXX..",
            "..XXXXXXX..",
            "..XXXXXXX..",
            "...........",
            "...........",
        ).joinToString("\n")

        val ARROW = listOf(
            "...........",
            ".....X.....",
            "......X....",
            ".......X...",
            "........X..",
            ".XXXXXXXXX.",
            "........X..",
            ".......X...",
            "......X....",
            ".....X.....",
            "...........",
        ).joinToString("\n")

        val CLEAR = listOf(
            "...........",
            ".XX.....XX.",
            "..XX...XX..",
            "...XX.XX...",
            "....XXX....",
            ".....X.....",
            "....XXX....",
            "...XX.XX...",
            "..XX...XX..",
            ".XX.....XX.",
            "...........",
        ).joinToString("\n")
    }
}
