package app.olauncher.ui.t3ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import app.olauncher.t3.AssistantFace
import app.olauncher.t3.AssistantLook
import app.olauncher.t3.CellChange
import app.olauncher.t3.Portrait

class AssistantDrawingView(context: Context, private val ink: Int, on: View? = null) : View(context) {

    private val host = on ?: this
    private var changing: Pair<Portrait, Portrait>? = null
    private var changeStep = 0
    private var changeCells: Bitmap? = null

    private var face: AssistantFace = AssistantFace.DEFAULT
    private var unread = 0
    private var badge = "dot"
    private val paint = Paint()
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.BLACK
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    val motion = FaceMotion(on ?: this, "home")
    val moving = AvatarMotion(on ?: this)
    private var portrait: Portrait? = null
    var underBadge: ((Canvas) -> Unit)? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        motion.schedule()
        moving.refresh()
    }

    override fun onDetachedFromWindow() {
        motion.stop()
        moving.stop()
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        moving.refresh()
    }

    fun show(face: AssistantFace, unread: Int, badge: String, look: AssistantLook?, portrait: Portrait?) {
        motion.look = if (portrait == null) look else null
        moving.set(portrait)
        if (this.face == face && this.unread == unread && this.badge == badge && this.portrait == portrait) return
        val before = this.portrait
        this.portrait = portrait
        if (before != null && portrait != null && portrait.changesFrom(before) && moving.running && ValueAnimator.areAnimatorsEnabled()) change(before, portrait) else endChange()
        this.face = face
        this.unread = unread
        this.badge = badge
        invalidate()
    }

    private val nextStep = Runnable {
        changeStep++
        step()
    }

    private fun change(from: Portrait, to: Portrait) {
        endChange()
        changing = from to to
        changeStep = 0
        step()
    }

    private fun step() {
        val (from, to) = changing ?: return
        if (changeStep >= CellChange.STEPS) endChange() else {
            changeCells = AvatarPaint.change(from, to, changeStep)
            host.postDelayed(nextStep, CellChange.STEP_MS)
        }
        host.invalidate()
    }

    private fun endChange() {
        host.removeCallbacks(nextStep)
        changing = null
        changeCells = null
    }

    override fun onDraw(canvas: Canvas) {
        val cell = minOf(width, height) / AssistantFace.SIZE
        val side = cell * AssistantFace.SIZE
        val left = (width - side) / 2
        val top = (height - side) / 2
        val shown = portrait
        val cells = changeCells
        if (shown == null) AssistantFaceDraw.drawLook(canvas, face, motion, left.toFloat(), top.toFloat(), side.toFloat(), ink, paint)
        else if (cells != null) AvatarPaint.draw(canvas, cells, 0f, 0f, minOf(width, height).toFloat())
        else AvatarPaint.draw(canvas, shown, moving.frame, 0f, 0f, minOf(width, height).toFloat())
        underBadge?.invoke(canvas)
        if (unread <= 0 || badge == "off") return
        val right = (left + side).toFloat()
        var below = top.toFloat()
        val edge = cell / 2f
        if (badge != "number") {
            badgeBox(canvas, right - 2 * cell, below, right, below + 2 * cell, edge)
            below += 2 * cell + cell / 2
        }
        if (badge == "dot") return
        val text = if (unread > 9) "9+" else unread.toString()
        words.textSize = maxOf(cell * 3f, TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 11f, resources.displayMetrics))
        val high = words.textSize * 1.1f
        val wide = maxOf(high, words.measureText(text) + words.textSize * 0.4f)
        badgeBox(canvas, right - wide, below, right, below + high, edge)
        canvas.drawText(text, right - wide / 2, below + high / 2 - (words.ascent() + words.descent()) / 2, words)
    }

    private fun badgeBox(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, edge: Float) {
        paint.color = android.graphics.Color.BLACK
        canvas.drawRect(left - edge, top - edge, right + edge, bottom + edge, paint)
        paint.color = AMBER
        canvas.drawRect(left, top, right, bottom, paint)
    }

    private companion object {
        const val AMBER = 0xFFFFB300.toInt()
    }
}
