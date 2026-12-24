package app.olauncher.ui

import android.content.Context
import androidx.core.content.ContextCompat
import app.olauncher.R
import app.olauncher.t3.T3Moods

enum class Mascot {
    RESTRICTIVE, WARNING, SETTINGS, QUESTION, SUCCESS, CHECK_IN;

    fun mood(asks: Boolean): String? = when (this) {
        RESTRICTIVE -> "locked"
        WARNING -> "needs-you"
        QUESTION -> if (asks) "needs-you" else T3Moods.NORMAL
        SETTINGS -> T3Moods.NORMAL
        SUCCESS -> "landed"
        CHECK_IN -> null
    }

    fun look(context: Context, darkPage: Boolean): PixelFaceView.Look? = when (this) {
        RESTRICTIVE -> PixelFaceView.Look(STERN, ContextCompat.getColor(context, R.color.moodSad))
        WARNING -> PixelFaceView.Look(WORRIED, Style.WARNING)
        SETTINGS -> PixelFaceView.Look(SMALL_SMILE, if (darkPage) 0xFFA8A8A8.toInt() else 0xFF7A7A7A.toInt())
        QUESTION -> PixelFaceView.Look(WONDERING, Style.inkOn(!darkPage))
        SUCCESS -> PixelFaceView.Look(BEAMING, Style.accent(darkPage))
        CHECK_IN -> null
    }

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
