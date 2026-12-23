package app.olauncher.ui.t3ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import app.olauncher.t3.AvatarDrawing
import app.olauncher.t3.Portrait
import java.util.WeakHashMap

object AvatarPaint {

    private val cache = WeakHashMap<AvatarDrawing, HashMap<Int, Bitmap>>()
    private val paint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private val box = RectF()

    private fun bitmap(drawing: AvatarDrawing, frame: Int): Bitmap = cache.getOrPut(drawing) { HashMap() }.getOrPut(frame) {
        val rows = drawing.hold.getOrNull(frame)?.rows ?: drawing.rows
        Bitmap.createBitmap(drawing.pixels(rows), AvatarDrawing.SIZE, AvatarDrawing.SIZE, Bitmap.Config.ARGB_8888)
    }

    fun draw(canvas: Canvas, portrait: Portrait, frame: Int, left: Float, top: Float, size: Float) =
        draw(canvas, portrait.drawing, portrait.sign, frame, left, top, size)

    fun draw(canvas: Canvas, drawing: AvatarDrawing, sign: AvatarDrawing?, frame: Int, left: Float, top: Float, size: Float) {
        val whole = (size.toInt() / AvatarDrawing.SIZE * AvatarDrawing.SIZE).toFloat()
        val side = if (whole >= size * 0.85f) whole else size
        val x = (left + (size - side) / 2).toInt().toFloat()
        val y = (top + (size - side) / 2).toInt().toFloat()
        box.set(x, y, x + side, y + side)
        canvas.drawBitmap(bitmap(drawing, frame), null, box, paint)
        if (sign != null) canvas.drawBitmap(bitmap(sign, -1), null, box, paint)
    }
}

class AvatarView(context: android.content.Context, drawing: AvatarDrawing?) : android.view.View(context) {

    var drawing: AvatarDrawing? = drawing
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val shown = drawing ?: return
        val size = minOf(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom).toFloat()
        AvatarPaint.draw(canvas, shown, null, -1, paddingLeft + (width - paddingLeft - paddingRight - size) / 2f,
            paddingTop + (height - paddingTop - paddingBottom - size) / 2f, size)
    }
}
