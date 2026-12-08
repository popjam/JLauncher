package app.olauncher.ui

import androidx.core.graphics.ColorUtils
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A card page inside a project's folders (Takings, Run, Schedule, Your use, a Goosepipe update, a
 * voucher): the project's colour and banner header ([ProjectRegistry]), [projectId] says which.
 * Holding the header opens [settingsPath]'s settings (Settings › Projects › the path) and swiping up
 * goes to [folderPath]'s page, both from [ProjectFolders]. Gives its cards the shared pieces: a
 * headline that changes with the period ([HeadlineSlot]) and a bar per day or month ([bars]).
 */
abstract class ProjectCardPageFragment : DetailPageFragment() {

    /** The project the page is in ([ProjectRegistry] id) */
    internal abstract val projectId: String

    /** The folder the page sits in, where pulling up goes (`massage`, `goosepipe/updates`) */
    internal open val folderPath: String get() = projectId

    /** Whose settings holding the header opens: by default the settings [ProjectFolders] gives [folderPath] */
    internal open val settingsPath: String? get() = null

    internal val project: Project? get() = ProjectRegistry.upgraded.firstOrNull { it.id == projectId }

    override val title: String get() = project?.name.orEmpty()

    /** The page's cards; [render] draws them (a page can override [render] instead) */
    internal open fun ownCards() {}

    override fun render() = ownCards()

    override val icon: String? get() = project?.icon
    override val headerColor: Int get() = project?.color ?: Style.Palette.GOLD
    override val headerBanner get() = project?.banner
    override val parentRoute: NavRoute? get() = ProjectFolders.route(requireContext(), folderPath)
    override val settingsRoute: NavRoute?
        get() = Routes.itemSettings(this, SettingsFragment.PROJECTS, settingsPath ?: ProjectFolders.settingsPath(requireContext(), folderPath))

    /** The project's colour, for its bars */
    internal val color get() = headerColor
    internal val integers: NumberFormat get() = NumberFormat.getIntegerInstance(Locale.getDefault())

    /** A card's headline, set again each time its period changes */
    internal inner class HeadlineSlot(private val card: Card) {
        private var view: android.view.View? = null
        fun set(figure: String, caption: String) {
            view?.let { card.root.removeView(it) }
            val at = card.root.indexOfChild(card.scene)
            card.headline(figure, caption)
            view = card.root.getChildAt(at)
        }
    }

    /**
     * A bar per bucket (a day, or a month), labelled under it, with [tiles] under the bars if given.
     * A day's bar held opens that day.
     */
    internal fun bars(card: Card, buckets: List<Pair<LocalDate, LocalDate>>, values: List<Float>, tiles: List<Pair<String, String>>? = null, text: (Int) -> String) {
        val daily = buckets.all { it.second == it.first.plusDays(1) }
        val keys = buckets.map { if (daily) it.first else it }
        card.describe = { key -> text(keys.indexOf(key)) }
        val max = maxOf(values.maxOrNull() ?: 0f, 1f)
        val today = LocalDate.now()
        val color = color
        card.draw { s ->
            val top = s.dp(6f)
            val bottom = top + s.dp(110f)
            val column = s.width / buckets.size.coerceAtLeast(1)
            val gap = minOf(s.dp(2f), column * 0.15f)
            s.line(0f, bottom, s.width, bottom, faint(30), s.dp(1f))
            buckets.forEachIndexed { i, (from, to) ->
                val x = i * column
                val value = values[i]
                // A few months' bars stay bar-shaped rather than filling the card
                val inset = maxOf(gap, (column - s.dp(36f)) / 2)
                if (value <= 0f) s.rect(x + inset, bottom - s.dp(2f), x + column - inset, bottom, faint(45), s.dp(1f))
                else s.rect(x + inset, bottom - value / max * (bottom - top), x + column - inset, bottom,
                    if (today >= from && today < to) color else ColorUtils.setAlphaComponent(color, 190), minOf(s.dp(4f), column / 4))
                s.target(keys[i], android.graphics.RectF(x, 0f, x + column, bottom + s.dp(24f)), android.graphics.RectF(x, top - s.dp(2f), x + column, bottom + s.dp(2f)))
            }
            val step = if (daily) (if (buckets.size > 10) 5 else 1) else (if (buckets.size > 8) 3 else 1)
            labelIndices(buckets.size, step).forEach { i ->
                val from = buckets[i].first
                val label = if (daily) (if (buckets.size <= 7) from.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())) else from.dayOfMonth.toString())
                    else from.format(DateTimeFormatter.ofPattern("MMM", Locale.getDefault()))
                s.text(label, i * column + column / 2, bottom + s.dp(18f), faint(140), s.sp(12f))
            }
            var y = bottom + s.dp(24f)
            if (tiles != null) {
                y += s.dp(12f)
                val tileGap = s.dp(8f)
                val width = (s.width - tileGap * (tiles.size - 1)) / tiles.size
                tiles.forEachIndexed { i, (value, label) ->
                    val x = i * (width + tileGap)
                    s.rect(x, y, x + width, y + s.dp(64f), faint(18), s.dp(14f))
                    s.text(value, x + width / 2, y + s.dp(30f), ink, s.sp(17f), bold = true)
                    s.text(label, x + width / 2, y + s.dp(50f), faint(150), s.sp(12f))
                }
                y += s.dp(64f)
            }
            s.height = y
        }
    }

    /** "Tue 3 Nov" for a day's bar, "Nov 2026" for a month's (or the part of it shown) */
    internal fun bucketText(bucket: Pair<LocalDate, LocalDate>): String =
        if (bucket.second == bucket.first.plusDays(1)) dateText(bucket.first)
        else bucket.first.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))

    internal fun dayText(date: LocalDate): String =
        date.format(DateTimeFormatter.ofPattern(if (date.year == LocalDate.now().year) "d MMM" else "d MMM yyyy", Locale.getDefault()))
}
