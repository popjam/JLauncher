package app.olauncher.ui.t3quiz

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.T3Option
import app.olauncher.t3.T3Question
import app.olauncher.ui.StatIcons
import app.olauncher.ui.StatListFragment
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

    /** Tap on a row: the next option */
    fun cycle(questionId: String)
}

internal interface QuizPageView {
    /** Draws again what the session holds now */
    fun refresh()
}

/** What a question's row says on the right (and what the sheets show as its answer) */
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

private fun header(context: Context, session: QuizSession, text: String) = TextView(context, null, 0, R.style.TextSmall).apply {
    this.text = text
    textSize = Style.TEXT_SMALL
    setTextColor(context.getColorFromAttr(R.attr.primaryColor))
    alpha = 0.6f
    isSingleLine = true
    ellipsize = TextUtils.TruncateAt.END
}

/** "Vouchers · 1 of 3": the update's name and the page's place among the pages */
private fun placeText(context: Context, session: QuizSession, vararg parts: String?, position: Int, total: Int): String =
    (listOf(session.quiz.title ?: session.item.threadTitle) + parts.toList()).filterNotNull().filter { it.isNotBlank() }
        .plus(context.getString(R.string.t3q_page_of, position + 1, total)).joinToString(" · ")

/**
 * The word-only questions that follow each other, as JLauncher rows: the question's name, its answer as the hint.
 * Tap cycles the options; hold opens the question's sheet.
 */
internal class WordsPageView(context: Context, private val host: QuizHost) : FrameLayout(context), QuizPageView {

    private var ids = emptyList<String>()
    private var position = 0
    private var total = 1
    private val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 48.dpToPx(), 0, 48.dpToPx())
    }

    init {
        addView(ScrollView(context).apply {
            overScrollMode = OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(column)
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    fun bind(page: QPage.Words, position: Int, total: Int) {
        ids = page.ids
        this.position = position
        this.total = total
        refresh()
    }

    override fun refresh() {
        val session = host.session
        column.removeAllViews()
        column.addView(header(context, session, placeText(context, session, position = position, total = total)).apply {
            setPadding(24.dpToPx(), 0, 24.dpToPx(), 18.dpToPx())
        })
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        for (id in ids) {
            val q = session.question(id) ?: continue
            val answered = QuizLogic.status(q, session.draft(id)) != QStatus.OPEN || session.isShuffling(id)
            val row = StatListFragment.statRow(context, q.header.ifBlank { q.question }, StatIcons.CHAT, QuizStyle.AMBER, answerText(context, session, q)) { host.cycle(id) }
            ((row as? ViewGroup)?.getChildAt(2) as? TextView)?.apply {
                if (answered) { setTextColor(QuizStyle.AMBER); alpha = 1f }
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = (resources.displayMetrics.widthPixels * 0.5f).toInt()
            }
            row.setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                host.questionSheet(id)
                true
            }
            column.addView(row)
        }
    }
}

/** One option's card: its picture (when it has one), the choice mark with the label, and what was said about it */
internal class OptionCard(context: Context, private val host: QuizHost) : LinearLayout(context) {

    private val picture = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setBackgroundColor(QuizStyle.faint(context.getColorFromAttr(R.attr.primaryColor), 16))
    }
    private val mark = View(context)
    private val label = TextView(context, null, 0, R.style.TextLarge)
    private val star = TextView(context, null, 0, R.style.TextSmall)
    private val description = TextView(context, null, 0, R.style.TextSmall)
    private val extra = TextView(context, null, 0, R.style.TextSmall)
    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private var qid = ""
    private var oid = ""

    init {
        orientation = VERTICAL
        clipToOutline = true
        isClickable = true
        isFocusable = true
        val block = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(14.dpToPx(), 12.dpToPx(), 14.dpToPx(), 12.dpToPx())
        }
        val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        line.addView(mark, LayoutParams(20.dpToPx(), 20.dpToPx()).apply { marginEnd = 12.dpToPx() })
        label.apply {
            textSize = Style.TEXT_BODY + 3
            setTextColor(ink)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }
        line.addView(label, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        star.apply { text = "★"; textSize = Style.TEXT_BODY; setTextColor(QuizStyle.AMBER); setPadding(8.dpToPx(), 0, 0, 0) }
        line.addView(star)
        block.addView(line)
        description.apply {
            textSize = Style.TEXT_SMALL
            setTextColor(ink)
            alpha = 0.6f
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(32.dpToPx(), 4.dpToPx(), 0, 0)
        }
        block.addView(description)
        extra.apply {
            textSize = Style.TEXT_SMALL
            setTextColor(QuizStyle.AMBER)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(32.dpToPx(), 4.dpToPx(), 0, 0)
        }
        block.addView(extra)
        addView(picture, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(block, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setOnClickListener { host.tapOption(qid, oid) }
        setOnLongClickListener {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            host.optionSheet(qid, oid)
            true
        }
    }

    /** Draws [option] of [q] as the session has it: picked or not, its picture, its note */
    fun bind(q: T3Question, option: T3Option, filling: Boolean) {
        qid = q.id
        oid = option.id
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
        mark.background = GradientDrawable().apply {
            if (q.multiSelect) cornerRadius = 5.dpToPx().toFloat() else shape = GradientDrawable.OVAL
            if (picked) setColor(QuizStyle.AMBER) else setStroke(2.dpToPx(), QuizStyle.faint(ink, 150))
        }
        background = GradientDrawable().apply {
            cornerRadius = 18.dpToPx().toFloat()
            setColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            if (picked) setStroke(2.dpToPx(), QuizStyle.AMBER) else setStroke(1.dpToPx(), QuizStyle.faint(ink, 90))
        }
    }
}

/**
 * One question's options as cards. A question with pictures: one card fills the page with its picture large, the next
 * peeks below, vertical swipes go between the options (the pulls Back and Up work at the first and last), tap picks, hold
 * opens Note and Draw. A question with words only (several picks, long labels): its cards stacked in a scrolling list.
 */
internal class CardsPageView(context: Context, private val host: QuizHost) : LinearLayout(context), QuizPageView {

    private var qid = ""
    private var position = 0
    private var total = 1
    private val head = TextView(context, null, 0, R.style.TextSmall)
    private val ask = TextView(context, null, 0, R.style.TextSmall)
    private val body = FrameLayout(context)
    private var recycler: SnapRecycler? = null
    private var list: LinearLayout? = null
    private var shaped: Boolean? = null

    private val ink = context.getColorFromAttr(R.attr.primaryColor)

    init {
        orientation = VERTICAL
        val holdQuestion = OnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            host.questionSheet(qid)
            true
        }
        head.apply {
            textSize = Style.TEXT_SMALL
            setTextColor(ink)
            alpha = 0.6f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(18.dpToPx(), 22.dpToPx(), 18.dpToPx(), 6.dpToPx())
            setOnLongClickListener(holdQuestion)
        }
        ask.apply {
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setPadding(18.dpToPx(), 0, 18.dpToPx(), 12.dpToPx())
            setOnLongClickListener(holdQuestion)
        }
        addView(head, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(ask, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(body, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun bind(page: QPage.Cards, position: Int, total: Int) {
        qid = page.id
        this.position = position
        this.total = total
        refresh()
    }

    override fun refresh() {
        val session = host.session
        val q = session.question(qid) ?: return
        head.text = placeText(context, session, q.header.takeIf { it.isNotBlank() }, position = position, total = total)
        ask.text = q.question
        val options = q.ordered
        options.forEach { session.ensureMockup(it.mockupId) }
        val pictures = q.hasMockups
        if (shaped != pictures) {
            shaped = pictures
            body.removeAllViews()
            recycler = null
            list = null
            if (pictures) {
                val r = SnapRecycler(context, host).also { recycler = it }
                body.addView(r, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            } else {
                val column = LinearLayout(context).apply { orientation = VERTICAL; setPadding(0, 0, 0, 48.dpToPx()) }.also { list = it }
                body.addView(ScrollView(context).apply {
                    overScrollMode = OVER_SCROLL_NEVER
                    isVerticalScrollBarEnabled = false
                    addView(column)
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }
        recycler?.show(q)
        list?.let { column ->
            column.removeAllViews()
            options.forEach { option ->
                column.addView(OptionCard(context, host).also { it.bind(q, option, filling = false) },
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(14.dpToPx(), 0, 14.dpToPx(), 10.dpToPx())
                    })
            }
        }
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
            if (h > 0 && h != cell && bottom - top != oldBottom - oldTop) {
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
