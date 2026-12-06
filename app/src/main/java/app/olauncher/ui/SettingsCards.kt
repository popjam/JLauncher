package app.olauncher.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import app.olauncher.R
import app.olauncher.helper.dpToPx

// Settings › Cards: how cards look on every page, with a live example card pinned at the top.

/** The Cards page's rows: title style and size, where toggles go, and (with Tags) how the tags are cut */
internal fun SettingsFragment.cardsRows(): SettingsBaseFragment.Rows {
    val context = requireContext()
    val controls = CardControls.style(context)
    return SettingsBaseFragment.Rows(
        segment("cardTitle", getString(R.string.card_title_style), R.string.info_card_title_style,
            TitleStyle.entries.map { getString(it.label) }, CardLook.titleStyle(context).ordinal) {
            CardLook.setTitleStyle(context, TitleStyle.entries[it])
            render()
        },
        segment("cardTitleSize", getString(R.string.card_title_size), R.string.info_card_title_size,
            TitleSize.entries.map { getString(it.label) }, CardLook.titleSize(context).ordinal) {
            CardLook.setTitleSize(context, TitleSize.entries[it])
            render()
        },
        cycle("cardControls", getString(R.string.card_controls), R.string.info_card_controls,
            ControlStyle.entries.map { getString(it.label) }, controls.ordinal) {
            CardControls.set(context, ControlStyle.entries[it])
            render()
        },
        // Only while toggles are tags
        if (controls == ControlStyle.TAGS) segment("cardTags", getString(R.string.card_tags_layout), R.string.info_card_tags_layout,
            TagMode.entries.map { getString(it.label) }, CardLook.tagMode(context).ordinal, level = 1) {
            CardLook.setTagMode(context, TagMode.entries[it])
            render()
        } else null,
    )
}

/**
 * The example card at the top of Settings › Cards, drawn by the same [CardPageFragment.Card] as every
 * page's, so it shows each setting as it's changed: a title, a little chart whose values follow its
 * Week / Month / Year toggle, and a button. It stays pinned at the top while the settings scroll.
 */
internal fun SettingsFragment.cardMockup() {
    val context = requireContext()
    val values = listOf(listOf(3f, 5f, 2f, 4f), listOf(4f, 2f, 5f, 3f), listOf(2f, 4f, 3f, 5f))
    val figures = listOf("3.5", "3.4", "3.6")
    val chart = StatSceneView(context)
    val button = cardButton(context, cardColor(), getString(R.string.card_mockup_action)) {}
    val body = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(chart, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 16.dpToPx() })
        addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    val card = toggleCard(getString(R.string.card_mockup_title),
        listOf(getString(R.string.period_week), getString(R.string.period_month), getString(R.string.period_year))) { card, picked ->
        if (body.parent == null) card.addBody(body)
        val bars = values[picked]
        chart.setScene { s ->
            val h = s.dp(42f)
            s.text(figures[picked], 0f, h / 2 + s.sp(9f), ink, s.sp(24f), android.graphics.Paint.Align.LEFT, bold = true)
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
    val panel = Style.panel(darkPage)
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
