package app.olauncher.ui.t3ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import app.olauncher.t3.AvatarDrawing
import app.olauncher.t3.CellChange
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

    fun change(from: Portrait, to: Portrait, step: Int): Bitmap =
        Bitmap.createBitmap(CellChange.pixels(from.pixels, to.pixels, step), AvatarDrawing.SIZE, AvatarDrawing.SIZE, Bitmap.Config.ARGB_8888)

    fun figure(portrait: Portrait, frame: Int): IntArray {
        val drawing = portrait.drawing
        val out = drawing.pixels(drawing.hold.getOrNull(frame)?.rows ?: drawing.rows)
        val sign = portrait.sign ?: return out
        sign.pixels(sign.rows).forEachIndexed { i, color -> if (color != 0) out[i] = color }
        return out
    }

    fun draw(canvas: Canvas, portrait: Portrait, frame: Int, left: Float, top: Float, size: Float) =
        draw(canvas, portrait.drawing, portrait.sign, frame, left, top, size)

    fun draw(canvas: Canvas, drawing: AvatarDrawing, sign: AvatarDrawing?, frame: Int, left: Float, top: Float, size: Float) {
        draw(canvas, bitmap(drawing, frame), left, top, size)
        if (sign != null) canvas.drawBitmap(bitmap(sign, -1), null, box, paint)
    }

    fun place(left: Float, top: Float, size: Float, into: RectF) {
        val whole = (size.toInt() / AvatarDrawing.SIZE * AvatarDrawing.SIZE).toFloat()
        val side = if (whole >= size * 0.85f) whole else size
        val x = (left + (size - side) / 2).toInt().toFloat()
        val y = (top + (size - side) / 2).toInt().toFloat()
        into.set(x, y, x + side, y + side)
    }

    fun draw(canvas: Canvas, cells: Bitmap, left: Float, top: Float, size: Float) {
        place(left, top, size, box)
        canvas.drawBitmap(cells, null, box, paint)
    }
}
