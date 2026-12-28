package app.olauncher.ui.t3ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.t3.T3Media
import app.olauncher.t3.T3Sound
import app.olauncher.t3.T3Sound.Phase
import app.olauncher.ui.StatIcons
import app.olauncher.ui.Style

@SuppressLint("ViewConstructor")
class SoundRow(context: Context, rc: ReplyMediaContext, private val sound: T3Media, private val accent: Int, private val ink: Int) : LinearLayout(context) {

    private val key = "${rc.turnId}/${sound.source}"
    private val title = T3Sound.title(sound.name)
    private val faint = ColorUtils.setAlphaComponent(ink, 170)
    private var phase: Phase? = null

    private val button = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setStroke(2.dpToPx(), accent)
        }
    }
    private val time = small(faint).apply {
        fontFeatureSettings = "tnum"
        gravity = Gravity.END
    }
    private val failed = small(faint).apply { text = context.getString(R.string.t3m_cant_load) }
    private val bar = Bar(context)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = 52.dpToPx()
        isClickable = true
        isFocusable = true
        addView(button, LayoutParams(36.dpToPx(), 36.dpToPx()).apply { marginEnd = 10.dpToPx() })
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = title
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                setShadowLayer(0f, 0f, 0f, 0)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(bar, LayoutParams(0, 3.dpToPx(), 1f).apply { marginEnd = 8.dpToPx() })
                addView(failed, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(time)
            }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        setOnClickListener { T3Sound.toggle(context, key, rc.ref(sound)) }
        setOnLongClickListener { v -> ReplyMediaViews.hold(v, rc, sound); true }
        show()
    }

    private val onSound: () -> Unit = { show() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        T3Sound.watch(key, onSound)
        show()
    }

    override fun onDetachedFromWindow() {
        T3Sound.unwatch(onSound)
        super.onDetachedFromWindow()
    }

    private fun small(color: Int) = TextView(context, null, 0, R.style.TextSmall).apply {
        textSize = Style.TEXT_SMALL
        setTextColor(color)
        setShadowLayer(0f, 0f, 0f, 0)
        isSingleLine = true
    }

    private fun show() {
        val now = T3Sound.of(key)
        val length = T3Sound.length(sound.durationMs ?: now.lengthMs)
        val said = when (now.phase) {
            Phase.LOADING -> "…"
            Phase.PLAYING, Phase.PAUSED -> listOf(T3Sound.clock(now.atMs / 1000), length).filter { it.isNotEmpty() }.joinToString(" / ")
            Phase.FAILED -> ""
            Phase.IDLE -> length
        }
        if (time.text.toString() != said) time.text = said
        bar.part = if (now.lengthMs > 0) now.atMs.toFloat() / now.lengthMs else 0f
        if (phase == now.phase) return
        phase = now.phase
        val playing = now.phase == Phase.PLAYING
        button.setImageDrawable(StatIcons.drawable(if (playing) StatIcons.PAUSE else ReplyMediaIcons.PLAY, accent, 18.dpToPx(), liftDark = false))
        button.alpha = if (now.phase == Phase.LOADING) 0.5f else 1f
        bar.visibility = if (now.phase == Phase.FAILED) View.GONE else View.VISIBLE
        failed.visibility = if (now.phase == Phase.FAILED) View.VISIBLE else View.GONE
        contentDescription = context.getString(if (playing) R.string.t3m_pause else R.string.t3m_play, title)
    }

    private inner class Bar(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var part = 0f
            set(value) {
                val next = value.coerceIn(0f, 1f)
                if (next == field) return
                field = next
                invalidate()
            }

        override fun onDraw(canvas: Canvas) {
            val r = height / 2f
            paint.color = ColorUtils.setAlphaComponent(ink, 60)
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
            if (part <= 0f) return
            paint.color = accent
            canvas.drawRoundRect(0f, 0f, maxOf(width * part, height.toFloat()), height.toFloat(), r, r, paint)
        }
    }
}
