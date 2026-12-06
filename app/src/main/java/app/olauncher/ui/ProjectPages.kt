package app.olauncher.ui

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.Changelog
import app.olauncher.helper.GoosepipeUpdates
import app.olauncher.helper.MeowfiaData
import app.olauncher.helper.OwnUse
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.Transcript
import app.olauncher.helper.VibeProjects
import app.olauncher.helper.WebCache
import app.olauncher.helper.dpToPx
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.concurrent.thread

// The upgraded projects' own pages ([ProjectRegistry.newPage]): their cards above the vibecoding ones.

/**
 * A card that's only a title, opening [onTap] when tapped (a link to a site, another page), with ›
 * or ↗ after it.
 */
internal fun CardPageFragment.linkCard(title: String, external: Boolean, onTap: () -> Unit): CardPageFragment.Card {
    val card = Card(title)
    card.titleLook(TitleStyle.PLAIN)
    card.scene.isVisible = false
    (card.root.getChildAt(0).layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin = 0
    card.root.updatePadding(bottom = 16.dpToPx())
    card.headerEnd.addView(card.textView(Style.TEXT_BODY, 170).apply { text = if (external) "↗" else "›" })
    // Only a link: tapping anywhere opens it (its title isn't a handle to move it by)
    card.titleView.setOnTouchListener(null)
    card.titleView.isClickable = false
    card.root.setOnClickListener { onTap() }
    return card
}

/** Opens [url] in the browser */
internal fun CardPageFragment.openUrl(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** A thin bar [percent] full in [color] over a faint track */
internal class PercentBar(context: Context, private val color: Int, private val track: Int, private val percent: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        paint.color = track
        box.set(0f, 0f, width.toFloat(), h)
        canvas.drawRoundRect(box, h / 2, h / 2, paint)
        if (percent <= 0) return
        paint.color = color
        box.set(0f, 0f, maxOf(h, width * percent.coerceIn(0, 100) / 100f), h)
        canvas.drawRoundRect(box, h / 2, h / 2, paint)
    }
}

/**
 * A project page with cards filled from the web ([WebCache]): drawn from what's kept as the page is
 * built, fetched again only while the page is on screen (not when built ahead beside it), no more than
 * every couple of minutes unless refreshed by hand.
 */
abstract class WebProjectPageFragment : VibeProjectPageFragment() {

    /** Whether a fetch is under way, by key, so a second one isn't started */
    private val loading = mutableSetOf<String>()

    /** Fetches [key] from [sources] (unless fetched lately and not [force]d) and hands what's kept to [done] on the main thread */
    internal fun load(key: String, sources: List<WebCache.Source>, force: Boolean = false, minMs: Long = WebCache.MIN_MS, done: (WebCache.Entry) -> Unit) {
        if (!loading.add(key)) return
        val context = requireContext().applicationContext
        val view = view ?: return run { loading.remove(key) }
        thread(name = "project-$key") {
            val entry = WebCache.fetch(context, key, sources, force, minMs)
            view.post {
                loading.remove(key)
                if (isAdded && this.view != null) done(entry)
            }
        }
    }

    internal fun isLoading(key: String) = key in loading

    /** A card's state while what it shows hasn't come yet: Loading, or Couldn't load with Retry */
    internal fun waiting(body: LinearLayout, card: Card, key: String, retry: () -> Unit) {
        body.removeAllViews()
        body.addView(card.textView(Style.TEXT_SMALL, 150).apply {
            text = getString(if (isLoading(key)) R.string.project_loading else R.string.project_load_failed)
            gravity = Gravity.CENTER
            updatePadding(top = 16.dpToPx(), bottom = 16.dpToPx())
        })
        if (!isLoading(key)) body.addView(pillButton(requireContext(), ink, getString(R.string.project_retry), null) { retry() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
    }

    /** A vertical list to put under a card's title */
    internal fun Card.body(): LinearLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }.also { addBody(it) }

    /** A Refresh button in [card]'s header */
    internal fun refreshButton(card: Card, onTap: () -> Unit) {
        card.headerEnd.addView(pillButton(requireContext(), ink, getString(R.string.project_refresh), null) { onTap() }.apply {
            setPadding(12.dpToPx(), 6.dpToPx(), 12.dpToPx(), 6.dpToPx())
        })
    }

    /** Every web card's fetch, when the page comes on screen */
    internal abstract fun loadAll(force: Boolean)

    override fun onResume() {
        super.onResume()
        loadAll(false)
    }
}

/** Goosepipe: a link to goosepipe.com and its updates, as the site lists them */
class GoosepipePageFragment : WebProjectPageFragment() {

    override val arrangeName = "page.project.goosepipe"
    private var card: Card? = null
    private var body: LinearLayout? = null

    private val sources = listOf(
        WebCache.Source(GoosepipeUpdates.API_URL, GoosepipeUpdates::fromApi),
        WebCache.Source(GoosepipeUpdates.RAW_URL, GoosepipeUpdates::fromRaw),
    )

    override fun ownCards() {
        linkCard("goosepipe.com", external = true) { openUrl(GoosepipeUpdates.SITE) }
        val card = Card(getString(R.string.project_updates)).also { card = it }
        refreshButton(card) { loadAll(true) }
        body = card.body()
        fill(WebCache.cached(requireContext(), KEY))
    }

    override fun loadAll(force: Boolean) {
        load(KEY, sources, force) { fill(it) }
        // Shows Loading until it comes
        if (isLoading(KEY)) fill(WebCache.cached(requireContext(), KEY))
    }

    private fun fill(entry: WebCache.Entry) {
        val card = card ?: return
        val body = body ?: return
        val updates = GoosepipeUpdates.parse(entry.text)
        if (updates.isEmpty()) return waiting(body, card, KEY) { loadAll(true) }
        body.removeAllViews()
        updates.forEachIndexed { i, u -> body.addView(updateRow(card, u, first = i == 0)) }
    }

    /** Name and percent (or Done), the bar, the step now and "N of M tasks", as on the site */
    private fun updateRow(card: Card, u: GoosepipeUpdates.Update, first: Boolean) = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        updatePadding(top = if (first) 0 else 16.dpToPx())
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(card.textView(Style.TEXT_BODY, 255).apply {
                text = u.name
                setTypeface(typeface, Typeface.BOLD)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(card.textView(Style.TEXT_BODY, 200).apply {
                text = if (u.finished) getString(R.string.project_done) else "${u.percent}%"
                updatePadding(left = 12.dpToPx())
            })
        })
        addView(PercentBar(context, color, faint(30), u.percent), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 4.dpToPx()).apply {
            topMargin = 8.dpToPx()
        })
        if (!u.finished && u.step != null) addView(card.textView(Style.TEXT_SMALL, 190).apply {
            text = u.step
            updatePadding(top = 6.dpToPx())
        })
        if (u.total > 0) addView(card.textView(Style.TEXT_SMALL, 130).apply {
            text = getString(R.string.project_tasks, u.done, u.total)
            updatePadding(top = 4.dpToPx())
        })
    }

    override fun onDestroyView() {
        card = null
        body = null
        super.onDestroyView()
    }

    companion object {
        private const val KEY = "goosepipe_updates"
    }
}

/** Meowfia: open the game, its roles and flowers, and the lab's health figures from goosepipe.com/meowfia */
class MeowfiaPageFragment : WebProjectPageFragment() {

    override val arrangeName = "page.project.meowfia"
    private var cardsCard: Card? = null
    private var cardsBody: LinearLayout? = null
    private var labCard: Card? = null
    private var labBody: LinearLayout? = null
    private var shownFlowers = false

    private val cardSources = listOf(WebCache.Source(MeowfiaData.CARDS_URL) { it.takeIf(MeowfiaData::isCards) })
    private val healthSources = listOf(WebCache.Source(MeowfiaData.HEALTH_URL, MeowfiaData::healthSummary))

    override fun ownCards() {
        val context = requireContext()
        // Play only when the game is on the phone
        val launch = context.packageManager.getLaunchIntentForPackage(MeowfiaData.PACKAGE)
        if (launch != null) {
            val play = Card(getString(R.string.project_play))
            play.scene.isVisible = false
            play.addBody(pillButton(context, ink, getString(R.string.project_open_meowfia), ProjectArt.CAT) {
                runCatching { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }.apply { setPadding(16.dpToPx(), 10.dpToPx(), 16.dpToPx(), 10.dpToPx()) })
        }
        cardsBody = null
        toggleCard(getString(R.string.project_roles), listOf(getString(R.string.project_roles), getString(R.string.project_flowers))) { card, picked ->
            shownFlowers = picked == 1
            // The title names what's shown
            val title = getString(if (shownFlowers) R.string.project_flowers else R.string.project_roles)
            if (card.cardTitle != title) card.cardTitle = title
            card.topShown = null
            cardsCard = card
            if (cardsBody == null) cardsBody = card.body()
            fillCards(WebCache.cached(requireContext(), CARDS))
        }
        val lab = Card(getString(R.string.project_lab)).also { labCard = it }
        labBody = lab.body()
        fillLab(WebCache.cached(context, HEALTH))
        linkCard("goosepipe.com/meowfia", external = true) { openUrl(MeowfiaData.SITE) }
    }

    override fun loadAll(force: Boolean) {
        load(CARDS, cardSources, force) { fillCards(it) }
        // The health file is large: fetched no more than every few hours unless asked
        load(HEALTH, healthSources, force, minMs = HEALTH_MS) { fillLab(it) }
        if (isLoading(CARDS)) fillCards(WebCache.cached(requireContext(), CARDS))
        if (isLoading(HEALTH)) fillLab(WebCache.cached(requireContext(), HEALTH))
    }

    private fun teamColor(c: MeowfiaData.Card) = when {
        c.flower -> Style.Palette.LAVENDER
        c.meowfia -> Style.Palette.RED
        else -> Style.Palette.GREEN
    }

    private fun fillCards(entry: WebCache.Entry) {
        val card = cardsCard ?: return
        val body = cardsBody ?: return
        val all = MeowfiaData.cards(entry.text).filter { it.flower == shownFlowers }
        if (all.isEmpty()) return waiting(body, card, CARDS) { loadAll(true) }
        card.topList(all.size, more = { DataLists.route(requireContext(), DataLists.MEOWFIA_ROLES, if (shownFlowers) "flowers" else "roles") }) { n ->
            body.removeAllViews()
            all.take(n).forEach { c -> body.addView(cardRow(card, c)) }
        }
    }

    /** Its team's dot, its name and the start of its text; tapped, the whole text */
    private fun cardRow(card: Card, c: MeowfiaData.Card) = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        updatePadding(top = 8.dpToPx(), bottom = 8.dpToPx())
        setBackgroundResource(android.R.drawable.list_selector_background)
        addView(card.textView(Style.TEXT_BODY, 255).apply {
            text = c.name
            setStatDotColor(teamColor(c))
        })
        addView(card.textView(Style.TEXT_SMALL, 150).apply {
            text = c.text
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            updatePadding(top = 2.dpToPx())
        })
        setOnClickListener {
            val kind = if (c.flower) listOfNotNull(getString(R.string.project_flower), c.group) else listOfNotNull(c.team)
            Sheet(requireContext()).setMascot(Mascot.SETTINGS).setTitle(c.name)
                .setMessage((kind.joinToString(" · ").takeIf { it.isNotEmpty() }?.let { "$it\n\n" } ?: "") + c.text)
                .setPositiveButton(android.R.string.ok, null).show()
        }
    }

    private fun TextView.setStatDotColor(color: Int) {
        val size = 10.dpToPx()
        setCompoundDrawablesRelativeWithIntrinsicBounds(android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setSize(size, size)
            setColor(color)
        }, null, null, null)
        compoundDrawablePadding = 8.dpToPx()
    }

    private fun fillLab(entry: WebCache.Entry) {
        val card = labCard ?: return
        val body = labBody ?: return
        val health = MeowfiaData.health(entry.text) ?: return waiting(body, card, HEALTH) { loadAll(true) }
        body.removeAllViews()
        // The headline: how many measures are where they should be
        body.addView(LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(TextView(context, null, 0, R.style.TextLarge).apply {
                text = "${health.met}"
                gravity = Gravity.CENTER
                textSize = Style.TEXT_FIGURE
                setTextColor(ink)
                includeFontPadding = false
            })
            addView(card.textView(Style.TEXT_SMALL, 150).apply {
                text = listOf(getString(R.string.project_lab_met, health.measures.size), getString(R.string.project_lab_games, health.games, health.rounds)).joinToString(" · ")
                gravity = Gravity.CENTER
                updatePadding(top = 4.dpToPx(), bottom = 12.dpToPx())
            })
        })
        val rows = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        body.addView(rows)
        card.topList(health.measures.size, batch = 6) { n ->
            rows.removeAllViews()
            health.measures.take(n).forEach { m -> rows.addView(measureRow(card, m)) }
        }
    }

    /** ✓ or –, the measure, its value and where it should be; tapped, what it measures */
    private fun measureRow(card: Card, m: MeowfiaData.Measure) = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        updatePadding(top = 7.dpToPx(), bottom = 7.dpToPx())
        setBackgroundResource(android.R.drawable.list_selector_background)
        addView(card.textView(Style.TEXT_BODY, if (m.met) 255 else 110).apply {
            text = if (m.met) "✓" else "–"
            setTextColor(if (m.met) Style.Palette.GREEN else faint(110))
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(22.dpToPx(), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = 8.dpToPx() })
        addView(card.textView(Style.TEXT_SMALL, 230).apply {
            text = m.label
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(card.textView(Style.TEXT_SMALL, 255).apply {
            text = m.value?.let { MeowfiaData.format(it, m.unit) } ?: "–"
            setTypeface(typeface, Typeface.BOLD)
            updatePadding(left = 8.dpToPx())
        })
        addView(card.textView(Style.TEXT_SMALL, 130).apply {
            text = MeowfiaData.target(m)
            gravity = Gravity.END
            isSingleLine = true
        }, LinearLayout.LayoutParams(76.dpToPx(), ViewGroup.LayoutParams.WRAP_CONTENT))
        setOnClickListener {
            Sheet(requireContext()).setMascot(Mascot.SETTINGS).setTitle(m.label)
                .setMessage(listOfNotNull(m.definition.takeIf { it.isNotBlank() },
                    MeowfiaData.target(m).takeIf { it.isNotEmpty() }?.let { getString(R.string.project_lab_target, it) }).joinToString("\n\n"))
                .setPositiveButton(android.R.string.ok, null).show()
        }
    }

    override fun onDestroyView() {
        cardsCard = null
        cardsBody = null
        labCard = null
        labBody = null
        super.onDestroyView()
    }

    companion object {
        internal const val CARDS = "meowfia_cards"
        private const val HEALTH = "meowfia_health"
        private const val HEALTH_MS = 3 * 60 * 60_000L
    }
}

/** JLauncher: its changes from the git history, and your own use of it */
class JLauncherPageFragment : VibeProjectPageFragment() {

    override val arrangeName = "page.project.jlauncher"

    override fun ownCards() {
        changesCard()
        useCard()
    }

    /** The commits by day, a few days at a time */
    private fun changesCard() {
        val days = Changelog.read(requireContext())
        if (days.isEmpty()) return
        val card = Card(getString(R.string.project_changes))
        val list = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        card.addBody(list)
        val format = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
        // The latest few commits; Show more lists them all
        val counts = days.runningFold(0) { sum, day -> sum + day.second.size }.drop(1)
        card.topList(counts.last(), batch = 6, more = { DataLists.route(requireContext(), DataLists.JLAUNCHER_CHANGES) }) { n ->
            list.removeAllViews()
            // The latest n commits, a busy day cut short (the rest are on the list page)
            var left = n
            for ((i, day) in days.withIndex()) {
                if (left <= 0) break
                val (date, all) = day
                val subjects = all.take(left)
                left -= subjects.size
                list.addView(card.textView(Style.TEXT_SMALL, 150).apply {
                    text = if (date.year == LocalDate.now().year) date.format(format) else date.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.getDefault()))
                    setTypeface(typeface, Typeface.BOLD)
                    updatePadding(top = if (i == 0) 0 else 14.dpToPx(), bottom = 4.dpToPx())
                })
                subjects.forEach { s ->
                    list.addView(card.textView(Style.TEXT_SMALL, 225).apply {
                        text = "• $s"
                        updatePadding(top = 3.dpToPx(), bottom = 3.dpToPx())
                    })
                }
            }
        }
    }

    /**
     * Time in JLauncher a day (a bar each), with pages opened, check-ins and journal entries in the
     * period, and the days tracked and words written
     */
    private fun useCard() {
        val context = requireContext()
        val opens = OwnUse.opens(context)
        val days = MoodStore(context).load().days.mapNotNull { (key, day) -> runCatching { LocalDate.parse(key) }.getOrNull()?.let { it to day } }.toMap()
        val first = (OwnUse.time(context).keys + opens.keys + days.keys).minOrNull() ?: LocalDate.now()
        val card = Card(getString(R.string.project_your_use))
        val headline = HeadlineSlot(card)
        fun draw() {
            val shown = periodNav(card, listOf(PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR, PeriodMode.ALL), first,
                default = PeriodMode.WEEK, redraw = ::draw)
            val inPeriod = { d: LocalDate -> d in shown }
            val time = OwnUse.time(context)
            val totalMs = time.filterKeys(inPeriod).values.sum()
            val pages = opens.filterKeys(inPeriod).values.sum()
            val shownDays = days.filterKeys(inPeriod).values
            val checkIns = shownDays.count { it.mood != null }
            val notes = shownDays.mapNotNull { it.note?.takeIf { n -> n.isNotBlank() } }
            val tracked = shownDays.count { it.mood != null || it.values.isNotEmpty() || !it.note.isNullOrBlank() }
            headline.set(duration(totalMs), listOf(getString(R.string.project_your_use_caption),
                getString(R.string.project_use_more, tracked, integers.format(notes.sumOf { Transcript.wordCount(it) }))).joinToString(" · "))
            val buckets = VibeProjects.buckets(shown.start, shown.end)
            val sums = buckets.map { (from, to) -> time.filterKeys { it >= from && it < to }.values.sum() }
            val pageSums = buckets.map { (from, to) -> opens.filterKeys { it >= from && it < to }.values.sum() }
            bars(card, buckets, sums.map { it / 60_000f }, tiles = listOf(
                integers.format(pages) to getString(R.string.project_tile_pages),
                integers.format(checkIns) to getString(R.string.project_tile_checkins),
                integers.format(notes.size) to getString(R.string.project_tile_journal),
            )) { i -> listOf(bucketText(buckets[i]), duration(sums[i]), getString(R.string.project_pages_day, pageSums[i])).joinToString(" · ") }
        }
        draw()
        redrawUse = ::draw
    }

    private var redrawUse: (() -> Unit)? = null

    // Today's time read again while the page is on screen (and any day not read since it ended), then the card drawn again
    override fun onResume() {
        super.onResume()
        val now = System.currentTimeMillis()
        if (!WebCache.due(lastRead, now)) return
        lastRead = now
        val view = view ?: return
        val app = requireContext().applicationContext
        val before = OwnUse.time(app)
        thread(name = "own-use") {
            OwnUse.refreshTime(app)
            view.post { if (isAdded && this.view != null && OwnUse.time(app) != before) redrawUse?.invoke() }
        }
    }

    override fun onDestroyView() {
        redrawUse = null
        super.onDestroyView()
    }

    companion object {
        /** When the time was last read, so a page swiped past and back doesn't read it again at once */
        private var lastRead = 0L
    }
}
