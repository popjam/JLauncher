package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.HoldRowOrder
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr

internal class HoldButton(val id: String, val label: String, val icon: Int, val enabled: Boolean = true, val fullLabel: String = label, val stays: Boolean = false, val run: () -> Unit)

internal object HoldButtons {

    private class Kind(val res: Int, val id: String, val icon: Int, val short: Int = 0)

    private val KINDS = listOf(
        Kind(R.string.alarm_skip, "skip", R.drawable.ic_hold_remove_later),
        Kind(R.string.alarm_unskip, "skip", R.drawable.ic_hold_restore, R.string.alarm_unskip_short),
        Kind(R.string.lock, "lock", R.drawable.ic_app_lock),
        Kind(R.string.select, "select", R.drawable.ic_hold_select),
        Kind(R.string.hide, "hide", R.drawable.ic_hide),
        Kind(R.string.unhide, "unhide", R.drawable.ic_hold_eye),
        Kind(R.string.remove, "remove", R.drawable.ic_remove),
        Kind(R.string.edit, "edit", R.drawable.ic_rename),
        Kind(R.string.workout_change_date, "date", R.drawable.ic_hold_cal_plus, R.string.workout_date),
        Kind(R.string.home_icon, "icon", R.drawable.ic_hold_icon),
        Kind(R.string.massage_edit, "edit", R.drawable.ic_rename),
        Kind(R.string.rename, "rename", R.drawable.ic_rename),
        Kind(R.string.tama_ed_rename, "rename", R.drawable.ic_rename),
        Kind(R.string.settings, "settings", R.drawable.ic_hold_settings),
        Kind(R.string.day_open_journal, "journal", R.drawable.ic_hold_book, R.string.journal),
        Kind(R.string.money_open_category, "category", R.drawable.ic_hold_tag, R.string.hold_category),
        Kind(R.string.money_open, "open", R.drawable.ic_hold_open, R.string.open_app),
        Kind(R.string.essential_this, "essential", R.drawable.ic_hold_star, R.string.hold_essential),
        Kind(R.string.essential_not_this, "essential", R.drawable.ic_hold_star_off, R.string.hold_optional),
        Kind(R.string.essential_group, "essential-all", R.drawable.ic_hold_stars, R.string.hold_always),
        Kind(R.string.essential_not_group, "essential-all", R.drawable.ic_hold_stars_off, R.string.hold_never),
        Kind(R.string.essential_reset_this, "essential-reset", R.drawable.ic_hold_auto, R.string.hold_reset),
        Kind(R.string.essential_reset_group, "essential-reset-all", R.drawable.ic_hold_auto_all, R.string.hold_reset_all),
        Kind(R.string.money_add, "add", R.drawable.ic_hold_add, R.string.massage_add),
        Kind(R.string.open_app, "open", R.drawable.ic_hold_open),
        Kind(R.string.money_merge, "merge", R.drawable.ic_hold_merge, R.string.hold_merge),
        Kind(R.string.action_delete, "delete", R.drawable.ic_delete),
        Kind(R.string.tama_ed_delete, "delete", R.drawable.ic_delete),
        Kind(R.string.tama_delete, "delete", R.drawable.ic_delete),
        Kind(R.string.massage_delete_client, "delete", R.drawable.ic_delete, R.string.action_delete),
        Kind(R.string.clear, "clear", R.drawable.ic_close),
        Kind(R.string.restore, "restore", R.drawable.ic_hold_restore),
        Kind(R.string.subscription_is, "subscription", R.drawable.ic_hold_sub_yes, R.string.hold_subscription),
        Kind(R.string.subscription_not, "not-subscription", R.drawable.ic_hold_sub_no, R.string.hold_not_one),
        Kind(R.string.subscription_change, "how-often", R.drawable.ic_hold_clock, R.string.hold_how_often),
        Kind(R.string.project_refresh, "refresh", R.drawable.ic_hold_refresh),
        Kind(R.string.t3_snooze_for, "snooze", R.drawable.ic_hold_snooze, R.string.hold_snooze),
        Kind(R.string.t3_unsnooze, "unsnooze", R.drawable.ic_hold_sun),
        Kind(R.string.t3_stop_update, "stop", R.drawable.ic_hold_stop, R.string.hold_stop),
        Kind(R.string.t3r_decline, "decline", R.drawable.ic_close),
        Kind(R.string.t3_old_back_to_inbox, "to-inbox", R.drawable.ic_hold_inbox, R.string.hold_to_inbox),
        Kind(R.string.t3_old_copy, "copy", R.drawable.ic_hold_copy, R.string.hold_copy),
        Kind(R.string.t3p_switch_machine, "switch", R.drawable.ic_hold_machine, R.string.hold_switch),
        Kind(R.string.t3p_cancel_send, "cancel", R.drawable.ic_close, R.string.cancel),
        Kind(R.string.t3a_send_again, "send-again", R.drawable.ic_hold_refresh, R.string.hold_send_again),
        Kind(R.string.t3q_send_as_reply, "send-reply", R.drawable.ic_hold_open, R.string.t3p_reply_hint),
        Kind(R.string.massage_new_booking, "new-booking", R.drawable.ic_hold_cal_plus, R.string.hold_new_booking),
        Kind(R.string.massage_edit_notice_series, "later-notice", R.drawable.ic_hold_bell_later, R.string.hold_later_notice),
        Kind(R.string.massage_edit_notice, "notice", R.drawable.ic_hold_bell, R.string.hold_notice),
        Kind(R.string.massage_remove_series, "remove-later", R.drawable.ic_hold_remove_later, R.string.hold_remove_later),
        Kind(R.string.massage_pause, "pause", R.drawable.ic_hold_pause),
        Kind(R.string.massage_activate, "activate", R.drawable.ic_hold_play),
        Kind(R.string.massage_add, "add", R.drawable.ic_hold_add),
        Kind(R.string.al_forget, "delete", R.drawable.ic_delete),
        Kind(R.string.al_pause, "pause", R.drawable.ic_hold_pause),
        Kind(R.string.al_resume, "activate", R.drawable.ic_hold_play),
        Kind(R.string.undo, "restore", R.drawable.ic_hold_restore),
        Kind(R.string.gp_later, "later", R.drawable.ic_hold_clock),
        Kind(R.string.gp_make_urgent, "urgent", R.drawable.ic_hold_flag, R.string.gp_urgent),
        Kind(R.string.gp_not_urgent, "calm", R.drawable.ic_hold_flag_off, R.string.gp_normal),
        Kind(R.string.gp_stop, "stop-update", R.drawable.ic_hold_stop),
        Kind(R.string.gp_pause, "pause-update", R.drawable.ic_hold_pause),
        Kind(R.string.gp_resume, "resume-update", R.drawable.ic_hold_play),
        Kind(R.string.massage_client, "client", R.drawable.ic_hold_open),
        Kind(R.string.massage_add_calendar, "calendar", R.drawable.ic_hold_cal_plus, R.string.lists_massage_calendar),
        Kind(R.string.massage_cancel, "cancel-booking", R.drawable.ic_close, R.string.cancel),
        Kind(R.string.massage_call, "call", R.drawable.ic_hold_call),
        Kind(R.string.tama_load, "load", R.drawable.ic_hold_load),
        Kind(R.string.tama_internals, "internals", R.drawable.ic_hold_chip),
        Kind(R.string.tama_exp_about, "about", R.drawable.ic_info),
        Kind(R.string.tama_ed_duplicate, "duplicate", R.drawable.ic_hold_copy_plus),
        Kind(R.string.tama_ed_revert, "revert", R.drawable.ic_hold_undo),
        Kind(R.string.undo, "undo", R.drawable.ic_hold_undo),
        Kind(R.string.tama_ed_move, "move", R.drawable.ic_hold_move, R.string.hold_move),
        Kind(R.string.copy, "copy", R.drawable.ic_hold_copy),
        Kind(R.string.voice_note_button, "record", R.drawable.ic_hold_mic),
        Kind(R.string.journal_open_day, "day", R.drawable.ic_hold_cal),
        Kind(R.string.t3p_view, "view", R.drawable.ic_hold_eye),
        Kind(R.string.same_share, "share", R.drawable.ic_hold_share),
        Kind(R.string.same_reply, "reply", R.drawable.ic_hold_reply),
    )

    private val PLACE = Regex("%(\\d+\\$)?[sd]")

    class Look(val id: String, val icon: Int, val label: String)

    fun look(context: Context, label: String): Look {
        val texts = KINDS.map { context.getString(it.res) }
        fun of(k: Kind) = Look(k.id, k.icon, if (k.short != 0) context.getString(k.short) else label)
        KINDS.indices.firstOrNull { texts[it] == label }?.let { return of(KINDS[it]) }
        KINDS.indices.firstOrNull { i ->
            val cut = texts[i].indexOf('%')
            cut > 0 && label.startsWith(texts[i].substring(0, cut)) && label.endsWith(texts[i].substring(cut).replaceFirst(PLACE, ""))
        }?.let { return of(KINDS[it]) }
        return Look(label.lowercase(), R.drawable.ic_hold_dot, label)
    }
}

internal object HoldRow {

    private const val PREFS = "hold_row_order"
    private const val CELL_DP = 52
    private const val SCROLL_CELL_DP = 64
    private const val EDGE = 0.25f

    private class Opened(val host: ViewGroup, val row: View, val backdrop: View, val held: View, val hidden: View, val back: OnBackPressedCallback?,
                         val detach: View.OnAttachStateChangeListener, val onClosed: (() -> Unit)?)

    private var opened: Opened? = null

    fun savedOrder(context: Context, key: String): List<String> =
        HoldRowOrder.parse(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, null))

    fun saveOrder(context: Context, key: String, ranked: List<String>) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key, HoldRowOrder.write(ranked)).apply()

    fun resetOrder(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        app.olauncher.ui.t3ui.HoldMenu.resetOrder(context)
    }

    fun arrange(context: Context, key: String, ids: List<String>): List<String> = HoldRowOrder.arranged(ids, savedOrder(context, key), app.olauncher.helper.Lists.on(context))

    fun fits(count: Int, width: Int) = count * CELL_DP.dpToPx() <= width - 8.dpToPx()

    fun scrollCell(width: Int) = (width / (maxOf(1, width / SCROLL_CELL_DP.dpToPx()) + 0.5f)).toInt()

    fun isOpen() = opened != null

    fun ordered(row: LinearLayout, key: String, idOf: (View) -> String?) {
        val context = row.context
        val all = (0 until row.childCount).map { row.getChildAt(it) }
        val withId = all.filter { idOf(it) != null }
        val order = arrange(context, key, withId.mapNotNull(idOf))
        val sorted = order.mapNotNull { id -> withId.firstOrNull { idOf(it) == id } }
        if (sorted == withId) return
        val next = all.toMutableList()
        all.indices.filter { all[it] in withId }.forEachIndexed { n, i -> next[i] = sorted[n] }
        row.removeAllViews()
        next.forEach { row.addView(it) }
    }

    fun rearrangeable(row: LinearLayout, key: String, idOf: (View) -> String?) {
        val context = row.context
        CellDrag.enable(row, idOf) { shown, id -> saveOrder(context, key, HoldRowOrder.moved(savedOrder(context, key), shown, id)) }
    }

    val showing get() = opened != null

    fun close(): Boolean {
        val o = opened ?: return false
        opened = null
        o.back?.remove()
        o.held.removeOnAttachStateChangeListener(o.detach)
        (o.row.parent as? ViewGroup)?.removeView(o.row)
        (o.backdrop.parent as? ViewGroup)?.removeView(o.backdrop)
        o.hidden.visibility = View.VISIBLE
        o.onClosed?.invoke()
        return true
    }

    fun show(held: View, buttons: List<HoldButton>, key: String, scroll: ScrollView?, refresh: (() -> List<HoldButton>)? = null,
             onClosed: (() -> Unit)? = null, over: View? = null, onHoldAt: ((Float, Float) -> Unit)?) {
        close()
        val context = held.context
        val activity = context.activity() ?: return
        val host = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
        val unique = buttons.distinctBy { it.id }
        if (unique.isEmpty()) return
        val order = arrange(context, key, unique.map { it.id })
        val sorted = order.mapNotNull { id -> unique.firstOrNull { it.id == id } }

        val backdrop = backdrop(context, onHoldAt)
        host.addView(backdrop, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val width = host.width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
        val cells = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val fits = fits(sorted.size, width)
        val cellWidth = if (fits) 0 else scrollCell(width)
        sorted.forEach { b ->
            cells.addView(cell(context, b) { refresh?.let { rebind(cells, it()) } }, if (fits) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                else LinearLayout.LayoutParams(cellWidth, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val fill = if (over == null) ColorDrawable(context.getColorFromAttr(R.attr.primaryShadeDarkColor)) else solid(context)
        val row: ViewGroup = if (fits) FrameLayout(context).apply {
            background = fill
            setPadding(4.dpToPx(), 6.dpToPx(), 4.dpToPx(), 6.dpToPx())
            addView(cells, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        } else HorizontalScrollView(context).apply {
            background = fill
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(0, 6.dpToPx(), 0, 6.dpToPx())
            addView(cells, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        row.isClickable = true
        row.isFocusable = true
        rearrangeable(cells, key) { it.tag as? String }

        row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val rowHeight = row.measuredHeight
        val inset = androidx.core.view.ViewCompat.getRootWindowInsets(host)?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())?.bottom ?: 0
        val room = (host.height - inset - rowHeight).coerceAtLeast(0)
        var top = topOver(held, host, rowHeight)
        if (top > room && scroll != null) {
            scroll.scrollBy(0, top - room + 8.dpToPx())
            top = topOver(held, host, rowHeight)
        }
        host.addView(row, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = if (over == null) top.coerceIn(0, room) else inside(top, over, host, rowHeight, room)
        })
        HomeFragment.fitLabels(cells)
        val hidden = held.parent as? TimedRow ?: held
        hidden.visibility = View.INVISIBLE

        val back = (activity as? ComponentActivity)?.let { a ->
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() { close() }
            }.also { a.onBackPressedDispatcher.addCallback(it) }
        }
        val detach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { if (opened?.held === v) close() }
        }
        held.addOnAttachStateChangeListener(detach)
        opened = Opened(host, row, backdrop, held, hidden, back, detach, onClosed)
    }

    private fun inside(top: Int, over: View, host: View, rowHeight: Int, room: Int): Int {
        val at = IntArray(2).also { over.getLocationInWindow(it) }
        val hostAt = IntArray(2).also { host.getLocationInWindow(it) }
        val first = (at[1] - hostAt[1]).coerceIn(0, room)
        val last = (first + over.height - rowHeight).coerceIn(first, room)
        return top.coerceIn(first, last)
    }

    private fun solid(context: Context): Drawable {
        val page = ColorUtils.setAlphaComponent(context.getColorFromAttr(R.attr.primaryInverseColor), 255)
        val fill = ColorUtils.compositeColors(context.getColorFromAttr(R.attr.primaryShadeDarkColor), page)
        val edge = ColorUtils.blendARGB(fill, context.getColorFromAttr(R.attr.primaryColor), EDGE)
        return LayerDrawable(arrayOf(ColorDrawable(edge), ColorDrawable(fill))).apply { setLayerInset(1, 0, 1.dpToPx(), 0, 1.dpToPx()) }
    }

    private fun topOver(held: View, host: View, rowHeight: Int): Int {
        val at = IntArray(2).also { held.getLocationInWindow(it) }
        val hostAt = IntArray(2).also { host.getLocationInWindow(it) }
        return at[1] - hostAt[1] + held.height / 2 - rowHeight / 2
    }

    private fun rebind(cells: LinearLayout, buttons: List<HoldButton>) {
        val byId = buttons.associateBy { it.id }
        (0 until cells.childCount).mapNotNull { cells.getChildAt(it) as? TextView }.forEach { cell -> byId[cell.tag]?.let { bind(cell, it) } }
    }

    private fun bind(cell: TextView, b: HoldButton) {
        cell.text = b.label
        cell.contentDescription = b.fullLabel
        cell.alpha = if (b.enabled) 1f else 0.4f
        cell.setTag(R.id.holdButton, b)
    }

    private val COLORS = mapOf("delete" to Style.DANGER, "uninstall" to Style.DANGER, "stop-update" to Style.DANGER, "pause-update" to ProjectRegistry.T3_AMBER,
        "resume-update" to Style.Palette.GREEN, "later" to Style.Palette.BLUE)

    private fun cell(context: Context, b: HoldButton, stayed: () -> Unit) = TextView(context, null, 0, R.style.TextSmall).apply {
        tag = b.id
        bind(this, b)
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_PX, context.resources.getDimension(R.dimen.size_small))
        setPadding(2.dpToPx(), 0, 2.dpToPx(), 0)
        compoundDrawablePadding = 2.dpToPx()
        setCompoundDrawablesRelativeWithIntrinsicBounds(0, b.icon, 0, 0)
        COLORS[b.id]?.takeIf { app.olauncher.helper.Lists.on(context) }?.let { color ->
            setTextColor(color)
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(this, android.content.res.ColorStateList.valueOf(color))
        }
        isClickable = true
        setOnClickListener {
            val now = getTag(R.id.holdButton) as? HoldButton ?: return@setOnClickListener
            if (!now.enabled) return@setOnClickListener
            if (now.stays) {
                now.run()
                stayed()
            } else {
                close()
                now.run()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun backdrop(context: Context, onHoldAt: ((Float, Float) -> Unit)?) = View(context).apply {
        isClickable = true
        contentDescription = context.getString(R.string.close)
        setOnClickListener { close() }
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var pending: Runnable? = null
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    val x = e.rawX
                    val y = e.rawY
                    pending = Runnable {
                        pending = null
                        close()
                        onHoldAt?.invoke(x, y)
                    }.also { v.postDelayed(it, ViewConfiguration.getLongPressTimeout().toLong()) }
                }
                MotionEvent.ACTION_MOVE -> if (Math.abs(e.rawX - downX) > slop || Math.abs(e.rawY - downY) > slop) {
                    pending?.let { v.removeCallbacks(it) }
                    pending = null
                }
                MotionEvent.ACTION_UP -> {
                    val wasTap = pending != null
                    pending?.let { v.removeCallbacks(it) }
                    pending = null
                    if (wasTap) close()
                }
                MotionEvent.ACTION_CANCEL -> {
                    pending?.let { v.removeCallbacks(it) }
                    pending = null
                }
            }
            true
        }
    }

    private fun Context.activity(): android.app.Activity? {
        var c: Context? = this
        while (c is ContextWrapper) {
            if (c is android.app.Activity) return c
            c = c.baseContext
        }
        return null
    }
}

internal object CellDrag {

    @SuppressLint("ClickableViewAccessibility")
    fun enable(row: LinearLayout, idOf: (View) -> String?, onMoved: (List<String>, String) -> Unit) {
        (0 until row.childCount).map { row.getChildAt(it) }.filter { idOf(it) != null }.forEach { cell ->
            var dragging = false
            var startX = 0f
            var cells: List<View> = emptyList()
            var slot = 0f
            var firstLeft = 0f
            var target = 0
            cell.setOnLongClickListener {
                val shown = (0 until row.childCount).map { row.getChildAt(it) }.filter { it.visibility == View.VISIBLE && idOf(it) != null }
                if (shown.size < 2 || cell !in shown) return@setOnLongClickListener false
                dragging = true
                cells = shown
                slot = (shown[1].left - shown[0].left).toFloat()
                firstLeft = shown[0].left.toFloat()
                target = shown.indexOf(cell)
                cell.animate().scaleX(1.15f).scaleY(1.15f).setDuration(120).start()
                cell.translationZ = 8.dpToPx().toFloat()
                cell.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                row.requestDisallowInterceptTouchEvent(true)
                true
            }
            cell.setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = e.rawX
                        false
                    }
                    MotionEvent.ACTION_MOVE -> if (!dragging) false else {
                        val dx = e.rawX - startX
                        cell.translationX = dx
                        val at = HoldRowOrder.slot(cell.left + dx, firstLeft, slot, cells.size)
                        if (at != target) {
                            target = at
                            val order = HoldRowOrder.placed(cells, cell, at)
                            cells.forEach { c ->
                                if (c !== cell) c.animate().translationX((order.indexOf(c) - cells.indexOf(c)) * slot).setDuration(120).start()
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (!dragging) false else {
                        dragging = false
                        val before = cells
                        val order = HoldRowOrder.placed(before, cell, target)
                        row.post {
                            before.forEach { c ->
                                c.animate().cancel()
                                c.translationX = 0f
                                c.scaleX = 1f
                                c.scaleY = 1f
                                c.translationZ = 0f
                            }
                            if (order != before) {
                                val all = (0 until row.childCount).map { row.getChildAt(it) }
                                val slots = all.indices.filter { all[it] in before }
                                val next = all.toMutableList()
                                slots.forEachIndexed { n, i -> next[i] = order[n] }
                                row.removeAllViews()
                                next.forEach { row.addView(it) }
                                onMoved(order.mapNotNull(idOf), idOf(cell) ?: return@post)
                            }
                        }
                        true
                    }
                    else -> false
                }
            }
        }
    }
}
