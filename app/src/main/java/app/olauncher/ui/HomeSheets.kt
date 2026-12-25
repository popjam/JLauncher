package app.olauncher.ui

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.HomeColors
import app.olauncher.helper.HomeLook
import app.olauncher.helper.HomeLooks
import app.olauncher.helper.IconRequests
import app.olauncher.helper.IconRules
import app.olauncher.helper.RowNames
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast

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

    private class Choice(val icon: String?, val drawing: IconRules.Drawing?)

    fun appIcon(context: Context, pkg: String, user: String, label: String, onChange: () -> Unit) {
        val key = HomeLooks.appKey(pkg, user)
        var saved = HomeLooks.apps(context)[key] ?: HomeLook.AppIcon()
        var look = saved
        val page = HomeLooks.page(context)
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val side = CELL_DP.dpToPx()
        val inset = 8.dpToPx()
        val icons = GridLayout(context).apply { columnCount = columns(context) }
        val own = AppIcons.builtIn(pkg, label)?.name
        val cells = ArrayList<Pair<Choice, View>>()
        fun picked(c: Choice) = when {
            c.drawing != null -> look.grid == c.drawing.grid
            c.icon == null -> look.grid == null && (look.icon == null || look.icon == own)
            else -> look.grid == null && look.icon == c.icon
        }
        fun shown(c: Choice) = look.copy(icon = c.icon, grid = c.drawing?.grid,
            color = if (picked(c)) look.color else c.drawing?.color ?: look.color.takeIf { look.grid == null && c.drawing == null })
        fun draw() = cells.forEach { (choice, cell) ->
            val it = AppLooks.of(context, shown(choice), pkg, label, page) {}
            val picture = StatIcons.drawable(it.grid, it.color, side - 2 * inset, liftDark = false)
            val on = picked(choice)
            cell.background = android.graphics.drawable.LayerDrawable(arrayOf(GradientDrawable().apply {
                cornerRadius = Style.radiusSmall
                setColor(ColorUtils.setAlphaComponent(ink, if (on) 40 else 0))
                if (on) setStroke(2.dpToPx(), ink)
            }, picture)).apply { setLayerInset(1, inset, inset, inset, inset) }
            cell.isSelected = on
        }
        val colors = swatches(context, look.color ?: HomeColors.AUTO) {
            look = look.copy(color = it.takeIf { c -> c != HomeColors.AUTO })
            draw()
        }
        fun fill() {
            icons.removeAllViews()
            cells.clear()
            val kept = HomeLooks.drawings(context, key)
            val drawings = listOfNotNull(saved.grid?.takeIf { g -> kept.none { it.grid == g } }?.let { IconRules.Drawing(it, saved.color) }) + kept
            val choices = listOf(Choice(null, null)) + drawings.map { Choice(null, it) } + AppIcons.ALL.filter { it.name != own }.map { Choice(it.name, null) }
            choices.forEachIndexed { i, choice ->
                val cell = View(context).apply {
                    contentDescription = choice.icon ?: if (choice.drawing == null) label else "$label $i"
                    setOnClickListener {
                        look = shown(choice)
                        colors.pick(look.color ?: HomeColors.AUTO)
                        draw()
                    }
                }
                icons.addView(cell, GridLayout.LayoutParams().apply { width = side; height = side })
                cells += choice to cell
            }
            draw()
        }
        val views = mutableListOf<View>(icons, colors.view)
        val request = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        if (pkg != context.packageName) views.add(0, request)
        fun status() {
            request.removeAllViews()
            requestRow(context, request, key, HomeLooks.apps(context)[key]?.grid != null, ink) {
                describe(context, label) { IconRequests.ask(context, pkg, user, label, it) }
            }
        }
        if (HomeLooks.counts(context) && app.olauncher.helper.Spending.isEnabled(context)) views += androidx.appcompat.widget.SwitchCompat(context).apply {
            setText(R.string.home_count_this_app)
            setTextColor(ink)
            textSize = Style.TEXT_BODY
            switchPadding = 16.dpToPx()
            isChecked = look.count
            setOnCheckedChangeListener { _, on -> look = look.copy(count = on) }
        }
        fill()
        status()
        fun keep(next: HomeLook.AppIcon) {
            HomeLooks.setApp(context, key, next)
            onChange()
        }
        val owner = Any()
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(label).setView(centred(context, *views.toTypedArray()))
            .setNeutralButton(R.string.reset) { _, _ -> keep(HomeLook.AppIcon()) }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.done) { _, _ -> keep(look) }
            .setOnDismissListener { IconRequests.unwatch(owner) }
            .show()
        IconRequests.watch(context, owner) {
            val now = HomeLooks.apps(context)[key] ?: HomeLook.AppIcon()
            if (now != saved) {
                if (look == saved) look = now
                saved = now
                colors.pick(look.color ?: HomeColors.AUTO)
                onChange()
            }
            fill()
            status()
        }
    }

    fun rowIcon(context: Context, thing: String, original: String, shown: String, own: Drawable?) {
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val tint = (own as? PixelIcon)?.tint ?: ink
        val key = RowNames.packageOf(context, thing)
        val side = CELL_DP.dpToPx()
        val inset = 8.dpToPx()
        val icons = GridLayout(context).apply { columnCount = columns(context) }
        val saved = RowNames.of(context, thing)?.grid
        var picked = saved
        val cells = ArrayList<Pair<String?, View>>()
        fun draw() = cells.forEach { (grid, cell) ->
            val on = grid == picked
            val picture = if (grid != null) StatIcons.drawable(grid, tint, side - 2 * inset) else (own as? PixelIcon)?.again() ?: StatIcons.drawable(StatIcons.DIAMOND, tint, side - 2 * inset)
            cell.background = android.graphics.drawable.LayerDrawable(arrayOf(GradientDrawable().apply {
                cornerRadius = Style.radiusSmall
                setColor(ColorUtils.setAlphaComponent(ink, if (on) 40 else 0))
                if (on) setStroke(2.dpToPx(), ink)
            }, picture)).apply { setLayerInset(1, inset, inset, inset, inset) }
            cell.isSelected = on
        }
        fun fill() {
            icons.removeAllViews()
            cells.clear()
            val drawings = RowNames.drawings(context, thing).map { it.grid to shown }
            val choices = listOf<Pair<String?, String>>(null to original) + drawings + listOfNotNull(saved?.let { it to shown }) + AppIcons.ALL.map { it.grid to it.name }
            choices.distinctBy { it.first }.forEach { (grid, name) ->
                val cell = View(context).apply {
                    contentDescription = name
                    setOnClickListener {
                        picked = grid
                        draw()
                    }
                }
                icons.addView(cell, GridLayout.LayoutParams().apply { width = side; height = side })
                cells += grid to cell
            }
            draw()
        }
        val request = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        fun status() {
            request.removeAllViews()
            requestRow(context, request, key, RowNames.drawings(context, thing).isNotEmpty(), ink) {
                describe(context, shown) { words -> if (words.isNotBlank()) IconRequests.askRow(context, thing, words) }
            }
        }
        fill()
        status()
        val app = context.applicationContext
        var newest = RowNames.drawings(context, thing).firstOrNull()?.grid
        val owner = Any()
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(shown).setView(centred(context, request, icons))
            .setNeutralButton(R.string.restore) { _, _ -> RowNames.setGrid(app, thing, original, null) }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.done) { _, _ -> RowNames.setGrid(app, thing, original, picked) }
            .setOnDismissListener { IconRequests.unwatch(owner) }
            .show()
        IconRequests.watch(context, owner) {
            RowNames.drawings(context, thing).firstOrNull()?.grid?.takeIf { it != newest }?.let {
                newest = it
                picked = it
            }
            fill()
            status()
        }
    }

    private fun requestRow(context: Context, into: LinearLayout, key: String, again: Boolean, ink: Int, describe: () -> Unit) {
        val ask = IconRequests.of(context, key)
        val wrap = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
        if (ask == null) {
            val linked = app.olauncher.helper.LockdownSync.linked(context)
            into.addView(Sheet.pillButton(context, if (again) R.string.icon_redraw else R.string.icon_draw, boxed = true) {
                if (linked) describe() else context.showToast(context.getString(R.string.icon_not_linked))
            }.apply { alpha = if (linked) 1f else 0.4f }, wrap())
            return
        }
        val state = IconRules.state(ask, System.currentTimeMillis())
        into.addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = when (state) {
                IconRules.State.FAILED -> context.getString(R.string.icon_failed) + ": " + ask.error
                IconRules.State.WAITING -> IconRequests.machine(context)?.let { context.getString(R.string.icon_waiting_for, it) } ?: context.getString(R.string.icon_waiting)
                IconRules.State.DRAWING -> context.getString(R.string.icon_drawing)
                IconRules.State.SENDING -> context.getString(R.string.icon_sending)
            }
            textSize = Style.TEXT_BODY
            gravity = Gravity.CENTER
            setTextColor(ink)
        }, wrap())
        into.addView(LinearLayout(context).apply {
            if (state == IconRules.State.FAILED) addView(Sheet.pillButton(context, R.string.project_retry, boxed = true) { IconRequests.retry(context, key) }, wrap())
            addView(Sheet.pillButton(context, R.string.icon_stop) { IconRequests.cancel(context, key) }, wrap())
        }, wrap())
    }

    private fun describe(context: Context, title: String, onDraw: (String) -> Unit) {
        val words = EditText(context).apply {
            setHint(R.string.icon_description)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 3
            textSize = Style.TEXT_BODY
            filters = arrayOf(InputFilter.LengthFilter(IconRules.WORDS_MAX))
        }
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(title).showKeyboard()
            .setView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(words, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            })
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.icon_draw_go) { _, _ -> onDraw(words.text.toString()) }
            .show()
    }
}
