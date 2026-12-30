package app.olauncher.ui

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.SheetPeek
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.AssistantFace
import app.olauncher.t3.AvatarDrawing
import app.olauncher.ui.t3ui.AssistantFaceView
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

/**
 * The app's one popup: a card at the bottom of the screen with the mascot ([Mascot]) beside a bold
 * title, text under it, then a list, a view of the caller's or text boxes, and outlined buttons (two
 * short ones side by side, more stacked). Tapping the shade around it or Back closes it (unless
 * [setCancelable] false); with the keyboard up, the first tap outside only closes the keyboard. The
 * card sits right above the keyboard and scrolls inside when taller than 75% of the room left.
 *
 * Built like an AlertDialog builder, so moving a popup over is mostly renaming it:
 * ```
 * Sheet(context)
 *     .setMascot(Mascot.WARNING)
 *     .setTitle(R.string.title)
 *     .setMessage(text)
 *     .setNegativeButton(R.string.cancel, null)
 *     .setPositiveButton(R.string.save) { _, _ -> save() }
 *     .show()
 * ```
 * Lists: [setItems] (tap closes), [setMultiChoiceItems] (ticks), [setSingleChoiceItems]. A view of
 * your own: [setView] (text boxes in it are outlined like the check-in's; [showKeyboard] focuses the
 * first). Also [confirmDelete], [pickTime], [pickDate].
 */
class Sheet(val context: Context) : DialogInterface {

    private var mascot = Mascot.QUESTION
    private var face = MoodStore.NEUTRAL
    private var title: CharSequence? = null
    private var customTitle: View? = null
    private var message: CharSequence? = null
    private var view: View? = null
    private var items: Array<out CharSequence>? = null
    private var onItem: DialogInterface.OnClickListener? = null
    private var checked: BooleanArray? = null
    private var onCheck: DialogInterface.OnMultiChoiceClickListener? = null
    private var chosen = -1
    private var single = false
    private var cancelable = true
    private var keyboard = false
    private var destructive = false
    private var onDismiss: DialogInterface.OnDismissListener? = null
    private var onCancel: DialogInterface.OnCancelListener? = null
    private var faded: BooleanArray? = null
    private var staysOnHome = false
    private var forgetsText = false
    private var keptText: SheetText? = null
    private var textId: String? = null
    private var wasImeUp = false
    private var faceView: PixelFaceView? = null
    private var assistantFace: AssistantFace? = null
    private var assistantName: String? = null
    private var edge: Int? = null

    private class Button(val which: Int, val text: CharSequence, val onTap: DialogInterface.OnClickListener?)

    private val buttons = mutableListOf<Button>()
    private val buttonViews = mutableMapOf<Int, TextView>()

    private var dialog: Dialog? = null
    private var card: View? = null
    private var closing = false

    /** Light ink on a dark page (the app's dark theme), as everything here is drawn to match */
    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private val darkPage = ColorUtils.calculateLuminance(ink) > 0.5
    private val cardColor = if (darkPage) Color.BLACK else Color.WHITE

    fun setMascot(mascot: Mascot, face: Int = MoodStore.NEUTRAL) = apply {
        this.mascot = mascot
        this.face = face
        faceView?.let {
            mascot.showOn(it, darkPage, face)
            it.drawing = avatar()
        }
    }

    private fun avatar(): AvatarDrawing? =
        if (mascot == Mascot.CHECK_IN) Faces.levels(context)?.getOrNull(face)
        else Faces.popup(context, if (assistantFace != null) Mascot.WARNING else mascot, items == null && buttons.size > 1)

    fun setFace(face: AssistantFace, name: String?) = apply {
        assistantFace = face
        assistantName = name
    }

    fun setTitle(title: CharSequence?) = apply { this.title = title }
    fun setTitle(title: Int) = apply { this.title = context.getString(title) }
    fun setCustomTitle(view: View?) = apply { customTitle = view }
    fun setMessage(message: CharSequence?) = apply { this.message = message }
    fun setMessage(message: Int) = apply { this.message = context.getString(message) }
    fun setView(view: View?) = apply { this.view = view?.also { boxFields(it) } }

    /** Items of the list drawn faint (e.g. locked by lockdown); they can still be tapped */
    fun setFadedItems(faded: BooleanArray?) = apply { this.faded = faded }

    /** A list of choices; tapping one runs [onTap] with its index and closes */
    fun setItems(items: Array<out CharSequence>, onTap: DialogInterface.OnClickListener?) = apply { this.items = items; onItem = onTap }
    fun setItems(items: Int, onTap: DialogInterface.OnClickListener?) = setItems(context.resources.getTextArray(items), onTap)

    /** A list with a tick each, [checked] (changed in place) saying which are on */
    fun setMultiChoiceItems(items: Array<out CharSequence>, checked: BooleanArray?, onTap: DialogInterface.OnMultiChoiceClickListener?) = apply {
        this.items = items
        this.checked = checked ?: BooleanArray(items.size)
        onCheck = onTap
    }

    /** A list where one is ticked ([chosen]); tapping one ticks it and runs [onTap] (it stays open, as AlertDialog's does) */
    fun setSingleChoiceItems(items: Array<out CharSequence>, chosen: Int, onTap: DialogInterface.OnClickListener?) = apply {
        this.items = items
        this.chosen = chosen
        single = true
        onItem = onTap
    }

    fun setPositiveButton(text: CharSequence, onTap: DialogInterface.OnClickListener?) = button(DialogInterface.BUTTON_POSITIVE, text, onTap)
    fun setPositiveButton(text: Int, onTap: DialogInterface.OnClickListener?) = setPositiveButton(context.getString(text), onTap)
    fun setNegativeButton(text: CharSequence, onTap: DialogInterface.OnClickListener?) = button(DialogInterface.BUTTON_NEGATIVE, text, onTap)
    fun setNegativeButton(text: Int, onTap: DialogInterface.OnClickListener?) = setNegativeButton(context.getString(text), onTap)
    fun setNeutralButton(text: CharSequence, onTap: DialogInterface.OnClickListener?) = button(DialogInterface.BUTTON_NEUTRAL, text, onTap)
    fun setNeutralButton(text: Int, onTap: DialogInterface.OnClickListener?) = setNeutralButton(context.getString(text), onTap)

    private fun button(which: Int, text: CharSequence, onTap: DialogInterface.OnClickListener?) = apply {
        buttons.removeAll { it.which == which }
        buttons.add(Button(which, text, onTap))
    }

    /** The positive button deletes something: drawn in red */
    fun setDestructive(on: Boolean = true) = apply { destructive = on }

    /** Whether tapping outside or Back closes it (default true) */
    fun setCancelable(cancelable: Boolean) = apply { this.cancelable = cancelable }

    /** Focuses the first text box and opens the keyboard when shown */
    fun showKeyboard(on: Boolean = true) = apply { keyboard = on }

    /** The Home button leaves it open (the check-in, which belongs to Home) */
    fun staysOnHome() = apply { staysOnHome = true }

    fun keepsTextFor(id: String?) = apply { textId = id }

    fun forgetsText() = apply { forgetsText = true }

    fun setOnDismissListener(listener: DialogInterface.OnDismissListener?) = apply { onDismiss = listener }
    fun setOnCancelListener(listener: DialogInterface.OnCancelListener?) = apply { onCancel = listener }

    /** A button once shown, to change what it does (e.g. check a text box before closing) */
    fun getButton(which: Int): TextView? = buttonViews[which]

    val isShowing: Boolean get() = dialog?.isShowing == true

    /** The sheet's window once shown */
    val window: android.view.Window? get() = dialog?.window

    override fun cancel() {
        if (closing || dialog == null) return
        onCancel?.onCancel(this)
        dismiss()
    }

    override fun dismiss() {
        val d = dialog ?: return
        if (closing) return
        closing = true
        endText(keep = false)
        val c = card
        if (c == null || !c.isAttachedToWindow) return finish(d)
        hideKeyboard()
        c.animate().translationY(c.height.toFloat() + 24.dpToPx()).setDuration(150).setInterpolator(DecelerateInterpolator())
            .withEndAction { finish(d) }.start()
        (c.parent as? View)?.animate()?.alpha(0f)?.setDuration(150)?.start()
    }

    private fun finish(d: Dialog) {
        shown.remove(this)
        endText(keep = false)
        runCatching { if (d.isShowing) d.dismiss() }
        onDismiss?.onDismiss(this)
    }

    // --- Building it ---

    fun show(): Sheet {
        if (dialog != null) return this
        val dialog = Dialog(context, android.R.style.Theme_Translucent_NoTitleBar)
        this.dialog = dialog
        val root = FrameLayout(context).apply {
            setBackgroundColor(Style.SHADE_DIM)
            alpha = 0f
        }
        val card = SheetCard(context, buildHead(), buildBody(), buildFoot(), itemList).apply {
            background = GradientDrawable().apply {
                cornerRadius = Style.radiusLarge
                setColor(cardColor)
                setStroke(((if (edge == null) 0.8f else EDGE_DP) * context.resources.displayMetrics.density).toInt().coerceAtLeast(1),
                    edge ?: ColorUtils.setAlphaComponent(ink, 128))
            }
            setPadding(20.dpToPx(), 20.dpToPx(), 20.dpToPx(), 18.dpToPx())
            isClickable = true
        }
        this.card = card
        root.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(12.dpToPx(), 0, 12.dpToPx(), GAP.dpToPx())
        })
        // A tap on the shade: closes the keyboard if it's up, else the sheet
        root.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                if (keyboardUp(root)) hideKeyboard() else if (cancelable) cancel()
            }
            true
        }
        // The card stands on the keyboard (or the navigation bar): the room below it is padding, never a moved view
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            // Keyboard closed: the body scrolls back to its top, so nothing is left cut in half under the title
            val imeUp = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (wasImeUp && !imeUp) (card.body as? ScrollView)?.let { s -> s.post { s.smoothScrollTo(0, 0) } }
            wasImeUp = imeUp
            WindowInsetsCompat.CONSUMED
        }
        dialog.setContentView(root)
        dialog.setCancelable(cancelable)
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnCancelListener { if (!closing) { endText(keep = false); onCancel?.onCancel(this); closing = true; shown.remove(this); onDismiss?.onDismiss(this) } }
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            WindowCompat.setDecorFitsSystemWindows(this, false)
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                if (keyboard) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE else WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
            setWindowAnimations(0)
        }
        dialog.show()
        val under = shown.map { it.heading() }
        shown.add(this)
        val fields = if (forgetsText) emptyList() else KeptText.boxes(view)
        if (fields.isNotEmpty()) {
            val name = (listOf(KeptText.place(context)) + under + heading() + textId.orEmpty()).joinToString("|")
            root.post { if (!closing) keptText = SheetText(context, fields, name) { cancel() } }
        }
        // The status bar stays as the page has it (hidden unless it's turned on)
        if (!statusBarShown()) dialog.window?.let { w ->
            WindowCompat.getInsetsController(w, w.decorView).apply {
                systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.statusBars())
            }
        }
        root.animate().alpha(1f).setDuration(150).start()
        card.translationY = 400.dpToPx().toFloat()
        card.post { card.translationY = card.height.toFloat(); card.animate().translationY(0f).setDuration(200).setInterpolator(DecelerateInterpolator()).start() }
        if (keyboard) firstField(card)?.let { field ->
            field.requestFocus()
            field.post { dialog.window?.let { WindowCompat.getInsetsController(it, field).show(WindowInsetsCompat.Type.ime()) } }
        }
        return this
    }

    private fun heading() = title?.toString() ?: KeptText.words(customTitle)

    private fun endText(keep: Boolean) {
        keptText?.end(keep)
        keptText = null
    }

    /** Whether the page under the sheet shows the status bar */
    private fun statusBarShown(): Boolean {
        var c: Context? = context
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        val decor = (c as? android.app.Activity)?.window?.decorView ?: return true
        return ViewCompat.getRootWindowInsets(decor)?.isVisible(WindowInsetsCompat.Type.statusBars()) ?: true
    }

    private fun keyboardUp(root: View) = ViewCompat.getRootWindowInsets(root)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    private fun hideKeyboard() {
        val window = dialog?.window ?: return
        WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime())
    }

    private fun firstField(view: View): EditText? = when (view) {
        is EditText -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { firstField(view.getChildAt(it)) }
        else -> null
    }

    private fun faint(alpha: Int) = ColorUtils.setAlphaComponent(ink, alpha)

    private fun buildHead(): View? {
        if (title == null && customTitle == null) return null
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val own = assistantFace
            val drawn = avatar()
            val size = if (drawn == null) FACE.dpToPx() else Faces.popupSize()
            if (drawn != null) edge = Faces.edge(context, mascot, darkPage)
            val head = if (own != null && drawn == null) AssistantFaceView(context, "suggestion").also { it.face = own; it.ink = ink }
                else PixelFaceView(context).also { mascot.showOn(it, darkPage, face); it.drawing = drawn; faceView = it }
            addView(head, LinearLayout.LayoutParams(size, size).apply { marginEnd = 14.dpToPx() })
            val heading = customTitle?.also { strip(it) } ?: TextView(context, null, 0, R.style.TextLarge).apply {
                text = title
                textSize = Style.TEXT_TITLE
                setTextColor(ink)
                setTypeface(typeface, Typeface.BOLD)
                setShadowLayer(0f, 0f, 0f, 0)
            }
            val named = assistantName?.let { name ->
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(context, null, 0, R.style.TextSmall).apply {
                        text = name
                        textSize = Style.TEXT_BODY
                        setTextColor(faint(153))
                        setShadowLayer(0f, 0f, 0f, 0)
                    })
                    addView(heading)
                }
            }
            addView(named ?: heading, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** A caller's title view made for AlertDialog's padding: the face sits beside it here, so its padding goes */
    private fun strip(view: View) = view.setPadding(0, 0, 0, 0)

    /** The message, list and caller's view, in a box that scrolls when there's too much */
    private fun buildBody(): ScrollView? {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        message?.let { text ->
            column.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                this.text = text
                textSize = Style.TEXT_BODY
                setTextColor(faint(191))
                setShadowLayer(0f, 0f, 0f, 0)
                setLineSpacing(0f, 1.15f)
                setPadding(0, if (title != null || customTitle != null) 12.dpToPx() else 0, 0, 0)
            })
        }
        items?.let { list ->
            column.addView(LinearLayout(context).apply {
                itemList = this
                orientation = LinearLayout.VERTICAL
                setPadding(0, 8.dpToPx(), 0, 0)
                list.forEachIndexed { i, label -> addView(itemRow(i, label)) }
            })
        }
        view?.let { v ->
            (v.parent as? ViewGroup)?.removeView(v)
            column.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = if (column.childCount > 0 || title != null || customTitle != null) 12.dpToPx() else 0
            })
        }
        if (column.childCount == 0) return null
        return ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = false
            addView(column)
        }
    }

    private val ticks = mutableListOf<TextView>()
    private var itemList: ViewGroup? = null

    private fun itemRow(i: Int, label: CharSequence): View {
        val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId
        val ticked = checked != null || single
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(ripple)
            setPadding(4.dpToPx(), 12.dpToPx(), 4.dpToPx(), 12.dpToPx())
            if (ticked) addView(TextView(context, null, 0, R.style.TextSmall).apply {
                gravity = Gravity.CENTER
                textSize = Style.TEXT_SMALL
                setTypeface(typeface, Typeface.BOLD)
                ticks.add(this)
            }, LinearLayout.LayoutParams(22.dpToPx(), 22.dpToPx()).apply { marginEnd = 14.dpToPx() })
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = label
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                setShadowLayer(0f, 0f, 0f, 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (faded?.getOrNull(i) == true) alpha = 0.4f
            setOnClickListener {
                val c = checked
                when {
                    c != null -> {
                        c[i] = !c[i]
                        drawTicks()
                        onCheck?.onClick(this@Sheet, i, c[i])
                    }
                    single -> {
                        chosen = i
                        drawTicks()
                        onItem?.onClick(this@Sheet, i)
                    }
                    else -> {
                        onItem?.onClick(this@Sheet, i)
                        dismiss()
                    }
                }
            }
        }.also { if (ticked) it.post { drawTicks() } }
    }

    private fun drawTicks() = ticks.forEachIndexed { i, mark ->
        val on = checked?.getOrNull(i) ?: (i == chosen)
        mark.text = if (on) "✓" else ""
        mark.setTextColor(cardColor)
        mark.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (on) setColor(ink) else setStroke(1.dpToPx(), faint(110))
        }
        mark.contentDescription = context.getString(if (on) R.string.on else R.string.off)
    }

    /** The buttons: two short ones side by side (Cancel | Delete), else one under another */
    private fun buildFoot(): View? {
        if (buttons.isEmpty()) return null
        val order = listOf(DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEUTRAL, DialogInterface.BUTTON_NEGATIVE)
        val stacked = buttons.sortedBy { order.indexOf(it.which) }
        val sideBySide = buttons.size == 2 && buttons.all { it.text.length <= SHORT }
        val shown = if (sideBySide) stacked.reversed() else stacked
        return LinearLayout(context).apply {
            orientation = if (sideBySide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(0, 18.dpToPx(), 0, 0)
            shown.forEachIndexed { i, b ->
                val view = TextView(context, null, 0, R.style.TextSmall).apply {
                    text = b.text
                    textSize = Style.TEXT_BODY
                    setShadowLayer(0f, 0f, 0f, 0)
                    setTextColor(if (destructive && b.which == DialogInterface.BUTTON_POSITIVE) Style.DANGER else ink)
                    if (b.which == DialogInterface.BUTTON_POSITIVE) setTypeface(typeface, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    isSingleLine = sideBySide
                    background = GradientDrawable().apply {
                        cornerRadius = Style.radiusSmall
                        setStroke(1.dpToPx(), faint(128))
                    }
                    foreground = context.getDrawable(TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId)
                    setPadding(12.dpToPx(), 12.dpToPx(), 12.dpToPx(), 12.dpToPx())
                    setOnClickListener {
                        b.onTap?.onClick(this@Sheet, b.which)
                        dismiss()
                    }
                }
                buttonViews[b.which] = view
                if (sideBySide) addView(view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = 8.dpToPx()
                })
                else addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (i > 0) topMargin = 8.dpToPx()
                })
            }
        }
    }

    /**
     * The card's three parts, top to bottom: [head] and [foot] at their own height, [body] in what's
     * left of 75% of the room, scrolling if it needs more.
     */
    private class SheetCard(context: Context, val head: View?, val body: View?, val foot: View?, private val list: ViewGroup?) : ViewGroup(context) {
        init {
            listOfNotNull(head, body, foot).forEach { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)) }
        }

        /** Stacked buttons laid side by side because there's little room (a small screen with the keyboard up) */
        private var compactFoot = false

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val inner = MeasureSpec.makeMeasureSpec(width - paddingLeft - paddingRight, MeasureSpec.EXACTLY)
            val room = MeasureSpec.getSize(heightMeasureSpec)
            val padding = paddingTop + paddingBottom
            val wrap = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            head?.measure(inner, wrap)
            setCompactFoot(false)
            foot?.measure(inner, wrap)
            var fixed = (head?.measuredHeight ?: 0) + (foot?.measuredHeight ?: 0)
            var cap = (room * MAX_SHARE).toInt() - padding
            // Too little room for the body: let the card use nearly all of it, with stacked buttons side by side
            if (cap - fixed < ROOMY.dpToPx()) {
                cap = (room * TIGHT_SHARE).toInt() - padding
                if (setCompactFoot(true)) {
                    foot?.measure(inner, wrap)
                    fixed = (head?.measuredHeight ?: 0) + (foot?.measuredHeight ?: 0)
                }
            }
            var bodyMax = (cap - fixed).coerceAtLeast(minOf(48.dpToPx(), room - padding - fixed)).coerceAtLeast(0)
            // A body only a little over its share (the check-in on a small screen) is shown whole rather than cut off at
            // its last line, while the sheet still fits in [TIGHT_SHARE]
            body?.let { b ->
                b.measure(inner, wrap)
                val want = b.measuredHeight
                if (want > bodyMax && want - bodyMax <= SPILL.dpToPx() && fixed + want + padding <= room * TIGHT_SHARE) bodyMax = want
            }
            if (body != null && body.measuredHeight > bodyMax)
                bodyMax = SheetPeek.height(rowsIn(body), bodyMax, minOf((room * TIGHT_SHARE).toInt() - padding - fixed, bodyMax + SPILL.dpToPx()))
            body?.measure(inner, MeasureSpec.makeMeasureSpec(bodyMax, MeasureSpec.AT_MOST))
            // Never taller than the room above the keyboard, so the top never goes off the screen
            val total = minOf(fixed + (body?.measuredHeight ?: 0) + padding, room)
            setMeasuredDimension(width, total)
        }

        private fun rowsIn(body: View): List<Pair<Int, Int>> {
            val list = list ?: return emptyList()
            val column = list.parent as? ViewGroup ?: return emptyList()
            var top = body.paddingTop + column.paddingTop + list.paddingTop
            for (i in 0 until column.indexOfChild(list)) top += column.getChildAt(i).let { it.measuredHeight + ((it.layoutParams as? MarginLayoutParams)?.let { m -> m.topMargin + m.bottomMargin } ?: 0) }
            return (0 until list.childCount).map { i -> top to (top + list.getChildAt(i).measuredHeight).also { top = it } }
        }

        /** Lays three or more stacked buttons in a row ([compact]) or back one under another; true when that changed */
        private fun setCompactFoot(compact: Boolean): Boolean {
            val row = foot as? LinearLayout ?: return false
            if (compact == compactFoot) return false
            if (compact && (row.orientation != LinearLayout.VERTICAL || row.childCount < 3)) return false
            compactFoot = compact
            row.orientation = if (compact) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            for (i in 0 until row.childCount) {
                val button = row.getChildAt(i)
                button.layoutParams = if (compact) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (i > 0) marginStart = 8.dpToPx()
                } else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (i > 0) topMargin = 8.dpToPx()
                }
                button.setPadding(if (compact) 4.dpToPx() else 12.dpToPx(), button.paddingTop, if (compact) 4.dpToPx() else 12.dpToPx(), button.paddingBottom)
            }
            return true
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            var y = paddingTop
            listOfNotNull(head, body, foot).forEach {
                it.layout(paddingLeft, y, paddingLeft + it.measuredWidth, y + it.measuredHeight)
                y += it.measuredHeight
            }
        }
    }

    companion object {
        private val shown = mutableSetOf<Sheet>()

        fun anyShown(): Boolean {
            shown.removeAll { sheet -> KeptText.activity(sheet.context)?.let { it.isFinishing || it.isDestroyed } == true }
            return shown.isNotEmpty()
        }

        /** Closes every sheet that can be closed, as a tap outside would (the Home button) */
        fun dismissAll() = shown.toList().filter { it.cancelable && !it.staysOnHome && !it.closing }.forEach { sheet ->
            sheet.endText(keep = true)
            sheet.onCancel?.onCancel(sheet)
            sheet.closing = true
            sheet.dialog?.let { sheet.finish(it) }
        }

        /** Outlines the text boxes in [view] that still have the phone's underline; ones styled already are left */
        fun boxFields(view: View) {
            when (view) {
                is EditText -> if (view.background !is GradientDrawable) box(view)
                is ViewGroup -> (0 until view.childCount).forEach { boxFields(view.getChildAt(it)) }
            }
        }

        /** [view] as an outlined box, like the check-in's thoughts */
        fun box(view: TextView) {
            val context = view.context
            view.setBackgroundResource(R.drawable.rounded_box)
            view.setPadding(12.dpToPx(), 10.dpToPx(), 12.dpToPx(), 10.dpToPx())
            view.setTextColor(context.getColorFromAttr(R.attr.primaryColor))
            view.setHintTextColor(context.getColorFromAttr(R.attr.primaryColorTrans50))
            (view.layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.topMargin = maxOf(it.topMargin, 4.dpToPx()) }
        }

        const val FACE = 32
        const val EDGE_DP = 1.7f
        const val GAP = 12
        private const val SHORT = 14
        private const val MAX_SHARE = 0.75f
        /** The share of the room a sheet may take when the body would get less than [ROOMY] dp at [MAX_SHARE] */
        private const val TIGHT_SHARE = 0.95f
        private const val ROOMY = 140
        /** How far (dp) a body may go over its share to be shown whole */
        private const val SPILL = 48

        /**
         * A button styled like the sheets' own, for a page or sheet body that lays out its buttons itself:
         * [boxed] for the main one (Save, Add), plain for the rest; [color] for one that deletes.
         */
        fun pillButton(context: Context, text: Int, boxed: Boolean = false, color: Int? = null, onTap: () -> Unit): android.widget.Button =
            android.widget.Button(context, null, 0, if (boxed) R.style.AppDialogButton_Boxed else R.style.AppDialogButton).apply {
                setText(text)
                stateListAnimator = null
                if (color != null) setTextColor(color)
                setOnClickListener { onTap() }
            }

        /**
         * Asks before deleting something whose history or typed text would be lost: [title] ("Delete
         * Vitamin D?"), [detail] saying what goes, then Cancel | Delete.
         */
        fun confirmDelete(context: Context, title: String, detail: String, onDelete: () -> Unit): Sheet =
            Sheet(context)
                .setMascot(Mascot.WARNING)
                .setTitle(title)
                .setMessage(detail)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.action_delete) { _, _ -> onDelete() }
                .setDestructive()
                .show()

        /** A time of day on hour and minute wheels (and am/pm in 12-hour style): [minutes] since midnight in and out */
        fun pickTime(context: Context, title: CharSequence?, minutes: Int, onPicked: (Int) -> Unit): Sheet {
            val h24 = DateFormat.is24HourFormat(context)
            val start = LocalTime.of((minutes / 60).coerceIn(0, 23), (minutes % 60).coerceIn(0, 59))
            val hours = if (h24) (0..23).map { "%02d".format(it) } else (1..12).map { it.toString() }
            val hour = WheelPicker(context, hours, if (h24) start.hour else (start.hour + 11) % 12, wraps = true)
            val minute = WheelPicker(context, (0..59).map { "%02d".format(it) }, start.minute, wraps = true)
            val amPm = if (h24) null else WheelPicker(context, java.text.DateFormatSymbols.getInstance().amPmStrings.toList(), if (start.hour < 12) 0 else 1)
            val row = wheels(context, listOfNotNull(hour, colon(context), minute, amPm))
            return Sheet(context)
                .setMascot(Mascot.SETTINGS)
                .setTitle(title)
                .setView(row)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.okay) { _, _ ->
                    val h = if (h24) hour.selected else (hour.selected + 1) % 12 + if (amPm?.selected == 1) 12 else 0
                    onPicked(h * 60 + minute.selected)
                }
                .show()
        }

        /** A date on day, month and year wheels, between [min] and [max] */
        fun pickDate(context: Context, title: CharSequence?, date: LocalDate, min: LocalDate = date.minusYears(5), max: LocalDate = date.plusYears(5),
                     onPicked: (LocalDate) -> Unit): Sheet {
            val years = (min.year..max.year).toList()
            val months = java.time.Month.values().map { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
            fun days(length: Int) = (1..length).map { it.toString() }
            val day = WheelPicker(context, days(date.lengthOfMonth()), date.dayOfMonth - 1)
            lateinit var month: WheelPicker
            lateinit var year: WheelPicker
            fun picked(): LocalDate {
                val y = years.getOrElse(year.selected) { date.year }
                val m = month.selected + 1
                val length = java.time.YearMonth.of(y, m).lengthOfMonth()
                return LocalDate.of(y, m, (day.selected + 1).coerceAtMost(length)).coerceIn(min, max)
            }
            // The day wheel has the picked month's days: a shorter month pulls the day back to its last
            val clamp: (Int) -> Unit = { _ ->
                val length = java.time.YearMonth.of(years.getOrElse(year.selected) { date.year }, month.selected + 1).lengthOfMonth()
                if (day.values.size != length) day.values = days(length)
                if (day.selected >= length) day.select(length - 1)
            }
            month = WheelPicker(context, months, date.monthValue - 1, onChange = clamp)
            year = WheelPicker(context, years.map { it.toString() }, years.indexOf(date.year).coerceAtLeast(0), onChange = clamp)
            val dayFirst = DateFormat.getDateFormatOrder(context).let { it.indexOf('d') < it.indexOf('M') }
            val row = wheels(context, if (dayFirst) listOf(day, month, year) else listOf(month, day, year))
            return Sheet(context)
                .setMascot(Mascot.SETTINGS)
                .setTitle(title)
                .setView(row)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.okay) { _, _ -> onPicked(picked()) }
                .show()
        }

        private fun LocalDate.coerceIn(min: LocalDate, max: LocalDate) = if (isBefore(min)) min else if (isAfter(max)) max else this

        private fun colon(context: Context) = TextView(context, null, 0, R.style.TextLarge).apply {
            text = ":"
            textSize = Style.TEXT_TITLE
            setTextColor(context.getColorFromAttr(R.attr.primaryColor))
            setPadding(4.dpToPx(), 0, 4.dpToPx(), 0)
        }

        private fun wheels(context: Context, views: List<View>) = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            views.forEach { addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = 6.dpToPx()
                marginEnd = 6.dpToPx()
            }) }
        }
    }
}
