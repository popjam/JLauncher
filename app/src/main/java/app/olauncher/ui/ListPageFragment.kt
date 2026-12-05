package app.olauncher.ui

import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.Arrangement
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr

/**
 * The standard list page (the Stats list is one): a title header with the list's pixel icon (holding it
 * opens [settingsRoute]), then a row per thing — pixel icon, name, a value on the right ([row]) — that
 * can be held and dragged to move, held and let go for its menu (Hide, Delete, Select…), with
 * [HoldList]. Pulling down goes back; pulling up from the bottom opens [parentRoute] if there is one.
 * Inside the [ListCarouselFragment] the carousel does the pulls and the swipes to the next list.
 *
 * To make one:
 * ```
 * class PlaceListFragment : ListPageFragment() {
 *     override val title get() = getString(R.string.places)
 *     override val titleIcon = StatIcons.HOME
 *     override val arrangeName = "list.places"          // order and hidden rows kept here
 *     override val settingsRoute get() = Routes.settings(this, SettingsFragment.PLACES)
 *     private val places = holdList<String>(onReorder = { saveOrder(it, allIds()) })
 *     override fun render() {
 *         places.attach(rows, scroll)
 *         ordered(allIds()).forEach { id ->
 *             val row = row(name(id), icon(id), color(id), lastVisit(id)) {}
 *             rows.addView(row)
 *             places.item(row, id, label = name(id), onTap = { Nav.open(this, R.id.placePageFragment, PlacePageFragment.args(id.toInt())) },
 *                 actions = listOf(HoldList.Action(getString(R.string.hide)) { hideItem(id) }))
 *         }
 *     }
 * }
 * ```
 * then add it to [ListPages] to swipe to it among the lists.
 */
abstract class ListPageFragment : Fragment() {

    /** The header's title, and its icon (a [StatIcons] grid) in [titleIconColor] (the ink when null) */
    internal abstract val title: String
    internal abstract val titleIcon: String
    internal open val titleIconColor: Int? = null

    /** Where holding the title goes: the list's settings page */
    internal open val settingsRoute: NavRoute? get() = null

    /** Where pulling up from the bottom goes, when the page is on its own (not in the carousel) */
    internal open val parentRoute: NavRoute? get() = null

    /** The [Arrangement] name the rows' order and hidden ones are kept under ([ordered], [saveOrder], [hideItem]) */
    internal open val arrangeName: String? = null

    /** Adds the rows to [rows]; it's emptied before each call */
    internal abstract fun render()

    private var _rows: LinearLayout? = null
    private var _scroll: ScrollView? = null
    private var _pull: PullDismissLayout? = null
    private var header: View? = null

    /** The list the rows go in, and the scroll view around it (for a [HoldList]) */
    internal val rows: LinearLayout get() = _rows!!
    internal val scroll: ScrollView get() = _scroll!!

    /** Whether this page is one of the carousel's (which does the pulls and the side swipes) */
    internal val inCarousel get() = parentFragment is ListCarouselFragment

    private val holdLists = mutableListOf<HoldList<*>>()

    /** A [HoldList] for the page's rows, ended when the page pauses; while selecting, swipes and pulls are locked */
    internal fun <K : Any> holdList(onReorder: ((List<K>) -> Unit)? = null, onRemove: ((Set<K>) -> Unit)? = null, tapOpensMenu: Boolean = false,
                                    removeLabel: Int = R.string.remove): HoldList<K> =
        HoldList(onReorder, onRemove, tapOpensMenu, removeLabel).also { list ->
            list.onSelecting = { on -> selectLock(on) }
            holdLists.add(list)
        }

    /** While a list is in select mode nothing else moves the page */
    private fun selectLock(on: Boolean) {
        _pull?.locked = on
        (parentFragment as? ListCarouselFragment)?.lock(on)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        _rows = list
        val slot = FrameLayout(context)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 48.dpToPx(), 0, 48.dpToPx())
            addView(slot)
            addView(list)
        }
        header = slot
        val scroll = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        _scroll = scroll
        val page = FrameLayout(context).apply {
            setBackgroundColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor))
            isClickable = true
            isFocusable = true
            addView(scroll)
        }
        return PullDismissLayout(context).apply {
            addView(page)
            _pull = this
            onDismiss = { if (isAdded) findNavController().popBackStack() }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // In the carousel, the carousel's own pull layout does it
        _pull?.pullDown = !inCarousel
        if (!inCarousel) _pull?.pullUpTo(this, parentRoute)
        scrollPending = true
    }

    /** Where the list was scrolled to when its view went (into a page), to come back to */
    private var keptScroll = 0
    private var scrollPending = false

    override fun onResume() {
        super.onResume()
        rebuild()
        if (scrollPending) {
            scrollPending = false
            scroll.restoreScroll(keptScroll)
        }
    }

    override fun onPause() {
        holdLists.forEach { it.end() }
        super.onPause()
    }

    override fun onDestroyView() {
        _scroll?.let { keptScroll = it.scrollY }
        _rows = null
        _scroll = null
        _pull = null
        header = null
        super.onDestroyView()
    }

    /** Draws the header and the rows again */
    internal fun rebuild() {
        val list = _rows ?: return
        (header as? FrameLayout)?.let { slot ->
            slot.removeAllViews()
            slot.addView(titleHeader())
        }
        list.removeAllViews()
        render()
    }

    /** The list's icon and name, held for its settings */
    private fun titleHeader(): View {
        val context = requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24.dpToPx(), 4.dpToPx(), 24.dpToPx(), 4.dpToPx())
            addView(View(context).apply { background = StatIcons.drawable(titleIcon, titleIconColor ?: ink, 24.dpToPx()) },
                LinearLayout.LayoutParams(24.dpToPx(), 24.dpToPx()).apply { marginEnd = 14.dpToPx() })
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = title
                textSize = Style.TEXT_LARGE
                setTextColor(ink)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 16.dpToPx()
            }
            settingsRoute?.let { route ->
                contentDescription = title
                setOnLongClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    Nav.open(this@ListPageFragment, route)
                    true
                }
            }
        }
    }

    /** A row: [icon] in [color], [name], and [value] on the right; [faded] for the quieter ones (Settings, New) */
    internal fun row(name: String, icon: String, color: Int, value: String?, faded: Boolean = false, onTap: () -> Unit = {}): View =
        StatListFragment.statRow(requireContext(), name, icon, color, value, faded = faded, onTap = onTap)

    // --- Order and hidden rows, by [arrangeName] ---

    /** [all] in the order dragged to, without the hidden ones */
    internal fun ordered(all: List<String>): List<String> = arrangeName?.let { Arrangement.shown(requireContext(), it, all) } ?: all

    /** Saves the order the rows were dragged to: [shown] (the rows' keys now), merged into [all] so hidden ones keep their places */
    internal fun saveOrder(shown: List<String>, all: List<String>) {
        val name = arrangeName ?: return
        val context = context ?: return
        val order = Arrangement.merge(Arrangement.order(context, name, all), shown)
        Arrangement.save(context, name, order, Arrangement.hidden(context, name))
    }

    /** Hides [key] from the list (its settings page shows it again) */
    internal fun hideItem(key: String) {
        val name = arrangeName ?: return
        val context = context ?: return
        Arrangement.setHidden(context, name, Arrangement.hidden(context, name) + key)
        if (view != null) rebuild()
    }
}
