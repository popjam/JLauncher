package app.olauncher.ui

import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.updatePadding
import app.olauncher.R
import app.olauncher.helper.dpToPx

// The settings pages' one list: rows split by thin lines, small capital labels over groups, no panels.
// Settings, Lockdown, its lists and the Newsletter's settings all build their pages from these.

/** One thing on a settings page */
internal sealed class SettingItem

/** Small capitals over the rows after it ("Rules", "More") */
internal class SettingLabel(val text: String) : SettingItem()

/** A view of its own among the rows: a list entry with a bar, a big status line, buttons. [key] finds it again. */
internal class SettingView(val view: View, val key: String? = null) : SettingItem()

/**
 * A setting: [title] on the left, what it is now on the right as [control] shows it, [about] shown on
 * hold (and searched). [key] is unique on its page, so search can open the page at it.
 *
 * - [level]: indented under the setting it depends on, a thin line down the left for each level.
 * - [enabled]: false greys it out and taps do nothing (holding still explains), as for a setting
 *   whose parent is off.
 * - [locked]: lockdown blocks what it opens; it's greyed, says Locked, and holding says why.
 * - [danger]: a red action (Delete, Reset), put last on its page; it still asks first.
 * - [faded]: an Add row, or a value that's only the default.
 * - [note]: a line of small text under the title (what a device blocks, a search result's page).
 */
internal data class SettingRow(
    val key: String,
    val title: String,
    val about: String,
    val value: String? = null,
    val control: Control = Control.Value,
    val level: Int = 0,
    val enabled: Boolean = true,
    val locked: Boolean = false,
    val danger: Boolean = false,
    val faded: Boolean = false,
    val note: String? = null,
    val valueColor: Int? = null,
    val valueLines: Int = 1,
    val noteFits: Boolean = false,
    val icon: String? = null,
    val color: Int? = null,
    val hold: List<HoldList.Action> = emptyList(),
    val thing: RowThing? = null,
    val valueThing: RowThing? = null,
    val onTap: (() -> Unit)? = null,
) : SettingItem()

/** How a row shows its value and takes a tap */
internal sealed class Control {
    /** The value as plain text, if any; a tap does [SettingRow.onTap] */
    object Value : Control()

    /** The value, if any, and ›: a tap opens a page */
    object Opens : Control()

    /** On or off; a tap anywhere on the row flips it */
    class Switch(val on: Boolean, val inPlace: Boolean = false, val onChange: (Boolean) -> Unit) : Control()

    /** Two or three short choices side by side, the [selected] one filled */
    class Segment(val options: List<String>, val selected: Int, val onPick: (Int) -> Unit) : Control()

    /**
     * Choices shown as small pictures with a label under each ([Chip]), [columns] to a row, under the
     * row's title; the [selected] one outlined and tinted in the accent
     */
    class Chips(val chips: List<Chip>, val selected: Int, val columns: Int, val onPick: (Int) -> Unit) : Control()

    /** Four or five choices: the [selected] one in the accent, a tap moves to the next */
    class Cycle(val options: List<String>, val selected: Int, val onPick: (Int) -> Unit) : Control()

    /**
     * A button for each device, each tapped on its own and filled while it's on; a null leaves its
     * place empty, so the buttons line up down a list
     */
    class Devices(val buttons: List<DeviceButton?>) : Control()

    class Number(val value: Double?, val min: Double, val max: Double, val decimals: Int = 0, val onClear: (() -> Unit)? = null,
                 val onSet: (Double) -> Unit) : Control()

    class Slider(val value: Int, val min: Int, val max: Int, val step: Int = 1, val words: (Int) -> String = { it.toString() },
                 val onMove: ((Int) -> Unit)? = null, val onChange: (Int) -> Unit) : Control()

    class Colour(val color: Int?, val onPick: (Int) -> Unit) : Control()
}

/**
 * One of [Control.Chips]' choices: its [label], and [draw], which draws its picture in the rect given
 * (the picture's part that shows the choice in the first colour, the rest's outline in the second)
 */
internal class Chip(val label: String, val draw: (android.graphics.Canvas, android.graphics.RectF, Int, Int) -> Unit)

/** One of [Control.Devices]' buttons */
internal class DeviceButton(val label: String, val on: Boolean, val icon: String? = null, val onTap: () -> Unit)

/** What [settingsList] made: the list, and each row's view by its key */
internal class RenderedList(val view: LinearLayout, val rows: Map<String, View>)

/**
 * The page's groups of rows as bubbles, like a card page's cards: each label ([SettingLabel]) starts a
 * bubble headed by it, rows before the first label go in one without a heading. Rows in a bubble are
 * split by thin lines.
 */
internal fun CardPageFragment.settingsList(items: List<SettingItem>): RenderedList {
    val context = requireContext()
    if (app.olauncher.helper.Lists.on(context)) return plainSettings(items)
    val rows = linkedMapOf<String, View>()
    val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    app.olauncher.helper.SettingsPages.groups(items) { (it as? SettingLabel)?.text }.forEach { (label, groupItems) ->
        val bubble = settingsBubble(label)
        list.addView(bubble)
        if (groupItems.isEmpty()) return@forEach
        val into = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            dividerDrawable = rowDivider()
            showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        }
        bubble.addView(into)
        groupItems.forEach { item ->
            when (item) {
                is SettingRow -> settingRowView(item).also { into.addView(it); rows[item.key] = it }
                is SettingView -> {
                    (item.view.parent as? ViewGroup)?.removeView(item.view)
                    into.addView(item.view)
                    item.key?.let { rows[it] = item.view }
                }
                else -> {}
            }
        }
    }
    return RenderedList(list, rows)
}

/**
 * A settings bubble: a real card ([CardPageFragment.Card]), so it follows Settings › Cards (title style,
 * size and side) like every page's cards, headed by [title] if any, for rows to go in ([addView] puts
 * them in the card's body). Not moved by holding its title; without a title it's the bubble alone.
 */
internal fun CardPageFragment.settingsBubble(title: String?): LinearLayout {
    val card = Card(title.orEmpty())
    // Laid out by the caller, not in the page's card column, and never dragged
    cards.removeView(card.root)
    cardKeys.remove(card.root)
    card.titleView.setOnTouchListener(null)
    card.scene.visibility = View.GONE
    val root = card.root
    root.setPadding(root.paddingLeft, if (title.isNullOrEmpty()) 6.dpToPx() else root.paddingTop, root.paddingRight, 6.dpToPx())
    if (title.isNullOrEmpty()) card.headerRow.visibility = View.GONE
    else (card.headerRow.layoutParams as? LinearLayout.LayoutParams)?.let {
        // The first row's own top padding sits it under the header
        it.bottomMargin = if (card.dividerTitle) 2.dpToPx() else 4.dpToPx()
        card.headerRow.layoutParams = it
    }
    root.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        setMargins(12.dpToPx(), 12.dpToPx(), 12.dpToPx(), 0)
    }
    return root
}

/** A [SettingRow] as a view: across, so a [HoldList] can put its tick first */
internal fun CardPageFragment.settingRowView(row: SettingRow): LinearLayout {
    val context = requireContext()
    val accent = Style.accent(darkPage)
    val active = row.enabled && !row.locked
    val about = if (row.locked) getString(R.string.info_locked_by_lockdown) else row.about
    if (row.control is Control.Chips) return chipsRow(row, row.control, active, about)
    return LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = 48.dpToPx()
        setBackgroundResource(android.R.drawable.list_selector_background)
        var switch: SwitchCompat? = null
        val tap: (() -> Unit)? = when {
            !active -> null
            row.control is Control.Switch && row.control.inPlace -> ({
                switch?.toggle()
                row.control.onChange(switch?.isChecked ?: !row.control.on)
            })
            row.control is Control.Switch -> ({ row.control.onChange(!row.control.on) })
            row.control is Control.Cycle -> ({ row.control.onPick((row.control.selected + 1).mod(row.control.options.size)) })
            else -> row.onTap
        }
        if (tap != null) setOnClickListener { tap() }
        if (about.isNotBlank()) setOnLongClickListener { explainSetting(this, row.title, about); true }
        // A line down the left for each level it's under, joining it to the setting it belongs to
        for (l in 1..row.level) addView(View(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = 1.dpToPx().toFloat()
                setColor(faint(70))
            }
        }, LinearLayout.LayoutParams(2.dpToPx(), ViewGroup.LayoutParams.MATCH_PARENT).apply {
            marginStart = if (l == 1) 6.dpToPx() else 12.dpToPx()
            if (l == row.level) marginEnd = 12.dpToPx()
        })
        val dim = if (active) 1f else 0.4f
        val words = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 13.dpToPx(), 0, 13.dpToPx())
            alpha = dim
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = row.title
                textSize = Style.TEXT_BODY
                setTextColor(if (row.danger) Style.DANGER else faint(if (row.faded) 150 else if (row.level == 0) 255 else 230))
                if (row.level == 0 && !row.faded) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            })
            if (row.note != null) addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = row.note
                textSize = Style.TEXT_SMALL
                setTextColor(faint(150))
                updatePadding(top = 2.dpToPx())
            })
        }
        addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fun valueText(text: String, color: Int) = TextView(context, null, 0, R.style.TextSmall).apply {
            this.text = text
            textSize = Style.TEXT_BODY
            setTextColor(color)
            maxLines = row.valueLines
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.END
            maxWidth = (resources.displayMetrics.widthPixels * 0.45f).toInt()
            updatePadding(left = 12.dpToPx())
            alpha = dim
        }
        val control = row.control
        val value = if (row.locked) getString(R.string.locked) else row.value
        when {
            row.locked -> addView(valueText(value.orEmpty(), faint(215)))
            control is Control.Switch -> {
                if (value != null) addView(valueText(value, faint(170)))
                addView(settingSwitch(control.on, active).also { switch = it }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = 12.dpToPx()
                })
            }
            control is Control.Segment -> addView(segment(control, active).apply { alpha = dim },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = 12.dpToPx() })
            control is Control.Cycle -> addView(valueText(control.options.getOrElse(control.selected) { "" }, accent))
            control is Control.Devices -> control.buttons.forEach { button ->
                addView(deviceButton(button, active), LinearLayout.LayoutParams(58.dpToPx(), 32.dpToPx()).apply { marginStart = 6.dpToPx() })
            }
            else -> {
                if (value != null) addView(valueText(value, row.valueColor ?: if (row.danger) Style.DANGER else faint(if (row.faded) 150 else 215)))
                if (control is Control.Opens) addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = "›"
                    textSize = Style.TEXT_TITLE
                    setTextColor(faint(130))
                    alpha = dim
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    updatePadding(left = 12.dpToPx(), bottom = 2.dpToPx())
                })
            }
        }
    }
}

/** A [Control.Chips] row: its title, then the chips in a grid of equal columns (a short last row doesn't stretch) */
private fun CardPageFragment.chipsRow(row: SettingRow, control: Control.Chips, active: Boolean, about: String): LinearLayout {
    val context = requireContext()
    val dim = if (active) 1f else 0.4f
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 13.dpToPx(), 0, 13.dpToPx())
        setOnLongClickListener { explainSetting(this, row.title, about); true }
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = row.title
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            alpha = dim
            setOnLongClickListener { explainSetting(this, row.title, about); true }
        })
        chipGrid(this, control, active, dim) { explainSetting(it, row.title, about) }
    }
}

internal fun CardPageFragment.chipGrid(into: LinearLayout, control: Control.Chips, active: Boolean, dim: Float, onHold: ((View) -> Unit)?) {
    val context = requireContext()
    val accent = Style.accent(darkPage)
    control.chips.chunked(control.columns).forEachIndexed { r, chunk ->
        into.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            (0 until control.columns).forEach { c ->
                val i = r * control.columns + c
                val chip = chunk.getOrNull(c)
                val view = if (chip == null) View(context) else chipView(chip, i == control.selected, accent).apply {
                    alpha = dim
                    if (active) setOnClickListener { if (i != control.selected) control.onPick(i) }
                    if (onHold != null) setOnLongClickListener { onHold(into); true }
                }
                addView(view, LinearLayout.LayoutParams(0, 54.dpToPx(), 1f).apply { if (c > 0) marginStart = 8.dpToPx() })
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = 8.dpToPx()
        })
    }
}

/** A chip: its picture (a mini card) over its label, outlined; picked, outlined and tinted in the accent */
private fun CardPageFragment.chipView(chip: Chip, selected: Boolean, accent: Int): View {
    val context = requireContext()
    val ink = ink
    val outline = faint(140)
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            cornerRadius = 12.dpToPx().toFloat()
            if (selected) {
                setStroke(2.dpToPx(), accent)
                setColor(ColorUtils.setAlphaComponent(accent, 36))
            } else setStroke(1.dpToPx(), faint(55))
        }
        contentDescription = chip.label + if (selected) ", " + getString(R.string.on) else ""
        addView(object : View(context) {
            private val box = android.graphics.RectF()
            override fun onDraw(canvas: android.graphics.Canvas) {
                box.set(1f, 1f, width - 1f, height - 1f)
                chip.draw(canvas, box, if (selected) accent else ink, outline)
            }
        }, LinearLayout.LayoutParams(44.dpToPx(), 28.dpToPx()))
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = chip.label
            textSize = 11.5f
            isSingleLine = true
            gravity = Gravity.CENTER
            setTextColor(if (selected) ink else faint(170))
            if (selected) setTypeface(typeface, Typeface.BOLD)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 4.dpToPx() })
    }
}

/** A switch in the accent, flipped by tapping its row rather than itself */
internal fun CardPageFragment.settingSwitch(on: Boolean, active: Boolean, dim: Float = 0.4f) = SwitchCompat(requireContext()).apply {
    isChecked = on
    isClickable = false
    isFocusable = false
    isEnabled = active
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    val accent = Style.accent(darkPage)
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    thumbTintList = ColorStateList(states, intArrayOf(accent, ColorUtils.blendARGB(ink, panelColor, 0.35f)))
    trackTintList = ColorStateList(states, intArrayOf(ColorUtils.setAlphaComponent(accent, 110), faint(60)))
    if (!active) alpha = dim
}

/** The options side by side in a thin outline, the selected one filled with the accent */
private fun CardPageFragment.segment(control: Control.Segment, active: Boolean): LinearLayout {
    val context = requireContext()
    val accent = Style.accent(darkPage)
    val onAccent = Style.inkOn(darkPage)
    val radius = Style.radiusSmall
    return LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        background = GradientDrawable().apply {
            cornerRadius = radius
            setStroke(1.dpToPx(), faint(70))
        }
        setPadding(2.dpToPx(), 2.dpToPx(), 2.dpToPx(), 2.dpToPx())
        control.options.forEachIndexed { i, option ->
            val selected = i == control.selected
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = option
                textSize = Style.TEXT_SMALL
                maxLines = 1
                setTextColor(if (selected) onAccent else faint(200))
                if (selected) {
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    background = GradientDrawable().apply {
                        cornerRadius = radius - 2.dpToPx()
                        setColor(accent)
                    }
                }
                setPadding(10.dpToPx(), 5.dpToPx(), 10.dpToPx(), 5.dpToPx())
                contentDescription = option + if (selected) ", " + getString(R.string.on) else ""
                if (active) setOnClickListener { if (!selected) control.onPick(i) }
            })
        }
    }
}

/** A device's button: filled with the accent while on, outlined while off; none keeps the place empty */
private fun CardPageFragment.deviceButton(button: DeviceButton?, active: Boolean): View {
    val context = requireContext()
    if (button == null) return View(context)
    val accent = Style.accent(darkPage)
    return TextView(context, null, 0, R.style.TextSmall).apply {
        text = button.label
        textSize = Style.TEXT_SMALL
        maxLines = 1
        gravity = Gravity.CENTER
        setTextColor(if (button.on) Style.inkOn(darkPage) else faint(190))
        if (button.on) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        background = GradientDrawable().apply {
            cornerRadius = Style.radiusSmall
            if (button.on) setColor(accent) else setStroke(1.dpToPx(), faint(80))
        }
        contentDescription = button.label + if (button.on) ", " + getString(R.string.on) else ", " + getString(R.string.off)
        if (active) setOnClickListener { button.onTap() } else alpha = 0.4f
    }
}

/** Draws the eye to [row] for a moment, once it's scrolled into view: as search opens a page at it */
internal fun CardPageFragment.highlightRow(row: View) {
    val accent = Style.accent(darkPage)
    row.post {
        if (!row.isAttachedToWindow) return@post
        row.requestRectangleOnScreen(android.graphics.Rect(0, -row.height, row.width, row.height * 2), false)
        val shade = GradientDrawable().apply { cornerRadius = Style.radiusSmall }
        val before = row.background
        row.background = shade
        ValueAnimator.ofInt(90, 0).apply {
            startDelay = 700
            duration = 1300
            addUpdateListener { shade.setColor(ColorUtils.setAlphaComponent(accent, it.animatedValue as Int)) }
            doOnEnd { row.background = before }
            shade.setColor(ColorUtils.setAlphaComponent(accent, 90))
            start()
        }
    }
}

private fun ValueAnimator.doOnEnd(action: () -> Unit) = addListener(object : android.animation.AnimatorListenerAdapter() {
    override fun onAnimationEnd(animation: android.animation.Animator) = action()
})
