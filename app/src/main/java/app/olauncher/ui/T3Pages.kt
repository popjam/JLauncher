package app.olauncher.ui

import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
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
import app.olauncher.t3.T3Files
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3Outbox
import app.olauncher.t3.T3VoiceSend
import app.olauncher.t3.T3Outgoing
import app.olauncher.t3.T3Pairing
import app.olauncher.t3.T3Sections
import app.olauncher.t3.T3SendOutcome
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Sync
import app.olauncher.ui.t3ui.ComposeBar
import app.olauncher.ui.t3ui.HoldAction
import app.olauncher.ui.t3ui.ScreenshotAccess
import app.olauncher.ui.t3ui.ScreenshotsPage
import app.olauncher.ui.t3ui.MarkdownView
import app.olauncher.ui.t3ui.ReplyMediaContext
import app.olauncher.t3.T3Detect
import app.olauncher.ui.t3ui.T3Colors
import java.util.UUID
import app.olauncher.t3.T3OldMail
import kotlin.concurrent.thread

// T3's own pages: the summary of a finished or stopped update (opened from the Inbox or a notification), and signing in.

/**
 * What a stopped or finished update ended with: the short summary (the server's plain-English rewrite) with a card button to
 * show the full text and back, and the Needs you list; a stopped one starts with why. Summary cards (Settings › Projects › T3):
 * everything in one card, or a card per heading of the text shown. Text is selectable; tapping a code block copies it.
 *
 * At the bottom a reply box and arrow continue the thread on its machine (hold the arrow: Quiz me first, Skills, Agent,
 * Attach file, Take photo, Attach image, Copy all), with the amber "N added" line above it. Sending closes the page with a
 * toast; 409 and 404 say why and keep the draft; an offline machine queues it (T3 › Inbox shows it).
 *
 * The item is read from what the phone kept by its key ([T3Drafts.keptItem]), not from the page's arguments. Opening it
 * marks the turn read, so it leaves the Inbox here and on every phone.
 */
class T3SummaryPageFragment : ProjectCardPageFragment() {
    // T3 text size: views built from this context scale their text on top of the main size
    private val t3Text = app.olauncher.ui.t3ui.T3TextContext()
    override fun getContext(): android.content.Context? = t3Text.of(super.getContext())


    companion object {
        private const val KIND = "t3Kind"
        private const val THREAD = "t3Thread"
        private const val TURN = "t3Turn"
        private const val TITLE = "t3Title"
        private const val ENV = "t3Env"
        internal const val KEY = "t3Key"
        private const val ONGOING = "t3Ongoing"
        internal const val OLD = "t3Old"
        private const val SAVE_DELAY_MS = 600L

        /** Keeps [item] (the page reads it back by key) and gives its page */
        internal fun route(context: Context, item: T3Item, old: Boolean = false): NavRoute {
            T3Drafts.keepItem(context, item)
            val route = route(item.kind, item.threadId, item.turnId, item.title, item.environmentId, item.key, item.ongoing)
            if (old) route.args.putBoolean(OLD, true)
            return route
        }

        /** The page of an item already kept (a queued reply reopened) */
        internal fun route(kind: T3Kind, threadId: String, turnId: String?, title: String, env: String?, key: String, ongoing: Boolean = false) =
            NavRoute(R.id.t3SummaryFragment, bundleOf(KIND to kind.wire, THREAD to threadId, TURN to turnId, TITLE to title, ENV to env, KEY to key,
                ONGOING to ongoing), title)
    }

    override val projectId = ProjectRegistry.T3
    override val folderPath get() = if (requireArguments().getBoolean(OLD)) "t3/old" else "t3/inbox"
    override val title get() = requireArguments().getString(TITLE).orEmpty()
    // A reply that only reports work still going on gets a clock, not the tick of a finished one
    override val icon get() = when {
        requireArguments().getString(KIND) == T3Kind.STOPPED.wire -> StatIcons.CROSS
        requireArguments().getBoolean(ONGOING) -> FolderIcons.CLOCK
        else -> StatIcons.CHECK
    }
    override val arrangeName = "page.t3.summary"
    override val scrollKey: String? get() = requireArguments().getString(THREAD) + "/" + requireArguments().getString(TURN)

    private val itemKey get() = requireArguments().getString(KEY).orEmpty()
    private val threadId get() = requireArguments().getString(THREAD).orEmpty()
    private val draftKey get() = T3Drafts.replyKey(threadId)

    private var markedRead = false
    private var full = false
    private var item: T3Item? = null
    private var bar: ComposeBar? = null
    private var line: TextView? = null
    private val shotAccess = ScreenshotAccess(this)
    private var shotView: app.olauncher.ui.t3ui.RecentShotView? = null
    private var sending = false
    private var savedText: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private val saveSoon = Runnable { saveText() }
    private val onDraft: (String) -> Unit = { k -> if (k == draftKey && view != null) showDraft() }

    private fun item(): T3Item? = item ?: requireContext().let { c -> T3Drafts.keptItem(c, itemKey) ?: T3Sync.byKey(c, itemKey) ?: T3OldMail.byKey(c, itemKey) }?.also { item = it }

    private val target: T3Target
        get() {
            val i = item()
            return T3Target(draftKey, i?.environmentId ?: requireArguments().getString(ENV), i?.projectId, reply = true, title = title)
        }

    /** The text shown: the short one unless Show full (or there's none) */
    private fun shown(i: T3Item): String? = if (full) i.message ?: i.shortMessage else i.summaryText

    /** Whether there's a short one to switch from and to */
    private fun hasShort(i: T3Item) = !i.shortMessage.isNullOrBlank() && !i.message.isNullOrBlank() && i.shortMessage != i.message

    override fun ownCards() {
        val context = requireContext()
        val i = item()
        val stopped = (i?.kind?.wire ?: requireArguments().getString(KIND)) == T3Kind.STOPPED.wire
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val perHeading = T3Drafts.perHeading(context)
        val text = i?.let(::shown)
        val sections = if (perHeading && text != null) T3Sections.split(text) else listOf(null to text.orEmpty())
        // Text that opens with a heading: the first card is that heading's (a stopped run's reason still leads)
        val leadHeading = sections.firstOrNull()?.first?.takeIf { !(stopped && i?.reason != null) }
        val first = Card(leadHeading ?: getString(when {
            stopped -> R.string.t3_stopped_card
            i?.ongoing == true -> R.string.t3_ongoing_card
            else -> R.string.t3_summary
        }))

        fun body(card: Card) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }.also { card.addBody(it) }
        fun LinearLayout.paragraph(card: Card, words: String, alpha: Int = 255, top: Int = 0) = addView(card.textView(Style.TEXT_BODY, alpha).apply {
            this.text = words
            updatePadding(top = top.dpToPx())
            setLineSpacing(2.dpToPx().toFloat(), 1f)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // The reply's pictures and files, and when it was sent (numbers, places and dates in it become links)
        val media = i?.let { ReplyMediaContext.of(it) { file, _ -> askAbout(file) } }
        val sent = T3Detect.sentAt(i?.at)
        val replyViews = ArrayList<MarkdownView>()
        // The agent's text is Markdown: drawn formatted, selectable
        fun LinearLayout.markdown(md: String, top: Int, reply: Boolean = true) = MarkdownView(context).apply {
            this.ink = ink
            accent = ProjectRegistry.T3_AMBER
            selectable = true
            if (reply) {
                this.media = media
                detectFrom = sent
                replyViews += this
            }
            setMarkdown(md)
            updatePadding(top = top.dpToPx())
        }.also { addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }

        val firstBody = body(first)
        if (stopped) i?.reason?.let { firstBody.paragraph(first, it) }
        sections.forEachIndexed { n, (heading, md) ->
            if (n == 0 && heading == leadHeading) {
                if (md.isNotBlank()) firstBody.markdown(md, top = if (firstBody.childCount > 0) 10 else 0)
            } else {
                body(Card(heading.orEmpty())).markdown(md, top = 0)
            }
        }
        // Pictures and files the text shown doesn't place (all of them in the short view): after it, in the reply's order
        if (media != null && media.media.isNotEmpty()) {
            val placed = replyViews.flatMap { it.placed }.toSet()
            val rest = media.media.filter { it.source !in placed }
            if (rest.isNotEmpty()) {
                val host = replyViews.lastOrNull() ?: firstBody.markdown("", top = 0)
                host.appendMedia(rest)
            }
        }
        i?.needsYou?.let { needs ->
            if (perHeading) body(Card(getString(R.string.t3_needs_you))).markdown(needs, top = 0, reply = false)
            else {
                firstBody.paragraph(first, getString(R.string.t3_needs_you), alpha = 150, top = 14)
                firstBody.markdown(needs, top = 2, reply = false)
            }
        }
        if (firstBody.childCount == 0 && sections.size <= 1 && i?.needsYou == null) first.showNote(getString(R.string.t3_no_message))
        if (i != null && hasShort(i)) first.buttons(first.button(getString(if (full) R.string.t3p_show_short else R.string.t3p_show_full)) {
            full = !full
            rebuild()
        })
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val root = super.onCreateView(inflater, container, savedInstanceState)
        val context = requireContext()
        val page = (root as ViewGroup).getChildAt(0) as FrameLayout
        val amber = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            setTextColor(T3Colors.AMBER)
            setPadding(24.dpToPx(), 6.dpToPx(), 24.dpToPx(), 0)
            maxLines = 2
            setOnClickListener {
                saveText()
                Nav.open(this@T3SummaryPageFragment, DataLists.route(context, T3Lists.ADDED, target.key))
            }
        }
        line = amber
        val shot = app.olauncher.ui.t3ui.RecentShotView(context).also { shotView = it }
        shot.bind(this, shotAccess, { draftKey }, {})
        val compose = ComposeBar(context).apply {
            hint = getString(R.string.t3p_reply_hint)
            micHost = this@T3SummaryPageFragment
            onTextChanged = {
                handler.removeCallbacks(saveSoon)
                handler.postDelayed(saveSoon, SAVE_DELAY_MS)
            }
            onSend = { send() }
            onStopAndSend = { voiceSend() }
            actions = { holdActions() }
        }
        bar = compose
        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            addView(LinearLayout(context).apply {
                gravity = Gravity.BOTTOM
                addView(amber, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(shot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = 18.dpToPx() })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(compose, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        page.addView(bottom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        // The cards' scroll view ends above the bar (the page is see-through, so nothing may scroll under it)
        bottom.addOnLayoutChangeListener { v, _, top, _, b, _, oldTop, _, oldB ->
            if (b - top != oldB - oldTop) v.post {
                if (view == null) return@post
                runCatching {
                    val scroll = pageScroll() ?: return@runCatching
                    val lp = scroll.layoutParams as? ViewGroup.MarginLayoutParams ?: return@runCatching
                    if (lp.bottomMargin != v.height) {
                        lp.bottomMargin = v.height
                        scroll.layoutParams = lp
                    }
                }
            }
        }
        // The keyboard takes the bottom of the page: the bar rides on top of it
        ViewCompat.setOnApplyWindowInsetsListener(page) { v, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.updatePadding(bottom = (ime - 12.dpToPx()).coerceAtLeast(0))
            insets
        }
        showDraft()
        return root
    }

    override fun onStart() {
        super.onStart()
        T3Drafts.addListener(onDraft)
        showDraft()
        shotView?.refresh()
    }

    override fun onStop() {
        T3Drafts.removeListener(onDraft)
        super.onStop()
    }

    private fun showDraft() {
        val b = bar ?: return
        val d = T3Drafts.get(requireContext(), draftKey)
        if (d.text != savedText && d.text != b.text) b.text = d.text
        savedText = d.text
        val words = t3DraftLine(requireContext(), d, null)
        line?.text = words
        line?.visibility = if (words == null) View.GONE else View.VISIBLE
        b.menu?.refresh()
    }

    private fun saveText() {
        handler.removeCallbacks(saveSoon)
        val b = bar ?: return
        if (view == null || sending) return
        val text = b.text
        savedText = text
        T3Drafts.update(requireContext(), draftKey) { it.copy(text = text) }
    }

    private fun holdActions(): List<HoldAction> {
        val context = requireContext()
        saveText()
        val pickers = T3Pickers.of(this)
        val draft = { T3Drafts.get(context, draftKey) }
        return listOf(
            HoldAction({ getString(R.string.t3p_quiz_first) }, T3Icons.QUESTION, keepOpen = true, on = { draft().quizFirst }, key = "quizFirst") {
                T3Drafts.update(context, draftKey) { it.copy(quizFirst = !it.quizFirst) }
                showDraft()
            },
            HoldAction(getString(R.string.t3p_attach_file), T3PageIcons.PAPERCLIP, key = "attachFile") { pickers?.pickFiles(draftKey) },
            HoldAction(getString(R.string.t3p_take_photo), T3PageIcons.CAMERA, key = "takePhoto") { pickers?.takePhoto(draftKey) },
            HoldAction(getString(R.string.t3p_attach_image), T3PageIcons.IMAGE, key = "attachImage") { pickers?.pickImages(draftKey) },
            HoldAction(getString(R.string.t3p_screenshots), T3PageIcons.SCREENSHOT, key = "screenshots") { saveText(); ScreenshotsPage.open(this, shotAccess, draftKey) },
            HoldAction({
                val name = draft().model?.name ?: item()?.model?.name
                if (name == null) getString(R.string.t3p_agent) else getString(R.string.t3p_agent_is, T3DraftRules.agentName(name))
            }, T3PageIcons.AGENT, key = "agent") {
                val i = item()
                val t = target
                pickAgent(t.env, t.projectId.orEmpty(), draft().model, i?.machine.orEmpty(), base = i?.model) { picked ->
                    T3Drafts.update(context, draftKey) { it.copy(model = picked) }
                    showDraft()
                }
            },
            HoldAction(getString(R.string.t3p_skills), T3PageIcons.SKILL, key = "skills") { Nav.open(this, DataLists.route(context, T3Lists.SKILLS, target.key)) },
            HoldAction(getString(R.string.t3p_copy_all), T3PageIcons.COPY, key = "copyAll") {
                val i = item() ?: return@HoldAction
                val all = listOfNotNull(i.reason?.takeIf { i.kind == T3Kind.STOPPED }, shown(i), i.needsYou?.let { getString(R.string.t3_needs_you) + "\n" + it })
                    .joinToString("\n\n")
                MarkdownView.copy(context, all)
            },
        )
    }

    /** Ask about it: the reply's picture or file goes into this reply's draft (within its limits) and the box takes focus */
    private fun askAbout(file: java.io.File) {
        val app = requireContext().applicationContext
        val key = draftKey
        thread(name = "t3-ask") {
            val result = T3Files.copy(app, android.net.Uri.fromFile(file), T3Drafts.get(app, key))
            T3Pickers.add(app, key, result)
            T3Pickers.report(app, listOf(result))
        }
        bar?.box?.let { box ->
            box.requestFocus()
            box.post { (box.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.showSoftInput(box, 0) }
        }
    }

    private fun outgoing(d: T3Draft): T3Outgoing {
        val i = item()
        return T3Outgoing(
            id = UUID.randomUUID().toString(), reply = true, draftKey = draftKey, title = i?.threadTitle?.ifBlank { null } ?: title, draft = d,
            environmentId = i?.environmentId ?: requireArguments().getString(ENV), machine = i?.machine.orEmpty(), projectTitle = i?.projectTitle.orEmpty(),
            iconId = i?.iconId, threadId = threadId, itemKey = itemKey, at = System.currentTimeMillis(),
        )
    }

    private fun voiceSend() {
        val b = bar ?: return
        val app = requireContext().applicationContext
        if (sending || !T3VoiceSend.on(app)) return b.stopThenSend()
        if (!T3Store(app).signedIn) return b.stopThenSend()
        saveText()
        val out = outgoing(T3Drafts.get(app, draftKey))
        val old = requireArguments().getBoolean(OLD)
        val page = findNavController().currentDestination?.id?.let { it to Bundle(requireArguments()) }
        sending = true
        T3VoiceSend.send(app, out, page, beforeSend = { if (old) thread(name = "t3-old-replied") { T3OldMail.repliedTo(app, threadId) } }) { o, outcome, failure ->
            if (outcome != T3SendOutcome.SENT) sent(app, o, outcome, failure)
        }
        b.text = ""
        savedText = ""
        b.box.hideKeyboard()
        findNavController().popBackStack()
    }

    private fun send() {
        if (sending) return
        saveText()
        val context = requireContext()
        val app = context.applicationContext
        val d = T3Drafts.get(app, draftKey)
        if (!d.canSend) return
        if (!T3Store(app).signedIn) return t3SignIn { }
        val i = item()
        val out = T3Outgoing(
            id = UUID.randomUUID().toString(), reply = true, draftKey = draftKey, title = i?.threadTitle?.ifBlank { null } ?: title, draft = d,
            environmentId = i?.environmentId ?: requireArguments().getString(ENV), machine = i?.machine.orEmpty(), projectTitle = i?.projectTitle.orEmpty(),
            iconId = i?.iconId, threadId = threadId, itemKey = itemKey, at = System.currentTimeMillis(),
        )
        // The draft moves into the send; a refusal puts it back
        T3Drafts.update(app, draftKey) { T3Draft() }
        // Stays true: the page leaves now, and saveText must not write over the draft a refusal puts back
        sending = true
        T3Outbox.send(app, out) { outcome, failure -> sent(app, out, outcome, failure) }
        if (requireArguments().getBoolean(OLD)) thread(name = "t3-old-replied") { T3OldMail.repliedTo(app, threadId) }
        bar?.text = ""
        savedText = ""
        bar?.box?.hideKeyboard()
        findNavController().popBackStack()
    }

    private fun sent(app: Context, out: T3Outgoing, outcome: T3SendOutcome, failure: app.olauncher.t3.T3Failure?) {
        when (outcome) {
            T3SendOutcome.SENT -> app.showToast(app.getString(R.string.t3p_reply_sent))
            T3SendOutcome.WAIT -> app.showToast((if (out.machine.isBlank()) app.getString(R.string.t3p_waiting) else app.getString(R.string.t3p_waiting_for, out.machine)))
            // 409 busy, 404 gone: said, and the draft is back for next time
            T3SendOutcome.REFUSED -> app.showToast(failure?.message?.takeIf { failure.status != 0 } ?: app.getString(R.string.t3_cant_reach))
        }
    }

    override fun onPause() {
        saveText()
        super.onPause()
    }

    override fun onDestroyView() {
        handler.removeCallbacksAndMessages(null)
        bar = null
        line = null
        super.onDestroyView()
    }

    // Opened = read: it leaves the Inbox here and on every phone
    override fun onResume() {
        super.onResume()
        if (markedRead) return
        markedRead = true
        if (requireArguments().getBoolean(OLD)) return
        val app = requireContext().applicationContext
        val threadId = requireArguments().getString(THREAD) ?: return
        val turnId = requireArguments().getString(TURN)
        val env = requireArguments().getString(ENV)
        val key = requireArguments().getString(KEY)
        thread(name = "t3-read") { T3Sync.markRead(app, threadId, turnId, env, key) }
    }
}

/** Sign in from a page: the pairing link scanned from T3 Mod's QR, or pasted; [done] runs on the main thread once signed in */
internal fun Fragment.t3SignIn(done: () -> Unit) {
    val context = requireContext()
    val field = EditText(context).apply {
        hint = getString(R.string.t3_paste_hint)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
    }
    Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.t3_sign_in).setView(field)
        .setNegativeButton(R.string.cancel, null)
        .setNeutralButton(R.string.t3_scan) { _, _ -> t3Scan(done) }
        .setPositiveButton(R.string.t3_sign_in) { _, _ -> t3Pair(context.applicationContext, field.text.toString(), done) }
        .show()
}

/** Scans the pairing QR with Google's code scanner (no camera permission asked) and signs in with it */
private fun Fragment.t3Scan(done: () -> Unit) {
    val activity = activity ?: return
    val app = activity.applicationContext
    val options = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE).build()
    runCatching {
        com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(activity, options).startScan()
            .addOnSuccessListener { code -> code.rawValue?.let { t3Pair(app, it, done) } }
            .addOnFailureListener { e ->
                // Closing the scanner is a failure too: only a scanner that can't start is worth saying
                if ((e as? com.google.mlkit.common.MlKitException)?.errorCode != com.google.mlkit.common.MlKitException.CODE_SCANNER_CANCELLED)
                    app.showToast(app.getString(R.string.t3_cant_scan))
            }
    }.onFailure { app.showToast(app.getString(R.string.t3_cant_scan)) }
}

/**
 * Signs in with [text] (a pairing link) off the main thread; says if it failed, and asks for the notification permission once in.
 * Takes the app context: after the scanner closes this fragment may no longer be attached.
 */
internal fun Fragment.t3Pair(app: Context, text: String, done: () -> Unit) {
    val main = Handler(Looper.getMainLooper())
    thread(name = "t3-pair") {
        val result = T3Pairing.pair(app, text)
        main.post {
            when (result) {
                T3Pairing.Result.Ok -> {
                    app.showToast(app.getString(R.string.t3_signed_in))
                    askForNotifications()
                    if (isAdded) done()
                }
                T3Pairing.Result.BadLink -> app.showToast(app.getString(R.string.t3_wrong_link))
                is T3Pairing.Result.Failed -> app.showToast(result.message.ifBlank { app.getString(R.string.t3_pairing_failed) })
            }
        }
    }
}

/** Android 13 and up: notifications need asking for */
private fun Fragment.askForNotifications() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !isAdded) return
    if (requireContext().checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
    @Suppress("DEPRECATION")
    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 42)
}

class T3SummaryPagerFragment : DetailPagerFragment() {
    private val items = HashMap<String, T3Item>()
    private val opened = HashMap<String, Bundle>()

    private val old get() = requireArguments().getBoolean(T3SummaryPageFragment.OLD)
    override val listId get() = if (old) T3Lists.OLD else T3Lists.INBOX
    override fun newPage(): DetailPageFragment = T3SummaryPageFragment()
    override fun keyOf(args: Bundle) = args.getString(T3SummaryPageFragment.KEY).orEmpty()

    override fun listKeys(context: Context): List<String> {
        val args = requireArguments()
        opened[keyOf(args)] = Bundle(args)
        val list = if (old) T3OldMail.cached(context)?.items.orEmpty() else T3Sync.cached(context)
        return app.olauncher.t3.T3Inbox.newestFirst(list)
            .filter { it.kind == T3Kind.DONE || it.kind == T3Kind.STOPPED }
            .onEach { items[it.key] = it }
            .map { it.key }
    }

    override fun args(key: String): Bundle =
        opened[key]?.let(::Bundle) ?: items[key]?.let { T3SummaryPageFragment.route(requireContext(), it, old).args } ?: Bundle(requireArguments())
}
