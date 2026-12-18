package app.olauncher.ui

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.hideKeyboard
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Project
import app.olauncher.t3.T3Size
import app.olauncher.t3.T3Store
import java.time.LocalDate
import kotlin.concurrent.thread

/**
 * Starting an update in one T3 project: the project's name as the title, a big text box (kept as a draft until it's started), the
 * size (Auto leaves it to the agent), a mic to dictate into the box, Quiz me (the text goes with /quiz-me in front, so the agent
 * asks first) and Start. T3 Mod starts the thread with the project's model
 * on the PC; when the PC can't be reached a red sheet says so and the text stays.
 */
class T3NewUpdateFragment : Fragment() {

    companion object {
        private const val PROJECT_ID = "t3Project"
        private const val PROJECT_TITLE = "t3ProjectTitle"
        private const val SAVE_DELAY_MS = 800L

        internal fun route(project: T3Project) = NavRoute(R.id.t3NewUpdateFragment, bundleOf(PROJECT_ID to project.id, PROJECT_TITLE to project.title), project.title)
    }

    private val projectId get() = requireArguments().getString(PROJECT_ID).orEmpty()
    private val projectTitle get() = requireArguments().getString(PROJECT_TITLE).orEmpty()

    private lateinit var input: EditText
    private lateinit var start: TextView
    private lateinit var quizToggle: TextView
    private var quizMe = false
    private val chips = LinkedHashMap<T3Size, TextView>()
    private var size = T3Size.AUTO
    private var starting = false
    private val handler = Handler(Looper.getMainLooper())
    private val saveSoon = Runnable { saveDraft() }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val amber = ProjectRegistry.T3_AMBER
        fun faint(alpha: Int) = ColorUtils.setAlphaComponent(ink, alpha)
        val store = T3Store(context)

        input = EditText(context).apply {
            setText(store.draft(projectId))
            hint = getString(R.string.t3_text_hint)
            textSize = Style.TEXT_TITLE
            setTextColor(ink)
            setHintTextColor(faint(110))
            setLineSpacing(4.dpToPx().toFloat(), 1.1f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            gravity = Gravity.TOP or Gravity.START
            background = null
            setPadding(0, 8.dpToPx(), 0, 8.dpToPx())
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    handler.removeCallbacks(saveSoon)
                    handler.postDelayed(saveSoon, SAVE_DELAY_MS)
                    showStart()
                }
            })
        }
        // A thin line in the page's colour under the box, like the search box's
        val line = View(context).apply { setBackgroundColor(amber) }

        val chipRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            T3Size.entries.forEach { s ->
                val chip = TextView(context, null, 0, R.style.TextSmall).apply {
                    text = getString(when (s) {
                        T3Size.AUTO -> R.string.t3_size_auto
                        T3Size.SMALL -> R.string.t3_size_small
                        T3Size.MODERATE -> R.string.t3_size_moderate
                        T3Size.LARGE -> R.string.t3_size_large
                        T3Size.LONG_RUNNING -> R.string.t3_size_long_running
                    })
                    textSize = Style.TEXT_SMALL
                    gravity = Gravity.CENTER
                    maxLines = 1
                    setPadding(2.dpToPx(), 8.dpToPx(), 2.dpToPx(), 8.dpToPx())
                    setOnClickListener {
                        size = s
                        showChips()
                    }
                }
                chips[s] = chip
                addView(chip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (s != T3Size.AUTO) marginStart = 6.dpToPx() })
            }
        }
        val mic = pillButton(context, amber, "", StatIcons.MIC) { dictate() }.apply {
            contentDescription = getString(R.string.t3_mic)
            setPadding(16.dpToPx(), 10.dpToPx(), 16.dpToPx(), 10.dpToPx())
            background = GradientDrawable().apply {
                cornerRadius = Style.radiusSmall
                setStroke(1.dpToPx(), amber)
            }
        }
        quizToggle = TextView(context, null, 0, R.style.TextSmall).apply {
            text = getString(R.string.t3_quiz_me)
            textSize = Style.TEXT_SMALL
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(14.dpToPx(), 10.dpToPx(), 14.dpToPx(), 10.dpToPx())
            setOnClickListener {
                quizMe = !quizMe
                showQuizToggle()
            }
        }
        start = TextView(context, null, 0, R.style.TextSmall).apply {
            text = getString(R.string.t3_start)
            textSize = Style.TEXT_BODY
            gravity = Gravity.CENTER
            setTextColor(Style.INK_ON_LIGHT)
            setPadding(0, 10.dpToPx(), 0, 10.dpToPx())
            setOnClickListener { startUpdate() }
        }
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(mic, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(quizToggle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = 8.dpToPx() })
            addView(start, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 8.dpToPx() })
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dpToPx(), 48.dpToPx(), 20.dpToPx(), 16.dpToPx())
            addView(pageHeader(context, ProjectArt.T3, projectTitle) { close() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = (-20).dpToPx() })
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { marginStart = 4.dpToPx(); marginEnd = 4.dpToPx() })
            addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2.dpToPx()).apply { marginStart = 4.dpToPx(); marginEnd = 4.dpToPx() })
            addView(chipRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 14.dpToPx() })
            addView(actions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 10.dpToPx() })
        }
        // The keyboard takes the bottom of the page: the box shrinks above it
        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            view.updatePadding(bottom = maxOf(ime, bars) + 16.dpToPx())
            insets
        }
        showChips()
        showQuizToggle()
        showStart()
        val page = FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            addView(content)
        }
        return PullDismissLayout(context).apply {
            addView(page)
            onDismiss = { if (isAdded) close() }
            pullUpTo(this@T3NewUpdateFragment) { ProjectFolders.route(requireContext(), "t3") }
        }
    }

    private fun showChips() {
        val ink = requireContext().getColorFromAttr(R.attr.primaryColor)
        chips.forEach { (s, chip) ->
            val on = s == size
            chip.setTextColor(if (on) Style.INK_ON_LIGHT else ink)
            chip.background = GradientDrawable().apply {
                cornerRadius = Style.radiusSmall
                if (on) setColor(ProjectRegistry.T3_AMBER) else setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, 90))
            }
        }
    }

    private fun showQuizToggle() {
        val ink = requireContext().getColorFromAttr(R.attr.primaryColor)
        quizToggle.isSelected = quizMe
        quizToggle.setTextColor(if (quizMe) Style.INK_ON_LIGHT else ink)
        quizToggle.background = GradientDrawable().apply {
            cornerRadius = Style.radiusSmall
            if (quizMe) setColor(ProjectRegistry.T3_AMBER) else setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, 90))
        }
    }

    /** Start is amber with something typed, faded without */
    private fun showStart() {
        val ready = input.text?.isNotBlank() == true && !starting
        start.alpha = if (ready) 1f else 0.4f
        start.background = GradientDrawable().apply {
            cornerRadius = Style.radiusSmall
            setColor(ProjectRegistry.T3_AMBER)
        }
    }

    private fun saveDraft() {
        handler.removeCallbacks(saveSoon)
        if (view == null) return
        T3Store(requireContext()).setDraft(projectId, input.text?.toString().orEmpty())
    }

    private fun close() {
        saveDraft()
        input.hideKeyboard()
        findNavController().popBackStack()
    }

    /** Dictation words go into the box, not into the journal */
    private fun dictate() {
        saveDraft()
        recordVoiceNote(LocalDate.now(), onText = { text ->
            if (view != null) {
                val now = input.text?.toString().orEmpty().trimEnd()
                input.setText(if (now.isEmpty()) text else "$now $text")
                input.setSelection(input.length())
                saveDraft()
            }
        }, textOnly = true)
    }

    private fun startUpdate() {
        val text = input.text?.toString().orEmpty().trim()
        if (text.isEmpty() || starting) return
        val context = requireContext()
        val app = context.applicationContext
        val project = projectId
        val chosen = size
        val message = if (quizMe) "/quiz-me $text" else text
        val api = T3Api.from(app) ?: return t3SignIn { }
        starting = true
        showStart()
        val main = Handler(Looper.getMainLooper())
        thread(name = "t3-start") {
            val failure = try {
                api.startUpdate(project, message, chosen)
                null
            } catch (e: T3Failure) {
                e
            }
            main.post {
                starting = false
                // Started: the draft goes, even if the page was left while it was starting
                if (failure == null) T3Store(app).setDraft(project, "")
                if (view == null) return@post
                showStart()
                when {
                    failure == null -> {
                        // Empty the box too, or leaving the page (onPause → saveDraft) writes the text back as the draft
                        input.text?.clear()
                        handler.removeCallbacks(saveSoon)
                        app.showToast(app.getString(R.string.t3_started))
                        input.hideKeyboard()
                        Nav.open(this, ProjectFolders.route(app, "t3"))
                    }
                    failure.unauthorized -> {
                        T3Store(app).signOut()
                        t3SignIn { }
                    }
                    else -> {
                        // The text stays as a draft; nothing is queued
                        saveDraft()
                        Sheet(requireContext()).setMascot(Mascot.RESTRICTIVE)
                            .setTitle(if (failure.offline) getString(R.string.t3_cant_reach) else getString(R.string.t3_start_failed))
                            .setMessage(if (failure.offline) null else failure.message)
                            .setPositiveButton(android.R.string.ok, null)
                            .show()
                    }
                }
            }
        }
    }

    override fun onPause() {
        saveDraft()
        super.onPause()
    }

    override fun onDestroyView() {
        handler.removeCallbacksAndMessages(null)
        input.hideKeyboard()
        chips.clear()
        super.onDestroyView()
    }
}
