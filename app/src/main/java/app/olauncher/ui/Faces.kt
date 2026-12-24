package app.olauncher.ui

import android.content.Context
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.helper.dpToPx
import app.olauncher.t3.Avatar
import app.olauncher.t3.AvatarDrawing
import app.olauncher.t3.T3Moods
import kotlin.concurrent.thread
import kotlin.math.roundToInt

object Faces {

    const val ASSISTANT = "assistant"
    const val PLAIN = "plain"
    const val POPUP_DP = 52
    const val SPOT_DP = 36
    const val LINE_DP = 3
    const val LINE_GAP_DP = 2

    private fun avatar(context: Context): Avatar? = runCatching {
        if (Prefs(context).faces == PLAIN) null else AvatarNow.avatar(context)
    }.getOrNull()

    fun popup(context: Context, mascot: Mascot, asks: Boolean = true): AvatarDrawing? =
        mascot.mood(asks)?.let { avatar(context)?.drawing(it) }

    fun levels(context: Context): List<AvatarDrawing>? = avatar(context)?.let { T3Moods.levels(it) }

    fun edge(context: Context, mascot: Mascot, darkPage: Boolean): Int? = when (mascot) {
        Mascot.RESTRICTIVE -> ContextCompat.getColor(context, R.color.moodSad)
        Mascot.WARNING -> Style.WARNING
        Mascot.SUCCESS -> Style.accent(darkPage)
        else -> null
    }

    fun fit(px: Int): Int = (px / AvatarDrawing.SIZE.toFloat()).roundToInt().coerceAtLeast(1) * AvatarDrawing.SIZE

    fun popupSize(): Int = fit(POPUP_DP.dpToPx())

    fun spot(drawn: Boolean, plainDp: Int): LinearLayout.LayoutParams {
        if (!drawn) return LinearLayout.LayoutParams(plainDp.dpToPx(), plainDp.dpToPx())
        val side = fit(SPOT_DP.dpToPx())
        return LinearLayout.LayoutParams(side, side + LINE_DP.dpToPx() + LINE_GAP_DP.dpToPx())
    }

    fun warm(context: Context) {
        val app = context.applicationContext
        thread(name = "faces") { avatar(app) }
    }
}
