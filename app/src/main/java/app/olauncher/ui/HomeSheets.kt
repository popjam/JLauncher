package app.olauncher.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.HomeColors
import app.olauncher.helper.HomeLook
import app.olauncher.helper.HomeLooks
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr

internal object HomeSheets {

    private const val CELL_DP = 40

    private fun columns(context: Context) = ((context.resources.displayMetrics.widthPixels - 72.dpToPx()) / CELL_DP.dpToPx()).coerceIn(4, 8)

    private class Swatches(val view: GridLayout, val pick: (String) -> Unit)

    private fun swatches(context: Context, current: String, onPick: (String) -> Unit): Swatches {
        val page = HomeLooks.page(context)
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val grid = GridLayout(context).apply { columnCount = columns(context) }
        val named = HomeColors.NAMES.filterValues { HomeColors.readable(it, page) }
        val shown = (listOf(HomeColors.AUTO to HomeColors.AUTO) + named.toList() +
            if (current != HomeColors.AUTO && current !in named.values) listOf(current to current) else emptyList())
        val cells = shown.map { (name, value) ->
            val cell = TextView(context, null, 0, R.style.TextSmall).apply {
                gravity = Gravity.CENTER
                textSize = Style.TEXT_SMALL
                contentDescription = if (value == HomeColors.AUTO) context.getString(R.string.home_auto) else name
                if (value == HomeColors.AUTO) {
                    text = "A"
                    setTextColor(ink)
                }
            }
            grid.addView(cell, GridLayout.LayoutParams().apply {
                width = CELL_DP.dpToPx() - 8.dpToPx()
                height = CELL_DP.dpToPx() - 8.dpToPx()
                setMargins(4.dpToPx(), 4.dpToPx(), 4.dpToPx(), 4.dpToPx())
            })
            value to cell
        }
        fun mark(chosen: String) = cells.forEach { (value, cell) ->
            cell.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(HomeColors.value(value) ?: ColorUtils.setAlphaComponent(ink, 30))
                if (value == chosen) setStroke(3.dpToPx(), ink)
            }
            cell.isSelected = value == chosen
        }
        cells.forEach { (value, cell) ->
            cell.setOnClickListener {
                mark(value)
                onPick(value)
            }
        }
        mark(current)
        return Swatches(grid, ::mark)
    }

    fun pickColor(context: Context, title: String, current: String, onPick: (String) -> Unit) {
        lateinit var sheet: Sheet
        val picks = swatches(context, current) {
            sheet.dismiss()
            if (it != current) onPick(it)
        }
        sheet = Sheet(context).setMascot(Mascot.SETTINGS).setTitle(title).setView(centred(context, picks.view)).setNegativeButton(R.string.cancel, null)
        sheet.show()
    }

    private fun centred(context: Context, vararg views: View) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        views.forEachIndexed { i, view ->
            addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (i > 0) topMargin = 12.dpToPx()
            })
        }
    }

    fun appIcon(context: Context, pkg: String, user: String, label: String, onChange: () -> Unit) {
        val key = HomeLooks.appKey(pkg, user)
        val saved = HomeLooks.apps(context)[key] ?: HomeLook.AppIcon()
        var look = saved
        val page = HomeLooks.page(context)
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val side = CELL_DP.dpToPx()
        val inset = 8.dpToPx()
        val icons = GridLayout(context).apply { columnCount = columns(context) }
        val own = AppIcons.builtIn(pkg, label)?.name
        val cells = ArrayList<Pair<String?, View>>()
        fun drawn(name: String?) = AppLooks.of(context, look.copy(icon = name, grid = if (name == null) look.grid else null), pkg, label, page) {}
        fun draw() = cells.forEach { (name, cell) ->
            val it = drawn(name)
            val picture = StatIcons.drawable(it.grid, it.color, side - 2 * inset, liftDark = false)
            val on = if (name == null) look.icon == null || look.icon == own else look.icon == name
            cell.background = android.graphics.drawable.LayerDrawable(arrayOf(GradientDrawable().apply {
                cornerRadius = Style.radiusSmall
                setColor(ColorUtils.setAlphaComponent(ink, if (on) 40 else 0))
                if (on) setStroke(2.dpToPx(), ink)
            }, picture)).apply { setLayerInset(1, inset, inset, inset, inset) }
            cell.isSelected = on
        }
        (listOf<String?>(null) + AppIcons.ALL.map { it.name }.filter { it != own }).forEach { name ->
            val cell = View(context).apply {
                contentDescription = name ?: label
                setOnClickListener {
                    look = look.copy(icon = name, grid = if (name == null && look.icon != null) saved.grid else if (name == null) look.grid else null)
                    draw()
                }
            }
            icons.addView(cell, GridLayout.LayoutParams().apply { width = side; height = side })
            cells += name to cell
        }
        val colors = swatches(context, look.color ?: HomeColors.AUTO) {
            look = look.copy(color = it.takeIf { c -> c != HomeColors.AUTO })
            draw()
        }
        val views = mutableListOf<View>(icons, colors.view)
        if (HomeLooks.counts(context) && app.olauncher.helper.Spending.isEnabled(context)) views += androidx.appcompat.widget.SwitchCompat(context).apply {
            setText(R.string.home_count_this_app)
            setTextColor(ink)
            textSize = Style.TEXT_BODY
            switchPadding = 16.dpToPx()
            isChecked = look.count
            setOnCheckedChangeListener { _, on -> look = look.copy(count = on) }
        }
        draw()
        fun keep(next: HomeLook.AppIcon) {
            HomeLooks.setApp(context, key, next)
            onChange()
        }
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(label).setView(centred(context, *views.toTypedArray()))
            .setNeutralButton(R.string.reset) { _, _ -> keep(HomeLook.AppIcon()) }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.done) { _, _ -> keep(look) }
            .show()
    }
}
