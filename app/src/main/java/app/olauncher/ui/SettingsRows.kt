package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import app.olauncher.R
import app.olauncher.helper.Arrangement
import app.olauncher.helper.Lists
import app.olauncher.helper.SettingValues
import app.olauncher.helper.dpToPx
import kotlin.math.abs

internal class OpenSetting {
    var key: String? = null
    var wheel = false
    var row: View? = null
    var ripple: android.graphics.drawable.Drawable? = null
    var under: View? = null
    var typing: (() -> Unit)? = null
        set(value) {
            field = value
            onTyping?.invoke(value != null)
        }
    var typingIn: View? = null
    var onTyping: ((Boolean) -> Unit)? = null
    var typed: Pair<String, String>? = null

    fun letGo() {
        row = null
        ripple = null
        under = null
        typing = null
        typingIn = null
        onTyping = null
    }
}

internal fun CardPageFragment.plainSettings(items: List<SettingItem>): RenderedList {
    val context = requireContext()
    val views = linkedMapOf<String, View>()
    val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val icons = items.any { it is SettingRow && it.icon != null }
    items.forEach { item ->
        when (item) {
            is SettingLabel -> list.addView(settingHeading(item.text))
            is SettingRow -> {
                val thing = RowLooks.setting(this, null, item)
                val shown = RowLooks.named(context, item, thing)
                val row = plainSettingRow(shown, item, thing, icons)
                row.setTag(R.id.rowThing, thing)
                row.setTag(R.id.rowOwnIcon, settingIcon(item))
                list.addView(row)
                views[item.key] = row
                if (openSetting.key == item.key) underOf(item)?.let { openUnder(row, item.key, it, show = false) }
                openSetting.typed?.takeIf { it.first == item.key }?.let { (_, text) ->
                    openSetting.typed = null
                    (item.control as? Control.Number)?.let { typeNumber(row, shown, it, item.color ?: cardColor(), text) }
                }
            }
            is SettingView -> {
                (item.view.parent as? ViewGroup)?.removeView(item.view)
                val side = (StatListFragment.ROW_SIDE_DP - 4).dpToPx()
                val old = item.view.layoutParams as? ViewGroup.MarginLayoutParams
                list.addView(item.view, LinearLayout.LayoutParams(old?.width ?: ViewGroup.LayoutParams.MATCH_PARENT, old?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(side, old?.topMargin ?: 0, side, old?.bottomMargin ?: 0)
                })
                item.key?.let { views[it] = item.view }
            }
        }
    }
    return RenderedList(list, views)
}

private fun CardPageFragment.settingHeading(text: String) = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
    this.text = text
    textSize = Style.TEXT_SMALL
    setTextColor(faint(150))
    setPadding(StatListFragment.ROW_SIDE_DP.dpToPx(), 18.dpToPx(), StatListFragment.ROW_SIDE_DP.dpToPx(), 4.dpToPx())
    ViewCompat.setAccessibilityHeading(this, true)
}

private fun ripple(context: Context): Int =
    TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId

private fun CardPageFragment.settingIcon(row: SettingRow) = row.icon?.let { StatIcons.drawable(it, row.color ?: cardColor(), StatListFragment.ROW_ICON_DP.dpToPx()) }

private fun CardPageFragment.plainSettingRow(row: SettingRow, own: SettingRow, thing: RowThing?, icons: Boolean): LinearLayout {
    val context = requireContext()
    val color = row.color ?: cardColor()
    val active = row.enabled && !row.locked
    val about = if (row.locked) getString(R.string.info_locked_by_lockdown) else row.about
    val side = StatListFragment.ROW_SIDE_DP.dpToPx()
    val iconSize = StatListFragment.ROW_ICON_DP.dpToPx()
    val gap = StatListFragment.ROW_GAP_DP.dpToPx()
    return FlatRow(context, layered = true).apply {
        stacks = true
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = 48.dpToPx()
        setPadding(side, 0, side, 0)
        setBackgroundResource(ripple(context))
        alpha = if (!active) 0.4f else if (row.faded) 0.6f else 1f
        for (l in 1..row.level) addView(View(context).apply { setBackgroundColor(faint(70)) },
            LinearLayout.LayoutParams(2.dpToPx(), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                marginStart = 10.dpToPx()
                if (l == row.level) marginEnd = if (row.icon == null && icons) gap + iconSize / 2 - 1.dpToPx() else gap
            })
        if (row.icon != null || icons && row.level == 0) addView(View(context).apply {
            val icon = if (row.locked) StatIcons.LOCK else row.icon
            icon?.let { background = StatIcons.drawable(it, if (row.locked) ink else if (row.danger) Style.DANGER else color, iconSize) }
        }, LinearLayout.LayoutParams(iconSize, iconSize).apply { marginEnd = gap })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, StatListFragment.ROW_PAD_DP.dpToPx(), 0, StatListFragment.ROW_PAD_DP.dpToPx())
            addView(rowName(context, R.style.TextLarge, lines = 2).apply {
                text = row.title
                textSize = if (row.level == 0) Style.TEXT_TITLE else Style.TEXT_BODY
                setTextColor(if (row.danger) Style.DANGER else ink)
                fit(this)
            })
            if (row.note != null) addView((if (row.noteFits) rowName(context, R.style.TextSmall) else TextView(context, null, 0, R.style.TextSmall)).apply {
                text = row.note
                textSize = Style.TEXT_SMALL
                setTextColor(faint(150))
                updatePadding(top = 2.dpToPx())
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val control = row.control
        var switch: SwitchCompat? = null
        fun value(text: String, tint: Int? = null) = addView(settingValue(context, text, tint, row.valueLines))
        when {
            row.locked -> value(getString(R.string.locked))
            control is Control.Switch -> {
                row.value?.let { value(it, row.valueColor) }
                addView(settingSwitch(control.on, active, 1f).also { switch = it },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = 12.dpToPx() })
            }
            control is Control.Segment -> value(control.options.getOrElse(control.selected) { "" }, if (SettingValues.picking(control.options.size) == SettingValues.Picking.TAP) color else null)
            control is Control.Cycle -> value(control.options.getOrElse(control.selected) { "" }, if (SettingValues.picking(control.options.size) == SettingValues.Picking.TAP) color else null)
            control is Control.Chips -> value(control.chips.getOrNull(control.selected)?.label.orEmpty())
            control is Control.Slider -> value(control.words(control.value))
            control is Control.Number -> value(row.value ?: control.value?.let { SettingValues.raw(it, control.decimals) }.orEmpty())
            control is Control.Colour -> control.color?.let { addView(colourDot(context, it)) } ?: row.value?.let { value(it) }
            control is Control.Devices -> control.buttons.forEachIndexed { i, b -> addView(deviceIcon(b, i, color, active)) }
            else -> row.value?.let { value(it, row.valueColor ?: if (row.danger) Style.DANGER else null) }
        }
        val under = underOf(row)
        val tap: (() -> Unit)? = when {
            !active -> null
            under != null -> ({ toggleUnder(this, row.key, under) })
            control is Control.Switch && control.inPlace -> ({
                switch?.toggle()
                control.onChange(switch?.isChecked ?: !control.on)
            })
            control is Control.Switch -> ({ control.onChange(!control.on) })
            control is Control.Segment -> choiceTap(row.title, control.options, control.selected, control.onPick)
            control is Control.Cycle -> choiceTap(row.title, control.options, control.selected, control.onPick)
            control is Control.Number -> ({ typeNumber(this, row, control, color) })
            control is Control.Devices -> null
            else -> row.onTap
        }
        if (tap != null) setOnClickListener {
            val typing = openSetting.typing
            openSetting.typing = null
            typing?.invoke()
            if (typing == null || isAttachedToWindow) tap()
        }
        if (about.isNotBlank() || row.hold.isNotEmpty() || thing != null) setOnLongClickListener { holdSetting(this, own, about, thing); true }
    }
}

private fun settingValue(context: Context, text: String, tint: Int?, lines: Int) = StatListFragment.valueView(context).apply {
    this.text = text
    if (tint != null) {
        setTextColor(tint)
        alpha = 1f
    }
    if (lines > 1) {
        isSingleLine = false
        maxLines = lines
    }
    ellipsize = TextUtils.TruncateAt.END
    gravity = Gravity.END
    if (lines > 1 || !Lists.on(context)) maxWidth = (resources.displayMetrics.widthPixels * 0.45f).toInt()
}

private fun CardPageFragment.choiceTap(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit): (() -> Unit)? = when (SettingValues.picking(options.size)) {
    SettingValues.Picking.TAP -> if (options.size < 2) null else ({ onPick(SettingValues.next(selected, options.size)) })
    else -> ({
        Sheet(requireContext()).setMascot(Mascot.SETTINGS).setTitle(title)
            .setSingleChoiceItems(options.toTypedArray(), selected) { dialog, which ->
                dialog.dismiss()
                if (which != selected) onPick(which)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    })
}

internal fun CardPageFragment.holdSetting(held: View, row: SettingRow, about: String, thing: RowThing? = null) {
    held.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    val context = requireContext()
    val aboutButton = if (about.isBlank()) null else HoldButton("about", getString(R.string.tama_exp_about), R.drawable.ic_info) { explainSetting(held, RowLooks.name(context, thing, row.title), about) }
    val own = row.hold.map { it.id ?: HoldButtons.look(context, it.label).id }.toSet()
    val names = if (row.danger) emptyList() else RowLooks.actions(held, thing, row.title, row.locked, own)
    val more = (row.hold + names).map { a ->
        val look = HoldButtons.look(context, a.label)
        HoldButton(a.id ?: look.id, look.label, if (a.icon != 0) a.icon else look.icon, a.enabled, a.label, a.stays, a.run)
    }
    val buttons = listOfNotNull(aboutButton) + more
    if (buttons.isEmpty()) return
    HoldRow.show(held, buttons, "settings", (this as? SettingsBaseFragment)?.scrollView(), onHoldAt = null)
}

private fun CardPageFragment.underOf(row: SettingRow): (() -> View)? {
    if (!row.enabled || row.locked) return null
    val color = row.color ?: cardColor()
    fun choices(options: List<String>, selected: Int, onPick: (Int) -> Unit) =
        if (SettingValues.picking(options.size) == SettingValues.Picking.UNDER) ({ choicesUnder(options, selected, color, onPick) }) else null
    return when (val c = row.control) {
        is Control.Segment -> choices(c.options, c.selected, c.onPick)
        is Control.Cycle -> choices(c.options, c.selected, c.onPick)
        is Control.Chips -> ({ chipsUnder(c) })
        is Control.Slider -> ({ sliderUnder(row, c, color) })
        is Control.Colour -> ({ coloursUnder(row, c) })
        else -> null
    }
}

private fun CardPageFragment.toggleUnder(row: View, key: String, make: () -> View) {
    val same = openSetting.key == key && openSetting.under?.parent != null
    closeUnder()
    if (!same) openUnder(row, key, make, show = true)
}

private fun CardPageFragment.closeUnder() {
    (openSetting.under?.parent as? ViewGroup)?.removeView(openSetting.under)
    openSetting.row?.background = openSetting.ripple
    openSetting.row = null
    openSetting.ripple = null
    openSetting.under = null
    openSetting.key = null
    openSetting.wheel = false
}

private fun CardPageFragment.openUnder(row: View, key: String, make: () -> View, show: Boolean) {
    val list = row.parent as? LinearLayout ?: return
    val shade = faint(20)
    val view = make().apply { setBackgroundColor(shade) }
    list.addView(view, list.indexOfChild(row) + 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    openSetting.key = key
    openSetting.row = row
    openSetting.ripple = row.background
    openSetting.under = view
    row.background = LayerDrawable(listOfNotNull(ColorDrawable(shade), row.background).toTypedArray())
    if (show) view.post { if (view.isAttachedToWindow) view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), false) }
}

private fun CardPageFragment.choicesUnder(options: List<String>, selected: Int, color: Int, onPick: (Int) -> Unit): View {
    val context = requireContext()
    val icon = StatListFragment.ROW_ICON_DP.dpToPx()
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        updatePadding(bottom = 6.dpToPx())
        options.forEachIndexed { i, option ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = 44.dpToPx()
                setBackgroundResource(ripple(context))
                setPadding(StatListFragment.ROW_SIDE_DP.dpToPx(), 0, StatListFragment.ROW_SIDE_DP.dpToPx(), 0)
                addView(View(context).apply { setBackgroundColor(faint(70)) }, LinearLayout.LayoutParams(2.dpToPx(), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    marginStart = 10.dpToPx()
                    marginEnd = 16.dpToPx()
                })
                addView(View(context).apply { if (i == selected) background = StatIcons.drawable(StatIcons.CHECK, color, icon) },
                    LinearLayout.LayoutParams(icon, icon).apply { marginEnd = 14.dpToPx() })
                addView(rowName(context, R.style.TextLarge, lines = 2).apply {
                    text = option
                    textSize = Style.TEXT_BODY
                    setTextColor(if (i == selected) color else ink)
                    setPadding(0, 9.dpToPx(), 0, 9.dpToPx())
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                isSelected = i == selected
                contentDescription = option + if (i == selected) ", " + getString(R.string.on) else ""
                setOnClickListener { if (i != selected) onPick(i) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }
}

private fun CardPageFragment.chipsUnder(control: Control.Chips): View = LinearLayout(requireContext()).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(StatListFragment.ROW_SIDE_DP.dpToPx(), 0, StatListFragment.ROW_SIDE_DP.dpToPx(), 12.dpToPx())
    chipGrid(this, control, active = true, dim = 1f, onHold = null)
}

private fun CardPageFragment.sliderUnder(row: SettingRow, control: Control.Slider, color: Int): View = FrameLayout(requireContext()).apply {
    setPadding(StatListFragment.ROW_SIDE_DP.dpToPx(), 0, StatListFragment.ROW_SIDE_DP.dpToPx(), 6.dpToPx())
    addView(SettingSlider(context, color, faint(70), row.title).apply {
        words = control.words
        set(control.value, control.min, control.max, control.step)
        onMove = { v ->
            openSetting.row?.let { valueOf(it) }?.text = control.words(v)
            control.onMove?.invoke(v)
        }
        onDone = { v -> if (v != control.value) control.onChange(v) }
    }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 48.dpToPx()))
}

internal fun CardPageFragment.levelRow(title: String, at: Int, last: Int, words: (Int) -> String, value: (TextView) -> Unit, onMove: (Int) -> Unit, onChange: (Int) -> Unit): View {
    val context = requireContext()
    val side = StatListFragment.ROW_SIDE_DP.dpToPx()
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(side, 8.dpToPx(), side, 0)
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = title
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(StatListFragment.valueView(context).also(value))
        })
        addView(SettingSlider(context, cardColor(), faint(70), title).apply {
            careful = true
            this.words = words
            set(at, 0, last, 1)
            var kept = at
            this.onMove = onMove
            onDone = { v ->
                if (v != kept) {
                    kept = v
                    onChange(v)
                }
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 44.dpToPx()))
    }
}

private fun valueOf(row: View): TextView? = (row as? ViewGroup)?.let { it.getChildAt(it.childCount - 1) } as? TextView

private fun colourDot(context: Context, color: Int) = View(context).apply {
    background = dot(color)
    layoutParams = LinearLayout.LayoutParams(22.dpToPx(), 22.dpToPx()).apply { marginStart = 12.dpToPx() }
}

private fun dot(color: Int) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
}

private fun CardPageFragment.coloursUnder(row: SettingRow, control: Control.Colour): View {
    val context = requireContext()
    val opaque = control.color?.let { ColorUtils.setAlphaComponent(it, 255) }
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        updatePadding(bottom = 8.dpToPx())
        SettingValues.COLOURS.chunked(4).forEach { line ->
            addView(LinearLayout(context).apply {
                setPadding(28.dpToPx(), 0, 28.dpToPx(), 0)
                line.forEach { c ->
                    addView(ColourDot(context, c, c == opaque, ink).apply {
                        contentDescription = getString(R.string.lists_colour_n, SettingValues.COLOURS.indexOf(c) + 1) + if (c == opaque) ", " + getString(R.string.on) else ""
                        setOnClickListener { if (c != opaque) control.onPick(c) }
                    }, LinearLayout.LayoutParams(0, 68.dpToPx(), 1f))
                }
            })
        }
        val slot = FrameLayout(context)
        fun wheel() {
            slot.removeAllViews()
            if (openSetting.wheel) slot.addView(wheelUnder(opaque ?: SettingValues.COLOURS.first(), control))
        }
        addView(StatListFragment.statRow(context, getString(R.string.lists_any_colour), FolderIcons.SLIDERS, row.color ?: cardColor(), null) {
            openSetting.wheel = !openSetting.wheel
            wheel()
            if (openSetting.wheel) slot.post { if (slot.isAttachedToWindow) slot.requestRectangleOnScreen(Rect(0, 0, slot.width, slot.height), false) }
        })
        addView(slot)
        wheel()
    }
}

@SuppressLint("ClickableViewAccessibility")
private fun CardPageFragment.wheelUnder(start: Int, control: Control.Colour): View {
    val context = requireContext()
    val hsv = FloatArray(3).also { Color.colorToHSV(start, it) }
    hsv[2] = hsv[2].coerceAtLeast(DARKEST)
    fun now() = Color.HSVToColor(hsv)
    val wheel = ColorWheelView(context)
    fun show() {
        wheel.knobColor = now()
        openSetting.row?.let { (it as ViewGroup).getChildAt(it.childCount - 1) }?.background = dot(now())
    }
    wheel.setColor(hsv[0], hsv[1])
    wheel.knobColor = start
    wheel.contentDescription = getString(R.string.lists_any_colour)
    wheel.onChange = { hue, saturation ->
        hsv[0] = hue
        hsv[1] = saturation
        show()
    }
    wheel.setOnTouchListener { v, e ->
        v.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) control.onPick(now())
        true
    }
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(StatListFragment.ROW_SIDE_DP.dpToPx(), 8.dpToPx(), StatListFragment.ROW_SIDE_DP.dpToPx(), 4.dpToPx())
        addView(wheel, LinearLayout.LayoutParams(180.dpToPx(), 180.dpToPx()))
        addView(SettingSlider(context, cardColor(), faint(70), getString(R.string.stat_brightness)).apply {
            set((hsv[2] * 100).toInt(), (DARKEST * 100).toInt(), 100, 1)
            words = { "$it%" }
            onMove = {
                hsv[2] = it / 100f
                show()
            }
            onDone = { control.onPick(now()) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 48.dpToPx()).apply { topMargin = 8.dpToPx() })
    }
}

private const val DARKEST = 0.3f

private val DEVICE_ICONS = listOf(StatIcons.PHONE, StatIcons.LAPTOP, StatIcons.TV)

private fun CardPageFragment.deviceIcon(button: DeviceButton?, place: Int, color: Int, active: Boolean): View {
    val context = requireContext()
    val box = LinearLayout.LayoutParams(38.dpToPx(), 48.dpToPx())
    if (button == null) return View(context).apply { layoutParams = box }
    val size = 22.dpToPx()
    return FrameLayout(context).apply {
        layoutParams = box
        setBackgroundResource(ripple(context))
        addView(View(context).apply {
            background = StatIcons.drawable(button.icon ?: DEVICE_ICONS.getOrElse(place) { StatIcons.PHONE }, if (button.on) color else ink, size)
            alpha = if (button.on) 1f else 0.22f
        }, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        contentDescription = button.label + ", " + getString(if (button.on) R.string.on else R.string.off)
        if (active) setOnClickListener { button.onTap() }
    }
}

private fun CardPageFragment.typeNumber(row: LinearLayout, setting: SettingRow, control: Control.Number, color: Int, typed: String? = null) {
    val context = requireContext()
    val old = valueOf(row)?.takeIf { it !is EditText } ?: return
    closeUnder()
    val original = control.value?.let { SettingValues.raw(it, control.decimals) }.orEmpty()
    val box = EditText(context).apply {
        setText(typed ?: original)
        textSize = 19f
        setTextColor(ink)
        isSingleLine = true
        gravity = Gravity.END
        minWidth = 64.dpToPx()
        maxWidth = (resources.displayMetrics.widthPixels * 0.45f).toInt()
        inputType = InputType.TYPE_CLASS_NUMBER or (if (control.decimals > 0) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0) or
            (if (control.min < 0) InputType.TYPE_NUMBER_FLAG_SIGNED else 0)
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        background = null
        foreground = Underline(color)
        setPadding(4.dpToPx(), 4.dpToPx(), 4.dpToPx(), 6.dpToPx())
        contentDescription = setting.title
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    }
    val at = row.indexOfChild(old)
    row.removeView(old)
    row.addView(box, at, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = 12.dpToPx() })
    KeptText.bind(box, "settings|" + setting.key, original)
    val keyboard = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    var done = false
    var seen = false
    lateinit var watch: ViewTreeObserver.OnGlobalLayoutListener
    fun finish() {
        if (done) return
        done = true
        box.viewTreeObserver.removeOnGlobalLayoutListener(watch)
        if (openSetting.typing != null) openSetting.typing = null
        keyboard.hideSoftInputFromWindow(box.windowToken, 0)
        val text = box.text.toString()
        KeptText.forget(context, "settings|" + setting.key)
        if (box.parent === row) {
            row.removeView(box)
            row.addView(old, at)
        }
        if (text.isBlank()) {
            if (original.isNotEmpty()) control.onClear?.invoke()
            return
        }
        val value = SettingValues.typed(text, control.min, control.max, control.decimals) ?: return
        if (value != control.value) control.onSet(value)
    }
    watch = ViewTreeObserver.OnGlobalLayoutListener {
        val shown = ViewCompat.getRootWindowInsets(box)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (shown) seen = true else if (seen && box.hasWindowFocus() && isResumed) box.post { if (box.isAttachedToWindow && isResumed) finish() }
    }
    box.viewTreeObserver.addOnGlobalLayoutListener(watch)
    box.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {}
        override fun onViewDetachedFromWindow(v: View) {
            v.viewTreeObserver.removeOnGlobalLayoutListener(watch)
            if (!done && isResumed) openSetting.typed = setting.key to box.text.toString()
            done = true
        }
    })
    box.setOnEditorActionListener { _, action, _ -> (action == EditorInfo.IME_ACTION_DONE).also { if (it) finish() } }
    openSetting.typingIn = box
    openSetting.typing = { finish() }
    box.requestFocus()
    if (typed == null) box.selectAll() else box.setSelection(box.length())
    box.post { keyboard.showSoftInput(box, 0) }
}

private class Underline(color: Int) : android.graphics.drawable.Drawable() {
    private val paint = Paint().apply { this.color = color }
    override fun draw(canvas: Canvas) = canvas.drawRect(bounds.left.toFloat(), bounds.bottom - 2f.dpToPxF(), bounds.right.toFloat(), bounds.bottom.toFloat(), paint)
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

private fun Float.dpToPxF() = this * android.content.res.Resources.getSystem().displayMetrics.density

@SuppressLint("ViewConstructor")
private class ColourDot(context: Context, color: Int, private val picked: Boolean, ink: Int) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f.dpToPxF()
        this.color = ink
    }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        val room = minOf(x, y)
        val radius = minOf(26f.dpToPxF(), room - 7f.dpToPxF())
        canvas.drawCircle(x, y, radius, fill)
        if (picked) canvas.drawCircle(x, y, radius + 5.5f.dpToPxF(), ring)
    }
}

@SuppressLint("ViewConstructor")
internal class SettingSlider(context: Context, color: Int, trackColor: Int, private val name: String) : View(context) {

    var words: (Int) -> String = { it.toString() }
    var onMove: ((Int) -> Unit)? = null
    var onDone: ((Int) -> Unit)? = null
    var careful = false

    private enum class Hold { WAITING, HELD, LEFT }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var hold = Hold.LEFT
    private var downX = 0f
    private var downY = 0f

    private var value = 0
    private var min = 0
    private var max = 100
    private var step = 1
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = trackColor }
    private val knob = 11f.dpToPxF()

    init {
        isFocusable = true
    }

    fun set(value: Int, min: Int, max: Int, step: Int) {
        this.min = min
        this.max = max
        this.step = step
        this.value = value.coerceIn(min, maxOf(min, max))
        contentDescription = name + ", " + words(this.value)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val y = height / 2f
        val end = width - knob
        val x = knob + (end - knob) * SettingValues.share(value, min, max)
        val half = 2f.dpToPxF()
        canvas.drawRoundRect(knob, y - half, end, y + half, half, half, track)
        canvas.drawRoundRect(knob, y - half, x, y + half, half, half, fill)
        if (careful) for (v in min..max step step) canvas.drawCircle(knob + (end - knob) * SettingValues.share(v, min, max), y, 2 * half, if (v <= value) fill else track)
        canvas.drawCircle(x, y, knob, fill)
    }

    private fun under(event: MotionEvent) = SettingValues.at((event.x - knob) / (width - 2 * knob).coerceAtLeast(1f), min, max, step)

    private fun carefulTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                hold = Hold.WAITING
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                val across = abs(event.x - downX)
                val along = abs(event.y - downY)
                if (hold == Hold.WAITING && along > slop && along > across) {
                    hold = Hold.LEFT
                    parent?.requestDisallowInterceptTouchEvent(false)
                } else if (hold == Hold.WAITING && across > slop) hold = Hold.HELD
                if (hold == Hold.HELD) move(under(event))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (hold == Hold.WAITING && event.actionMasked == MotionEvent.ACTION_UP) move(under(event))
                if (hold != Hold.LEFT) onDone?.invoke(value)
                hold = Hold.LEFT
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (careful) {
            carefulTouch(event)
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                move(under(event))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                onDone?.invoke(value)
            }
        }
        return true
    }

    private fun move(to: Int) {
        if (to == value) return
        value = to
        contentDescription = name + ", " + words(to)
        invalidate()
        if (careful) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        onMove?.invoke(to)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = SeekBar::class.java.name
        if (value < max) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        if (value > min) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val by = maxOf(step, (max - min) / 20)
        val to = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> value + by
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> value - by
            else -> return super.performAccessibilityAction(action, arguments)
        }
        move(to.coerceIn(min, max))
        onDone?.invoke(value)
        return true
    }
}

internal class PageRow(val key: String, val title: String, val icon: String? = null, val color: Int? = null)

internal fun SettingsBaseFragment.pageRows(arrangeName: String, all: List<PageRow>): SettingsBaseFragment.Rows {
    if (all.isEmpty()) return SettingsBaseFragment.Rows()
    val context = requireContext()
    val hidden = Arrangement.hidden(context, arrangeName)
    return SettingsBaseFragment.Rows(listOf(SettingLabel(getString(R.string.lists_shown))) + all.map { r ->
        SettingRow("hidden.$arrangeName.${r.key}", r.title, getString(R.string.info_lists_row_shown), icon = r.icon, color = r.color,
            control = Control.Switch(r.key !in hidden, inPlace = true) { on ->
                val now = Arrangement.hidden(context, arrangeName)
                Arrangement.setHidden(context, arrangeName, if (on) now - r.key else now + r.key)
            })
    })
}
