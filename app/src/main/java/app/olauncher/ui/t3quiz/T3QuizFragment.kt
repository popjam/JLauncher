package app.olauncher.ui.t3quiz

import app.olauncher.ui.T3QueueRows
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnNextLayout
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.t3.T3SendOutcome
import app.olauncher.t3.T3Store
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Inbox
import app.olauncher.t3.T3PendingShuffle
import app.olauncher.t3.T3Sync

import app.olauncher.ui.NavRoute
import app.olauncher.ui.ProjectFolders
import app.olauncher.ui.PullDismissLayout
import app.olauncher.ui.Routes
import app.olauncher.ui.RowGate
import app.olauncher.ui.StatIcons
import app.olauncher.ui.Style
import app.olauncher.ui.T3Gate
import app.olauncher.ui.T3Icons
import app.olauncher.ui.catchQuickSwipes
import app.olauncher.ui.neighboursAfterFirstFrame
import app.olauncher.ui.openAddedFile
import app.olauncher.ui.removeAdded
import kotlin.concurrent.thread

/** The page that opens an Inbox quiz: [Routes.t3Quiz] */
fun Routes.t3Quiz(threadId: String, requestId: String): NavRoute =
    NavRoute(R.id.t3QuizFragment, bundleOf(T3QuizFragment.THREAD to threadId, T3QuizFragment.REQUEST to requestId), "$threadId/$requestId")

class T3QuizFragment : Fragment(), QuizHost {
    // T3 text size: views built from this context scale their text on top of the main size
    private val t3Text = app.olauncher.ui.t3ui.T3TextContext()
    override fun getContext(): android.content.Context? = t3Text.of(super.getContext())


    companion object {
        const val THREAD = "t3q.thread"
        const val REQUEST = "t3q.request"

        /** How far the text box's own bottom space may sit into the keyboard's, in dp, so the row sits just above it */
        private const val KEYBOARD_GAP = 16

    }

    private var current: QuizSession? = null
    private var root: FrameLayout? = null
    private var showingClosed = false
    override val session: QuizSession get() = current!!

    private var pager: ViewPager2? = null
    private var pull: PullDismissLayout? = null
    private var drawHost: FrameLayout? = null
    private var pages = emptyList<QPage>()
    private var shownFailure = false
    private var leaving = false
    private var sheets: QuizSheets? = null
    private var gone = false

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeOverlay()
    }

    private val onSession = { sessionChanged() }
    override var keyboardUp = false
        private set
    private val shotAccess = app.olauncher.ui.t3ui.ScreenshotAccess(this)
    private val onDrafts: (String) -> Unit = { k -> if (k.startsWith("quiz:")) pager?.let { refreshPages(it) } }
    private val onInbox = { inboxChanged() }

    private val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = pages.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view = QuestionPageView(parent.context, this@T3QuizFragment)
            view.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            return object : RecyclerView.ViewHolder(view) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            (holder.itemView as QuestionPageView).bind(pages[position], position, pages.size)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val args = requireArguments()
        val threadId = args.getString(THREAD).orEmpty()
        val requestId = args.getString(REQUEST).orEmpty()
        val found = QuizSession.existing(threadId, requestId) ?: QuizSession.find(context, threadId, requestId)?.let { QuizSession.of(context, it) }
            ?: QuizSession.missingItem(context, threadId, requestId)?.let { QuizSession.of(context, it) }
            ?: QuizSession.closedItem(context, threadId, requestId)?.let { QuizSession.of(context, it) }
        current = found
        if (found != null && MockupRenderer.warmUp(context)) (activity as? androidx.appcompat.app.AppCompatActivity)?.delegate?.applyDayNight()
        val page = FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            isFocusable = true
        }
        root = page
        if (found == null) {
            gone = true
            return page
        }
        if (found.phase == QuizPhase.CLOSED) {
            showClosed(found)
            requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
            return page
        }
        showOpen(page, found)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
        return page
    }

    private fun showOpen(page: FrameLayout, found: QuizSession) {
        val context = requireContext()
        sheets = QuizSheets(context, this)
        pages = found.pages()
        val start = pageOf(found.at) ?: pages.indexOfFirst { p -> p.questionIds.any { found.status(it) == QStatus.OPEN } }.coerceAtLeast(0)
        val outer = ViewPager2(context).apply {
            catchQuickSwipes()
            id = R.id.siblingPager
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            neighboursAfterFirstFrame()
            adapter = this@T3QuizFragment.adapter
            (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
            setCurrentItem(start, false)
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    val id = pages.getOrNull(position)?.questionIds?.firstOrNull()
                    id?.let { found.at = it }
                    showProgress()
                    hideKeyboard()
                }
            })
        }
        pager = outer
        val renderHost = FrameLayout(context).apply {
            addView(outer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        found.setRenderHost(renderHost)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 4.dpToPx()).apply {
                setMargins(18.dpToPx(), 12.dpToPx(), 18.dpToPx(), 0)
            })
            addView(meta(found), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(18.dpToPx(), 8.dpToPx(), 18.dpToPx(), 2.dpToPx())
            })
            addView(renderHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        val layout = PullDismissLayout(context).apply {
            addView(column)
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            pullUpTo(this@T3QuizFragment) { parent() }
        }
        pull = layout
        page.addView(layout)
        showProgress()
        // The keyboard takes the bottom of the screen: the pages end above it, so the text box and arrow ride on top of it;
        // a shown status bar pushes the band down
        ViewCompat.setOnApplyWindowInsetsListener(page) { _, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            outer.updatePadding(bottom = (ime - KEYBOARD_GAP.dpToPx()).coerceAtLeast(0))
            if (keyboardUp != ime > 0) {
                keyboardUp = ime > 0
                outer.post { refreshPages(outer) }
            }
            column.updatePadding(top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top)
            insets
        }
        drawHost = FrameLayout(context).also { page.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
        ViewCompat.requestApplyInsets(page)
    }

    private fun showAgain(s: QuizSession) {
        val page = root ?: return
        showingClosed = false
        leaving = false
        page.removeAllViews()
        progressView = null
        showOpen(page, s)
        applyLock()
    }

    private var progressView: LinearLayout? = null
    private val progress: LinearLayout get() = progressView ?: LinearLayout(requireContext()).also { progressView = it }

    private fun showProgress() {
        val context = context ?: return
        val view = pager ?: return
        val bar = progressView ?: return
        val n = pages.size
        if (bar.childCount != n) {
            bar.removeAllViews()
            repeat(n) { i ->
                bar.addView(View(context), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (i > 0) marginStart = 4.dpToPx()
                })
            }
        }
        bar.visibility = if (n > 1) View.VISIBLE else View.INVISIBLE
        val rest = QuizStyle.faint(context.getColorFromAttr(R.attr.primaryColor), 60)
        for (i in 0 until n) bar.getChildAt(i).background = GradientDrawable().apply {
            cornerRadius = 2.dpToPx().toFloat()
            setColor(if (i == view.currentItem) QuizStyle.AMBER else rest)
        }
    }

    private var nameShown = false

    private fun meta(s: QuizSession): View {
        val context = requireContext()
        val item = s.item
        val meta = T3Sync.meta(context)
        val icon = if (meta.icons.isEmpty()) null else T3Inbox.resolve(meta.icons, item.iconId, item.projectTitle)
        val grey = QuizStyle.faint(context.getColorFromAttr(R.attr.primaryColor), 150)
        val own = icon != null && icon.id != T3Inbox.FALLBACK_ICON
        val thread = item.threadTitle.ifBlank { s.quiz.title.orEmpty() }
        val full = listOf(item.projectTitle, thread).filter { it.isNotBlank() }.joinToString(" · ")
        val line = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(android.widget.ImageView(context).apply {
                setImageDrawable(StatIcons.drawable(icon?.grid ?: T3Icons.QUESTION, grey, 14.dpToPx(), liftDark = false))
            }, LinearLayout.LayoutParams(14.dpToPx(), 14.dpToPx()).apply { marginEnd = 7.dpToPx() })
            addView(app.olauncher.ui.TitleText(context, null, 0, R.style.TextSmall).apply {
                text = item.shortName ?: thread.takeIf { own && it.isNotBlank() } ?: full
                textSize = Style.TEXT_SMALL
                setTextColor(grey)
                setShadowLayer(0f, 0f, 0f, 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        if (item.shortName == null || item.shortName == full) return line
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val name = app.olauncher.ui.nameRow(context, full, 0).apply {
                visibility = if (nameShown) View.VISIBLE else View.GONE
                setPadding(0, 4.dpToPx(), 0, 4.dpToPx())
            }
            addView(line)
            addView(name)
            line.setOnClickListener {
                nameShown = !nameShown
                name.visibility = if (nameShown) View.VISIBLE else View.GONE
            }
        }
    }

    /** Pulling up from the bottom goes to the Inbox the quiz came from */
    private fun parent(): NavRoute = runCatching { ProjectFolders.route(requireContext(), "t3/inbox") }.getOrElse { Routes.home() }

    private fun pageOf(question: String?): Int? = question?.let { id -> pages.indexOfFirst { id in it.questionIds }.takeIf { it >= 0 } }

    override fun onStart() {
        super.onStart()
        app.olauncher.helper.Dictation.addListener(onDictation)
        applyLock()
        val s = current ?: return
        s.shown()
        QuizReturn.opened(s)
        s.addListener(onSession)
        s.onShuffleFailed = { requireContext().showToast(getString(R.string.t3q_shuffle_failed)) }
        T3Sync.addListener(onInbox)
        app.olauncher.t3.T3Drafts.addListener(onDrafts)
        val app = requireContext().applicationContext
        thread(name = "t3-quiz-inbox") { T3Sync.refresh(app) }
        sessionChanged()
    }

    override fun onResume() {
        super.onResume()
        if (gone || current?.let { it.phase == QuizPhase.WAITING_VOICE || it.phase == QuizPhase.SENDING || it.phase == QuizPhase.SENT || it.phase == QuizPhase.ANSWERED_ELSEWHERE } == true) leave()
        else current?.takeIf { it.leavesNow() }?.let { goOn(it) }
    }

    override fun onStop() {
        current?.flushProgress()
        app.olauncher.helper.Dictation.removeListener(onDictation)
        current?.removeListener(onSession)
        current?.onShuffleFailed = null
        T3Sync.removeListener(onInbox)
        app.olauncher.t3.T3Drafts.removeListener(onDrafts)
        super.onStop()
    }

    override fun onDestroyView() {
        current?.setRenderHost(null)
        root = null
        showingClosed = false
        pager = null
        progressView = null
        pull = null
        drawHost = null
        sheets = null
        super.onDestroyView()
    }

    private fun leave() {
        if (!isAdded || !isResumed) return
        findNavController().popBackStack()
    }

    private fun onLastPage(questionId: String) = pageOf(questionId)?.let { it == pages.lastIndex } ?: false

    private fun inboxChanged() {
        val s = current ?: return
        if (s.phase == QuizPhase.WAITING_VOICE || s.phase == QuizPhase.SENDING || s.phase == QuizPhase.SENT) return
        val item = QuizSession.find(requireContext(), s.threadId, s.requestId)
        if (item == null) {
            s.missing()
        } else s.update(item)
    }

    private fun sessionChanged() {
        val s = current ?: return
        if (s.phase == QuizPhase.CLOSED) {
            if (!showingClosed) {
                closeOverlay()
                hideKeyboard()
                s.setRenderHost(null)
                pager = null
                showClosed(s)
            }
            return
        }
        if (showingClosed) showAgain(s)
        val view = pager ?: return
        val next = s.pages()
        val moved = next != pages
        if (moved) {
            val at = pages.getOrNull(view.currentItem)?.questionIds?.firstOrNull()
            pages = next
            adapter.notifyDataSetChanged()
            pageOf(at)?.let { if (it != view.currentItem) view.setCurrentItem(it, false) }
            showProgress()
        } else refreshPages(view)
        s.takeJump()?.let { id -> if (moved) view.doOnNextLayout { view.post { goTo(view, id) } } else goTo(view, id) }
        if (s.phase == QuizPhase.IDLE && s.leavesNow()) return goOn(s)
        when (s.phase) {
            // The send has started: the page closes at once, a failure comes later as its own toast
            QuizPhase.SENDING, QuizPhase.SENT -> if (!leaving) {
                leaving = true
                requireContext().showToast(getString(if (s.held) R.string.t3_sends_after_restart else if (s.sentWithFiles && s.phase == QuizPhase.SENDING) R.string.t3q_sending else R.string.t3q_sent))
                leave()
            }
            QuizPhase.WAITING_VOICE -> if (!leaving) {
                leaving = true
                leave()
            }
            QuizPhase.FAILED -> if (!shownFailure) {
                shownFailure = true
                undoBarLike(s.offlineWords ?: getString(R.string.t3q_send_failed), getString(R.string.t3q_retry)) { shownFailure = false; s.retry() }
            }
            QuizPhase.ANSWERED_ELSEWHERE -> if (!leaving) {
                leaving = true
                gone = true
                requireContext().showToast(getString(R.string.t3q_already))
                leave()
            }
            else -> shownFailure = false
        }
    }

    private fun goTo(view: ViewPager2, id: String) {
        val to = pageOf(id) ?: return
        if (pager === view && to != view.currentItem) view.setCurrentItem(to, true)
    }

    private fun goOn(s: QuizSession) {
        if (leaving || !isAdded || !isResumed) return
        leaving = true
        s.leave()
        hideKeyboard()
        val context = requireContext()
        val drawing = s.pages().map { it.id }.firstOrNull { s.isShuffling(it) }?.let { s.pendingKind(it) }
        context.showToast(getString(if (drawing == T3PendingShuffle.MOCKUPS) R.string.t3q_drawing_mockups else R.string.t3q_shuffling))
        val next = QuizLogic.nextWaiting(T3Sync.everyItem(context), { it.threadId == s.threadId && it.requestId == s.requestId }) { waits(context, it) }
        val nav = findNavController()
        if (next == null) {
            nav.popBackStack()
            return
        }
        val route = Routes.t3Quiz(next.threadId, next.requestId.orEmpty())
        nav.navigate(route.destination, route.args, NavOptions.Builder().setPopUpTo(R.id.t3QuizFragment, true)
            .setEnterAnim(R.anim.fade_enter).setExitAnim(R.anim.fade_exit).setPopEnterAnim(R.anim.fade_enter).setPopExitAnim(R.anim.fade_exit).build())
    }

    private fun waits(context: android.content.Context, item: app.olauncher.t3.T3Item): Boolean {
        if (item.kind != app.olauncher.t3.T3Kind.QUIZ || item.quiz == null || item.requestId == null || T3Inbox.snoozed(item)) return false
        val open = QuizSession.existing(item.threadId, item.requestId)?.phase
        if (open != null && open != QuizPhase.IDLE && open != QuizPhase.FAILED) return false
        val route = Routes.t3Quiz(item.threadId, item.requestId)
        return !QuizSession.onlyDrawings(context, item) && T3Gate.itemLock(context, item) == null &&
            T3Gate.lockedPage(context, route.destination, route.args) == null && !RowGate.locked(context, route.destination, route.args)
    }

    private fun showClosed(s: QuizSession) {
        val page = root ?: return
        val context = requireContext()
        showingClosed = true
        page.removeAllViews()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            addView(meta(s), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(18.dpToPx(), 16.dpToPx(), 18.dpToPx(), 2.dpToPx())
            })
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = getString(R.string.t3q_closed)
                textSize = Style.TEXT_TITLE
                setTextColor(ink)
                setTypeface(typeface, Typeface.BOLD)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(18.dpToPx(), 10.dpToPx(), 18.dpToPx(), 8.dpToPx())
            })
            addView(android.widget.ScrollView(context).apply {
                isFillViewport = true
                addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = s.answersSoFar()
                    textSize = Style.TEXT_BODY
                    setTextColor(QuizStyle.faint(ink, 210))
                    setShadowLayer(0f, 0f, 0f, 0)
                    setTextIsSelectable(true)
                    setPadding(18.dpToPx(), 0, 18.dpToPx(), 12.dpToPx())
                })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(app.olauncher.ui.cardButton(context, QuizStyle.AMBER, getString(R.string.t3q_send_as_reply)) { sendAsReply(s) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(18.dpToPx(), 8.dpToPx(), 18.dpToPx(), 24.dpToPx())
                })
        }
        val layout = PullDismissLayout(context).apply {
            addView(column)
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            pullUpTo(this@T3QuizFragment) { parent() }
        }
        pull = layout
        page.addView(layout)
        ViewCompat.setOnApplyWindowInsetsListener(page) { _, insets ->
            column.updatePadding(top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top,
                bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom)
            insets
        }
        ViewCompat.requestApplyInsets(page)
    }

    private fun sendAsReply(s: QuizSession) {
        if (leaving) return
        val app = requireContext().applicationContext
        if (!T3Store(app).signedIn) return
        leaving = true
        s.removeListener(onSession)
        s.sendAsReply { out, outcome, failure ->
            when (outcome) {
                T3SendOutcome.SENT -> app.showToast(app.getString(R.string.t3p_reply_sent))
                T3SendOutcome.WAIT -> app.showToast(T3QueueRows.waitingWords(app, out))
                T3SendOutcome.REFUSED -> app.showToast(failure?.message?.takeIf { failure.status != 0 } ?: app.getString(R.string.t3_cant_reach))
            }
        }
        if (isAdded) findNavController().popBackStack()
    }

    /** Every page showing draws what the session holds now */
    private fun refreshPages(view: ViewPager2) {
        val recycler = view.getChildAt(0) as? RecyclerView ?: return
        for (i in 0 until recycler.childCount) (recycler.getChildAt(i) as? QuizPageView)?.refresh()
    }

    // --- QuizHost ---

    override fun questionSheet(questionId: String) { sheets?.question(questionId) }

    override fun tapText(questionId: String, optionId: String) {
        val s = current ?: return
        if (s.isShuffling(questionId)) return
        val q = s.answerable(questionId) ?: return
        val before = s.draft(questionId)
        s.act(questionId) { qq, d -> QuizLogic.tapText(qq, d, optionId, s.quiz.notes) }
        afterTap(questionId, q, before)
    }

    override fun tapMark(questionId: String, optionId: String) {
        val s = current ?: return
        if (s.isShuffling(questionId)) return
        val q = s.answerable(questionId) ?: return
        val before = s.draft(questionId)
        s.act(questionId) { qq, d -> QuizLogic.toggle(qq, d, optionId) }
        afterTap(questionId, q, before)
    }

    /** A new single pick made while the box was empty goes on to the next page; a box just pointed at a note takes the keyboard */
    private fun afterTap(questionId: String, q: app.olauncher.t3.T3Question, before: QDraft) {
        val s = current ?: return
        val after = s.draft(questionId)
        val target = QuizLogic.boxTarget(q, after)
        when {
            QuizLogic.advancesOnTap(q, before, after) -> { hideKeyboard(); advance(questionId) }
            target != null && target != QuizLogic.boxTarget(q, before) -> pageView(questionId)?.focusBox()
        }
    }

    override fun boxToOwn(questionId: String) {
        val s = current ?: return
        if (s.draft(questionId).boxOn != null) s.act(questionId) { _, d -> QuizLogic.boxToOwn(d) }
    }

    override fun openMockup(questionId: String, optionId: String) {
        val s = current ?: return
        if (s.bitmap(s.answerable(questionId)?.let { QuizLogic.option(it, optionId) }?.mockupId) == null) return
        val list = s.shownOptions(questionId).filter { it.mockupId != null }
        val answers = list.map { QuizFullScreen.Answer(it, s.bitmap(it.mockupId), s.hasFailed(it.mockupId), s.ratio(it.mockupId)) }
        hideKeyboard()
        showOverlay(QuizFullScreen.answers(requireContext(), answers, list.indexOfFirst { it.id == optionId }) { closeOverlay() })
    }

    override fun openPicture(mockupId: String) {
        val bitmap = current?.bitmap(mockupId) ?: return
        hideKeyboard()
        showOverlay(QuizFullScreen.picture(requireContext(), bitmap) { closeOverlay() })
    }

    override fun explain(explanation: app.olauncher.t3.T3Explanation) {
        hideKeyboard()
        app.olauncher.ui.Sheet(requireContext())
            .setMascot(app.olauncher.ui.Mascot.SETTINGS)
            .setTitle(explanation.term)
            .setMessage(explanation.text)
            .show()
    }

    override fun drawOn(questionId: String, optionId: String) {
        if (current?.isShuffling(questionId) != false) return
        startDrawing(questionId, optionId)
    }

    override fun done(questionId: String) = hideKeyboard()

    override fun next(questionId: String) {
        val s = current ?: return
        val view = pager ?: return
        if (s.isShuffling(questionId) && !s.settings.sendRest) return
        hideKeyboard()
        if (s.status(questionId) == QStatus.OPEN && !s.isShuffling(questionId) && !s.hasVoicePending(questionId)) s.act(questionId) { _, d -> QuizLogic.skip(d) }
        when (val on = s.afterAnswer(questionId)) {
            is QuizLogic.Onward.To -> return goTo(view, on.id)
            QuizLogic.Onward.Leave -> { s.mustLeave(); return goOn(s) }
            null -> Unit
        }
        val at = pageOf(questionId) ?: view.currentItem
        if (at < pages.lastIndex) {
            view.setCurrentItem(at + 1, true)
            return
        }
        if (!s.sendNow()) {
            // Unfinished shuffle = Wait: the quiz waits for the new list, shown on its question
            requireContext().showToast(getString(R.string.t3q_wait_shuffle))
            pages.map { it.id }.firstOrNull { s.isShuffling(it) }?.let { pageOf(it) }?.let { if (it != view.currentItem) view.setCurrentItem(it, true) }
        }
    }

    override fun voiceNext(questionId: String, bar: app.olauncher.ui.t3ui.ComposeBar) {
        val s = current ?: return bar.stopThenSend()
        if (!app.olauncher.t3.T3VoiceSend.on(requireContext()) || s.isShuffling(questionId) && !s.settings.sendRest) return bar.stopThenSend()
        s.page = findNavController().currentDestination?.id?.let { it to Bundle(requireArguments()) }
        s.voiceWords(questionId)
        next(questionId)
    }

    override fun newMockups(questionId: String) = reshuffle(questionId, T3PendingShuffle.MOCKUPS)

    override fun shuffle(questionId: String) = reshuffle(questionId, T3PendingShuffle.SHUFFLE)

    private fun reshuffle(questionId: String, kind: String) {
        if (session.isShuffling(questionId)) return
        hideKeyboard()
        val sends = onLastPage(questionId) && (kind != T3PendingShuffle.MOCKUPS || !session.quiz.shuffleAvailable)
        if (sends) session.shuffleAndSend(questionId, kind) else session.shuffle(questionId, kind)
    }

    override fun youDecide(questionId: String) {
        if (session.isShuffling(questionId)) return
        hideKeyboard()
        session.act(questionId) { _, d -> QuizLogic.youDecide(d) }
        if (onLastPage(questionId) && session.afterAnswer(questionId) == null) session.sendAtOnce() else advance(questionId)
    }

    override fun attachFile(questionId: String) { app.olauncher.ui.T3Pickers.of(this)?.pickFiles(session.attachKey(questionId)) }

    override fun takePhoto(questionId: String) { app.olauncher.ui.T3Pickers.of(this)?.takePhoto(session.attachKey(questionId)) }

    override fun attachImage(questionId: String) { app.olauncher.ui.T3Pickers.of(this)?.pickImages(session.attachKey(questionId)) }

    override fun bindShot(view: app.olauncher.ui.t3ui.RecentShotView, questionId: () -> String) {
        view.bind(this, shotAccess, { session.attachKey(questionId()) }, {})
        view.refresh()
    }

    override fun screenshots(questionId: String) {
        hideKeyboard()
        app.olauncher.ui.t3ui.ScreenshotsPage.open(this, shotAccess, session.attachKey(questionId))
    }

    override fun openAdded(questionId: String) {
        hideKeyboard()
        val target = app.olauncher.ui.T3Target(session.attachKey(questionId), session.item.environmentId, null, false, "")
        app.olauncher.ui.t3ui.T3AddedPage.open(this, target.draftKey, { a -> openAddedFile(a) }) { a -> removeAdded(a, target) }
    }

    override fun clearText(questionId: String) {
        session.write(questionId, "")
        pageView(questionId)?.resetBox()
    }

    private fun pageView(questionId: String): QuestionPageView? {
        val recycler = pager?.getChildAt(0) as? RecyclerView ?: return null
        return (0 until recycler.childCount).map { recycler.getChildAt(it) }.filterIsInstance<QuestionPageView>().firstOrNull { it.qid == questionId }
    }

    private fun hideKeyboard() {
        val view = view ?: return
        view.findFocus()?.clearFocus()
        (requireContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun advance(questionId: String) {
        val s = current ?: return
        val view = pager ?: return
        val on = s.afterAnswer(questionId)
        if (on == QuizLogic.Onward.Leave) {
            view.postDelayed({ if (pager === view && current === s && s.afterAnswer(questionId) == QuizLogic.Onward.Leave) { s.mustLeave(); goOn(s) } }, 160)
            return
        }
        val target = (on as? QuizLogic.Onward.To)?.id ?: QuizLogic.after(s.quiz, s.drafts, s.order, questionId, s.settings.followUps) ?: return
        view.postDelayed({ pageOf(target)?.let { if (pager === view && it != view.currentItem) view.setCurrentItem(it, true) } }, 160)
    }

    // --- Full screen, drawing ---

    private var overlay: View? = null

    /** Lays [v] over the pages (a full-screen question or mockup, or drawing); Back and its own pull close it */
    private fun showOverlay(v: View) {
        val host = drawHost ?: return
        closeOverlay()
        overlay = v
        host.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        lockPages(true)
    }

    private fun closeOverlay() {
        overlay?.let { drawHost?.removeView(it) }
        overlay = null
        lockPages(false)
    }

    private fun startDrawing(questionId: String, optionId: String) {
        val s = current ?: return
        val option = s.answerable(questionId)?.let { QuizLogic.option(it, optionId) } ?: return
        val bitmap = s.bitmap(option.mockupId) ?: return
        hideKeyboard()
        showOverlay(DrawOverlay(requireContext(), bitmap, s.draft(questionId).drawings[optionId], option.mockupId) { result ->
            s.act(questionId) { _, d -> QuizLogic.withDrawing(d, optionId, result) }
            closeOverlay()
        })
    }

    private var overlayLock = false

    private fun lockPages(on: Boolean) {
        overlayLock = on
        back.isEnabled = on
        applyLock()
    }

    private fun applyLock() {
        val on = overlayLock || app.olauncher.helper.Dictation.active
        pull?.locked = on
        pager?.isUserInputEnabled = !on
    }

    private val onDictation: () -> Unit = { applyLock() }

}

/** A bar at the bottom like the undo bar, with [action] in place of Undo: for a send that failed */
internal fun Fragment.undoBarLike(text: String, action: String, onTap: () -> Unit) {
    val activity = activity ?: return
    val root = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
    root.findViewWithTag<View>("t3qBar")?.let { root.removeView(it) }
    val context = root.context
    val ink = context.getColorFromAttr(R.attr.primaryColor)
    val dark = ColorUtils.calculateLuminance(ink) > 0.5
    val bar = LinearLayout(context).apply {
        tag = "t3qBar"
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = Style.radiusLarge
            setColor(Style.panel(dark))
            setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, 60))
        }
        elevation = 8.dpToPx().toFloat()
        setPadding(18.dpToPx(), 2.dpToPx(), 4.dpToPx(), 2.dpToPx())
        isClickable = true
    }
    val remove = Runnable { root.removeView(bar) }
    bar.addView(TextView(context, null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = Style.TEXT_BODY
        setTextColor(ink)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    bar.addView(TextView(context, null, 0, R.style.TextSmall).apply {
        this.text = action
        textSize = Style.TEXT_BODY
        setTextColor(ink)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(16.dpToPx(), 12.dpToPx(), 16.dpToPx(), 12.dpToPx())
        setBackgroundResource(android.R.drawable.list_selector_background)
        setOnClickListener { bar.removeCallbacks(remove); root.removeView(bar); onTap() }
    })
    root.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
        setMargins(12.dpToPx(), 0, 12.dpToPx(), 48.dpToPx())
    })
    bar.postDelayed(remove, 8000)
}
