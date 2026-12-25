package app.olauncher.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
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
import app.olauncher.t3.T3Draft
import app.olauncher.t3.T3DraftRules
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Models
import app.olauncher.t3.T3Outbox
import app.olauncher.t3.T3VoiceSend
import app.olauncher.t3.T3Outgoing
import app.olauncher.t3.T3Project
import app.olauncher.t3.T3ProjectMachine
import app.olauncher.t3.T3SendOutcome
import app.olauncher.t3.T3Store
import app.olauncher.ui.t3ui.ComposeBar
import app.olauncher.ui.t3ui.HoldAction
import app.olauncher.ui.t3ui.ScreenshotAccess
import app.olauncher.ui.t3ui.ScreenshotsPage
import app.olauncher.ui.t3ui.T3Colors
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Starting an update in one T3 project: the project's name as the title, an amber line under it with every choice that
 * isn't the default and how many things are added ("Quiz · Mac · Opus · 2 added"; tap = the Added list), and at the bottom
 * the text box with its mic and the red arrow. Tap the arrow = start; hold it = Machine, Agent, Size, Skills, Attach file,
 * Take photo, Attach image, Quiz me first. The draft (text, added things, machine, agent, size, quiz) is kept per project
 * ([T3Drafts]) until it's sent. Sending closes the page with a toast; an offline machine queues it (T3 › Inbox shows it); a
 * failure brings the draft back.
 */
class T3NewUpdateFragment : Fragment() {
    // T3 text size: views built from this context scale their text on top of the main size
    private val t3Text = app.olauncher.ui.t3ui.T3TextContext()
    override fun getContext(): android.content.Context? = t3Text.of(super.getContext())


    companion object {
        private const val PROJECT_ID = "t3Project"
        private const val PROJECT_TITLE = "t3ProjectTitle"
        private const val SAVE_DELAY_MS = 600L

        internal fun route(project: T3Project) = route(project.id, project.title)

        internal fun route(projectId: String, title: String) =
            NavRoute(R.id.t3NewUpdateFragment, bundleOf(PROJECT_ID to projectId, PROJECT_TITLE to title), title)

        /** The project [id] as last read from T3 (machines and all); null when the list doesn't have it */
        internal fun project(context: android.content.Context, id: String): T3Project? =
            T3Store(context).projectsJson?.let { runCatching { T3Models.projects(it) }.getOrNull() }?.firstOrNull { it.id == id }
    }

    private val projectId get() = requireArguments().getString(PROJECT_ID).orEmpty()
    private val projectTitle get() = requireArguments().getString(PROJECT_TITLE).orEmpty()

    /** The draft's key: the project's id (on its default machine) */
    private val key get() = projectId

    private var project: T3Project? = null
    private lateinit var bar: ComposeBar
    private lateinit var line: TextView
    private val shotAccess = ScreenshotAccess(this)
    private var shotView: app.olauncher.ui.t3ui.RecentShotView? = null
    private var sending = false
    private var savedText: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private val saveSoon = Runnable { saveText() }
    private val onLateWords: (String) -> Boolean = { words ->
        if (view == null || sending) false
        else {
            bar.append(words)
            saveText()
            true
        }
    }
    private val onDraft: (String) -> Unit = { k -> if (k == key && view != null) showDraft() }

    private val draft: T3Draft get() = T3Drafts.get(requireContext(), key)

    private val machines: List<T3ProjectMachine> get() = project?.machines.orEmpty()

    /** The machine the update goes to: the one picked, else the project's default */
    private fun machineOf(d: T3Draft): T3ProjectMachine? =
        d.environmentId?.let { env -> machines.firstOrNull { it.environmentId == env } } ?: project?.defaultMachine

    private val target: T3Target
        get() {
            val m = machineOf(draft)
            return T3Target(key, m?.environmentId, m?.projectId ?: projectId, reply = false, title = projectTitle)
        }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        project = project(context, projectId)
        line = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            setTextColor(T3Colors.AMBER)
            setPadding(24.dpToPx(), 2.dpToPx(), 24.dpToPx(), 12.dpToPx())
            maxLines = 2
            setOnClickListener { openAdded() }
        }
        val shot = app.olauncher.ui.t3ui.RecentShotView(context).also { shotView = it }
        shot.bind(this, shotAccess, { key }, {})
        bar = ComposeBar(context).apply {
            hint = getString(R.string.t3_text_hint)
            micHost = this@T3NewUpdateFragment
            onTextChanged = {
                handler.removeCallbacks(saveSoon)
                handler.postDelayed(saveSoon, SAVE_DELAY_MS)
            }
            onSend = { send() }
            onStopAndSend = { voiceSend() }
            val to = key
            val args = Bundle(requireArguments())
            keepsWords({ to }) { R.id.t3NewUpdateFragment to args }
            actions = { holdActions() }
        }
        // Tapping the empty page puts the cursor in the box
        val space = View(context).apply { setOnClickListener { bar.box.requestFocus(); showKeyboard() } }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 48.dpToPx(), 0, 0)
            addView(pageHeader(context, ProjectArt.T3, projectTitle) { close() }.holdOpens(this@T3NewUpdateFragment) {
                Routes.itemSettings(this@T3NewUpdateFragment, Routes.SETTINGS_PROJECTS, "t3").takeIf { app.olauncher.helper.Lists.on(context) }
            },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(LinearLayout(context).apply {
                gravity = Gravity.BOTTOM
                addView(line, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(shot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = 18.dpToPx() })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(space, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        // The keyboard takes the bottom of the page: the box and arrow ride on top of it
        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            view.updatePadding(bottom = (maxOf(ime, bars) - (if (ime > 0) 12 else 0).dpToPx()).coerceAtLeast(0))
            insets
        }
        val page = FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            addView(content)
        }
        showDraft()
        return PullDismissLayout(context).apply {
            addView(page)
            onDismiss = { if (isAdded) close() }
            pullUpTo(this@T3NewUpdateFragment) { DataLists.route(requireContext(), T3Lists.PROJECTS) }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // A fresh page with nothing typed: straight into the box
        if (savedInstanceState == null && draft.text.isEmpty()) view.post { if (view.isAttachedToWindow) { bar.box.requestFocus(); showKeyboard() } }
        // The agent's name for the line and the menu
        prefetchModels()
    }

    override fun onStart() {
        super.onStart()
        shotView?.refresh()
        T3Drafts.addListener(onDraft)
        T3VoiceSend.showing(key, onLateWords)
        showDraft()
    }

    override fun onStop() {
        T3Drafts.removeListener(onDraft)
        T3VoiceSend.gone(key, onLateWords)
        super.onStop()
    }

    private fun showKeyboard() {
        val imm = requireContext().getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        imm?.showSoftInput(bar.box, 0)
    }

    /** Draws the draft: the line, and the text when it changed elsewhere (shared in, sent, brought back) */
    private fun showDraft() {
        val d = draft
        if (d.text != savedText && d.text != bar.text) bar.text = d.text
        savedText = d.text
        val m = machineOf(d)
        val machine = m?.machine?.takeIf { d.environmentId != null && d.environmentId != project?.defaultMachine?.environmentId }
        val text = t3DraftLine(requireContext(), d, machine)
        line.text = text
        line.visibility = if (text == null) View.GONE else View.VISIBLE
        bar.menu?.refresh()
    }

    private fun saveText() {
        handler.removeCallbacks(saveSoon)
        if (view == null || sending) return
        val text = bar.text
        savedText = text
        T3Drafts.update(requireContext(), key) { it.copy(text = text) }
    }

    private fun openAdded() {
        saveText()
        Nav.open(this, DataLists.route(requireContext(), T3Lists.ADDED, target.key))
    }

    private fun close() {
        saveText()
        bar.box.hideKeyboard()
        findNavController().popBackStack()
    }

    // --- The hold menu ---

    private fun holdActions(): List<HoldAction> {
        val context = requireContext()
        saveText()
        val pickers = T3Pickers.of(this)
        fun update(change: (T3Draft) -> T3Draft) {
            T3Drafts.update(context, key, change)
            showDraft()
        }
        val machineLabel = {
            val m = machineOf(draft)
            val name = m?.machine?.ifBlank { null } ?: "T3"
            getString(R.string.t3p_machine, if (m != null && !m.online) getString(R.string.t3p_machine_offline, name) else name)
        }
        return listOf(
            HoldAction({ getString(R.string.t3p_quiz_first) }, T3Icons.QUESTION, keepOpen = true, on = { draft.quizFirst }, key = "quizFirst") {
                update { it.copy(quizFirst = !it.quizFirst) }
            },
            HoldAction(getString(R.string.t3p_attach_file), T3PageIcons.PAPERCLIP, key = "attachFile") { saveText(); pickers?.pickFiles(key) },
            HoldAction(getString(R.string.t3p_take_photo), T3PageIcons.CAMERA, key = "takePhoto") { saveText(); pickers?.takePhoto(key) },
            HoldAction(getString(R.string.t3p_attach_image), T3PageIcons.IMAGE, key = "attachImage") { saveText(); pickers?.pickImages(key) },
            HoldAction(getString(R.string.t3p_screenshots), T3PageIcons.SCREENSHOT, key = "screenshots") { saveText(); ScreenshotsPage.open(this, shotAccess, key) },
            HoldAction(machineLabel, StatIcons.LAPTOP, keepOpen = true, key = "machine") { cycleMachine() },
            HoldAction({ agentLabel() }, T3PageIcons.AGENT, key = "agent") { pickAgentHere() },
            HoldAction({ getString(R.string.t3p_size, sizeLabel(context, draft.size)) }, T3PageIcons.SIZE, keepOpen = true, key = "size") {
                update { it.copy(size = it.size.next) }
            },
            HoldAction(getString(R.string.t3p_skills), T3PageIcons.SKILL, key = "skills") {
                saveText()
                Nav.open(this, DataLists.route(context, T3Lists.SKILLS, target.key))
            },
        )
    }

    private fun agentLabel(): String {
        val d = draft
        val t = target
        val name = d.model?.name ?: T3MachineInfo.cachedModels(t.env, t.projectId)?.default?.name
        return if (name == null) getString(R.string.t3p_agent) else getString(R.string.t3p_agent_is, T3DraftRules.agentName(name))
    }

    private fun prefetchModels() {
        val app = requireContext().applicationContext
        val t = target
        val project = t.projectId ?: return
        thread(name = "t3-models") {
            runCatching { T3MachineInfo.models(app, t.env, project) }
            handler.post { if (view != null) bar.menu?.refresh() }
        }
    }

    /** The next machine that has the project; the agent goes back to the default and skills the new one lacks go */
    private fun cycleMachine() {
        val list = machines
        if (list.size < 2) return
        val context = requireContext()
        val now = machineOf(draft)
        val next = list[(list.indexOfFirst { it.environmentId == now?.environmentId } + 1) % list.size]
        val env = next.environmentId.takeIf { it != project?.defaultMachine?.environmentId }
        T3Drafts.update(context, key) { it.copy(environmentId = env, model = null) }
        showDraft()
        prefetchModels()
        val app = context.applicationContext
        thread(name = "t3-skills") {
            val have = runCatching { T3MachineInfo.skills(app, next.environmentId, next.projectId) }.getOrNull() ?: return@thread
            T3Drafts.update(app, key) { d ->
                val missing = T3DraftRules.skillsMissing(d, have)
                if (missing.isEmpty() || machineOf(d)?.environmentId != next.environmentId) d
                else d.copy(added = d.added.filterNot { it.isSkill && it.name in missing })
            }
        }
    }

    private fun pickAgentHere() {
        val t = target
        val m = machineOf(draft)
        pickAgent(t.env, t.projectId ?: projectId, draft.model, m?.machine.orEmpty()) { picked ->
            if (view == null) return@pickAgent
            T3Drafts.update(requireContext(), key) { it.copy(model = picked) }
            showDraft()
        }
    }

    // --- Sending ---

    private fun voiceSend() {
        val app = requireContext().applicationContext
        if (sending || !T3VoiceSend.on(app) || !T3Store(app).signedIn) return bar.stopThenSend()
        saveText()
        val d = draft
        val m = machineOf(d)
        val out = T3Outgoing(
            id = UUID.randomUUID().toString(), reply = false, draftKey = key, title = projectTitle, draft = d,
            environmentId = m?.environmentId, machine = m?.machine.orEmpty(), projectId = m?.projectId ?: projectId,
            projectTitle = projectTitle, iconId = project?.iconId, at = System.currentTimeMillis(),
        )
        val page = findNavController().currentDestination?.id?.let { it to Bundle(requireArguments()) }
        sending = true
        T3VoiceSend.send(app, out, page) { o, outcome, failure -> if (outcome != T3SendOutcome.SENT) sent(app, o, outcome, failure) }
        bar.text = ""
        savedText = ""
        bar.box.hideKeyboard()
        findNavController().popBackStack()
    }

    private fun send() {
        if (sending) return
        saveText()
        val context = requireContext()
        val app = context.applicationContext
        val d = draft
        if (!d.canSend) return
        if (!T3Store(app).signedIn) return t3SignIn { }
        val m = machineOf(d)
        val out = T3Outgoing(
            id = UUID.randomUUID().toString(), reply = false, draftKey = key, title = projectTitle, draft = d,
            environmentId = m?.environmentId, machine = m?.machine.orEmpty(), projectId = m?.projectId ?: projectId,
            projectTitle = projectTitle, iconId = project?.iconId, at = System.currentTimeMillis(),
        )
        // The draft moves into the send (its files with it); a failure puts it back
        T3Drafts.update(app, key) { T3Draft() }
        // Stays true: the page leaves now, and saveText must not write over the draft a refusal puts back
        sending = true
        T3Outbox.send(app, out) { outcome, failure -> sent(app, out, outcome, failure) }
        bar.text = ""
        savedText = ""
        bar.box.hideKeyboard()
        findNavController().popBackStack()
    }

    private fun sent(app: android.content.Context, out: T3Outgoing, outcome: T3SendOutcome, failure: T3Failure?) {
        when (outcome) {
            T3SendOutcome.SENT -> app.showToast(app.getString(R.string.t3_started))
            T3SendOutcome.WAIT -> app.showToast(T3QueueRows.waitingWords(app, out))
            T3SendOutcome.REFUSED -> app.showToast(failure?.message?.takeIf { failure.status != 0 } ?: app.getString(R.string.t3_cant_reach))
        }
    }

    override fun onPause() {
        saveText()
        super.onPause()
    }

    override fun onDestroyView() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroyView()
    }
}
