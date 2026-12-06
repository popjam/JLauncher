package app.olauncher.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import app.olauncher.helper.NewsletterIssues
import app.olauncher.helper.NewsletterSync
import app.olauncher.helper.dpToPx
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A newsletter issue as a book: a matte black cover with a spine down its left (a crease where it
 * hinges), the page block showing down its right, which issue it is small in the top corner, the day
 * large in the middle like a masthead, and near the foot how far it's been read. One still on Drive is
 * dimmed (its pages faint), with a dashed edge and an arrow down. While it downloads, the cover fills from
 * the bottom and the bar runs with it (back and forth until there's a size to measure against).
 * [shelved]: it stands on a shelf ([shelfDrawable]), a soft shadow under it.
 */
class IssueCoverView(context: Context) : View(context) {

    /** "DAILY", "WEEKLY" or "CUSTOM" */
    var kind = ""
    /** The day of the month, its month and weekday */
    var day = ""
    var month = ""
    var weekday = ""
    /** The time it was made, small at the foot */
    var time = ""
    var downloaded = false
    /** How much has been read, 0 to 1, or null when it hasn't been opened */
    var read: Float? = null
    /** Read to the end */
    var finished = false
    /** Standing on a shelf: a contact shadow under it */
    var shelved = false
    /** Downloading: 0 to 1, or -1 before there's a size to measure; null when not downloading */
    var progress: Float? = null
        set(value) {
            field = value
            if (value != null && value < 0f) startSweep() else stopSweep()
            invalidate()
        }
    /** Picking issues: whether this one is picked (a filled tick) or not (an empty ring); null when not picking */
    var ticked: Boolean? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    /** Always light: the cover is black whatever the page is */
    var ink = Style.PAPER_INK_DARK
    var accent = Style.accent(true)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var sweep = 0f
    private var animator: ValueAnimator? = null

    init {
        isClickable = true
        isFocusable = true
    }

    /** Shows [issue]: its kind, date, whether it's on the phone and how far it's been read */
    fun fillFrom(context: Context, issue: NewsletterSync.Issue) {
        val date = runCatching { LocalDate.parse(issue.date.take(10)) }.getOrNull()
        kind = NewsletterProjectPageFragment.profileName(context, issue.profile).uppercase(Locale.getDefault())
        day = date?.dayOfMonth?.toString() ?: "?"
        month = date?.format(DateTimeFormatter.ofPattern("MMM", Locale.getDefault()))?.uppercase(Locale.getDefault()).orEmpty()
        weekday = date?.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())).orEmpty()
        time = issue.date.substringAfter(' ', "")
        downloaded = NewsletterIssues.isDownloaded(context, issue.file)
        read = NewsletterReaderFragment.readFraction(context, issue.file)
        finished = NewsletterReaderFragment.finished(context, issue.file)
        contentDescription = "${NewsletterProjectPageFragment.profileName(context, issue.profile)} " +
            (date?.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())) ?: issue.date)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val shadow = if (shelved) SHADOW_DP.dpToPx() else 0
        setMeasuredDimension(width, ((width - PAGES_DP.dpToPx()) * 1.42f).toInt() + shadow)
    }

    private fun startSweep() {
        if (animator != null) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1_100L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            addUpdateListener { sweep = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun stopSweep() {
        animator?.cancel()
        animator = null
    }

    override fun onDetachedFromWindow() {
        stopSweep()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val pages = PAGES_DP.dpToPx().toFloat()
        val shadowH = if (shelved) SHADOW_DP.dpToPx().toFloat() else 0f
        // The cover, without the page block on its right and the shadow under it
        val w = width - pages
        val h = height - shadowH
        val radius = 2.dpToPx().toFloat()
        val spine = 7.dpToPx().toFloat()
        val pad = 9.dpToPx().toFloat()
        val downloading = progress != null
        val faded = !downloaded && !downloading
        val text = if (faded) ColorUtils.setAlphaComponent(ink, 110) else ink
        val sp = resources.displayMetrics.scaledDensity
        paint.shader = null
        paint.pathEffect = null

        // The shadow it casts on the shelf
        if (shelved) {
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(0f, h, 0f, height.toFloat(), 0x66000000, 0x00000000, Shader.TileMode.CLAMP)
            rect.set(2.dpToPx().toFloat(), h - 1, width - 1.dpToPx().toFloat(), height.toFloat())
            canvas.drawRect(rect, paint)
            paint.shader = null
        }

        // The page block, showing down the right between the boards
        paint.style = Paint.Style.FILL
        paint.color = ColorUtils.setAlphaComponent(PAGE_COLOR, if (faded) 89 else 255)
        val inset = 2.dpToPx().toFloat()
        rect.set(w - radius, inset, w + pages, h - inset)
        canvas.drawRect(rect, paint)
        paint.color = ColorUtils.setAlphaComponent(0xFF8C8A84.toInt(), if (faded) 60 else 170)
        val rule = 0.5f * resources.displayMetrics.density
        canvas.drawRect(w + pages * 0.35f, inset, w + pages * 0.35f + rule, h - inset, paint)
        canvas.drawRect(w + pages * 0.7f, inset, w + pages * 0.7f + rule, h - inset, paint)

        // The cover
        paint.color = COVER
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, radius, radius, paint)
        // Filling from the bottom while it downloads
        val fill = progress
        if (fill != null && fill > 0f) {
            paint.color = ColorUtils.setAlphaComponent(accent, 38)
            canvas.save()
            canvas.clipRect(0f, h * (1f - fill), w, h)
            canvas.drawRoundRect(rect, radius, radius, paint)
            canvas.restore()
        }
        // The spine, a little lighter, with a dark crease where the cover hinges
        paint.color = SPINE
        canvas.save()
        canvas.clipRect(0f, 0f, spine, h)
        canvas.drawRoundRect(rect, radius, radius, paint)
        canvas.restore()
        paint.color = CREASE
        canvas.drawRect(spine, 0f, spine + 1.dpToPx(), h, paint)
        // A faint highlight along the cover's top and left
        paint.color = ColorUtils.setAlphaComponent(ink, if (faded) 18 else 34)
        canvas.drawRect(spine + 1.dpToPx(), 0f, w - radius, 1.dpToPx().toFloat(), paint)
        canvas.drawRect(spine + 1.dpToPx(), 0f, spine + 2.dpToPx(), h, paint)
        // Still on Drive: a dashed edge; downloading: a brighter one
        if (faded || downloading) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.dpToPx().toFloat()
            paint.color = ColorUtils.setAlphaComponent(ink, if (downloading) 150 else 70)
            if (faded) paint.pathEffect = DashPathEffect(floatArrayOf(4.dpToPx().toFloat(), 3.dpToPx().toFloat()), 0f)
            val half = paint.strokeWidth / 2
            rect.set(half, half, w - half, h - half)
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.pathEffect = null
            paint.style = Paint.Style.FILL
        }

        val left = spine + pad * 0.8f
        val right = w - pad * 0.8f
        val middle = (left + right) / 2

        // Which issue, small in the top right (kept clear of the ring while picking)
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        paint.textSize = 7.5f * sp
        paint.letterSpacing = 0.14f
        paint.textAlign = Paint.Align.RIGHT
        paint.color = ColorUtils.setAlphaComponent(text, 190)
        val kindRight = if (ticked != null) minOf(right, w - 2 * RING.dpToPx() - 10.dpToPx()) else right
        val kindWidth = paint.measureText(kind)
        if (kindWidth > kindRight - left && kindWidth > 0f) paint.textSize *= ((kindRight - left) / kindWidth).coerceAtLeast(0.6f)
        val top = pad * 0.8f + paint.textSize
        canvas.drawText(kind, kindRight, top, paint)
        paint.letterSpacing = 0f
        paint.textAlign = Paint.Align.CENTER

        // The day, large, with the month above and the weekday below; on a short cover the day is set
        // smaller so the month stays 4dp clear of the label and the weekday clear of the foot
        val small = 10.5f * sp
        val footTop = h - pad - 4.dpToPx() - 6.dpToPx() - 9f * sp
        val dayBase = minOf(h * 0.62f, footTop - 6.dpToPx() - small - 5.dpToPx())
        val monthLowest = top + 4.dpToPx() + small * 0.75f
        val daySize = (w * 0.36f).coerceAtMost(46f * sp)
            .coerceAtMost((dayBase - monthLowest - 5.dpToPx()) / 0.72f)
        paint.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        paint.textSize = daySize
        paint.color = text
        canvas.drawText(day, middle, dayBase, paint)
        paint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        paint.textSize = small
        paint.letterSpacing = 0.12f
        paint.color = ColorUtils.setAlphaComponent(text, 190)
        canvas.drawText(month, middle, maxOf(monthLowest, dayBase - daySize - 2.dpToPx()), paint)
        canvas.drawText(weekday, middle, dayBase + small + 5.dpToPx(), paint)
        paint.letterSpacing = 0f

        // The foot: a slim bar 4dp above the bottom (download progress, or how far it's been read), or an arrow down for one still on Drive
        val barH = 2.dpToPx().toFloat()
        val barY = h - 4.dpToPx() - barH
        when {
            downloading -> {
                paint.color = ColorUtils.setAlphaComponent(ink, 40)
                canvas.drawRect(left, barY, right, barY + barH, paint)
                paint.color = accent
                val p = progress ?: 0f
                if (p < 0f) {
                    val span = (right - left) * 0.3f
                    val start = left + (right - left - span) * sweep
                    canvas.drawRect(start, barY, start + span, barY + barH, paint)
                } else canvas.drawRect(left, barY, left + (right - left) * p.coerceIn(0f, 1f), barY + barH, paint)
                if (p >= 0f) {
                    paint.textSize = 10f * sp
                    paint.color = ColorUtils.setAlphaComponent(ink, 200)
                    canvas.drawText("${(p * 100).toInt()}%", middle, barY - 6.dpToPx(), paint)
                }
            }
            downloaded -> {
                val r = read ?: if (finished) 1f else null
                if (r != null) {
                    paint.color = ColorUtils.setAlphaComponent(ink, 35)
                    canvas.drawRect(left, barY, right, barY + barH, paint)
                    paint.color = if (finished) ColorUtils.setAlphaComponent(ink, 150) else accent
                    canvas.drawRect(left, barY, left + (right - left) * (if (finished) 1f else r.coerceIn(0.03f, 1f)), barY + barH, paint)
                }
                paint.textSize = 9f * sp
                paint.color = ColorUtils.setAlphaComponent(text, 110)
                canvas.drawText(time, middle, barY - 5.dpToPx(), paint)
            }
            else -> {
                val size = 14.dpToPx()
                val icon = StatIcons.drawable(ARROW, ColorUtils.setAlphaComponent(ink, 150), size)
                val x = (middle - size / 2).toInt()
                val y = (barY - size + barH).toInt()
                icon.setBounds(x, y, x + size, y + size)
                icon.draw(canvas)
            }
        }

        // Picking: a ring in the top corner, filled with a tick when picked
        ticked?.let { on ->
            val r = RING.dpToPx().toFloat()
            val cx = w - r - 5.dpToPx()
            val cy = r + 5.dpToPx()
            paint.textAlign = Paint.Align.CENTER
            if (on) {
                paint.style = Paint.Style.FILL
                paint.color = accent
                canvas.drawCircle(cx, cy, r, paint)
                paint.color = COVER
                paint.typeface = Typeface.DEFAULT_BOLD
                paint.textSize = r * 1.3f
                canvas.drawText("✓", cx, cy + paint.textSize * 0.36f, paint)
            } else {
                paint.style = Paint.Style.FILL
                paint.color = 0xAA0B0B0B.toInt()
                canvas.drawCircle(cx, cy, r, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.5f * resources.displayMetrics.density
                paint.color = ColorUtils.setAlphaComponent(ink, 200)
                canvas.drawCircle(cx, cy, r - paint.strokeWidth / 2, paint)
                paint.style = Paint.Style.FILL
            }
        }
    }

    companion object {
        /** The picking ring's radius, dp */
        private const val RING = 9
        /** The page block's width down the right, and the shadow under a shelved book, dp */
        private const val PAGES_DP = 4
        private const val SHADOW_DP = 3
        /** The shelf's height, dp */
        const val SHELF_DP = 6

        private const val COVER = 0xFF0E0E10.toInt()
        private const val SPINE = 0xFF1E1E21.toInt()
        private const val CREASE = 0xFF050505.toInt()
        private const val PAGE_COLOR = 0xFFD6D3CC.toInt()

        /** The shelf the books stand on: a ledge across the card, a lighter bevel along its top and a shadow under it */
        fun shelfDrawable(context: Context, dark: Boolean): Drawable = object : Drawable() {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun draw(canvas: Canvas) {
                val b = bounds
                val d = context.resources.displayMetrics.density
                val base = if (dark) 0xFF3A3836.toInt() else 0xFFB9B4AC.toInt()
                val shadowH = 2 * d
                p.shader = null
                p.color = base
                canvas.drawRoundRect(RectF(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom - shadowH), d, d, p)
                p.color = ColorUtils.blendARGB(base, 0xFFFFFFFF.toInt(), 0.25f)
                canvas.drawRect(b.left + d, b.top.toFloat(), b.right - d, b.top + d, p)
                p.shader = LinearGradient(0f, b.bottom - shadowH, 0f, b.bottom.toFloat(), 0x55000000, 0x00000000, Shader.TileMode.CLAMP)
                canvas.drawRect(b.left + 2 * d, b.bottom - shadowH, b.right - 2 * d, b.bottom.toFloat(), p)
            }
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        }

        /** An arrow down to a line: still to download */
        private val ARROW = listOf(
            "...........",
            ".....X.....",
            ".....X.....",
            ".....X.....",
            "..X..X..X..",
            "...X.X.X...",
            "....XXX....",
            ".....X.....",
            "...........",
            ".XXXXXXXXX.",
            "...........",
        ).joinToString("\n")
    }
}
