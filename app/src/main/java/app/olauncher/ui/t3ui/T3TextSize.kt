package app.olauncher.ui.t3ui

import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import app.olauncher.R
import app.olauncher.data.Prefs

/**
 * T3 text size (phone only): T3's thread pages, quiz pages and the Personal Assistant sheet scale their text by
 * [Prefs.t3TextScale] on top of the main Text size. Only text (sp) grows; icons, gaps and buttons (dp) stay.
 *
 * A T3 fragment hands out a context whose font scale is multiplied ([of]) from `getContext()`, so every view it
 * builds in code (and everything built from those views' contexts) reads its sp sizes through it.
 */
class T3TextContext {
    private var base: Context? = null
    private var scale = 0f
    private var wrapped: Context? = null

    fun of(base: Context?): Context? {
        base ?: return null
        val t3 = Prefs(base).t3TextScale
        if (t3 <= 1.01f) return base
        val fontScale = base.resources.configuration.fontScale * t3
        if (base === this.base && fontScale == scale) return wrapped
        val config = Configuration(base.resources.configuration).apply { this.fontScale = fontScale }
        return ContextThemeWrapper(base, base.theme).apply { applyOverrideConfiguration(config) }.also {
            this.base = base
            scale = fontScale
            wrapped = it
        }
    }

    companion object {
        val SIZES = listOf(1.0f, 1.15f, 1.3f, 1.5f)
        val NAMES = listOf(R.string.size_normal, R.string.t3_text_15, R.string.t3_text_30, R.string.t3_text_50)

        fun index(scale: Float) = SIZES.indexOfFirst { Math.abs(it - scale) < 0.05f }.coerceAtLeast(0)
    }
}
