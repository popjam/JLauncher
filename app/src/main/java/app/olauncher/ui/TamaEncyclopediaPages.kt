package app.olauncher.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import app.olauncher.R
import app.olauncher.helper.TamaEncyclopediaData
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.tama.TamaColors
import app.olauncher.tama.TamaTheme

/**
 * Swipes left and right through sibling encyclopedia pages (Games room + 26 games, 14 characters, or
 * the articles in one group). Registered at `R.id.tamaEncyclopediaPageFragment` in `nav_graph.xml`.
 */
class TamaEncyclopediaPagerFragment : DetailPagerFragment() {
    override val listId: String get() = "tama.encyclopedia." + groupId()
    override fun newPage() = TamaEncyclopediaPageFragment()
    override fun newPage(key: String): androidx.fragment.app.Fragment =
        if (app.olauncher.helper.Lists.pages(requireContext())) DataListPageFragment.of(TamaPageRows.SOURCE, key) else newPage()
    override fun args(key: String) = TamaEncyclopediaPageFragment.args(key).apply {
        putString(DataLists.SOURCE, TamaPageRows.SOURCE)
        putString(DataLists.KEY, key)
    }
    override fun keyOf(args: Bundle) = args.getString(TamaEncyclopediaPageFragment.SLUG).orEmpty()
    override fun listKeys(context: Context): List<String> =
        TamaEncyclopediaData.siblingSlugs(TamaEncyclopedia.load(context), keyOf(requireArguments()))

    private fun groupId(): String {
        val ctx = context ?: return ""
        return TamaEncyclopedia.load(ctx).bySlug[keyOf(requireArguments())]?.groupId.orEmpty()
    }
}

/**
 * One Tama encyclopedia card page: article, character, or game.
 * Starts with a nested swipeable screenshot strip (tapping opens [TamaViewerFragment]), followed by
 * standard JLauncher bubble cards ([Card]). Swiping up opens the page's folder; holding the olive
 * banner opens Tama's settings.
 */
class TamaEncyclopediaPageFragment : ProjectCardPageFragment() {

    companion object {
        const val SLUG = "tamaEncSlug"
        fun args(slug: String) = bundleOf(SLUG to slug)
        fun route(slug: String, label: String = slug) =
            NavRoute(R.id.tamaEncyclopediaPageFragment, args(slug), label)
    }

    override val projectId = TamaEncyclopedia.PROJECT_ID
    private val slug get() = requireArguments().getString(SLUG).orEmpty()
    private val encyclopedia get() = TamaEncyclopedia.load(requireContext())
    private val page get() = encyclopedia.bySlug[slug]

    override val title: String get() = page?.title ?: slug
    override val icon: String? get() = project?.icon ?: StatIcons.BOOK
    override val headerColor: Int get() = project?.color ?: TamaColors.OLIVE
    override val folderPath: String get() = page?.let { TamaEncyclopediaData.folderPath(it) } ?: "tama/encyclopedia"
    override val settingsPath: String get() = TamaEncyclopedia.PROJECT_ID
    override val scrollKey: String? get() = slug

    private val themeWatcher: (TamaTheme) -> Unit = {
        if (isAdded && view != null) rebuild()
    }

    override fun onStart() {
        super.onStart()
        TamaTheme.watch(themeWatcher)
    }

    override fun onStop() {
        TamaTheme.unwatch(themeWatcher)
        super.onStop()
    }

    override fun ownCards() {
        val p = page ?: return
        val context = requireContext()

        // 1. Every card page starts with a nested swipeable screenshot strip.
        if (p.screens.isNotEmpty()) {
            cards.addView(
                TamaScreenshotCarousel(context, p.screens) { index ->
                    Nav.open(this, TamaViewerFragment.route(p.slug, index, p.title))
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = 12.dpToPx()
                },
            )
        }

        // Plain intro under the strip when present.
        if (p.intro.isNotBlank()) {
            cards.addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = p.intro
                textSize = Style.TEXT_BODY
                setTextColor(faint(215))
                setLineSpacing(0f, 1.25f)
                setPadding(18.dpToPx(), 10.dpToPx(), 18.dpToPx(), 2.dpToPx())
            })
        }

        when (p.kind) {
            TamaEncyclopediaData.KIND_CHARACTER -> renderCharacter(p)
            TamaEncyclopediaData.KIND_GAME -> renderGame(p)
            else -> renderArticle(p)
        }

        if (p.related.isNotEmpty()) renderRelated(p.related)
    }

    // --- Article ---

    private fun renderArticle(p: TamaEncyclopediaData.Page) {
        p.sections.forEach { sec ->
            val card = Card(sec.title)
            val body = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
            card.addBody(body)

            sec.text?.takeIf { it.isNotBlank() }?.let { body.addView(bodyText(card, it, bottomDp = 8)) }

            if (sec.items.isNotEmpty()) {
                sec.items.forEachIndexed { idx, item ->
                    body.addView(bulletRow(card, item, first = idx == 0 && sec.text.isNullOrBlank()))
                }
            }

            sec.table?.let { tbl ->
                addTable(card, body, tbl, topGap = body.childCount > 0)
            }

            if (sec.richRows.isNotEmpty()) {
                addRichRows(card, body, sec.richRows, topGap = body.childCount > 0)
            }

            if (sec.subtables.isNotEmpty()) {
                addSubTables(card, body, sec.subtables, topGap = body.childCount > 0)
            }

            sec.evolution?.let { evo ->
                addEvolution(card, body, evo)
            }

            sec.note?.takeIf { it.isNotBlank() }?.let { note ->
                body.addView(card.textView(Style.TEXT_SMALL, 155).apply {
                    text = note
                    setLineSpacing(0f, 1.2f)
                    updatePadding(top = if (body.childCount > 0) 10.dpToPx() else 0)
                })
            }
        }
    }

    // --- Character ---

    private fun renderCharacter(p: TamaEncyclopediaData.Page) {
        // Animations card
        if (p.animations.isNotEmpty()) {
            val animCard = Card(getString(R.string.tama_enc_animations))
            val body = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
            animCard.addBody(body)
            val cols = 2
            val chunked = p.animations.chunked(cols)
            chunked.forEachIndexed { rowIdx, rowAnims ->
                val row = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.HORIZONTAL
                    if (rowIdx > 0) updatePadding(top = 12.dpToPx())
                }
                rowAnims.forEachIndexed { colIdx, anim ->
                    val cell = LinearLayout(requireContext()).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                    }
                    cell.addView(
                        TamaAnimationView(requireContext(), anim),
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 84.dpToPx()),
                    )
                    cell.addView(animCard.textView(Style.TEXT_SMALL, 235).apply {
                        text = anim.label
                        setTypeface(typeface, Typeface.BOLD)
                        gravity = Gravity.CENTER
                        updatePadding(top = 6.dpToPx())
                    })
                    cell.addView(animCard.textView(Style.TEXT_SMALL, 145).apply {
                        text = anim.caption
                        gravity = Gravity.CENTER
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        updatePadding(top = 2.dpToPx())
                    })
                    row.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (colIdx > 0) marginStart = 10.dpToPx()
                    })
                }
                if (rowAnims.size < cols) {
                    repeat(cols - rowAnims.size) {
                        row.addView(View(requireContext()), LinearLayout.LayoutParams(0, 0, 1f).apply {
                            marginStart = 10.dpToPx()
                        })
                    }
                }
                body.addView(row)
            }
        }

        // Profile card
        if (p.profile.isNotEmpty()) {
            val card = Card(getString(R.string.tama_enc_profile))
            val body = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
            card.addBody(body)
            var hasBlank = false
            p.profile.forEachIndexed { idx, (label, rawVal) ->
                if (rawVal.isBlank()) hasBlank = true
                if (idx > 0) body.addView(divider())
                body.addView(twoColRow(card, label, rawVal.ifBlank { "\u2014" }))
            }
            if (hasBlank) {
                body.addView(card.textView(Style.TEXT_SMALL, 150).apply {
                    text = getString(R.string.tama_enc_blank_traits)
                    updatePadding(top = 10.dpToPx())
                })
            }
        }

        // Evolves from / to card
        if (p.evolvesFrom.isNotEmpty() || p.evolvesTo.isNotEmpty()) {
            val card = Card(getString(R.string.tama_enc_evolution))
            val body = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
            card.addBody(body)
            if (p.evolvesFrom.isNotEmpty()) {
                body.addView(subHeading(card, getString(R.string.tama_enc_evolves_from), topDp = 0))
                p.evolvesFrom.forEachIndexed { idx, link ->
                    if (idx > 0) body.addView(divider())
                    body.addView(evoLinkRow(card, link))
                }
            }
            if (p.evolvesTo.isNotEmpty()) {
                body.addView(subHeading(card, getString(R.string.tama_enc_evolves_to), topDp = if (p.evolvesFrom.isNotEmpty()) 14 else 0))
                p.evolvesTo.forEachIndexed { idx, link ->
                    if (idx > 0) body.addView(divider())
                    body.addView(evoLinkRow(card, link))
                }
            }
        }
    }

    // --- Game ---

    private fun renderGame(p: TamaEncyclopediaData.Page) {
        val context = requireContext()
        val record = p.bit.takeIf { p.implemented && it >= 0 }?.let { bit ->
            runCatching { TamaEncyclopedia.gameRecordProvider?.invoke(context, bit) }.getOrNull()
        }

        // Status, unlock and (when wired) phone pet's unlock state + best score
        val statusCard = Card(getString(R.string.tama_enc_status))
        val statusBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        statusCard.addBody(statusBody)
        // The card's title already says Status: the first line is just the value
        statusBody.addView(bodyText(statusCard, p.status, topDp = 7, bottomDp = 7, alpha = 250))
        if (record != null) {
            statusBody.addView(divider())
            statusBody.addView(twoColRow(
                statusCard,
                getString(R.string.tama_enc_pet_state),
                getString(if (record.unlocked) R.string.tama_enc_unlocked else R.string.tama_enc_locked),
            ))
            statusBody.addView(divider())
            statusBody.addView(twoColRow(
                statusCard,
                getString(R.string.tama_enc_best_score),
                if (record.bestScore > 0) record.bestScore.toString() else "\u2014",
            ))
        }
        if (p.unlock.isNotBlank()) {
            statusBody.addView(divider())
            statusBody.addView(bodyText(statusCard, p.unlock, topDp = 8, bottomDp = 0, alpha = 175))
        }

        // Controls card
        if (p.controls.isNotEmpty()) {
            val ctrlCard = Card(getString(R.string.tama_enc_controls))
            val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            ctrlCard.addBody(body)
            p.controls.forEachIndexed { idx, c ->
                if (idx > 0) body.addView(divider())
                body.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                    updatePadding(top = 8.dpToPx(), bottom = 8.dpToPx())
                    addView(TextView(context, null, 0, R.style.TextSmall).apply {
                        text = c.button
                        textSize = Style.TEXT_SMALL
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(headerColor)
                        gravity = Gravity.CENTER
                        background = GradientDrawable().apply {
                            cornerRadius = 6.dpToPx().toFloat()
                            setStroke(1.dpToPx(), headerColor)
                        }
                    }, LinearLayout.LayoutParams(26.dpToPx(), 26.dpToPx()).apply { marginEnd = 12.dpToPx() })
                    addView(ctrlCard.textView(Style.TEXT_SMALL, 235).apply {
                        text = c.action
                        setLineSpacing(0f, 1.2f)
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                })
            }
        }

        // How to play
        if (p.notes.isNotBlank()) {
            val notesCard = Card(getString(R.string.tama_enc_how_to_play))
            notesCard.addBody(bodyText(notesCard, p.notes))
        }

        // Points
        if (p.stakes || p.pointsTable != null) {
            val ptsCard = Card(getString(R.string.tama_enc_points))
            val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            ptsCard.addBody(body)
            if (p.stakes) {
                body.addView(bodyText(ptsCard, getString(R.string.tama_enc_stakes)))
            } else {
                p.pointsTable?.let { addTable(ptsCard, body, it, topGap = false) }
            }
        }
    }

    // --- Shared building blocks ---

    private fun renderRelated(slugs: List<String>) {
        val context = requireContext()
        val enc = encyclopedia
        val card = Card(getString(R.string.tama_enc_related))
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        card.addBody(body)
        var added = 0
        slugs.forEach { target ->
            val label: String
            val groupLabel: String
            val iconPath: String?
            if (target == "characters") {
                label = getString(R.string.tama_enc_characters)
                groupLabel = ""
                iconPath = enc.bySlug["characters/6"]?.icon
            } else {
                val dest = enc.bySlug[target] ?: return@forEach
                label = dest.title
                groupLabel = dest.group
                iconPath = dest.icon
            }
            if (added > 0) body.addView(divider())
            body.addView(linkRow(card, label, groupLabel, iconPath) {
                TamaEncyclopedia.openLink(this, target)
            })
            added++
        }
    }

    private fun addTable(card: Card, parent: LinearLayout, table: TamaEncyclopediaData.Table, topGap: Boolean) {
        val context = requireContext()
        val wide = table.columns.size > 2
        if (topGap) parent.addView(View(context), LinearLayout.LayoutParams(1, 10.dpToPx()))
        if (!wide) {
            // 2-column table: crisp header + key/value rows
            if (table.columns.size == 2) {
                parent.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    updatePadding(bottom = 6.dpToPx())
                    addView(card.textView(Style.TEXT_SMALL, 130).apply {
                        text = table.columns[0]
                        setTypeface(typeface, Typeface.BOLD)
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(card.textView(Style.TEXT_SMALL, 130).apply {
                        text = table.columns[1]
                        setTypeface(typeface, Typeface.BOLD)
                        gravity = Gravity.END
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                })
            }
            table.rows.forEachIndexed { idx, row ->
                if (idx > 0 || table.columns.size == 2) parent.addView(divider())
                parent.addView(twoColRow(card, row.getOrElse(0) { "" }, row.getOrElse(1) { "" }))
            }
        } else {
            // Wide table (3+ columns): stacked rows with name + labelled details (fits Jelly Star cleanly)
            table.rows.forEachIndexed { idx, row ->
                if (idx > 0) parent.addView(divider())
                parent.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    updatePadding(top = 8.dpToPx(), bottom = 8.dpToPx())
                    addView(card.textView(Style.TEXT_BODY, 255).apply {
                        text = row.getOrElse(0) { "" }
                        setTypeface(typeface, Typeface.BOLD)
                    })
                    for (c in 1 until row.size) {
                        val value = row[c]
                        if (value.isBlank()) continue
                        val colName = table.columns.getOrNull(c).orEmpty()
                        addView(card.textView(Style.TEXT_SMALL, 185).apply {
                            text = if (colName.isNotBlank()) "$colName: $value" else value
                            setLineSpacing(0f, 1.2f)
                            updatePadding(top = 3.dpToPx())
                        })
                    }
                })
            }
        }
    }

    private fun addRichRows(card: Card, parent: LinearLayout, rows: List<TamaEncyclopediaData.RichRow>, topGap: Boolean) {
        val context = requireContext()
        val ripple = rippleId(context)
        if (topGap) parent.addView(View(context), LinearLayout.LayoutParams(1, 8.dpToPx()))
        rows.forEachIndexed { idx, r ->
            if (idx > 0) parent.addView(divider())
            val rowView = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                updatePadding(top = 9.dpToPx(), bottom = 9.dpToPx())
                if (r.link != null) {
                    setBackgroundResource(ripple)
                    setOnClickListener { TamaEncyclopedia.openLink(this@TamaEncyclopediaPageFragment, r.link) }
                }
            }
            when {
                r.icon != null -> {
                    rowView.addView(
                        TamaPixelView(context, r.icon, tile = true, aspectRatio = 1f, cornerRadiusDp = 6f),
                        LinearLayout.LayoutParams(34.dpToPx(), 34.dpToPx()).apply { marginEnd = 12.dpToPx() },
                    )
                }
                r.thumb != null -> {
                    rowView.addView(
                        TamaPixelView(context, r.thumb, tile = false, aspectRatio = 168f / 144f, cornerRadiusDp = 6f),
                        LinearLayout.LayoutParams(56.dpToPx(), 48.dpToPx()).apply { marginEnd = 12.dpToPx() },
                    )
                }
            }
            val textCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            textCol.addView(card.textView(Style.TEXT_BODY, 255).apply {
                text = if (r.link != null) "${r.name} \u203A" else r.name
                setTypeface(typeface, Typeface.BOLD)
            })
            r.details.forEach { d ->
                if (d.value.isBlank()) return@forEach
                val line = card.textView(Style.TEXT_SMALL, if (d.link != null) 255 else 180).apply {
                    text = if (d.label.isNotBlank()) "${d.label}: ${d.value}" else d.value
                    setLineSpacing(0f, 1.2f)
                    updatePadding(top = 3.dpToPx())
                    if (d.link != null) {
                        setTextColor(headerColor)
                        setOnClickListener { TamaEncyclopedia.openLink(this@TamaEncyclopediaPageFragment, d.link) }
                    }
                }
                textCol.addView(line)
            }
            rowView.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            parent.addView(rowView)
        }
    }

    private fun addSubTables(card: Card, parent: LinearLayout, subs: List<TamaEncyclopediaData.SubTable>, topGap: Boolean) {
        val context = requireContext()
        val ripple = rippleId(context)
        subs.forEachIndexed { idx, sub ->
            if (idx > 0 || topGap) parent.addView(View(context), LinearLayout.LayoutParams(1, 14.dpToPx()))
            parent.addView(card.textView(Style.TEXT_BODY, 255).apply {
                text = if (sub.link != null) "${sub.title} \u203A" else sub.title
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (sub.link != null) headerColor else ink)
                updatePadding(top = 4.dpToPx(), bottom = 4.dpToPx())
                if (sub.link != null) {
                    setBackgroundResource(ripple)
                    setOnClickListener { TamaEncyclopedia.openLink(this@TamaEncyclopediaPageFragment, sub.link) }
                }
            })
            sub.text?.takeIf { it.isNotBlank() }?.let {
                parent.addView(bodyText(card, it, topDp = 2, bottomDp = 4, alpha = 185))
            }
            if (sub.rows.isNotEmpty()) {
                addTable(card, parent, TamaEncyclopediaData.Table(sub.columns, sub.rows), topGap = false)
            }
        }
    }

    private fun addEvolution(card: Card, parent: LinearLayout, evo: TamaEncyclopediaData.Evolution) {
        val context = requireContext()
        val ripple = rippleId(context)
        evo.stages.forEachIndexed { sIdx, st ->
            if (st.characters.isEmpty()) return@forEachIndexed
            val heading = if (st.duration.isNotBlank()) "${st.name} \u00B7 ${st.duration}" else st.name
            parent.addView(subHeading(card, heading, topDp = if (sIdx == 0) 0 else 14))
            st.characters.forEachIndexed { cIdx, ch ->
                if (cIdx > 0) parent.addView(divider())
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    updatePadding(top = 8.dpToPx(), bottom = 8.dpToPx())
                    setBackgroundResource(ripple)
                    setOnClickListener { TamaEncyclopedia.openLink(this@TamaEncyclopediaPageFragment, ch.slug) }
                }
                if (ch.icon != null) {
                    row.addView(
                        TamaPixelView(context, ch.icon, tile = true, aspectRatio = 1f, cornerRadiusDp = 6f),
                        LinearLayout.LayoutParams(34.dpToPx(), 34.dpToPx()).apply { marginEnd = 12.dpToPx() },
                    )
                }
                val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                col.addView(card.textView(Style.TEXT_BODY, 255).apply {
                    text = "${ch.name} \u203A"
                    setTypeface(typeface, Typeface.BOLD)
                })
                ch.to.forEach { nxt ->
                    val label = if (nxt.condition.isNotBlank()) "\u2192 ${nxt.name} (${nxt.condition})" else "\u2192 ${nxt.name}"
                    col.addView(card.textView(Style.TEXT_SMALL, 175).apply {
                        text = label
                        updatePadding(top = 2.dpToPx())
                    })
                }
                row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                parent.addView(row)
            }
        }
        if (evo.others.isNotEmpty()) {
            parent.addView(subHeading(card, getString(R.string.tama_enc_other_characters), topDp = 16))
            evo.others.forEachIndexed { idx, ch ->
                if (idx > 0) parent.addView(divider())
                parent.addView(linkRow(card, ch.name, ch.stageName, ch.icon) {
                    TamaEncyclopedia.openLink(this, ch.slug)
                })
            }
        }
    }

    private fun evoLinkRow(card: Card, link: TamaEncyclopediaData.EvoLink): View =
        linkRow(card, link.name, link.condition, link.icon) {
            TamaEncyclopedia.openLink(this, link.slug)
        }

    private fun linkRow(card: Card, label: String, trailing: String, iconPath: String?, onTap: () -> Unit): View {
        val context = requireContext()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            updatePadding(top = 9.dpToPx(), bottom = 9.dpToPx())
            setBackgroundResource(rippleId(context))
            setOnClickListener { onTap() }
            if (iconPath != null) {
                addView(
                    TamaPixelView(context, iconPath, tile = true, aspectRatio = 1f, cornerRadiusDp = 6f),
                    LinearLayout.LayoutParams(28.dpToPx(), 28.dpToPx()).apply { marginEnd = 12.dpToPx() },
                )
            }
            addView(card.textView(Style.TEXT_BODY, 255).apply {
                text = label
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (trailing.isNotBlank()) {
                addView(card.textView(Style.TEXT_SMALL, 150).apply {
                    text = trailing
                    updatePadding(left = 10.dpToPx())
                })
            }
            addView(card.textView(Style.TEXT_BODY, 140).apply {
                text = "\u203A"
                updatePadding(left = 8.dpToPx())
            })
        }
    }

    private fun twoColRow(card: Card, label: String, value: String): View = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.HORIZONTAL
        updatePadding(top = 7.dpToPx(), bottom = 7.dpToPx())
        addView(card.textView(Style.TEXT_SMALL, 155).apply {
            text = label
            setLineSpacing(0f, 1.2f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))
        addView(card.textView(Style.TEXT_SMALL, 250).apply {
            text = value
            gravity = Gravity.END
            setLineSpacing(0f, 1.2f)
            updatePadding(left = 10.dpToPx())
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3f))
    }

    private fun bulletRow(card: Card, text: String, first: Boolean): View = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.TOP
        updatePadding(top = if (first) 0 else 6.dpToPx())
        addView(card.textView(Style.TEXT_SMALL, 140).apply {
            this.text = "\u2022"
            updatePadding(right = 8.dpToPx())
        })
        addView(card.textView(Style.TEXT_SMALL, 225).apply {
            this.text = text
            setLineSpacing(0f, 1.25f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun bodyText(card: Card, text: String, topDp: Int = 0, bottomDp: Int = 0, alpha: Int = 225): TextView =
        card.textView(Style.TEXT_SMALL, alpha).apply {
            this.text = text
            setLineSpacing(0f, 1.25f)
            updatePadding(top = topDp.dpToPx(), bottom = bottomDp.dpToPx())
        }

    private fun subHeading(card: Card, text: String, topDp: Int): TextView =
        card.textView(Style.TEXT_SMALL, 175).apply {
            this.text = text
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(headerColor)
            updatePadding(top = topDp.dpToPx(), bottom = 4.dpToPx())
        }

    private fun divider(): View = View(requireContext()).apply {
        setBackgroundColor(faint(28))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dpToPx())
    }

    private fun rippleId(context: Context): Int =
        TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId
}

/**
 * Full-screen screenshot viewer for an encyclopedia page: horizontal [ViewPager2] inside a
 * [PullDismissLayout] (swipe down closes, Back closes, Home closes automatically via the nav stack).
 */
class TamaViewerFragment : Fragment() {

    companion object {
        const val SLUG = "tamaViewerSlug"
        const val INDEX = "tamaViewerIndex"
        fun route(slug: String, index: Int, label: String = slug) =
            NavRoute(R.id.tamaViewerFragment, bundleOf(SLUG to slug, INDEX to index), label)
    }

    private var pager: ViewPager2? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val slug = requireArguments().getString(SLUG).orEmpty()
        val startIndex = requireArguments().getInt(INDEX, 0)
        val shots = TamaEncyclopedia.load(context).bySlug[slug]?.screens.orEmpty()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val bg = context.getColorFromAttr(R.attr.primaryShadeDarkColor)

        val counter = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_SMALL
            setTextColor(ColorUtils.setAlphaComponent(ink, 175))
            if (shots.isNotEmpty()) text = getString(R.string.tama_enc_counter, startIndex.coerceIn(shots.indices) + 1, shots.size)
        }
        val close = TextView(context, null, 0, R.style.TextLarge).apply {
            text = "\u00D7"
            textSize = Style.TEXT_LARGE
            setTextColor(ink)
            contentDescription = getString(R.string.close)
            setPadding(16.dpToPx(), 8.dpToPx(), 16.dpToPx(), 8.dpToPx())
            setOnClickListener { if (isAdded) findNavController().popBackStack() }
        }
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(20.dpToPx(), 44.dpToPx(), 8.dpToPx(), 8.dpToPx())
            addView(counter, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(close)
        }

        val viewPager = ViewPager2(context).apply {
            catchQuickSwipes()
            offscreenPageLimit = 1
            (getChildAt(0) as? ViewGroup)?.overScrollMode = View.OVER_SCROLL_NEVER
            adapter = object : FragmentStateAdapter(this@TamaViewerFragment) {
                override fun getItemCount(): Int = shots.size
                override fun createFragment(position: Int): Fragment =
                    TamaViewerSlideFragment.of(shots[position].img, shots[position].caption)
            }
            if (shots.isNotEmpty()) setCurrentItem(startIndex.coerceIn(shots.indices), false)
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    if (shots.isNotEmpty()) counter.text = getString(R.string.tama_enc_counter, position + 1, shots.size)
                }
            })
        }
        pager = viewPager

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            isClickable = true
            addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(viewPager, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        return PullDismissLayout(context).apply {
            addView(content)
            pullDown = true
            onPullUp = null
            onDismiss = { if (isAdded) findNavController().popBackStack() }
        }
    }

    override fun onDestroyView() {
        pager = null
        super.onDestroyView()
    }
}

/** One slide inside [TamaViewerFragment]: crisp LCD image filling the width, caption underneath. */
class TamaViewerSlideFragment : Fragment() {

    companion object {
        private const val IMG = "img"
        private const val CAPTION = "caption"
        fun of(img: String, caption: String) = TamaViewerSlideFragment().apply {
            arguments = bundleOf(IMG to img, CAPTION to caption)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val img = requireArguments().getString(IMG).orEmpty()
        val caption = requireArguments().getString(CAPTION).orEmpty()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(16.dpToPx(), 8.dpToPx(), 16.dpToPx(), 48.dpToPx())
            addView(
                TamaPixelView(context, img, tile = false, aspectRatio = 168f / 144f, cornerRadiusDp = 12f),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            if (caption.isNotEmpty()) {
                addView(TextView(context, null, 0, R.style.TextSmall).apply {
                    text = caption
                    textSize = Style.TEXT_BODY
                    setTextColor(ColorUtils.setAlphaComponent(ink, 220))
                    gravity = Gravity.CENTER
                    setLineSpacing(0f, 1.25f)
                    setPadding(8.dpToPx(), 16.dpToPx(), 8.dpToPx(), 0)
                })
            }
        }
    }
}
