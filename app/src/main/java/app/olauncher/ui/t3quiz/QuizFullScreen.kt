package app.olauncher.ui.t3quiz

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.ui.PullDismissLayout
import app.olauncher.ui.Style
import app.olauncher.ui.t3ui.MarkdownView

/**
 * The quiz's full-screen views, laid over the pages: the whole question (Markdown, hold to select its text) and a mockup with
 * pinch zoom. Both close with a pull down (as every page's back) or Back ([onClose] runs either way).
 */
internal object QuizFullScreen {

    /** The whole of [markdown] under a small [header] line, selectable, scrolling when long */
    fun text(context: Context, header: String, markdown: String, onClose: () -> Unit): PullDismissLayout {
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18.dpToPx(), 22.dpToPx(), 18.dpToPx(), 32.dpToPx())
        }
        if (header.isNotBlank()) column.addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = header
            textSize = Style.TEXT_SMALL
            setTextColor(ink)
            alpha = 0.6f
            setPadding(0, 0, 0, 8.dpToPx())
        })
        column.addView(MarkdownView(context).apply {
            this.ink = ink
            accent = QuizStyle.AMBER
            textSizeSp = Style.TEXT_BODY + 4
            selectable = true
            setMarkdown(markdown)
        })
        val scroll = ScrollView(context).apply {
            overScrollMode = ScrollView.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(column)
        }
        return frame(context, onClose).apply {
            addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            // Clear of the status bar and the navigation bar (the page under it may have used the insets already)
            ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                column.setPadding(18.dpToPx() + bars.left, 22.dpToPx() + bars.top, 18.dpToPx() + bars.right, 32.dpToPx() + bars.bottom)
                insets
            }
            doOnAttach { ViewCompat.requestApplyInsets(it) }
        }
    }

    /** [bitmap] whole on a dark page; pinch or double-tap to zoom, drag to move about when zoomed */
    fun picture(context: Context, bitmap: Bitmap, onClose: () -> Unit): PullDismissLayout =
        frame(context, onClose).apply {
            setBackgroundColor(0xFF000000.toInt())
            addView(ZoomImageView(context).apply { setImageBitmap(bitmap) },
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }

    private fun frame(context: Context, onClose: () -> Unit) = PullDismissLayout(context).apply {
        // Opaque: the page under it doesn't show through
        setBackgroundColor(context.getColorFromAttr(R.attr.primaryInverseColor))
        isClickable = true
        isFocusable = true
        onDismiss = onClose
    }
}

/**
 * A picture fitted whole into the view, zoomed with two fingers (or a double tap) up to [MAX_ZOOM] and moved about with one.
 * While zoomed, drags move the picture; the pull that closes the page works when it isn't zoomed.
 */
internal class ZoomImageView(context: Context) : ImageView(context) {

    private val m = Matrix()
    private var fit = 1f
    private var zoom = 1f

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoomBy(d.scaleFactor, d.focusX, d.focusY)
            return true
        }
    })

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (zoom <= 1.01f) return false
            m.postTranslate(-dx, -dy)
            settle()
            return true
        }
        override fun onLongPress(e: MotionEvent) {
            if (isLongClickable) performLongClick()
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (zoom > 1.01f) reset() else zoomBy(DOUBLE_TAP_ZOOM, e.x, e.y)
            return true
        }
    })

    init {
        scaleType = ScaleType.MATRIX
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        reset()
    }

    override fun setImageBitmap(bm: Bitmap?) {
        super.setImageBitmap(bm)
        reset()
    }

    /** A drawable (an animated GIF) fits whole too; ImageView's own constructor may call this before the matrix is made */
    override fun setImageDrawable(drawable: android.graphics.drawable.Drawable?) {
        super.setImageDrawable(drawable)
        @Suppress("SENSELESS_COMPARISON") if (m != null) reset()
    }

    /** The whole picture, centred */
    private fun reset() {
        val d = drawable ?: return
        if (width == 0 || height == 0) return
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        fit = minOf(width / dw, height / dh)
        zoom = 1f
        m.reset()
        m.postScale(fit, fit)
        m.postTranslate((width - dw * fit) / 2f, (height - dh * fit) / 2f)
        imageMatrix = m
    }

    private fun zoomBy(factor: Float, x: Float, y: Float) {
        val next = (zoom * factor).coerceIn(1f, MAX_ZOOM)
        val f = next / zoom
        zoom = next
        m.postScale(f, f, x, y)
        settle()
    }

    /** Keeps the picture on screen: centred on an axis where it is smaller than the view, its edges at the view's otherwise */
    private fun settle() {
        val d = drawable ?: return
        val r = bounds(d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        val dx = when {
            r.width() <= width -> (width - r.width()) / 2f - r.left
            r.left > 0 -> -r.left
            r.right < width -> width - r.right
            else -> 0f
        }
        val dy = when {
            r.height() <= height -> (height - r.height()) / 2f - r.top
            r.top > 0 -> -r.top
            r.bottom < height -> height - r.bottom
            else -> 0f
        }
        m.postTranslate(dx, dy)
        imageMatrix = m
    }

    private fun bounds(w: Float, h: Float) = RectF(0f, 0f, w, h).also { m.mapRect(it) }

    private fun canMove(direction: Int, vertical: Boolean): Boolean {
        val d = drawable ?: return false
        if (zoom <= 1.01f) return false
        val r = bounds(d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        return if (vertical) { if (direction < 0) r.top < -0.5f else r.bottom > height + 0.5f }
        else { if (direction < 0) r.left < -0.5f else r.right > width + 0.5f }
    }

    override fun canScrollVertically(direction: Int) = canMove(direction, true)
    override fun canScrollHorizontally(direction: Int) = canMove(direction, false)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Two fingers, or a drag while zoomed, are the picture's own: the pull to close waits
        if (event.pointerCount > 1 || zoom > 1.01f) parent?.requestDisallowInterceptTouchEvent(true)
        scaler.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }

    private companion object {
        const val MAX_ZOOM = 6f
        const val DOUBLE_TAP_ZOOM = 2.5f
    }
}
