package app.olauncher.ui.t3ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.t3.T3Added
import app.olauncher.t3.T3Drafts
import app.olauncher.ui.StatIcons
import app.olauncher.ui.T3PageIcons
import kotlin.concurrent.thread

internal class OverlayStrip(context: Context, actions: List<HoldAction>, private val onOpen: (T3Added) -> Unit, private val onRemove: (T3Added) -> Unit) : LinearLayout(context) {

    private val tiles = LinearLayout(context).apply { orientation = HORIZONTAL; clipChildren = false; clipToPadding = false }
    private val scroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; addView(tiles) }
    private val buttons = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val spread = actions.size * BUTTON + (actions.size - 1) * GAP
    private var shown: List<T3Added> = emptyList()
    private val pictures = HashMap<String, Bitmap>()

    init {
        gravity = Gravity.CENTER_VERTICAL
        actions.forEachIndexed { i, a ->
            buttons.addView(ImageView(context).apply {
                contentDescription = a.label()
                scaleType = ImageView.ScaleType.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(T3Colors.CIRCLE) }
                setImageDrawable(StatIcons.drawable(a.icon, HoldMenu.colorOf(a), 20.dpToPx()))
                setOnClickListener { a.run() }
            }, LayoutParams(BUTTON.dpToPx(), BUTTON.dpToPx()).apply { if (i > 0) marginStart = GAP.dpToPx() })
        }
        addView(scroll)
        addView(buttons)
        place(0)
    }

    private fun place(count: Int) {
        val room = resources.displayMetrics.widthPixels / resources.displayMetrics.density - SIDES - spread
        val beside = count * (TILE + CROSS_OUT + GAP) <= room
        orientation = if (beside) HORIZONTAL else VERTICAL
        scroll.visibility = if (count == 0) View.GONE else View.VISIBLE
        scroll.layoutParams = if (beside) LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) else LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        buttons.layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            if (!beside) { topMargin = GAP.dpToPx(); gravity = Gravity.END }
        }
        if (count == 0) gravity = Gravity.CENTER_VERTICAL or Gravity.END else gravity = Gravity.CENTER_VERTICAL
    }

    fun show(files: List<T3Added>) {
        if (files == shown) return
        val more = files.size > shown.size
        shown = files
        pictures.keys.retainAll(files.map { it.id }.toSet())
        tiles.removeAllViews()
        files.forEach { tiles.addView(tile(it)) }
        place(files.size)
        if (more) scroll.post { scroll.fullScroll(View.FOCUS_RIGHT) }
    }

    private fun tile(a: T3Added): View = FrameLayout(context).apply {
        val image = ImageView(context).apply {
            contentDescription = a.name
            clipToOutline = true
            background = GradientDrawable().apply { cornerRadius = 5.dpToPx().toFloat(); setColor(T3Colors.CIRCLE) }
            foreground = GradientDrawable().apply { cornerRadius = 5.dpToPx().toFloat(); setStroke((1.5f * resources.displayMetrics.density).toInt(), T3Colors.AMBER) }
            setOnClickListener { onOpen(a) }
        }
        if (a.kind == T3Added.Kind.IMAGE && a.path != null) {
            image.scaleType = ImageView.ScaleType.CENTER_CROP
            load(a, image)
        } else {
            image.scaleType = ImageView.ScaleType.CENTER
            image.setImageDrawable(StatIcons.drawable(T3PageIcons.of(a), T3Colors.AMBER, 20.dpToPx()))
        }
        addView(image, FrameLayout.LayoutParams(TILE.dpToPx(), TALL.dpToPx(), Gravity.BOTTOM or Gravity.START))
        addView(FrameLayout(context).apply {
            contentDescription = context.getString(R.string.t3s_remove_picture)
            addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(T3Colors.RED) }
                setImageDrawable(StatIcons.drawable(ComposeBar.CLEAR, Color.WHITE, 9.dpToPx(), liftDark = false))
            }, FrameLayout.LayoutParams(18.dpToPx(), 18.dpToPx(), Gravity.TOP or Gravity.END))
            setOnClickListener { onRemove(a) }
        }, FrameLayout.LayoutParams(30.dpToPx(), 30.dpToPx(), Gravity.TOP or Gravity.END))
        layoutParams = LayoutParams((TILE + CROSS_OUT).dpToPx(), (TALL + CROSS_OUT).dpToPx()).apply { marginEnd = GAP.dpToPx() }
    }

    private fun load(a: T3Added, into: ImageView) {
        pictures[a.id]?.let { return into.setImageBitmap(it) }
        val wide = TILE.dpToPx()
        thread(name = "t3-overlay-tile") {
            val small = read(a.path!!, wide) ?: return@thread
            post {
                if (shown.any { it.id == a.id }) {
                    pictures[a.id] = small
                    into.setImageBitmap(small)
                }
            }
        }
    }

    companion object {
        private const val BUTTON = 40
        private const val GAP = 7
        private const val TILE = 34
        private const val TALL = 60
        private const val CROSS_OUT = 7
        private const val SIDES = 40

        fun read(path: String, least: Int): Bitmap? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= least) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
    }
}

internal class OverlayCard(context: Context) : LinearLayout(context) {

    var onSwipeUp: () -> Unit = {}
    var keepsDrag: (Float, Float) -> Boolean = { _, _ -> false }

    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var kept = false

    override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                dragging = false
                kept = keepsDrag(e.rawX, e.rawY)
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                val up = downY - e.rawY
                if (!kept && up > slop * 1.5f && up > 1.5f * kotlin.math.abs(e.rawX - downX)) dragging = true
            }
        }
        return dragging
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        val up = downY - e.rawY
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                dragging = false
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (!dragging && up > slop * 1.5f && up > 1.5f * kotlin.math.abs(e.rawX - downX)) dragging = true
                if (dragging) translationY = -up.coerceAtLeast(0f)
            }
            android.view.MotionEvent.ACTION_UP -> {
                if (dragging && up > ENOUGH.dpToPx()) onSwipeUp()
                settle()
            }
            android.view.MotionEvent.ACTION_CANCEL -> settle()
        }
        return true
    }

    private fun settle() {
        dragging = false
        animate().translationY(0f).setDuration(140).start()
    }

    private companion object {
        const val ENOUGH = 48
    }
}
