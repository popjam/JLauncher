package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Choreographer
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SwitchCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import app.olauncher.MainViewModel
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.tama.TamaButtonsView
import app.olauncher.tama.TamaBuzzer
import app.olauncher.tama.TamaColors
import app.olauncher.tama.TamaNative
import app.olauncher.tama.TamaOptions
import app.olauncher.tama.TamaScreenView
import app.olauncher.tama.TamaSession
import app.olauncher.tama.TamaTheme
import java.time.LocalDate
import java.util.Locale

/**
 * Tama's Play page: the game's screen, its four buttons and, swiped up from below them, the tools drawer.
 *
 * Swiping down anywhere but the buttons goes back; swiping up from the space under the buttons opens the
 * drawer (this page's exception to "swipe up = parent"). The game runs on a Choreographer loop only while
 * the page is resumed and the drawer is closed, redrawing only when the screen changes. Leaving the page or
 * locking the screen lets go of the buttons, stops the sound and the loop and saves; coming back, only the
 * pet's care catches up on the time away (an activity on screen doesn't see it).
 */
class TamaPlayFragment : Fragment() {

    companion object {
        fun route(context: Context): NavRoute = NavRoute(R.id.tamaPlayFragment, Bundle(), context.getString(R.string.tama_play))

        private const val SKIP_10M = 10 * 60.0
        private const val SKIP_1H = 60 * 60.0
        private const val SKIP_1D = 24 * 60 * 60.0
        private const val PRESS_MS = 10L
        private const val SWIPE_DP = 48
        private const val FLING_DP_PER_S = 600
    }

    private var screen: TamaScreenView? = null
    private var buttons: TamaButtonsView? = null
    private var status: TextView? = null
    private val bits by lazy { ByteArray(TamaNative.frameBytes()) }
    private val buzzer = TamaBuzzer()
    private var drawer: Sheet? = null
    private var running = false
    private var lastFrame = 0L
    private var elapsed = 0.0
    private var keepingAwake = false
    private lateinit var viewModel: MainViewModel
    private val main = Handler(Looper.getMainLooper())
    private val themeListener: (TamaTheme) -> Unit = { theme -> main.post { applyTheme(theme) } }

    private val loop = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            val seconds = if (lastFrame == 0L) 0.0 else (frameTimeNanos - lastFrame) / 1e9
            lastFrame = frameTimeNanos
            frame(seconds.coerceAtLeast(0.0))
            if (running) Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel = ViewModelProvider(requireActivity())[MainViewModel::class.java]
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val theme = TamaTheme.current(context)
        val screen = TamaScreenView(context).also { screen = it }
        val buttons = TamaButtonsView(context).also { buttons = it }
        buttons.onButtons = { down, pressed -> pressButtons(down, pressed) }
        val status = TextView(context, null, 0, R.style.TextLarge).apply {
            gravity = Gravity.CENTER
            textSize = Style.TEXT_BODY
            setTextColor(context.getColorFromAttr(R.attr.primaryColor))
            visibility = View.GONE
        }.also { this.status = it }
        val swipeArea = DrawerHandle(context) { openDrawer() }
        val page = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            addView(header(context))
            addView(FrameLayout(context).apply {
                addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(12.dpToPx(), 12.dpToPx(), 12.dpToPx(), 8.dpToPx())
            })
            addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(8.dpToPx(), 0, 8.dpToPx(), 0)
            })
            addView(swipeArea, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                height = 0
            })
            swipeArea.minimumHeight = 44.dpToPx()
        }
        // The window draws under the bars (FLAG_LAYOUT_NO_LIMITS): the band clears the status bar and the
        // drawer handle stays above the navigation bar
        ViewCompat.setOnApplyWindowInsetsListener(page) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()).top
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.setPadding(v.paddingLeft, top, v.paddingRight, bottom)
            insets
        }
        applyTheme(theme)
        return PullDismissLayout(context).apply {
            addView(page)
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            // Swiping up here opens the tools drawer instead of the parent (DrawerHandle)
            onPullUp = null
        }
    }

    /** The project's olive band: back, the egg and the name; holding it opens Settings › Projects › Tama */
    private fun header(context: Context): View {
        val color = TamaColors.OLIVE
        val onColor = if (ColorUtils.calculateLuminance(color) > 0.45) Style.INK_ON_LIGHT else android.graphics.Color.WHITE
        val project = ProjectRegistry.upgraded.firstOrNull { it.id == ProjectRegistry.TAMA }
        val banner = project?.banner?.let { ProjectArt.BannerDrawable(color, Style.radiusLarge, it) }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(4.dpToPx(), 14.dpToPx(), 14.dpToPx(), 14.dpToPx())
            background = banner ?: GradientDrawable().apply {
                cornerRadius = Style.radiusLarge
                setColor(color)
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = 12.dpToPx()
                marginEnd = 12.dpToPx()
                topMargin = 12.dpToPx()
            }
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = "‹"
                textSize = Style.TEXT_LARGE
                setTextColor(onColor)
                setPadding(12.dpToPx(), 4.dpToPx(), 12.dpToPx(), 4.dpToPx())
                contentDescription = getString(R.string.back)
                setOnClickListener { findNavController().popBackStack() }
            })
            project?.icon?.let { icon ->
                addView(View(context).apply { background = StatIcons.drawable(icon, onColor, 26.dpToPx(), liftDark = false) },
                    LinearLayout.LayoutParams(26.dpToPx(), 26.dpToPx()).apply { marginEnd = 10.dpToPx() })
            }
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = getString(R.string.tama_project)
                textSize = Style.TEXT_LARGE
                setTextColor(onColor)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                isSingleLine = true
                if (banner != null) addOnLayoutChangeListener { v, left, _, _, _, _, _, _, _ ->
                    val text = (v as TextView).layout?.getLineWidth(0) ?: 0f
                    banner.clearUntil = left + v.paddingLeft + text.toInt() + 12.dpToPx()
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            setOnLongClickListener {
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                Nav.open(this@TamaPlayFragment, Routes.itemSettings(this@TamaPlayFragment, SettingsFragment.PROJECTS, ProjectRegistry.TAMA))
                true
            }
        }
    }

    private fun applyTheme(theme: TamaTheme) {
        screen?.theme = theme
        buttons?.theme = theme
    }

    override fun onStart() {
        super.onStart()
        TamaTheme.watch(themeListener)
        applyTheme(TamaTheme.current(requireContext()))
        // Time picking a file (the drawer open) is paused time: the pet doesn't see it
        TamaSession.start(requireContext(), feedAway = drawer == null)
        showStatus()
        renderNow()
    }

    override fun onResume() {
        super.onResume()
        if (drawer == null) startLoop()
    }

    override fun onPause() {
        stopLoop()
        super.onPause()
    }

    override fun onStop() {
        buttons?.clear()
        buzzer.release()
        TamaSession.stop(requireContext())
        keepAwake(false)
        TamaTheme.unwatch(themeListener)
        DataLists.changed()
        super.onStop()
    }

    override fun onDestroyView() {
        drawer?.dismiss()
        drawer = null
        screen = null
        buttons = null
        status = null
        super.onDestroyView()
    }

    private fun startLoop() {
        if (running || TamaSession.blocked != null) return
        running = true
        lastFrame = 0L
        Choreographer.getInstance().postFrameCallback(loop)
    }

    private fun stopLoop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(loop)
        TamaNative.inputClear()
        buttons?.clear()
        buzzer.stop()
        // frame() turns it back on when a minigame is still showing
        keepAwake(false)
    }

    /** One frame of real time: the game moves on, sound follows it, the screen redraws if it changed */
    private fun frame(seconds: Double) {
        val context = context ?: return
        val flags = TamaNative.step(seconds, true)
        if (flags and TamaNative.STEP_SAVE != 0) TamaSession.save(context)
        TamaSession.tick(context, seconds)
        buzzer.update(true)
        keepAwake(flags and TamaNative.STEP_KEEP_AWAKE != 0)
        elapsed += seconds
        renderNow()
    }

    private fun renderNow() {
        val context = context ?: return
        if (TamaSession.blocked != null) return
        if (TamaNative.render(TamaOptions.detailed(context), elapsed, bits)) screen?.show(bits)
    }

    private fun pressButtons(down: Int, pressed: Int) {
        val context = context ?: return
        if (!running) return
        if (pressed != 0 && TamaOptions.vibrate(context)) vibrate(context)
        val flags = TamaNative.buttons(down)
        if (flags and TamaNative.STEP_SAVE != 0) TamaSession.save(context)
        renderNow()
    }

    private fun vibrate(context: Context) {
        val vibrator = context.getSystemService(Vibrator::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) vibrator.vibrate(VibrationEffect.createOneShot(PRESS_MS, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    /** The screen stays on only while a minigame or the Pond runs */
    private fun keepAwake(on: Boolean) {
        if (on == keepingAwake) return
        keepingAwake = on
        val window = activity?.window ?: return
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** An unreadable save: a plain status in place of the screen; Reset and Import are in the drawer */
    private fun showStatus() {
        val block = TamaSession.blocked
        status?.visibility = if (block == null) View.GONE else View.VISIBLE
        status?.text = when (block) {
            TamaSession.Block.UNREADABLE -> getString(R.string.tama_unreadable)
            TamaSession.Block.TIME_OUT_OF_RANGE -> getString(R.string.tama_out_of_range)
            null -> ""
        }
        screen?.visibility = if (block == null) View.VISIBLE else View.INVISIBLE
    }

    // --- The tools drawer ---

    private val exportFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val context = context?.applicationContext ?: return@registerForActivityResult
        uri ?: return@registerForActivityResult
        val bytes = TamaSession.export()
        val written = bytes != null && runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } != null
        }.getOrDefault(false)
        if (!written) context.showToast(getString(R.string.tama_export_failed))
    }

    private val importFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val context = context ?: return@registerForActivityResult
        uri ?: return@registerForActivityResult
        val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        val result = if (bytes == null) TamaSession.Result.NOT_A_SAVE else TamaSession.import(context, bytes)
        if (result == TamaSession.Result.NOT_A_SAVE) {
            context.showToast(getString(R.string.tama_import_failed))
            return@registerForActivityResult
        }
        if (result == TamaSession.Result.NOT_SAVED) context.showToast(getString(R.string.tama_save_failed))
        afterNewPet()
    }

    /** A pet loaded or started over: the page shows it, the drawer's readout follows */
    private fun afterNewPet() {
        showStatus()
        TamaNative.invalidateFrame()
        renderNow()
        DataLists.changed()
        drawerContent?.refresh()
    }

    private var drawerContent: DrawerContent? = null

    private fun openDrawer() {
        if (drawer != null || !isAdded) return
        stopLoop()
        val context = requireContext()
        val content = DrawerContent(context).also { drawerContent = it }
        drawer = Sheet(context)
            .setMascot(Mascot.SETTINGS)
            .setView(content)
            .setOnDismissListener {
                drawer = null
                drawerContent = null
                if (isResumed) startLoop()
            }
            .show()
    }

    /** What's in the drawer: time skip and Settings, the switches, the theme, the files, and the pet's stats */
    @SuppressLint("ViewConstructor")
    private inner class DrawerContent(context: Context) : LinearLayout(context) {
        private val skips = ArrayList<View>()
        private var settingsButton: View? = null
        private var exportButton: View? = null
        private val stats = GridLayout(context).apply { columnCount = 2 }
        private var resetArmed = false
        private val ink = context.getColorFromAttr(R.attr.primaryColor)

        init {
            orientation = VERTICAL
            val row = LinearLayout(context).apply { orientation = HORIZONTAL }
            listOf(R.string.tama_skip_10m to SKIP_10M, R.string.tama_skip_1h to SKIP_1H, R.string.tama_skip_1d to SKIP_1D).forEach { (label, seconds) ->
                val b = Sheet.pillButton(context, label) { skip(seconds) }.tight()
                skips += b
                row.addView(b, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            settingsButton = Sheet.pillButton(context, R.string.tama_settings, boxed = true) { openGameSettings() }.tight().also {
                row.addView(it, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.4f))
            }
            addView(row)
            addView(switchRow(R.string.tama_detailed, TamaOptions.detailed(context)) { on ->
                TamaOptions.setDetailed(context, on)
                TamaNative.invalidateFrame()
                renderNow()
            })
            addView(switchRow(R.string.tama_vibrate, TamaOptions.vibrate(context)) { on -> TamaOptions.setVibrate(context, on) })
            addView(themeRow())
            val files = LinearLayout(context).apply { orientation = HORIZONTAL }
            exportButton = Sheet.pillButton(context, R.string.tama_export) { export() }.tight().also {
                files.addView(it, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            files.addView(Sheet.pillButton(context, R.string.tama_import) { import() }.tight(), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            val reset = Sheet.pillButton(context, R.string.tama_reset, color = Style.DANGER_SOFT) {}.tight()
            reset.setOnClickListener { reset(reset as TextView) }
            files.addView(reset, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.3f))
            addView(files)
            addView(stats, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = 8.dpToPx() })
            refresh()
        }

        private fun View.enable(on: Boolean) {
            isEnabled = on
            alpha = if (on) 1f else 0.4f
        }

        /** One line with narrow side padding, so four buttons fit across a 3-inch screen */
        private fun android.widget.Button.tight() = apply {
            isSingleLine = true
            minWidth = 0
            minimumWidth = 0
            setPadding(2.dpToPx(), paddingTop, 2.dpToPx(), paddingBottom)
        }

        private fun switchRow(label: Int, on: Boolean, onChange: (Boolean) -> Unit) = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(4.dpToPx(), 2.dpToPx(), 0, 2.dpToPx())
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                setText(label)
                textSize = Style.TEXT_BODY
                setTextColor(ink)
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(SwitchCompat(context).apply {
                isChecked = on
                setOnCheckedChangeListener { _, checked -> onChange(checked) }
            })
        }

        /** The theme's name; tapping moves to the next */
        private fun themeRow() = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(4.dpToPx(), 10.dpToPx(), 4.dpToPx(), 10.dpToPx())
            val value = TextView(context, null, 0, R.style.TextLarge).apply {
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                text = TamaTheme.current(context).label
            }
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                setText(R.string.tama_theme)
                textSize = Style.TEXT_BODY
                setTextColor(ink)
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(value)
            setOnClickListener {
                val themes = TamaTheme.entries
                val next = themes[(themes.indexOf(TamaTheme.current(context)) + 1) % themes.size]
                TamaTheme.choose(context, next)
                value.text = next.label
                applyTheme(next)
            }
        }

        /**
         * Time skip and Settings need the pet at home: not during an activity, the identity setup or a block;
         * Settings also not once the life has ended. Export needs a readable pet.
         */
        fun refresh() {
            val info = DoubleArray(TamaNative.infoCount())
            val records = IntArray(TamaNative.recordCount())
            val blocked = TamaSession.blocked != null
            if (!blocked) TamaNative.info(info, records)
            val busy = blocked || info[TamaNative.INFO_ACTIVITY] != 0.0 || info[TamaNative.INFO_SETUP] != 0.0
            val ended = info[TamaNative.INFO_ENDED] != 0.0
            skips.forEach { it.enable(!busy) }
            settingsButton?.enable(!busy && !ended)
            exportButton?.enable(!blocked)
            stats.removeAllViews()
            if (blocked) return
            val pairs = ArrayList<Pair<String, String>>()
            for (i in 0 until TamaNative.statCount()) pairs += TamaNative.statLabel(i) to number(TamaNative.statValue(i))
            pairs += getString(R.string.tama_stage) to TamaNative.stage()
            pairs += getString(R.string.tama_age) to age(TamaNative.ageSeconds())
            pairs += getString(R.string.tama_paused) to getString(if (info[TamaNative.INFO_PAUSED] != 0.0) R.string.tama_yes else R.string.tama_no)
            pairs.forEach { (label, value) ->
                stats.addView(TextView(context).apply {
                    text = context.getString(R.string.tama_stat_line, label, value)
                    textSize = Style.TEXT_SMALL
                    setTextColor(ink)
                    setPadding(4.dpToPx(), 1.dpToPx(), 8.dpToPx(), 1.dpToPx())
                }, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0 })
            }
        }

        private fun number(value: Double): String =
            if (value == Math.floor(value) && kotlin.math.abs(value) < 1e9) value.toLong().toString() else String.format(Locale.getDefault(), "%.1f", value)

        private fun age(seconds: Double): String {
            val total = seconds.toLong()
            val days = total / 86_400
            val hours = (total % 86_400) / 3600
            val minutes = (total % 3600) / 60
            return if (days > 0) "${days}d ${hours}h" else "${hours}h ${minutes}m"
        }

        private fun skip(seconds: Double) {
            if (TamaNative.advance(seconds, true)) TamaSession.save(context)
            TamaNative.invalidateFrame()
            renderNow()
            refresh()
        }

        private fun openGameSettings() {
            TamaNative.openSettings()
            TamaSession.save(context)
            drawer?.dismiss()
        }

        private fun export() {
            viewModel.isPickingFile = true
            exportFile.launch("tama-${LocalDate.now()}.tama")
        }

        private fun import() {
            viewModel.isPickingFile = true
            importFile.launch(arrayOf("*/*"))
        }

        /** Reset needs a second tap */
        private fun reset(button: TextView) {
            if (!resetArmed) {
                resetArmed = true
                button.setText(R.string.tama_reset_confirm)
                return
            }
            resetArmed = false
            button.setText(R.string.tama_reset)
            if (TamaSession.reset(context) == TamaSession.Result.NOT_SAVED) context.showToast(context.getString(R.string.tama_save_failed))
            afterNewPet()
        }
    }

    /**
     * The space under the buttons: swiping up here opens the tools drawer. Swipes down pass to the page's
     * pull (back).
     */
    @SuppressLint("ViewConstructor")
    private class DrawerHandle(context: Context, private val onOpen: () -> Unit) : View(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private val distance = SWIPE_DP * resources.displayMetrics.density
        private val fling = FLING_DP_PER_S * resources.displayMetrics.density
        private var downY = 0f
        private var velocity: VelocityTracker? = null
        private var opened = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.y
                    opened = false
                    velocity?.recycle()
                    velocity = VelocityTracker.obtain().apply { addMovement(event) }
                }
                MotionEvent.ACTION_MOVE -> {
                    velocity?.addMovement(event)
                    if (!opened && downY - event.y > distance) open()
                }
                MotionEvent.ACTION_UP -> {
                    velocity?.addMovement(event)
                    velocity?.computeCurrentVelocity(1000)
                    val up = -(velocity?.yVelocity ?: 0f)
                    if (!opened && downY - event.y > slop && up > fling) open()
                    velocity?.recycle()
                    velocity = null
                }
                MotionEvent.ACTION_CANCEL -> {
                    velocity?.recycle()
                    velocity = null
                }
            }
            return true
        }

        private fun open() {
            opened = true
            onOpen()
        }
    }
}
