package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import app.olauncher.R
import app.olauncher.helper.TamaEncyclopediaData
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.tama.TamaTheme
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

/**
 * Draws a 1-bit B&W game PNG (screenshot or transparent sprite) with crisp nearest-neighbor scaling
 * and live [TamaTheme] colouring (black -> [TamaTheme.on], white -> [TamaTheme.off]).
 *
 * When [tile] is true (transparent sprites / icons), fills a rounded [TamaTheme.off] background tile
 * (with a subtle edge when [TamaTheme.edge] is true) and centres the sprite at integer pixel scale.
 */
internal class TamaPixelDrawable(
    private val bitmap: Bitmap,
    private val theme: TamaTheme,
    private val tile: Boolean = false,
    private val padFraction: Float = 0f,
) : Drawable() {

    private val paint = Paint().apply {
        isFilterBitmap = false
        isAntiAlias = false
        colorFilter = theme.filter()
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = theme.off
    }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = ColorUtils.setAlphaComponent(theme.on, 64)
    }
    private val dst = Rect()
    private val bgRect = RectF()
    private val clipPath = Path()

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw <= 0 || bh <= 0) return

        val radius = if (tile) min(b.width(), b.height()) * 0.18f else 0f
        if (tile) {
            bgRect.set(b)
            if (theme.edge || theme.off != 0xFF000000.toInt()) {
                canvas.drawRoundRect(bgRect, radius, radius, bgPaint)
            }
            val padX = (b.width() * padFraction).toInt()
            val padY = (b.height() * padFraction).toInt()
            val availW = (b.width() - padX * 2).coerceAtLeast(1)
            val availH = (b.height() - padY * 2).coerceAtLeast(1)
            val scale = min(availW.toFloat() / bw, availH.toFloat() / bh)
            val intScale = floor(scale).toInt()
            val drawW = if (intScale >= 1) bw * intScale else (bw * scale).toInt().coerceAtLeast(1)
            val drawH = if (intScale >= 1) bh * intScale else (bh * scale).toInt().coerceAtLeast(1)
            val left = b.left + (b.width() - drawW) / 2
            val top = b.top + (b.height() - drawH) / 2
            dst.set(left, top, left + drawW, top + drawH)
            canvas.drawBitmap(bitmap, null, dst, paint)
            if (theme.edge) {
                bgRect.inset(0.5f, 0.5f)
                canvas.drawRoundRect(bgRect, radius, radius, edgePaint)
            }
        } else {
            val scale = min(b.width().toFloat() / bw, b.height().toFloat() / bh)
            val drawW = (bw * scale).toInt().coerceAtLeast(1)
            val drawH = (bh * scale).toInt().coerceAtLeast(1)
            val left = b.left + (b.width() - drawW) / 2
            val top = b.top + (b.height() - drawH) / 2
            dst.set(left, top, left + drawW, top + drawH)
            canvas.drawBitmap(bitmap, null, dst, paint)
        }
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * Displays a 1-bit game PNG (screenshot or sprite) coloured with [TamaTheme], updating live whenever
 * the user changes the theme. Preserves the 168:144 LCD aspect ratio when [aspectRatio] is set.
 */
@SuppressLint("ViewConstructor")
internal class TamaPixelView(
    context: Context,
    private val relPath: String?,
    private val tile: Boolean = false,
    private val aspectRatio: Float = 168f / 144f,
    private val cornerRadiusDp: Float = 10f,
) : View(context) {

    private var theme: TamaTheme = TamaTheme.current(context)
    private var bitmap: Bitmap? = TamaEncyclopedia.bitmap(context, relPath)
    private val paint = Paint().apply {
        isFilterBitmap = false
        isAntiAlias = false
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.dpToPx().toFloat()
    }
    private val rect = RectF()
    private val dst = Rect()
    private val clip = Path()
    private val radiusPx = cornerRadiusDp * resources.displayMetrics.density
    private val watcher: (TamaTheme) -> Unit = { next ->
        theme = next
        applyTheme()
        invalidate()
    }

    init {
        applyTheme()
    }

    private fun applyTheme() {
        paint.colorFilter = theme.filter()
        bgPaint.color = theme.off
        edgePaint.color = ColorUtils.setAlphaComponent(theme.on, 64)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val current = TamaTheme.current(context)
        if (current != theme) {
            theme = current
            applyTheme()
        }
        TamaTheme.watch(watcher)
    }

    override fun onDetachedFromWindow() {
        TamaTheme.unwatch(watcher)
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wMode = MeasureSpec.getMode(widthMeasureSpec)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val wSize = MeasureSpec.getSize(widthMeasureSpec)
        val hSize = MeasureSpec.getSize(heightMeasureSpec)
        if (aspectRatio > 0f && wMode == MeasureSpec.EXACTLY && hMode != MeasureSpec.EXACTLY) {
            val h = (wSize / aspectRatio).toInt().coerceAtLeast(1)
            setMeasuredDimension(wSize, if (hMode == MeasureSpec.AT_MOST) min(h, hSize) else h)
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        rect.set(0f, 0f, w, h)

        val save = canvas.save()
        if (radiusPx > 0f) {
            clip.reset()
            clip.addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW)
            canvas.clipPath(clip)
        }
        canvas.drawRect(rect, bgPaint)

        val bmp = bitmap ?: TamaEncyclopedia.bitmap(context, relPath)?.also { bitmap = it }
        if (bmp != null && bmp.width > 0 && bmp.height > 0) {
            if (tile) {
                val pad = min(w, h) * 0.14f
                val availW = (w - pad * 2f).coerceAtLeast(1f)
                val availH = (h - pad * 2f).coerceAtLeast(1f)
                val scale = min(availW / bmp.width, availH / bmp.height)
                val intScale = floor(scale).toInt()
                val dw = if (intScale >= 1) bmp.width * intScale else (bmp.width * scale).toInt().coerceAtLeast(1)
                val dh = if (intScale >= 1) bmp.height * intScale else (bmp.height * scale).toInt().coerceAtLeast(1)
                val left = ((w - dw) / 2f).toInt()
                val top = ((h - dh) / 2f).toInt()
                dst.set(left, top, left + dw, top + dh)
            } else {
                val scale = min(w / bmp.width, h / bmp.height)
                val dw = (bmp.width * scale).toInt().coerceAtLeast(1)
                val dh = (bmp.height * scale).toInt().coerceAtLeast(1)
                val left = ((w - dw) / 2f).toInt()
                val top = ((h - dh) / 2f).toInt()
                dst.set(left, top, left + dw, top + dh)
            }
            canvas.drawBitmap(bmp, null, dst, paint)
        }
        canvas.restoreToCount(save)

        if (theme.edge) {
            val inset = edgePaint.strokeWidth / 2f
            rect.set(inset, inset, w - inset, h - inset)
            canvas.drawRoundRect(rect, radiusPx, radiusPx, edgePaint)
        }
    }
}

/**
 * Plays a character's 1-bit sprite animation inside a themed LCD box, aligned on the frames' feet
 * anchor. Freezes on frame 0 when the system animator duration scale is 0, and stops scheduling ticks
 * whenever detached or hidden.
 */
@SuppressLint("ViewConstructor")
internal class TamaAnimationView(
    context: Context,
    private val animation: TamaEncyclopediaData.Animation,
) : View(context) {

    private var theme: TamaTheme = TamaTheme.current(context)
    private var frameIndex = 0
    private var running = false
    private val frames = animation.frames
    private val bitmaps: List<Bitmap?> = frames.map { TamaEncyclopedia.bitmap(context, it.img) }
    private val paint = Paint().apply {
        isFilterBitmap = false
        isAntiAlias = false
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.dpToPx().toFloat()
    }
    private val rect = RectF()
    private val dst = Rect()
    private val radiusPx = 10.dpToPx().toFloat()

    private val watcher: (TamaTheme) -> Unit = { next ->
        theme = next
        applyTheme()
        invalidate()
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (!running || frames.size <= 1) return
            frameIndex = (frameIndex + 1) % frames.size
            invalidate()
            val delay = frames[frameIndex].ms.coerceAtLeast(60).toLong()
            postDelayed(this, delay)
        }
    }

    init {
        applyTheme()
    }

    private fun applyTheme() {
        paint.colorFilter = theme.filter()
        bgPaint.color = theme.off
        edgePaint.color = ColorUtils.setAlphaComponent(theme.on, 64)
    }

    private fun animatorsEnabled(): Boolean {
        val scale = runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        return scale > 0f
    }

    private fun startTicking() {
        removeCallbacks(ticker)
        if (frames.size <= 1 || !isAttachedToWindow || visibility != VISIBLE || !animatorsEnabled()) {
            running = false
            frameIndex = 0
            invalidate()
            return
        }
        running = true
        val delay = frames[frameIndex].ms.coerceAtLeast(60).toLong()
        postDelayed(ticker, delay)
    }

    private fun stopTicking() {
        running = false
        removeCallbacks(ticker)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val current = TamaTheme.current(context)
        if (current != theme) {
            theme = current
            applyTheme()
        }
        TamaTheme.watch(watcher)
        startTicking()
    }

    override fun onDetachedFromWindow() {
        stopTicking()
        TamaTheme.unwatch(watcher)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) startTicking() else stopTicking()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, radiusPx, radiusPx, bgPaint)

        if (frames.isNotEmpty()) {
            val f = frames[frameIndex.coerceIn(frames.indices)]
            val bmp = bitmaps.getOrNull(frameIndex)
            if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                val maxW = frames.maxOf { it.w }.coerceAtLeast(1)
                val maxH = frames.maxOf { it.h }.coerceAtLeast(1)
                val pad = min(w, h) * 0.16f
                val availW = (w - pad * 2f).coerceAtLeast(1f)
                val availH = (h - pad * 2f).coerceAtLeast(1f)
                val scale = floor(min(availW / maxW, availH / maxH)).toInt().coerceAtLeast(1)
                val anchorX = w / 2f
                val anchorY = h - pad
                val left = (anchorX - f.feetX * scale).toInt()
                val top = (anchorY - (f.feetY + 1) * scale).toInt()
                dst.set(left, top, left + bmp.width * scale, top + bmp.height * scale)
                canvas.drawBitmap(bmp, null, dst, paint)
            }
        }

        if (theme.edge) {
            val inset = edgePaint.strokeWidth / 2f
            rect.set(inset, inset, w - inset, h - inset)
            canvas.drawRoundRect(rect, radiusPx, radiusPx, edgePaint)
        }
    }
}

/**
 * The screenshots at the top of every encyclopedia card page: one shot centred with its neighbours' edges
 * showing either side, snapping to the nearest as it's swiped, page dots below and the shown shot's caption
 * under them. Tapping a shot opens it full screen.
 */
@SuppressLint("ViewConstructor")
internal class TamaScreenshotCarousel(
    context: Context,
    private val shots: List<TamaEncyclopediaData.Shot>,
    onTap: (Int) -> Unit,
) : LinearLayout(context) {

    private val strip = TamaScreenshotStrip(context, shots, onTap)
    private val dots = PageDots(context, shots.size)
    private val caption = TextView(context, null, 0, R.style.TextSmall)

    init {
        orientation = VERTICAL
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        addView(strip, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        if (shots.size > 1) {
            dots.color = ink
            addView(dots, LayoutParams(LayoutParams.MATCH_PARENT, 14.dpToPx()).apply { topMargin = 8.dpToPx() })
        }
        if (shots.any { it.caption.isNotEmpty() }) {
            caption.apply {
                textSize = Style.TEXT_SMALL
                setTextColor(ColorUtils.setAlphaComponent(ink, 175))
                gravity = Gravity.CENTER_HORIZONTAL
                maxLines = 2
                // Held at two lines when any caption is long, so the page doesn't jump as the shots change
                minLines = if (shots.any { it.caption.length > CAPTION_ONE_LINE }) 2 else 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(24.dpToPx(), 6.dpToPx(), 24.dpToPx(), 0)
            }
            addView(caption, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        strip.onCurrent = { show(it) }
        show(0)
    }

    private fun show(index: Int) {
        dots.current = index
        caption.text = shots.getOrNull(index)?.caption.orEmpty()
    }

    private companion object {
        const val CAPTION_ONE_LINE = 38
    }
}

/** A dot per page, the [current] one filled */
@SuppressLint("ViewConstructor")
private class PageDots(context: Context, private val count: Int) : View(context) {
    var color = 0
    var current = 0
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val radius = 3f * resources.displayMetrics.density
    private val gap = 10f * resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        if (count < 2) return
        val start = width / 2f - gap * (count - 1) / 2f
        for (i in 0 until count) {
            paint.color = if (i == current) color else ColorUtils.setAlphaComponent(color, 70)
            canvas.drawCircle(start + gap * i, height / 2f, radius, paint)
        }
    }
}

/**
 * The carousel's row of shots: snaps one shot to the centre, the next and previous peeking in at the sides.
 * Takes sideways drags so swiping it never flips the surrounding [androidx.viewpager2.widget.ViewPager2],
 * and lets go of vertical ones at once, so the page scrolls and [PullDismissLayout] pulls down from it.
 */
@SuppressLint("ViewConstructor")
internal class TamaScreenshotStrip(
    context: Context,
    private val shots: List<TamaEncyclopediaData.Shot>,
    private val onTap: (Int) -> Unit,
) : RecyclerView(context) {

    /** Hears the shot snapped to the centre whenever it changes */
    var onCurrent: ((Int) -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var downX = 0f
    private var downY = 0f
    private var lockedAxis = 0 // 0 = undecided, 1 = horizontal (strip), -1 = vertical (page)
    private val gap = GAP_DP.dpToPx()
    private var tileW = 0
    private var current = 0
    private val snap = PagerSnapHelper()

    init {
        layoutManager = LinearLayoutManager(context, HORIZONTAL, false)
        overScrollMode = OVER_SCROLL_NEVER
        clipToPadding = false
        isNestedScrollingEnabled = false
        tileW = tileWidth(resources.displayMetrics.widthPixels)
        pad(resources.displayMetrics.widthPixels)
        if (shots.size > 1) snap.attachToRecyclerView(this)

        adapter = object : Adapter<Holder>() {
            override fun getItemCount(): Int = shots.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
                val root = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = MarginLayoutParams(tileW, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginStart = gap / 2
                        marginEnd = gap / 2
                    }
                }
                return Holder(root)
            }

            override fun onBindViewHolder(holder: Holder, position: Int) {
                val shot = shots[position]
                holder.root.layoutParams = holder.root.layoutParams.apply { width = tileW }
                holder.root.removeAllViews()
                holder.root.addView(
                    TamaPixelView(context, shot.img, tile = false, aspectRatio = 168f / 144f, cornerRadiusDp = 10f),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
                holder.root.contentDescription = shot.caption.ifEmpty { null }
                holder.root.setOnClickListener { onTap(holder.bindingAdapterPosition.coerceAtLeast(0)) }
            }
        }
        addOnScrollListener(object : OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = follow()
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) = follow()
        })
    }

    /** A shot's width: the strip less a peek and a gap at each side, at most [MAX_TILE_DP] */
    private fun tileWidth(width: Int): Int =
        if (shots.size == 1) (width - 24.dpToPx()).coerceAtMost(280.dpToPx())
        else (width - 2 * (PEEK_DP.dpToPx() + gap)).coerceIn(120.dpToPx(), MAX_TILE_DP.dpToPx())

    /** Side padding that centres the first and last shots */
    private fun pad(width: Int) {
        val side = ((width - tileW) / 2 - gap / 2).coerceAtLeast(0)
        setPadding(side, 4.dpToPx(), side, 4.dpToPx())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || w == oldw) return
        val tile = tileWidth(w)
        pad(w)
        if (tile != tileW) {
            tileW = tile
            post { adapter?.notifyDataSetChanged() }
        }
    }

    /** The shot at the centre, told to [onCurrent] when it changes */
    private fun follow() {
        val view = snap.findSnapView(layoutManager) ?: return
        val position = getChildAdapterPosition(view)
        if (position == NO_POSITION || position == current) return
        current = position
        onCurrent?.invoke(position)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                lockedAxis = 0
                // Holds the pager still until the drag shows its way (PullDismissLayout gives a pull back
                // its chance when this lets go again)
                if (shots.size > 1) parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (lockedAxis == 0) {
                    val dx = abs(ev.x - downX)
                    val dy = abs(ev.y - downY)
                    if (dx > touchSlop || dy > touchSlop) {
                        if (dy > dx) {
                            lockedAxis = -1
                            parent?.requestDisallowInterceptTouchEvent(false)
                        } else {
                            lockedAxis = 1
                            parent?.requestDisallowInterceptTouchEvent(true)
                        }
                    }
                }
                // A vertical drag is the page's: the strip doesn't scroll sideways with it
                if (lockedAxis == -1) return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val vertical = lockedAxis == -1
                lockedAxis = 0
                parent?.requestDisallowInterceptTouchEvent(false)
                if (vertical) {
                    // The shot under the finger mustn't take it as a tap
                    val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private class Holder(val root: LinearLayout) : ViewHolder(root)

    private companion object {
        const val PEEK_DP = 22
        const val GAP_DP = 10
        const val MAX_TILE_DP = 300
    }
}
