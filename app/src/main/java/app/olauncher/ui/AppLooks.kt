package app.olauncher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import app.olauncher.helper.HomeColors
import app.olauncher.helper.HomeLook
import app.olauncher.helper.HomeLooks
import java.util.concurrent.ConcurrentHashMap

object AppLooks {

    class Drawn(val grid: String, val color: Int)

    private const val PREFS = "home_icon_colors"
    private const val GREY = 0xFF90A4AE.toInt()
    private val main = ConcurrentHashMap<String, Int>()
    private val asked = ConcurrentHashMap.newKeySet<String>()
    private val post = Handler(Looper.getMainLooper())

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasIcon(look: HomeLook.AppIcon?, pkg: String, label: String): Boolean =
        look?.grid != null || AppIcons.named(look?.icon) != null || AppIcons.builtIn(pkg, label) != null

    fun gridOf(look: HomeLook.AppIcon?, pkg: String, label: String): String =
        look?.grid ?: AppIcons.named(look?.icon)?.grid ?: AppIcons.builtIn(pkg, label)?.grid ?: AppIcons.letter(label)

    fun of(c: Context, look: HomeLook.AppIcon?, pkg: String, label: String, page: Int, onColor: () -> Unit): Drawn {
        val grid = gridOf(look, pkg, label)
        look?.color?.let { HomeColors.value(it) }?.takeIf { HomeColors.contrast(it, page) >= HomeColors.MIN_CONTRAST }?.let { return Drawn(grid, it) }
        val named = AppIcons.named(look?.icon) ?: AppIcons.builtIn(pkg, label).takeIf { look?.grid == null }
        val auto = named?.let { HomeColors.value(it.color) } ?: mainColor(c, pkg, onColor)
        return Drawn(grid, HomeLooks.fitted(auto, page))
    }

    private fun mainColor(c: Context, pkg: String, onColor: () -> Unit): Int {
        main[pkg]?.let { return it }
        val saved = prefs(c)
        if (saved.contains(pkg)) return saved.getInt(pkg, GREY).also { main[pkg] = it }
        if (pkg.isNotEmpty() && asked.add(pkg)) {
            val app = c.applicationContext
            HomeFragment.homeAppsCheck.execute {
                val color = runCatching { read(app, pkg) }.getOrNull()
                if (color != null) {
                    main[pkg] = color
                    saved.edit().putInt(pkg, color).apply()
                    post.post(onColor)
                }
            }
        }
        return GREY
    }

    private fun read(c: Context, pkg: String): Int {
        val icon = c.packageManager.getApplicationIcon(pkg)
        val side = 40
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, side, side)
        icon.draw(Canvas(bitmap))
        val pixels = IntArray(side * side).also { bitmap.getPixels(it, 0, side, 0, 0, side, side) }
        bitmap.recycle()
        return dominant(pixels)
    }

    fun dominant(pixels: IntArray): Int {
        val weight = FloatArray(12)
        val sums = Array(12) { FloatArray(3) }
        val hsv = FloatArray(3)
        pixels.forEach { p ->
            if (p ushr 24 < 128) return@forEach
            val r = p shr 16 and 0xFF
            val g = p shr 8 and 0xFF
            val b = p and 0xFF
            hsv(r, g, b, hsv)
            if (hsv[1] < 0.25f || hsv[2] < 0.2f) return@forEach
            val bin = (hsv[0] / 30f).toInt().coerceIn(0, 11)
            val w = hsv[1] * hsv[2]
            weight[bin] += w
            sums[bin][0] += r * w
            sums[bin][1] += g * w
            sums[bin][2] += b * w
        }
        val best = weight.indices.maxByOrNull { weight[it] } ?: return GREY
        if (weight[best] < pixels.size * 0.02f) return GREY
        fun channel(i: Int) = (sums[best][i] / weight[best]).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
    }

    private fun hsv(r: Int, g: Int, b: Int, out: FloatArray) {
        val most = maxOf(r, g, b)
        val least = minOf(r, g, b)
        val span = (most - least).toFloat()
        out[2] = most / 255f
        out[1] = if (most == 0) 0f else span / most
        out[0] = when {
            span == 0f -> 0f
            most == r -> ((g - b) / span * 60 + 360) % 360
            most == g -> (b - r) / span * 60 + 120
            else -> (r - g) / span * 60 + 240
        }
    }

    fun hex(color: Int) = String.format("#%06X", color and 0xFFFFFF)

    fun row(c: Context, apps: HomeLook.Apps, pkg: String, user: String, shortcut: Boolean, label: String, locked: Boolean, onColor: () -> Unit): HomeAppView.Row {
        val page = HomeLooks.page(c)
        val textColor = textColor(apps, page)
        val own = if (shortcut || pkg.isEmpty()) null else HomeLooks.apps(c)[HomeLooks.appKey(pkg, user)]
        val drawn = if (!apps.icons || label.isEmpty()) null else of(c, own, if (shortcut) "" else pkg, label, page, onColor)
        val color = when {
            drawn == null -> Color.TRANSPARENT
            else -> oneColor(apps, page) ?: drawn.color
        }
        val count = if (locked || shortcut || own?.count == false || !HomeLooks.counts(c)) null
            else app.olauncher.helper.NotificationCounts.text(app.olauncher.helper.NotificationCounts.of(pkg, user.ifEmpty { android.os.Process.myUserHandle().toString() }))
        return HomeAppView.Row(drawn?.grid, color, textColor, count, apps.iconSize / 100f, apps.textSize / 100f, apps.rowTap == HomeLook.TAP_OPEN, indent = apps.icons)
    }

    private fun textColor(apps: HomeLook.Apps, page: Int): Int? = HomeColors.value(apps.textColor)?.takeIf { HomeColors.contrast(it, page) >= HomeColors.MIN_CONTRAST }

    private fun oneColor(apps: HomeLook.Apps, page: Int): Int? =
        if (apps.iconColors == HomeLook.ONE) HomeColors.drawn(apps.iconColor, page, if (page == Color.WHITE) Color.BLACK else Color.WHITE) else null

    class ListLook(c: Context) {
        private val page = HomeLooks.page(c)
        private val apps = HomeLooks.look(c).apps
        private val looks = HomeLooks.apps(c)
        private val text = textColor(apps, page)
        private val one = oneColor(apps, page)

        fun row(c: Context, pkg: String, user: String, shortcut: Boolean, label: String, locked: Boolean, note: String?, onColor: () -> Unit): HomeAppView.Row {
            val drawn = when {
                label.isEmpty() -> null
                shortcut -> of(c, null, "", label, page, onColor)
                else -> of(c, looks[HomeLooks.appKey(pkg, user)], pkg, label, page, onColor)
            }
            val ink = text ?: if (page == Color.WHITE) Color.BLACK else Color.WHITE
            return HomeAppView.Row(if (locked) StatIcons.LOCK else drawn?.grid, if (locked) ink else one ?: drawn?.color ?: Color.TRANSPARENT, text, note,
                apps.iconSize / 100f, apps.textSize / 100f, tapWhole = true, indent = true)
        }
    }
}
