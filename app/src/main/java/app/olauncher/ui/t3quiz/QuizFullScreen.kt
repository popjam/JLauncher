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
import app.olauncher.ui.catchQuickSwipes
import app.olauncher.ui.t3ui.MarkdownText
import app.olauncher.t3.T3Option
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import android.view.Gravity
import android.view.View

internal object QuizFullScreen {

    class Answer(val option: T3Option, val bitmap: Bitmap?, val failed: Boolean, val ratio: Float)

    fun answers(context: Context, list: List<Answer>, start: Int, onClose: () -> Unit): PullDismissLayout {
        val pager = ViewPager2(context).apply {
            catchQuickSwipes()
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = list.size
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                    val page = AnswerPage(parent.context)
                    page.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    return object : RecyclerView.ViewHolder(page) {}
                }
                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    (holder.itemView as AnswerPage).bind(list[position])
                }
            }
            (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
            setCurrentItem(start.coerceIn(0, (list.size - 1).coerceAtLeast(0)), false)
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    val recycler = getChildAt(0) as? RecyclerView ?: return
                    for (i in 0 until recycler.childCount) (recycler.getChildAt(i) as? AnswerPage)?.unzoom()
                }
            })
        }
        return frame(context, onClose).apply {
            setBackgroundColor(0xFF000000.toInt())
            addView(pager, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
            doOnAttach { ViewCompat.requestApplyInsets(it) }
        }
    }

    fun picture(context: Context, bitmap: Bitmap, onClose: () -> Unit): PullDismissLayout {
        val view = ZoomImageView(context).apply {
            setImageBitmap(bitmap)
            setOnClickListener { onClose() }
        }
        return frame(context, onClose).apply {
            setBackgroundColor(0xFF000000.toInt())
            setOnClickListener { onClose() }
            addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
            doOnAttach { ViewCompat.requestApplyInsets(it) }
        }
    }

    private class AnswerPage(context: Context) : ScrollView(context) {
        private val ink = Style.INK_ON_DARK
        private val picture = ZoomImageView(context)
        private val noPreview = TextView(context, null, 0, R.style.TextSmall).apply {
            text = context.getString(R.string.t3q_no_preview)
            textSize = Style.TEXT_SMALL
            setTextColor(QuizStyle.faint(ink, 140))
            setShadowLayer(0f, 0f, 0f, 0)
            gravity = Gravity.CENTER
            setBackgroundColor(QuizStyle.faint(ink, 24))
        }
        private val box = FrameLayout(context).apply {
            addView(picture, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(noPreview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        private val label = TextView(context, null, 0, R.style.TextLarge).apply {
            textSize = Style.TEXT_BODY + 3
            setTextColor(ink)
            setPadding(18.dpToPx(), 14.dpToPx(), 18.dpToPx(), 0)
        }
        private val description = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            alpha = 0.7f
            setPadding(18.dpToPx(), 6.dpToPx(), 18.dpToPx(), 32.dpToPx())
        }
        private var ratio = 1f

        init {
            overScrollMode = OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))
                addView(label)
                addView(description)
            })
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom
            val lp = box.layoutParams as LinearLayout.LayoutParams
            val height = if (h > 0) minOf((w / ratio).toInt(), h - PEEK.dpToPx()).coerceAtLeast(QuizStyle.PICTURE_MIN.dpToPx()) else (w / ratio).toInt()
            if (lp.height != height) lp.height = height
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }

        fun unzoom() = picture.resetZoom()

        fun bind(a: Answer) {
            ratio = a.ratio.takeIf { it > 0f && it.isFinite() } ?: 1f
            picture.setImageBitmap(a.bitmap)
            val none = a.bitmap == null
            picture.visibility = if (none) GONE else VISIBLE
            noPreview.visibility = if (none && a.failed) VISIBLE else GONE
            label.text = MarkdownText.of(context, a.option.label, ink, QuizStyle.AMBER)
            val about = a.option.description?.takeIf { it.isNotBlank() }
            description.text = about?.let { MarkdownText.of(context, it, ink, QuizStyle.AMBER) }
            description.visibility = if (about == null) GONE else VISIBLE
            scrollTo(0, 0)
            requestLayout()
        }

        private companion object {
            const val PEEK = 64
        }
    }

    private fun frame(context: Context, onClose: () -> Unit) = PullDismissLayout(context).apply {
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
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (isClickable) performClick()
            return true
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

    fun resetZoom() = reset()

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
