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

/** The page colour of T3 (amber, as T3 Mod's project icon) and what sits on it */
internal object QuizStyle {
    const val AMBER = 0xFFF59E0B.toInt()
    const val ON_AMBER = 0xFF111111.toInt()
    fun faint(color: Int, alpha: Int) = ColorUtils.setAlphaComponent(color, alpha)

    /** How much of the screen's height a mockup may take on a question's page */
    const val PICTURE_MAX = 0.55f
}

/** What the pages need from the screen they're in */
internal interface QuizHost {
    val session: QuizSession

    /** Hold on a question: its tile sheet */
    fun questionSheet(questionId: String)

    /** Tap on the question: the whole of it full screen (and the box writes the own answer again) */
    fun openQuestion(questionId: String)

    /** Tap on an option's text: tick it, or (ticked) point the box at its note and back */
    fun tapText(questionId: String, optionId: String)

    /** Tap on an option's tick mark: tick or untick */
    fun tapMark(questionId: String, optionId: String)

    /** Tap on empty space: the box writes the own answer again */
    fun boxToOwn(questionId: String)

    /** Tap on a mockup: full screen with pinch zoom */
    fun openMockup(questionId: String, optionId: String)

    /** Hold on an option with a mockup: draw on it */
    fun drawOn(questionId: String, optionId: String)

    /** The keyboard's Done: the keyboard goes (what was typed is already in the answer); it never sends */
    fun done(questionId: String)

    /** The red arrow: answer this question (nothing typed or picked = skip) and go to the next; on the last one, send */
    fun next(questionId: String)

    /** Shuffle (the own answer in the box goes along as the steer) */
    fun shuffle(questionId: String)

    /** Mock it up / New mockups: the same options drawn as mockups (the box's own answer goes along) */
    fun newMockups(questionId: String)

    /** You decide (the box's own answer goes along as its note) */
    fun youDecide(questionId: String)

    /** The box's X: what it holds (the own answer or the note it points at) is cleared */
    fun clearText(questionId: String)

    val keyboardUp: Boolean

    fun attachFile(questionId: String)
    fun takePhoto(questionId: String)
    fun attachImage(questionId: String)
    fun screenshots(questionId: String, strip: app.olauncher.ui.t3ui.ScreenshotStrip)
    fun openAttached(item: app.olauncher.t3.T3Added)
    fun removeAttached(questionId: String, item: app.olauncher.t3.T3Added)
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

/**
 * One option: its mockup whole above it (when it has one; tap = full screen, hold = draw), the tick mark (tap = tick or
 * untick), the label and description in full as Markdown (tap = tick, or point the box at its note), and its note
 * underneath.
 */
internal class OptionRow(context: Context, private val host: QuizHost) : LinearLayout(context) {

    private val picture = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setBackgroundColor(QuizStyle.faint(context.getColorFromAttr(R.attr.primaryColor), 16))
    }
    private val markArea = FrameLayout(context)
    private val mark = TextView(context, null, 0, R.style.TextSmall)
    private val label = TextView(context, null, 0, R.style.TextLarge)
    private val star = TextView(context, null, 0, R.style.TextSmall)
    private val description = TextView(context, null, 0, R.style.TextSmall)
    private val extra = TextView(context, null, 0, R.style.TextSmall)
    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private val texts = LinearLayout(context).apply { orientation = VERTICAL }
    private val block = LinearLayout(context)
    private val divider = View(context)
    private var qid = ""
    var oid = ""
        private set

    init {
        orientation = VERTICAL
        clipToOutline = true
        isClickable = true
        isFocusable = true
        mark.apply { gravity = Gravity.CENTER; textSize = 13f; setTypeface(typeface, Typeface.BOLD); setTextColor(QuizStyle.ON_AMBER); setShadowLayer(0f, 0f, 0f, 0) }
        // The tick mark has its own, finger-sized target: tap = tick or untick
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
        addView(picture, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))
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

    /** Plain rows, rows with a line between, or boxes (options with pictures are always boxes) */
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

    /** Draws [option] of [q] as the session has it: ticked or not, its picture, its note, whether the box writes it */
    fun bind(q: T3Question, option: T3Option, style: Int) {
        qid = q.id
        oid = option.id
        val session = host.session
        val aq = session.answerable(q.id) ?: q
        val d = session.draft(q.id)
        val picked = option.id in QuizLogic.picks(aq, d)
        currentMockup = option.mockupId
        // A picture that failed, or an option without one: text only. Shown whole, never cropped, at most ~55% of the screen tall.
        val hasPicture = option.mockupId != null && !session.hasFailed(option.mockupId)
        picture.visibility = if (hasPicture) VISIBLE else GONE
        if (hasPicture) {
            picture.setImageBitmap(session.bitmap(option.mockupId))
            val width = resources.displayMetrics.widthPixels - 28.dpToPx()
            val tall = (width / session.ratio(option.mockupId)).toInt()
            val cap = (resources.displayMetrics.heightPixels * QuizStyle.PICTURE_MAX).toInt()
            (picture.layoutParams as LayoutParams).height = tall.coerceAtMost(cap)
        }
        val boxes = hasPicture || style == T3Store.OPTION_BOXES
        val labelInk = if (picked && !boxes) QuizStyle.AMBER else ink
        label.text = MarkdownText.of(context, option.label, labelInk, QuizStyle.AMBER)
        label.setTextColor(labelInk)
        star.visibility = if (option.recommended && session.quiz.showRecommended) VISIBLE else GONE
        val about = option.description?.takeIf { it.isNotBlank() }
        description.text = about?.let { MarkdownText.of(context, it, ink, QuizStyle.AMBER) }
        description.visibility = if (about == null) GONE else VISIBLE
        bindNote(q)
        // A question waiting for a shuffle: its options are faint and can't be used
        val waiting = session.isShuffling(q.id)
        alpha = if (waiting) 0.4f else 1f
        for (v in listOf<View>(this, markArea, picture)) { v.isEnabled = !waiting }
        frame(picked, q.multiSelect, if (boxes) T3Store.OPTION_BOXES else style)
    }

    /** The line under the option: its note ("✎" alone while the box writes it and it's still empty), and Drawn */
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

/**
 * One question's page: a small line ("Layout · 1 of 3"), the question in Markdown cut to three lines (tap = all of it full
 * screen, hold = its sheet), "Shuffling" / "Drawing mockups" while it waits, the "‹ 2 of 3 ›" row when a shuffle left
 * earlier lists, then every option in full ([OptionRow]); the page scrolls. At the bottom the [ComposeBar]: its box writes
 * the own answer, or the note of the ticked option it was pointed at (that option's name is the placeholder); holding its
 * red arrow opens the [app.olauncher.ui.t3ui.HoldMenu] of the quiz's actions.
 */
internal class QuestionPageView(context: Context, private val host: QuizHost) : LinearLayout(context), QuizPageView {

    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    var qid = ""
        private set
    private var position = 0
    private var total = 1
    private val head = TextView(context, null, 0, R.style.TextSmall)
    private val ask = TextView(context, null, 0, R.style.TextSmall)
    private val waiting = TextView(context, null, 0, R.style.TextSmall)
    private val sets = LinearLayout(context)
    private val earlier = arrow("‹")
    private val later = arrow("›")
    private val setText = TextView(context, null, 0, R.style.TextSmall)
    private val options = LinearLayout(context).apply { orientation = VERTICAL }
    private val scroll = SnapScrollView(context)
    private val bar = ComposeBar(context, doneKey = true)
    private val attached = app.olauncher.ui.T3AddedStrip(context).apply {
        setPadding(18.dpToPx(), 4.dpToPx(), 18.dpToPx(), 6.dpToPx())
        onOpen = { a -> host.openAttached(a) }
        onRemove = { a -> host.removeAttached(qid, a) }
    }
    private val shots = app.olauncher.ui.t3ui.ScreenshotStrip(context).apply {
        draftKey = { qid.takeIf { it.isNotEmpty() }?.let { host.session.attachKey(it) } }
        setPadding(18.dpToPx(), 0, 18.dpToPx(), 0)
        clipToPadding = false
    }
    private val shotsBox = android.widget.FrameLayout(context).apply { addView(shots) }

    private val keepSideways = OnTouchListener { v, e ->
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN && (v.canScrollHorizontally(1) || v.canScrollHorizontally(-1)))
            v.parent?.requestDisallowInterceptTouchEvent(true)
        false
    }
    private val rows = ArrayList<OptionRow>()
    private var rowsFor: List<String> = emptyList()
    private var rowsStyle = -1
    private var boxFor = ""
    private var boxTargetShown: String? = null

    /** Questions with mockups settle a card at a time, each card's top a little under the page's top */
    private val snapStops = { listOf(0) + rows.map { options.top + it.top - 10.dpToPx() } }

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
        head.apply {
            textSize = Style.TEXT_SMALL
            setTextColor(ink)
            alpha = 0.6f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(18.dpToPx(), 14.dpToPx(), 18.dpToPx(), 6.dpToPx())
        }
        ask.apply {
            // At least as large as the option labels under it; three lines, then "…" (tap = all of it)
            textSize = Style.TEXT_BODY + 4
            setTextColor(ink)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(18.dpToPx(), 0, 18.dpToPx(), 12.dpToPx())
            setOnClickListener { host.openQuestion(qid) }
            setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                host.questionSheet(qid)
                true
            }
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
        val column = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(0, 0, 0, 12.dpToPx())
            // A tap on empty space points the box back at the own answer
            setOnClickListener { host.boxToOwn(qid) }
        }
        column.addView(ask)
        column.addView(waiting)
        column.addView(sets, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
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
            // Holding it gives the quiz's actions (Mock it up / New mockups, Shuffle, You decide)
            actions = { host.session.question(qid)?.let { actions(it) }.orEmpty() }
        }
        addView(head, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(attached, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(shotsBox, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        attached.setOnTouchListener(keepSideways)
        shots.setOnTouchListener(keepSideways)
        addView(bar, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    fun bind(page: QPage, position: Int, total: Int) {
        val fresh = qid != page.id
        if (fresh) { scroll.scrollTo(0, 0); rowsFor = emptyList() }
        qid = page.id
        if (fresh) shots.refresh(showAll = false)
        this.position = position
        this.total = total
        refresh()
    }

    override fun refresh() {
        val session = host.session
        val q = session.question(qid) ?: return
        head.text = listOfNotNull(q.header.takeIf { it.isNotBlank() }, context.getString(R.string.t3q_page_of, position + 1, total)).joinToString(" · ")
        ask.text = MarkdownText.of(context, q.question, ink, QuizStyle.AMBER)
        val isWaiting = session.isShuffling(qid)
        waiting.text = if (isWaiting) waitingText(context, session, qid) else ""
        waiting.visibility = if (isWaiting) VISIBLE else GONE
        // "‹ 2 of 3 ›": the lists a shuffle left, newest last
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
        if (ids != rowsFor || style != rowsStyle) {
            rowsFor = ids
            rowsStyle = style
            options.removeAllViews()
            rows.clear()
            val boxes = style == T3Store.OPTION_BOXES || shown.any { it.mockupId != null }
            shown.forEach { option ->
                val row = OptionRow(context, host)
                rows += row
                options.addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(14.dpToPx(), 0, 14.dpToPx(), if (boxes) 10.dpToPx() else 0)
                })
            }
        }
        shown.forEachIndexed { i, option -> rows.getOrNull(i)?.bind(q, option, style) }
        scroll.stops = if (shown.any { it.mockupId != null }) snapStops else null
        attached.show(session.attached(qid))
        shotsBox.visibility = if (host.keyboardUp && !shots.all) GONE else VISIBLE
        refreshBar(q)
    }

    /** What holding the arrow offers for [q], each only when the quiz has what it is for */
    private fun actions(q: T3Question): List<HoldAction> {
        val quiz = host.session.quiz
        val d = host.session.draft(q.id)
        return buildList {
            add(HoldAction(context.getString(R.string.t3p_attach_file), app.olauncher.ui.T3PageIcons.PAPERCLIP) { host.attachFile(q.id) })
            add(HoldAction(context.getString(R.string.t3p_take_photo), app.olauncher.ui.T3PageIcons.CAMERA) { host.takePhoto(q.id) })
            add(HoldAction(context.getString(R.string.t3p_attach_image), app.olauncher.ui.T3PageIcons.IMAGE) { host.attachImage(q.id) })
            add(HoldAction(context.getString(R.string.t3p_screenshots), app.olauncher.ui.T3PageIcons.SCREENSHOT) { host.screenshots(q.id, shots) })
            if (quiz.shuffleAvailable && !q.isFollowUp) {
                val mockups = if (q.hasMockups) R.string.t3q_new_mockups else R.string.t3q_mock_it_up
                add(HoldAction(context.getString(mockups), QuizIcons.PICTURE, QuizStyle.AMBER) { host.newMockups(q.id) })
            }
            if (quiz.shuffleAvailable) add(HoldAction(context.getString(R.string.t3q_shuffle), QuizIcons.DICE, QuizIcons.RED) { host.shuffle(q.id) })
            if (quiz.youDecide) add(HoldAction(context.getString(R.string.t3q_you_decide), QuizIcons.ROBOT, Style.INK_ON_DARK, on = d.youDecide) { host.youDecide(q.id) })
        }
    }

    /** The box: what it writes (own answer, or a ticked option's note with that option's name as the placeholder) */
    private fun refreshBar(q: T3Question) {
        val session = host.session
        val quiz = session.quiz
        val aq = session.answerable(q.id) ?: q
        val d = session.draft(q.id)
        val target = QuizLogic.boxTargetShown(aq, d, session.shownOptions(q.id).map { it.id })
        // Its option isn't on the list shown any more: the box writes the own answer again (the note stays with the option)
        if (target == null && QuizLogic.boxTarget(aq, d) != null) post { host.boxToOwn(q.id) }
        val showBox = q.allowCustomAnswer || quiz.notes || quiz.shuffleAvailable || quiz.youDecide
        bar.showField(showBox)
        bar.hint = target?.let { id -> QuizLogic.option(aq, id)?.label?.let { MarkdownText.of(context, it, ink, QuizStyle.AMBER).toString() } }
            ?: context.getString(if (q.allowCustomAnswer) R.string.t3q_own_answer else R.string.t3q_note)
        // What is being typed stays put; the box takes what the session holds when the page or the box's target changes
        val text = session.boxText(q.id)
        if ((boxFor != q.id || target != boxTargetShown || !bar.box.hasFocus()) && bar.text != text) bar.text = text
        boxFor = q.id
        boxTargetShown = target
        val waiting = session.isShuffling(q.id)
        bar.setUsable(!waiting)
        // Unfinished shuffle = Send rest now: the arrow still goes on (and sends) while the new list is made
        if (waiting && session.settings.sendRest) {
            bar.send.isEnabled = true
            bar.send.alpha = 1f
        }
    }

    /** The box takes the keyboard (it was just pointed at a note) */
    fun focusBox() {
        bar.box.requestFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(bar.box, InputMethodManager.SHOW_IMPLICIT)
    }

    /** Puts what the session holds in the box (after the X) */
    fun resetBox() {
        bar.text = host.session.boxText(qid)
        host.session.question(qid)?.let { q -> rows.forEach { it.bindNote(q) } }
    }
}
