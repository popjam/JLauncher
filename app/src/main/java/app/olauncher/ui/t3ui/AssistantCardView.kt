package app.olauncher.ui.t3ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.text.method.ScrollingMovementMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.t3.T3CardAct
import app.olauncher.t3.T3CardMemory
import app.olauncher.t3.T3ChatCard
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Kind
import app.olauncher.ui.Style

class AssistantCardView(context: Context) : ScrollView(context) {

    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val controls = ArrayList<View>()
    private val fields = ArrayList<SecretField>()
    private var counter: TextView? = null
    private var error: TextView? = null
    private var buttons: View? = null
    private var built: Any? = null

    var key: String? = null
        private set

    var onAct: (T3Item, T3CardAct, List<String>) -> Unit = { _, _, _ -> }

    var pictureOf: (T3Item, String) -> Bitmap? = { _, _ -> null }

    var onPicture: (Bitmap) -> Unit = {}

    var maxHeightPx = Int.MAX_VALUE
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    init {
        isFillViewport = false
        overScrollMode = OVER_SCROLL_NEVER
        clipToPadding = false
        setPadding(12.dpToPx(), 6.dpToPx(), 12.dpToPx(), 4.dpToPx())
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        addView(column, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        visibility = GONE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val spec = if (maxHeightPx == Int.MAX_VALUE) heightMeasureSpec else MeasureSpec.makeMeasureSpec(maxHeightPx.coerceAtLeast(0), MeasureSpec.AT_MOST)
        super.onMeasure(widthMeasureSpec, spec)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (fields.any { it.hasFocus() }) post { showButtons() }
    }

    private fun showButtons() {
        val row = buttons ?: return
        val bottom = column.top + column.getChildAt(0).top + row.bottom + 12.dpToPx()
        val focused = fields.firstOrNull { it.hasFocus() } ?: return
        val most = column.top + column.getChildAt(0).top + focused.top - 8.dpToPx()
        smoothScrollTo(0, (bottom - height).coerceIn(0, most.coerceAtLeast(0)))
    }

    val typing get() = fields.any { it.hasFocus() }

    fun clear() {
        if (key == null) return
        hideKeyboardFromFields()
        drop()
        controls.clear()
        column.removeAllViews()
        counter = null
        error = null
        buttons = null
        built = null
        key = null
        visibility = GONE
    }

    private var dropping = false

    fun drop() {
        dropping = true
        fields.forEach { it.wipe() }
        dropping = false
        fields.clear()
        built = null
    }

    private fun hideKeyboardFromFields() {
        if (!typing) return
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
    }

    fun show(item: T3Item, card: T3ChatCard, count: String?, ink: Int, page: Int) {
        val title = card.title ?: context.getString(if (item.kind == T3Kind.APPROVAL) R.string.t3c_allow else R.string.t3c_password)
        val picture = card.pictureId?.let { pictureOf(item, it) }
        val signature = listOf(item.key, title, card, ink, page, picture)
        if (signature != built) {
            val wasTyping = typing && key == item.key
            val focus = fields.indexOfFirst { it.hasFocus() }
            if (key != item.key) hideKeyboardFromFields()
            val at = if (key == item.key) scrollY else 0
            build(item, card, title, ink, page, picture)
            post { scrollTo(0, at) }
            built = signature
            key = item.key
            if (wasTyping) fields.getOrNull(focus)?.requestFocus()
        }
        counter?.text = count.orEmpty()
        counter?.visibility = if (count == null) GONE else VISIBLE
        val words = T3CardMemory.error(item.key)
        error?.text = words.orEmpty()
        error?.visibility = if (words == null) GONE else VISIBLE
        val busy = T3CardMemory.busy(item.key)
        for (v in controls) {
            v.isEnabled = !busy
            v.alpha = if (busy) 0.4f else 1f
        }
        visibility = VISIBLE
    }

    private fun label(value: String, size: Float, color: Int) = TextView(context, null, 0, R.style.TextSmall).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    private fun wrapping(top: Int = 0) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = top.dpToPx() }

    private fun rounded(radius: Int, fill: Int?, stroke: Int?) = GradientDrawable().apply {
        cornerRadius = radius.dpToPx().toFloat()
        fill?.let { setColor(it) }
        stroke?.let { setStroke((1.5f * resources.displayMetrics.density).toInt().coerceAtLeast(1), it) }
    }

    private fun build(item: T3Item, card: T3ChatCard, title: String, ink: Int, page: Int, picture: Bitmap?) {
        drop()
        controls.clear()
        column.removeAllViews()
        val solid = ColorUtils.setAlphaComponent(page, 255)
        val grey = ColorUtils.blendARGB(solid, ink, 0.17f)
        val faint = ColorUtils.blendARGB(solid, ink, 0.62f)
        val line = ColorUtils.blendARGB(solid, ink, 0.3f)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dpToPx(), 14.dpToPx(), 16.dpToPx(), 14.dpToPx())
            background = rounded(18, null, T3Colors.AMBER)
        }
        val head = LinearLayout(context).apply { gravity = Gravity.TOP }
        head.addView(label(title, Style.TEXT_BODY, ink).apply { typeface = Typeface.create(typeface, Typeface.BOLD) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        counter = label("", Style.TEXT_SMALL, faint).also {
            head.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = 8.dpToPx() })
        }
        box.addView(head, wrapping())
        card.line?.takeIf { it.isNotBlank() }?.let { words ->
            val asked = card.options.isNotEmpty()
            box.addView(label(words, if (asked) Style.TEXT_BODY else Style.TEXT_SMALL, if (asked) ink else faint).apply {
                if (!card.command) text = MarkdownText.of(context, words, if (asked) ink else faint, T3Colors.AMBER)
                if (card.command) {
                    typeface = Typeface.MONOSPACE
                    maxLines = 4
                    movementMethod = ScrollingMovementMethod()
                    setOnTouchListener { v, _ ->
                        if (v.canScrollVertically(1) || v.canScrollVertically(-1)) v.parent?.requestDisallowInterceptTouchEvent(true)
                        false
                    }
                }
            }, wrapping(2))
        }
        card.fields.forEachIndexed { i, f ->
            val last = i == card.fields.lastIndex
            val field = SecretField(context, f.secret).apply {
                hint = card.hints.getOrNull(i).orEmpty()
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                setHintTextColor(faint)
                background = rounded(12, null, line)
                setPadding(14.dpToPx(), 10.dpToPx(), 14.dpToPx(), 10.dpToPx())
                imeOptions = (imeOptions and EditorInfo.IME_MASK_ACTION.inv()) or if (last) EditorInfo.IME_ACTION_SEND else EditorInfo.IME_ACTION_NEXT
                setText(T3CardMemory.typed(item.key, i))
                setSelection(length())
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(s: Editable?) {
                        val value = s?.toString().orEmpty()
                        if (!dropping) T3CardMemory.type(item.key, i, value)
                    }
                })
                setOnFocusChangeListener { _, focused -> if (focused) postDelayed({ showButtons() }, 300) }
                if (last) setOnEditorActionListener { _, action, _ ->
                    if (action != EditorInfo.IME_ACTION_SEND) return@setOnEditorActionListener false
                    act(item, T3CardAct.SEND)
                    true
                }
            }
            fields += field
            controls += field
            box.addView(field, wrapping(if (i == 0) 12 else 8))
        }
        picture?.let { bitmap ->
            box.addView(ImageView(context).apply {
                setImageBitmap(bitmap)
                adjustViewBounds = true
                maxHeight = 320.dpToPx()
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = item.quiz?.mockups?.get(card.pictureId)?.alt
                setOnClickListener { onPicture(bitmap) }
            }, wrapping(10))
        }
        card.options.forEachIndexed { i, option ->
            fun ticked() = T3CardMemory.typed(item.key, 0).split('\n').filter { it.isNotEmpty() }
            val row = label(option.label, Style.TEXT_BODY, ink).apply {
                option.description?.takeIf { it.isNotBlank() }?.let { text = TextUtils.concat(option.label, "\n", MarkdownText.of(context, it, faint, T3Colors.AMBER)) }
                minHeight = 44.dpToPx()
                gravity = Gravity.CENTER_VERTICAL
                setPadding(14.dpToPx(), 8.dpToPx(), 14.dpToPx(), 8.dpToPx())
                isFocusable = true
            }
            fun paint() {
                val on = card.multi && option.id in ticked()
                row.background = rounded(12, grey, if (on) T3Colors.AMBER else null)
                row.isSelected = on
            }
            paint()
            row.setOnClickListener {
                if (T3CardMemory.busy(item.key)) return@setOnClickListener
                if (!card.multi) return@setOnClickListener onAct(item, T3CardAct.PICK, listOf(option.id))
                val now = ticked()
                T3CardMemory.type(item.key, 0, (if (option.id in now) now - option.id else now + option.id).joinToString("\n"))
                paint()
            }
            controls += row
            box.addView(row, wrapping(if (i == 0) 12 else 8))
        }
        error = label("", Style.TEXT_SMALL, T3Colors.RED).also { box.addView(it, wrapping(8)) }
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        card.rows.forEachIndexed { r, acts ->
            val row = LinearLayout(context)
            acts.forEachIndexed { i, what ->
                val primary = acts.size == 1 && (what == T3CardAct.ANSWER || what == T3CardAct.DONE) || acts.size > 1 && i == acts.lastIndex
                val button = label(context.getString(word(what)), Style.TEXT_BODY, if (primary) T3Colors.ON_AMBER else ink).apply {
                    typeface = Typeface.create(typeface, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    minHeight = 44.dpToPx()
                    setPadding(6.dpToPx(), 6.dpToPx(), 6.dpToPx(), 6.dpToPx())
                    background = rounded(12, if (primary) T3Colors.AMBER else grey, null)
                    isFocusable = true
                    setOnClickListener { act(item, what) }
                }
                controls += button
                row.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = 10.dpToPx() })
            }
            rows.addView(row, wrapping(if (r == 0) 0 else 8))
        }
        buttons = rows
        box.addView(rows, wrapping(10))
        column.addView(box, wrapping())
    }

    private fun act(item: T3Item, what: T3CardAct) {
        if (T3CardMemory.busy(item.key)) return
        val values = if (item.kind != T3Kind.QUIZ) fields.map { it.value() }
        else T3CardMemory.typed(item.key, 0).split('\n').filter { it.isNotEmpty() }
        if (item.kind != T3Kind.QUIZ || what != T3CardAct.SEND || values.isNotEmpty()) onAct(item, what, values)
    }

    private fun word(what: T3CardAct) = when (what) {
        T3CardAct.DECLINE -> R.string.cancel
        T3CardAct.SEND -> R.string.t3c_send
        T3CardAct.NO -> R.string.t3r_no
        T3CardAct.YES -> R.string.t3r_yes
        T3CardAct.DENY -> R.string.t3r_deny
        T3CardAct.ALLOW -> R.string.t3r_allow
        T3CardAct.ALWAYS -> R.string.t3c_always
        T3CardAct.ANSWER -> R.string.t3_answer
        T3CardAct.DONE -> R.string.t3c_done
        T3CardAct.OPEN, T3CardAct.LINK, T3CardAct.PICK -> R.string.t3c_open
    }
}
