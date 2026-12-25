package app.olauncher.ui.t3ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.method.ScrollingMovementMethod
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.SecretMemory
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Requests
import app.olauncher.ui.StatIcons
import app.olauncher.ui.Style
import app.olauncher.ui.TamaEditorIcons
import app.olauncher.ui.cardButton
import app.olauncher.ui.cardButtonRow

class RequestSlot(context: Context) : ScrollView(context) {

    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val secretFields = ArrayList<SecretField>()
    private val controls = ArrayList<View>()
    private var kept: SecretBoxes? = null
    private var active = false

    var maxHeightPx = Int.MAX_VALUE
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    var busy = false
        set(value) {
            field = value
            for (v in controls) {
                v.isEnabled = !value
                v.alpha = if (value) 0.4f else 1f
            }
        }

    val fields: List<SecretField> get() = secretFields

    val showing: Boolean get() = column.childCount > 0

    val firstBlockPx: Int get() = column.getChildAt(0)?.let { paddingTop + it.bottom } ?: 0

    var onContentResized: () -> Unit = {}

    init {
        isFillViewport = false
        isVerticalScrollBarEnabled = true
        overScrollMode = OVER_SCROLL_NEVER
        clipToPadding = false
        setPadding(18.dpToPx(), 10.dpToPx(), 18.dpToPx(), 0)
        addView(column, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) post { onContentResized() }
        }
        visibility = GONE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val spec = if (maxHeightPx == Int.MAX_VALUE) heightMeasureSpec else MeasureSpec.makeMeasureSpec(maxHeightPx.coerceAtLeast(0), MeasureSpec.AT_MOST)
        super.onMeasure(widthMeasureSpec, spec)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (canScrollVertically(1) || canScrollVertically(-1)) parent?.requestDisallowInterceptTouchEvent(true)
        return super.onInterceptTouchEvent(ev)
    }

    fun values(): List<String> = secretFields.map { it.value() }

    fun start() {
        active = true
        kept?.start()
    }

    fun stop() {
        active = false
        kept?.stop()
    }

    fun finish() {
        kept?.finish()
    }

    fun clear() {
        kept?.stop()
        kept = null
        column.removeAllViews()
        secretFields.clear()
        controls.clear()
        busy = false
        setPadding(18.dpToPx(), 10.dpToPx(), 18.dpToPx(), 0)
        visibility = GONE
    }

    fun showSecret(item: T3Item, onDone: () -> Unit) {
        clear()
        val fields = T3Requests.fields(item)
        fields.forEachIndexed { i, f ->
            val field = SecretField(context, f.secret).apply {
                hint = T3Requests.placeholder(item, f)
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                setHintTextColor(T3Colors.AMBER)
                background = null
                setPadding(0, 12.dpToPx(), 0, 12.dpToPx())
                imeOptions = (imeOptions and 0xff.inv()) or if (i == fields.lastIndex) android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                    else android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
                if (i == fields.lastIndex) setOnEditorActionListener { _, action, _ ->
                    if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
                    onDone()
                    true
                }
            }
            secretFields += field
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(16.dpToPx(), 0, 4.dpToPx(), 0)
                background = GradientDrawable().apply {
                    cornerRadius = 14.dpToPx().toFloat()
                    setStroke((1.5f * resources.displayMetrics.density).toInt().coerceAtLeast(1), T3Colors.AMBER)
                }
                isClickable = true
                setOnClickListener { field.requestFocus() }
            }
            row.addView(field, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val faint = ColorUtils.setAlphaComponent(ink, 150)
            if (f.secret) {
                val eye = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    fun look() {
                        setImageDrawable(StatIcons.drawable(if (field.shown) TamaEditorIcons.EYE_HIDDEN else TamaEditorIcons.EYE, faint, 20.dpToPx()))
                        contentDescription = context.getString(if (field.shown) R.string.t3r_hide else R.string.t3r_show)
                    }
                    look()
                    setOnClickListener {
                        field.show(!field.shown)
                        look()
                    }
                }
                row.addView(eye, LinearLayout.LayoutParams(40.dpToPx(), 44.dpToPx()))
                controls += eye
            }
            val x = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = context.getString(R.string.t3r_clear)
                setImageDrawable(StatIcons.drawable(ComposeBar.CLEAR, faint, 16.dpToPx()))
                setOnClickListener { field.wipe() }
            }
            row.addView(x, LinearLayout.LayoutParams(40.dpToPx(), 44.dpToPx()))
            controls += x
            controls += field
            column.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (i > 0) topMargin = 8.dpToPx()
            })
        }
        kept = SecretBoxes(context, SecretMemory.key(item), fields.mapIndexed { i, f -> f.name to secretFields[i] }).also { if (active) it.start() }
        visibility = VISIBLE
    }

    fun showYesNo(question: String, color: Int, onNo: () -> Unit, onYes: () -> Unit) {
        clear()
        val card = card()
        card.addView(title(question))
        val no = cardButton(context, color, context.getString(R.string.t3r_no), secondary = true, onTap = onNo)
        val yes = cardButton(context, color, context.getString(R.string.t3r_yes), onTap = onYes)
        controls += listOf(no, yes)
        card.addView(cardButtonRow(context, listOf(no, yes)), rowParams())
        column.addView(card)
        visibility = VISIBLE
    }

    fun showPermission(title: String, command: String?, canAlways: Boolean, color: Int, onDeny: () -> Unit, onAlways: () -> Unit, onAllow: () -> Unit) {
        clear()
        val lists = app.olauncher.helper.Lists.pages(context)
        val card = if (lists) LinearLayout(context).apply { orientation = LinearLayout.VERTICAL } else card()
        card.addView(title(title).apply { if (lists) setPadding(24.dpToPx(), 0, 24.dpToPx(), 0) })
        if (!command.isNullOrBlank()) card.addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = command
            typeface = Typeface.MONOSPACE
            textSize = Style.TEXT_SMALL
            setTextColor(ink)
            maxLines = 6
            isVerticalScrollBarEnabled = true
            movementMethod = ScrollingMovementMethod()
            setOnTouchListener { v, e ->
                if (v.canScrollVertically(1) || v.canScrollVertically(-1)) v.parent?.requestDisallowInterceptTouchEvent(true)
                false
            }
            setPadding(12.dpToPx(), 10.dpToPx(), 12.dpToPx(), 10.dpToPx())
            background = GradientDrawable().apply {
                cornerRadius = 10.dpToPx().toFloat()
                setColor(ColorUtils.setAlphaComponent(T3Colors.AMBER, 28))
                setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(T3Colors.AMBER, 70))
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 10.dpToPx()
            if (lists) {
                marginStart = 24.dpToPx()
                marginEnd = 24.dpToPx()
            }
        })
        if (lists) {
            setPadding(0, 10.dpToPx(), 0, 0)
            fun choice(label: Int, icon: String, tint: Int, onTap: () -> Unit) =
                app.olauncher.ui.StatListFragment.statRow(context, context.getString(label), icon, tint, null, onTap = onTap).also {
                    card.addView(it)
                    controls += it
                }
            choice(R.string.t3r_allow, app.olauncher.ui.StatIcons.CHECK, color, onAllow)
            if (canAlways) choice(R.string.t3r_always, app.olauncher.ui.StatIcons.LOOP, color, onAlways)
            choice(R.string.t3r_deny, app.olauncher.ui.StatIcons.CROSS, app.olauncher.ui.Style.Palette.RED, onDeny)
            column.addView(card)
            visibility = VISIBLE
            return
        }
        val deny = cardButton(context, color, context.getString(R.string.t3r_deny), secondary = true, onTap = onDeny)
        val always = if (canAlways) cardButton(context, color, context.getString(R.string.t3r_always), secondary = true, onTap = onAlways) else null
        val allow = cardButton(context, color, context.getString(R.string.t3r_allow), onTap = onAllow)
        controls += listOfNotNull(deny, always, allow)
        val holder = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        holder.addView(cardButtonRow(context, listOfNotNull(deny, always, allow)))
        card.addView(holder, rowParams())
        if (always != null) holder.post {
            val clipped = listOf(deny, always, allow).any { (it.layout?.getEllipsisCount(0) ?: 0) > 0 }
            if (!clipped) return@post
            holder.removeAllViews()
            holder.addView(cardButtonRow(context, listOf(deny, allow)))
            holder.addView(cardButtonRow(context, listOf(always), perRow = 1), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8.dpToPx() })
        }
        column.addView(card)
        visibility = VISIBLE
    }

    private fun card() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(18.dpToPx(), 14.dpToPx(), 18.dpToPx(), 16.dpToPx())
        background = GradientDrawable().apply {
            cornerRadius = 16.dpToPx().toFloat()
            setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, 70))
        }
    }

    private fun title(text: String) = MarkdownView(context).apply {
        this.ink = this@RequestSlot.ink
        accent = T3Colors.AMBER
        textSizeSp = Style.TEXT_BODY
        setMarkdown("**" + text.trim().replace("**", "") + "**")
    }

    private fun rowParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 12.dpToPx() }
}
