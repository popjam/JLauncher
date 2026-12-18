package app.olauncher.ui.t3quiz

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.T3Option
import app.olauncher.t3.T3Question
import app.olauncher.t3.T3Store
import app.olauncher.ui.StatIcons
import app.olauncher.ui.Style
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** The page colour of T3 (amber, as T3 Mod's project icon) and what sits on it */
internal object QuizStyle {
    const val AMBER = 0xFFF59E0B.toInt()
    const val ON_AMBER = 0xFF111111.toInt()
    fun faint(color: Int, alpha: Int) = ColorUtils.setAlphaComponent(color, alpha)
}

/** What the pages need from the screen they're in */
internal interface QuizHost {
    val session: QuizSession

    /** Hold on a question: its tile sheet */
    fun questionSheet(questionId: String)

    /** Hold on an option card: Note, Draw */
    fun optionSheet(questionId: String, optionId: String)

    /** Tap on an option card */
    fun tapOption(questionId: String, optionId: String)

    /** The keyboard's Done: what was typed is kept in the answer and the keyboard goes; it never sends */
    fun saveTyped(questionId: String)

    /** The red arrow: answer this question (nothing typed or picked = skip) and go to the next; on the last one, send */
    fun next(questionId: String)

    /** The Shuffle button (the text in the box goes along as a note) */
    fun shuffle(questionId: String)

    /** The You decide button (the text in the box goes along as a note) */
    fun youDecide(questionId: String)

    /** The Clear button: the box is emptied, and an own answer that stood is let go */
    fun clearText(questionId: String)

    /** Mock it up: the agent is asked to draw a mockup for each option (the text in the box goes along) */
    fun mockItUp(questionId: String)
}

internal interface QuizPageView {
    /** Draws again what the session holds now */
    fun refresh()
}

/** What a question's answer says (and what the sheets show as its answer) */
internal fun answerText(context: Context, session: QuizSession, q: T3Question): String {
    val d = session.draft(q.id)
    return when {
        session.isShuffling(q.id) -> context.getString(R.string.t3q_shuffling)
        d.youDecide -> context.getString(R.string.t3q_you_decide)
        d.skipped -> context.getString(R.string.t3q_skipped)
        else -> {
            val picks = QuizLogic.picks(q, d).mapNotNull { QuizLogic.option(q, it)?.label }
            when {
                picks.isNotEmpty() -> picks.joinToString(", ")
                !d.custom.isNullOrBlank() -> d.custom.trim()
                d.drawings.isNotEmpty() -> context.getString(R.string.t3q_drawn)
                else -> context.getString(R.string.t3q_none)
            }
        }
    }
}

/** "Vouchers · 1 of 3": the update's name and the page's place among the pages */
private fun placeText(context: Context, session: QuizSession, vararg parts: String?, position: Int, total: Int): String =
    (listOf(session.quiz.title ?: session.item.threadTitle) + parts.toList()).filterNotNull().filter { it.isNotBlank() }
        .plus(context.getString(R.string.t3q_page_of, position + 1, total)).joinToString(" · ")

/**
 * One option's card: its picture (when it has one), the choice mark with the label, and what was said about it.
 */
internal class OptionCard(context: Context, private val host: QuizHost) : LinearLayout(context) {

    private val picture = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setBackgroundColor(QuizStyle.faint(context.getColorFromAttr(R.attr.primaryColor), 16))
    }
    private val mark = TextView(context, null, 0, R.style.TextSmall)
    private val label = TextView(context, null, 0, R.style.TextLarge)
    private val star = TextView(context, null, 0, R.style.TextSmall)
    private val description = TextView(context, null, 0, R.style.TextSmall)
    private val extra = TextView(context, null, 0, R.style.TextSmall)
    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private val block = LinearLayout(context).apply { orientation = VERTICAL }
    private val divider = View(context)
    private var qid = ""
    private var oid = ""

    init {
        orientation = VERTICAL
        clipToOutline = true
        isClickable = true
        isFocusable = true
        val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        mark.apply { gravity = Gravity.CENTER; textSize = 13f; setTypeface(typeface, Typeface.BOLD); setTextColor(QuizStyle.ON_AMBER); setShadowLayer(0f, 0f, 0f, 0) }
        line.addView(mark, LayoutParams(22.dpToPx(), 22.dpToPx()).apply { marginEnd = 12.dpToPx() })
        label.apply {
            textSize = Style.TEXT_BODY + 3
            setTextColor(ink)
        }
        line.addView(label, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        star.apply { text = "★"; textSize = Style.TEXT_BODY; setTextColor(QuizStyle.AMBER); setPadding(8.dpToPx(), 0, 0, 0) }
        line.addView(star)
        block.addView(line)
        description.apply {
            textSize = Style.TEXT_SMALL
            setTextColor(ink)
            alpha = 0.6f
            setPadding(34.dpToPx(), 4.dpToPx(), 0, 0)
        }
        block.addView(description)
        extra.apply {
            textSize = Style.TEXT_SMALL
            setTextColor(QuizStyle.AMBER)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(34.dpToPx(), 4.dpToPx(), 0, 0)
        }
        block.addView(extra)
        addView(picture, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(block, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(divider, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dpToPx()))
        setOnClickListener { host.tapOption(qid, oid) }
        setOnLongClickListener {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            host.optionSheet(qid, oid)
            true
        }
    }

    private fun lines(filling: Boolean) {
        // The picture questions' cards are one screen tall and clip long words; the list shows every word
        label.maxLines = if (filling) 3 else Int.MAX_VALUE
        label.ellipsize = if (filling) TextUtils.TruncateAt.END else null
        description.maxLines = if (filling) 3 else Int.MAX_VALUE
        description.ellipsize = if (filling) TextUtils.TruncateAt.END else null
    }

    /** Plain rows, rows with a line between, or boxes (the picture cards are always boxes) */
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
        label.setTextColor(if (picked && !boxes) QuizStyle.AMBER else ink)
    }

    /** Draws [option] of [q] as the session has it: picked or not, its picture, its note */
    fun bind(q: T3Question, option: T3Option, filling: Boolean) {
        qid = q.id
        oid = option.id
        lines(filling)
        val session = host.session
        val d = session.draft(q.id)
        val picked = option.id in QuizLogic.picks(q, d)
        val bitmap = session.bitmap(option.mockupId)
        // A picture that failed, or an option without one: the card is text only
        val hasPicture = option.mockupId != null && !session.hasFailed(option.mockupId)
        picture.visibility = if (hasPicture) VISIBLE else GONE
        picture.setImageBitmap(bitmap)
        (picture.layoutParams as LayoutParams).apply {
            height = if (filling) 0 else (resources.displayMetrics.widthPixels * 0.55f / session.ratio(option.mockupId)).toInt().coerceAtMost(220.dpToPx())
            weight = if (filling) 1f else 0f
        }
        label.text = option.label
        star.visibility = if (option.recommended && session.quiz.showRecommended) VISIBLE else GONE
        description.text = option.description
        description.visibility = if (option.description.isNullOrBlank()) GONE else VISIBLE
        val note = d.notes[option.id]?.takeIf { it.isNotBlank() && picked }
        val drawn = d.drawings.containsKey(option.id)
        // A shuffled question waits for its new options: its cards are faint and can't be used
        val waiting = session.isShuffling(q.id)
        alpha = if (waiting) 0.4f else 1f
        isEnabled = !waiting
        isClickable = !waiting
        isLongClickable = !waiting
        extra.text = if (waiting) context.getString(R.string.t3q_shuffling) else listOfNotNull(note?.let { "✎ $it" }, if (drawn) context.getString(R.string.t3q_drawn) else null).joinToString("\n")
        extra.visibility = if (extra.text.isNullOrBlank()) GONE else VISIBLE
        frame(picked, q.multiSelect, if (filling) T3Store.OPTION_BOXES else T3Store(context).optionStyle)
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

    /** A cross */
    val CLEAR = icon(
        "...........",
        ".XX.....XX.",
        "..XX...XX..",
        "...XX.XX...",
        "....XXX....",
        ".....X.....",
        "....XXX....",
        "...XX.XX...",
        "..XX...XX..",
        ".XX.....XX.",
        "...........",
    )

    /** The send arrow, pointing on */
    val ARROW = icon(
        "...........",
        ".....X.....",
        "......X....",
        ".......X...",
        "........X..",
        ".XXXXXXXXX.",
        "........X..",
        ".......X...",
        "......X....",
        ".....X.....",
        "...........",
    )

    /** A plus */
    val PLUS = icon(
        "...........",
        ".....X.....",
        ".....X.....",
        ".....X.....",
        ".....X.....",
        ".XXXXXXXXX.",
        ".....X.....",
        ".....X.....",
        ".....X.....",
        ".....X.....",
        "...........",
    )

    const val RED = 0xFFE53935.toInt()
}

/** One thing the action bubble offers: a pill with its pixel [icon] before a short [label], as a list row has */
internal class QuizAction(val label: String, val icon: String, val color: Int, val on: Boolean, val run: () -> Unit)

private fun circle(fill: Int, stroke: Int, strokeWidth: Int) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(fill)
    if (strokeWidth > 0) setStroke(strokeWidth.dpToPx(), stroke)
}

/**
 * One question's page: the full question (as large as the option labels), then its options as a list of rows (a radio
 * mark for one pick, a check for several), and at the bottom an underlined text box with one round action bubble beside
 * it: it opens a stack of the quiz's actions (Mock it up, Shuffle, You decide). Text typed on its own is the question's
 * own answer; with an action it goes along as a note. A question with pictures: one card fills the page with its
 * picture large, the next peeks below, vertical swipes go between the options (the pulls Back and Up work at the first
 * and last), tap picks, hold opens Note and Draw.
 */
internal class CardsPageView(context: Context, private val host: QuizHost) : LinearLayout(context), QuizPageView {

    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private var qid = ""
    private var position = 0
    private var total = 1
    private val head = TextView(context, null, 0, R.style.TextSmall)
    private val body = FrameLayout(context)
    private val bar = LinearLayout(context)
    private val field = LinearLayout(context)
    private val box = EditText(context)
    private val clear = ImageView(context)
    private val send = ImageView(context)
    private var popup: PopupWindow? = null
    private var ask: TextView? = null
    private var recycler: SnapRecycler? = null
    private var list: LinearLayout? = null
    private var shaped: Boolean? = null
    private var boxFor = ""
    private var binding = false

    private val holdQuestion = OnLongClickListener {
        it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        host.questionSheet(qid)
        true
    }

    init {
        orientation = VERTICAL
        head.apply {
            textSize = Style.TEXT_SMALL
            setTextColor(ink)
            alpha = 0.6f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(18.dpToPx(), 22.dpToPx(), 18.dpToPx(), 6.dpToPx())
            setOnLongClickListener(holdQuestion)
        }
        box.apply {
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            setHintTextColor(QuizStyle.faint(ink, 110))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE
            maxLines = 3
            background = null
            setPadding(2.dpToPx(), 10.dpToPx(), 2.dpToPx(), 10.dpToPx())
            minHeight = 44.dpToPx()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (!binding) host.session.typing(qid, s?.toString().orEmpty())
                    clear.visibility = if (s.isNullOrEmpty()) GONE else VISIBLE
                }
            })
            setOnEditorActionListener { _, action, _ ->
                if (action != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
                host.saveTyped(qid)
                true
            }
        }
        clear.apply {
            contentDescription = context.getString(R.string.t3q_clear)
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(StatIcons.drawable(QuizIcons.CLEAR, QuizStyle.faint(ink, 170), 16.dpToPx()))
            visibility = GONE
            setOnClickListener { host.clearText(qid) }
        }
        send.apply {
            contentDescription = context.getString(R.string.t3q_next)
            scaleType = ImageView.ScaleType.CENTER
            background = circle(QuizIcons.RED, 0, 0)
            setImageDrawable(StatIcons.drawable(QuizIcons.ARROW, Color.WHITE, 22.dpToPx(), liftDark = false))
            setOnClickListener { host.next(qid) }
            // Holding it gives the quiz's actions (Mock it up, Shuffle, You decide)
            setOnLongClickListener {
                if (actions(host.session.question(qid) ?: return@setOnLongClickListener false).isEmpty()) return@setOnLongClickListener false
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showActionsSoon()
                true
            }
        }
        val inputRow = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        inputRow.addView(box, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        inputRow.addView(clear, LayoutParams(34.dpToPx(), 44.dpToPx()))
        field.orientation = VERTICAL
        field.addView(inputRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // A thin line in the page's colour under the box, like the New update page's
        field.addView(View(context).apply { setBackgroundColor(QuizStyle.AMBER) }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2.dpToPx()))
        bar.apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setPadding(18.dpToPx(), 8.dpToPx(), 18.dpToPx(), 24.dpToPx())
        }
        bar.addView(field, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(send, LayoutParams(46.dpToPx(), 46.dpToPx()).apply { marginStart = 14.dpToPx() })
        addView(head, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(body, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(bar, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    override fun onDetachedFromWindow() {
        popup?.dismiss()
        super.onDetachedFromWindow()
    }

    private fun newAsk(maxLines: Int) = TextView(context, null, 0, R.style.TextSmall).apply {
        // At least as large as the option labels under it
        textSize = Style.TEXT_BODY + 4
        setTextColor(ink)
        this.maxLines = maxLines
        ellipsize = TextUtils.TruncateAt.END
        setPadding(18.dpToPx(), 0, 18.dpToPx(), 14.dpToPx())
        setOnLongClickListener(holdQuestion)
    }

    fun bind(page: QPage, position: Int, total: Int) {
        qid = page.id
        this.position = position
        this.total = total
        refresh()
    }

    override fun refresh() {
        val session = host.session
        val q = session.question(qid) ?: return
        head.text = placeText(context, session, q.header.takeIf { it.isNotBlank() }, position = position, total = total)
        val options = q.ordered
        options.forEach { session.ensureMockup(it.mockupId) }
        val pictures = q.hasMockups
        val style = T3Store(context).optionStyle
        if (shaped != pictures) {
            shaped = pictures
            body.removeAllViews()
            recycler = null
            list = null
            if (pictures) {
                val r = SnapRecycler(context, host).also { recycler = it }
                val column = LinearLayout(context).apply { orientation = VERTICAL }
                ask = newAsk(6).also { column.addView(it) }
                column.addView(r, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                body.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            } else {
                val column = LinearLayout(context).apply { orientation = VERTICAL; setPadding(0, 0, 0, 12.dpToPx()) }.also { list = it }
                ask = newAsk(Int.MAX_VALUE).also { column.addView(it) }
                body.addView(ScrollView(context).apply {
                    overScrollMode = OVER_SCROLL_NEVER
                    isVerticalScrollBarEnabled = false
                    addView(column)
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }
        ask?.text = q.question
        recycler?.show(q)
        list?.let { column ->
            while (column.childCount > 1) column.removeViewAt(1)
            val boxes = style == T3Store.OPTION_BOXES
            options.forEach { option ->
                column.addView(OptionCard(context, host).also { it.bind(q, option, filling = false) },
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(14.dpToPx(), 0, 14.dpToPx(), if (boxes) 10.dpToPx() else 0)
                    })
            }
        }
        refreshBar(q)
    }

    /** What the action bubble offers for [q], each only when the quiz has what it is for */
    private fun actions(q: T3Question): List<QuizAction> {
        val quiz = host.session.quiz
        val d = host.session.draft(q.id)
        return buildList {
            if (quiz.shuffleAvailable && !q.hasMockups) add(QuizAction(context.getString(R.string.t3q_mock_it_up), QuizIcons.PICTURE, QuizStyle.AMBER, false) { host.mockItUp(q.id) })
            if (quiz.shuffleAvailable) add(QuizAction(context.getString(R.string.t3q_shuffle), QuizIcons.DICE, QuizIcons.RED, false) { host.shuffle(q.id) })
            if (quiz.youDecide) add(QuizAction(context.getString(R.string.t3q_you_decide), QuizIcons.ROBOT, ink, d.youDecide) { host.youDecide(q.id) })
        }
    }

    /** The actions, once the keyboard (if it was up) has gone and the arrow has settled where it will stay */
    private fun showActionsSoon() {
        val keyboard = ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (!keyboard) return showActions()
        findFocus()?.clearFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(windowToken, 0)
        postDelayed({ if (isAttachedToWindow) showActions() }, KEYBOARD_CLOSE_MS)
    }

    /** The stack of pills above the arrow, popping up one after another from the bottom; a tap anywhere else closes it */
    private fun showActions() {
        val q = host.session.question(qid) ?: return
        val items = actions(q)
        if (items.isEmpty() || popup?.isShowing == true) return
        val shade = context.getColorFromAttr(R.attr.primaryShadeDarkColor)
        val column = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.END; setPadding(0, 0, 0, 10.dpToPx()) }
        val window = PopupWindow(column, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
        }
        items.forEach { a ->
            val row = TextView(context, null, 0, R.style.TextSmall).apply {
                text = a.label
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                gravity = Gravity.CENTER_VERTICAL
                minHeight = 46.dpToPx()
                setPadding(12.dpToPx(), 0, 16.dpToPx(), 0)
                // The arrow's glyph size, as a list row's icon sits before its name.
                setCompoundDrawablesRelativeWithIntrinsicBounds(StatIcons.drawable(a.icon, a.color, 22.dpToPx()), null, null, null)
                compoundDrawablePadding = 10.dpToPx()
                background = GradientDrawable().apply {
                    cornerRadius = 23.dpToPx().toFloat()
                    setColor(shade)
                    setStroke((if (a.on) 2 else 1).dpToPx(), if (a.on) QuizStyle.AMBER else QuizStyle.faint(ink, 90))
                }
                setOnClickListener { window.dismiss(); a.run() }
            }
            column.addView(row, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 10.dpToPx() })
        }
        // Full width with the pills' right edges on the arrow's; one sized to its content ran past the screen edge.
        // Room at the top for the pop's overshoot.
        val at = IntArray(2).also { send.getLocationInWindow(it) }
        column.setPadding(0, 6.dpToPx(), (send.rootView.width - at[0] - send.width).coerceAtLeast(0), 10.dpToPx())
        column.measure(MeasureSpec.makeMeasureSpec(send.rootView.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        window.showAtLocation(send, Gravity.NO_GRAVITY, 0, at[1] - column.measuredHeight)
        popup = window
        pop(column)
    }

    /** Each pill grows out of its bottom-right corner (the arrow's side) with a small overshoot, the lowest first */
    private fun pop(column: LinearLayout) {
        val n = column.childCount
        for (i in 0 until n) {
            val pill = column.getChildAt(i)
            pill.alpha = 0f
            pill.scaleX = 0.4f
            pill.scaleY = 0.4f
            pill.pivotX = pill.measuredWidth.toFloat()
            pill.pivotY = pill.measuredHeight.toFloat()
            pill.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setStartDelay((n - 1 - i) * POP_STAGGER_MS).setDuration(POP_MS)
                .setInterpolator(OvershootInterpolator(2.2f)).start()
        }
    }

    /** The text box and the action bubble: each only when the quiz has what it is for */
    private fun refreshBar(q: T3Question) {
        val session = host.session
        val quiz = session.quiz
        val d = session.draft(q.id)
        val waiting = session.isShuffling(q.id)
        val showBox = q.allowCustomAnswer || quiz.notes && (quiz.shuffleAvailable || quiz.youDecide)
        field.visibility = if (showBox) VISIBLE else INVISIBLE
        box.hint = context.getString(if (q.allowCustomAnswer) R.string.t3q_own_answer else R.string.t3q_note)
        val own = d.ownReplaces && !d.custom.isNullOrBlank()
        box.setTextColor(if (own) QuizStyle.AMBER else ink)
        // What is being typed stays put; the box takes what the session holds when the page changes or it is not being used
        val text = session.boxText(q.id)
        if ((boxFor != q.id || !box.hasFocus()) && box.text.toString() != text) {
            binding = true
            box.setText(text)
            binding = false
        }
        boxFor = q.id
        clear.visibility = if (showBox && box.text.isNotEmpty()) VISIBLE else GONE
        for (v in listOf(box, clear, send)) {
            v.alpha = if (waiting) 0.4f else 1f
            v.isEnabled = !waiting
        }
    }

    private companion object {
        /** How long the keyboard takes to go before the actions pop up above the arrow */
        const val KEYBOARD_CLOSE_MS = 250L
        const val POP_MS = 200L
        const val POP_STAGGER_MS = 45L
    }
}

/**
 * The picture questions' cards, one under another with a card's height less a peek, snapping a card at a time: a fling
 * moves to the next or the previous, a slow drag settles on the nearest.
 */
internal class SnapRecycler(context: Context, private val host: QuizHost) : RecyclerView(context) {

    private var qid = ""
    private var options = emptyList<T3Option>()
    private var cell = 0

    private val cards = object : Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = options.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val frame = FrameLayout(parent.context).apply { layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cell.coerceAtLeast(1)) }
            frame.addView(OptionCard(parent.context, host), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                setMargins(14.dpToPx(), 0, 14.dpToPx(), 10.dpToPx())
            })
            return object : RecyclerView.ViewHolder(frame) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            holder.itemView.layoutParams.height = cell.coerceAtLeast(1)
            val q = host.session.question(qid) ?: return
            ((holder.itemView as FrameLayout).getChildAt(0) as OptionCard).bind(q, options[position], filling = true)
        }
    }

    init {
        layoutManager = LinearLayoutManager(context)
        adapter = cards
        overScrollMode = OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        setPadding(0, 0, 0, PEEK.dpToPx())
        itemAnimator = null
        addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            val h = bottom - top - PEEK.dpToPx()
            // The keyboard shrinking the page doesn't shrink the cards; they fit again once it has gone
            val keyboard = ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            if (h > 0 && h != cell && bottom - top != oldBottom - oldTop && !(keyboard && h < cell)) {
                cell = h
                post { cards.notifyDataSetChanged() }
            }
        }
    }

    fun show(q: T3Question) {
        val next = q.ordered
        val same = qid == q.id && options.map { it.id } == next.map { it.id }
        qid = q.id
        options = next
        if (same) cards.notifyItemRangeChanged(0, options.size) else cards.notifyDataSetChanged()
    }

    override fun fling(velocityX: Int, velocityY: Int): Boolean {
        if (cell <= 0 || options.isEmpty()) return super.fling(velocityX, velocityY)
        val at = computeVerticalScrollOffset().toFloat() / cell
        val target = when {
            velocityY > 0 -> floor(at + 0.02f).toInt() + 1
            velocityY < 0 -> ceil(at - 0.02f).toInt() - 1
            else -> at.roundToInt()
        }
        moveTo(target)
        return true
    }

    override fun onScrollStateChanged(state: Int) {
        super.onScrollStateChanged(state)
        if (state == SCROLL_STATE_IDLE && cell > 0 && options.isNotEmpty()) moveTo((computeVerticalScrollOffset().toFloat() / cell).roundToInt())
    }

    private fun moveTo(card: Int) {
        val to = card.coerceIn(0, options.lastIndex) * cell
        val by = to - computeVerticalScrollOffset()
        if (by != 0) smoothScrollBy(0, by, DecelerateInterpolator(), 220)
    }

    private companion object {
        /** How much of the next card shows under the one on screen */
        const val PEEK = 52
    }
}
