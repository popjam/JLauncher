package app.olauncher.ui

import android.content.Context
import android.graphics.Typeface
import android.widget.LinearLayout
import android.widget.TextView
import app.olauncher.R
import app.olauncher.helper.WhatsNew
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.AutoInstallRules
import app.olauncher.t3.T3AutoInstall

object WhatsNewSheet {

    private const val PREFS = "whats_new"
    private const val SHOWN_FOR = "shownFor"
    private const val SEEN = "seen"
    private const val ASSET = "whats_new.md"

    fun entries(context: Context): List<WhatsNew.Entry> =
        runCatching { context.assets.open(ASSET).bufferedReader().use { WhatsNew.parse(it.readText()) } }.getOrDefault(emptyList())

    fun seen(context: Context): Set<String>? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).let { if (it.contains(SEEN)) it.getStringSet(SEEN, emptySet()).orEmpty().toSet() else null }

    fun showIfUpdated(context: Context) {
        if (Sheet.anyShown()) return
        val pkg = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull() ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stamp = pkg.lastUpdateTime
        if (prefs.getLong(SHOWN_FOR, 0L) == stamp) return
        val told = T3AutoInstall.sheet(context)
        if (told == AutoInstallRules.Sheet.LATER) return
        val entries = entries(context)
        val freshInstall = pkg.firstInstallTime == pkg.lastUpdateTime
        val seen = seen(context)
        val points = if (freshInstall || told == AutoInstallRules.Sheet.SKIP) emptyList() else WhatsNew.toShow(entries, seen)
        prefs.edit()
            .putLong(SHOWN_FOR, stamp)
            .putStringSet(SEEN, WhatsNew.allKeys(entries) + seen.orEmpty())
            .apply()
        if (points.isNotEmpty()) show(context, points)
    }

    fun show(context: Context, points: List<String>) {
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            points.forEach { point ->
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 6.dpToPx(), 0, 6.dpToPx())
                    addView(text(context, ink, "•").apply { setPadding(0, 0, 12.dpToPx(), 0) })
                    addView(text(context, ink, point), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                })
            }
        }
        Sheet(context)
            .setMascot(Mascot.SUCCESS)
            .staysOnHome()
            .setTitle(R.string.whats_new_title)
            .setView(list)
            .setPositiveButton(R.string.okay, null)
            .show()
    }

    private fun text(context: Context, ink: Int, value: String) = TextView(context).apply {
        text = value
        textSize = 22f
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        setTextColor(ink)
        setLineSpacing(0f, 1.05f)
    }
}
