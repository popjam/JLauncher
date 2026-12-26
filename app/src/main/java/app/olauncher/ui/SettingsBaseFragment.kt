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
 * with [show], over the wallpaper. Pulling down from the top, ‹ and back all close it; pulling up opens
 * [parentRoute]. [render] builds it again whenever something changes (and when it starts, so a page
 * beside the one shown in its [SettingsPagerFragment] is ready before it's swiped to); with [HIGHLIGHT]
 * in its arguments the row with that key is scrolled to and lit up once, as search opens it.
 *
 * Holding the header goes to [pageRoute], the real page these are the settings of (Settings › Stats ›
 * Steps → the Steps page), when there is one ([SettingsLinks]).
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

    /** Coming back to a page scrolled down: it's built whole, so the scroll can be put back */
    internal val restoringScroll get() = savedScroll >= 0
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

    /** The pager this page is one of (swiped to the pages beside it), if it's in one */
    internal val settingsPager: SettingsPagerFragment? get() = parentFragment as? SettingsPagerFragment

    private var headerSlot: FrameLayout? = null
    private var topSlot: FrameLayout? = null
    private var pull: PullDismissLayout? = null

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
        // The top part is made once: a search box keeps its focus and keyboard while the list under it changes
        top()?.let { topViews.addView(it) }
        return PullDismissLayout(context).apply {
            addView(page)
            onDismiss = { if (isAdded) findNavController().popBackStack() }
            // Pulling up: one level up (the Settings list from a category, a category from one thing's page)
            pullUpTo(this@SettingsBaseFragment) { parentRoute }
            pull = this
            onTouching = { on -> if (on) gateOfDraws.touched() else if (gateOfDraws.letGo()) main.post { render() } }
            onTap = { x, y -> if (openSetting.typingIn?.let { it.isAttachedToWindow && covers(it, x, y) } != true) finishTyping() }
            val back = object : androidx.activity.OnBackPressedCallback(false) {
                override fun handleOnBackPressed() = openSetting.typing?.invoke() ?: Unit
            }
            requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
            openSetting.onTyping = { back.isEnabled = it }
        }
    }

    private fun finishTyping() {
        val typing = openSetting.typing ?: return
        main.post { if (openSetting.typing === typing) typing() }
    }

    private val gateOfDraws = app.olauncher.helper.RedrawGate()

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
            app.olauncher.helper.Lists.on(context) -> listHeader()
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
        val own = title()
        val look = RowLooks.look(context, RowLooks.settingsPage(this))
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(24.dpToPx(), 4.dpToPx(), 24.dpToPx(), 20.dpToPx())
            icon()?.let { icon ->
                addView(View(context).apply { background = StatIcons.drawable(look?.grid ?: icon, if (app.olauncher.helper.Lists.on(context)) cardColor() else ink, 24.dpToPx()) },
                    LinearLayout.LayoutParams(24.dpToPx(), 24.dpToPx()).apply { marginEnd = 14.dpToPx() })
            }
            addView(TitleText(context, null, 0, R.style.TextLarge).apply {
                text = look?.name ?: own
                textSize = Style.TEXT_LARGE
                least = app.olauncher.helper.TitleFit.ONE_SIZE
                setTextColor(ink)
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
            addView(TitleText(context, null, 0, R.style.TextLarge).apply {
                text = title()
                textSize = Style.TEXT_LARGE
                setTextColor(onColor)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** The page's scrolling, for lists that scroll while dragging */
    internal fun scrollView(): ScrollView? = scroll

    /** Started and not yet built since: the open page builds on resume, the pages either side just after its first frame */
    private var buildPending = false

    /**
     * Built on start, which the pages either side of the one shown reach too, so they're ready before
     * they're swiped to; they wait for the frame after the open page's, so opening only builds that one.
     */
    private val renamed: () -> Unit = { render() }

    override fun onStart() {
        super.onStart()
        app.olauncher.helper.RowNames.listen(renamed)
        buildPending = true
        view?.post { buildIfPending() }
    }

    private fun buildIfPending() {
        if (!buildPending || view == null) return
        buildPending = false
        render()
    }

    override fun onResume() {
        super.onResume()
        buildIfPending()
    }

    override fun onStop() {
        buildPending = false
        app.olauncher.helper.RowNames.unlisten(renamed)
        super.onStop()
    }

    override fun onPause() {
        holdLists.forEach { it.end() }
        val leavesPage = activity?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) == true
        if (leavesPage && app.olauncher.helper.Lockdown.isOpen(requireContext(), prefs)) openSetting.typing?.invoke()
        super.onPause()
    }

    override fun onDestroyView() {
        scroll?.let { savedScroll = it.scrollY }
        scroll = null
        headerSlot = null
        topSlot = null
        pull = null
        shown.clear()
        gateOfDraws.forget()
        main.removeCallbacksAndMessages(null)
        super.onDestroyView()
    }

    /** Every row on the page now, by key */
    private val shown = mutableMapOf<String, View>()

    internal fun render() {
        if (!isAdded || view == null || !gateOfDraws.draws()) return
        if (gateOfDraws.draw(::redraw)) main.post { render() }
    }

    private fun redraw() {
        buildPending = false
        headerSlot?.let { slot ->
            slot.removeAllViews()
            slot.addView(header())
        }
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

    internal fun rowText(key: String, title: String, about: String?, value: String? = null, control: Control = Control.Value, enabled: Boolean = true,
                         onTap: (() -> Unit)? = null) =
        SettingRow(key, title, about.orEmpty(), value, control, 0, enabled, false, false, false, null, onTap = onTap)

    /** An on/off setting */
    internal fun switch(key: String, title: String, about: Int, on: Boolean, level: Int = 0, enabled: Boolean = true, locked: Boolean = false,
                        note: String? = null, onChange: (Boolean) -> Unit) =
        row(key, title, about, control = Control.Switch(on, onChange = onChange), level = level, enabled = enabled, locked = locked, note = note)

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

    /** The row-style search box ([SearchBox]) at the top of a settings page */
    internal fun box(context: Context, hint: Int, onText: (String) -> Unit, onDone: ((String) -> Unit)? = null) =
        SearchBox(context, getString(hint), null, onText, onDone).apply {
            KeptText.bind(input, "settings|$hint", lasting = false)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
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
