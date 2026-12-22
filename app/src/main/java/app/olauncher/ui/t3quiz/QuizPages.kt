package app.olauncher.ui.t3quiz

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.T3Option
import app.olauncher.t3.T3PendingShuffle
import app.olauncher.t3.T3Question
import app.olauncher.t3.T3Store
import app.olauncher.ui.Style
import app.olauncher.ui.t3ui.ComposeBar
import app.olauncher.ui.t3ui.HoldAction
import app.olauncher.ui.t3ui.MarkdownText


internal object QuizStyle {
    const val AMBER = 0xFFF59E0B.toInt()
    const val ON_AMBER = 0xFF111111.toInt()
    fun faint(color: Int, alpha: Int) = ColorUtils.setAlphaComponent(color, alpha)

    const val PICTURE_MIN = 72
    const val DESCRIPTION_LINES = 4
    const val QUESTION_LINES = 3
    const val QUESTION_MAX = 0.5f
}

internal interface QuizHost {
    val session: QuizSession

    fun bindShot(view: app.olauncher.ui.t3ui.RecentShotView, questionId: () -> String)

    fun questionSheet(questionId: String)

    fun tapText(questionId: String, optionId: String)

    fun tapMark(questionId: String, optionId: String)

    fun boxToOwn(questionId: String)

    fun openMockup(questionId: String, optionId: String)

    fun openPicture(mockupId: String)

    fun explain(explanation: app.olauncher.t3.T3Explanation)

    fun drawOn(questionId: String, optionId: String)

    fun done(questionId: String)

    fun next(questionId: String)

    fun voiceNext(questionId: String, bar: ComposeBar)

    fun shuffle(questionId: String)

    fun newMockups(questionId: String)

    fun youDecide(questionId: String)

    fun clearText(questionId: String)

    val keyboardUp: Boolean

    fun attachFile(questionId: String)
    fun takePhoto(questionId: String)
    fun attachImage(questionId: String)
    fun screenshots(questionId: String)
    fun openAdded(questionId: String)
}

internal interface QuizPageView {
    /** Draws again what the session holds now */
    fun refresh()
}

/** "Shuffling" or "Drawing mockups": what a question waiting for a shuffle shows */
internal fun waitingText(context: Context, session: QuizSession, id: String): String =
    context.getString(if (session.pendingKind(id) == T3PendingShuffle.MOCKUPS) R.string.t3q_drawing_mockups else R.string.t3q_shuffling)

/** What a question's answer says (and what the sheets show as its answer) */
internal fun answerText(context: Context, session: QuizSession, q: T3Question): String {
    val d = session.draft(q.id)
    val aq = session.answerable(q.id) ?: q
    return when {
        session.isShuffling(q.id) -> waitingText(context, session, q.id)
        d.youDecide -> context.getString(R.string.t3q_you_decide)
        d.skipped -> context.getString(R.string.t3q_skipped)
        else -> {
            val picks = QuizLogic.picks(aq, d).mapNotNull { QuizLogic.option(aq, it)?.label }
            when {
                picks.isNotEmpty() -> picks.joinToString(", ")
                !d.custom.isNullOrBlank() -> d.custom.trim()
                d.drawings.isNotEmpty() -> context.getString(R.string.t3q_drawn)
                session.attached(q.id).isNotEmpty() -> context.getString(R.string.t3p_added, session.attached(q.id).size)
                else -> context.getString(R.string.t3q_none)
            }
        }
    }
}

internal class OptionRow(context: Context, private val host: QuizHost) : LinearLayout(context) {

    private val picture = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
    }
    private val noPreview = TextView(context, null, 0, R.style.TextSmall).apply {
        text = context.getString(R.string.t3q_no_preview)
        textSize = Style.TEXT_SMALL
        setTextColor(QuizStyle.faint(context.getColorFromAttr(R.attr.primaryColor), 140))
        setShadowLayer(0f, 0f, 0f, 0)
        gravity = Gravity.CENTER
    }
    private val pictureBox = FrameLayout(context).apply {
        addView(picture, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(noPreview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }
    private val markArea = FrameLayout(context)
    private val mark = TextView(context, null, 0, R.style.TextSmall)
    private val label = TextView(context, null, 0, R.style.TextLarge)
    private val star = TextView(context, null, 0, R.style.TextSmall)
    private val description = TermTextView(context, R.style.TextSmall)
    private val extra = TextView(context, null, 0, R.style.TextSmall)
    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private val texts = LinearLayout(context).apply { orientation = VERTICAL }
    private val block = LinearLayout(context)
    private val divider = View(context)
    private var qid = ""
    var oid = ""
        private set

    var room: () -> Int = { 0 }
    private var ratio = 1f

    init {
        orientation = VERTICAL
        clipToOutline = true
        isClickable = true
        isFocusable = true
        mark.apply { gravity = Gravity.CENTER; textSize = 13f; setTypeface(typeface, Typeface.BOLD); setTextColor(QuizStyle.ON_AMBER); setShadowLayer(0f, 0f, 0f, 0) }
        markArea.addView(mark, FrameLayout.LayoutParams(22.dpToPx(), 22.dpToPx(), Gravity.TOP or Gravity.START).apply { topMargin = 2.dpToPx() })
        markArea.setOnClickListener { host.tapMark(qid, oid) }
        markArea.setPadding(0, 0, 0, 0)
        label.apply {
            textSize = Style.TEXT_BODY + 3
            setTextColor(ink)
        }
        star.apply { text = "★"; textSize = Style.TEXT_BODY; setTextColor(QuizStyle.AMBER); setPadding(8.dpToPx(), 2.dpToPx(), 0, 0) }
        val top = LinearLayout(context)
        top.addView(label, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(star)
        texts.addView(top)
        description.apply {
            textSize = Style.TEXT_SMALL
            setTextColor(ink)
            alpha = 0.6f
            setPadding(0, 3.dpToPx(), 0, 0)
        }
        texts.addView(description)
        extra.apply {
            textSize = Style.TEXT_SMALL
            setTextColor(QuizStyle.AMBER)
            setPadding(0, 4.dpToPx(), 0, 0)
        }
        texts.addView(extra)
        block.addView(markArea, LayoutParams(34.dpToPx(), ViewGroup.LayoutParams.MATCH_PARENT))
        block.addView(texts, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(pictureBox, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))
        addView(block, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(divider, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dpToPx()))
        setOnClickListener { host.tapText(qid, oid) }
        picture.setOnClickListener { host.openMockup(qid, oid) }
        val draw = OnLongClickListener {
            if (host.session.bitmap(currentMockup) == null) return@OnLongClickListener false
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            host.drawOn(qid, oid)
            true
        }
        picture.setOnLongClickListener(draw)
        setOnLongClickListener(draw)
    }

    private var currentMockup: String? = null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (pictureBox.visibility == VISIBLE) {
            val inner = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
            block.measure(MeasureSpec.makeMeasureSpec(inner, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val natural = (inner / ratio).toInt()
            val space = room()
            val fits = if (space > 0) space - block.measuredHeight else natural
            val height = minOf(natural, fits).coerceAtLeast(QuizStyle.PICTURE_MIN.dpToPx())
            val lp = pictureBox.layoutParams as LayoutParams
            if (lp.height != height) lp.height = height
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun frame(picked: Boolean, multi: Boolean, style: Int) {
        val boxes = style == T3Store.OPTION_BOXES
        mark.text = if (picked && multi) "✓" else ""
        mark.background = GradientDrawable().apply {
            if (multi) cornerRadius = 5.dpToPx().toFloat() else shape = GradientDrawable.OVAL
            if (picked) setColor(QuizStyle.AMBER) else setStroke(2.dpToPx(), QuizStyle.faint(ink, 150))
        }
        background = if (boxes) GradientDrawable().apply {
            cornerRadius = 18.dpToPx().toFloat()
            setColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            if (picked) setStroke(2.dpToPx(), QuizStyle.AMBER) else setStroke(1.dpToPx(), QuizStyle.faint(ink, 90))
        } else null
        val side = if (boxes) 14 else 4
        block.setPadding(side.dpToPx(), 12.dpToPx(), side.dpToPx(), 12.dpToPx())
        divider.visibility = if (style == T3Store.OPTION_LINES) VISIBLE else GONE
        divider.setBackgroundColor(QuizStyle.faint(ink, 50))
    }

    fun bind(q: T3Question, option: T3Option, style: Int) {
        qid = q.id
        oid = option.id
        val session = host.session
        val aq = session.answerable(q.id) ?: q
        val d = session.draft(q.id)
        val picked = option.id in QuizLogic.picks(aq, d)
        currentMockup = option.mockupId
        val hasPicture = option.mockupId != null
        val failed = session.hasFailed(option.mockupId)
        pictureBox.visibility = if (hasPicture) VISIBLE else GONE
        if (hasPicture) {
            val bitmap = session.bitmap(option.mockupId)
            picture.setImageBitmap(bitmap)
            picture.visibility = if (failed) GONE else VISIBLE
            noPreview.visibility = if (failed) VISIBLE else GONE
            pictureBox.setBackgroundColor(QuizStyle.faint(ink, if (failed) 24 else 16))
            picture.isClickable = bitmap != null
            picture.isLongClickable = bitmap != null
            val next = session.ratio(option.mockupId).takeIf { it > 0f && it.isFinite() } ?: 1f
            if (next != ratio) { ratio = next; requestLayout() }
        }
        val boxes = hasPicture || style == T3Store.OPTION_BOXES
        val labelInk = if (picked && !boxes) QuizStyle.AMBER else ink
        label.text = MarkdownText.of(context, option.label, labelInk, QuizStyle.AMBER)
        label.setTextColor(labelInk)
        star.visibility = if (option.recommended && session.quiz.showRecommended) VISIBLE else GONE
        val about = option.description?.takeIf { it.isNotBlank() }
        description.text = about?.let { QuizTerms.mark(MarkdownText.of(context, it, ink, QuizStyle.AMBER), q.explanations) }
        description.onTerm = if (q.explanations.isEmpty()) null else { e -> host.explain(e) }
        description.visibility = if (about == null) GONE else VISIBLE
        description.maxLines = if (hasPicture) QuizStyle.DESCRIPTION_LINES else Int.MAX_VALUE
        description.ellipsize = if (hasPicture) TextUtils.TruncateAt.END else null
        bindNote(q)
        val waiting = session.isShuffling(q.id)
        alpha = if (waiting) 0.4f else 1f
        for (v in listOf<View>(this, markArea, picture)) { v.isEnabled = !waiting }
        frame(picked, q.multiSelect, if (boxes) T3Store.OPTION_BOXES else style)
    }

    fun bindNote(q: T3Question) {
        val session = host.session
        val aq = session.answerable(q.id) ?: q
        val d = session.draft(q.id)
        val picked = oid in QuizLogic.picks(aq, d)
        val writing = QuizLogic.boxTarget(aq, d) == oid
        val note = d.notes[oid]?.takeIf { it.isNotBlank() && picked }
        val drawn = d.drawings.containsKey(oid)
        extra.text = listOfNotNull(
            when { note != null -> "✎ ${note.trim()}"; writing -> "✎"; else -> null },
            if (drawn) context.getString(R.string.t3q_drawn) else null,
        ).joinToString("\n")
        extra.visibility = if (extra.text.isNullOrBlank()) GONE else VISIBLE
    }
}

/** The pixel icons of the quiz page's buttons, in [app.olauncher.ui.StatIcons]' 11 by 11 grid style */
internal object QuizIcons {

    private fun icon(vararg rows: String) = rows.joinToString("\n")

    /** A die showing five: an outline with its pips */
    val DICE = icon(
        "...........",
        ".XXXXXXXXX.",
        ".X.......X.",
        ".X.X...X.X.",
        ".X.......X.",
        ".X...X...X.",
        ".X.......X.",
        ".X.X...X.X.",
        ".X.......X.",
        ".XXXXXXXXX.",
        "...........",
    )

    /** A robot's face: antenna, eyes, ears and a mouth */
    val ROBOT = icon(
        ".....X.....",
        ".....X.....",
        ".XXXXXXXXX.",
        ".X.......X.",
        ".X..X.X..X.",
        "XX..X.X..XX",
        "XX.......XX",
        ".X.XXXXX.X.",
        ".X.......X.",
        ".XXXXXXXXX.",
        "...........",
    )

    /** A picture: a frame with a sun and hills */
    val PICTURE = icon(
        "...........",
        "...........",
        ".XXXXXXXXX.",
        ".X.......X.",
        ".X.....X.X.",
        ".X.......X.",
        ".X..X....X.",
        ".X.XXX.X.X.",
        ".XXXXXXXXX.",
        "...........",
        "...........",
    )

    const val RED = 0xFFE53935.toInt()
}

internal class CappedScrollView(context: Context) : ScrollView(context) {
    var cap = Int.MAX_VALUE

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = MeasureSpec.getSize(heightMeasureSpec)
        val limit = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) cap else minOf(cap, size)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
    }
}

internal class QuestionPageView(context: Context, private val host: QuizHost) : LinearLayout(context), QuizPageView {

    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    var qid = ""
        private set
    private val ask = QuestionText(context)
    private var askFor: Pair<String, Any>? = null
    private val askScroll = CappedScrollView(context)
    private var unfolded = false
    private val waiting = TextView(context, null, 0, R.style.TextSmall)
    private val sets = LinearLayout(context)
    private val earlier = arrow("‹")
    private val later = arrow("›")
    private val setText = TextView(context, null, 0, R.style.TextSmall)
    private val options = LinearLayout(context).apply { orientation = VERTICAL }
    private val scroll = SnapScrollView(context).apply { gap = 10.dpToPx() }
    private val bar = ComposeBar(context, doneKey = true).apply { dropOnDetach = true }
    private val column = LinearLayout(context)
    private val shot = app.olauncher.ui.t3ui.RecentShotView(context)
    private val added = TextView(context, null, 0, R.style.TextSmall).apply {
        textSize = Style.TEXT_BODY
        setTextColor(QuizStyle.AMBER)
        setPadding(18.dpToPx(), 6.dpToPx(), 18.dpToPx(), 6.dpToPx())
        visibility = GONE
        setOnClickListener { host.openAdded(qid) }
    }

    private val rows = ArrayList<OptionRow>()
    private var rowsFor: List<String> = emptyList()
    private var rowsStyle = -1
    private var boxFor = ""
    private var boxTargetShown: String? = null

    private val snapCards = { if (unfolded) emptyList() else rows.map { (options.top + it.top)..(options.top + it.bottom) } }
    private var roomDown = 0
    private val cardRoom = {
        if (!host.keyboardUp || roomDown == 0) roomDown = scroll.viewport - 2 * scroll.gap
        roomDown
    }

    private fun arrow(glyph: String) = TextView(context, null, 0, R.style.TextSmall).apply {
        text = glyph
        textSize = Style.TEXT_BODY + 5
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(QuizStyle.AMBER)
        gravity = Gravity.CENTER
        setShadowLayer(0f, 0f, 0f, 0)
        setPadding(14.dpToPx(), 4.dpToPx(), 14.dpToPx(), 6.dpToPx())
    }

    init {
        orientation = VERTICAL
        ask.apply {
            setTextSize(Style.TEXT_BODY + 4)
            setTextColor(ink)
            maxLines = QuizStyle.QUESTION_LINES
            setPadding(18.dpToPx(), 4.dpToPx(), 18.dpToPx(), 10.dpToPx())
            onTerm = { e -> host.explain(e) }
            onPicture = { host.session.question(qid)?.pictureId?.let { host.openPicture(it) } }
            setOnClickListener { toggleQuestion() }
            setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                host.questionSheet(qid)
                true
            }
        }
        askScroll.apply {
            overScrollMode = OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(ask)
        }
        waiting.apply {
            textSize = Style.TEXT_SMALL
            setTextColor(QuizStyle.AMBER)
            setPadding(18.dpToPx(), 0, 18.dpToPx(), 8.dpToPx())
        }
        setText.apply { textSize = Style.TEXT_BODY; setTextColor(QuizStyle.AMBER) }
        sets.apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, 0, 4.dpToPx(), 2.dpToPx())
            addView(earlier)
            addView(setText)
            addView(later)
        }
        earlier.setOnClickListener { host.session.showSet(qid, host.session.shownSet(qid) - 1) }
        later.setOnClickListener { host.session.showSet(qid, host.session.shownSet(qid) + 1) }
        earlier.contentDescription = context.getString(R.string.t3q_earlier_list)
        later.contentDescription = context.getString(R.string.t3q_later_list)
        column.apply {
            orientation = VERTICAL
            setPadding(0, 0, 0, 12.dpToPx())
            setOnClickListener { host.boxToOwn(qid) }
        }
        column.addView(options, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        scroll.apply {
            overScrollMode = OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            addView(column)
        }
        bar.apply {
            onTextChanged = { text ->
                host.session.write(qid, text)
                rows.forEach { row -> host.session.question(qid)?.let { row.bindNote(it) } }
            }
            onDone = { host.done(qid) }
            onClear = { host.clearText(qid) }
            onSend = { host.next(qid) }
            onStopAndSend = { host.voiceNext(qid, this) }
            actions = { host.session.question(qid)?.let { actions(it) }.orEmpty() }
        }
        addView(askScroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(waiting, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(sets, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(LinearLayout(context).apply {
            gravity = Gravity.BOTTOM
            addView(added, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(shot, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = 18.dpToPx() })
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(bar, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        askScroll.cap = (MeasureSpec.getSize(heightMeasureSpec) * QuizStyle.QUESTION_MAX).toInt()
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun toggleQuestion() {
        host.boxToOwn(qid)
        val cut = ask.layout?.let { l -> l.lineCount > 0 && l.getEllipsisCount(l.lineCount - 1) > 0 } ?: false
        if (!unfolded && !cut) return
        unfolded = !unfolded
        ask.maxLines = if (unfolded) Int.MAX_VALUE else QuizStyle.QUESTION_LINES
        placeQuestion()
        if (!unfolded) askScroll.scrollTo(0, 0)
    }

    private fun placeQuestion() {
        val inPage = ask.parent === column
        if (unfolded == inPage) return
        (ask.parent as? ViewGroup)?.removeView(ask)
        if (unfolded) {
            column.addView(ask, 0, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            askScroll.visibility = GONE
            scroll.scrollTo(0, 0)
        } else {
            askScroll.addView(ask)
            askScroll.visibility = VISIBLE
        }
    }

    fun bind(page: QPage, position: Int, total: Int) {
        val fresh = qid != page.id
        if (fresh) {
            scroll.scrollTo(0, 0)
            rowsFor = emptyList()
            unfolded = false
            ask.maxLines = QuizStyle.QUESTION_LINES
            placeQuestion()
            askScroll.scrollTo(0, 0)
        }
        qid = page.id
        val session = host.session
        bar.onLeft = { session.voiceWords(page.id) }
        bar.onWordsGone = { session.addWords(page.id, it) }
        if (fresh) host.bindShot(shot) { qid }
        refresh()
    }

    override fun refresh() {
        val session = host.session
        val q = session.question(qid) ?: return
        val askKey = q.question to (q.explanations as Any)
        if (askFor != askKey) {
            askFor = askKey
            ask.text = QuizTerms.mark(MarkdownText.of(context, q.question, ink, QuizStyle.AMBER), q.explanations)
        }
        session.ensureMockup(q.pictureId)
        ask.setPicture(session.bitmap(q.pictureId))
        val isWaiting = session.isShuffling(qid)
        waiting.text = if (isWaiting) waitingText(context, session, qid) else ""
        waiting.visibility = if (isWaiting) VISIBLE else GONE
        val count = session.sets(qid)
        val at = session.shownSet(qid)
        sets.visibility = if (count > 1) VISIBLE else GONE
        setText.text = context.getString(R.string.t3q_page_of, at + 1, count)
        earlier.alpha = if (at > 0) 1f else 0.3f
        earlier.isEnabled = at > 0
        later.alpha = if (at < count - 1) 1f else 0.3f
        later.isEnabled = at < count - 1
        val shown = session.shownOptions(qid)
        shown.forEach { session.ensureMockup(it.mockupId) }
        val style = T3Store(context).optionStyle
        val ids = shown.map { it.id }
        val pictures = shown.any { it.mockupId != null }
        if (ids != rowsFor || style != rowsStyle) {
            rowsFor = ids
            rowsStyle = style
            options.removeAllViews()
            rows.clear()
            val boxes = style == T3Store.OPTION_BOXES || pictures
            shown.forEachIndexed { i, _ ->
                val row = OptionRow(context, host)
                row.room = cardRoom
                rows += row
                options.addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(14.dpToPx(), if (pictures && i == 0) scroll.gap else 0, 14.dpToPx(), if (boxes) 10.dpToPx() else 0)
                })
            }
        }
        shown.forEachIndexed { i, option -> rows.getOrNull(i)?.bind(q, option, style) }
        scroll.cards = if (pictures) snapCards else null
        val files = session.attached(qid).size
        added.text = context.getString(R.string.t3p_added, files)
        added.visibility = if (files > 0) VISIBLE else GONE
        refreshBar(q)
    }

    private fun actions(q: T3Question): List<HoldAction> {
        val quiz = host.session.quiz
        val d = host.session.draft(q.id)
        return buildList {
            if (!q.isFollowUp) {
                val mockups = if (q.hasMockups) R.string.t3q_new_mockups else R.string.t3q_mock_it_up
                add(HoldAction(context.getString(mockups), QuizIcons.PICTURE, QuizStyle.AMBER, key = "mockUp") { host.newMockups(q.id) })
            }
            add(HoldAction(context.getString(R.string.t3q_shuffle), QuizIcons.DICE, QuizIcons.RED, key = "shuffle") { host.shuffle(q.id) })
            if (quiz.youDecide) add(HoldAction(context.getString(R.string.t3q_you_decide), QuizIcons.ROBOT, Style.INK_ON_DARK, on = d.youDecide, key = "youDecide") { host.youDecide(q.id) })
            add(HoldAction(context.getString(R.string.t3p_attach_file), app.olauncher.ui.T3PageIcons.PAPERCLIP, key = "attachFile") { host.attachFile(q.id) })
            add(HoldAction(context.getString(R.string.t3p_take_photo), app.olauncher.ui.T3PageIcons.CAMERA, key = "takePhoto") { host.takePhoto(q.id) })
            add(HoldAction(context.getString(R.string.t3p_attach_image), app.olauncher.ui.T3PageIcons.IMAGE, key = "attachImage") { host.attachImage(q.id) })
            add(HoldAction(context.getString(R.string.t3p_screenshots), app.olauncher.ui.T3PageIcons.SCREENSHOT, key = "screenshots") { host.screenshots(q.id) })
        }
    }

    private fun refreshBar(q: T3Question) {
        val session = host.session
        val quiz = session.quiz
        val aq = session.answerable(q.id) ?: q
        val d = session.draft(q.id)
        val target = QuizLogic.boxTargetShown(aq, d, session.shownOptions(q.id).map { it.id })
        if (target == null && QuizLogic.boxTarget(aq, d) != null) post { host.boxToOwn(q.id) }
        bar.showField(true)
        bar.hint = target?.let { id -> QuizLogic.option(aq, id)?.label?.let { MarkdownText.of(context, it, ink, QuizStyle.AMBER).toString() } }
            ?: context.getString(if (q.allowCustomAnswer) R.string.t3q_own_answer else R.string.t3q_note)
        val text = session.boxText(q.id)
        if ((boxFor != q.id || target != boxTargetShown || !bar.box.hasFocus()) && bar.text != text) bar.text = text
        boxFor = q.id
        boxTargetShown = target
        val waiting = session.isShuffling(q.id)
        bar.setUsable(!waiting)
        if (waiting && session.settings.sendRest) {
            bar.send.isEnabled = true
            bar.send.alpha = 1f
        }
    }

    fun focusBox() {
        bar.box.requestFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(bar.box, InputMethodManager.SHOW_IMPLICIT)
    }

    fun resetBox() {
        bar.text = host.session.boxText(qid)
        host.session.question(qid)?.let { q -> rows.forEach { it.bindNote(q) } }
    }
}
