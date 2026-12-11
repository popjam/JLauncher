package app.olauncher.tama

import android.content.Context
import app.olauncher.data.Prefs

/** The Play page's switches (in the tools drawer and on Settings › Projects › Tama); kept with JLauncher's settings, so backed up */
object TamaOptions {
    private const val VIBRATE = "TAMA_VIBRATE"
    private const val DETAILED = "TAMA_DETAILED_ICONS"

    private fun prefs(context: Context) = context.getSharedPreferences(Prefs.FILE_NAME, 0)

    /** A short vibration with every button press (on until turned off) */
    fun vibrate(context: Context) = prefs(context).getBoolean(VIBRATE, true)
    fun setVibrate(context: Context, on: Boolean) = prefs(context).edit().putBoolean(VIBRATE, on).apply()

    /** The menu icons drawn in detail (render_detailed) instead of the device's own */
    fun detailed(context: Context) = prefs(context).getBoolean(DETAILED, false)
    fun setDetailed(context: Context, on: Boolean) = prefs(context).edit().putBoolean(DETAILED, on).apply()

    /** The small game screen floating over the Tools pages (on until turned off) */
    fun mini(context: Context) = prefs(context).getBoolean(MINI, true)
    fun setMini(context: Context, on: Boolean) = prefs(context).edit().putBoolean(MINI, on).apply()

    /** Tools' small game screen's corner: bit 0 right, bit 1 bottom (bottom right until moved) */
    fun miniCorner(context: Context) = prefs(context).getInt(MINI_CORNER, CORNER_RIGHT or CORNER_BOTTOM)
    fun setMiniCorner(context: Context, corner: Int) = prefs(context).edit().putInt(MINI_CORNER, corner).apply()

    /** Tools › Time › Speed: the pet's clock runs this many times real time while a Tama page runs it */
    val SPEEDS = listOf(1, 10, 60, 600, 3600)
    fun speed(context: Context) = prefs(context).getInt(SPEED, 1).takeIf { it in SPEEDS } ?: 1
    fun setSpeed(context: Context, speed: Int) {
        prefs(context).edit().putInt(SPEED, speed).apply()
        TamaNative.setSpeed(speed.toDouble())
    }

    const val CORNER_RIGHT = 1
    const val CORNER_BOTTOM = 2
    private const val MINI = "TAMA_MINI_SCREEN"
    private const val MINI_CORNER = "TAMA_MINI_CORNER"
    private const val SPEED = "TAMA_SPEED"
}
