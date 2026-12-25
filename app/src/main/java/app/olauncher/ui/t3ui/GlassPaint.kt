package app.olauncher.ui.t3ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import app.olauncher.helper.Glass
import kotlin.math.ceil

class GlassPaint {

    private val back by lazy { shader(Glass.backPixels(), Glass.BACK_SIZE) }
    private var front: BitmapShader? = null
    private var frontSize = 0
    private var frontRadius = 0f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()

    fun behind(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        if (radius <= 0f) return
        circle(canvas, back, Glass.BACK_SIZE, Glass.backCell(radius), cx, cy, radius)
    }

    fun over(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        if (radius <= 0f) return
        val shown = front?.takeIf { frontRadius == radius } ?: run {
            frontRadius = radius
            frontSize = ceil(radius * 2).toInt() + 2
            shader(Glass.frontPixels(frontSize, radius), frontSize).also { front = it }
        }
        circle(canvas, shown, frontSize, 1f, cx, cy, radius)
    }

    private fun circle(canvas: Canvas, shader: BitmapShader, size: Int, cell: Float, cx: Float, cy: Float, radius: Float) {
        matrix.setScale(cell, cell)
        matrix.postTranslate(cx - size * cell / 2, cy - size * cell / 2)
        shader.setLocalMatrix(matrix)
        fill.shader = shader
        canvas.drawCircle(cx, cy, radius, fill)
    }

    private fun shader(pixels: IntArray, size: Int) =
        BitmapShader(Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}
