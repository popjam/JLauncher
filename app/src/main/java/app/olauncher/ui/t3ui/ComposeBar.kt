package app.olauncher.ui.t3ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.ui.StatIcons
import app.olauncher.ui.Style
import app.olauncher.ui.recordVoiceNote
import java.time.LocalDate

/**
 * The T3 pages' bottom bar (quiz pages, New update, the summary's reply): a text box underlined in the page's colour, with a
 * small grey mic inside it on the left (dictation adds its words to the end) and a clear X on the right once something is
 * typed; it grows to three lines, then scrolls. Beside it the red send arrow: tap = [onSend], hold = the [HoldMenu] of
 * [actions] (no hold when there are none).
 *
 * The bar doesn't move itself above the keyboard: the page pads its bottom by the keyboard's inset (see T3QuizFragment).
 * The mic records through the Fragment the bar sits in ([micHost], else the one found from the view).
 */
class ComposeBar(context: Context, doneKey: Boolean = false) : LinearLayout(context) {

    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private var binding = false

    /** The text box; set what it holds with [text] so [onTextChanged] isn't told about it */
    val box = EditText(context)

    /** The red arrow (the hold menu's anchor) */
    val send = ImageView(context)

    private val mic = ImageView(context)
    private val clear = ImageView(context)
    private val line = View(context)

    /** The box with its mic, X and line: hidden (its room kept) where a page has nothing to type */
    val boxArea = LinearLayout(context)

    /** Tap on the arrow */
    var onSend: () -> Unit = {}

    /** What holding the arrow offers, read each time it's held */
    var actions: () -> List<HoldAction> = { emptyList() }

    /** What was typed (not told when [text] is set) */
    var onTextChanged: (String) -> Unit = {}

    /** The X: by default empties the box (telling [onTextChanged]); a page can do its own */
    var onClear: (() -> Unit)? = null

    /** The keyboard's Done (only with doneKey; Enter is a new line otherwise) */
    var onDone: () -> Unit = {}

    /** After the hold menu has closed */
    var onMenuClosed: () -> Unit = {}

    /** The Fragment the mic records through; null = the one this bar sits in */
    var micHost: Fragment? = null

    /** The mic, done by the page itself (the quick sheet, which sends when the side key stops it); null = dictation here */
    var onMic: (() -> Unit)? = null

    /** Whether the X shows: by default when something is typed; a page can say so for more (things added, choices) */
    var canClear: (() -> Boolean)? = null

    var menu: HoldMenu? = null
        private set

    var text: String
        get() = box.text?.toString().orEmpty()
        set(value) = show(value)

    var hint: CharSequence?
        get() = box.hint
        set(value) { box.hint = value }

    /** The line under the box */
    var accent: Int = T3Colors.AMBER
        set(value) { field = value; line.setBackgroundColor(value) }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
        setPadding(18.dpToPx(), 8.dpToPx(), 18.dpToPx(), 24.dpToPx())
        mic.apply {
            contentDescription = context.getString(R.string.t3_mic)
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(StatIcons.drawable(StatIcons.MIC, ColorUtils.setAlphaComponent(ink, 120), 16.dpToPx()))
            setOnClickListener { onMic?.invoke() ?: dictate() }
        }
        box.apply {
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            setHintTextColor(ColorUtils.setAlphaComponent(ink, 110))
            if (doneKey) {
                // One paragraph whose lines wrap, with Done on the keyboard
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                imeOptions = EditorInfo.IME_ACTION_DONE
                setHorizontallyScrolling(false)
                setOnEditorActionListener { _, action, _ ->
                    if (action != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
                    onDone()
                    true
                }
            } else {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            }
            maxLines = 3
            isVerticalScrollBarEnabled = true
            background = null
            setPadding(2.dpToPx(), 10.dpToPx(), 2.dpToPx(), 10.dpToPx())
            minHeight = 44.dpToPx()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    showClear()
                    if (!binding) onTextChanged(s?.toString().orEmpty())
                }
            })
        }
        clear.apply {
            contentDescription = context.getString(R.string.t3q_clear)
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(StatIcons.drawable(CLEAR, ColorUtils.setAlphaComponent(ink, 170), 16.dpToPx()))
            visibility = GONE
            setOnClickListener {
                val own = onClear
                if (own != null) own() else box.text?.clear()
            }
        }
        send.apply {
            contentDescription = context.getString(R.string.t3q_next)
            scaleType = ImageView.ScaleType.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(T3Colors.RED) }
            setImageDrawable(StatIcons.drawable(ARROW, Color.WHITE, 22.dpToPx(), liftDark = false))
            setOnClickListener { onSend() }
            setOnLongClickListener {
                val list = actions()
                if (list.isEmpty()) return@setOnLongClickListener false
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                menu = HoldMenu.show(this, list) { menu = null; onMenuClosed() }
                true
            }
        }
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(mic, LayoutParams(28.dpToPx(), 44.dpToPx()))
        row.addView(box, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(clear, LayoutParams(34.dpToPx(), 44.dpToPx()))
        boxArea.orientation = VERTICAL
        boxArea.addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        line.setBackgroundColor(accent)
        boxArea.addView(line, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2.dpToPx()))
        addView(boxArea, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(send, LayoutParams(ARROW_DP.dpToPx(), ARROW_DP.dpToPx()).apply { marginStart = 14.dpToPx() })
    }

    /** Puts [value] in the box without telling [onTextChanged]; the cursor goes to the end */
    private fun show(value: String) {
        if (box.text?.toString() == value) return
        binding = true
        box.setText(value)
        box.setSelection(box.length())
        binding = false
        showClear()
    }

    /** Adds [words] to the end, after a space (what dictation does); [onTextChanged] is told */
    fun append(words: String) {
        val now = text.trimEnd()
        box.setText(if (now.isEmpty()) words else "$now $words")
        box.setSelection(box.length())
    }

    /** Faded and not usable (a shuffled question waiting for its options); the arrow too unless [arrow] is false */
    fun setUsable(usable: Boolean, arrow: Boolean = true) {
        val views = if (arrow) listOf(box, mic, clear, send) else listOf(box, mic, clear)
        for (v in views) {
            v.alpha = if (usable) 1f else 0.4f
            v.isEnabled = usable
        }
    }

    /** Shows or hides the box (its room is kept, so the arrow stays put) */
    fun showField(show: Boolean) {
        boxArea.visibility = if (show) VISIBLE else INVISIBLE
        showClear()
    }

    private fun showClear() {
        val something = canClear?.invoke() ?: (box.text?.isNotEmpty() == true)
        clear.visibility = if (boxArea.visibility == VISIBLE && something) VISIBLE else GONE
    }

    /** Shows or hides the X again (after what [canClear] reads changed) */
    fun refreshClear() = showClear()

    /** Opens the hold menu as a hold on the arrow would */
    fun showMenu() {
        send.performLongClick()
    }

    private fun dictate() {
        val host = micHost ?: runCatching { FragmentManager.findFragment<Fragment>(this) }.getOrNull() ?: return
        if (!host.isAdded) return
        host.recordVoiceNote(LocalDate.now(), onText = { words ->
            if (isAttachedToWindow && words.isNotBlank()) append(words.trim())
        }, textOnly = true)
    }

    override fun onDetachedFromWindow() {
        menu?.dismiss()
        super.onDetachedFromWindow()
    }

    companion object {
        /** The arrow's size, in dp: the hold menu's circles match it */
        const val ARROW_DP = 46

        /** The send arrow, pointing on (11 by 11, as [StatIcons]) */
        val ARROW = listOf(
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
        ).joinToString("\n")

        /** A cross */
        val CLEAR = listOf(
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
        ).joinToString("\n")
    }
}
