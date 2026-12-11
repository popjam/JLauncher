package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.graphics.ColorUtils
import app.olauncher.tama.TamaEditData
import app.olauncher.tama.TamaEditData.Box
import app.olauncher.tama.TamaEditData.Sprite
import app.olauncher.tama.TamaTheme
import kotlin.math.floor
import kotlin.math.hypot

/**
 * The sprite editor's canvas: the sprite in the pet's LCD colours (clear pixels as a check pattern) with a
 * margin to draw into (the sprite grows to take it, up to 168×144), fitted to the width. One finger uses
 * the tool; two fingers pinch to zoom and drag to pan. Draws the selection, the anchors, the onion skin
 * (the frames either side, faint) and, while playing, the animation instead.
 *
 * It only reports what the finger does ([listener]); the editor changes the sprite and calls [invalidate].
 */
@SuppressLint("ViewConstructor")
internal class TamaSpriteCanvas(context: Context, private val theme: () -> TamaTheme) : View(context) {

    interface Listener {
        /** A one-finger stroke starts at sprite pixel ([x], [y]) (outside the sprite too) */
        fun strokeStart(x: Int, y: Int)
        fun strokeMove(x: Int, y: Int)
        fun strokeEnd()
        /** A second finger came down: what the stroke did is undone */
        fun strokeCancel()
        /** Held still (the eyedropper) */
        fun hold(x: Int, y: Int)
        /** Any tap while playing */
        fun tapWhilePlaying()
    }

    var listener: Listener? = null
    var sprite: Sprite? = null
    /** The layer being drawn on, shown with the others faded a little when there are several */
    var activeLayer = 0
    var onionBefore: Sprite? = null
    var onionAfter: Sprite? = null
    var selection: Box? = null
    /** Pixels lifted by a selection move, drawn at [floatX], [floatY] */
    var floating: Array<CharArray>? = null
    var floatX = 0
    var floatY = 0
    var gridMode = 0 // 0 auto, 1 always, 2 never
    /** While playing: the frame to show instead of [sprite] */
    var playing: Sprite? = null
    /** Solo: only this layer shows (while its eye is held) */
    var solo: Int? = null

    private val margin = 3 // cells of room around the sprite to draw into
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f

    private val fill = Paint()
    private val line = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 1f }
    private val dash = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
        pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
    }
    private val rect = RectF()

    /** Pixel size and the sprite's top-left on screen */
    private fun cell(s: Sprite): Float {
        val fitW = width / (s.width + 2f * margin)
        val fitH = height / (s.height + 2f * margin)
        return minOf(fitW, fitH) * zoom
    }

    private fun origin(s: Sprite, c: Float): Pair<Float, Float> =
        (width - s.width * c) / 2f + panX to (height - s.height * c) / 2f + panY

    fun pixelAt(sx: Float, sy: Float): Pair<Int, Int>? {
        val s = sprite ?: return null
        val c = cell(s)
        val (ox, oy) = origin(s, c)
        return floor((sx - ox) / c).toInt() to floor((sy - oy) / c).toInt()
    }

    /** The sprite grew or trimmed by ([dx], [dy]) at its top-left: the art stays put on screen */
    fun shifted(old: Int, oldH: Int, dx: Int, dy: Int) {
        val s = sprite ?: return
        val cOld = run {
            val fitW = width / (old + 2f * margin)
            val fitH = height / (oldH + 2f * margin)
            minOf(fitW, fitH) * zoom
        }
        val c = cell(s)
        // Keep the pixel under the old top-left where it was: solve for the pan
        val oldLeft = (width - old * cOld) / 2f + panX
        val oldTop = (height - oldH * cOld) / 2f + panY
        val newLeft = oldLeft - dx * c
        val newTop = oldTop - dy * c
        panX = newLeft - (width - s.width * c) / 2f
        panY = newTop - (height - s.height * c) / 2f
        // Fitting changed with the size: zoom stays relative to the fit, so only keep the pan in reach
        clampPan()
        invalidate()
    }

    fun resetView() {
        zoom = 1f; panX = 0f; panY = 0f
        invalidate()
    }

    private fun clampPan() {
        val s = sprite ?: return
        val c = cell(s)
        val maxX = maxOf(width.toFloat(), s.width * c) / 2f
        val maxY = maxOf(height.toFloat(), s.height * c) / 2f
        panX = panX.coerceIn(-maxX, maxX)
        panY = panY.coerceIn(-maxY, maxY)
    }

    override fun onDraw(canvas: Canvas) {
        val shown = playing ?: sprite ?: return
        val t = theme()
        val c = cell(shown)
        val (ox, oy) = origin(shown, c)
        val density = resources.displayMetrics.density
        // Check pattern behind clear pixels (two greys either side of the LCD's off colour)
        val light = ColorUtils.blendARGB(t.off, Color.WHITE, 0.25f)
        val dark = ColorUtils.blendARGB(t.off, Color.BLACK, 0.12f)
        val check = maxOf(c / 2f, 4f * density)
        val left = maxOf(0f, ox)
        val top = maxOf(0f, oy)
        val right = minOf(width.toFloat(), ox + shown.width * c)
        val bottom = minOf(height.toFloat(), oy + shown.height * c)
        canvas.save()
        canvas.clipRect(left, top, right, bottom)
        var yy = top
        var row = 0
        while (yy < bottom) {
            var xx = left
            var col = row % 2
            while (xx < right) {
                fill.color = if (col % 2 == 0) light else dark
                canvas.drawRect(xx, yy, xx + check, yy + check, fill)
                xx += check; col++
            }
            yy += check; row++
        }
        canvas.restore()

        fun drawSprite(s: Sprite, alpha: Int, onlyLayer: Int? = null) {
            for ((i, layer) in s.layers.withIndex()) {
                if (onlyLayer != null && i != onlyLayer) continue
                if (onlyLayer == null && !layer.visible) continue
                val faded = playing == null && onlyLayer == null && s === sprite && s.layers.size > 1 && i != activeLayer
                for (y in 0 until minOf(s.height, layer.rows.size)) for (x in 0 until minOf(s.width, layer.rows[y].size)) {
                    val p = layer.rows[y][x]
                    if (p == TamaEditData.CLEAR) continue
                    val color = if (p == TamaEditData.DARK) t.on else t.off
                    fill.color = ColorUtils.setAlphaComponent(color, if (faded) alpha * 3 / 5 else alpha)
                    val px = ox + x * c
                    val py = oy + y * c
                    canvas.drawRect(px, py, px + c, py + c, fill)
                }
            }
        }

        if (playing == null) {
            onionBefore?.let { drawSprite(it, 70) }
            onionAfter?.let { drawSprite(it, 45) }
        }
        drawSprite(shown, 255, onlyLayer = if (playing == null) solo else null)

        floating?.let { pixels ->
            for (y in pixels.indices) for (x in pixels[y].indices) {
                val p = pixels[y][x]
                if (p == TamaEditData.CLEAR) continue
                fill.color = if (p == TamaEditData.DARK) t.on else t.off
                val px = ox + (floatX + x) * c
                val py = oy + (floatY + y) * c
                canvas.drawRect(px, py, px + c, py + c, fill)
            }
        }

        // Grid lines when pixels are big enough (Auto), or always
        val showGrid = gridMode == 1 || (gridMode == 0 && c >= 9 * density)
        if (showGrid && playing == null) {
            line.color = ColorUtils.setAlphaComponent(t.on, 40)
            for (x in 0..shown.width) canvas.drawLine(ox + x * c, oy, ox + x * c, oy + shown.height * c, line)
            for (y in 0..shown.height) canvas.drawLine(ox, oy + y * c, ox + shown.width * c, oy + y * c, line)
        }
        // The sprite's edge
        line.color = ColorUtils.setAlphaComponent(t.on, 110)
        canvas.drawRect(ox, oy, ox + shown.width * c, oy + shown.height * c, line)

        if (playing != null) return
        // Anchors: small coloured markers
        val s = sprite ?: return
        for ((name, color) in ANCHOR_COLORS) {
            val p = s.anchors[name] ?: continue
            fill.color = color
            val cx = ox + (p[0] + 0.5f) * c
            val cy = oy + (p[1] + 0.5f) * c
            val r = maxOf(c * 0.28f, 3f * density)
            canvas.drawRect(cx - r, cy - r, cx + r, cy + r, fill)
        }
        selection?.let { b ->
            dash.color = ColorUtils.blendARGB(t.on, Color.RED, 0.5f)
            rect.set(ox + b.x * c, oy + b.y * c, ox + (b.x + b.w) * c, oy + (b.y + b.h) * c)
            canvas.drawRect(rect, dash)
        }
    }

    // ---------------------------------------------------------------- touch

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val holdMs = ViewConfiguration.getLongPressTimeout().toLong()
    private var stroking = false
    private var pinching = false
    private var lastSpan = 0f
    private var lastMidX = 0f
    private var lastMidY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var moved = false
    private val holdCheck = Runnable {
        if (stroking && !moved) {
            val p = pixelAt(downX, downY) ?: return@Runnable
            stroking = false
            listener?.strokeCancel()
            listener?.hold(p.first, p.second)
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (playing != null) { listener?.tapWhilePlaying(); return true }
                downX = e.x; downY = e.y; downAt = SystemClock.uptimeMillis(); moved = false
                pixelAt(e.x, e.y)?.let { stroking = true; listener?.strokeStart(it.first, it.second) }
                postDelayed(holdCheck, holdMs)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                removeCallbacks(holdCheck)
                if (stroking) { stroking = false; listener?.strokeCancel() }
                if (e.pointerCount >= 2) {
                    pinching = true
                    lastSpan = span(e); lastMidX = midX(e); lastMidY = midY(e)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (pinching && e.pointerCount >= 2) {
                    val sp = span(e)
                    if (lastSpan > 0 && sp > 0) {
                        val factor = sp / lastSpan
                        val old = zoom
                        zoom = (zoom * factor).coerceIn(0.5f, 12f)
                        // Zoom about the fingers' middle
                        val mx = midX(e) - width / 2f
                        val my = midY(e) - height / 2f
                        val k = zoom / old
                        panX = mx - (mx - panX) * k
                        panY = my - (my - panY) * k
                    }
                    panX += midX(e) - lastMidX
                    panY += midY(e) - lastMidY
                    lastSpan = sp; lastMidX = midX(e); lastMidY = midY(e)
                    clampPan()
                    invalidate()
                } else if (stroking) {
                    if (!moved && hypot(e.x - downX, e.y - downY) > slop) { moved = true; removeCallbacks(holdCheck) }
                    if (moved) for (h in 0 until e.historySize) pixelAt(e.getHistoricalX(h), e.getHistoricalY(h))?.let { listener?.strokeMove(it.first, it.second) }
                    if (moved) pixelAt(e.x, e.y)?.let { listener?.strokeMove(it.first, it.second) }
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(holdCheck)
                if (stroking) { stroking = false; listener?.strokeEnd() }
                pinching = false
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(holdCheck)
                if (stroking) { stroking = false; listener?.strokeCancel() }
                pinching = false
            }
            MotionEvent.ACTION_POINTER_UP -> if (e.pointerCount <= 2) lastSpan = 0f
        }
        return true
    }

    private fun span(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
    private fun midX(e: MotionEvent) = (e.getX(0) + e.getX(1)) / 2f
    private fun midY(e: MotionEvent) = (e.getY(0) + e.getY(1)) / 2f

    companion object {
        val ANCHOR_COLORS = listOf("feet" to 0xFFE53935.toInt(), "head" to 0xFF1E88E5.toInt(), "hand" to 0xFFFDD835.toInt())
    }
}

/** A sprite drawn 1:1 at the pet's real size on the Play screen, looping its animation (the editor's inset) */
internal class TamaRealSizeInset(context: Context, private val theme: () -> TamaTheme) : View(context) {
    var frames: List<Pair<Sprite, Int>> = emptyList()
        set(value) { field = value; requestLayout(); invalidate() }
    private val fill = Paint()
    private val started = SystemClock.uptimeMillis()
    /** Screen pixels per game pixel, as Play shows the pet on a phone */
    var scale = 2f * resources.displayMetrics.density

    /** The frame shown now, and how long until the next one (ms) */
    private fun current(): Pair<Sprite, Int>? {
        if (frames.isEmpty()) return null
        val total = frames.sumOf { it.second }.coerceAtLeast(1)
        var ms = ((SystemClock.uptimeMillis() - started) % total).toInt()
        for ((s, d) in frames) { if (ms < d) return s to (d - ms); ms -= d }
        return frames.first().first to frames.first().second
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = frames.maxOfOrNull { it.first.width } ?: 1
        val h = frames.maxOfOrNull { it.first.height } ?: 1
        val pad = (4 * resources.displayMetrics.density).toInt()
        setMeasuredDimension((w * scale).toInt() + pad * 2, (h * scale).toInt() + pad * 2)
    }

    override fun onDraw(canvas: Canvas) {
        val (s, left) = current() ?: return
        val t = theme()
        fill.color = t.off
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
        val flat = s.flat()
        val ox = (width - s.width * scale) / 2f
        val oy = (height - s.height * scale) / 2f
        for (y in 0 until s.height) for (x in 0 until s.width) {
            if (flat[y][x] != TamaEditData.DARK) continue
            fill.color = t.on
            canvas.drawRect(ox + x * scale, oy + y * scale, ox + (x + 1) * scale, oy + (y + 1) * scale, fill)
        }
        // Drawn again only when the frame changes
        if (frames.size > 1) postInvalidateDelayed(left.toLong().coerceAtLeast(16))
    }
}
