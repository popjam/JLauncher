package app.olauncher.ui.t3ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import app.olauncher.t3.AssistantFace
import app.olauncher.t3.Portrait

object AssistantFaceDraw {

    fun draw(canvas: Canvas, face: AssistantFace, left: Float, top: Float, size: Float, ink: Int? = null, paint: Paint = Paint()) {
        val cell = size / AssistantFace.SIZE
        for (r in 0 until AssistantFace.SIZE) for (c in 0 until AssistantFace.SIZE) {
            val color = face.colorAt(r, c) ?: continue
            paint.color = if (ink != null && color == android.graphics.Color.WHITE) ink else color
            canvas.drawRect(left + c * cell, top + r * cell, left + (c + 1) * cell, top + (r + 1) * cell, paint)
        }
    }

    fun drawLook(canvas: Canvas, face: AssistantFace, motion: FaceMotion, left: Float, top: Float, size: Float, ink: Int?, paint: Paint) {
        val look = motion.look
        val frame = motion.frame()
        draw(canvas, if (look != null && !look.over && frame != null) frame else face, left, top, size, ink, paint)
        if (look != null && look.over && frame != null) draw(canvas, frame, left, top, size, null, paint)
    }

    fun bitmap(face: AssistantFace, size: Int, background: Int? = null, inset: Float = 0.12f): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (background != null) canvas.drawCircle(size / 2f, size / 2f, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = background })
        val pad = size * inset
        draw(canvas, face, pad, pad, size - 2 * pad)
        return bitmap
    }

    fun mono(face: AssistantFace, size: Int, color: Int = android.graphics.Color.WHITE): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cell = size * 0.84f / AssistantFace.SIZE
        val pad = size * 0.08f
        val paint = Paint().apply { this.color = color }
        val shown = face.mono()
        for (r in 0 until AssistantFace.SIZE) for (c in 0 until AssistantFace.SIZE) {
            if (shown[r][c] == '.') continue
            canvas.drawRect(pad + c * cell, pad + r * cell, pad + (c + 1) * cell, pad + (r + 1) * cell, paint)
        }
        return bitmap
    }
}

class AssistantFaceView(context: Context, surface: String) : View(context) {

    var face: AssistantFace = AssistantFace.DEFAULT
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var ink: Int? = null
        set(value) {
            field = value
            invalidate()
        }

    val motion = FaceMotion(this, surface)
    val moving = AvatarMotion(this)

    var portrait: Portrait? = null
        set(value) {
            moving.set(value)
            if (field == value) return
            field = value
            invalidate()
        }

    private val paint = Paint()

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        val shown = portrait
        if (shown == null) AssistantFaceDraw.drawLook(canvas, face, motion, (width - size) / 2f, (height - size) / 2f, size, ink, paint)
        else AvatarPaint.draw(canvas, shown, moving.frame, (width - size) / 2f, (height - size) / 2f, size)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        motion.schedule()
    }

    override fun onDetachedFromWindow() {
        motion.stop()
        moving.stop()
        super.onDetachedFromWindow()
    }
}
