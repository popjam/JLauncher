package app.olauncher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.AlmanacEntry
import app.olauncher.t3.AvatarBubble
import app.olauncher.t3.AvatarDrawing
import app.olauncher.t3.BubbleShape
import app.olauncher.t3.Portrait
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Moods
import app.olauncher.ui.t3ui.AvatarMotion
import app.olauncher.ui.t3ui.AvatarPaint

internal class AlmanacInk(context: Context) {
    val ink = context.getColorFromAttr(R.attr.primaryColor)
    val dark = ColorUtils.calculateLuminance(ink) > 0.5
    val accent = accent(dark)
    val onAccent = if (dark) Style.INK_ON_LIGHT else Style.INK_ON_DARK
    val line = ColorUtils.setAlphaComponent(ink, 72)
    val faintLine = ColorUtils.setAlphaComponent(ink, 38)
    val panel = ColorUtils.setAlphaComponent(ink, 26)

    companion object {
        fun accent(dark: Boolean) = if (dark) Style.WARNING else 0xFF8A5A00.toInt()
    }
}

internal object AlmanacPaint {

    private val SHAPE = listOf(
        "........................", "........................", "........................", ".........xxxxxx.........", ".......xxxxxxxxxx.......",
        "......xxxxxxxxxxxx......", "......xxxxxxxxxxxx......", ".....xxxxxxxxxxxxxx.....", ".....xxxxxxxxxxxxxx.....", ".....xxxxxxxxxxxxxx.....",
        "......xxxxxxxxxxxx......", "......xxxxxxxxxxxx......", ".......xxxxxxxxxx.......", "......xxxxxxxxxxxx......", ".....xxxxxxxxxxxxxx.....",
        "....xx.xxxxxxxxxx.xx....", "....xx.xxxxxxxxxx.xx....", ".......xxxxxxxxxx.......", ".......xxxxxxxxxx.......", ".......xxxxxxxxxx.......",
        ".......xxx....xxx.......", "......xxxx....xxxx......", "........................", "........................")

    fun shape(canvas: Canvas, left: Float, top: Float, size: Float, paint: Paint) {
        val cell = size / SHAPE.size
        SHAPE.forEachIndexed { y, row ->
            var x = 0
            while (x < row.length) {
                if (row[x] == '.') { x++; continue }
                val from = x
                while (x < row.length && row[x] != '.') x++
                canvas.drawRect(left + from * cell, top + y * cell, left + x * cell, top + (y + 1) * cell, paint)
            }
        }
    }

    fun frame(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, cell: Float, paint: Paint) {
        canvas.drawRect(left + cell, top, right - cell, top + cell, paint)
        canvas.drawRect(left + cell, bottom - cell, right - cell, bottom, paint)
        canvas.drawRect(left, top + cell, left + cell, bottom - cell, paint)
        canvas.drawRect(right - cell, top + cell, right, bottom - cell, paint)
    }

    fun text(context: Context, sp: Float, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics)
        this.color = color
    }

    fun squeeze(paint: TextPaint, text: String, room: Float, least: Float): Float {
        val full = paint.textSize
        val wide = paint.measureText(text)
        if (wide > room && wide > 0) paint.textSize = maxOf(full * least, full * room / wide)
        return paint.measureText(text)
    }
}

internal class AlmanacCell(context: Context, private val number: Int, private val entry: AlmanacEntry?, private val today: Boolean) : View(context) {

    private val look = AlmanacInk(context)
    private val paint = Paint().apply { isAntiAlias = false }
    private val words = AlmanacPaint.text(context, Style.TEXT_BODY, if (today) look.accent else look.ink)

    init {
        if (entry != null) {
            contentDescription = "$number ${entry.name}" + if (today) ", ${context.getString(R.string.today)}" else ""
            foreground = context.getDrawable(TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId)
        } else importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, width + LABEL_DP.dpToPx())
    }

    override fun onDraw(canvas: Canvas) {
        val side = width.toFloat()
        val cell = LINE_DP.dpToPx().toFloat()
        paint.color = if (today) look.accent else if (entry == null) look.faintLine else look.line
        AlmanacPaint.frame(canvas, 0f, 0f, side, side, cell, paint)
        val inset = cell * 2
        if (entry == null) AlmanacPaint.shape(canvas, inset * 2, inset * 2, side - inset * 4, paint)
        else AvatarPaint.draw(canvas, entry.look, null, -1, inset, inset, side - inset * 2)
        if (today) tag(canvas, side)
        val pixel = PIXEL_DP * resources.displayMetrics.density
        paint.color = if (entry == null) look.line else look.accent
        val digits = PixelMoneyView.width(number.toString(), pixel)
        val middle = side + LABEL_DP.dpToPx() / 2f
        PixelMoneyView.draw(canvas, number.toString(), cell, middle - PixelMoneyView.height(pixel) / 2, pixel, paint)
        if (entry == null) return
        val from = cell + digits + GAP_DP.dpToPx()
        words.textSize = AlmanacPaint.text(context, Style.TEXT_BODY, 0).textSize
        AlmanacPaint.squeeze(words, entry.name, side - from, LEAST)
        canvas.drawText(entry.name, from, middle - (words.ascent() + words.descent()) / 2, words)
    }

    private fun tag(canvas: Canvas, side: Float) {
        val text = context.getString(R.string.today)
        val small = AlmanacPaint.text(context, Style.TEXT_SMALL * 0.8f, look.onAccent)
        val wide = small.measureText(text) + 8.dpToPx()
        val tall = small.descent() - small.ascent()
        paint.color = look.accent
        canvas.drawRect((side - wide) / 2, 0f, (side + wide) / 2, tall, paint)
        canvas.drawText(text, (side - wide) / 2 + 4.dpToPx(), -small.ascent(), small)
    }

    companion object {
        private const val LABEL_DP = 26
        private const val LINE_DP = 2
        private const val GAP_DP = 4
        private const val PIXEL_DP = 1f
        private const val LEAST = 0.6f
    }
}

internal class AlmanacPortrait(context: Context, private val side: Int, private val moves: Boolean) : View(context) {

    private val look = AlmanacInk(context)
    private val paint = Paint().apply { isAntiAlias = false; isFilterBitmap = false }
    private val box = RectF()
    private val motion = AvatarMotion(this)
    private var drawing: AvatarDrawing? = null
    private var frame: Bitmap? = null
    private var insets = FRAME_CELLS

    private val cell = (side / FRAME_ACROSS).coerceAtLeast(1)
    private val across = side / cell

    var running: Boolean
        get() = motion.running
        set(value) { motion.running = value && moves }

    fun show(next: AvatarDrawing, bubble: AvatarBubble?) {
        drawing = next
        frame = bubble?.let {
            val cells = BubbleShape.draw(it, across, across, null).cells
            insets = maxOf(it.insets.left, it.insets.top, it.insets.right, it.insets.bottom)
            Bitmap.createBitmap(cells.pixels, cells.width, cells.height, Bitmap.Config.ARGB_8888)
        }
        if (bubble == null) insets = FRAME_CELLS
        motion.setMoves(T3Moods.MOVES_ALWAYS, 1, T3AssistantStore.chat(context)?.avatarBatterySaver ?: true)
        motion.set(Portrait(next, null, T3Moods.NORMAL, null))
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(across * cell, across * cell)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        motion.refresh()
    }

    override fun onDetachedFromWindow() {
        motion.stop()
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        motion.refresh()
    }

    override fun onDraw(canvas: Canvas) {
        val size = width.toFloat()
        val drawing = drawing ?: return
        val frame = frame
        if (frame != null) {
            box.set(0f, 0f, size, size)
            canvas.drawBitmap(frame, null, box, paint)
        } else {
            paint.color = look.line
            AlmanacPaint.frame(canvas, 0f, 0f, size, size, cell.toFloat() * FRAME_CELLS, paint)
        }
        val inset = (insets + 1) * cell.toFloat()
        AvatarPaint.draw(canvas, drawing, null, motion.frame, inset, inset, size - inset * 2)
    }

    private companion object {
        const val FRAME_ACROSS = 60
        const val FRAME_CELLS = 1
    }
}

internal class AlmanacMoodCell(context: Context, private val label: String, drawing: AvatarDrawing, private val hasSound: Boolean) : View(context) {

    private val look = AlmanacInk(context)
    private val paint = Paint().apply { isAntiAlias = false }
    private val motion = AvatarMotion(this)
    private val figure = drawing
    private val words = AlmanacPaint.text(context, Style.TEXT_BODY, look.ink)
    private var text: StaticLayout? = null

    var lines = 1
    var playing = false
        set(value) {
            if (field == value) return
            field = value
            words.color = if (value) look.accent else look.ink
            invalidate()
        }

    init {
        motion.setMoves(T3Moods.MOVES_OFF, 1, false)
        motion.set(Portrait(drawing, null, null, null))
        contentDescription = label
        foreground = context.getDrawable(TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId)
    }

    fun move() {
        motion.press()
        motion.release()
    }

    private fun laid(width: Int): StaticLayout {
        text?.let { if (it.width == width) return it }
        return StaticLayout.Builder.obtain(label, 0, label.length, words, width.coerceAtLeast(1)).setMaxLines(MOST_LINES)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build().also { text = it }
    }

    fun linesAt(width: Int): Int = laid(width - PAD_DP.dpToPx() * 2).lineCount

    private fun figureSide(width: Int) = width - PAD_DP.dpToPx() * 2 - if (hasSound) (BUTTON_DP + GAP_DP).dpToPx() else 0

    private fun tall(width: Int) = width - PAD_DP.dpToPx() * 2 - (BUTTON_DP + GAP_DP).dpToPx()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val line = kotlin.math.ceil(words.fontSpacing).toInt()
        setMeasuredDimension(width, PAD_DP.dpToPx() * 3 + tall(width) + line * lines)
    }

    override fun onDetachedFromWindow() {
        motion.stop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val pad = PAD_DP.dpToPx().toFloat()
        val tall = tall(width).toFloat()
        paint.color = look.panel
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        if (playing) {
            paint.color = look.accent
            AlmanacPaint.frame(canvas, 0f, 0f, width.toFloat(), height.toFloat(), 2.dpToPx().toFloat(), paint)
        }
        val left = pad + (figureSide(width) - tall) / 2
        AvatarPaint.draw(canvas, figure, null, motion.frame, left, pad, tall)
        if (hasSound) button(canvas, width - pad - BUTTON_DP.dpToPx(), pad + (tall - BUTTON_DP.dpToPx()) / 2)
        val laid = laid(width - (pad * 2).toInt())
        canvas.save()
        canvas.translate(pad, pad * 2 + tall)
        laid.draw(canvas)
        canvas.restore()
    }

    private fun button(canvas: Canvas, left: Float, top: Float) {
        val side = BUTTON_DP.dpToPx().toFloat()
        paint.color = if (playing) look.accent else look.line
        canvas.drawRect(left, top, left + side, top + side, paint)
        val inner = side * 0.6f
        StatIcons.draw(canvas, if (playing) StatIcons.PAUSE else FolderIcons.PLAY, left + (side - inner) / 2, top + (side - inner) / 2, inner,
            if (playing) look.onAccent else look.ink, paint, liftDark = false)
    }

    private companion object {
        const val PAD_DP = 6
        const val GAP_DP = 6
        const val BUTTON_DP = 32
        const val MOST_LINES = 2
    }
}
