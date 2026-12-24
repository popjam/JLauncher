package app.olauncher.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import app.olauncher.R
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import java.time.LocalDate

// Settings › Cards: how cards look on every page, with a live example card pinned at the top and the
// settings in two cards, Title and Toggles, each choice a small picture of a card.

/** The Cards page's rows: a Title card (style, size, side) and a Toggles card (style, and with Tags their layout and size) */
internal fun SettingsFragment.cardsRows(): SettingsBaseFragment.Rows {
    val context = requireContext()
    val controls = CardControls.style(context)
    val title = CardLook.titleStyle(context)
    val tagMode = CardLook.tagMode(context)
    val tags = controls == ControlStyle.TAGS
    // Title side moves the title tag and the bottom tags (not Spread's, which take the whole edge)
    val sideMatters = title == TitleStyle.TAG || (tags && tagMode != TagMode.SPREAD)
    fun chips(key: String, name: Int, about: Int, chips: List<Chip>, selected: Int, columns: Int = chips.size, enabled: Boolean = true,
              level: Int = 0, onPick: (Int) -> Unit) =
        SettingRow(key, getString(name), getString(about), control = Control.Chips(chips, selected, columns) { onPick(it); render() },
            level = level, enabled = enabled)
    return SettingsBaseFragment.Rows(
        if (app.olauncher.helper.Lists.on(context)) segment("pageStyle", getString(R.string.lists_page_style), R.string.info_lists_page_style,
            listOf(getString(R.string.lists_style_lists), getString(R.string.lists_style_cards)), app.olauncher.helper.Lists.STYLES.indexOf(app.olauncher.helper.Lists.style(context))) {
            app.olauncher.helper.Lists.setStyle(context, app.olauncher.helper.Lists.STYLES[it])
            render()
        } else null,
        *(if (app.olauncher.helper.Lists.pages(context)) emptyArray() else arrayOf<SettingItem?>(
        SettingLabel(getString(R.string.card_group_title)),
        chips("cardTitle", R.string.card_title_style, R.string.info_card_title_style,
            TitleStyle.entries.map { Chip(getString(it.label), titlePicture(it)) }, title.ordinal) {
            CardLook.setTitleStyle(context, TitleStyle.entries[it])
        },
        segment("cardTitleSize", getString(R.string.card_title_size), R.string.info_card_title_size,
            TitleSize.entries.map { getString(it.label) }, CardLook.titleSize(context).ordinal) {
            CardLook.setTitleSize(context, TitleSize.entries[it])
            render()
        },
        chips("cardTitleSide", R.string.card_title_side, R.string.info_card_title_side,
            TitleSide.entries.map { Chip(getString(it.label), sidePicture(it)) }, CardLook.titleSide(context).ordinal, enabled = sideMatters) {
            CardLook.setTitleSide(context, TitleSide.entries[it])
        },
        SettingLabel(getString(R.string.card_group_toggles)),
        chips("cardControls", R.string.card_controls, R.string.info_card_controls,
            ControlStyle.entries.map { Chip(getString(it.label), controlPicture(it)) }, controls.ordinal, columns = 3) {
            CardControls.set(context, ControlStyle.entries[it])
        },
        if (tags) chips("cardTags", R.string.card_tags_layout, R.string.info_card_tags_layout,
            TagMode.entries.map { Chip(getString(it.label), tagsPicture(it)) }, tagMode.ordinal) {
            CardLook.setTagMode(context, TagMode.entries[it])
        } else null,
        if (tags) segment("cardTagSize", getString(R.string.card_tags_size), R.string.info_card_tags_size,
            TagSize.entries.map { getString(it.label) }, CardLook.tagSize(context).ordinal) {
            CardLook.setTagSize(context, TagSize.entries[it])
            render()
        } else null,
        )),
    )
}

// --- The chips' pictures: a mini card (44 × 28 dp), the part that shows the choice in the first colour ---

private val density get() = android.content.res.Resources.getSystem().displayMetrics.density

private class Mini(val canvas: Canvas, val box: RectF, val mark: Int, val outline: Int) {
    val d = density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = d; color = outline }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    /** The card's body from [top] to [bottom] (px down from the box's top / up from its bottom) */
    fun body(top: Float = 0f, bottom: Float = 0f): RectF {
        val r = RectF(box.left, box.top + top, box.right, box.bottom - bottom)
        canvas.drawRoundRect(r, 6 * d, 6 * d, stroke)
        return r
    }

    fun bar(left: Float, top: Float, width: Float, height: Float, marked: Boolean, radius: Float = height / 2) {
        fill.color = if (marked) mark else outline
        canvas.drawRoundRect(RectF(left, top, left + width, top + height), radius, radius, fill)
    }

    /** A title line at the body's top-left */
    fun title(body: RectF, marked: Boolean, width: Float = 16 * d) = bar(body.left + 5 * d, body.top + 5 * d, width, 3 * d, marked)

    /** A tab under the body's bottom edge at [left] */
    fun tabBelow(body: RectF, left: Float, width: Float) = bar(left, body.bottom - 1 * d, width, 5 * d, true, 2 * d)

    /** A tab over the body's top edge at [left] */
    fun tabAbove(body: RectF, left: Float, width: Float) = bar(left, body.top - 5 * d, width, 6 * d, true, 2 * d)
}

private fun picture(draw: Mini.() -> Unit): (Canvas, RectF, Int, Int) -> Unit = { canvas, box, mark, outline -> Mini(canvas, box, mark, outline).draw() }

private fun titlePicture(style: TitleStyle) = picture {
    when (style) {
        TitleStyle.DIVIDER -> {
            val b = body()
            title(b, true)
            bar(b.left + 4 * d, b.top + 11 * d, b.width() - 8 * d, 1 * d, true, 0f)
        }
        TitleStyle.PLAIN -> title(body(), true)
        TitleStyle.TAG -> {
            val b = body(top = 6 * d)
            tabAbove(b, b.left + 6 * d, 16 * d)
        }
    }
}

private fun sidePicture(side: TitleSide) = picture {
    val b = body(top = 4 * d, bottom = 4 * d)
    val left = side == TitleSide.LEFT
    tabAbove(b, if (left) b.left + 5 * d else b.right - 19 * d, 14 * d)
    tabBelow(b, if (left) b.right - 17 * d else b.left + 5 * d, 12 * d)
}

private fun controlPicture(style: ControlStyle) = picture {
    when (style) {
        ControlStyle.CORNER -> {
            val b = body()
            title(b, false, 12 * d)
            bar(b.right - 16 * d, b.top + 4 * d, 11 * d, 4 * d, true)
        }
        ControlStyle.FOOTER -> {
            val b = body()
            title(b, false)
            bar(b.left + 3 * d, b.bottom - 8 * d, b.width() - 6 * d, 5 * d, true, 2 * d)
        }
        ControlStyle.BAR -> {
            val b = body()
            title(b, false)
            bar(b.left + 4 * d, b.top + 11 * d, b.width() - 8 * d, 5 * d, true)
        }
        ControlStyle.TITLE -> {
            val b = body()
            title(b, false, 12 * d)
            bar(b.left + 19 * d, b.top + 5 * d, 10 * d, 3 * d, true)
        }
        ControlStyle.TAGS -> {
            val b = body(bottom = 5 * d)
            title(b, false)
            tabBelow(b, b.right - 19 * d, 14 * d)
        }
    }
}

private fun tagsPicture(mode: TagMode) = picture {
    val b = body(bottom = 5 * d)
    title(b, false)
    when (mode) {
        TagMode.ONE -> tabBelow(b, b.right - 23 * d, 18 * d)
        TagMode.SEPARATE -> {
            tabBelow(b, b.right - 27 * d, 5 * d)
            tabBelow(b, b.right - 20 * d, 9 * d)
            tabBelow(b, b.right - 9 * d, 5 * d)
        }
        TagMode.SPREAD -> {
            val w = (b.width() - 10 * d - 4 * d) / 3
            (0 until 3).forEach { tabBelow(b, b.left + 5 * d + it * (w + 2 * d), w) }
        }
    }
}

/**
 * The example card at the top of Settings › Cards, drawn by the same [CardPageFragment.Card] as every
 * page's, so it shows each setting as it's changed: a title, a period control (Week / Month / Year,
 * stepping back through their dates), a little chart that follows it, and a button. It stays pinned at
 * the top while the settings scroll.
 */
internal fun SettingsFragment.cardMockup() {
    val context = requireContext()
    val values = listOf(listOf(3f, 5f, 2f, 4f), listOf(4f, 2f, 5f, 3f), listOf(2f, 4f, 3f, 5f), listOf(5f, 3f, 4f, 2f))
    val figures = listOf("3.5", "3.4", "3.6", "3.3")
    val chart = StatSceneView(context)
    val button = cardButton(context, cardColor(), getString(R.string.card_mockup_action)) {}
    val body = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(chart, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 16.dpToPx() })
        addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    val modes = listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR)
    val card = periodCard(getString(R.string.card_mockup_title), modes, first = LocalDate.now().minusYears(2)) { card, shown ->
        if (body.parent == null) card.addBody(body)
        val pick = (modes.indexOf(shown.mode).coerceAtLeast(0) + shown.back) % values.size
        val bars = values[pick]
        chart.setScene { s ->
            val h = s.dp(42f)
            s.text(figures[pick], 0f, h / 2 + s.sp(9f), ink, s.sp(24f), android.graphics.Paint.Align.LEFT, bold = true)
            val left = s.dp(56f)
            val column = (s.width - left) / bars.size
            bars.forEachIndexed { i, v ->
                val x = left + i * column
                s.rect(x + s.dp(3f), h - h * v / 5f, x + column - s.dp(3f), h, faint(if (i == bars.lastIndex) 220 else 110), s.dp(4f))
            }
            s.height = h
        }
    }
    // Pinned: in its own strip at the top of the list, kept in view as the rows scroll under it
    cards.removeView(card.root)
    val pinned = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        outlineProvider = null
        translationZ = 2.dpToPx().toFloat()
        addView(card.root, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(12.dpToPx(), 4.dpToPx(), 12.dpToPx(), 12.dpToPx())
        })
        addView(View(context).apply { setBackgroundColor(faint(30)) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dpToPx()))
    }
    cards.addView(pinned, 0)
    // The page's colour, opaque (the theme's shade is see-through), so what scrolls under the example is hidden
    val panel = androidx.core.graphics.ColorUtils.setAlphaComponent(requireContext().getColorFromAttr(R.attr.primaryShadeDarkColor), 255)
    fun pin(y: Int) {
        val top = cards.top + pinned.top
        val by = maxOf(0, y - top)
        pinned.translationY = by.toFloat()
        // Solid while rows pass under it
        if (by > 0) pinned.setBackgroundColor(panel) else pinned.background = null
    }
    scrollView()?.let { scroll ->
        scroll.setOnScrollChangeListener { _, _, y, _, _ -> if (pinned.isAttachedToWindow) pin(y) }
        pinned.post { pin(scroll.scrollY) }
    }
}
