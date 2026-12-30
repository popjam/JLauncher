package app.olauncher.ui

import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.os.bundleOf
import androidx.core.view.updatePadding
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.helper.GoosepipeUpdates
import app.olauncher.helper.Lists
import app.olauncher.helper.OwnUse
import app.olauncher.helper.PeriodMode
import app.olauncher.helper.Transcript
import app.olauncher.helper.VibeProjects
import app.olauncher.helper.WebCache
import app.olauncher.helper.UpdateSections
import app.olauncher.helper.dpToPx
import app.olauncher.helper.showToast
import java.time.Instant
import java.time.LocalDate
import kotlin.concurrent.thread

// The small card pages in the JLauncher and Goosepipe folders

/**
 * JLauncher › Your use: time in JLauncher a day (a bar each), with pages opened, check-ins and journal
 * entries in the period, and the days tracked and words written
 */
class JLauncherUsePageFragment : ProjectCardPageFragment() {

    companion object {
        fun route(context: Context) = NavRoute(R.id.jlauncherUseFragment, Bundle(), context.getString(R.string.project_your_use))

        /** When the time was last read, so a page opened again soon after doesn't read it again at once */
        private var lastRead = 0L
    }

    override val projectId = ProjectRegistry.JLAUNCHER
    override val title get() = getString(R.string.project_your_use)
    override val icon get() = FolderIcons.CHART
    override val arrangeName = "page.jlauncher.use"

    private var redrawUse: (() -> Unit)? = null

    override fun ownCards() {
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
}

class GoosepipeUpdatePageFragment : ProjectCardPageFragment() {
    companion object {
        const val UPDATE = "goosepipeUpdate"
        fun args(name: String) = bundleOf(UPDATE to name)
        fun route(name: String) = NavRoute(R.id.goosepipeUpdateFragment, args(name), name)

        private var lastFetch = 0L
    }

    override val projectId = ProjectRegistry.T3
    override val folderPath = "t3/updates"
    private val name get() = requireArguments().getString(UPDATE).orEmpty()
    private val update get() = GoosepipeLists.updates(requireContext()).firstOrNull { it.name == name }
    private val look get() = update?.let { GoosepipeLists.looks(requireContext())(it) }
    override val title get() = update?.let { GoosepipeLists.shownName(it, look) } ?: name
    override val icon get() = look?.icon ?: FolderIcons.PROGRESS
    override val arrangeName = "page.goosepipe.update"
    override val scrollKey: String? get() = name
    private var earlierShown = false

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("earlierShown", earlierShown)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let { earlierShown = it.getBoolean("earlierShown") }
    }

    override fun ownCards() {
        val u = update ?: return run { Card(getString(R.string.project_updates)).showNote(getString(R.string.project_loading)) }
        if (u.shortName != null && u.shortName != u.name) cards.addView(nameRow(requireContext(), u.name))
        if (!u.finished) {
            u.wait?.let { waitCard(it) }
            u.build?.takeIf { it.place >= 1 && u.wait?.kind != "build" }?.let { buildCard(it) }
        }
        val card = Card(getString(R.string.gp_progress))
        val headline = card.headline(if (u.finished) getString(R.string.project_done) else getString(R.string.proj_hint_percent, u.percent),
            listOfNotNull(
                getString(R.string.gp_paused).takeIf { u.paused },
                u.total.takeIf { it > 0 }?.let {
                    if (u.timeline) resources.getQuantityString(R.plurals.gp_steps, it, u.done, it) else getString(R.string.project_tasks, u.done, it)
                },
                if (u.timeline) u.addedOpen.size.takeIf { it > 0 }?.let { getString(R.string.gp_added_count, it) }
                else u.built.takeIf { it > 0 }?.let { getString(R.string.gp_built, it) },
            ).joinToString(" · "))
        if (u.timeline) headline.gravity = Gravity.START
        val body = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        card.addBody(body)
        val before = u.before.takeIf { u.timeline && !u.finished }
        body.addView(PercentBar(requireContext(), color, faint(30), u.percent, before), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 6.dpToPx()).apply {
            topMargin = 4.dpToPx()
            bottomMargin = 12.dpToPx()
        })
        T3UpdateRows.pictures(requireContext(), u)?.let { app.olauncher.ui.t3ui.ReplyPictureRow.of(requireContext(), it) }?.let { row ->
            body.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8.dpToPx() })
        }
        u.summary?.let { summary ->
            body.addView(card.textView(Style.TEXT_SMALL, 255).apply { text = summary }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 6.dpToPx() })
        }
        val waiting = u.waiting?.takeIf { !u.finished }
        waiting?.let { reason ->
            body.addView(card.textView(Style.TEXT_SMALL, 255).apply {
                text = getString(R.string.gp_waiting_on_you)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Style.WARNING)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 4.dpToPx() })
            body.addView(card.textView(Style.TEXT_SMALL, 255).apply { text = reason }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 2.dpToPx(); bottomMargin = 6.dpToPx() })
        }
        if (u.timeline) timeline(card, body, u) else {
            u.phase?.let { fact(card, body, getString(R.string.gp_phase), it.replaceFirstChar { c -> c.titlecase() }) }
            u.machine?.let { fact(card, body, getString(R.string.gp_machine), it) }
            if (!u.finished && !u.paused && waiting == null) u.step?.let { fact(card, body, getString(R.string.gp_step), it) }
            u.updated?.let { at -> runCatching { Instant.parse(at) }.getOrNull()?.let { fact(card, body, getString(R.string.gp_updated), app.olauncher.helper.Formats.ago(it.toEpochMilli())) } }
        }
        UpdateActions.of(requireContext(), u).forEach { a -> card.buttons(card.secondaryButton(getString(a.label)) { a.run(this) }) }
        if (u.threadId != null) card.buttons(card.button(getString(R.string.gp_open_thread)) {
            GoosepipeLists.threadRoute(requireContext(), u)?.let { Nav.open(this, it) }
        })

        if (!u.timeline && u.lanes.isNotEmpty()) {
            val lanes = Card(getString(R.string.gp_lanes))
            val list = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
            lanes.addBody(list)
            u.lanes.forEachIndexed { i, lane -> list.addView(laneRow(lanes, lane, i == 0)) }
        }

        if (u.finished) u.healthText?.let { Card(getString(R.string.t3_summary)).showNote(it) }
    }

    private fun timeline(card: Card, body: LinearLayout, u: GoosepipeUpdates.Update) {
        if (!u.finished) {
            val added = u.addedOpen
            if (added.isNotEmpty()) fact(card, body, getString(R.string.gp_added), added.joinToString(", ") { it.title })
        }
        val view = UpdateTimeline(requireContext(), color, faint(150), faint(70), ink) { size, alpha -> card.textView(size, alpha) }
        if (!u.finished) u.activity.forEach { body.addView(view.machine(it)) }
        view.steps(body, u.steps, u.earlier, earlierShown) { earlierShown = it }
    }

    private fun waitCard(w: app.olauncher.t3.T3Wait) {
        val context = requireContext()
        val title = app.olauncher.t3.T3Waits.cardTitle(w, getString(R.string.t3_waiting_for))
        val card = Card(title)
        app.olauncher.t3.T3Waits.detail(w, title)?.let { words -> card.addBody(card.textView(Style.TEXT_BODY, 255).apply { text = words }) }
        GoosepipeLists.clock(context, w.since)?.let { since -> card.addBody(card.textView(Style.TEXT_BODY, 255).apply { text = getString(R.string.t3_since, since) }) }
        w.actions.forEach { a ->
            card.buttons(card.secondaryButton(a.label) { confirmed(a.action) { runAct { it.waitAct(w.id, w.environmentId, a.action) } } })
        }
    }

    private fun buildCard(b: app.olauncher.t3.T3BuildRow) {
        val card = Card(GoosepipeLists.waitWords(requireContext()).let { if (b.place == 1) it.nextToBuild else it.waitingToBuild(b.place) })
        GoosepipeLists.clock(requireContext(), b.since)?.let { since -> card.addBody(card.textView(Style.TEXT_BODY, 255).apply { text = getString(R.string.t3_since, since) }) }
        b.actions.forEach { a ->
            card.buttons(card.secondaryButton(app.olauncher.t3.T3Waits.buildActionLabel(a)) { confirmed(a) { runAct { it.buildAct(b.leaseId, b.environmentId, a) } } })
        }
    }

    private fun confirmed(action: String, run: () -> Unit) {
        if (action != "cancel" && action != "stop") return run()
        Sheet(requireContext())
            .setMascot(Mascot.WARNING)
            .setTitle(if (action == "cancel") R.string.t3_wait_confirm_cancel else R.string.t3_wait_confirm_stop)
            .setNegativeButton(R.string.t3_keep, null)
            .setPositiveButton(if (action == "cancel") R.string.t3_wait_cancel else R.string.t3_stop) { _, _ -> run() }
            .setDestructive()
            .show()
    }

    private fun runAct(call: (app.olauncher.t3.T3Api) -> Unit) {
        val ctx = requireContext().applicationContext
        val api = app.olauncher.t3.T3Api.from(ctx) ?: return
        thread(name = "t3-wait-act") {
            val failure = try {
                call(api)
                null
            } catch (e: app.olauncher.t3.T3Failure) {
                e
            }
            runCatching { GoosepipeUpdates.fetch(ctx, force = true) }
            view?.post {
                if (failure != null) ctx.showToast(if (failure.answered) ctx.getString(R.string.t3_wait_over) else failure.message ?: ctx.getString(R.string.t3_cant_reach))
                if (isAdded && view != null) rebuild()
            }
        }
    }

    private fun fact(card: Card, list: LinearLayout, label: String, value: String) {
        list.addView(LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            updatePadding(top = 6.dpToPx(), bottom = 6.dpToPx())
            addView(card.textView(Style.TEXT_SMALL, 150).apply { text = label }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))
            addView(card.textView(Style.TEXT_SMALL, 255).apply {
                text = value
                gravity = Gravity.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 5f))
        })
    }

    /** A worker: its name and state, and what it's doing under them */
    private fun laneRow(card: Card, lane: GoosepipeUpdates.Lane, first: Boolean) = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        updatePadding(top = if (first) 0 else 12.dpToPx())
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(card.textView(Style.TEXT_BODY, 255).apply {
                text = listOfNotNull(lane.name, lane.machine).joinToString(" · ")
                setTypeface(typeface, Typeface.BOLD)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            lane.state?.let { state ->
                addView(card.textView(Style.TEXT_SMALL, 200).apply {
                    text = stateName(state)
                    updatePadding(left = 12.dpToPx())
                    when (state) {
                        "stuck", "failed" -> setTextColor(Style.Palette.RED)
                        "done" -> setTextColor(Style.Palette.GREEN)
                    }
                })
            }
        })
        lane.step?.let { step ->
            addView(card.textView(Style.TEXT_SMALL, 170).apply {
                text = step
                updatePadding(top = 3.dpToPx())
            })
        }
    }

    private fun stateName(state: String) = when (state) {
        "working" -> getString(R.string.gp_working)
        "waiting" -> getString(R.string.gp_waiting)
        "stuck" -> getString(R.string.gp_stuck)
        "failed" -> getString(R.string.gp_failed)
        "done" -> getString(R.string.project_done)
        else -> state
    }

    override fun onResume() {
        super.onResume()
        val now = System.currentTimeMillis()
        if (!WebCache.due(lastFetch, now)) return
        lastFetch = now
        val view = view ?: return
        val app = requireContext().applicationContext
        val before = GoosepipeUpdates.cached(app).text
        thread(name = "goosepipe-update") {
            val after = runCatching { GoosepipeUpdates.fetch(app) }.getOrNull()?.text
            view.post {
                if (!isAdded || this.view == null || after == null || after == before) return@post
                val y = pageScroll()?.scrollY ?: 0
                rebuild()
                if (y > 0) pageScroll()?.restoreScroll(y)
            }
        }
    }
}

/** The Goosepipe updates side by side in the Updates list's order, swiped through */
class GoosepipeUpdatePagerFragment : DetailPagerFragment() {
    override val listId = GoosepipeLists.UPDATES
    override fun newPage() = GoosepipeUpdatePageFragment()
    override fun newPage(key: String): androidx.fragment.app.Fragment =
        if (Lists.pages(requireContext())) DataListPageFragment.of(T3UpdateRows.SOURCE, key) else newPage()
    override fun args(key: String) = GoosepipeUpdatePageFragment.args(key).apply {
        putString(DataLists.SOURCE, T3UpdateRows.SOURCE)
        putString(DataLists.KEY, key)
    }
    override fun keyOf(args: Bundle) = args.getString(GoosepipeUpdatePageFragment.UPDATE).orEmpty()
    override fun listKeys(context: Context) = UpdateSections.ordered(GoosepipeLists.updates(context)).map { it.name }
}
