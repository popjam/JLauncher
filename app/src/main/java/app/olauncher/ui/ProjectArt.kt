package app.olauncher.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils

/**
 * The upgraded projects' pixel icons (11x11, like [StatIcons]) and their header banners: the band a
 * page's header sits on, drawn in pixel squares in the project's colours, busiest on the right so the
 * back arrow, icon and name on the left stay clear.
 */
object ProjectArt {

    private fun icon(vararg rows: String) = rows.joinToString("\n")

    /** The goose that's a pipe: head and beak top left, the neck the stem, the body the bowl, smoke rising */
    val GOOSEPIPE = icon(
        ".XX......X.",
        "XXXX....X..",
        "..XX.....X.",
        "..X.....X..",
        "..X........",
        "..X....XXXX",
        "..X....X..X",
        "..XX...X..X",
        "...XXXXXXX.",
        "....X...X..",
        "...XX..XX..",
    )

    /** T3: the letters T and 3 */
    val T3 = icon(
        "...........",
        "...........",
        "XXXXX.XXXX.",
        "..X......X.",
        "..X......X.",
        "..X....XXX.",
        "..X......X.",
        "..X......X.",
        "..X...XXXX.",
        "...........",
        "...........",
    )

    /** A cat's face */
    val CAT = icon(
        "X.........X",
        "XX.......XX",
        "X.XXXXXXX.X",
        "X.........X",
        "X..X...X..X",
        "X..X...X..X",
        "X.........X",
        "X....X....X",
        ".X..X.X..X.",
        "..X.....X..",
        "...XXXXX...",
    )

    /** A phone showing a grid of apps */
    val LAUNCHER = icon(
        "..XXXXXXX..",
        "..X.....X..",
        "..X.X.X.X..",
        "..X.....X..",
        "..X.X.X.X..",
        "..X.....X..",
        "..X.X.X.X..",
        "..X.....X..",
        "..XXXXXXX..",
        "..XXX.XXX..",
        "..XXXXXXX..",
    )

    /** Three zen stones stacked, smallest on top */
    val STONES = icon(
        "....XXX....",
        "...XXXXX...",
        "...........",
        "..XXXXXXX..",
        ".XXXXXXXXX.",
        "..XXXXXXX..",
        "...........",
        ".XXXXXXXXX.",
        "XXXXXXXXXXX",
        "XXXXXXXXXXX",
        ".XXXXXXXXX.",
    )

    /** A pet's egg, with a shine and a spot */
    val EGG = icon(
        "....XXX....",
        "...XXXXX...",
        "..XX.XXXX..",
        "..X.XXXXX..",
        ".XXXXXXXXX.",
        ".XXXXXX.XX.",
        ".XXXXX...X.",
        ".XXXXXX.XX.",
        ".XXXXXXXXX.",
        "..XXXXXXX..",
        "...XXXXX...",
    )

    /** James Massage's light blue (the site's background) */
    const val MASSAGE_BLUE = 0xFFA8CFEB.toInt()

    /** The goose's beak and feet in the logo */
    private const val BEAK = 0xFFE5482A.toInt()

    // --- Banners: each draws over the band already filled with the project's colour ---

    /** How strongly something at [x] shows: faint at the left of the space it has (after the header's text), full from a third of the way in */
    private fun fade(x: Float, r: Rect): Float = ((x - r.left) / (r.width() * 0.33f)).coerceIn(0.15f, 1f)

    private fun shade(color: Int, toWhite: Boolean, amount: Float) = ColorUtils.blendARGB(color, if (toWhite) Color.WHITE else Color.BLACK, amount)

    private fun Paint.with(color: Int, strength: Float): Paint = apply {
        this.color = ColorUtils.setAlphaComponent(color, (Color.alpha(color) * strength).toInt().coerceIn(0, 255))
        style = Paint.Style.FILL
    }

    /** Newsprint: columns of text lines and a headline, ruled across */
    fun newsletter(color: Int): (Canvas, Rect) -> Unit = { canvas, r ->
        val paint = Paint()
        val cell = r.height() / 14f
        val ink = shade(color, false, 0.32f)
        val paper = shade(color, true, 0.3f)
        val lengths = intArrayOf(7, 9, 6, 8, 9, 5, 8, 7, 9, 6)
        // A few columns of type from the right edge leftwards
        var right = r.right - cell * 2
        var column = 0
        while (right - 10 * cell >= r.left) {
            val width = 10
            val left = right - width * cell
            val strength = fade(left, r)
            if (strength > 0f) {
                // A headline over the first column, lines of type under it
                val headline = column % 2 == 0
                var y = r.top + cell * 2
                if (headline) {
                    canvas.drawRect(left, y, right, y + cell * 2, paint.with(paper, strength))
                    y += cell * 3
                }
                var line = column * 3
                while (y + cell <= r.bottom - cell * 2) {
                    val length = lengths[line % lengths.size].coerceAtMost(width)
                    canvas.drawRect(left, y, left + length * cell, y + cell, paint.with(ink, strength * 0.85f))
                    y += cell * 2
                    line++
                }
            }
            right = left - cell * 2
            column++
        }
    }

    /** Pipes along the band, a goose-pipe at the end of them with smoke rising */
    fun goosepipe(color: Int): (Canvas, Rect) -> Unit = { canvas, r ->
        val paint = Paint()
        val cell = r.height() / 14f
        val pipe = shade(color, false, 0.28f)
        val joint = shade(color, false, 0.45f)
        val shine = shade(color, true, 0.35f)
        val goose = 11 * cell
        val gooseLeft = r.right - cell * 2 - goose
        val gooseTop = r.top + (r.height() - goose) / 2
        // The pipe runs into the goose's bowl from the left, along the bottom, with a bend up and back down
        val y = gooseTop + cell * 8
        var x = gooseLeft + cell * 2
        var n = 0
        while (x >= r.left) {
            val strength = fade(x, r)
            val bend = n % 14 in 9..10
            val top = if (bend) y - cell * 3 else y
            canvas.drawRect(x, top, x + cell, y + cell * 2, paint.with(pipe, strength))
            canvas.drawRect(x, top, x + cell, top + cell * 0.5f, paint.with(shine, strength * 0.8f))
            if (n % 7 == 0) canvas.drawRect(x, y - cell * 0.5f, x + cell, y + cell * 2.5f, paint.with(joint, strength))
            x -= cell
            n++
        }
        // The goose-pipe, white with its beak and feet in red, and puffs of smoke above
        StatIcons.draw(canvas, GOOSEPIPE, gooseLeft, gooseTop, goose, Color.WHITE, paint)
        paint.with(BEAK, 1f)
        canvas.drawRect(gooseLeft, gooseTop + cell, gooseLeft + cell * 1.5f, gooseTop + cell * 2, paint)
        canvas.drawRect(gooseLeft + cell * 3, gooseTop + cell * 10, gooseLeft + cell * 5, gooseTop + cell * 11, paint)
        canvas.drawRect(gooseLeft + cell * 7, gooseTop + cell * 10, gooseLeft + cell * 9, gooseTop + cell * 11, paint)
    }

    /** A launcher's grid of app icons, in shades of the colour */
    fun jlauncher(color: Int): (Canvas, Rect) -> Unit = { canvas, r ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cell = r.height() / 14f
        val shades = listOf(shade(color, true, 0.35f), shade(color, false, 0.25f), shade(color, true, 0.6f), shade(color, false, 0.4f), shade(color, true, 0.15f))
        val size = cell * 3
        val gap = cell * 1.5f
        val rows = 3
        val top = r.top + (r.height() - rows * size - (rows - 1) * gap) / 2
        var x = r.right - cell * 2 - size
        var column = 0
        while (x >= r.left) {
            val strength = fade(x, r)
            for (row in 0 until rows) {
                val y = top + row * (size + gap)
                val c = shades[(column * 2 + row * 3) % shades.size]
                canvas.drawRoundRect(RectF(x, y, x + size, y + size), cell * 0.8f, cell * 0.8f, paint.with(c, strength))
            }
            x -= size + gap
            column++
        }
    }

    /** Raked sand (pixel lines across) with cairns of zen stones standing on it, in shades of the blue */
    fun massage(color: Int): (Canvas, Rect) -> Unit = { canvas, r ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cell = r.height() / 14f
        val rake = shade(color, true, 0.35f)
        val stones = listOf(shade(color, false, 0.45f), shade(color, false, 0.3f), shade(color, true, 0.55f), shade(color, false, 0.18f))
        // Raked lines along the bottom half
        var y = r.top + cell * 8
        while (y < r.bottom - cell) {
            var x = r.left.toFloat()
            while (x < r.right) {
                canvas.drawRect(x, y, x + cell, y + cell * 0.5f, paint.with(rake, fade(x, r) * 0.7f))
                x += cell
            }
            y += cell * 2
        }
        // Cairns from the right edge leftwards, of 3, 2 and 4 stones
        val heights = intArrayOf(3, 2, 4, 2, 3)
        var right = r.right - cell * 2
        var n = 0
        while (right - cell * 7 >= r.left) {
            val count = heights[n % heights.size]
            var width = cell * 7
            var bottom = r.top + cell * 11
            val centre = right - cell * 3.5f
            val strength = fade(centre, r)
            for (i in 0 until count) {
                val h = cell * 2.2f
                canvas.drawOval(RectF(centre - width / 2, bottom - h, centre + width / 2, bottom), paint.with(stones[(n + i) % stones.size], strength))
                bottom -= h - cell * 0.2f
                width -= cell * 1.4f
            }
            right -= cell * 10
            n++
        }
    }

    /** A row of cats' faces, some dark, some light */
    fun meowfia(color: Int): (Canvas, Rect) -> Unit = { canvas, r ->
        val paint = Paint()
        val cell = r.height() / 16f
        val size = 11 * cell
        val top = r.top + (r.height() - size) / 2
        val dark = shade(color, false, 0.4f)
        val light = shade(color, true, 0.45f)
        var x = r.right - cell * 2 - size
        var n = 0
        while (x >= r.left) {
            val strength = fade(x, r)
            // Every other cat sits a little lower
            StatIcons.draw(canvas, CAT, x, top + (if (n % 2 == 1) cell else -cell), size, ColorUtils.setAlphaComponent(if (n % 3 == 1) light else dark, (255 * strength).toInt()), paint)
            x -= size + cell * 3
            n++
        }
    }

    /** A row of eggs on the olive band, some dark, some light, every other one tilted lower */
    fun tama(color: Int): (Canvas, Rect) -> Unit = { canvas, r ->
        val paint = Paint()
        val cell = r.height() / 16f
        val size = 11 * cell
        val top = r.top + (r.height() - size) / 2
        val dark = shade(color, false, 0.4f)
        val light = shade(color, true, 0.45f)
        var x = r.right - cell * 2 - size
        var n = 0
        while (x >= r.left) {
            val strength = fade(x, r)
            StatIcons.draw(canvas, EGG, x, top + (if (n % 2 == 1) cell else -cell), size, ColorUtils.setAlphaComponent(if (n % 3 == 1) light else dark, (255 * strength).toInt()), paint)
            x -= size + cell * 3
            n++
        }
    }

    /**
     * The band behind a header: [color] in rounded corners of [radius], with [banner] drawn over it,
     * right of [clearUntil] (the end of the header's text, set once it's laid out)
     */
    class BannerDrawable(private val color: Int, private val radius: Float, private val banner: (Canvas, Rect) -> Unit) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@BannerDrawable.color }
        private val clip = Path()
        private val space = Rect()

        var clearUntil = 0
            set(value) {
                if (field != value) {
                    field = value
                    invalidateSelf()
                }
            }

        override fun draw(canvas: Canvas) {
            val r = bounds
            if (r.isEmpty) return
            clip.reset()
            clip.addRoundRect(RectF(r), radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clip)
            canvas.drawRect(r, paint)
            // Nothing drawn until the header's text is laid out, so it never shows through it
            space.set(maxOf(r.left, clearUntil), r.top, r.right, r.bottom)
            if (clearUntil > 0 && space.width() > 0) {
                canvas.clipRect(space)
                banner(canvas, space)
            }
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
