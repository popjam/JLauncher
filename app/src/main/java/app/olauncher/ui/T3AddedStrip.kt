package app.olauncher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.T3Added
import app.olauncher.ui.t3ui.T3Colors
import kotlin.concurrent.thread

/**
 * The images and files added to a draft, as small squares in a row that scrolls sideways: an image's picture, a file's pixel
 * icon. Tap opens one ([onOpen]), hold takes it out ([onRemove]). Used by the quick sheet, the New update page and a summary's
 * reply box. Hidden while nothing is added.
 */
class T3AddedStrip(context: Context) : HorizontalScrollView(context) {

    var onOpen: (T3Added) -> Unit = {}
    var onRemove: (T3Added) -> Unit = {}

    private val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private var shown: List<T3Added> = emptyList()

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        clipToPadding = false
        addView(row)
        visibility = GONE
    }

    /** Draws [files] (skills are left out); [hidden] keeps the strip away while something covers it */
    fun show(files: List<T3Added>, hidden: Boolean = false) {
        val list = files.filter { !it.isSkill }
        visibility = if (list.isEmpty() || hidden) GONE else VISIBLE
        if (list == shown) return
        shown = list
        row.removeAllViews()
        val size = SIZE.dpToPx()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        for (a in list) {
            val square = FrameLayout(context).apply {
                background = GradientDrawable().apply { cornerRadius = Style.radiusSmall; setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, 90)) }
                clipToOutline = true
                outlineProvider = ViewOutlineProvider.BACKGROUND
                contentDescription = a.name
                setOnClickListener { onOpen(a) }
                setOnLongClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onRemove(a)
                    true
                }
            }
            val image = ImageView(context).apply { scaleType = if (a.kind == T3Added.Kind.IMAGE) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.CENTER }
            if (a.kind == T3Added.Kind.IMAGE) thumb(a, image, size) else image.setImageDrawable(StatIcons.drawable(T3PageIcons.FILE, T3Colors.AMBER, 24.dpToPx()))
            square.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            row.addView(square, LinearLayout.LayoutParams(size, size).apply { marginEnd = 10.dpToPx() })
        }
    }

    companion object {
        const val SIZE = 52

        private val thumbs = LruCache<String, Bitmap>(24)
        private val main = Handler(Looper.getMainLooper())

        /** An image's square, read small off the main thread */
        private fun thumb(a: T3Added, into: ImageView, size: Int) {
            val path = a.path ?: return
            thumbs.get(path)?.let { return into.setImageBitmap(it) }
            thread(name = "t3-added-thumb") {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= size) sample *= 2
                val bmp = runCatching { BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) }.getOrNull() ?: return@thread
                main.post {
                    thumbs.put(path, bmp)
                    into.setImageBitmap(bmp)
                }
            }
        }
    }
}
