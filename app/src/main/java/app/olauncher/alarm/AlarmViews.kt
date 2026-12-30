package app.olauncher.alarm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.ui.FolderIcons
import app.olauncher.ui.RowIcons
import app.olauncher.ui.StatIcons
import app.olauncher.ui.Style
import app.olauncher.ui.T3Icons

internal object AlarmWords {

    fun icon(task: AlarmTask): String = when (task) {
        AlarmTask.SCAN -> AlarmIcons.CODE
        AlarmTask.PHOTO -> AlarmIcons.CAMERA
        AlarmTask.SUMS -> AlarmIcons.SUMS
        AlarmTask.STEPS -> StatIcons.STEPS
        AlarmTask.SHAKE -> StatIcons.PHONE_SMALL
        AlarmTask.TYPE -> RowIcons.KEYS
        AlarmTask.TAG -> RowIcons.WIFI
    }

    fun color(task: AlarmTask): Int = when (task) {
        AlarmTask.SHAKE, AlarmTask.SUMS -> Style.WARNING
        AlarmTask.TAG, AlarmTask.TYPE -> Style.LOCKDOWN_ON_DARK
        else -> Style.ACCENT_ON_DARK
    }

    fun name(c: Context, task: AlarmTask): String = c.getString(when (task) {
        AlarmTask.SCAN -> R.string.alarm_task_scan
        AlarmTask.PHOTO -> R.string.alarm_task_photo
        AlarmTask.SUMS -> R.string.alarm_task_sums
        AlarmTask.STEPS -> R.string.alarm_task_steps
        AlarmTask.SHAKE -> R.string.alarm_task_shake
        AlarmTask.TYPE -> R.string.alarm_task_type
        AlarmTask.TAG -> R.string.alarm_task_tag
    })

    fun amount(c: Context, run: AlarmRun, i: Int): String {
        val task = run.tasks[i]
        val a = run.alarm
        return when (task) {
            AlarmTask.STEPS -> (if (i == run.done) AlarmGoal.of(run) else a.steps).let { c.resources.getQuantityString(R.plurals.alarm_steps, it, it) }
            AlarmTask.SHAKE -> c.resources.getQuantityString(R.plurals.alarm_shakes, a.shakes, a.shakes)
            AlarmTask.SUMS -> c.resources.getQuantityString(R.plurals.alarm_sums, a.sums, a.sums)
            else -> name(c, task)
        }
    }

    fun list(c: Context, run: AlarmRun): String = run.tasks.indices.joinToString(", ") { amount(c, run, it) }
}

internal object AlarmIcons {
    private fun icon(vararg rows: String) = rows.joinToString("\n")

    val CODE = icon("XXXX...XXXX", "X..X.X.X..X", "X..X...X..X", "XXXX.X.XXXX", ".....X.....", "X.XX.XX.X.X", ".....X..X..", "XXXX..X.XX.", "X..X.X...X.", "X..X..XX..X", "XXXX.X.X.XX")
    val CAMERA = icon("...........", "...XXXX....", ".XXXXXXXXX.", "XXX.....XXX", "XX..XXX..XX", "XX.XX.XX.XX", "XX.X...X.XX", "XX.XX.XX.XX", "XX..XXX..XX", "XXX.....XXX", ".XXXXXXXXX.")
    val SUMS = icon("..X........", "..X....XXX.", "XXXXX......", "..X........", "..X........", "...........", "X...X......", ".X.X...XXX.", "..X........", ".X.X...XXX.", "X...X......")
}

internal class AlarmBar(context: Context, private val color: Int, private val track: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    var share = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        paint.color = track
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(box, r, r, paint)
        if (share <= 0f) return
        paint.color = color
        box.right = maxOf(height.toFloat(), width * share.coerceAtMost(1f))
        canvas.drawRoundRect(box, r, r, paint)
    }
}

internal class AlarmKit(val context: Context, val ink: Int = Color.WHITE, val paper: Int = Color.BLACK, val accent: Int = Style.ACCENT_ON_DARK, val onAccent: Int = Style.INK_ON_LIGHT) {

    fun faint(alpha: Int) = ColorUtils.setAlphaComponent(ink, alpha)

    fun text(words: CharSequence, size: Float, color: Int = ink, bold: Boolean = false, thin: Boolean = false, lines: Int = 4) = TextView(context, null, 0, R.style.TextSmall).apply {
        text = words
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
        setShadowLayer(0f, 0f, 0f, 0)
        typeface = when {
            thin -> Typeface.create("sans-serif-thin", Typeface.NORMAL)
            bold -> Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            else -> Typeface.DEFAULT
        }
        if (thin) includeFontPadding = false
    }

    fun icon(grid: String, color: Int, dp: Int) = View(context).apply {
        background = StatIcons.drawable(grid, color, dp.dpToPx())
        layoutParams = LinearLayout.LayoutParams(dp.dpToPx(), dp.dpToPx())
    }

    fun button(words: String, filled: Boolean, onTap: () -> Unit) = text(words, Style.TEXT_TITLE, if (filled) onAccent else ink, bold = true, lines = 2).apply {
        background = GradientDrawable().apply {
            cornerRadius = 100.dpToPx().toFloat()
            if (filled) setColor(accent) else setStroke(1.dpToPx(), faint(130))
        }
        minHeight = 48.dpToPx()
        setPadding(16.dpToPx(), 8.dpToPx(), 16.dpToPx(), 8.dpToPx())
        setOnClickListener { onTap() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 10.dpToPx() }
    }

    fun bar(color: Int = accent) = AlarmBar(context, color, faint(35)).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 12.dpToPx()).apply { topMargin = 18.dpToPx(); marginStart = 16.dpToPx(); marginEnd = 16.dpToPx() }
    }

    fun column(vararg views: View) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        views.forEach { addView(it) }
    }

    fun View.gap(dp: Int): View = apply {
        val p = layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        p.topMargin = dp.dpToPx()
        layoutParams = p
    }

    fun page(middle: View, bottom: View?, background: android.graphics.drawable.Drawable? = null) = FrameLayout(context).apply {
        setBackgroundColor(paper)
        background?.let { this.background = it }
        val side = 22.dpToPx()
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(side, 24.dpToPx(), side, 20.dpToPx())
            addView(android.widget.ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                isFillViewport = true
                addView(FrameLayout(context).apply { addView(middle, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)) })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            bottom?.let { addView(it) }
        })
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            val edge = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(edge.left, edge.top, edge.right, edge.bottom)
            insets
        }
        doOnAttach { ViewCompat.requestApplyInsets(it) }
    }

    fun framed(view: View, dp: Int, edge: Int) = FrameLayout(context).apply {
        val round = 14.dpToPx().toFloat()
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) = outline.setRoundRect(0, 0, v.width, v.height, round)
        }
        addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        foreground = GradientDrawable().apply { cornerRadius = round; setStroke(3.dpToPx(), edge) }
        layoutParams = LinearLayout.LayoutParams(dp.dpToPx(), dp.dpToPx())
    }

    fun picture(shades: IntArray, dp: Int) = View(context).apply {
        val pixels = IntArray(shades.size) { shades[it].let { s -> Color.rgb(s, s, s) } }
        background = BitmapDrawable(resources, Bitmap.createBitmap(pixels, PhotoMatch.SIDE, PhotoMatch.SIDE, Bitmap.Config.ARGB_8888))
        layoutParams = LinearLayout.LayoutParams(dp.dpToPx(), dp.dpToPx())
    }

    fun shutter(onTap: () -> Unit) = View(context).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(4.dpToPx(), ink) }
        contentDescription = context.getString(R.string.alarm_take_photo)
        setOnClickListener { onTap() }
        layoutParams = LinearLayout.LayoutParams(56.dpToPx(), 56.dpToPx())
    }

    fun keypad(onKey: (String) -> Unit) = GridLayout(context).apply {
        columnCount = 3
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✓").forEach { key ->
            addView(text(key, Style.TEXT_TITLE, bold = key == "✓").apply {
                contentDescription = when (key) { "⌫" -> context.getString(R.string.action_delete); "✓" -> context.getString(R.string.alarm_done); else -> key }
                background = GradientDrawable().apply { cornerRadius = 10.dpToPx().toFloat(); setStroke(1.dpToPx(), faint(90)) }
                setOnClickListener { onKey(key) }
            }, GridLayout.LayoutParams().apply { width = 66.dpToPx(); height = 46.dpToPx(); setMargins(3.dpToPx(), 3.dpToPx(), 3.dpToPx(), 3.dpToPx()) })
        }
    }
}
