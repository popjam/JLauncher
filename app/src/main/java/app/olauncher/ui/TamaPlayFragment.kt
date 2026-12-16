package app.olauncher.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.tama.TamaButtonsView
import app.olauncher.tama.TamaColors
import app.olauncher.tama.TamaCore
import app.olauncher.tama.TamaOptions
import app.olauncher.tama.TamaScreenView
import app.olauncher.tama.TamaSession
import app.olauncher.tama.TamaTheme

/**
 * Tama's Play page: the game's screen and its four buttons. One of Tama's top-level pages (Play, Tools,
 * Encyclopedia), swiped between side by side; its folder path is in its [DataLists.KEY] argument.
 *
 * Swiping down anywhere but the buttons goes back, swiping up goes to Tama's folder, as on every page. The
 * game runs on a Choreographer loop ([TamaRunner]) only while the page is resumed (the page shown),
 * redrawing only when the screen changes. Leaving the page or locking the screen lets go of the buttons,
 * stops the sound and the loop and saves; coming back, only the pet's care catches up on the time away (an
 * activity on screen doesn't see it).
 */
class TamaPlayFragment : Fragment() {

    companion object {
        const val PATH = "tama/play"
        private const val PRESS_MS = 10L
    }

    private var screen: TamaScreenView? = null
    private var buttons: TamaButtonsView? = null
    private var status: TextView? = null
    private val runner = TamaRunner({ context }, { activity })
    private val main = Handler(Looper.getMainLooper())
    private val themeListener: (TamaTheme) -> Unit = { theme -> main.post { applyTheme(theme) } }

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
        }
        // The window draws under the bars (FLAG_LAYOUT_NO_LIMITS): the band clears the status bar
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
            pullUpTo(this@TamaPlayFragment) { ProjectFolders.parentRoute(this@TamaPlayFragment, arguments?.getString(DataLists.KEY) ?: PATH) }
        }
    }

    /** The project's olive band: back, the egg and the name; holding it opens Settings › Projects › Tama */
    private fun header(context: Context): View {
        // The experimental pet's page has its own colour and name, so it can't be mistaken for the real pet
        val experimental = !TamaCore.isMain
        val color = if (experimental) TamaColors.EXPERIMENT else TamaColors.OLIVE
        val onColor = if (ColorUtils.calculateLuminance(color) > 0.45) Style.INK_ON_LIGHT else android.graphics.Color.WHITE
        val project = ProjectRegistry.upgraded.firstOrNull { it.id == ProjectRegistry.TAMA }
        val banner = project?.banner?.takeIf { !experimental }?.let { ProjectArt.BannerDrawable(color, Style.radiusLarge, it) }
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
                text = getString(if (experimental) R.string.tama_experimental else R.string.tama_project)
                textSize = Style.TEXT_LARGE
                setTextColor(onColor)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                isSingleLine = true
                if (banner != null) addOnLayoutChangeListener { v, left, _, _, _, _, _, _, _ ->
                    val text = (v as TextView).layout?.getLineWidth(0) ?: 0f
                    banner.clearUntil = left + v.paddingLeft + text.toInt() + 12.dpToPx()
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            // The experimental activity has no Settings pages
            if (!experimental) setOnLongClickListener {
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
        // Drawn even beside the page shown, so a swipe to it finds the pet there
        TamaSession.prepare(requireContext())
        runner.screen = screen
        showStatus()
        runner.redraw()
    }

    /** Only the page shown runs the pet */
    override fun onResume() {
        super.onResume()
        TamaSession.start(requireContext())
        showStatus()
        runner.redraw()
        runner.start()
    }

    override fun onPause() {
        runner.stop()
        buttons?.clear()
        TamaSession.stop(requireContext())
        super.onPause()
    }

    override fun onStop() {
        buttons?.clear()
        runner.release()
        TamaTheme.unwatch(themeListener)
        DataLists.changed()
        super.onStop()
    }

    override fun onDestroyView() {
        runner.screen = null
        screen = null
        buttons = null
        status = null
        super.onDestroyView()
    }

    private fun pressButtons(down: Int, pressed: Int) {
        val context = context ?: return
        if (!runner.isRunning) return
        if (pressed != 0 && TamaOptions.vibrate(context)) vibrate(context)
        runner.buttons(down)
    }

    private fun vibrate(context: Context) {
        val vibrator = context.getSystemService(Vibrator::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) vibrator.vibrate(VibrationEffect.createOneShot(PRESS_MS, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    /** An unreadable save: a plain status in place of the screen; Reset and Import are in the tools */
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
}
