package app.olauncher.ui.t3quiz

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.T3Fill
import app.olauncher.t3.T3Option
import app.olauncher.t3.T3Question
import app.olauncher.ui.Mascot
import app.olauncher.ui.Sheet
import app.olauncher.ui.Style

/** One big tile of a hold sheet; [selected] and [faded] are read each time the tiles are drawn */
internal class Tile(
    val label: String,
    val glyph: String? = null,
    val wide: Boolean = false,
    val keepOpen: Boolean = false,
    val selected: () -> Boolean = { false },
    val faded: () -> Boolean = { false },
    val onTap: () -> Unit,
)

/** Big tiles, two wide, in a column; the sheet around them scrolls when there are more than fit */
internal class TileGrid(context: Context, private val tiles: List<Tile>, private val dismiss: () -> Unit) : LinearLayout(context) {

    private val views = mutableListOf<Pair<Tile, TextView>>()
    private val ink = context.getColorFromAttr(R.attr.primaryColor)

    init {
        orientation = VERTICAL
        var row: LinearLayout? = null
        tiles.forEach { tile ->
            val view = TextView(context, null, 0, R.style.TextSmall).apply {
                gravity = Gravity.CENTER
                setPadding(8.dpToPx(), 8.dpToPx(), 8.dpToPx(), 8.dpToPx())
                minHeight = (if (tile.glyph == null) 64 else 72).dpToPx()
                maxLines = 3
                setShadowLayer(0f, 0f, 0f, 0)
                setOnClickListener {
                    if (!tile.keepOpen) dismiss()
                    tile.onTap()
                    refresh()
                }
            }
            views += tile to view
            if (tile.wide || row == null || row!!.childCount == 2) {
                row = LinearLayout(context).apply { orientation = HORIZONTAL }
                addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (childCount > 0) topMargin = 8.dpToPx() })
            }
            row!!.addView(view, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (row!!.childCount > 0) marginStart = 8.dpToPx() })
            if (tile.wide) row = null
        }
        // A last tile alone in its row keeps half the width
        (getChildAt(childCount - 1) as? LinearLayout)?.takeIf { it.childCount == 1 && !tiles.last().wide }?.addView(View(context), LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = 8.dpToPx() })
        refresh()
    }

    /** Draws each tile as its state is now (a picked option filled, a tile that can't be used faint) */
    fun refresh() = views.forEach { (tile, view) ->
        val on = tile.selected()
        view.text = if (tile.glyph == null) tile.label else "${tile.glyph}\n${tile.label}"
        view.textSize = if (tile.glyph == null) Style.TEXT_BODY else Style.TEXT_SMALL
        view.setTextColor(if (on) QuizStyle.ON_AMBER else ink)
        view.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
        view.alpha = if (tile.faded()) 0.4f else 1f
        view.background = GradientDrawable().apply {
            cornerRadius = Style.radiusSmall
            if (on) setColor(QuizStyle.AMBER) else setStroke(1.dpToPx(), QuizStyle.faint(ink, 90))
        }
    }
}

/** The hold sheets: what holding a question or an option card opens, and the text boxes they ask for */
internal class QuizSheets(private val context: Context, private val host: QuizHost, private val onDraw: (String, String) -> Unit) {

    private val session get() = host.session

    /** Hold on a question: its options as tiles (a pick closes it; in a multi-select they stay), then the extras */
    fun question(id: String) {
        val q = session.question(id) ?: return
        val quiz = session.quiz
        val tiles = mutableListOf<Tile>()
        q.ordered.forEach { option ->
            tiles += Tile(option.label + if (option.recommended && quiz.showRecommended) " ★" else "", keepOpen = q.multiSelect,
                selected = { option.id in QuizLogic.picks(q, session.draft(id)) }) {
                session.act(id) { qq, d -> QuizLogic.toggle(qq, d, option.id, quiz.notes) }
            }
        }
        var sheet: Sheet? = null
        val close = { sheet?.dismiss(); Unit }
        if (quiz.notes) tiles += Tile(context.getString(R.string.t3q_note), "✎") {
            askText(context.getString(R.string.t3q_note), QuizLogic.noteText(q, session.draft(id), true), context.getString(R.string.save)) { text ->
                session.act(id) { qq, d -> QuizLogic.writeNote(qq, d, text, true) }
            }
        }
        if (q.allowCustomAnswer) tiles += Tile(context.getString(R.string.t3q_own_answer), "Aa") { ownAnswer(id) }
        if (quiz.youDecide) tiles += Tile(context.getString(R.string.t3q_you_decide), "★", selected = { session.draft(id).youDecide }) {
            session.act(id) { _, d -> QuizLogic.youDecide(d) }
        }
        tiles += Tile(context.getString(R.string.t3q_skip), "↷", selected = { session.draft(id).skipped }) {
            session.act(id) { _, d -> QuizLogic.skip(d) }
        }
        if (quiz.shuffleAvailable) {
            tiles += Tile(context.getString(R.string.t3q_shuffle), "⇄") { session.shuffle(id, null) }
            tiles += Tile(context.getString(R.string.t3q_shuffle_note), "⇄") {
                askText(context.getString(R.string.t3q_shuffle_note), "", context.getString(R.string.t3q_shuffle)) { text -> session.shuffle(id, text.trim().ifEmpty { null }) }
            }
        }
        tiles += Tile(context.getString(R.string.t3q_fill_rest), "»", wide = true) { fillTheRest() }
        val grid = TileGrid(context, tiles) { close() }
        val listener = { grid.refresh() }
        session.addListener(listener)
        sheet = Sheet(context)
            .setMascot(Mascot.QUESTION)
            .setTitle(q.header.ifBlank { q.question })
            .setView(grid)
            .setOnDismissListener { session.removeListener(listener) }
            .show()
    }

    /** The box for the own answer of question [id]; [saved] runs when an answer was typed */
    fun ownAnswer(id: String, saved: () -> Unit = {}) {
        val d = session.draft(id)
        askText(context.getString(R.string.t3q_own_answer), d.custom.takeIf { d.ownReplaces }.orEmpty(), context.getString(R.string.save)) { text ->
            session.act(id) { _, dd -> QuizLogic.ownAnswer(dd, text) }
            if (text.isNotBlank()) saved()
        }
    }

    /** Hold on an option card: a note on it, or drawing on its picture */
    fun option(questionId: String, optionId: String) {
        val q = session.question(questionId) ?: return
        val option = QuizLogic.option(q, optionId) ?: return
        val quiz = session.quiz
        val tiles = mutableListOf<Tile>()
        if (quiz.notes) tiles += Tile(context.getString(R.string.t3q_note), "✎") {
            askText(context.getString(R.string.t3q_note), session.draft(questionId).notes[optionId].orEmpty(), context.getString(R.string.save)) { text ->
                session.act(questionId) { qq, d -> QuizLogic.noteOn(qq, d, optionId, text, true) }
            }
        }
        if (session.bitmap(option.mockupId) != null) tiles += Tile(context.getString(R.string.t3q_draw), "✎") { onDraw(questionId, optionId) }
        if (tiles.isEmpty()) return
        var sheet: Sheet? = null
        sheet = Sheet(context)
            .setMascot(Mascot.QUESTION)
            .setTitle(option.label)
            .setView(TileGrid(context, tiles) { sheet?.dismiss() })
            .show()
    }

    /** Fill the rest: every question not answered yet gets its recommended options, or "you decide" */
    private fun fillTheRest() {
        val modes = listOfNotNull(T3Fill.RECOMMENDED, T3Fill.YOU_DECIDE.takeIf { session.quiz.youDecide })
        val choices = modes.map { context.getString(if (it == T3Fill.RECOMMENDED) R.string.t3q_recommended else R.string.t3q_you_decide) }.toTypedArray()
        Sheet(context)
            .setMascot(Mascot.QUESTION)
            .setTitle(context.getString(R.string.t3q_fill_rest))
            .setItems(choices) { _, which -> session.fillTheRest(modes[which]) }
            .show()
    }

    /** A box to type in ([initial] to start); [onSave] gets the text on [positive] */
    fun askText(title: String, initial: String, positive: String, onSave: (String) -> Unit) {
        askText(context, title, initial, positive, onSave)
    }

    companion object {
        fun askText(context: Context, title: String, initial: String, positive: String, onSave: (String) -> Unit) {
            val box = EditText(context).apply {
                setText(initial)
                setSelection(text.length)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                minLines = 2
                maxLines = 6
                gravity = Gravity.TOP or Gravity.START
                setTextSize(TypedValue.COMPLEX_UNIT_SP, Style.TEXT_BODY)
            }
            Sheet(context)
                .setMascot(Mascot.QUESTION)
                .setTitle(title)
                .setView(box)
                .showKeyboard()
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(positive) { _, _ -> onSave(box.text.toString()) }
                .show()
        }
    }
}
