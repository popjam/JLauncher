package app.olauncher.helper

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import androidx.appcompat.app.AppCompatDelegate
import app.olauncher.data.BackupManager
import app.olauncher.data.Prefs

object HomeLooks {

    const val PREFS = "home_look"
    const val LAYOUT = "layout"
    const val APP_ICONS = "apps"
    const val DRAWINGS = "drawings"
    const val NAME = "name"
    const val COUNTS = "counts"
    const val DETAILS = "widgetDetails"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile private var kept: Triple<HomeLook.Layout, String?, HomeLook.Look>? = null
    @Volatile private var keptApps: Pair<String?, Map<String, HomeLook.AppIcon>>? = null

    fun layout(c: Context): HomeLook.Layout = HomeLook.Layout.of(prefs(c).getString(LAYOUT, null)) ?: HomeLook.Layout.FACE_RIGHT

    fun classic(c: Context) = layout(c) == HomeLook.Layout.CLASSIC

    fun setLayout(c: Context, layout: HomeLook.Layout) = save(c) { putString(LAYOUT, layout.id) }

    fun look(c: Context): HomeLook.Look = lookOf(c, layout(c))

    fun lookOf(c: Context, asked: HomeLook.Layout): HomeLook.Look {
        val layout = asked.takeIf { it != HomeLook.Layout.CLASSIC } ?: HomeLook.Layout.FACE_RIGHT
        val saved = prefs(c).getString(layout.id, null)
        kept?.let { if (it.first == layout && it.second == saved) return it.third }
        return HomeLook.read(layout, saved).also { kept = Triple(layout, saved, it) }
    }

    fun save(c: Context, look: HomeLook.Look) = save(c) {
        if (HomeLook.changed(look).isEmpty()) remove(look.layout.id) else putString(look.layout.id, HomeLook.write(look))
    }

    fun set(c: Context, key: String, value: String): Boolean {
        save(c, HomeLook.set(look(c), key, value) ?: return false)
        return true
    }

    private fun flag(c: Context, key: String, start: Boolean) = prefs(c).getBoolean(key, start)

    fun showsName(c: Context) = flag(c, NAME, true)
    fun setShowsName(c: Context, on: Boolean) = save(c) { putBoolean(NAME, on) }
    fun counts(c: Context) = flag(c, COUNTS, false)
    fun setCounts(c: Context, on: Boolean) = save(c) { putBoolean(COUNTS, on) }
    fun details(c: Context) = flag(c, DETAILS, false)
    fun setDetails(c: Context, on: Boolean) = save(c) { putBoolean(DETAILS, on) }

    fun apps(c: Context): Map<String, HomeLook.AppIcon> {
        val saved = prefs(c).getString(APP_ICONS, null)
        keptApps?.let { if (it.first == saved) return it.second }
        return HomeLook.readApps(saved).also { keptApps = saved to it }
    }

    fun appKey(pkg: String, user: String) = HomeLook.appKey(pkg, user, android.os.Process.myUserHandle().toString())

    @Synchronized
    fun setApp(c: Context, key: String, icon: HomeLook.AppIcon?) {
        val apps = apps(c).toMutableMap()
        if (icon == null || icon.own) apps.remove(key) else apps[key] = icon
        save(c) { if (apps.isEmpty()) remove(APP_ICONS) else putString(APP_ICONS, HomeLook.writeApps(apps)) }
    }

    fun drawings(c: Context, key: String): List<IconRules.Drawing> = IconRules.readDrawings(prefs(c).getString(DRAWINGS, null))[key].orEmpty()

    @Synchronized
    fun remember(c: Context, key: String, drawing: IconRules.Drawing) {
        val all = IconRules.readDrawings(prefs(c).getString(DRAWINGS, null)).toMutableMap()
        all[key] = IconRules.remember(all[key].orEmpty(), drawing)
        save(c) { putString(DRAWINGS, IconRules.writeDrawings(all)) }
    }

    private inline fun save(c: Context, change: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs(c).edit().apply(change).apply()
        BackupManager.requestSync(c)
    }

    fun page(c: Context): Int {
        val dark = when (Prefs(c).appTheme) {
            AppCompatDelegate.MODE_NIGHT_YES -> true
            AppCompatDelegate.MODE_NIGHT_NO -> false
            else -> c.applicationContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        return if (dark) Color.BLACK else Color.WHITE
    }

    fun fitted(color: Int, page: Int): Int {
        var c = color
        val ink = if (page == Color.WHITE) Color.BLACK else Color.WHITE
        repeat(12) {
            if (HomeColors.contrast(c, page) >= HomeColors.MIN_CONTRAST) return c
            c = androidx.core.graphics.ColorUtils.blendARGB(c, ink, 0.15f)
        }
        return c
    }
}
