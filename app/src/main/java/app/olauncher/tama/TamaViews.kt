package app.olauncher.tama

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.util.SparseIntArray
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

/**
 * The game's LCD: the core's 1-bit frame in the theme's colours, scaled to fill the width with no
 * filtering (sharp pixels). With a theme that shows its [TamaTheme.edge], a margin of the screen's
 * background colour frames it.
 */
class TamaScreenView(context: Context) : View(context) {
    private val w = TamaNative.width()
    private val h = TamaNative.height()
    private val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    private val pixels = IntArray(w * h)
    private var bits: ByteArray? = null
    private val paint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()
    private val density = resources.displayMetrics.density

    var theme: TamaTheme = TamaTheme.DEFAULT
        set(value) {
            field = value
            bits?.let { show(it) }
            requestLayout()
            invalidate()
        }

    /** The edge round the pixels, when the theme shows one */
    private val edge get() = if (theme.edge) 6 * density else 0f

    /** Shows a new frame (packed bits, as [TamaNative.render] writes them) */
    fun show(frameBits: ByteArray) {
        bits = frameBits
        theme.colors(frameBits, w, h, pixels)
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val inner = width - 2 * edge
        setMeasuredDimension(width, (inner * h / w + 2 * edge).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        if (theme.edge) {
            frame.color = theme.off
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 8 * density, 8 * density, frame)
        }
        if (bits == null) return
        val e = edge
        dst.set(e, e, width - e, height - e)
        canvas.drawBitmap(bitmap, null, dst, paint)
    }
}

/**
 * A B C D: one view taking every finger on it. A finger presses the button it comes down on and holds it
 * until it lifts, whatever else is down (chords: A+D, A+B, A+C, Rock Star's, Manhole's). Drawn as rings
 * that fill while held. [onButtons] hears the buttons down (bit n: button n) whenever they change, with the
 * ones newly pressed.
 */
class TamaButtonsView(context: Context) : View(context) {
    companion object {
        const val COUNT = 4
        private val LABELS = arrayOf("A", "B", "C", "D")
    }

    var onButtons: ((down: Int, pressed: Int) -> Unit)? = null

    var theme: TamaTheme = TamaTheme.DEFAULT
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val pointers = SparseIntArray() // pointer id -> button
    private var down = 0
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val exclusion = Rect()

    /** Lets go of every button without acting (the page stopped, the drawer opened) */
    fun clear() {
        pointers.clear()
        if (down != 0) {
            down = 0
            invalidate()
        }
    }

    private fun slot(x: Float) = (x / (width.toFloat() / COUNT)).toInt().coerceIn(0, COUNT - 1)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val index = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // The buttons keep their fingers: no pull, scroll or back gesture takes them
                parent?.requestDisallowInterceptTouchEvent(true)
                pointers.put(event.getPointerId(index), slot(event.getX(index)))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> pointers.delete(event.getPointerId(index))
            MotionEvent.ACTION_CANCEL -> pointers.clear()
            else -> return true
        }
        var now = 0
        for (i in 0 until pointers.size()) now = now or (1 shl pointers.valueAt(i))
        if (now != down) {
            val pressed = now and down.inv()
            down = now
            invalidate()
            onButtons?.invoke(now, pressed)
        }
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val ringSize = maxOf(64 * density, min(width / COUNT - 12 * density, 84 * density))
        setMeasuredDimension(width, (ringSize + 16 * density).toInt())
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // Android's back gesture doesn't start over the buttons
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            exclusion.set(0, 0, width, height)
            systemGestureExclusionRects = listOf(exclusion)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val cell = width.toFloat() / COUNT
        val radius = min(cell - 12 * density, height - 16 * density) / 2
        val stroke = 3 * density
        val cy = height / 2f
        label.textSize = radius * 0.6f
        for (b in 0 until COUNT) {
            val cx = cell * b + cell / 2
            val held = down and (1 shl b) != 0
            // Paper's and Sharp's rings take the screen's light colour with thin dark edges, so they show on any page
            val body = if (theme.ringOutlined) theme.off else theme.ring
            val outer = radius + stroke / 2
            if (held) {
                ring.style = Paint.Style.FILL
                ring.color = body
                canvas.drawCircle(cx, cy, outer, ring)
            } else {
                ring.style = Paint.Style.STROKE
                ring.strokeWidth = stroke
                ring.color = body
                canvas.drawCircle(cx, cy, radius, ring)
            }
            if (theme.ringOutlined) {
                ring.style = Paint.Style.STROKE
                ring.strokeWidth = density
                ring.color = theme.ring
                canvas.drawCircle(cx, cy, outer, ring)
                if (!held) canvas.drawCircle(cx, cy, radius - stroke / 2, ring)
            }
            label.color = if (!held) body
                else if (androidx.core.graphics.ColorUtils.calculateLuminance(body) > 0.45) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            canvas.drawText(LABELS[b], cx, cy - (label.descent() + label.ascent()) / 2, label)
        }
    }
}
