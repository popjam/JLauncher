package app.olauncher.ui

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.RowTap
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr

/**
 * The one way to act on a list of things the user added (subreddits, places, supplements, …):
 *
 * - Hold and drag a row to move it, when the list has an order ([onReorder] given).
 * - Hold and let go (or tap, with [tapOpensMenu]) to open a menu of the row's [Action]s, plus
 *   **Select** when the list can remove several at once ([onRemove] given).
 * - Select puts the list in select mode: each row gets a tick mark, taps tick and untick, and a bar
 *   at the top of the screen says "N selected   Remove   ✕". Remove gives the ticked keys to
 *   [onRemove]; ✕ (or [end]) leaves select mode.
 *
 * Use one per list, kept by the page so select mode lasts while the page rebuilds:
 *
 * ```
 * private val subs = HoldList<String>(onReorder = { keys -> save(keys) }, onRemove = { keys -> remove(keys) })
 *
 * fun render() {
 *     val rows = ...                       // settingRow(name, value, onTap = null), say
 *     val list = card.rowsSection(rows)    // any vertical LinearLayout holding the rows
 *     subs.attach(list, scrollView)
 *     rows.forEach { row ->
 *         subs.item(row, key, label = name, onTap = { open(key) }, actions = listOf(
 *             HoldList.Action(getString(R.string.rename)) { rename(key) },
 *             HoldList.Action(getString(R.string.remove)) { remove(setOf(key)) },
 *         ))
 *     }
 * }
 *
 * override fun onPause() { subs.end(); super.onPause() }
 * ```
 *
 * Rows should be horizontal [LinearLayout]s (like [settingRow]); the tick goes at their start. Rows
 * given to [item] are the only ones that move; others in the list (an "Add" row) stay where they are.
 * [onReorder] gets every item's key in its new order after a drag.
 */
class HoldList<K : Any>(
    private val onReorder: ((List<K>) -> Unit)? = null,
    private val onRemove: ((Set<K>) -> Unit)? = null,
    private val tapOpensMenu: Boolean = false,
    /** What the select bar's action says, when it does something other than remove (Unhide, say) */
    private val removeLabel: Int = R.string.remove,
    private val menuKey: String? = null,
) {
    class Action(val label: String, val icon: Int = 0, val id: String? = null, val enabled: Boolean = true, val stays: Boolean = false, val run: () -> Unit)

    private var list: LinearLayout? = null
    private var scroll: ScrollView? = null
    private val keys = java.util.WeakHashMap<View, Any>()
    private val groups = java.util.WeakHashMap<View, Any>()
    private val ticks = java.util.WeakHashMap<View, TextView>()
    private val holds = java.util.WeakHashMap<View, () -> Unit>()
    private val routes = java.util.WeakHashMap<View, NavRoute>()
    private val things = java.util.WeakHashMap<View, RowThing>()
    internal var page: androidx.fragment.app.Fragment? = null
    private val selected = linkedSetOf<K>()
    private var bar: View? = null
    private var count: TextView? = null

    /** Whether the list is in select mode */
    var selecting = false
        private set(value) {
            if (field == value) return
            field = value
            onSelecting?.invoke(value)
        }

    /** Told when select mode starts and ends (a list page locks its swipes meanwhile) */
    var onSelecting: ((Boolean) -> Unit)? = null

    /** Starts (again) with [list], which holds the rows about to be given to [item]; [scroll] scrolls near its edges while dragging */
    fun attach(list: LinearLayout, scroll: ScrollView?) {
        this.list = list
        this.scroll = scroll
        keys.clear()
        groups.clear()
        ticks.clear()
        holds.clear()
        routes.clear()
    }

    /**
     * Makes [row] one of the list's items, kept as [key]: [onTap] for a tap (null opens the menu when
     * [tapOpensMenu], else nothing), [actions] in its menu, titled [label]. A row that isn't
     * [selectable] (one that can't be removed) still moves, but its menu has no Select and select mode
     * passes it by. [onHold], if given, is what holding and letting go does instead of the menu.
     * [onHintTap], if given, is what a tap on the right [HINT_SHARE] of the row (where its hint is) does
     * instead of [onTap]; the row looks the same. [onIconTap], likewise, for a tap on the row's icon (its
     * left [ICON_DP]: a sound row's icon plays it).
     */
    fun item(row: View, key: K, label: String? = null, actions: List<Action> = emptyList(), selectable: Boolean = true, about: String? = null,
             onHold: (() -> Unit)? = null, onTap: (() -> Unit)? = null, onHintTap: (() -> Unit)? = null, onIconTap: (() -> Unit)? = null,
             group: Any? = null, movable: Boolean = true, onDown: (() -> Unit)? = null, open: NavRoute? = null) =
        named(row, key, label, actions, selectable, about, onHold, onTap, onHintTap, onIconTap, group, movable, onDown, open, null)

    internal fun named(row: View, key: K, label: String? = null, actions: List<Action> = emptyList(), selectable: Boolean = true, about: String? = null,
              onHold: (() -> Unit)? = null, onTap: (() -> Unit)? = null, onHintTap: (() -> Unit)? = null, onIconTap: (() -> Unit)? = null,
              group: Any? = null, movable: Boolean = true, onDown: (() -> Unit)? = null, open: NavRoute? = null, thing: RowThing? = null) {
        keys[row] = key
        if (group != null) groups[row] = group else groups.remove(row)
        if (!selectable) unselectable.add(key) else unselectable.remove(key)
        val opens = open?.takeIf { app.olauncher.helper.Lists.on(row.context) }
        if (opens != null) routes[row] = opens else routes.remove(row)
        val names = if (app.olauncher.helper.Lists.on(row.context)) thing ?: row.getTag(R.id.rowThing) as? RowThing ?: thingOf(row.context, opens, key) else null
        if (names != null) things[row] = names else things.remove(row)
        if (row.getTag(R.id.rowThing) == null) RowLooks.dress(row, names)
        lockOf(row)?.let { RowGate.dress(row, it) }
        fun menu() = showMenu(row, key, label, about, actions, onTap)
        row.isClickable = true
        // Where the finger went down, to tell a tap on the hint from one on the rest of the row
        var downX = 0f
        row.setOnClickListener {
            val side = when {
                onHintTap != null && row.width > 0 && downX >= row.width * (1 - HINT_SHARE) -> onHintTap
                onIconTap != null && downX <= ICON_DP * row.resources.displayMetrics.density -> onIconTap
                else -> onTap
            }
            when (RowTap.of(selecting, selectable, lockOf(row) != null, side != null, tapOpensMenu) { routes[row]?.let { RowGate.refuses(row.context, it.destination, it.args) } == true }) {
                RowTap.SELECT -> toggle(key)
                RowTap.RUN -> side?.invoke()
                RowTap.MENU -> menu()
                RowTap.NOTHING -> {}
            }
        }
        row.setOnLongClickListener(null)
        // Rows span the list, so they lift without growing: growing from the middle moved them sideways
        val down = View.OnTouchListener { _, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                downX = event.x
                onDown?.invoke()
            }
            false
        }
        val hold = { if (selecting) { if (selectable && lockOf(row) == null) toggle(key) } else onHold?.invoke() ?: menu() }
        holds[row] = hold
        row.setOnTouchListener(HoldToDrag(then = down, onHold = { hold() }, liftScale = 1f) { _, x, y ->
            if (onReorder != null && !selecting && movable) drag(row, x, y) else null
        })
        if (selecting && selectable && lockOf(row) == null) tick(row, key in selected)
    }

    /** Keys of rows that can't be selected */
    private val unselectable = mutableSetOf<Any>()

    /** The drag going on, if any */
    private var dragging: DragSession? = null

    var lastMoved: K? = null
        private set

    val busy get() = dragging != null || selecting

    /** Leaves select mode, and cancels a drag going on (its rows go back) */
    fun end() {
        dragging?.cancel()
        dragging = null
        if (!selecting) return
        selecting = false
        selected.clear()
        (bar?.parent as? ViewGroup)?.removeView(bar)
        bar = null
        rows().forEach { untick(it) }
    }

    @Suppress("UNCHECKED_CAST")
    private fun keyOf(row: View) = keys[row] as K?

    private fun rows(): List<View> = list?.let { l -> (0 until l.childCount).map { l.getChildAt(it) }.filter { keys[it] != null } }.orEmpty()

    private fun thingOf(context: android.content.Context, route: NavRoute?, key: K): RowThing? =
        if (route != null) RowLooks.thing(context, route) else (key as? String)?.let { RowLooks.plain(page, it) }

    private fun lockOf(row: View): Long? = routes[row]?.let { RowGate.until(row.context, it) }

    private fun opening(row: View, name: String?, actions: List<Action>, onTap: (() -> Unit)?): List<Action> {
        val context = row.context
        val route = routes[row] ?: return actions + RowLooks.actions(row, things[row], name.orEmpty(), false, actions.map { it.id ?: HoldButtons.look(context, it.label).id }.toSet())
        val thing = RowGate.thing(context, route)
        val until = RowGate.until(context, route)
        val open = context.getString(R.string.open_app)
        val opens = onTap?.takeIf { actions.none { HoldButtons.look(context, it.label).id == "open" } }?.let { Action(open, id = "open", run = it) }
        val lock = thing?.let {
            Action(until?.let(RowGate::left) ?: context.getString(R.string.lock), R.drawable.ic_app_lock, "lock", stays = true) {
                RowGate.lock(context, it, RowLooks.name(context, things[row], name ?: route.label))
            }
        }
        val own = if (until == null) actions else actions.map { a ->
            if ((a.id ?: HoldButtons.look(context, a.label).id) in app.olauncher.helper.RowLocks.WHILE_LOCKED) a else Action(a.label, a.icon, a.id, false, a.stays, a.run)
        }
        return listOfNotNull(opens?.let { if (until == null) it else Action(it.label, it.icon, it.id, false, run = it.run) }, lock) + own +
            RowLooks.actions(row, things[row], name ?: route.label, until != null, own.map { it.id ?: HoldButtons.look(context, it.label).id }.toSet())
    }

    private fun showMenu(row: View, key: K, label: String?, about: String?, actions: List<Action>, onTap: (() -> Unit)?) {
        val context = row.context
        fun all() = opening(row, label, actions, onTap) + listOfNotNull(
            if (onRemove != null && key !in unselectable) Action(context.getString(R.string.select), enabled = lockOf(row) == null) { select(key) } else null)
        val all = all()
        if (all.isEmpty()) return
        if (onListPage(row)) HoldRow.show(row, buttons(context, all), orderKey(row), scroll, refresh = { buttons(context, all()) },
            onClosed = { lockOf(row)?.let { RowGate.dress(row, it) } }) { x, y -> holdAt(x, y) }
        else sheetMenu(row, label, about, all)
    }

    private fun buttons(context: android.content.Context, all: List<Action>): List<HoldButton> {
        val looks = all.map { HoldButtons.look(context, it.label) }
        return all.mapIndexed { i, a ->
            val look = looks[i]
            val shared = looks.count { it.id == look.id } > 1
            val id = a.id ?: if (shared) look.id + "#" + looks.subList(0, i).count { it.id == look.id } else look.id
            HoldButton(id, if (shared) a.label else look.label, if (a.icon != 0) a.icon else look.icon, a.enabled, a.label, a.stays, a.run)
        }
    }

    private fun onListPage(row: View): Boolean = runCatching {
        val f = androidx.fragment.app.FragmentManager.findFragment<androidx.fragment.app.Fragment>(row)
        f is ListPageFragment || f is SettingsBaseFragment || app.olauncher.helper.Lists.on(row.context)
    }.getOrDefault(false)

    private fun sheetMenu(row: View, label: String?, about: String?, all: List<Action>) {
        val sheet = Sheet(row.context)
        if (label != null && about != null) sheet.setCustomTitle(menuTitle(row.context, label, about))
        else if (label != null) sheet.setTitle(RowLooks.name(row.context, things[row], label))
        sheet.setItems(all.map { it.label }.toTypedArray()) { _, which -> all[which].run() }.show()
    }

    private fun menuTitle(context: android.content.Context, label: String, about: String) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val text = context.getColorFromAttr(R.attr.primaryColor)
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            this.text = label
            textSize = Style.TEXT_TITLE
            setTextColor(text)
            setTypeface(typeface, Typeface.BOLD)
        })
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            this.text = about
            textSize = Style.TEXT_SMALL
            setTextColor(ColorUtils.setAlphaComponent(text, 170))
            setPadding(0, 6.dpToPx(), 0, 0)
        })
    }

    private fun orderKey(row: View): String = menuKey ?: runCatching {
        val f = androidx.fragment.app.FragmentManager.findFragment<androidx.fragment.app.Fragment>(row)
        val args = f.arguments
        @Suppress("DEPRECATION")
        val parts = args?.keySet()?.sorted()?.mapNotNull { k -> (args.get(k) as? String)?.let { "$k=$it" } }.orEmpty()
        (listOf(f.javaClass.simpleName) + parts).joinToString("|")
    }.getOrDefault("list")

    private fun holdAt(x: Float, y: Float) {
        if (selecting) return
        val at = IntArray(2)
        val row = rows().firstOrNull { v ->
            v.isShown && v.getLocationOnScreen(at).let { x >= at[0] && x < at[0] + v.width && y >= at[1] && y < at[1] + v.height }
        } ?: return
        holds[row]?.invoke()
    }

    private fun select(first: K) {
        (page as? ListPageFragment)?.steps?.finish()
        selecting = true
        selected.clear()
        selected.add(first)
        tickAll()
        showBar()
    }

    private fun tickAll() = rows().forEach { row -> keyOf(row)?.takeIf { it !in unselectable && lockOf(row) == null }?.let { tick(row, it in selected) } }

    private fun toggle(key: K) {
        if (!selected.add(key)) selected.remove(key)
        tickAll()
        if (selected.isEmpty()) end() else updateBar()
    }

    // --- Tick marks ---

    private fun tick(row: View, on: Boolean) {
        val group = row as? LinearLayout ?: return
        val context = row.context
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val mark = ticks[row] ?: TextView(context, null, 0, R.style.TextSmall).apply {
            gravity = Gravity.CENTER
            textSize = Style.TEXT_SMALL
            setTypeface(typeface, Typeface.BOLD)
            group.addView(this, 0, LinearLayout.LayoutParams(22.dpToPx(), 22.dpToPx()).apply { marginEnd = 12.dpToPx() })
            ticks[row] = this
        }
        mark.text = if (on) "✓" else ""
        mark.setTextColor(context.getColorFromAttr(R.attr.primaryShadeDarkColor).let { ColorUtils.setAlphaComponent(it, 255) })
        mark.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (on) setColor(ink) else setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, 110))
        }
        mark.contentDescription = context.getString(if (on) R.string.on else R.string.off)
    }

    private fun untick(row: View) {
        ticks.remove(row)?.let { (it.parent as? ViewGroup)?.removeView(it) }
    }

    // --- The bar while selecting ---

    private fun showBar() {
        val list = list ?: return
        val context = list.context
        val root = (context as? Activity)?.findViewById<FrameLayout>(android.R.id.content)
            ?: (list.rootView as? ViewGroup) ?: return
        (bar?.parent as? ViewGroup)?.removeView(bar)
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val dark = ColorUtils.calculateLuminance(ink) > 0.5
        fun action(text: String, onTap: () -> Unit) = TextView(context, null, 0, R.style.TextSmall).apply {
            this.text = text
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            gravity = Gravity.CENTER
            setPadding(14.dpToPx(), 10.dpToPx(), 14.dpToPx(), 10.dpToPx())
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { onTap() }
        }
        val label = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            setTextColor(ink)
            setTypeface(typeface, Typeface.BOLD)
        }
        count = label
        val view = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = Style.radiusLarge
                setColor(Style.panel(dark))
                setStroke(1.dpToPx(), ColorUtils.setAlphaComponent(ink, 60))
            }
            elevation = 8.dpToPx().toFloat()
            setPadding(18.dpToPx(), 2.dpToPx(), 4.dpToPx(), 2.dpToPx())
            isClickable = true
            addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(action(context.getString(removeLabel)) {
                val keys = selected.toSet()
                end()
                onRemove?.invoke(keys)
            })
            addView(action("✕") { end() }.apply { contentDescription = context.getString(R.string.cancel) })
        }
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
            setMargins(12.dpToPx(), 40.dpToPx(), 12.dpToPx(), 0)
        })
        bar = view
        updateBar()
    }

    private fun updateBar() {
        val label = count ?: return
        label.text = label.context.getString(R.string.n_selected, selected.size)
    }

    // --- Moving ---

    private fun drag(row: View, x: Float, y: Float): DragSession {
        (page as? ListPageFragment)?.steps?.finish()
        val list = list!!
        val group = groups[row]
        val drag = ListDrag(list, scroll) { keys[it] != null && groups[it] == group }
        drag.start(row)
        return DragSession(row, x, y, onMove = { _, fingerY -> drag.move(fingerY) }, onEnd = { drag.stop(); dragging = null }, onCancel = { drag.restore() }) {
            lastMoved = keyOf(row)
            onReorder?.invoke(rows().mapNotNull { keyOf(it) })
        }.also { dragging = it }
    }

    companion object {
        /** How much of a row, from the right, is its hint's tap target ([item]'s onHintTap) */
        const val HINT_SHARE = 0.4f

        /** How much of a row, from the left, is its icon's tap target ([item]'s onIconTap): its padding and icon */
        const val ICON_DP = 64f
    }
}
