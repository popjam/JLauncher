package app.olauncher.tama

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Color

/**
 * The Tama screen's themes: each a pair of colours for the LCD's [off] and [on] pixels, plus the colour of
 * the Play page's button [ring]s ([ringOutlined]: the ring takes [off] with a thin [ring] outline, for Paper
 * and Sharp, whose dark rings wouldn't show on a black page). [edge]: whether the screen shows its edge
 * against the page (not for JLauncher's black themes).
 *
 * Everything drawn from the game (the Play page's screen, the encyclopedia's screenshots, sprites and icons)
 * is a 1-bit image coloured with the current theme at display time: [colors] for packed bits, [filter] for a
 * black-and-white drawable or bitmap, [tint] for a bitmap copy.
 */
enum class TamaTheme(val key: String, val label: String, val off: Int, val on: Int, val ring: Int, val ringOutlined: Boolean = false, val edge: Boolean = true) {
    OLIVE("olive", "Olive", 0xFFE7ECD6.toInt(), 0xFF232B21.toInt(), TamaColors.OLIVE),
    JLAUNCHER("jlauncher", "JLauncher", 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), edge = false),
    JLAUNCHER_DIM("jlauncher_dim", "JLauncher dim", 0xFF000000.toInt(), 0xFF9E9E9E.toInt(), 0xFF9E9E9E.toInt(), edge = false),
    PAPER("paper", "Paper", 0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(), ringOutlined = true),
    SHARP("sharp", "Sharp", 0xFFC9CCC8.toInt(), 0xFF111111.toInt(), 0xFF111111.toInt(), ringOutlined = true),
    // Coloured screens: a light LCD with dark pixels of the same hue; rings in a mid tone that shows on a black page
    HOT_PINK("hot_pink", "Hot pink", 0xFFFF5CAD.toInt(), 0xFF3A0322.toInt(), 0xFFFF4FA8.toInt()),
    MINT("mint", "Mint", 0xFFA8F0CF.toInt(), 0xFF0D3B2A.toInt(), 0xFF4CCB94.toInt()),
    SKY("sky", "Sky", 0xFF9FD4FF.toInt(), 0xFF0B2747.toInt(), 0xFF4FA6EE.toInt()),
    LEMON("lemon", "Lemon", 0xFFFFE96B.toInt(), 0xFF3D3300.toInt(), 0xFFE6C823.toInt()),
    LAVENDER("lavender", "Lavender", 0xFFCDB6FF.toInt(), 0xFF2A1460.toInt(), 0xFFA184F2.toInt());

    /**
     * A colour filter turning a black-and-white image into this theme: black becomes [on], white [off] (greys
     * in between); alpha is kept. Use on an ImageView or a Paint drawing an exported 1-bit PNG.
     */
    fun filter(): ColorMatrixColorFilter {
        fun scale(off: Int, on: Int) = (off - on) / 255f
        return ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            scale(Color.red(off), Color.red(on)), 0f, 0f, 0f, Color.red(on).toFloat(),
            0f, scale(Color.green(off), Color.green(on)), 0f, 0f, Color.green(on).toFloat(),
            0f, 0f, scale(Color.blue(off), Color.blue(on)), 0f, Color.blue(on).toFloat(),
            0f, 0f, 0f, 1f, 0f,
        )))
    }

    /** A copy of a black-and-white [source] in this theme's colours (dark pixels [on], light [off], transparent kept) */
    fun tint(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val alpha = Color.alpha(p)
            if (alpha == 0) continue
            val dark = (Color.red(p) + Color.green(p) + Color.blue(p)) < 3 * 128
            pixels[i] = ((if (dark) on else off) and 0x00FFFFFF) or (alpha shl 24)
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Packed 1-bit pixels (bit i of [bits]: pixel i, row by row, least significant bit first; 1 is dark) as
     * colours into [out] ([w] x [h])
     */
    fun colors(bits: ByteArray, w: Int, h: Int, out: IntArray) {
        for (i in 0 until w * h) out[i] = if ((bits[i ushr 3].toInt() ushr (i and 7)) and 1 != 0) on else off
    }

    companion object {
        private const val KEY = "TAMA_THEME"
        val DEFAULT = OLIVE

        /** The theme chosen (Olive until one is) */
        fun current(context: Context): TamaTheme {
            val key = TamaCore.prefs(context).getString(KEY, null)
            return entries.firstOrNull { it.key == key } ?: DEFAULT
        }

        fun choose(context: Context, theme: TamaTheme) {
            TamaCore.prefs(context).edit().putString(KEY, theme.key).apply()
            listeners.forEach { it(theme) }
        }

        private val listeners = java.util.concurrent.CopyOnWriteArrayList<(TamaTheme) -> Unit>()

        /** Calls [listener] on the main thread's [choose] whenever the theme changes; remove it with [unwatch] */
        fun watch(listener: (TamaTheme) -> Unit) { listeners += listener }
        fun unwatch(listener: (TamaTheme) -> Unit) { listeners -= listener }
    }
}

/** Tama's own colours outside the screen */
object TamaColors {
    /** The project's olive: banner, folder icons, Olive's rings */
    const val OLIVE = 0xFF7A8B3C.toInt()

    /** The experimental pet's page: a header colour no other Tama page has */
    const val EXPERIMENT = 0xFF8A5CC8.toInt()
}
