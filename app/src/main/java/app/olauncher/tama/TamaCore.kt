package app.olauncher.tama

import android.content.Context
import android.content.SharedPreferences
import app.olauncher.BuildConfig
import app.olauncher.data.Prefs
import java.io.File

/**
 * Which Tama core a process runs: [TamaCore] chooses it once from the process name. The launcher's own process runs
 * the main core (`libtama.so`, saves in `filesDir/tama`); `:tamaexp` (TamaExpActivity) runs the experimental one
 * (`libtama_exp.so`, saves in `filesDir/tama-exp`) with display preferences of its own, so the two never share a
 * live pet, a save or a preference file the other writes.
 */
class TamaCoreConfig(
    /** The native library to load (without `lib` and `.so`) */
    val library: String,
    /** The save folder under `filesDir` */
    val dir: String,
    /** The preferences file the Tama display options live in */
    val prefsFile: String,
    /** The Arrangement's preferences file (orders and hidden rows of the folders) */
    val arrangementFile: String,
    /** The Play page's folder path */
    val playPath: String,
    val isMain: Boolean,
)

object TamaCore {
    /** The experimental process's name suffix (AndroidManifest: `android:process=":tamaexp"`) */
    const val EXP_PROCESS = ":tamaexp"

    val MAIN = TamaCoreConfig("tama", "tama", Prefs.FILE_NAME, "arrangement", "tama/play", isMain = true)
    val EXP = TamaCoreConfig("tama_exp", "tama-exp", "tama_exp", "arrangement_exp", "tama/experimental", isMain = false)

    /** The core for a process called [processName] (null or unknown: the main one) */
    fun forProcess(processName: String?): TamaCoreConfig = if (processName?.endsWith(EXP_PROCESS) == true) EXP else MAIN

    /** This process's core */
    val current: TamaCoreConfig by lazy { forProcess(processName()) }

    val isMain: Boolean get() = current.isMain

    /** Whether the experimental core was built into this APK (a `tama.exp.dir` checkout was there) */
    val available: Boolean get() = BuildConfig.HAS_TAMA_EXP

    private fun processName(): String? = runCatching {
        String(File("/proc/self/cmdline").readBytes()).substringBefore('\u0000').trim()
    }.getOrNull()

    private const val SEEDED = "seeded"
    private val SEED_KEYS = listOf("TAMA_THEME", "TAMA_VIBRATE", "TAMA_DETAILED_ICONS", "TAMA_MINI_SCREEN", "TAMA_MINI_CORNER", "TAMA_SPEED")

    /**
     * The Tama display options' preferences: JLauncher's own in the main process; in the experimental one a file of its
     * own, seeded once from the main file's display values (theme, vibration, icons, floating screen) and never written back
     */
    fun prefs(context: Context): SharedPreferences {
        val config = current
        val prefs = context.getSharedPreferences(config.prefsFile, 0)
        if (!config.isMain && !prefs.getBoolean(SEEDED, false)) synchronized(this) {
            if (!prefs.getBoolean(SEEDED, false)) {
                val main = context.getSharedPreferences(Prefs.FILE_NAME, 0)
                val edit = prefs.edit()
                SEED_KEYS.forEach { key ->
                    when (val v = main.all[key]) {
                        is Boolean -> edit.putBoolean(key, v)
                        is Int -> edit.putInt(key, v)
                        is String -> edit.putString(key, v)
                    }
                }
                edit.putBoolean(SEEDED, true).apply()
            }
        }
        return prefs
    }
}
