package app.olauncher.ui

import android.content.Context
import androidx.core.content.ContextCompat
import app.olauncher.R

/**
 * The pixel face that talks to you in every popup ([Sheet]), with a look for what it's saying:
 *
 * - [RESTRICTIVE] lockdown blocks, limits, refusals: red, angled brows, frown
 * - [WARNING] warnings and delete confirmations: amber, wide eyes, wavy mouth
 * - [SETTINGS] setting explanations and pickers, about text: grey, small smile
 * - [QUESTION] plain choices: white (ink), straight mouth, one raised brow
 * - [SUCCESS] done, and the tutorial: accent colour, ^ ^ eyes and a smile
 * - [CHECK_IN] the check-in: the face chosen there, in its mood colour ([Sheet.setMascot] with the face)
 */
enum class Mascot {
    RESTRICTIVE, WARNING, SETTINGS, QUESTION, SUCCESS, CHECK_IN;

    /** This look on a page whose ink is light ([darkPage]) or dark; null for [CHECK_IN], drawn from its mood */
    fun look(context: Context, darkPage: Boolean): PixelFaceView.Look? = when (this) {
        RESTRICTIVE -> PixelFaceView.Look(STERN, ContextCompat.getColor(context, R.color.moodSad))
        WARNING -> PixelFaceView.Look(WORRIED, Style.WARNING)
        SETTINGS -> PixelFaceView.Look(SMALL_SMILE, if (darkPage) 0xFFA8A8A8.toInt() else 0xFF7A7A7A.toInt())
        QUESTION -> PixelFaceView.Look(WONDERING, Style.inkOn(!darkPage))
        SUCCESS -> PixelFaceView.Look(BEAMING, Style.accent(darkPage))
        CHECK_IN -> null
    }

    /** Puts this look (or, for [CHECK_IN], the mood [face]) on [view] */
    fun showOn(view: PixelFaceView, darkPage: Boolean, face: Int = app.olauncher.data.MoodStore.NEUTRAL) {
        val look = look(view.context, darkPage)
        if (look == null) {
            view.look = null
            view.mood = face
        } else view.look = look
    }

    private companion object {
        // 16x16, inside the face's outline (columns 2-13, rows 2-13 are free)
        val STERN = listOf(
            "................",
            "................",
            "................",
            "................",
            "...##......##...",
            ".....#....#.....",
            "................",
            ".....#....#.....",
            ".....#....#.....",
            "................",
            "......####......",
            ".....#....#.....",
            "....#......#....",
            "................",
            "................",
            "................",
        )
        val WORRIED = listOf(
            "................",
            "................",
            "................",
            "................",
            "................",
            "................",
            "....##....##....",
            "....##....##....",
            "................",
            "................",
            "....#..##..#....",
            ".....##..##.....",
            "................",
            "................",
            "................",
            "................",
        )
        val SMALL_SMILE = listOf(
            "................",
            "................",
            "................",
            "................",
            "................",
            "................",
            ".....#....#.....",
            ".....#....#.....",
            "................",
            "................",
            "....#......#....",
            ".....######.....",
            "................",
            "................",
            "................",
            "................",
        )
        val WONDERING = listOf(
            "................",
            "................",
            "................",
            "................",
            "..........##....",
            "................",
            ".....#....#.....",
            ".....#....#.....",
            "................",
            "................",
            ".....######.....",
            "................",
            "................",
            "................",
            "................",
            "................",
        )
        val BEAMING = listOf(
            "................",
            "................",
            "................",
            "................",
            "................",
            "................",
            ".....#....#.....",
            "....#.#..#.#....",
            "................",
            "....#......#....",
            ".....#....#.....",
            "......####......",
            "................",
            "................",
            "................",
            "................",
        )
    }
}
