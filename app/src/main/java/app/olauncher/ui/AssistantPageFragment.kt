package app.olauncher.ui

import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.copyToClipboard
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.hideKeyboard
import app.olauncher.helper.showToast
import app.olauncher.t3.AssistantChat
import app.olauncher.t3.AssistantFace
import app.olauncher.t3.AssistantMessage
import app.olauncher.t3.AssistantThreadLink
import app.olauncher.t3.T3Assistant
import app.olauncher.t3.T3AssistantSend
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Draft
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Files
import app.olauncher.t3.T3OutState
import app.olauncher.t3.T3Outbox
import app.olauncher.t3.T3Outgoing
import app.olauncher.t3.T3SendOutcome
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3VoiceSend
import app.olauncher.ui.t3ui.AssistantFaceView
import app.olauncher.ui.t3ui.ComposeBar
import app.olauncher.ui.t3ui.HoldAction
import app.olauncher.ui.t3ui.MarkdownView
import app.olauncher.ui.t3ui.ReplyMediaContext
import app.olauncher.ui.t3ui.ReplyMediaViews
import app.olauncher.ui.t3ui.ScreenshotAccess
import app.olauncher.ui.t3ui.ScreenshotsPage
import app.olauncher.ui.t3ui.T3Colors
import java.io.File
import java.util.Date
import java.util.UUID
import kotlin.concurrent.thread

class AssistantPageFragment : Fragment() {
    private val t3Text = app.olauncher.ui.t3ui.T3TextContext()
    override fun getContext(): android.content.Context? = t3Text.of(super.getContext())

    companion object {
        private const val SAVE_DELAY_MS = 600L
        private const val SLOW_MS = 10_000L
        private const val FAST_MS = 3_000L
        private const val KEY = T3AssistantSend.DRAFT_KEY

        internal fun route() = NavRoute(R.id.assistantFragment, bundleOf(), "assistant")

        internal fun settingsPath() = T3SettingsLists.groupPath("assistant")
    }

    private lateinit var bar: ComposeBar
    private lateinit var line: TextView
    private lateinit var face: AssistantFaceView
    private lateinit var title: TextView
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var composeHost: View
    private val shotAccess = ScreenshotAccess(this)
    private var shotView: app.olauncher.ui.t3ui.RecentShotView? = null
    private var sending = false
    private var savedText: String? = null
    private var started = false
    private var unavailable = false
    private var shownSig: Any? = null
    private var stick = false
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
    private val onDraft: (String) -> Unit = { k -> if (k == KEY && view != null) showDraft() }
    private val onStore: () -> Unit = { if (view != null) render() }
    private var pollGen = 0
    private val poll = object : Runnable {
        override fun run() {
            if (!started) return
            val gen = pollGen
            val app = context?.applicationContext ?: return
            thread(name = "t3-assistant-poll") {
                val result = T3AssistantStore.refresh(app)
                handler.post {
                    if (view == null || gen != pollGen) return@post
                    unavailable = result !is T3AssistantStore.Result.Fresh
                    render()
                    val chat = T3AssistantStore.chat(app)
                    val quick = chat?.answering == true || chat?.chat?.any { it.fromUser && it.answer == "waiting" } == true || T3Outbox.list(app).any { it.assistant && it.state != T3OutState.NOT_SENT }
                    handler.postDelayed(this, if (quick) FAST_MS else SLOW_MS)
                }
            }
        }
    }

    private val draft: T3Draft get() = T3Drafts.get(requireContext(), KEY)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        face = AssistantFaceView(context).apply { this.ink = ink }
        title = TextView(context, null, 0, R.style.TextLarge).apply {
            textSize = Style.TEXT_LARGE
            setTextColor(ink)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24.dpToPx(), 0, 20.dpToPx(), 12.dpToPx())
            addView(face, LinearLayout.LayoutParams(30.dpToPx(), 30.dpToPx()).apply { marginEnd = 14.dpToPx() })
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            setOnLongClickListener {
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                saveText()
                Nav.open(this@AssistantPageFragment, Routes.itemSettings(this@AssistantPageFragment, SettingsFragment.PROJECTS, settingsPath()))
                true
            }
        }
        status = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_SMALL
            setTextColor(ColorUtils.setAlphaComponent(ink, 150))
            setPadding(24.dpToPx(), 0, 24.dpToPx(), 6.dpToPx())
            visibility = View.GONE
        }
        list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dpToPx(), 4.dpToPx(), 16.dpToPx(), 12.dpToPx())
            addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                val before = oldBottom - oldTop
                if (before > 0 && bottom - top > before && before - (scroll.height + scroll.scrollY) < 80.dpToPx()) toBottom()
            }
        }
        scroll = ScrollView(context).apply {
            isFillViewport = true
            addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setOnClickListener { focusBox() }
            addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                val before = oldBottom - oldTop
                if (before > 0 && bottom - top < before && list.bottom - (before + scrollY) < 80.dpToPx()) toBottom()
            }
        }
        line = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            setTextColor(T3Colors.AMBER)
            setPadding(24.dpToPx(), 2.dpToPx(), 24.dpToPx(), 8.dpToPx())
            maxLines = 2
            setOnClickListener {
                saveText()
                Nav.open(this@AssistantPageFragment, DataLists.route(requireContext(), T3Lists.ADDED, KEY))
            }
        }
        val shot = app.olauncher.ui.t3ui.RecentShotView(context).also { shotView = it }
        shot.bind(this, shotAccess, { KEY }, {})
        bar = ComposeBar(context).apply {
            hint = getString(R.string.t3p_reply_hint)
            micHost = this@AssistantPageFragment
            onTextChanged = {
                handler.removeCallbacks(saveSoon)
                handler.postDelayed(saveSoon, SAVE_DELAY_MS)
            }
            onSend = { send() }
            onStopAndSend = { voiceSend() }
            keepsWords({ KEY }) { R.id.assistantFragment to Bundle() }
            actions = { holdActions() }
        }
        composeHost = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                gravity = Gravity.BOTTOM
                addView(line, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(shot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = 18.dpToPx() })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 48.dpToPx(), 0, 0)
            addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(composeHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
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
        render()
        return PullDismissLayout(context).apply {
            addView(page)
            onDismiss = { if (isAdded) close() }
            pullUpTo(this@AssistantPageFragment) { ProjectFolders.route(requireContext(), "t3") }
        }
    }

    override fun onStart() {
        super.onStart()
        started = true
        app.olauncher.helper.FilePicking.active = false
        T3Drafts.addListener(onDraft)
        T3VoiceSend.showing(KEY, onLateWords)
        T3AssistantStore.addListener(onStore)
        shotView?.refresh()
        showDraft()
        render()
        pollGen++
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    override fun onStop() {
        started = false
        pollGen++
        handler.removeCallbacks(poll)
        T3Drafts.removeListener(onDraft)
        T3VoiceSend.gone(KEY, onLateWords)
        T3AssistantStore.removeListener(onStore)
        super.onStop()
    }

    override fun onPause() {
        saveText()
        super.onPause()
    }

    override fun onDestroyView() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroyView()
    }

    private fun atBottom() = scroll.childCount == 0 || scroll.getChildAt(0).bottom - (scroll.height + scroll.scrollY) < 80.dpToPx()

    private fun toBottom() {
        scroll.doOnPreDraw { scroll.scrollTo(0, (list.bottom - scroll.height).coerceAtLeast(0)) }
        scroll.invalidate()
    }

    private fun focusBox() {
        if (composeHost.visibility != View.VISIBLE) return
        bar.box.requestFocus()
        requireContext().getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.showSoftInput(bar.box, 0)
    }

    private fun close() {
        saveText()
        bar.box.hideKeyboard()
        findNavController().popBackStack()
    }

    private fun showDraft() {
        val d = draft
        if (d.text != savedText && d.text != bar.text) bar.text = d.text
        savedText = d.text
        val words = t3DraftLine(requireContext(), d, null)
        line.text = words
        line.visibility = if (words == null) View.GONE else View.VISIBLE
        bar.menu?.refresh()
    }

    private fun saveText() {
        handler.removeCallbacks(saveSoon)
        if (view == null || sending) return
        val text = bar.text
        savedText = text
        T3Drafts.update(requireContext(), KEY) { it.copy(text = text) }
    }

    private fun render() {
        val context = context ?: return
        val app = context.applicationContext
        val chat = T3AssistantStore.chat(app)
        val inbox = T3AssistantStore.inboxRow(app)
        face.face = AssistantFace.orDefault(T3Assistant.faceNow(chat, inbox))
        title.text = T3Assistant.nameOf(chat, inbox)
        composeHost.visibility = if (T3Assistant.showsSendBox(chat)) View.VISIBLE else View.GONE
        showStatus(chat)
        val held = T3Outbox.list(app).filter { it.assistant }
        val sig = listOf(chat?.chat?.map { listOf(it.id, it.read, it.answer, it.text, it.pictures) }, chat?.environmentId, chat?.answering, chat?.fixing,
            held.map { listOf(it.id, it.state, it.error, T3QueueRows.hint(app, it)) }, face.face)
        if (sig == shownSig) return
        val first = shownSig == null
        shownSig = sig
        val rows = T3Assistant.rows(chat?.chat.orEmpty(), held, System.currentTimeMillis()) { java.util.TimeZone.getDefault().getOffset(it).toLong() }
        val atBottom = atBottom()
        list.removeAllViews()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        rows.forEach { row ->
            when (row) {
                is T3Assistant.Row.Stamp -> list.addView(stamp(row.at, ink))
                is T3Assistant.Row.Bubble -> list.addView(bubble(row.message, chat?.environmentId, ink))
                is T3Assistant.Row.Held -> list.addView(heldBubble(row.out, ink))
            }
        }
        if (chat?.answering == true) list.addView(note(getString(R.string.t3s_working), ink))
        chat?.fixing?.takeIf { it.isNotBlank() }?.let { list.addView(note(it, ink)) }
        if (first || atBottom || stick) toBottom()
        stick = false
        markRead(chat)
    }

    private var readSent: String? = null

    private fun markRead(chat: AssistantChat?) {
        if (!started || chat == null) return
        val last = T3Assistant.lastAssistant(chat.chat) ?: return
        if (T3Assistant.unreadIds(chat.chat).isEmpty() || readSent == last.id) return
        readSent = last.id
        val app = requireContext().applicationContext
        thread(name = "t3-assistant-read") { T3AssistantStore.markRead(app, last.id) }
    }

    private fun showStatus(chat: AssistantChat?) {
        val context = requireContext()
        val machine = chat?.machine?.takeIf { it.isNotBlank() }
        val availability = T3Assistant.availabilityNow(chat, System.currentTimeMillis())
        val words = when {
            chat?.enabled == false -> getString(R.string.off)
            availability == "restarting" -> machine?.let { getString(R.string.t3_machine_restarting, it) } ?: getString(R.string.t3_restarting)
            availability == "offline" || unavailable -> machine?.let { getString(R.string.t3_machine_offline, it) } ?: getString(R.string.t3_offline)
            else -> null
        }
        status.text = words
        status.visibility = if (words == null) View.GONE else View.VISIBLE
        if (!T3Store(context).signedIn) {
            status.text = getString(R.string.t3_sign_in)
            status.visibility = View.VISIBLE
        }
    }

    private fun stamp(at: Long, ink: Int): View {
        val context = requireContext()
        val now = System.currentTimeMillis()
        val offset = { t: Long -> java.util.TimeZone.getDefault().getOffset(t).toLong() }
        val day = when {
            T3Assistant.sameDay(at, now, offset(at), offset(now)) -> getString(R.string.t3a_today)
            T3Assistant.sameDay(at, now - 24L * 60 * 60 * 1000, offset(at), offset(now)) -> getString(R.string.t3a_yesterday)
            else -> DateFormat.format("EEE d MMM", Date(at)).toString()
        }
        val time = DateFormat.getTimeFormat(context).format(Date(at)).lowercase()
        return TextView(context, null, 0, R.style.TextSmall).apply {
            text = "$day, $time"
            textSize = Style.TEXT_SMALL
            gravity = Gravity.CENTER
            setTextColor(ColorUtils.setAlphaComponent(ink, 130))
            setPadding(0, 14.dpToPx(), 0, 6.dpToPx())
        }
    }

    private fun note(text: String, ink: Int) = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = Style.TEXT_SMALL
        setTextColor(ColorUtils.setAlphaComponent(ink, 150))
        setPadding(6.dpToPx(), 10.dpToPx(), 0, 0)
    }

    private fun bubbleBox(user: Boolean, ink: Int): LinearLayout {
        val context = requireContext()
        val wide = (resources.displayMetrics.widthPixels * 0.14f).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = 18.dpToPx().toFloat()
                setColor(if (user) ColorUtils.setAlphaComponent(T3Colors.AMBER, 80) else ColorUtils.setAlphaComponent(ink, 30))
            }
            setPadding(14.dpToPx(), 10.dpToPx(), 14.dpToPx(), 10.dpToPx())
            tag = wide
        }
    }

    private fun wrap(box: View, user: Boolean): View {
        val wide = (resources.displayMetrics.widthPixels * 0.14f).toInt()
        return FrameLayout(requireContext()).apply {
            setPadding(if (user) wide else 0, 6.dpToPx(), if (user) 0 else wide, 0)
            addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, if (user) Gravity.END else Gravity.START))
        }
    }

    private fun words(box: LinearLayout, text: String, ink: Int, select: Boolean = true) {
        box.addView(MarkdownView(requireContext()).apply {
            this.ink = ink
            accent = T3Colors.AMBER
            selectable = select
            setMarkdown(text)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun small(text: String, color: Int, top: Int = 6): TextView = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = Style.TEXT_SMALL
        setTextColor(color)
        setPadding(0, top.dpToPx(), 0, 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun fileNames(box: LinearLayout, names: List<String>) = names.forEach { name ->
        box.addView(small(name, T3Colors.AMBER).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
    }

    private fun pictures(box: LinearLayout, m: AssistantMessage, env: String?, ink: Int) {
        val rc = ReplyMediaContext(env, T3Assistant.ROUTE_KEY, m.id, m.pictures) { file, _ -> askAbout(file) }
        m.pictures.forEach { p ->
            box.addView(ReplyMediaViews.view(requireContext(), rc, p, T3Colors.AMBER, ink),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    if (box.childCount > 0) topMargin = 8.dpToPx()
                })
        }
    }

    private fun askAbout(file: File) {
        val app = requireContext().applicationContext
        saveText()
        thread(name = "t3-ask") {
            val result = T3Files.copy(app, Uri.fromFile(file), T3Drafts.get(app, KEY))
            T3Pickers.add(app, KEY, result)
            T3Pickers.report(app, listOf(result))
        }
        focusBox()
    }

    private fun bubble(m: AssistantMessage, env: String?, ink: Int): View {
        val box = bubbleBox(m.fromUser, ink)
        if (m.text.isNotBlank()) words(box, m.text, ink)
        if (!m.fromUser) pictures(box, m, env, ink)
        fileNames(box, m.files)
        m.threads.forEach { t ->
            box.addView(small(t.title.ifBlank { t.threadId }, T3Colors.AMBER, 8).apply { setOnClickListener { openThread(t) } })
        }
        if (m.fromUser && m.answer == "failed" && m.text.isNotBlank() && !sentAgain(m)) {
            box.addView(small(getString(R.string.t3a_send_again), T3Colors.AMBER, 8).apply { setOnClickListener { sendAgain(m) } })
        }
        return wrap(box, m.fromUser).also { v ->
            v.setOnLongClickListener {
                if (m.text.isNotBlank()) requireContext().copyToClipboard(m.text)
                true
            }
        }
    }

    private fun heldBubble(o: T3Outgoing, ink: Int): View {
        val box = bubbleBox(true, ink)
        box.alpha = 0.6f
        if (o.draft.text.isNotBlank()) words(box, o.draft.text, ink, select = false)
        fileNames(box, o.draft.files.map { it.name })
        val failed = o.state == T3OutState.NOT_SENT
        val state = if (failed && !o.error.isNullOrBlank()) getString(R.string.t3_not_sent_why, o.error) else T3QueueRows.hint(requireContext(), o)
        val column = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(small(state, ColorUtils.setAlphaComponent(ink, 170), 4).apply { setPadding(0, 4.dpToPx(), 6.dpToPx(), 0) })
            if (failed) addView(small(getString(R.string.t3a_send_again), T3Colors.AMBER, 0).apply {
                setPadding(16.dpToPx(), 8.dpToPx(), 6.dpToPx(), 8.dpToPx())
                setOnClickListener {
                    T3Outbox.retry(requireContext(), o.id)
                    renderNow()
                }
            })
        }
        val view = wrap(column, true)
        view.setOnLongClickListener {
            T3QueueRows.confirmCancel(requireContext(), o.id) { renderNow() }
            true
        }
        return view
    }

    private fun renderNow() {
        shownSig = null
        if (view != null) render()
    }

    private fun openThread(t: AssistantThreadLink) {
        saveText()
        T3Open.thread(this, t.environmentId, t.threadId)
    }

    private fun againId(m: AssistantMessage) = "again-${m.id}"

    private fun sentAgain(m: AssistantMessage): Boolean {
        val app = requireContext().applicationContext
        val id = againId(m)
        return T3AssistantStore.chat(app)?.chat?.any { it.clientRequestId == id } == true || T3Outbox.get(app, id) != null
    }

    private fun sendAgain(m: AssistantMessage) {
        val app = requireContext().applicationContext
        if (m.files.isNotEmpty()) {
            saveText()
            T3Drafts.update(app, KEY) { it.copy(text = T3VoiceSend.join(it.text, m.text)) }
            return focusBox()
        }
        val chat = T3AssistantStore.chat(app)
        T3Outbox.put(app, T3AssistantSend.outgoing(againId(m), m.text, chat?.machine.orEmpty(), chat?.environmentId).copy(state = T3OutState.WAITING))
        T3Outbox.drainSoon(app)
        stick = true
        renderNow()
    }

    private fun holdActions(): List<HoldAction> {
        val pickers = T3Pickers.of(this)
        saveText()
        return listOf(
            HoldAction(getString(R.string.t3p_attach_file), T3PageIcons.PAPERCLIP, key = "attachFile") { saveText(); pickers?.pickFiles(KEY) },
            HoldAction(getString(R.string.t3p_take_photo), T3PageIcons.CAMERA, key = "takePhoto") { saveText(); pickers?.takePhoto(KEY) },
            HoldAction(getString(R.string.t3p_attach_image), T3PageIcons.IMAGE, key = "attachImage") { saveText(); pickers?.pickImages(KEY) },
            HoldAction(getString(R.string.t3p_screenshots), T3PageIcons.SCREENSHOT, key = "screenshots") { saveText(); ScreenshotsPage.open(this, shotAccess, KEY) },
            HoldAction(getString(R.string.t3p_copy_all), T3PageIcons.COPY, key = "copyAll") {
                val text = T3AssistantStore.chat(requireContext())?.let { c -> T3Assistant.visible(c.chat, System.currentTimeMillis()).map { it.text }.filter { it.isNotBlank() }.joinToString("\n\n") }.orEmpty()
                MarkdownView.copy(requireContext(), text)
            },
        )
    }

    private fun outgoing(d: T3Draft): T3Outgoing {
        val app = requireContext().applicationContext
        val chat = T3AssistantStore.chat(app)
        return T3AssistantSend.outgoing(UUID.randomUUID().toString(), d.text, chat?.machine.orEmpty(), chat?.environmentId, d).copy(state = T3OutState.SENDING)
    }

    private fun send() {
        if (sending) return
        saveText()
        val app = requireContext().applicationContext
        val d = draft
        if (!d.canSend) return
        if (!T3Store(app).signedIn) return t3SignIn { }
        val out = outgoing(d)
        T3Drafts.update(app, KEY) { T3Draft() }
        sending = true
        T3Outbox.send(app, out, unreachableWaits = true) { outcome, failure ->
            sending = false
            sent(app, outcome, failure)
        }
        bar.text = ""
        savedText = ""
        stick = true
        renderNow()
    }

    private fun voiceSend() {
        val app = requireContext().applicationContext
        if (sending || !T3VoiceSend.on(app) || !T3Store(app).signedIn) return bar.stopThenSend()
        saveText()
        val out = outgoing(draft)
        val page = R.id.assistantFragment to Bundle()
        stick = true
        T3VoiceSend.send(app, out, page) { _, outcome, failure ->
            stick = true
            sent(app, outcome, failure)
        }
        bar.text = ""
        savedText = ""
    }

    private fun sent(app: android.content.Context, outcome: T3SendOutcome, failure: T3Failure?) {
        when (outcome) {
            T3SendOutcome.SENT -> {}
            T3SendOutcome.WAIT -> {}
            T3SendOutcome.REFUSED -> {
                app.showToast(failure?.message?.takeIf { failure.status != 0 } ?: app.getString(R.string.t3_cant_reach))
            }
        }
        renderNow()
        T3AssistantStore.refreshSoon(app)
    }
}
