package app.olauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import app.olauncher.R
import app.olauncher.helper.Arrangement
import app.olauncher.helper.Formats
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr

internal interface PageHost : ScrollKeeper {
    fun lock(on: Boolean)
}

internal fun dayWords(context: Context, count: Int): String = context.resources.getQuantityString(R.plurals.lists_n_days, count, count)

internal object ListRows {

    const val STATUS = "status"

    fun offline(context: Context, updatedAt: Long?, retry: (DataListPageFragment) -> Unit = { it.reload() }): DataRow =
        status(context.getString(R.string.lists_offline), StatIcons.WARNING,
            updatedAt?.let { context.getString(R.string.lists_updated, Formats.timeOrDate(context, it)) }, retry)

    fun unreached(context: Context, unread: Boolean, rows: List<DataRow>): List<DataRow> =
        if (unread && rows.isEmpty() && app.olauncher.helper.Lists.on(context)) listOf(offline(context, null)) else rows

    fun withOffline(context: Context, offline: Boolean, updatedAt: Long?, rows: List<DataRow>): List<DataRow> =
        if (offline) listOf(offline(context, updatedAt)) + rows.filter { !it.status } else rows

    fun failed(context: Context, last: List<DataRow>, retry: (DataListPageFragment) -> Unit = { it.reload() }): List<DataRow> =
        listOf(status(context.getString(R.string.lists_failed), StatIcons.WARNING, context.getString(R.string.lists_try_again), retry)) + last.filter { !it.status }

    fun status(name: String, icon: String, value: String?, onTap: ((DataListPageFragment) -> Unit)? = null, color: Int? = null): DataRow =
        DataRow(STATUS + "/" + name, name, icon, color, value, onTap = onTap?.let { tap -> { f -> (f as? DataListPageFragment)?.let(tap) } }, dim = color == null, status = true)

    fun missing(key: String, name: String, icon: String, color: Int?, what: String, onTap: ((androidx.fragment.app.Fragment) -> Unit)? = null): DataRow =
        DataRow(key, name, icon, color, what, onTap = onTap, missing = true)

    fun ranked(rows: List<DataRow>, amounts: List<Float>): List<DataRow> {
        val most = amounts.maxOrNull()?.takeIf { it > 0f } ?: return rows
        return rows.mapIndexed { i, r -> r.with(bar = (amounts.getOrElse(i) { 0f } / most).coerceIn(0f, 1f)) }
    }

    fun shown(context: Context, arrangeName: String?, rows: List<DataRow>): List<DataRow> {
        val own = rows.filter { !it.status && it.part == null }
        val byKey = own.associateBy { it.key }
        return if (arrangeName == null) own else Arrangement.shown(context, arrangeName, own.map { it.key }).mapNotNull { byKey[it] }
    }
}

internal class RowBar(private val share: Float, private val color: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        val side = StatListFragment.ROW_SIDE_DP.dpToPx()
        val left = (bounds.left + side + (StatListFragment.ROW_ICON_DP + StatListFragment.ROW_GAP_DP).dpToPx()).toFloat()
        val right = (bounds.right - side).toFloat()
        val bottom = bounds.bottom - 4.dpToPx().toFloat()
        val top = bottom - 3.dpToPx()
        val round = 1.5f.dp()
        paint.color = ColorUtils.setAlphaComponent(color, 40)
        canvas.drawRoundRect(left, top, right, bottom, round, round, paint)
        if (share <= 0f) return
        paint.color = color
        canvas.drawRoundRect(left, top, left + (right - left) * share.coerceIn(0.01f, 1f), bottom, round, round, paint)
    }

    private fun Float.dp() = this * 1.dpToPx()

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

private const val OPENS_DP = 16

internal fun ListPageFragment.heading(name: String, filled: Boolean): View {
    val context = requireContext()
    val color = titleIconColor ?: context.getColorFromAttr(R.attr.primaryColor)
    val side = StatListFragment.ROW_SIDE_DP.dpToPx()
    return LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(side, 14.dpToPx(), side, 2.dpToPx())
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = name
            textSize = Style.TEXT_SMALL
            isAllCaps = true
            letterSpacing = 0.08f
            setTypeface(typeface, Typeface.BOLD)
            if (filled) {
                setPadding(7.dpToPx(), 1.dpToPx(), 7.dpToPx(), 1.dpToPx())
                setBackgroundColor(color)
                setShadowLayer(0f, 0f, 0f, 0)
                setTextColor(Style.inkOn(ColorUtils.calculateLuminance(color) > 0.4))
            } else setTextColor(color)
            ViewCompat.setAccessibilityHeading(this, true)
        })
        addView(View(context).apply { setBackgroundColor(ColorUtils.setAlphaComponent(color, 80)) },
            LinearLayout.LayoutParams(0, 1.dpToPx(), 1f).apply { marginStart = 10.dpToPx() })
    }
}

internal fun ListPageFragment.dataRowView(r: DataRow, blankValue: Boolean = false): View {
    val context = requireContext()
    val ink = context.getColorFromAttr(R.attr.primaryColor)
    val color = r.color ?: if (r.faint) ColorUtils.setAlphaComponent(ink, 120) else ink
    val value = r.value?.let { RowLooks.shown(context, r.valueThing, it) } ?: "".takeIf { r.opens }
    val row = if (r.placeIcon) placeIconRow(r.name, r.icon, color, value) else row(r.name, r.icon, color, if (blankValue) value.orEmpty() else value, locked = r.locked)
    val group = row as? ViewGroup
    r.iconDrawable?.invoke(context)?.let { group?.getChildAt(0)?.background = it }
    if (r.wrap) (group?.getChildAt(1) as? TextView)?.wrapped()
    r.nameColor?.let { c -> (group?.getChildAt(1) as? TextView)?.setTextColor(c) }
    if (r.dim) row.alpha = 0.45f
    if (r.missing) row.alpha = 0.6f
    r.bar?.let { row.foreground = RowBar(it, color) }
    if (r.dimHint) (group?.getChildAt(2) as? TextView)?.alpha = 0.3f
    r.valueColor?.let { c -> (group?.getChildAt(2) as? TextView)?.apply { setTextColor(c); alpha = 1f } }
    if (r.opens) (group?.getChildAt(2) as? TextView)?.let { v ->
        val side = OPENS_DP.dpToPx()
        v.compoundDrawablePadding = 6.dpToPx()
        v.setCompoundDrawables(null, null, StatIcons.drawable(FolderIcons.OPENS, ink, side).apply { setBounds(0, 0, side, side) }, null)
    }
    if (r.rank != null && !r.locked) (group?.getChildAt(2) as? TextView)?.showRank(r.rank, value.orEmpty(), ink)
    if (r.under != null && group is FlatRow) group.addUnder(r.under, r.underColor)
    return row
}

private fun TextView.showRank(rank: String, value: String, ink: Int) {
    alpha = 1f
    text = android.text.SpannableStringBuilder("$rank  $value").apply {
        setSpan(android.text.style.ForegroundColorSpan(ProjectRegistry.T3_AMBER), 0, rank.length, 0)
        setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, rank.length, 0)
        setSpan(android.text.style.ForegroundColorSpan(ColorUtils.setAlphaComponent(ink, 140)), rank.length, length, 0)
    }
}

private fun FlatRow.addUnder(words: String, color: Int?) {
    val name = getChildAt(1) as? TextView ?: return
    val place = name.layoutParams
    val top = name.lineHeight
    removeViewAt(1)
    addView(LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(name, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = words
            textSize = Style.TEXT_BODY
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(color ?: ColorUtils.setAlphaComponent(context.getColorFromAttr(R.attr.primaryColor), 140))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }, 1, place)
    gravity = android.view.Gravity.TOP
    fun level(v: View?, height: Int) = (v?.layoutParams as? LinearLayout.LayoutParams)?.let { it.topMargin = ((top - height) / 2).coerceAtLeast(0) }
    level(getChildAt(0), StatListFragment.ROW_ICON_DP.dpToPx())
    (getChildAt(2) as? TextView)?.let { level(it, it.lineHeight) }
}
