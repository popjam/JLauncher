package app.olauncher.ui.t3ui

import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import app.olauncher.R
import app.olauncher.data.Prefs

class T3TextContext {
    private var base: Context? = null
    private var scale = 0f
    private var night = 0
    private var wrapped: Context? = null

    fun of(base: Context?): Context? {
        base ?: return null
        val t3 = Prefs(base).t3TextScale
        if (t3 <= 1.01f) return base
        val now = base.resources.configuration
        val fontScale = now.fontScale * t3
        val night = now.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (base === this.base && fontScale == scale && night == this.night) return wrapped
        val config = Configuration(now).apply { this.fontScale = fontScale }
        return ContextThemeWrapper(base, base.theme).apply { applyOverrideConfiguration(config) }.also {
            this.base = base
            scale = fontScale
            this.night = night
            wrapped = it
        }
    }

    companion object {
        val SIZES = listOf(1.0f, 1.15f, 1.3f, 1.5f)
        val NAMES = listOf(R.string.size_normal, R.string.t3_text_15, R.string.t3_text_30, R.string.t3_text_50)

        private val PREFIXES = listOf("t3.", "goosepipe.")

        fun follows(source: String, key: String) =
            if (source == app.olauncher.ui.DataLists.FOLDER) key == "t3" || key.startsWith("t3/") else PREFIXES.any(source::startsWith)

        fun index(scale: Float) = SIZES.indexOfFirst { Math.abs(it - scale) < 0.05f }.coerceAtLeast(0)
    }
}
