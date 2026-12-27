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
import app.olauncher.helper.Lists
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.hideKeyboard
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Held
import app.olauncher.t3.T3OutState
import app.olauncher.t3.T3Draft
import app.olauncher.t3.T3DraftRules
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Files
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Kind
import app.olauncher.t3.machineWords
import app.olauncher.t3.T3Outbox
import app.olauncher.t3.T3VoiceSend
import app.olauncher.t3.T3Outgoing
import app.olauncher.t3.T3Pairing
import app.olauncher.t3.T3Sections
import app.olauncher.t3.T3SendOutcome
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Sync
import app.olauncher.ui.t3ui.ComposeBar
import app.olauncher.ui.t3ui.RequestSlot
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Lock
import app.olauncher.t3.T3Requests
import app.olauncher.ui.t3ui.HoldAction
import app.olauncher.ui.t3ui.ScreenshotAccess
import app.olauncher.ui.t3ui.ScreenshotsPage
import app.olauncher.ui.t3ui.MarkdownView
import app.olauncher.ui.t3ui.ReplyMediaContext
import app.olauncher.ui.t3ui.ReplyPictureRow
import app.olauncher.t3.T3Detect
import app.olauncher.ui.t3ui.T3Colors
import java.util.UUID
import app.olauncher.t3.T3OldMail
import kotlin.concurrent.thread

// T3's own pages: the summary of a finished or stopped update (opened from the Inbox or a notification), and signing in.

class T3SummaryPageFragment : ProjectCardPageFragment() {
    // T3 text size: views built from this context scale their text on top of the main size
    private val t3Text = app.olauncher.ui.t3ui.T3TextContext()
    override fun getContext(): android.content.Context? = t3Text.of(super.getContext())


    companion object {
        private const val KIND = "t3Kind"
        internal const val THREAD = "t3Thread"
        private const val TURN = "t3Turn"
        private const val TITLE = "t3Title"
        private const val ENV = "t3Env"
        internal const val KEY = "t3Key"
        private const val ONGOING = "t3Ongoing"
        internal const val OLD = "t3Old"
        private const val REQUEST_PAGE = "t3RequestPage"
        private const val POLL_MS = 5_000L
        private const val SAVE_DELAY_MS = 600L

        internal fun requestRoute(context: Context, item: T3Item): NavRoute {
            T3Drafts.keepItem(context, item)
            return NavRoute(R.id.t3RequestFragment, bundleOf(KIND to item.kind.wire, THREAD to item.threadId, TITLE to item.title,
                ENV to item.environmentId, KEY to item.key, REQUEST_PAGE to true), item.title)
        }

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
    override val title get() = shortName ?: fullName
    private val fullName get() = arguments?.getString(TITLE).orEmpty()
    private val shortName get() = if (context == null || arguments == null) null else item()?.shortName
    override val icon get() = when {
        isRequestPage -> if ((pendingNow()?.kind?.wire ?: requireArguments().getString(KIND)) == T3Kind.YESNO.wire) T3Icons.QUESTION else FolderIcons.KEY
        requireArguments().getString(KIND) == T3Kind.STOPPED.wire -> StatIcons.CROSS
        requireArguments().getBoolean(ONGOING) || requireArguments().getString(KIND) == T3Kind.WAITING.wire -> FolderIcons.CLOCK
        else -> StatIcons.CHECK
    }
    override val arrangeName = "page.t3.summary"
    override val scrollKey: String? get() = requireArguments().getString(THREAD) + "/" + requireArguments().getString(TURN)

    private val isRequestPage get() = arguments?.getBoolean(REQUEST_PAGE) == true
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
    private val onLateWords: (String) -> Boolean = { words ->
        if (view == null || sending) false
        else {
            bar?.append(words)
            saveText()
            true
        }
    }
    private val onDraft: (String) -> Unit = { k -> if (k == draftKey && view != null) showDraft() }
    private var slot: RequestSlot? = null
    private var topRow: View? = null
    private var request: T3Item? = null
    private var inFlight = false
    private var started = false
    private var closing = false
    private val ownAnswered = HashSet<String>()
    private val onInbox: () -> Unit = { if (view != null) showRequest() }
    private val poll = object : Runnable {
        override fun run() {
            if (!started) return
            if (request != null && !inFlight) {
                val app = requireContext().applicationContext
                thread(name = "t3-request-poll") { T3Sync.refresh(app, force = true) }
            }
            handler.postDelayed(this, POLL_MS)
        }
    }

    private fun item(): T3Item? = item ?: requireContext().let { c -> T3Drafts.keptItem(c, itemKey) ?: T3Sync.byKey(c, itemKey) ?: T3OldMail.byKey(c, itemKey) }?.also { item = it }

    private val target: T3Target
        get() {
            val i = item()
            return T3Target(draftKey, i?.environmentId ?: requireArguments().getString(ENV), i?.projectId, reply = true, title = fullName)
        }

    /** The text shown: the short one unless Show full (or there's none) */
    private fun shown(i: T3Item): String? = if (full) i.message ?: i.shortMessage else i.summaryText

    /** Whether there's a short one to switch from and to */
    private fun hasShort(i: T3Item) = !i.shortMessage.isNullOrBlank() && !i.message.isNullOrBlank() && i.shortMessage != i.message

    override fun ownCards() {
        if (shortName != null && shortName != fullName) cards.addView(nameRow(requireContext(), fullName))
        if (isRequestPage) return requestCard()
        val context = requireContext()
        val i = item()
        val stopped = (i?.kind?.wire ?: requireArguments().getString(KIND)) == T3Kind.STOPPED.wire
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val lists = Lists.pages(context)
        val perHeading = !lists && T3Drafts.perHeading(context)
        val text = i?.let(::shown)
        val sections = if (perHeading && text != null) T3Sections.split(text) else listOf(null to text.orEmpty())
        // Text that opens with a heading: the first card is that heading's (a stopped run's reason still leads)
        val leadHeading = sections.firstOrNull()?.first?.takeIf { !(stopped && i?.reason != null) }
        val first = if (lists) null else Card(leadHeading ?: getString(when {
            stopped -> R.string.t3_stopped_card
            i?.ongoing == true -> R.string.t3_ongoing_card
            else -> R.string.t3_summary
        }))

        var lastBody: LinearLayout? = null
        fun body(card: Card) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }.also {
            card.addBody(it)
            lastBody = it
        }
        fun LinearLayout.paragraph(words: String, alpha: Int = 255, top: Int = 0) = addView(TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(ink, alpha))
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

        val firstBody = if (first != null) body(first) else LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(left = 24.dpToPx(), right = 24.dpToPx(), bottom = 12.dpToPx())
        }.also { cards.addView(it) }
        if (stopped) i?.reason?.let { firstBody.paragraph(it) }
        sections.forEachIndexed { n, (heading, md) ->
            if (n == 0 && heading == leadHeading) {
                if (md.isNotBlank()) firstBody.markdown(md, top = if (firstBody.childCount > 0) 10 else 0)
            } else {
                body(Card(heading.orEmpty())).markdown(md, top = 0)
            }
        }
        i?.needsYou?.let { needs ->
            if (perHeading) body(Card(getString(R.string.t3_needs_you))).markdown(needs, top = 0, reply = false)
            else {
                firstBody.paragraph(getString(R.string.t3_needs_you), alpha = 150, top = 14)
                firstBody.markdown(needs, top = 2, reply = false)
            }
        }
        val placed = replyViews.flatMap { it.placed }.toSet()
        val rest = media?.media.orEmpty().filter { it.source !in placed }
        val unplaced = media?.showing(rest.filter { it.picture })?.takeIf { it.gallery.isNotEmpty() }
        val earlier = if (media?.gallery.isNullOrEmpty()) i?.let { ReplyMediaContext.earlier(it) { file, _ -> askAbout(file) } } else null
        val row = (unplaced ?: earlier)?.let { ReplyPictureRow.of(context, it) }
        val under = lastBody ?: firstBody
        row?.let {
            under.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = if (under.childCount > 0) 12.dpToPx() else 0
            })
        }
        val below = rest.filter { !it.picture || (full && row == null) }
        if (below.isNotEmpty()) under.markdown("", top = 0).appendMedia(below)
        if (firstBody.childCount == 0 && sections.size <= 1 && i?.needsYou == null) {
            if (first != null) first.showNote(getString(R.string.t3_no_message)) else firstBody.paragraph(getString(R.string.t3_no_message), alpha = 150)
        }
        if (i != null && hasShort(i)) {
            val label = getString(if (full) R.string.t3p_show_short else R.string.t3p_show_full)
            val toggle = {
                full = !full
                rebuild()
            }
            if (first != null) first.buttons(first.button(label) { toggle() })
            else cards.addView(StatListFragment.statRow(context, label, FolderIcons.LIST, ProjectRegistry.T3_AMBER, null, onTap = { toggle() }))
        }
    }

    private fun pendingNow(): T3Item? = context?.let { c ->
        T3Requests.pending(T3Sync.cached(c), threadId).firstOrNull { it.requestId !in ownAnswered }
    }

    private fun requestCard() {
        val context = requireContext()
        val r = request ?: pendingNow() ?: item()
        val card = Card(getString(when (r?.kind) {
            T3Kind.SECRET -> R.string.t3_kind_password
            T3Kind.YESNO -> R.string.t3_kind_yesno
            else -> R.string.t3r_permission
        }))
        val text = r?.let { T3Requests.body(it) }
        if (text == null) return card.showNote(getString(R.string.t3_no_message))
        card.addBody(MarkdownView(context).apply {
            ink = context.getColorFromAttr(R.attr.primaryColor)
            accent = ProjectRegistry.T3_AMBER
            selectable = true
            setMarkdown(text)
        })
    }

    private fun permissionTitle(r: T3Item) = getString(when (r.approvalKind) {
        "command" -> R.string.t3r_run_command
        "file-change" -> R.string.t3r_change_files
        else -> R.string.t3r_permission
    })

    private fun showRequest() {
        val s = slot ?: return
        if (view == null || inFlight || closing) return
        val context = requireContext()
        val next = pendingNow()
        val current = request
        if (next?.key == current?.key && s.showing == (next != null)) return
        if (current != null && next?.key != current.key) {
            s.clear()
            val own = current.requestId in ownAnswered
            if (!own) {
                if (T3Lock.current(context) != null && next == null) {
                    request = null
                    return closePage()
                }
                context.showToast(getString(R.string.t3_item_gone))
            }
        }
        request = next
        bind(next)
        if (isRequestPage) {
            refreshHeader()
            rebuild()
        }
        showChrome()
    }

    private fun bind(r: T3Item?) {
        val s = slot ?: return
        val color = cardColor()
        when (r?.kind) {
            T3Kind.SECRET -> s.showSecret(r) { answerArrow() }
            T3Kind.YESNO -> s.showYesNo(T3Requests.question(r) ?: r.threadTitle, color, onNo = { act { answerYesNo(r, T3Requests.NO) } },
                onYes = { act { answerYesNo(r, T3Requests.YES) } })
            T3Kind.APPROVAL -> s.showPermission(permissionTitle(r), r.summary, r.canAlwaysAllow, color,
                onDeny = { act { approve(r, "deny") } }, onAlways = { act { approve(r, "always") } }, onAllow = { act { approve(r, "allow") } })
            else -> s.clear()
        }
        s.busy = inFlight
        capSlot()
    }

    private fun showChrome() {
        val on = request != null
        topRow?.visibility = if (on) View.GONE else View.VISIBLE
        bar?.menu?.refresh()
    }

    private fun capSlot() {
        val s = slot ?: return
        val page = (view as? ViewGroup)?.getChildAt(0) as? ViewGroup ?: return
        val avail = page.height - page.paddingBottom
        if (avail <= 0) return
        val scroll = pageScroll()
        val header = headerSlot?.takeIf { h -> scroll != null && generateSequence(h.parent) { it.parent }.any { it === scroll } }?.bottom ?: 0
        val top = (scroll?.top ?: 0) + header
        val others = (s.parent as? View)?.height?.minus(s.height) ?: 0
        val most = (avail * 0.45f).toInt()
        val cap = minOf(most, avail - top - others - 72.dpToPx())
        s.maxHeightPx = maxOf(cap, minOf(s.firstBlockPx, ((avail - others) * 0.85f).toInt()), 56.dpToPx())
    }

    private fun act(run: () -> Unit) {
        val b = bar ?: return
        if (inFlight || b.transcribing) return
        if (b.recording) b.stopThenSend(run) else run()
    }

    private fun answerArrow() {
        val r = request ?: return
        val context = requireContext()
        when (r.kind) {
            T3Kind.SECRET -> sendSecret(r)
            T3Kind.YESNO -> if (T3Requests.note(bar?.text) != null) answerYesNo(r, null) else context.showToast(getString(R.string.t3r_pick_yes_no))
            else -> context.showToast(getString(R.string.t3r_pick_allow_deny))
        }
    }

    private fun sendSecret(r: T3Item) {
        val context = requireContext()
        val s = slot ?: return
        if (!T3Requests.safeForSecrets(T3Store(context).server, app.olauncher.BuildConfig.DEBUG))
            return context.showToast(getString(R.string.t3r_tailscale))
        when (val body = T3Requests.secretBody(r, s.values(), bar?.text)) {
            is T3Requests.SecretBody.Missing -> context.showToast(body.label?.let { getString(R.string.t3r_enter, it) } ?: getString(R.string.t3r_fill_all))
            is T3Requests.SecretBody.Ready -> {
                var json: String? = body.json
                post(r) { api ->
                    try {
                        api.answerSecret(r.threadId, r.requestId.orEmpty(), json.orEmpty(), r.environmentId)
                    } finally {
                        json = null
                    }
                }
            }
        }
    }

    private fun heldNow(r: T3Item, hold: (Context, T3OutState) -> T3Outgoing): Boolean {
        val ctx = requireContext().applicationContext
        if (!T3Held.holds(ctx, r.environmentId)) return false
        hold(ctx, T3OutState.WAITING)
        heldDone(ctx, r)
        return true
    }

    private fun heldDone(ctx: Context, r: T3Item) {
        ctx.showToast(T3Held.words(ctx, r.environmentId))
        T3Drafts.update(ctx, draftKey) { it.copy(text = "") }
        if (view == null) return
        slot?.finish()
        bar?.text = ""
        savedText = ""
        handler.removeCallbacks(saveSoon)
        closePage()
    }

    private fun answerYesNo(r: T3Item, pick: String?) {
        val answers = T3Requests.yesNoAnswers(r, pick, bar?.text)
        val hold = { ctx: Context, state: T3OutState -> T3Held.holdAnswers(ctx, r, answers, emptyMap(), state = state) }
        if (heldNow(r, hold)) return
        post(r, hold) { it.answer(r.threadId, r.requestId.orEmpty(), answers, r.environmentId) }
    }

    private fun approve(r: T3Item, decision: String) {
        val note = T3Requests.note(bar?.text)
        val hold = { ctx: Context, state: T3OutState -> T3Held.holdApproval(ctx, r, decision, note, state) }
        if (heldNow(r, hold)) return
        post(r, hold) { it.approve(r.threadId, r.requestId.orEmpty(), decision, r.environmentId, note) }
    }

    private fun post(r: T3Item, hold: ((Context, T3OutState) -> T3Outgoing)? = null, call: (T3Api) -> Unit) {
        val app = requireContext().applicationContext
        inFlight = true
        slot?.busy = true
        bar?.busy = true
        thread(name = "t3-request") {
            val kept = hold?.invoke(app, T3OutState.SENDING)
            val failure = try {
                call(T3Api.from(app) ?: throw T3Failure(401, app.getString(R.string.t3_sign_in)))
                null
            } catch (e: T3Failure) {
                if (e.unauthorized) T3Sync.signedOut(app)
                e
            }
            if (failure != null && kept != null && T3Held.keeps(app, r.environmentId, r.machine, failure)) {
                T3Held.waitFor(app, kept)
                handler.post {
                    inFlight = false
                    bar?.busy = false
                    slot?.busy = false
                    heldDone(app, r)
                }
                return@thread
            }
            kept?.let { T3Held.release(app, it) }
            val status = failure?.status ?: 200
            val message = failure?.message
            val outcome = T3Requests.outcome(status, message, failure?.reason)
            if (!outcome.keeps) r.requestId?.let { ownAnswered += it }
            if (!outcome.keeps) T3Outbox.dropHeld(app, r.key)
            handler.post { answered(app, r, outcome, status, message, failure) }
            if (!outcome.keeps) r.requestId?.let { T3Sync.dropRequest(app, r.threadId, it) }
        }
    }

    private fun answered(app: Context, r: T3Item, outcome: T3Requests.Outcome, status: Int, message: String?, failure: T3Failure?) {
        inFlight = false
        bar?.busy = false
        slot?.busy = false
        val text = when (outcome) {
            T3Requests.Outcome.SENT -> app.getString(R.string.t3r_sent)
            T3Requests.Outcome.ALREADY -> app.getString(R.string.t3_already_answered)
            T3Requests.Outcome.STOPPED -> app.getString(R.string.t3r_agent_stopped)
            T3Requests.Outcome.GONE -> app.getString(R.string.t3_item_gone)
            T3Requests.Outcome.OFFLINE -> if (failure?.ownerOffline == true && r.machine.isNotBlank()) failure.machineWords(app, r.machine)
                else app.getString(R.string.t3_cant_reach)
            T3Requests.Outcome.OUTDATED -> app.getString(R.string.t3_machine_outdated, r.machine.ifBlank { "T3" })
            T3Requests.Outcome.INSECURE -> app.getString(R.string.t3r_tailscale)
            T3Requests.Outcome.FAILED -> message?.takeIf { it.isNotBlank() } ?: app.getString(R.string.t3q_send_failed)
        }
        app.showToast(text)
        if (view == null) return
        if (outcome.keeps) return
        slot?.finish()
        if (outcome == T3Requests.Outcome.SENT) {
            bar?.text = ""
            savedText = ""
            handler.removeCallbacks(saveSoon)
            T3Drafts.update(app, draftKey) { it.copy(text = "") }
        }
        val next = pendingNow()
        if (outcome == T3Requests.Outcome.SENT && next == null) return closePage()
        showRequest()
    }

    private fun closePage() {
        if (closing || view == null) return
        closing = true
        slot?.clear()
        bar?.box?.hideKeyboard()
        findNavController().popBackStack()
    }

    private fun openSignIn(url: String) {
        val context = requireContext()
        val safe = app.olauncher.t3.T3Links.safe(url) ?: return
        app.olauncher.helper.FilePicking.active = true
        runCatching {
            startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(safe)))
        }.onFailure { app.olauncher.helper.FilePicking.active = false }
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
            onSend = { if (request != null) answerArrow() else send() }
            onStopAndSend = { if (request != null) act { answerArrow() } else voiceSend() }
            onWriting = { slot?.busy = it || inFlight }
            val to = draftKey
            val args = Bundle(requireArguments())
            val id = if (isRequestPage) R.id.t3RequestFragment else R.id.t3SummaryFragment
            keepsWords({ to }) { id to args }
            actions = { holdActions() }
        }
        bar = compose
        val requestSlot = RequestSlot(context)
        requestSlot.onContentResized = { capSlot() }
        slot = requestSlot
        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            addView(LinearLayout(context).apply {
                gravity = Gravity.BOTTOM
                addView(amber, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(shot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = 18.dpToPx() })
                topRow = this
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(requestSlot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(compose, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        page.addView(bottom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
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
        ViewCompat.setOnApplyWindowInsetsListener(page) { v, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.updatePadding(bottom = (ime - 12.dpToPx()).coerceAtLeast(0))
            v.post { capSlot() }
            insets
        }
        page.addOnLayoutChangeListener { _, _, top, _, b, _, oldTop, _, oldB -> if (b - top != oldB - oldTop) page.post { capSlot() } }
        showDraft()
        return root
    }

    override fun onStart() {
        super.onStart()
        T3Drafts.addListener(onDraft)
        T3VoiceSend.showing(draftKey, onLateWords)
        T3Sync.addListener(onInbox)
        started = true
        app.olauncher.helper.FilePicking.active = false
        showDraft()
        showRequest()
        if (request == null && pendingNow() == null) shotView?.refresh()
        handler.removeCallbacks(poll)
        handler.postDelayed(poll, POLL_MS)
    }

    override fun onStop() {
        started = false
        handler.removeCallbacks(poll)
        slot?.stop()
        T3Sync.removeListener(onInbox)
        T3Drafts.removeListener(onDraft)
        T3VoiceSend.gone(draftKey, onLateWords)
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
        topRow?.visibility = if (request != null) View.GONE else View.VISIBLE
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
        request?.let { r ->
            val url = r.url?.takeIf { r.kind == T3Kind.SECRET }?.let { app.olauncher.t3.T3Links.safe(it) }
            return listOfNotNull(
                url?.let { HoldAction(getString(R.string.t3r_open_sign_in), FolderIcons.GLOBE, key = "openSignIn") { openSignIn(it) } },
                HoldAction(getString(R.string.t3p_copy_all), T3PageIcons.COPY, key = "copyAll") {
                    T3Requests.body(r)?.let { MarkdownView.copy(context, it) }
                },
            )
        }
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
            T3SendOutcome.WAIT -> app.showToast(T3QueueRows.waitingWords(app, out))
            // 409 busy, 404 gone: said, and the draft is back for next time
            T3SendOutcome.REFUSED -> app.showToast(failure?.message?.takeIf { failure.status != 0 } ?: app.getString(R.string.t3_cant_reach))
        }
    }

    override fun onPause() {
        saveText()
        if (activity?.lifecycle?.currentState == androidx.lifecycle.Lifecycle.State.RESUMED) slot?.stop()
        super.onPause()
    }

    override fun onDestroyView() {
        handler.removeCallbacksAndMessages(null)
        slot?.clear()
        slot = null
        topRow = null
        bar = null
        line = null
        super.onDestroyView()
    }

    override fun onResume() {
        super.onResume()
        slot?.start()
        if (markedRead || isRequestPage) return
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
        KeptText.keepSecret(this)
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
        val lock = T3Lock.current(context)
        val current = keyOf(args)
        return app.olauncher.t3.T3Inbox.newestFirst(list)
            .filter { it.kind == T3Kind.DONE || it.kind == T3Kind.STOPPED }
            .filter { it.key == current || !T3Lock.locks(lock, T3Lock.Surface.REPLY, app.olauncher.t3.T3Pa.isPa(it)) }
            .onEach { items[it.key] = it }
            .map { it.key }
    }

    override fun args(key: String): Bundle =
        opened[key]?.let(::Bundle) ?: items[key]?.let { T3SummaryPageFragment.route(requireContext(), it, old).args } ?: Bundle(requireArguments())
}
