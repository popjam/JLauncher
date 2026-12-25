package app.olauncher.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.olauncher.R
import app.olauncher.helper.MeowfiaData
import app.olauncher.helper.TamaEncyclopediaData
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.tama.TamaColors

internal fun textPart(key: String, text: String, label: String? = null, faint: Boolean = false): DataRow =
    DataRow(key, label.orEmpty(), StatIcons.BOOK, null, part = RowPart.Custom { page -> words(page.requireContext(), text, label, faint) })

private fun words(context: Context, text: String, label: String?, faint: Boolean): View = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(24.dpToPx(), 6.dpToPx(), 24.dpToPx(), 10.dpToPx())
    val ink = context.getColorFromAttr(R.attr.primaryColor)
    label?.let {
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            this.text = it
            textSize = Style.TEXT_SMALL
            setTextColor(ColorUtils.setAlphaComponent(ink, 150))
        })
    }
    addView(TextView(context, null, 0, R.style.TextSmall).apply {
        this.text = text
        textSize = Style.TEXT_BODY
        setTextColor(ColorUtils.setAlphaComponent(ink, if (faint) 170 else 235))
        setLineSpacing(0f, 1.2f)
    })
}

internal object MeowfiaRows {
    const val SOURCE = "meowfia.page"

    fun source() = DataLists.Source(
        title = { _, name -> name },
        icon = { c, name -> find(c, name)?.let(MeowfiaWeb::icon) ?: FolderIcons.CARDS },
        iconColor = { c, name -> find(c, name)?.let(MeowfiaWeb::color) },
        parent = { f, name -> f.context?.let { ProjectFolders.route(it, folder(find(it, name))) } },
        settings = { f, name -> f.context?.let { ProjectFolders.settingsRoute(f, folder(find(it, name))) } },
        searchable = { false },
        load = ::rows,
    )

    private fun find(context: Context, name: String) = MeowfiaWeb.cards(context, fetch = false).firstOrNull { it.name == name }

    private fun folder(card: MeowfiaData.Card?) = if (card?.flower == true) "meowfia/flowers" else "meowfia/roles"

    private fun rows(context: Context, name: String): List<DataRow> {
        val c = find(context, name) ?: return listOf(ListRows.status(context.getString(R.string.project_loading), FolderIcons.CARDS, null, { it.reload() }))
        val color = MeowfiaWeb.color(c)
        val kind = if (c.flower) c.group ?: context.getString(R.string.project_flower) else c.team ?: context.getString(R.string.project_roles)
        return listOfNotNull(
            DataRow("portrait", name, FolderIcons.CARDS, color, part = RowPart.Custom { page -> portrait(page.requireContext(), c) }),
            textPart("text", c.text),
            DataRow("kind", kind, MeowfiaWeb.icon(c), color),
            c.reading?.let { textPart("reading", it, context.getString(R.string.meowfia_reading)) },
            c.note?.let { textPart("note", it, context.getString(R.string.meowfia_note)) },
            if (c.flower) null else textPart("night", c.tiers.joinToString(" · ").ifEmpty { context.getString(R.string.meowfia_no_night) },
                context.getString(R.string.meowfia_night)),
        )
    }

    private fun portrait(context: Context, c: MeowfiaData.Card): View {
        val bitmap = runCatching { context.assets.open(c.portrait).use(BitmapFactory::decodeStream) }.getOrNull() ?: return View(context)
        val image = object : ImageView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val side = minOf(MeasureSpec.getSize(widthMeasureSpec), 280.dpToPx())
                setMeasuredDimension(side, side)
            }
        }.apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = c.name
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, Style.radiusSmall)
            }
            clipToOutline = true
        }
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24.dpToPx(), 2.dpToPx(), 24.dpToPx(), 12.dpToPx())
            addView(image)
        }
    }
}

internal object TamaPageRows {
    const val SOURCE = "tama.page"

    fun source() = DataLists.Source(
        title = { c, slug -> find(c, slug)?.title ?: slug },
        icon = { _, _ -> ProjectRegistry.upgraded.firstOrNull { it.id == TamaEncyclopedia.PROJECT_ID }?.icon ?: StatIcons.BOOK },
        iconColor = { _, _ -> ProjectRegistry.upgraded.firstOrNull { it.id == TamaEncyclopedia.PROJECT_ID }?.color ?: TamaColors.OLIVE },
        parent = { f, slug -> f.context?.let { c -> ProjectFolders.route(c, find(c, slug)?.let { TamaEncyclopediaData.folderPath(it) } ?: "tama/encyclopedia") } },
        settings = { f, _ -> Routes.itemSettings(f, SettingsFragment.PROJECTS, TamaEncyclopedia.PROJECT_ID) },
        searchable = { false },
        load = ::rows,
    )

    private fun find(context: Context, slug: String) = TamaEncyclopedia.load(context).bySlug[slug]

    private fun row(key: String, name: String, value: String? = null, icon: String = StatIcons.BOOK, link: String? = null) =
        DataRow(key, name, icon, TamaColors.OLIVE, value, onTap = link?.let { slug -> { f -> TamaEncyclopedia.openLink(f, slug) } }, wrap = true)

    private fun opens(key: String, name: String, value: String?, parts: () -> List<RowPart>) =
        DataRow(key, name, FolderIcons.LIST, TamaColors.OLIVE, value, page = RowPage(name) { RowContent(parts()) })

    private fun rows(context: Context, slug: String): List<DataRow> {
        val p = find(context, slug) ?: return emptyList()
        val list = mutableListOf<DataRow>()
        if (p.screens.isNotEmpty()) list += DataRow("screens", p.title, StatIcons.SCREEN, TamaColors.OLIVE, part = RowPart.Custom { page ->
            TamaScreenshotCarousel(page.requireContext(), p.screens) { index -> Nav.open(page, TamaViewerFragment.route(p.slug, index, p.title)) }
        })
        if (p.intro.isNotBlank()) list += textPart("intro", p.intro)
        when (p.kind) {
            TamaEncyclopediaData.KIND_CHARACTER -> list += character(context, p)
            TamaEncyclopediaData.KIND_GAME -> list += game(context, p)
            else -> p.sections.forEachIndexed { i, section ->
                val count = section.items.size + section.richRows.size + section.subtables.size + (section.table?.rows?.size ?: 0)
                list += opens("section:$i", section.title, count.takeIf { it > 0 }?.toString()) { section(context, section) }
            }
        }
        val encyclopedia = TamaEncyclopedia.load(context)
        list += p.related.mapNotNull { target ->
            if (target == "characters") row("related:$target", context.getString(R.string.tama_enc_characters), icon = ListIcons.PERSON, link = target)
            else encyclopedia.bySlug[target]?.let { row("related:$target", it.title, it.group.takeIf { g -> g.isNotBlank() }, ListIcons.TAG, target) }
        }
        return list
    }

    private fun character(context: Context, p: TamaEncyclopediaData.Page): List<DataRow> {
        val list = mutableListOf<DataRow>()
        if (p.animations.isNotEmpty()) list += opens("animations", context.getString(R.string.tama_enc_animations), p.animations.size.toString()) {
            listOf(RowPart.Custom { page -> animations(page.requireContext(), p.animations) })
        }
        if (p.profile.isNotEmpty()) list += opens("profile", context.getString(R.string.tama_enc_profile), p.profile.size.toString()) {
            listOf(RowPart.Rows(p.profile.mapIndexed { i, (label, value) -> row("profile:$i", label, value.ifBlank { "—" }) }))
        }
        p.evolvesFrom.forEachIndexed { i, link ->
            list += row("from:$i", context.getString(R.string.tama_enc_evolves_from), link.name, FolderIcons.HISTORY, link.slug)
        }
        p.evolvesTo.forEachIndexed { i, link ->
            list += row("to:$i", context.getString(R.string.tama_enc_evolves_to), link.name, FolderIcons.PLAY, link.slug)
        }
        return list
    }

    private fun game(context: Context, p: TamaEncyclopediaData.Page): List<DataRow> {
        val record = p.bit.takeIf { p.implemented && it >= 0 }?.let { bit ->
            runCatching { TamaEncyclopedia.gameRecordProvider?.invoke(context, bit) }.getOrNull()
        }
        val list = mutableListOf(textPart("status", p.status, context.getString(R.string.tama_enc_status)))
        if (p.unlock.isNotBlank()) list += textPart("unlock", p.unlock, faint = true)
        if (record != null) {
            list += row("pet", context.getString(R.string.tama_enc_pet_state),
                context.getString(if (record.unlocked) R.string.tama_enc_unlocked else R.string.tama_enc_locked), StatIcons.UNLOCK)
            list += row("best", context.getString(R.string.tama_enc_best_score), if (record.bestScore > 0) record.bestScore.toString() else "—", StatIcons.DIAMOND)
        }
        if (p.controls.isNotEmpty()) list += opens("controls", context.getString(R.string.tama_enc_controls), p.controls.size.toString()) {
            listOf(RowPart.Rows(p.controls.mapIndexed { i, c -> row("control:$i", c.action, c.button) }))
        }
        if (p.notes.isNotBlank()) list += opens("notes", context.getString(R.string.tama_enc_how_to_play), null) { listOf(textOnly(p.notes)) }
        if (p.stakes) list += opens("points", context.getString(R.string.tama_enc_points), null) { listOf(textOnly(context.getString(R.string.tama_enc_stakes))) }
        else p.pointsTable?.let { table -> list += opens("points", context.getString(R.string.tama_enc_points), null) { table(table, "points") } }
        return list
    }

    private fun textOnly(text: String, label: String? = null, faint: Boolean = false): RowPart =
        RowPart.Custom { page -> words(page.requireContext(), text, label, faint) }

    private fun table(table: TamaEncyclopediaData.Table, key: String): List<RowPart> {
        if (table.columns.size <= 2) return listOf(RowPart.Rows(table.rows.mapIndexed { i, r -> row("$key:$i", r.getOrElse(0) { "" }, r.getOrElse(1) { "" }) }))
        return table.rows.map { r ->
            val details = (1 until r.size).filter { r[it].isNotBlank() }.joinToString("\n") { c ->
                val column = table.columns.getOrNull(c).orEmpty()
                if (column.isNotBlank()) "$column: ${r[c]}" else r[c]
            }
            textOnly(details, r.getOrElse(0) { "" })
        }
    }

    private fun section(context: Context, s: TamaEncyclopediaData.Section): List<RowPart> {
        val parts = mutableListOf<RowPart>()
        s.text?.takeIf { it.isNotBlank() }?.let { parts += textOnly(it) }
        if (s.items.isNotEmpty()) parts += textOnly(s.items.joinToString("\n") { "• $it" })
        s.table?.let { parts += table(it, "table") }
        if (s.richRows.isNotEmpty()) s.richRows.forEachIndexed { i, r ->
            val details = r.details.filter { it.value.isNotBlank() }
            parts += RowPart.Rows(listOf(row("rich:$i", r.name, link = r.link)))
            val plain = details.filter { it.link == null }.joinToString("\n") { if (it.label.isNotBlank()) "${it.label}: ${it.value}" else it.value }
            if (plain.isNotEmpty()) parts += textOnly(plain, faint = true)
            val linked = details.filter { it.link != null }
            if (linked.isNotEmpty()) parts += RowPart.Rows(linked.mapIndexed { n, d ->
                row("rich:$i:$n", d.label.ifBlank { d.value }, d.value.takeIf { d.label.isNotBlank() }, ListIcons.TAG, d.link)
            })
        }
        s.subtables.forEachIndexed { i, sub ->
            parts += RowPart.Rows(listOf(row("sub:$i", sub.title, link = sub.link)))
            sub.text?.takeIf { it.isNotBlank() }?.let { parts += textOnly(it, faint = true) }
            if (sub.rows.isNotEmpty()) parts += table(TamaEncyclopediaData.Table(sub.columns, sub.rows), "sub:$i")
        }
        s.evolution?.let { evolution ->
            evolution.stages.filter { it.characters.isNotEmpty() }.forEach { stage ->
                val when_ = if (stage.duration.isNotBlank()) "${stage.name} · ${stage.duration}" else stage.name
                parts += RowPart.Rows(stage.characters.map { c ->
                    row("stage:${stage.stage}:${c.id}", c.name, when_, ListIcons.PERSON, c.slug)
                })
                stage.characters.filter { it.to.isNotEmpty() }.forEach { c ->
                    parts += textOnly(c.to.joinToString("\n") { n -> if (n.condition.isNotBlank()) "→ ${n.name} (${n.condition})" else "→ ${n.name}" }, c.name, faint = true)
                }
            }
            if (evolution.others.isNotEmpty()) parts += RowPart.Rows(evolution.others.map { c ->
                row("other:${c.id}", c.name, c.stageName, ListIcons.PERSON, c.slug)
            })
        }
        s.note?.takeIf { it.isNotBlank() }?.let { parts += textOnly(it, faint = true) }
        return parts
    }

    private fun animations(context: Context, animations: List<TamaEncyclopediaData.Animation>): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(24.dpToPx(), 0, 24.dpToPx(), 12.dpToPx())
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        fun text(value: String, alpha: Int, bold: Boolean) = TextView(context, null, 0, R.style.TextSmall).apply {
            text = value
            textSize = Style.TEXT_SMALL
            setTextColor(ColorUtils.setAlphaComponent(ink, alpha))
            gravity = Gravity.CENTER
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
        animations.chunked(2).forEach { pair ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEach { animation ->
                row.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TamaAnimationView(context, animation), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 84.dpToPx()))
                    addView(text(animation.label, 235, true))
                    addView(text(animation.caption, 145, false))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            if (pair.size < 2) row.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
            addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 12.dpToPx() })
        }
    }
}
