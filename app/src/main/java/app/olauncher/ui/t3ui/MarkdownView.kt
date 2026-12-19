package app.olauncher.ui.t3ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.QuoteSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.t3.T3Markdown
import app.olauncher.t3.T3Markdown.Block
import app.olauncher.t3.T3Media
import app.olauncher.t3.T3ReplyMedia
import app.olauncher.ui.Style
import kotlin.math.abs

/**
 * T3 text drawn from its Markdown ([T3Markdown]): paragraphs, headings (bold, in the page's [accent], hardly bigger), lists,
 * quotes and links (underlined in [accent], open in the browser) in one text view per run; code blocks in a dark box whose
 * lines wrap (tap = copy it all, with a toast); tables as real tables that scroll sideways inside [TableScroller], which keeps
 * the pager from taking that swipe. Call [setMarkdown] after setting [ink], [accent], [textSizeSp] and [selectable].
 */
class MarkdownView(context: Context) : LinearLayout(context) {

    /** The text's colour */
    var ink: Int = Style.INK_ON_DARK

    /** The page's colour: headings, links, table headers, quote bars */
    var accent: Int = 0xFFF59E0B.toInt()

    var textSizeSp: Float = Style.TEXT_BODY

    /** Hold to select text (summary cards, a full-screen question); never inside a tappable row */
    var selectable: Boolean = false

    /** The text views made by the last [setMarkdown] (for a caller's own long-click, maxLines, ...) */
    val textViews = ArrayList<TextView>()

    var source: String = ""
        private set

    /**
     * The reply's pictures and files ([ReplyMediaContext]): pictures sit where the text puts them, file rows follow their
     * paragraph, links to them open them. Null: none (quiz text, approvals).
     */
    var media: ReplyMediaContext? = null

    /** When the reply was sent: phone numbers, addresses and dates in its prose become links (null = off) */
    var detectFrom: java.time.ZonedDateTime? = null

    /** The sources of [media] the last [setMarkdown] placed; the caller adds the rest with [appendMedia] */
    val placed = HashSet<String>()

    init {
        orientation = VERTICAL
    }

    fun setMarkdown(markdown: String) {
        source = markdown
        removeAllViews()
        textViews.clear()
        placed.clear()
        val blocks = T3Markdown.parse(markdown)
        val m = media
        val parts = if (m != null && m.media.isNotEmpty()) {
            val p = T3ReplyMedia.place(blocks, m.media)
            m.media.filter { it !in p.rest }.forEach { placed += it.source }
            p.parts
        } else listOf(T3ReplyMedia.Part.Text(blocks))
        val run = ArrayList<Block>()
        fun flush() {
            if (run.isEmpty()) return
            addPart(textView(MarkdownText.blocks(context, run, ink, accent, links = true, textSp = textSizeSp)))
            run.clear()
        }
        for (part in parts) when (part) {
            is T3ReplyMedia.Part.Media -> { flush(); addPart(ReplyMediaViews.view(context, m!!, part.media, accent, ink)) }
            is T3ReplyMedia.Part.Text -> for (b in part.blocks) {
                when (b) {
                    is Block.Code -> { flush(); addPart(codeBox(b.text)) }
                    is Block.Table -> { flush(); addPart(table(b)) }
                    Block.Rule -> { flush(); addPart(View(context).apply { setBackgroundColor(ColorUtils.setAlphaComponent(ink, 60)) }, 1.dpToPx()) }
                    else -> run += b
                }
            }
        }
        flush()
    }

    /** Adds [list] (media the text didn't place) after the text: pictures, then file rows, in the reply's order */
    fun appendMedia(list: List<T3Media>) {
        val m = media ?: return
        for (x in list.sortedBy { if (it.picture) 0 else 1 }) {
            addPart(ReplyMediaViews.view(context, m, x, accent, ink))
            placed += x.source
        }
    }

    private fun addPart(view: View, height: Int = ViewGroup.LayoutParams.WRAP_CONTENT) {
        addView(view, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height).apply { if (childCount > 0) topMargin = GAP.dpToPx() })
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun textView(built: CharSequence) = TextView(context, null, 0, R.style.TextSmall).apply {
        // Links to the reply's own files open them, not a browser
        val m = media
        val text: CharSequence = if (m != null && built is Spanned) MediaLinks.swap(built, m) else built
        this.text = text
        textSize = textSizeSp
        setTextColor(ink)
        setShadowLayer(0f, 0f, 0f, 0)
        setLineSpacing(2.dpToPx().toFloat(), 1f)
        if (selectable) setTextIsSelectable(true)
        if (text is Spanned && text.getSpans(0, text.length, ClickableSpan::class.java).isNotEmpty()) setOnTouchListener(LinkTouch)
        textViews += this
        detectFrom?.let { sent -> ReplyDetect.run(this, sent, accent) }
    }

    /** Dark box, monospace, wrapping lines; tap copies all of it */
    private fun codeBox(code: String) = TextView(context, null, 0, R.style.TextSmall).apply {
        text = code
        typeface = Typeface.MONOSPACE
        textSize = (textSizeSp - 2).coerceAtLeast(11f)
        setTextColor(CODE_INK)
        setShadowLayer(0f, 0f, 0f, 0)
        setPadding(12.dpToPx(), 10.dpToPx(), 12.dpToPx(), 10.dpToPx())
        background = GradientDrawable().apply {
            cornerRadius = Style.radiusSmall
            setColor(CODE_BACK)
        }
        setOnClickListener { copy(context, code) }
    }

    private fun table(t: Block.Table): View {
        val line = ColorUtils.setAlphaComponent(ink, 70)
        val grid = TableLayout(context).apply {
            isStretchAllColumns = false
            background = GradientDrawable().apply {
                cornerRadius = Style.radiusSmall
                setStroke(1.dpToPx(), line)
            }
            setPadding(1.dpToPx(), 1.dpToPx(), 1.dpToPx(), 1.dpToPx())
        }
        fun row(cells: List<T3Markdown.MdText>, head: Boolean): TableRow = TableRow(context).apply {
            cells.forEachIndexed { k, cell ->
                val tv = TextView(context, null, 0, R.style.TextSmall).apply {
                    text = MarkdownText.inline(cell, accent, links = true)
                    textSize = textSizeSp - 1
                    setTextColor(if (head) accent else ink)
                    if (head) setTypeface(typeface, Typeface.BOLD)
                    setShadowLayer(0f, 0f, 0f, 0)
                    maxWidth = CELL_MAX.dpToPx()
                    setPadding(10.dpToPx(), 6.dpToPx(), 10.dpToPx(), 6.dpToPx())
                    gravity = when (t.align.getOrNull(k)) {
                        T3Markdown.Align.RIGHT -> android.view.Gravity.END
                        T3Markdown.Align.CENTER -> android.view.Gravity.CENTER_HORIZONTAL
                        else -> android.view.Gravity.START
                    }
                    if (text is Spanned && (text as Spanned).getSpans(0, text.length, ClickableSpan::class.java).isNotEmpty()) setOnTouchListener(LinkTouch)
                }
                addView(tv)
            }
            if (head) setBackgroundColor(ColorUtils.setAlphaComponent(accent, 28))
        }
        grid.addView(row(t.header, head = true))
        t.rows.forEach { r ->
            grid.addView(View(context).apply { setBackgroundColor(line) }, TableLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dpToPx()))
            grid.addView(row(r, head = false))
        }
        return TableScroller(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            addView(grid)
        }
    }

    companion object {
        const val GAP = 10
        private const val CELL_MAX = 240
        val CODE_BACK = 0xFF16171A.toInt()
        val CODE_INK = 0xFFE4E4E7.toInt()

        /** Copies [text] with the "Copied" toast */
        fun copy(context: Context, text: String) {
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText("T3", text))
            Toast.makeText(context.applicationContext, R.string.copied, Toast.LENGTH_SHORT).show()
        }
    }
}

/** Builds styled text from [T3Markdown] for a plain TextView (an option row, a question, a preview) */
object MarkdownText {

    /** The blank line between list items, as a share of a line */
    private const val ITEM_GAP = 0.3f

    /**
     * [source] as one styled text: what [MarkdownView] draws, but code blocks as monospace lines and tables as rows of cells,
     * for places that only take a TextView. [links] = false where the row itself is tapped (links drawn, not tappable).
     */
    fun of(context: Context, source: String, ink: Int, accent: Int, links: Boolean = false): CharSequence {
        val blocks = T3Markdown.parse(source).map { b ->
            when (b) {
                is Block.Code -> Block.Paragraph(T3Markdown.MdText(b.text, listOf(T3Markdown.Style(0, b.text.length, T3Markdown.Kind.CODE))))
                is Block.Table -> Block.Paragraph(T3Markdown.inline((listOf(b.header.map { it.text }) + b.rows.map { r -> r.map { it.text } }).joinToString("\n") { it.joinToString(" · ") }))
                else -> b
            }
        }
        return blocks(context, blocks, ink, accent, links)
    }

    /** One line of inline marks */
    fun inline(text: T3Markdown.MdText, accent: Int, links: Boolean = false): CharSequence {
        val out = SpannableStringBuilder(text.text)
        style(out, 0, text, accent, links)
        return out
    }

    private fun style(out: SpannableStringBuilder, at: Int, text: T3Markdown.MdText, accent: Int, links: Boolean) {
        for (s in text.styles) {
            val a = at + s.start
            val b = at + s.end
            if (b <= a) continue
            when (s.kind) {
                T3Markdown.Kind.BOLD -> out.setSpan(StyleSpan(Typeface.BOLD), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                T3Markdown.Kind.ITALIC -> out.setSpan(StyleSpan(Typeface.ITALIC), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                T3Markdown.Kind.STRIKE -> out.setSpan(StrikethroughSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                T3Markdown.Kind.CODE -> {
                    out.setSpan(TypefaceSpan("monospace"), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(BackgroundColorSpan(ColorUtils.setAlphaComponent(MarkdownView.CODE_INK, 34)), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                T3Markdown.Kind.LINK, T3Markdown.Kind.IMAGE -> {
                    if (links && s.url != null) out.setSpan(LinkSpan(s.url, accent), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    else {
                        out.setSpan(ForegroundColorSpan(accent), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        out.setSpan(UnderlineSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
            }
        }
    }

    /** Text blocks (paragraphs, headings, lists, quotes) as one text with a half line between blocks */
    fun blocks(context: Context, blocks: List<Block>, ink: Int, accent: Int, links: Boolean, textSp: Float = Style.TEXT_BODY): CharSequence {
        val out = SpannableStringBuilder()
        val indent = 14.dpToPx()
        val paint = TextPaint().apply { textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, textSp, context.resources.displayMetrics) }
        fun gap() {
            if (out.isEmpty()) return
            out.append("\n")
            val g = out.length
            out.append("\n")
            out.setSpan(RelativeSizeSpan(0.45f), g, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        fun add(text: T3Markdown.MdText): Int {
            val at = out.length
            out.append(text.text)
            style(out, at, text, accent, links)
            return at
        }
        for (b in blocks) {
            when (b) {
                is Block.Paragraph -> { gap(); add(b.text) }
                is Block.Heading -> {
                    gap()
                    val at = add(b.text)
                    out.setSpan(StyleSpan(Typeface.BOLD), at, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(ForegroundColorSpan(accent), at, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    // Headings stay small: the page's colour marks them, not their size
                    if (b.level <= 2) out.setSpan(RelativeSizeSpan(1.08f), at, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                is Block.Quote -> {
                    gap()
                    val at = add(b.text)
                    val bar = if (android.os.Build.VERSION.SDK_INT >= 28) QuoteSpan(accent, 3.dpToPx(), 10.dpToPx()) else QuoteSpan(accent)
                    out.setSpan(bar, at, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(ForegroundColorSpan(ColorUtils.setAlphaComponent(ink, 190)), at, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                is Block.ListBlock -> {
                    gap()
                    // Margins are set once the list is built: a paragraph span set while text is still appended grows
                    // over the items after it, and their margins add up
                    val margins = ArrayList<Triple<LeadingMarginSpan, Int, Int>>()
                    b.items.forEachIndexed { n, item ->
                        if (n > 0) {
                            // A small gap between items
                            out.append("\n")
                            val g = out.length
                            out.append("\n")
                            out.setSpan(RelativeSizeSpan(ITEM_GAP), g, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        val start = out.length
                        val marker = item.marker + " "
                        out.append(marker)
                        out.setSpan(ForegroundColorSpan(accent), start, start + item.marker.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        add(item.text)
                        // A hanging indent: wrapped lines (and the item's own later lines) line up with the text, not the marker
                        val first = item.depth * indent
                        val rest = first + paint.measureText(marker).toInt()
                        val lineEnd = out.indexOf('\n', start).let { if (it < 0) out.length else it }
                        margins += Triple(LeadingMarginSpan.Standard(first, rest), start, lineEnd)
                        if (lineEnd < out.length) margins += Triple(LeadingMarginSpan.Standard(rest, rest), lineEnd + 1, out.length)
                    }
                    margins.forEach { (span, a, z) -> out.setSpan(span, a, z, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                }
                else -> {}
            }
        }
        return out
    }
}

/**
 * A link: underlined in the page's colour, opens in the browser (or mail). Only http, https and mailto open ([T3Links]); the
 * page stays underneath, so Back comes back to it.
 */
class LinkSpan(val url: String, val color: Int) : ClickableSpan() {
    override fun onClick(widget: View) {
        val safe = app.olauncher.t3.T3Links.safe(url)
            ?: return ReplyMediaViews.toast(widget.context, widget.context.getString(R.string.t3p_cant_open))
        ReplyMediaViews.view(widget.context, Intent(Intent.ACTION_VIEW, Uri.parse(safe)))
    }

    override fun updateDrawState(ds: TextPaint) {
        ds.color = color
        ds.isUnderlineText = true
    }
}

/**
 * Taps on links only: a touch elsewhere goes on to the view (selection, its parent's tap and hold), unlike LinkMovementMethod,
 * which takes every touch. A link isn't followed after a hold that selected text.
 */
internal object LinkTouch : View.OnTouchListener {
    private var downLink: ClickableSpan? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, e: MotionEvent): Boolean {
        val tv = v as? TextView ?: return false
        val text = tv.text as? Spanned ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downLink = linkAt(tv, text, e)
                return downLink != null && !tv.isTextSelectable
            }
            MotionEvent.ACTION_UP -> {
                val link = downLink
                downLink = null
                val held = e.eventTime - e.downTime >= ViewConfiguration.getLongPressTimeout()
                if (link != null && link == linkAt(tv, text, e) && !held && !tv.hasSelection()) {
                    link.onClick(tv)
                    return !tv.isTextSelectable
                }
            }
            MotionEvent.ACTION_CANCEL -> downLink = null
        }
        return downLink != null && !tv.isTextSelectable
    }

    private fun linkAt(tv: TextView, text: Spanned, e: MotionEvent): ClickableSpan? {
        val layout: Layout = tv.layout ?: return null
        val x = e.x.toInt() - tv.totalPaddingLeft + tv.scrollX
        val y = e.y.toInt() - tv.totalPaddingTop + tv.scrollY
        if (y < 0 || y > layout.height) return null
        val line = layout.getLineForVertical(y)
        if (x < layout.getLineLeft(line) || x > layout.getLineRight(line)) return null
        val off = layout.getOffsetForHorizontal(line, x.toFloat())
        return text.getSpans(off, off, ClickableSpan::class.java).firstOrNull()
    }
}

/**
 * A sideways scroller for a table inside a pager: while the swipe is sideways and the table can still move that way, the pager
 * and the pulls don't take it; at the table's edge, or for an up/down swipe, they do.
 */
open class TableScroller(context: Context) : HorizontalScrollView(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var x0 = 0f
    private var y0 = 0f

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        claim(e)
        return super.onInterceptTouchEvent(e)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        claim(e)
        return super.onTouchEvent(e)
    }

    private fun claim(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x
                y0 = e.y
                if (canScrollHorizontally(1) || canScrollHorizontally(-1)) parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - x0
                val dy = e.y - y0
                if (abs(dx) < slop && abs(dy) < slop) return
                val sideways = abs(dx) > abs(dy)
                // Finger moving left shows more on the right: the table scrolls towards +1
                val can = sideways && canScrollHorizontally(if (dx < 0) 1 else -1)
                parent?.requestDisallowInterceptTouchEvent(can)
            }
        }
    }
}
