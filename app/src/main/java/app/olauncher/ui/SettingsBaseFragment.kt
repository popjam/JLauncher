package app.olauncher.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.updatePadding
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr

/**
 * A settings page: ‹ and its title, anything [top] adds (a search box), then the list [build] makes
 * with [show], over the wallpaper. Pulling down from the top, ‹ and back all close it. [render]
 * builds it again whenever something changes; with [HIGHLIGHT] in its arguments the row with that key
 * is scrolled to and lit up once, as search opens it.
 */
abstract class SettingsBaseFragment : CardPageFragment() {

    companion object {
        /** Argument: the key of a row to show lit up for a moment, once */
        const val HIGHLIGHT = "highlight"
    }

    internal lateinit var prefs: Prefs
    private lateinit var cardList: LinearLayout
    override val cards: LinearLayout get() = cardList
    private var scroll: ScrollView? = null

    /** Where the page was scrolled to, kept while a page opened from it is on top */
    private var savedScroll = -1
    internal val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** The page's lists whose select mode ends when it pauses */
    internal open val holdLists: List<HoldList<*>> get() = emptyList()

    /** The page's title in its header */
    internal abstract fun title(): String

    /** The icon before the title, if any */
    internal open fun icon(): String? = null

    /** Builds the page with [show] */
    internal abstract fun build()

    /** Anything shown between the header and the list, like a search box */
    internal open fun top(): View? = null

    /**
     * The colour of the band the header sits on, as a card page's (a settings category's grey, a stat's
     * own colour); null for the plain ‹ header
     */
    internal open fun headerBand(): Int? = null

    /** A list page's title (the list of categories): its icon and name, no ‹ */
    internal open fun listTitle(): Boolean = false

    /** Whether swiping sideways goes to the page beside this one ([swipe]) */
    internal open fun swipes(): Boolean = false

    /** Goes to the page [direction] away (1 = next, -1 = previous), building this one again for it; false when there's none */
    internal open fun swipe(direction: Int): Boolean = false

    /** Swaps this page for [destination] (a category with a page of its own, swiped to), so they don't pile up */
    internal fun replaceWith(destination: Int, args: Bundle): Boolean {
        val nav = runCatching { findNavController() }.getOrNull() ?: return false
        val here = nav.currentDestination?.id ?: return false
        return runCatching {
            nav.navigate(destination, args, androidx.navigation.NavOptions.Builder().setPopUpTo(here, true)
                .setEnterAnim(R.anim.fade_enter).setExitAnim(R.anim.fade_exit)
                .setPopEnterAnim(R.anim.fade_enter).setPopExitAnim(R.anim.fade_exit).build())
        }.isSuccess
    }

    private var headerSlot: FrameLayout? = null
    private var topSlot: FrameLayout? = null
    private var pull: PullDismissLayout? = null
    private var side: SideSwipeLayout? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        prefs = Prefs(context)
        cardList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(bottom = 64.dpToPx())
        }
        val header = FrameLayout(context).also { headerSlot = it }
        val topViews = FrameLayout(context).also { topSlot = it }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(top = 48.dpToPx())
            addView(header)
            addView(topViews)
            addView(cardList)
        }
        val page = FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            addView(ScrollView(context).apply {
                overScrollMode = View.OVER_SCROLL_NEVER
                isVerticalScrollBarEnabled = false
                addView(content)
                scroll = this
            })
        }
        keepAboveKeyboard(scroll!!)
        val swiping = SideSwipeLayout(context).apply {
            addView(page)
            locked = { holdLists.any { it.selecting } }
        }
        side = swiping
        // The top part is made once: a search box keeps its focus and keyboard while the list under it changes
        top()?.let { topViews.addView(it) }
        return PullDismissLayout(context).apply {
            addView(swiping)
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            pull = this
        }
    }

    /**
     * While the keyboard's up the page can scroll past it (room under the list as tall as the keyboard),
     * and the box being typed in is scrolled up into view once, when the keyboard's height changes, so
     * nothing moves while typing.
     */
    private fun keepAboveKeyboard(scroll: ScrollView) {
        scroll.clipToPadding = false
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom
            if (view.paddingBottom != ime) {
                view.updatePadding(bottom = ime)
                if (ime > 0) view.post {
                    val focused = view.findFocus() ?: return@post
                    val box = android.graphics.Rect(0, 0, focused.width, focused.height)
                    scroll.offsetDescendantRectToMyCoords(focused, box)
                    // Where the keyboard's top is, in the scroll view; the box goes a little above it
                    val visibleBottom = scroll.scrollY + scroll.height - ime - 24.dpToPx()
                    if (box.bottom > visibleBottom) scroll.smoothScrollBy(0, box.bottom - visibleBottom)
                }
            }
            insets
        }
    }

    /** The header as the page is now: on a band ([headerBand]), a list's title ([listTitle]) or the plain ‹ one; held for [settingsRoute] */
    private fun header(): View {
        val context = requireContext()
        val band = headerBand()
        val view = when {
            band != null -> bandHeader(band)
            listTitle() -> listHeader()
            else -> pageHeader(context, icon(), title()) { findNavController().popBackStack() }
        }
        holdForSettings(view)
        return view
    }

    /** The list of categories' title: as a list page's, its icon and name */
    private fun listHeader(): View {
        val context = requireContext()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(24.dpToPx(), 4.dpToPx(), 24.dpToPx(), 20.dpToPx())
            icon()?.let { icon ->
                addView(View(context).apply { background = StatIcons.drawable(icon, ink, 24.dpToPx()) },
                    LinearLayout.LayoutParams(24.dpToPx(), 24.dpToPx()).apply { marginEnd = 14.dpToPx() })
            }
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = title()
                textSize = Style.TEXT_LARGE
                setTextColor(ink)
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** ‹, the icon and the title on a band of [color], as a card page's header */
    private fun bandHeader(color: Int): View {
        val context = requireContext()
        val onColor = if (androidx.core.graphics.ColorUtils.calculateLuminance(color) > 0.45) Style.INK_ON_LIGHT else android.graphics.Color.WHITE
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(4.dpToPx(), 14.dpToPx(), 14.dpToPx(), 14.dpToPx())
            background = GradientDrawable().apply {
                cornerRadius = Style.radiusLarge
                setColor(color)
            }
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = 12.dpToPx()
                marginEnd = 12.dpToPx()
                bottomMargin = 4.dpToPx()
            }
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = "‹"
                textSize = Style.TEXT_LARGE
                setTextColor(onColor)
                setPadding(12.dpToPx(), 4.dpToPx(), 12.dpToPx(), 4.dpToPx())
                contentDescription = getString(R.string.back)
                setOnClickListener { findNavController().popBackStack() }
            })
            icon()?.let { icon ->
                addView(View(context).apply { background = StatIcons.drawable(icon, onColor, 26.dpToPx(), liftDark = false) },
                    LinearLayout.LayoutParams(26.dpToPx(), 26.dpToPx()).apply { marginEnd = 12.dpToPx() })
            }
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = title()
                textSize = Style.TEXT_LARGE
                setTextColor(onColor)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** The page's scrolling, for lists that scroll while dragging */
    internal fun scrollView(): ScrollView? = scroll

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onPause() {
        holdLists.forEach { it.end() }
        super.onPause()
    }

    override fun onDestroyView() {
        scroll?.let { savedScroll = it.scrollY }
        scroll = null
        headerSlot = null
        topSlot = null
        pull = null
        side = null
        main.removeCallbacksAndMessages(null)
        super.onDestroyView()
    }

    /** Every row on the page now, by key */
    private val shown = mutableMapOf<String, View>()

    internal fun render() {
        if (!isAdded || view == null) return
        headerSlot?.let { slot ->
            slot.removeAllViews()
            slot.addView(header())
        }
        // Pulling up: one level up (the Settings list from a category, a list's settings from one of its things)
        pull?.pullUpTo(this, parentRoute)
        side?.onSwipe = if (swipes()) { direction -> swipe(direction) } else null
        cards.removeAllViews()
        shown.clear()
        build()
        if (savedScroll >= 0) {
            val y = savedScroll
            savedScroll = -1
            scroll?.let { view -> view.post { view.scrollTo(0, y) } }
        }
        arguments?.getString(HIGHLIGHT)?.let { key ->
            arguments?.remove(HIGHLIGHT)
            highlight = key
        }
        // A moment later, on the rows as last built: opening a page can build it more than once
        if (highlight != null) main.postDelayed({
            val key = highlight ?: return@postDelayed
            shown[key]?.let { highlight = null; highlightRow(it) }
        }, 150)
        afterRender()
    }

    /** The row to light up once the page has settled, from [HIGHLIGHT] */
    private var highlight: String? = null

    /** Anything to do each time the page is built */
    internal open fun afterRender() {}

    /** Rows for a page, and what to do once they're on it (such as joining a [HoldList]) with their views by key */
    internal class Rows(val items: List<SettingItem?>, val then: (Map<String, View>) -> Unit = {}) {
        constructor(vararg items: SettingItem?) : this(items.toList())
        operator fun plus(other: Rows) = Rows(items + other.items) { then(it); other.then(it) }
    }

    /** Adds [rows] to the page as one list, under what's there already */
    internal fun show(rows: Rows) {
        val list = settingsList(rows.items.filterNotNull())
        cards.addView(list.view)
        shown.putAll(list.rows)
        rows.then(list.rows)
    }

    internal fun show(vararg items: SettingItem?) = show(Rows(items.toList()))

    /** The list holding the row [key], for a [HoldList] */
    internal fun Map<String, View>.listHolding(key: String): LinearLayout? = this[key]?.parent as? LinearLayout

    internal fun onOff(on: Boolean) = getString(if (on) R.string.on else R.string.off)

    /** A row, held to explain it with [about] */
    internal fun row(key: String, title: String, about: Int, value: String? = null, control: Control = Control.Value, level: Int = 0,
                     enabled: Boolean = true, locked: Boolean = false, danger: Boolean = false, faded: Boolean = false, note: String? = null,
                     onTap: (() -> Unit)? = null) =
        SettingRow(key, title, getString(about), value, control, level, enabled, locked, danger, faded, note, onTap = onTap)

    /** An on/off setting */
    internal fun switch(key: String, title: String, about: Int, on: Boolean, level: Int = 0, enabled: Boolean = true, locked: Boolean = false,
                        note: String? = null, onChange: (Boolean) -> Unit) =
        row(key, title, about, control = Control.Switch(on, onChange), level = level, enabled = enabled, locked = locked, note = note)

    /** Two or three short choices */
    internal fun segment(key: String, title: String, about: Int, options: List<String>, selected: Int, level: Int = 0, enabled: Boolean = true,
                         onPick: (Int) -> Unit) =
        row(key, title, about, control = Control.Segment(options, selected, onPick), level = level, enabled = enabled)

    /** Four or five choices, tapped through */
    internal fun cycle(key: String, title: String, about: Int, options: List<String>, selected: Int, level: Int = 0, enabled: Boolean = true,
                       onPick: (Int) -> Unit) =
        row(key, title, about, control = Control.Cycle(options, selected.coerceAtLeast(0), onPick), level = level, enabled = enabled)

    /** "Add", under a list */
    internal fun addRow(key: String, about: Int, level: Int = 1, enabled: Boolean = true, onTap: () -> Unit) =
        row(key, getString(R.string.add), about, level = level, faded = true, enabled = enabled, onTap = onTap)

    /** "None", for a list with nothing in it */
    internal fun noneRow(key: String, level: Int = 0) = row(key, getString(R.string.lockdown_none), R.string.info_list_none, level = level, faded = true)

    // --- Choosing ---

    /** A list to pick from with [selected] ticked, and Cancel; picking it again changes nothing, unless it's only [suggested] rather than the current value */
    internal fun choose(title: String, options: List<String>, selected: Int, suggested: Boolean = false, onPick: (Int) -> Unit) {
        Sheet(requireContext())
            .setMascot(Mascot.SETTINGS)
            .setTitle(title)
            .setSingleChoiceItems(options.toTypedArray(), selected) { dialog, which ->
                dialog.dismiss()
                if (which != selected || suggested) onPick(which)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // --- A box to search or add ---

    internal fun box(context: Context, hint: Int, onText: (String) -> Unit, onDone: ((String) -> Unit)? = null) =
        EditText(context, null, 0, R.style.TextSmall).apply {
            this.hint = getString(hint)
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            setHintTextColor(faint(110))
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or if (onDone != null) InputType.TYPE_TEXT_VARIATION_URI else InputType.TYPE_TEXT_VARIATION_FILTER
            imeOptions = if (onDone != null) android.view.inputmethod.EditorInfo.IME_ACTION_DONE else android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            background = GradientDrawable().apply {
                cornerRadius = Style.radiusLarge
                // Solid, so it reads over a light wallpaper
                setColor(panelColor)
            }
            setPadding(18.dpToPx(), 11.dpToPx(), 18.dpToPx(), 11.dpToPx())
            // Built without the usual text box style, so it has to be told it can take focus from a tap
            isFocusable = true
            isFocusableInTouchMode = true
            isCursorVisible = true
            setOnClickListener {
                requestFocus()
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(this, 0)
            }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) = onText(s?.toString().orEmpty())
            })
            setOnEditorActionListener { view, _, _ ->
                onDone?.invoke(this.text.toString())
                view.clearFocus()
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(view.windowToken, 0)
                true
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(16.dpToPx(), 0, 16.dpToPx(), 4.dpToPx())
            }
        }

    /** A line of small text among rows */
    internal fun note(text: String) = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = Style.TEXT_SMALL
        setTextColor(faint(150))
        setPadding(4.dpToPx(), 10.dpToPx(), 4.dpToPx(), 10.dpToPx())
    }

    /** A rounded button, for the setup's Back and Next */
    internal fun pill(text: String, onTap: () -> Unit) = TextView(requireContext(), null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = Style.TEXT_BODY
        setTextColor(ink)
        background = GradientDrawable().apply {
            cornerRadius = Style.radiusLarge
            setColor(faint(36))
        }
        setPadding(18.dpToPx(), 9.dpToPx(), 18.dpToPx(), 9.dpToPx())
        setOnClickListener { onTap() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = 8.dpToPx() }
    }
}
