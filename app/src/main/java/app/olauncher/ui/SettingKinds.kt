package app.olauncher.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.olauncher.R
import app.olauncher.helper.HomeColors
import app.olauncher.helper.HomeLooks
import app.olauncher.helper.Lists
import app.olauncher.helper.SettingShape
import app.olauncher.helper.dpToPx
import app.olauncher.helper.showToast

internal const val FOUND = "found."

private val indexing = ThreadLocal<Boolean>()

internal val indexingSettings: Boolean get() = indexing.get() == true

internal fun <T> indexSettings(make: () -> T): T {
    val before = indexing.get()
    indexing.set(true)
    try {
        return make()
    } finally {
        indexing.set(before)
    }
}

internal fun SettingsBaseFragment.empty(key: String, title: Int): SettingItem =
    if (Lists.on(requireContext())) SettingRow(key, getString(title), "", faded = true) else noneRow(key)

internal fun SettingsBaseFragment.grouped(items: List<SettingItem?>): List<SettingItem?> =
    if (Lists.on(requireContext())) items.map { if (it is SettingRow) it.copy(level = it.level + 1) else it } else items

internal fun dressed(context: Context, items: List<SettingItem?>, headings: Boolean = false): List<SettingItem> {
    val all = items.filterNotNull()
    if (!Lists.on(context)) return all
    if (headings) return all.map { if (it is SettingRow) dressed(it, it.level) else it }
    val placed = SettingShape.place(all.map {
        when (it) {
            is SettingLabel -> SettingShape.Item(heading = true)
            is SettingRow -> SettingShape.Item(level = it.level, last = it.danger)
            is SettingView -> SettingShape.Item(level = null)
        }
    })
    return placed.mapNotNull { p ->
        when (val item = all[p.from]) {
            is SettingLabel -> {
                val next = (all.getOrNull(p.from + 1) as? SettingRow)?.key.orEmpty()
                item.text.takeIf { it.isNotBlank() }?.let { SettingRow("group:$next", it, "", icon = RowIcons.of(next.substringBeforeLast('.', next) + ".") ?: RowIcons.of(next)) }
            }
            is SettingRow -> dressed(item, p.level)
            is SettingView -> item
        }
    }
}

private fun dressed(row: SettingRow, level: Int) =
    (row.icon ?: RowIcons.of(row.key)).let { icon ->
        row.copy(level = level, icon = icon, note = row.note?.takeIf { row.key.startsWith(FOUND) }, faded = row.faded && icon != RowIcons.PLUS)
    }

internal fun SettingsBaseFragment.present(rows: SettingsBaseFragment.Rows, headings: Boolean = false) =
    show(SettingsBaseFragment.Rows(dressed(requireContext(), rows.items, headings), rows.then))

internal fun SettingsBaseFragment.present(vararg items: SettingItem?) = present(SettingsBaseFragment.Rows(items.toList()))

internal fun SettingsBaseFragment.picked(row: SettingRow, options: List<String>, selected: Int, title: String = row.title, onPick: (Int) -> Unit): SettingRow =
    if (Lists.on(requireContext()) && selected in options.indices) row.copy(control = Control.Cycle(options, selected, onPick), onTap = null)
    else row.copy(onTap = { choose(title, options, selected) { onPick(it) } })

internal fun SettingsBaseFragment.numbered(row: SettingRow, value: Int?, min: Int, max: Int, onClear: (() -> Unit)? = null, onSet: (Int) -> Unit): SettingRow =
    if (!Lists.on(requireContext())) row
    else row.copy(control = Control.Number(value?.toDouble(), minOf(min, value ?: min).toDouble(), maxOf(max, value ?: max).toDouble(), 0, onClear) { onSet(it.toInt()) }, onTap = null)

internal fun SettingsBaseFragment.lookSize(row: SettingRow, value: Int, min: Int, max: Int, onSet: (Int) -> Unit): SettingRow =
    if (!Lists.on(requireContext())) row
    else row.copy(control = Control.Slider(value, min, max, 5, { "$it%" }) { onSet(it) }, onTap = null)

internal fun SettingsBaseFragment.lookColour(row: SettingRow, value: String, onSet: (String) -> Unit): SettingRow {
    val context = requireContext()
    if (!Lists.on(context)) return row
    val hold = if (value == HomeColors.AUTO) emptyList() else listOf(HoldList.Action(getString(R.string.home_auto), R.drawable.ic_hold_undo, "auto-colour") { onSet(HomeColors.AUTO) })
    return row.copy(onTap = null, hold = row.hold + hold, control = Control.Colour(HomeColors.value(value)) { c ->
        val hex = AppLooks.hex(c)
        if (!HomeColors.readable(hex, HomeLooks.page(context))) {
            context.showToast(app.olauncher.assistant.HomeLookOps.faint(context))
            render()
        } else onSet(hex)
    })
}

internal fun SettingsBaseFragment.aboutAction(view: View, title: String, about: String): List<HoldList.Action> =
    if (about.isBlank() || !Lists.on(requireContext())) emptyList()
    else listOf(HoldList.Action(getString(R.string.tama_exp_about), R.drawable.ic_info, "about") { explainSetting(view, title, about) })

private class Typing(val key: String, val start: Int, val end: Int, val at: Long)

private var typing: Typing? = null
private const val REBUILD_MS = 400L
private const val SAVE_MS = 600L
private const val SAVED_MS = 2000L

internal class TextRow(
    val key: String,
    val title: String,
    val text: String,
    val about: String = "",
    val icon: String? = null,
    val mark: View? = null,
    val hint: String? = null,
    val maxLength: Int? = null,
    val type: Int = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
    val lines: Int = 1,
    val color: Int? = null,
    val kept: String? = null,
    val saves: Boolean = true,
    val whenDone: Boolean = false,
    val onText: (String) -> Unit,
)

internal fun CardPageFragment.textRow(row: TextRow): SettingItem {
    if (indexingSettings) return SettingRow(row.key, row.title, row.about, row.text, icon = row.icon)
    val context = requireContext()
    val color = row.color ?: cardColor()
    val iconSize = StatListFragment.ROW_ICON_DP.dpToPx()
    val saved = TextView(context, null, 0, R.style.TextSmall).apply {
        setText(R.string.settings_saved)
        textSize = Style.TEXT_SMALL
        setTextColor(color)
        visibility = View.INVISIBLE
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    val hide = Runnable { saved.visibility = View.INVISIBLE }
    val box = EditText(context, null, 0, R.style.TextLarge)
    var last = row.text
    fun save() {
        val now = box.text?.toString().orEmpty()
        if (now == last) return
        last = now
        row.onText(now)
        saved.visibility = View.VISIBLE
        saved.removeCallbacks(hide)
        saved.postDelayed(hide, SAVED_MS)
    }
    val later = Runnable { save() }
    fun flush() {
        box.removeCallbacks(later)
        if (row.saves && (isAdded || row.whenDone)) save()
    }
    val leaving = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) flush() }
    val owner = viewLifecycleOwner
    val fragmentKey = System.identityHashCode(this).toString() + "|" + row.key
    box.apply {
        textSize = Style.TEXT_TITLE
        setTextColor(ink)
        hint = row.hint
        setHintTextColor(faint(110))
        background = null
        isFocusable = true
        isFocusableInTouchMode = true
        isCursorVisible = true
        includeFontPadding = false
        setPadding(0, 6.dpToPx(), 0, 6.dpToPx())
        inputType = InputType.TYPE_CLASS_TEXT or row.type or (if (row.lines > 1) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        isSingleLine = row.lines == 1
        if (row.lines > 1) maxLines = row.lines
        imeOptions = (if (row.lines == 1) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_UNSPECIFIED) or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        row.maxLength?.let { filters = arrayOf(InputFilter.LengthFilter(it)) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        contentDescription = row.title
        setText(row.text)
        row.kept?.let { KeptText.bind(this, it) }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!row.saves) return row.onText(s?.toString().orEmpty())
                removeCallbacks(later)
                if (!row.whenDone) postDelayed(later, SAVE_MS)
            }
        })
        setOnFocusChangeListener { _, has ->
            if (has) return@setOnFocusChangeListener
            typing = Typing(fragmentKey, selectionStart, selectionEnd, SystemClock.uptimeMillis())
            flush()
        }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                owner.lifecycle.addObserver(leaving)
                val was = typing?.takeIf { it.key == fragmentKey && SystemClock.uptimeMillis() - it.at < REBUILD_MS } ?: return
                typing = null
                post {
                    if (!isAttachedToWindow) return@post
                    requestFocus()
                    setSelection(was.start.coerceIn(0, length()), was.end.coerceIn(0, length()))
                }
            }
            override fun onViewDetachedFromWindow(v: View) {
                owner.lifecycle.removeObserver(leaving)
                flush()
            }
        })
        setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_DONE).also {
                if (!it) return@also
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
                clearFocus()
                typing = null
            }
        }
    }
    val view = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.TOP
        setPadding(4.dpToPx(), 12.dpToPx(), 4.dpToPx(), 10.dpToPx())
        addView(row.mark ?: View(context).apply { (row.icon ?: RowIcons.of(row.key))?.let { background = StatIcons.drawable(it, color, iconSize) } },
            LinearLayout.LayoutParams(iconSize, iconSize).apply { marginEnd = StatListFragment.ROW_GAP_DP.dpToPx() })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = row.title
                    textSize = Style.TEXT_SMALL
                    setTextColor(faint(170))
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(saved)
            })
            addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(View(context).apply { setBackgroundColor(color) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dpToPx()))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        setOnClickListener {
            box.requestFocus()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(box, 0)
        }
        if (row.about.isNotBlank()) setOnLongClickListener { explainSetting(this, row.title, row.about); true }
    }
    return SettingView(view, row.key)
}
