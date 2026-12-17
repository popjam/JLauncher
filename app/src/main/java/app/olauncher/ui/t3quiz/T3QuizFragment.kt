package app.olauncher.ui.t3quiz

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Sync
import kotlin.math.abs

import app.olauncher.ui.NavRoute
import app.olauncher.ui.ProjectFolders
import app.olauncher.ui.PullDismissLayout
import app.olauncher.ui.Routes
import app.olauncher.ui.Style
import app.olauncher.ui.neighboursAfterFirstFrame
import app.olauncher.ui.dismissUndoBar
import app.olauncher.ui.undoBar
import kotlin.concurrent.thread

/** The page that opens an Inbox quiz: [Routes.t3Quiz] */
fun Routes.t3Quiz(threadId: String, requestId: String): NavRoute =
    NavRoute(R.id.t3QuizFragment, bundleOf(T3QuizFragment.THREAD to threadId, T3QuizFragment.REQUEST to requestId), "$threadId/$requestId")

/**
 * A quiz from T3, answered on the phone. The pages sit side by side like every JLauncher pager (swipe left for the next
 * question, right for the previous): the word-only questions together on one page of rows, every question with
 * pictures (or several picks) on a page of option cards. When the last question gets its answer (a pick, You decide or Skip)
 * the answers go out after the undo bar's few seconds. What was done lives in a [QuizSession], not here.
 */
class T3QuizFragment : Fragment(), QuizHost {

    companion object {
        const val THREAD = "t3q.thread"
        const val REQUEST = "t3q.request"

        /** How far left a swipe on the last page has to go to end the round, in dp */
        private const val SWIPE_END = 64

        /** What the agent is told when the user asks for mockups of the options */
        const val MOCK_IT_UP = "Keep these exact options and add a mockup for each one."

    }

    private var current: QuizSession? = null
    override val session: QuizSession get() = current!!

    private var pager: ViewPager2? = null
    private var pull: PullDismissLayout? = null
    private var drawHost: FrameLayout? = null
    private var pages = emptyList<QPage>()
    private var shownArmed = 0
    private var shownFailure = false
    private var undoShown = false
    private var sheets: QuizSheets? = null
    private var gone = false

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeDrawing()
    }

    private val onSession = { sessionChanged() }
    private val onInbox = { inboxChanged() }

    private val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = pages.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view = CardsPageView(parent.context, this@T3QuizFragment)
            view.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            return object : RecyclerView.ViewHolder(view) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            (holder.itemView as CardsPageView).bind(pages[position], position, pages.size)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val args = requireArguments()
        val threadId = args.getString(THREAD).orEmpty()
        val requestId = args.getString(REQUEST).orEmpty()
        val found = QuizSession.existing(threadId, requestId) ?: QuizSession.find(context, threadId, requestId)?.let { QuizSession.of(context, it) }
        current = found
        if (found != null && MockupRenderer.warmUp(context)) (activity as? androidx.appcompat.app.AppCompatActivity)?.delegate?.applyDayNight()
        val page = object : FrameLayout(context) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                watchEndSwipe(ev)
                return super.dispatchTouchEvent(ev)
            }
        }.apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            isFocusable = true
        }
        if (found == null) {
            gone = true
            return page
        }
        sheets = QuizSheets(context, this) { question, option -> startDrawing(question, option) }
        pages = found.pages()
        val start = pageOf(found.at) ?: pages.indexOfFirst { p -> p.questionIds.any { found.question(it)?.let { q -> QuizLogic.status(q, found.draft(it)) == QStatus.OPEN } == true } }.coerceAtLeast(0)
        val outer = ViewPager2(context).apply {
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
                    // Leaving a multi-select question is what makes its picks count
                    found.settle(id)
                    hideKeyboard()
                }
            })
        }
        pager = outer
        val layout = PullDismissLayout(context).apply {
            addView(outer)
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            pullUpTo(this@T3QuizFragment) { parent() }
        }
        pull = layout
        page.addView(layout)
        drawHost = FrameLayout(context).also { page.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
        return page
    }

    /** Pulling up from the bottom goes to the Inbox the quiz came from */
    private fun parent(): NavRoute = runCatching { ProjectFolders.route(requireContext(), "t3/inbox") }.getOrElse { Routes.home() }

    private fun pageOf(question: String?): Int? = question?.let { id -> pages.indexOfFirst { id in it.questionIds }.takeIf { it >= 0 } }

    override fun onStart() {
        super.onStart()
        val s = current ?: return
        s.addListener(onSession)
        s.onShuffleFailed = { requireContext().showToast(getString(R.string.t3q_shuffle_failed)) }
        T3Sync.addListener(onInbox)
        val app = requireContext().applicationContext
        thread(name = "t3-quiz-inbox") { T3Sync.refresh(app) }
        shownArmed = s.armed
        sessionChanged()
    }

    override fun onResume() {
        super.onResume()
        if (gone || current?.let { it.phase == QuizPhase.SENT || it.phase == QuizPhase.ANSWERED_ELSEWHERE } == true) leave()
    }

    override fun onStop() {
        current?.removeListener(onSession)
        current?.onShuffleFailed = null
        T3Sync.removeListener(onInbox)
        super.onStop()
    }

    override fun onDestroyView() {
        pager = null
        pull = null
        drawHost = null
        sheets = null
        super.onDestroyView()
    }

    /** The page isn't wanted any more (sent, or answered somewhere else): back to where it was opened from */
    private fun leave() {
        if (isAdded && isResumed) findNavController().popBackStack()
    }

    private fun inboxChanged() {
        val s = current ?: return
        if (s.phase == QuizPhase.SENDING || s.phase == QuizPhase.SENT) return
        val item = QuizSession.find(requireContext(), s.threadId, s.requestId)
        if (item == null) {
            if (s.phase != QuizPhase.ANSWERED_ELSEWHERE) {
                requireContext().showToast(getString(R.string.t3q_already))
                gone = true
                leave()
            }
        } else s.update(item)
    }

    private fun sessionChanged() {
        val s = current ?: return
        val view = pager ?: return
        val next = s.pages()
        if (next != pages) {
            val at = pages.getOrNull(view.currentItem)?.questionIds?.firstOrNull()
            pages = next
            adapter.notifyDataSetChanged()
            pageOf(at)?.let { if (it != view.currentItem) view.setCurrentItem(it, false) }
        } else refreshPages(view)
        // After a shuffle the page goes on to the next open question
        s.takeJump()?.let { id -> pageOf(id)?.let { if (it != view.currentItem) view.setCurrentItem(it, true) } }
        if (s.phase != QuizPhase.ARMED && undoShown) {
            undoShown = false
            dismissUndoBar()
        }
        when (s.phase) {
            QuizPhase.ARMED -> if (s.armed != shownArmed) {
                shownArmed = s.armed
                undoShown = true
                undoBar(getString(R.string.t3q_sending)) { s.undo() }
            }
            QuizPhase.FAILED -> if (!shownFailure) {
                shownFailure = true
                undoBarLike(getString(R.string.t3q_send_failed), getString(R.string.t3q_retry)) { shownFailure = false; s.retry() }
            }
            QuizPhase.SENT -> {
                requireContext().showToast(getString(R.string.t3q_sent))
                leave()
            }
            QuizPhase.ANSWERED_ELSEWHERE -> {
                requireContext().showToast(getString(R.string.t3q_already))
                leave()
            }
            else -> shownFailure = false
        }
    }

    /** Every page showing draws what the session holds now */
    private fun refreshPages(view: ViewPager2) {
        val recycler = view.getChildAt(0) as? RecyclerView ?: return
        for (i in 0 until recycler.childCount) (recycler.getChildAt(i) as? QuizPageView)?.refresh()
    }

    // --- QuizHost ---

    override fun questionSheet(questionId: String) { sheets?.question(questionId) }

    override fun optionSheet(questionId: String, optionId: String) { sheets?.option(questionId, optionId) }

    override fun tapOption(questionId: String, optionId: String) {
        if (session.isShuffling(questionId)) return
        val q = session.question(questionId) ?: return
        session.act(questionId) { qq, d -> QuizLogic.toggle(qq, d, optionId, session.quiz.notes) }
        // Text in the box when an option is picked goes along as that pick's note
        if (session.quiz.notes && optionId in QuizLogic.picks(q, session.draft(questionId))) {
            session.takeNote(questionId)?.let { note -> session.act(questionId) { qq, d -> QuizLogic.noteOn(qq, d, optionId, note, true) } }
            refreshPages(pager ?: return)
        }
        // One pick answers the question: on to the next. Several picks wait until the user leaves the question.
        if (!q.multiSelect && QuizLogic.picks(q, session.draft(questionId)).isNotEmpty()) advance(questionId)
    }

    override fun ownAnswer(questionId: String) {
        hideKeyboard()
        if (session.isShuffling(questionId)) return
        val q = session.question(questionId) ?: return
        // Without own answers the box only carries a note for Shuffle and You decide
        if (!q.allowCustomAnswer) return
        val text = session.takeNote(questionId)
        session.act(questionId) { _, d -> QuizLogic.ownAnswer(d, text.orEmpty()) }
        refreshPages(pager ?: return)
        if (text != null) advance(questionId)
    }

    override fun mockItUp(questionId: String) {
        if (session.isShuffling(questionId)) return
        hideKeyboard()
        // A shuffle that keeps the options and asks for a picture of each: the question goes to the back like a shuffle
        session.shuffle(questionId, listOfNotNull(MOCK_IT_UP, session.takeNote(questionId)).joinToString(" "))
    }

    override fun shuffle(questionId: String) {
        if (session.isShuffling(questionId)) return
        hideKeyboard()
        session.shuffle(questionId, session.takeNote(questionId))
    }

    override fun youDecide(questionId: String) {
        if (session.isShuffling(questionId)) return
        hideKeyboard()
        val note = session.takeNote(questionId)
        session.act(questionId) { _, d -> QuizLogic.youDecide(d, note) }
        advance(questionId)
    }

    override fun clearText(questionId: String) {
        hideKeyboard()
        session.takeNote(questionId)
        if (session.draft(questionId).ownReplaces) session.act(questionId) { _, d -> QuizLogic.ownAnswer(d, "") }
        refreshPages(pager ?: return)
    }

    private fun hideKeyboard() {
        val view = view ?: return
        view.findFocus()?.clearFocus()
        (requireContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    /** The pages go on after [questionId] is answered: the next question, or from the last the first one still open */
    private fun advance(questionId: String) {
        val s = current ?: return
        val view = pager ?: return
        val target = QuizLogic.after(s.quiz, s.drafts, s.order, questionId)?.let { pageOf(it) } ?: return
        view.postDelayed({ if (pager === view && target != view.currentItem) view.setCurrentItem(target, true) }, 160)
    }

    // --- The end of the round ---

    private var downX = 0f
    private var downY = 0f
    private var downOnLast = false

    /** A swipe to the left that starts and ends on the last page has no page to go to: it ends the round */
    private fun watchEndSwipe(ev: MotionEvent) {
        val view = pager ?: return
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                downOnLast = drawing == null && pages.isNotEmpty() && view.currentItem == pages.lastIndex
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> downOnLast = false
            MotionEvent.ACTION_UP -> {
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (downOnLast && drawing == null && view.currentItem == pages.lastIndex && dx < -SWIPE_END.dpToPx() && abs(dx) > 2 * abs(dy)) view.post { endRound() }
                downOnLast = false
            }
        }
    }

    /** Everything answered: the send is armed (the undo bar shows); else the first open question is shown */
    private fun endRound() {
        val s = current ?: return
        val open = QuizLogic.nextOpen(s.quiz, s.drafts, s.order)
        if (open != null) {
            pageOf(open)?.let { target -> pager?.takeIf { it.currentItem != target }?.setCurrentItem(target, true) }
        } else s.finishRound()
    }

    // --- Drawing ---

    private var drawing: DrawOverlay? = null

    private fun startDrawing(questionId: String, optionId: String) {
        val s = current ?: return
        val q = s.question(questionId) ?: return
        val option = QuizLogic.option(q, optionId) ?: return
        val bitmap = s.bitmap(option.mockupId) ?: return
        val host = drawHost ?: return
        val overlay = DrawOverlay(requireContext(), bitmap, s.draft(questionId).drawings[optionId], option.mockupId) { result ->
            s.act(questionId) { qq, d -> QuizLogic.withDrawing(d, optionId, result) }
            closeDrawing()
        }
        drawing = overlay
        host.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        lockPages(true)
    }

    private fun closeDrawing() {
        drawing?.let { drawHost?.removeView(it) }
        drawing = null
        lockPages(false)
    }

    private fun lockPages(on: Boolean) {
        pull?.locked = on
        pager?.isUserInputEnabled = !on
        back.isEnabled = on
    }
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
