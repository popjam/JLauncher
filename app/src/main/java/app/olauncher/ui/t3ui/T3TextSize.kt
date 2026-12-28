package app.olauncher.ui.t3ui

import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import app.olauncher.R
import app.olauncher.data.Prefs

class T3TextContext(private val size: (Prefs) -> Float = { it.t3TextScale }) {
    private var base: Context? = null
    private var scale = 0f
    private var night = 0
    private var wrapped: Context? = null

    fun of(base: Context?): Context? {
        base ?: return null
        val t3 = size(Prefs(base))
        if (t3 <= 1.01f) return base
        val now = base.resources.configuration
        val fontScale = now.fontScale * t3
        val night = now.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (base === this.base && fontScale == scale && night == this.night) return wrapped
        val config = Configuration(now).apply { this.fontScale = fontScale }
        return Scaled(base).apply { applyOverrideConfiguration(config) }.also {
            this.base = base
            scale = fontScale
            this.night = night
            wrapped = it
        }
    }

    private class Scaled(val plain: Context) : ContextThemeWrapper(plain, plain.theme)

    companion object {
        val SIZES = listOf(1.0f, 1.15f, 1.3f, 1.5f)
        val NAMES = listOf(R.string.size_normal, R.string.t3_text_15, R.string.t3_text_30, R.string.t3_text_50)

        fun lists(context: Context): Context = (context as? Scaled)?.plain ?: context

        fun index(scale: Float) = SIZES.indexOfFirst { Math.abs(it - scale) < 0.05f }.coerceAtLeast(0)
    }
}
