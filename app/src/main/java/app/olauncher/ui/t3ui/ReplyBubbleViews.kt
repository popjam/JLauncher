package app.olauncher.ui.t3ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import app.olauncher.t3.AvatarDrawing

abstract class ReplyOverlay(context: Context) : View(context) {

    var blank = true
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    final override fun onDraw(canvas: Canvas) {
        if (!blank) paint(canvas)
    }

    protected abstract fun paint(canvas: Canvas)
}

@SuppressLint("ViewConstructor")
class ReplyFaceView(context: Context) : ReplyOverlay(context) {

    var drawing: AvatarDrawing? = null
    var fallback: Bitmap? = null
    var unread = false
    var locked = false
    var faded = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    override fun paint(canvas: Canvas) {
        val size = width.toFloat()
        val dp = resources.displayMetrics.density
        if (faded) canvas.saveLayerAlpha(0f, 0f, size, size, 110)
        paint.style = Paint.Style.FILL
        paint.color = FILL
        canvas.drawCircle(size / 2, size / 2, size / 2 - dp, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp
        paint.color = EDGE
        canvas.drawCircle(size / 2, size / 2, size / 2 - dp, paint)
        val kept = drawing
        if (kept != null) AvatarPaint.draw(canvas, kept, null, -1, size * 0.1f, size * 0.1f, size * 0.8f)
        else fallback?.let {
            box.set(size * 0.2f, size * 0.2f, size * 0.8f, size * 0.8f)
            canvas.drawBitmap(it, null, box, null)
        }
        if (faded) canvas.restore()
        paint.style = Paint.Style.FILL
        if (unread) {
            paint.color = EDGE_DARK
            canvas.drawCircle(size - 8 * dp, 8 * dp, 7 * dp, paint)
            paint.color = DOT
            canvas.drawCircle(size - 8 * dp, 8 * dp, 5 * dp, paint)
        }
        if (locked) {
            paint.color = EDGE_DARK
            canvas.drawCircle(size - 9 * dp, size - 9 * dp, 9 * dp, paint)
            ReplyZoneView.lock(canvas, paint, size - 9 * dp, size - 9 * dp, 5 * dp)
        }
    }

    companion object {
        const val FILL = 0xFF1E1F22.toInt()
        const val EDGE = 0xFF77787C.toInt()
        const val EDGE_DARK = 0xFF000000.toInt()
        const val DOT = 0xFFFF9F1A.toInt()
    }
}

@SuppressLint("ViewConstructor")
class ReplyZoneView(context: Context, private val lock: Boolean) : View(context) {

    var reached = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val size = width.toFloat()
        val dp = resources.displayMetrics.density
        paint.style = Paint.Style.FILL
        paint.color = if (reached) ReplyFaceView.DOT else ReplyFaceView.FILL
        canvas.drawCircle(size / 2, size / 2, size / 2 - dp, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * dp
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(size / 2, size / 2, size / 2 - dp, paint)
        if (lock) lock(canvas, paint, size / 2, size / 2, size * 0.2f)
        else {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3 * dp
            val r = size * 0.17f
            canvas.drawLine(size / 2 - r, size / 2 - r, size / 2 + r, size / 2 + r, paint)
            canvas.drawLine(size / 2 - r, size / 2 + r, size / 2 + r, size / 2 - r, paint)
        }
    }

    companion object {
        fun lock(canvas: Canvas, paint: Paint, x: Float, y: Float, half: Float) {
            paint.color = 0xFFFFFFFF.toInt()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = half * 0.35f
            val shackle = Path().apply {
                moveTo(x - half * 0.55f, y)
                lineTo(x - half * 0.55f, y - half * 0.45f)
                arcTo(RectF(x - half * 0.55f, y - half, x + half * 0.55f, y + half * 0.1f), 180f, 180f)
                lineTo(x + half * 0.55f, y)
            }
            canvas.drawPath(shackle, paint)
            paint.style = Paint.Style.FILL
            canvas.drawRect(x - half, y - half * 0.1f, x + half, y + half, paint)
        }
    }
}

@SuppressLint("ViewConstructor")
class ReplyWordsView(context: Context, private val bitmap: Bitmap, private val cell: Int, words: String) : ReplyOverlay(context) {

    private val paint = Paint().apply { isFilterBitmap = false }
    private val into = Rect()

    init {
        contentDescription = words
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(bitmap.width * cell, bitmap.height * cell)

    override fun paint(canvas: Canvas) {
        into.set(0, 0, bitmap.width * cell, bitmap.height * cell)
        canvas.drawBitmap(bitmap, null, into, paint)
    }
}
