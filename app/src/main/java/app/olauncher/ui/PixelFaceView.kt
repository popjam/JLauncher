package app.olauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.dpToPx

/**
 * One-colour 16x16 pixel face. [mood] is 0 (happy) to 4 (sad); the mouth and colour change with it.
 * Set [look] instead for one of the mascot's looks in popups ([Mascot]): its own eyes, brows and mouth.
 */
class PixelFaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val paint = Paint().apply { isAntiAlias = false }

    var mood: Int = MoodStore.NEUTRAL
        set(value) {
            field = value.coerceIn(0, 4)
            paint.color = moodColor(context, field)
            invalidate()
        }

    /** Starts as [mood]'s; set it after [mood], which resets it, for a stat's own colours. */
    var color: Int
        get() = paint.color
        set(value) {
            paint.color = value
            invalidate()
        }

    /** The mascot's look: drawn instead of [mood]'s face when set */
    var look: Look? = null
        set(value) {
            field = value
            if (value != null) paint.color = value.color
            invalidate()
        }

    /** A face of its own: [features] (eyes, brows, mouth) as a 16x16 grid of '#'s inside the outline, in [color] */
    class Look(val features: List<String>, val color: Int)

    init {
        mood = MoodStore.NEUTRAL
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val default = 32.dpToPx()
        setMeasuredDimension(
            resolveSize(default, widthMeasureSpec),
            resolveSize(default, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom)
        // Whole-pixel cells keep the edges crisp
        val cell = (size / GRID).coerceAtLeast(1)
        val left = paddingLeft + (width - paddingLeft - paddingRight - cell * GRID) / 2f
        val top = paddingTop + (height - paddingTop - paddingBottom - cell * GRID) / 2f

        fun dot(x: Int, y: Int) = canvas.drawRect(
            left + x * cell, top + y * cell, left + (x + 1) * cell, top + (y + 1) * cell, paint
        )

        val look = look
        if (look != null) {
            RING.forEachIndexed { y, row -> row.forEachIndexed { x, c -> if (c == '#') dot(x, y) } }
            look.features.forEachIndexed { y, row -> row.forEachIndexed { x, c -> if (c == '#') dot(x, y) } }
            return
        }
        OUTLINE.forEachIndexed { y, row ->
            row.forEachIndexed { x, c -> if (c == '#') dot(x, y) }
        }
        MOUTHS[mood].forEach { (y, xs) -> xs.forEach { x -> dot(x, y) } }
    }

    companion object {
        private const val GRID = 16

        private val OUTLINE = listOf(
            ".....######.....",
            "...##......##...",
            "..#..........#..",
            ".#............#.",
            ".#............#.",
            "#..............#",
            "#....#....#....#",
            "#....#....#....#",
            "#..............#",
            "#..............#",
            "#..............#",
            ".#............#.",
            ".#............#.",
            "..#..........#..",
            "...##......##...",
            ".....######.....",
        )

        /** The outline without the eyes, for [look]s, which draw their own */
        private val RING = OUTLINE.mapIndexed { y, row -> if (y == 6 || y == 7) row.replaceRange(5, 6, ".").replaceRange(10, 11, ".") else row }

        // Row -> columns, per mood: smile, small smile, straight, small frown, frown
        private val MOUTHS = listOf(
            mapOf(9 to listOf(4, 11), 10 to listOf(5, 10), 11 to (6..9).toList()),
            mapOf(10 to listOf(4, 11), 11 to (5..10).toList()),
            mapOf(10 to (5..10).toList()),
            mapOf(10 to (5..10).toList(), 11 to listOf(4, 11)),
            mapOf(9 to (6..9).toList(), 10 to listOf(5, 10), 11 to listOf(4, 11)),
        )

        private val COLORS = intArrayOf(
            R.color.moodHappy, R.color.moodMildlyHappy, R.color.moodNeutral, R.color.moodMildlySad, R.color.moodSad
        )

        fun moodColor(context: Context, mood: Int) = ContextCompat.getColor(context, COLORS[mood.coerceIn(0, 4)])

        /**
         * The colour of [face] in a stat's row, [faces] being left to right: its mood colour, or for a
         * [medicine] the leftmost is white (none taken) and the rest go from very light to dark purple.
         */
        fun faceColor(context: Context, face: Int, faces: List<Int>, medicine: Boolean): Int {
            if (!medicine) return moodColor(context, face)
            val place = faces.indexOf(face)
            if (place <= 0) return ContextCompat.getColor(context, R.color.medicineNone)
            // With only one place after the blank one, the middle purple reads best on the daily graph
            val shade = if (faces.size > 2) (place - 1f) / (faces.size - 2) else 0.5f
            return ColorUtils.blendARGB(
                ContextCompat.getColor(context, R.color.medicineLight), ContextCompat.getColor(context, R.color.medicineDark), shade
            )
        }
    }
}
