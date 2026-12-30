package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import app.olauncher.helper.HomeLayout
import app.olauncher.helper.HomeLook.Part
import app.olauncher.helper.HomeLook.Zone
import app.olauncher.helper.Sky
import app.olauncher.t3.AssistantFace
import app.olauncher.t3.AssistantLook
import app.olauncher.t3.Portrait
import app.olauncher.ui.t3ui.AssistantDrawingView
import app.olauncher.ui.t3ui.AvatarPaint
import app.olauncher.ui.t3ui.GlassPaint
import app.olauncher.ui.t3ui.SkyPaint
import kotlin.math.ceil
import kotlin.math.roundToInt

sealed class HomePiece {
    abstract val zone: Zone
    abstract val size: Float
    abstract val label: String

    data class Words(override val zone: Zone, override val size: Float, override val label: String, val text: String, val dp: Float, val color: Int,
                     val thin: Boolean = false, val under: String? = null) : HomePiece()

    data class Face(override val zone: Zone, override val size: Float, override val label: String, val across: Float, val bubble: Int, val ink: Int,
                    val face: AssistantFace, val unread: Int, val badge: String,
                    val look: AssistantLook?, val portrait: Portrait? = null, val moves: String = "off", val every: Int = 20, val inSaver: Boolean = true,
                    val sky: Sky? = null, val glass: Boolean = false) : HomePiece()

    data class Name(override val zone: Zone, override val size: Float, override val label: String, val text: String, val dp: Float, val color: Int,
                    val pill: Int?, val ring: Int) : HomePiece()

    data class Widget(override val zone: Zone, override val size: Float, override val label: String, val icon: String, val iconColor: Int, val text: String,
                      val more: String?, val iconDp: Float, val dp: Float, val color: Int, val alpha: Float = 1f) : HomePiece()
}

@SuppressLint("ViewConstructor")
class HomePartView(context: Context, val part: Part) : View(context) {

    var piece: HomePiece? = null
        set(value) {
            if (field == value) return
            field = value
            contentDescription = value?.label
            if (value is HomePiece.Face) face(value)
            invalidate()
        }

    var unit = 1f
    var fontScale = 1f
    var scale = 1f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var slackX = 0
    var slackY = 0
    private val words = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)
    private val fill = Paint()
    private var drawing: AssistantDrawingView? = null
    private var drawingInk = 0
    private val skyPaint by lazy { SkyPaint() }
    private val glassPaint by lazy { GlassPaint() }
    private val avatarBox = RectF()
    var running = false
        set(value) {
            if (field == value) return
            field = value
            drawing?.motion?.running = value
            drawing?.moving?.running = value
        }

    private fun face(p: HomePiece.Face) {
        val view = drawing?.takeIf { drawingInk == p.ink } ?: AssistantDrawingView(context, p.ink, this).also {
            drawing?.motion?.stop()
            drawing?.moving?.stop()
            drawing = it
            drawingInk = p.ink
            it.motion.running = running
            it.moving.running = running
        }
        view.show(p.face, p.unread, p.badge, p.look, p.portrait)
        view.moving.setMoves(p.moves, p.every, p.inSaver)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        drawing?.motion?.schedule()
        drawing?.moving?.refresh()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        drawing?.moving?.refresh()
    }

    fun refreshMotion() {
        drawing?.moving?.refresh()
    }

    fun arrive() {
        drawing?.moving?.arrive()
    }

    fun press(): Boolean = drawing?.moving?.press() == true

    fun release() {
        drawing?.moving?.release()
    }

    override fun onDetachedFromWindow() {
        drawing?.motion?.stop()
        drawing?.moving?.stop()
        super.onDetachedFromWindow()
    }

    private fun wordsPaint(dp: Float, thin: Boolean, s: Float, color: Int) = words.apply {
        typeface = if (thin) THIN else Typeface.DEFAULT
        textSize = dp * unit * fontScale * s
        this.color = color
    }

    private fun bell(s: Float) = words.textSize + WIDGET_GAP * unit * s

    private fun ink(text: String): Rect = Rect().also { words.getTextBounds(text, 0, text.length, it) }

    fun natural(): Pair<Float, Float> {
        val p = piece ?: return 0f to 0f
        val s = p.size
        return when (p) {
            is HomePiece.Words -> {
                wordsPaint(p.dp, p.thin, s, p.color)
                val b = ink(p.text)
                val line = words.textSize * if (p.dp > 24f) 0.96f else 1.2f
                if (p.under == null) b.width() + 1f to line else maxOf(b.width() + 1f, bell(s) + words.measureText(p.under)) to line + words.textSize * UNDER
            }
            is HomePiece.Face -> (p.across * unit * s).let { it to it }
            is HomePiece.Name -> {
                wordsPaint(p.dp, true, s, p.color)
                val ring = if (p.pill == null) 0f else RING * unit * s
                val side = if (p.pill == null) 0f else PILL_SIDE * unit * s
                val over = if (p.pill == null) 0f else PILL_OVER * unit * s
                words.measureText(p.text) + 2 * (ring + side) to words.textSize * 1.2f + 2 * (ring + over)
            }
            is HomePiece.Widget -> {
                wordsPaint(p.dp, false, s, p.color)
                val icon = p.iconDp * unit * s
                val gap = WIDGET_GAP * unit * s
                val wide = maxOf(words.measureText(p.text), p.more?.let { words.measureText(it) } ?: 0f)
                val line = words.textSize * 1.2f
                if (p.zone.top) maxOf(icon, wide) to icon + gap * 0.7f + line * if (p.more == null) 1 else 2
                else icon + gap + (if (p.more == null) wide else words.measureText(p.text + " " + p.more)) to maxOf(icon, line)
            }
        }
    }

    private fun Canvas.line(text: String, x: Float, middle: Float) {
        val m = words.textSize * 0.355f
        drawText(text, x, middle + m, words)
    }

    override fun onDraw(canvas: Canvas) {
        val p = piece ?: return
        val s = p.size * scale
        val u = unit * s
        val left = slackX.toFloat()
        val top = slackY.toFloat()
        val wide = width - 2f * slackX
        val high = height - 2f * slackY
        when (p) {
            is HomePiece.Words -> {
                wordsPaint(p.dp, p.thin, s, p.color)
                if (p.under == null) return canvas.line(p.text, left - ink(p.text).left, top + high / 2)
                val below = words.textSize * UNDER
                fun start(across: Float) = left + when (p.zone) {
                    Zone.MIDDLE -> (wide - across) / 2
                    Zone.RIGHT -> wide - across
                    else -> 0f
                }
                val b = ink(p.text)
                canvas.line(p.text, start(b.width() + 1f) - b.left, top + (high - below) / 2)
                words.color = Style.Palette.AMBER
                val from = start(bell(s) + words.measureText(p.under))
                val cells = (words.textSize / StatIcons.SIZE).let { if (it >= 1.5f) it.roundToInt().toFloat() else it } * StatIcons.SIZE
                fill.isAntiAlias = false
                StatIcons.draw(canvas, RowIcons.BELL, from.roundToInt().toFloat(), (top + high - words.textSize * 0.6f - cells / 2).roundToInt().toFloat(), cells, Style.Palette.AMBER, fill, false)
                canvas.line(p.under, from + bell(s), top + high - words.textSize * 0.6f)
            }
            is HomePiece.Face -> {
                fill.isAntiAlias = true
                fill.color = p.bubble
                canvas.drawCircle(left + wide / 2, top + high / 2, minOf(wide, high) / 2, fill)
                val view = drawing ?: return
                val face = (minOf(wide, high) * if (p.portrait == null) FACE_SHARE else PORTRAIT_SHARE).toInt().coerceAtLeast(1)
                if (view.width != face) {
                    view.measure(MeasureSpec.makeMeasureSpec(face, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(face, MeasureSpec.EXACTLY))
                    view.layout(0, 0, face, face)
                }
                canvas.save()
                canvas.translate(((width - face) / 2).toFloat(), ((height - face) / 2).toFloat())
                val cx = left + wide / 2 - (width - face) / 2
                val cy = top + high / 2 - (height - face) / 2
                val radius = minOf(wide, high) / 2
                val sky = p.sky.takeIf { p.portrait != null }
                if (sky != null && p.portrait != null) {
                    AvatarPaint.place(0f, 0f, face.toFloat(), avatarBox)
                    skyPaint.scene(canvas, sky, cx, cy, radius, avatarBox)
                }
                if (p.glass) glassPaint.behind(canvas, cx, cy, radius)
                if (sky != null && p.portrait != null) skyPaint.edge(canvas, sky, p.portrait, view.moving.frame, cx, cy, radius, avatarBox)
                view.underBadge = if (p.glass) { on -> glassPaint.over(on, cx, cy, radius) } else null
                view.draw(canvas)
                canvas.restore()
            }
            is HomePiece.Name -> {
                wordsPaint(p.dp, true, s, p.color)
                if (p.pill != null) {
                    fill.isAntiAlias = true
                    fill.color = p.ring
                    canvas.drawRoundRect(left, top, left + wide, top + high, high / 2, high / 2, fill)
                    val ring = RING * u
                    fill.color = p.pill
                    canvas.drawRoundRect(left + ring, top + ring, left + wide - ring, top + high - ring, high / 2 - ring, high / 2 - ring, fill)
                }
                canvas.line(p.text, left + (wide - words.measureText(p.text)) / 2, top + high / 2)
            }
            is HomePiece.Widget -> {
                wordsPaint(p.dp, false, s, ColorUtils.setAlphaComponent(p.color, (Color.alpha(p.color) * p.alpha).toInt()))
                val iconColor = ColorUtils.setAlphaComponent(p.iconColor, (255 * p.alpha).toInt())
                val icon = p.iconDp * u
                val cells = (icon / StatIcons.SIZE).let { if (it >= 1.5f) it.roundToInt().toFloat() else it } * StatIcons.SIZE
                fill.isAntiAlias = false
                val line = words.textSize * 1.2f
                if (p.zone.top) {
                    StatIcons.draw(canvas, p.icon, (left + (wide - cells) / 2).roundToInt().toFloat(), (top + (icon - cells) / 2).roundToInt().toFloat(), cells, iconColor, fill, false)
                    var y = top + icon + WIDGET_GAP * u * 0.7f + line / 2
                    listOfNotNull(p.text, p.more).forEach {
                        canvas.line(it, left + (wide - words.measureText(it)) / 2, y)
                        y += line
                    }
                } else {
                    StatIcons.draw(canvas, p.icon, left.roundToInt().toFloat(), (top + (high - cells) / 2).roundToInt().toFloat(), cells, iconColor, fill, false)
                    canvas.line(if (p.more == null) p.text else p.text + " " + p.more, left + icon + WIDGET_GAP * u, top + high / 2)
                }
            }
        }
    }

    private companion object {
        val THIN: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        const val UNDER = 1.6f
        const val RING = 3.3f
        const val PILL_SIDE = 12f
        const val PILL_OVER = 1.6f
        const val WIDGET_GAP = 6f
        const val FACE_SHARE = 0.657f
        const val PORTRAIT_SHARE = 0.76f
    }
}

@SuppressLint("ViewConstructor")
class HomeHeader(context: Context, private val page: (width: Int, height: Int, unit: Float) -> HomeLayout.Page, private val onPlan: (HomeLayout.Plan) -> Unit) :
    ViewGroup(context) {

    private val views = LinkedHashMap<Part, HomePartView>()
    var plan: HomeLayout.Plan? = null
        private set
    var onAdded: (HomePartView) -> Unit = {}

    fun view(part: Part): HomePartView? = views[part]

    var running = false
        set(value) {
            field = value
            views.values.forEach { it.running = value }
        }

    fun box(part: Part): Rect? = views[part]?.takeIf { it.visibility == VISIBLE && it.width > 0 }
        ?.let { Rect(it.left + it.slackX, it.top + it.slackY, it.right - it.slackX, it.bottom - it.slackY) }

    fun shows(part: Part) = views[part]?.visibility == VISIBLE

    fun show(pieces: Map<Part, HomePiece>) {
        var changed = pieces.keys != views.filterValues { it.visibility == VISIBLE }.keys
        pieces.forEach { (part, piece) ->
            val view = views.getOrPut(part) {
                HomePartView(context, part).also {
                    it.running = running
                    addView(it)
                    onAdded(it)
                }
            }
            if (view.visibility != VISIBLE) view.visibility = VISIBLE
            if (view.piece != piece) {
                val before = view.piece
                val was = view.natural()
                view.piece = piece
                if (before == null || before.zone != piece.zone || view.natural() != was) changed = true
            }
        }
        views.forEach { (part, view) -> if (part !in pieces && view.visibility != GONE) view.visibility = GONE }
        if (pieces.keys.toList() != order) {
            order = pieces.keys.toList()
            changed = true
        }
        views[Part.NAME]?.let { if (indexOfChild(it) != childCount - 1) bringChildToFront(it) }
        if (changed) requestLayout()
    }

    private var order: List<Part> = emptyList()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wide = MeasureSpec.getSize(widthMeasureSpec)
        val high = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(wide, high)
        if (wide <= 0 || high <= 0) return
        val dp = resources.displayMetrics.density
        val unit = dp * (minOf(wide, high) / dp / 320f).coerceIn(0.85f, 1.35f)
        val font = resources.configuration.fontScale
        val items = order.mapNotNull { part ->
            val view = views[part] ?: return@mapNotNull null
            view.unit = unit
            view.fontScale = font
            val (w, h) = view.natural()
            HomeLayout.Item(part, view.piece!!.zone, w, h)
        }
        val made = HomeLayout.plan(items, page(wide, high, unit))
        plan = made
        made.parts.forEach { (part, box) ->
            val view = views[part] ?: return@forEach
            val inTop = view.piece?.zone?.top != false
            view.scale = box.scale
            view.slackX = (4 * dp).toInt()
            view.slackY = ((if (inTop) 2 else 8) * dp).toInt()
            view.measure(MeasureSpec.makeMeasureSpec(ceil(box.width).toInt() + 2 * view.slackX, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(ceil(box.height).toInt() + 2 * view.slackY, MeasureSpec.EXACTLY))
        }
        onPlan(made)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        plan?.parts?.forEach { (part, box) ->
            val view = views[part] ?: return@forEach
            val x = box.left.roundToInt() - view.slackX
            val y = box.top.roundToInt() - view.slackY
            view.layout(x, y, x + view.measuredWidth, y + view.measuredHeight)
        }
    }
}
