package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr

/**
 * The search box of lists and settings, looking like a row: a pixel magnifier where a row's icon goes,
 * the typed text where its name goes, and a thin line in [color] (the page's colour; the ink when
 * null) underneath. No filled box. [onText] gets the text as it changes; with [onDone] the keyboard's
 * action is Done and hands it the text (Lockdown's "add a site").
 */
@SuppressLint("ViewConstructor")
internal class SearchBox(context: Context, hint: String, color: Int? = null, onText: (String) -> Unit, onDone: ((String) -> Unit)? = null) :
    LinearLayout(context) {

    val input: EditText

    init {
        orientation = VERTICAL
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val tint = color ?: ink
        val line = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24.dpToPx(), 6.dpToPx(), 24.dpToPx(), 4.dpToPx())
        }
        line.addView(View(context).apply { background = StatIcons.drawable(FolderIcons.SEARCH, tint, 22.dpToPx()) },
            LayoutParams(22.dpToPx(), 22.dpToPx()).apply { marginEnd = 18.dpToPx() })
        input = EditText(context, null, 0, R.style.TextLarge).apply {
            this.hint = hint
            textSize = Style.TEXT_TITLE
            setTextColor(ink)
            setHintTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 110))
            background = null
            setPadding(0, 6.dpToPx(), 0, 6.dpToPx())
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or if (onDone != null) InputType.TYPE_TEXT_VARIATION_URI else InputType.TYPE_TEXT_VARIATION_FILTER
            imeOptions = if (onDone != null) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_SEARCH
            // Built without the usual text box style, so it has to be told it can take focus from a tap
            isFocusable = true
            isFocusableInTouchMode = true
            isCursorVisible = true
            setOnClickListener {
                requestFocus()
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(this, 0)
            }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) = onText(s?.toString().orEmpty())
            })
            setOnEditorActionListener { view, _, _ ->
                onDone?.invoke(text.toString())
                view.clearFocus()
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(view.windowToken, 0)
                true
            }
        }
        line.addView(input, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(line, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // The thin line under it, in the page's colour
        addView(View(context).apply { setBackgroundColor(tint) },
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2.dpToPx()).apply { setMargins(24.dpToPx(), 0, 24.dpToPx(), 8.dpToPx()) })
        // Tapping anywhere on it types in it
        setOnClickListener { input.performClick() }
    }

    fun setText(text: CharSequence?) = input.setText(text)

    val text: String get() = input.text.toString()
}
