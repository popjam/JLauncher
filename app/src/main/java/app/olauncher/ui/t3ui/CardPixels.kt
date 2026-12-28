package app.olauncher.ui.t3ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import android.widget.ImageView
import app.olauncher.helper.dpToPx
import app.olauncher.t3.CardArt
import app.olauncher.t3.CardDrawing
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Avatars
import app.olauncher.t3.T3Moods
import app.olauncher.ui.AvatarNow

internal object CardPixels {

    private const val LETTERS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"

    private val cache = LruCache<CardDrawing, Bitmap>(48)

    private fun color(text: String): Int = (0xFF000000L or text.removePrefix("#").toLong(16)).toInt()

    fun bitmap(drawing: CardDrawing): Bitmap? {
        cache.get(drawing)?.let { return it }
        val wide = drawing.rows.firstOrNull()?.length ?: return null
        val high = drawing.rows.size
        if (wide == 0) return null
        val colors = drawing.colors.map { color(it) }
        val pixels = IntArray(wide * high) { i ->
            val cell = drawing.rows[i / wide].getOrElse(i % wide) { '.' }
            if (cell == '.') 0 else colors.getOrElse(LETTERS.indexOf(cell)) { 0 }
        }
        return Bitmap.createBitmap(pixels, wide, high, Bitmap.Config.ARGB_8888).also { cache.put(drawing, it) }
    }

    fun size(drawing: CardDrawing, dp: Int): Int {
        val cells = drawing.rows.size.coerceAtLeast(1)
        val wanted = dp.dpToPx()
        return if (wanted >= cells) wanted / cells * cells else wanted
    }

    fun image(context: Context, drawing: CardDrawing): ImageView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        bitmap(drawing)?.let { setImageDrawable(BitmapDrawable(context.resources, it).apply { isFilterBitmap = false }) }
    }

    fun icon(context: Context, art: CardArt, name: String, color: Int): ImageView {
        val rows = art.icon(name).map { row -> row.replace('#', 'a') }
        return image(context, CardDrawing(listOf("#%06X".format(color and 0xFFFFFF)), rows))
    }

    private fun drawing(colors: List<Int>, rows: List<String>) = CardDrawing(colors.map { "#%06X".format(it and 0xFFFFFF) }, rows)

    fun character(context: Context, happy: Boolean): CardDrawing {
        val set = AvatarNow.name(context)?.let { T3Avatars.get(context, it) }
        val calm = set?.moods?.get(T3Moods.NORMAL)
        val shown = if (happy) set?.moods?.get("level-1") ?: set?.moods?.get("level-2") ?: calm else calm
        if (shown != null) return drawing(shown.colors, shown.rows)
        val face = app.olauncher.t3.AssistantFace.orDefault(T3AssistantStore.face(context))
        return drawing(face.colors, face.rows)
    }
}
