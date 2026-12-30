package app.olauncher.ui.t3ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.t3.AssistantHeader
import app.olauncher.t3.AssistantStyle
import app.olauncher.t3.T3AssistantLooks
import app.olauncher.t3.T3AssistantStyles
import kotlin.math.roundToInt

class AssistantDots(context: Context, private val color: Int, private val ms: Int) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0

    var running = false
        set(value) {
            field = value
            schedule()
        }

    private val tick = Runnable {
        phase = (phase + 1) % 3
        invalidate()
        schedule()
    }

    private fun schedule() {
        removeCallbacks(tick)
        if (running && isAttachedToWindow && animationsOn(this)) postDelayed(tick, ms.toLong())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(36.dpToPx(), 18.dpToPx())

    override fun onDraw(canvas: Canvas) {
        val radius = height / 2f
        val dot = 4.dpToPx().toFloat()
        for (i in 0..2) {
            paint.color = color
            paint.alpha = ALPHA[(i - phase + 3) % 3]
            canvas.drawCircle(dot + i * (width - 2 * dot) / 2f, radius, dot, paint)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        schedule()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    private companion object {
        val ALPHA = intArrayOf(240, 170, 100)
    }
}

object AssistantHeaderViews {

    fun build(context: Context, style: AssistantStyle, face: AssistantFaceView, name: String, page: Int, header: AssistantHeader, glass: Int? = null): View {
        val scale = if (header == AssistantHeader.HALF) 0.5f else 1f
        val avatar = style.avatar
        val label = style.label
        (face.parent as? ViewGroup)?.removeView(face)
        val size = (avatar.size * scale).roundToInt()
        val inner = (avatar.face * scale).roundToInt()
        val bubble = if (!avatar.shown) null else FrameLayout(context).apply {
            if (glass != null && (avatar.shape == "none" || avatar.fill == null)) background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(glass)
            }
            else if (avatar.shape != "none" && avatar.fill != null) background = GradientDrawable().apply {
                if (avatar.shape == "circle") shape = GradientDrawable.OVAL else cornerRadius = (size * 0.18f).roundToInt().dpToPx().toFloat()
                setColor(avatar.fill)
            }
            addView(face, FrameLayout.LayoutParams(inner.dpToPx(), inner.dpToPx(), Gravity.CENTER))
        }
        face.ink = T3AssistantStyles.readable(if (avatar.shape != "none") avatar.fill ?: page else page)
        val shownLabel = label.shown && T3AssistantLooks.showsLabel(header, avatar.shown, label.place)
        val room = context.resources.configuration.screenWidthDp - 32 - (if (label.place == "beside" && bubble != null) size + 10 else 0)
        val tag = if (!shownLabel) null else TextView(context, null, 0, R.style.TextSmall).apply {
            text = name
            textSize = label.size.toFloat()
            setTextColor(T3AssistantStyles.textOn(label.text, label.fill, page))
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = minOf(220, room).dpToPx()
            gravity = Gravity.CENTER
            val edge = label.place == "edge" && bubble != null
            background = GradientDrawable().apply {
                cornerRadius = label.corner.dpToPx().toFloat()
                setColor(label.fill ?: glass ?: if (edge) page else 0)
                if (edge && glass == null) setStroke(3.dpToPx(), page)
            }
            val h = if (label.fill != null || edge || glass != null) 15.dpToPx() else 0
            setPadding(h, 4.dpToPx(), h, 4.dpToPx())
        }
        val beside = label.place == "beside"
        val group = LinearLayout(context).apply {
            orientation = if (beside) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = if (beside) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
            clipChildren = false
        }
        val bubbleParams = LinearLayout.LayoutParams(size.dpToPx(), size.dpToPx())
        val tagParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        if (tag != null && bubble != null) when (label.place) {
            "edge" -> {
                tag.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                tagParams.topMargin = -T3AssistantLooks.labelOverlap(tag.measuredHeight, size.dpToPx(), inner.dpToPx())
            }
            "below" -> tagParams.topMargin = 4.dpToPx()
            else -> if (avatar.place == "right") tagParams.marginEnd = 10.dpToPx() else tagParams.marginStart = 10.dpToPx()
        }
        val tagFirst = beside && avatar.place == "right"
        if (tagFirst && tag != null) group.addView(tag, tagParams)
        if (bubble != null) group.addView(bubble, bubbleParams)
        if (!tagFirst && tag != null) group.addView(tag, tagParams)
        return FrameLayout(context).apply {
            setPadding(16.dpToPx(), 0, 16.dpToPx(), 0)
            clipChildren = false
            addView(group, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, when (avatar.place) {
                "left" -> Gravity.START
                "right" -> Gravity.END
                else -> Gravity.CENTER_HORIZONTAL
            }))
        }
    }
}
