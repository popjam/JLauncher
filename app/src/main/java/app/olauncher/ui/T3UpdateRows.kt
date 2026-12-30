package app.olauncher.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.GoosepipeUpdates
import app.olauncher.helper.UpdateSections
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3PhoneSettings
import app.olauncher.t3.T3Waits
import app.olauncher.ui.t3ui.ReplyMediaContext
import app.olauncher.ui.t3ui.ReplyPictureRow
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

internal object T3UpdateRows {
    const val SOURCE = "t3.update"

    private const val LONG_TEXT = 160

    private val earlierShown: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun source() = DataLists.Source(
        title = { c, name -> find(c, name)?.let { GoosepipeLists.shownName(it, GoosepipeLists.looks(c)(it)) } ?: name },
        icon = { c, name -> find(c, name)?.let { GoosepipeLists.looks(c)(it)?.icon } ?: FolderIcons.PROGRESS },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, _ -> f.context?.let { ProjectFolders.route(it, "t3/updates") } },
        settings = { f, _ -> ProjectFolders.settingsRoute(f, "t3/updates") },
        searchable = { false },
        loadsWhenShown = { true },
        preloads = false,
        kept = { c, name -> if (find(c, name) == null) null else rows(c, name) },
        load = { c, name ->
            runCatching { GoosepipeUpdates.fetch(c) }
            rows(c, name)
        },
    )

    private fun find(context: Context, name: String) = GoosepipeLists.updates(context).firstOrNull { it.name == name }

    private fun rows(context: Context, name: String): List<DataRow> {
        val u = find(context, name) ?: return listOf(ListRows.status(context.getString(R.string.project_loading), FolderIcons.PROGRESS, null, { it.reload() }))
        val amber = ProjectRegistry.T3_AMBER
        val list = mutableListOf<DataRow>()
        val percent = if (u.finished) context.getString(R.string.project_done) else context.getString(R.string.proj_hint_percent, u.percent)
        val under = listOfNotNull(fullName(context, u), if (u.paused) (if (u.behindUrgent) context.getString(R.string.gp_after_urgent) else UpdateActions.resumes(context, u)) ?: context.getString(R.string.gp_paused) else machines(context, u)).joinToString("\n")
        list += DataRow("progress", context.getString(R.string.gp_progress), FolderIcons.PROGRESS, amber, part = RowPart.Custom { page -> progress(page, u, percent, under) })
        pictures(context, u)?.let { rc ->
            list += DataRow("pictures", context.getString(R.string.gp_pictures), T3PageIcons.IMAGE, amber, part = RowPart.Custom { page -> pictureRow(page, rc) })
        }
        if (UpdateSections.section(u) == GoosepipeUpdates.Section.WAITING) list += waiting(context, u)
        list += queue(context, u)
        if (u.timeline) list += steps(context, u) else list += facts(context, u)
        val about = listOfNotNull(
            u.summary?.let { text("summary", it, StatIcons.BOOK) },
            u.healthText?.takeIf { u.finished }?.let { text("health", it, StatIcons.HEART) },
            u.threadId?.let {
                DataRow("thread", context.getString(R.string.gp_open_thread), StatIcons.CHAT, amber, opens = true, onTap = { f ->
                    f.context?.let { c -> GoosepipeLists.threadRoute(c, u)?.let { Nav.open(f, it) } }
                })
            },
        )
        if (about.isNotEmpty()) list += listOf(head(context, "about", R.string.gp_about)) + about
        return list
    }

    fun pictures(context: Context, u: GoosepipeUpdates.Update): ReplyMediaContext? {
        if (T3PhoneSettings.pictureHeightPx(context) <= 0) return null
        val threadId = u.threadId ?: return null
        u.pictures?.takeIf { u.finished }?.let { return ReplyMediaContext(u.environmentId, threadId, it.turnId, it.media) }
        val own = u.picture ?: return null
        return ReplyMediaContext(u.environmentId, threadId, own.shown.turnId, own.shown.media,
            label = context.getString(R.string.gp_mockup).takeIf { own.mockup })
    }

    private fun pictureRow(page: ListPageFragment, rc: ReplyMediaContext): View {
        val context = page.requireContext()
        val side = StatListFragment.ROW_SIDE_DP.dpToPx()
        return LinearLayout(context).apply {
            setPadding(side, 4.dpToPx(), side, 8.dpToPx())
            ReplyPictureRow.of(context, rc)?.let { addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        }
    }

    private fun head(context: Context, key: String, name: Int, filled: Boolean = false) =
        DataRow("head/$key", context.getString(name), section = true, filled = filled)

    private fun text(key: String, text: String, icon: String): DataRow {
        val long = text.length > LONG_TEXT
        return DataRow(key, text, icon, ProjectRegistry.T3_AMBER, wrap = true, opens = long, onTap = if (long) ({ f -> f.read(null, text) }) else null)
    }

    private fun fullName(context: Context, u: GoosepipeUpdates.Update): String? {
        val shown = GoosepipeLists.shownName(u, GoosepipeLists.looks(context)(u))
        val full = if (u.ownName) u.name else GoosepipeUpdates.split(u.name)?.second ?: u.name
        return full.takeIf { !shown.endsWith(it) }
    }

    private fun machines(context: Context, u: GoosepipeUpdates.Update): String? = u.activity.takeIf { !u.finished && it.isNotEmpty() }?.joinToString(", ") { a ->
        context.getString(when {
            a.offline -> R.string.gp_machine_offline
            a.working -> R.string.gp_machine_working
            else -> R.string.gp_machine_waiting
        }, a.machine)
    }

    private fun waiting(context: Context, u: GoosepipeUpdates.Update): List<DataRow> {
        val list = mutableListOf<DataRow>()
        GoosepipeLists.waitingFor(context, u)?.let { list += text("wait", it, if (u.yourTurn) StatIcons.WARNING else FolderIcons.CLOCK) }
        u.wait?.let { wait ->
            GoosepipeLists.clock(context, wait.since)?.let { list += text("waitSince", context.getString(R.string.t3_since, it), FolderIcons.HISTORY) }
            wait.actions.forEach { a -> list += action("wait:${a.action}", a.label, a.action) { it.waitAct(wait.id, wait.environmentId, a.action) } }
        }
        u.build?.takeIf { it.place >= 1 && u.wait?.kind != "build" }?.let { b ->
            b.actions.forEach { a -> list += action("build:$a", T3Waits.buildActionLabel(a), a) { it.buildAct(b.leaseId, b.environmentId, a) } }
        }
        return if (list.isEmpty()) list else listOf(head(context, "waiting", R.string.t3_waiting_for, filled = u.yourTurn)) + list
    }

    private fun queue(context: Context, u: GoosepipeUpdates.Update): List<DataRow> {
        val acts = UpdateActions.of(context, u).map { a ->
            DataRow("act:${a.id}", context.getString(a.label), a.icon, a.color, opens = true, nameColor = Style.DANGER.takeIf { a.id == "stop-update" }, onTap = a.run)
        }
        val place = u.rank?.let {
            DataRow("rank", context.getString(R.string.gp_priority), FolderIcons.LIST, ProjectRegistry.T3_AMBER, context.getString(R.string.gp_rank, it), valueColor = ProjectRegistry.T3_AMBER,
                under = if (u.urgent) context.getString(R.string.gp_urgent) else u.queueText, underColor = Style.Palette.RED.takeIf { u.urgent })
        }
        val rows = listOfNotNull(place) + acts
        return if (rows.isEmpty()) rows else listOf(head(context, "queue", R.string.gp_queue)) + rows
    }

    private fun action(key: String, label: String, action: String, call: (T3Api) -> Unit) =
        DataRow(key, label, FolderIcons.PLAY, ProjectRegistry.T3_AMBER, opens = true, onTap = { f -> f.confirmAct(action, call) })

    private fun facts(context: Context, u: GoosepipeUpdates.Update): List<DataRow> {
        val amber = ProjectRegistry.T3_AMBER
        val now = listOfNotNull(
            u.step?.takeIf { !u.finished && !u.paused && u.waiting == null }?.let { text("step", it, FolderIcons.PLAY) },
            u.phase?.let { DataRow("phase", context.getString(R.string.gp_phase), FolderIcons.LIST, amber, it.replaceFirstChar { c -> c.titlecase() }) },
            u.machine?.let { DataRow("machine", context.getString(R.string.gp_machine), StatIcons.LAPTOP, amber, it) },
            GoosepipeLists.clock(context, u.updated)?.let { DataRow("updated", context.getString(R.string.gp_updated), FolderIcons.CLOCK, amber, it) },
            u.total.takeIf { it > 0 }?.let {
                DataRow("tasks", context.getString(R.string.gp_progress), FolderIcons.CHART, amber, context.resources.getQuantityString(R.plurals.lists_n_of_tasks, it, u.done, it))
            },
        )
        val workers = u.lanes.mapIndexed { i, lane ->
            val who = listOfNotNull(lane.name, lane.machine).joinToString(" · ")
            val color = when (lane.state) {
                "stuck", "failed" -> Style.Palette.RED
                "done" -> Style.Palette.GREEN
                else -> null
            }
            DataRow("lane:$i", who, ListIcons.PERSON, amber, lane.state?.let { stateName(context, it) }, valueColor = color, opens = lane.step != null,
                onTap = lane.step?.let { step -> { f: Fragment -> f.read(who, step) } })
        }
        return (if (now.isEmpty()) now else listOf(head(context, "details", R.string.gp_details)) + now) +
            if (workers.isEmpty()) workers else listOf(head(context, "workers", R.string.gp_lanes)) + workers
    }

    private fun steps(context: Context, u: GoosepipeUpdates.Update): List<DataRow> {
        val sections = UpdateSections.steps(u, u.name in earlierShown)
        val fold = if (sections.folded == 0) emptyList() else listOf(DataRow("earlier",
            context.resources.getQuantityString(R.plurals.gp_earlier, sections.folded, sections.folded), FolderIcons.HISTORY, Style.Palette.GREY, opens = true, onTap = { f ->
                earlierShown.add(u.name)
                (f as? DataListPageFragment)?.reload()
            }))
        return sections.parts.flatMap { (part, steps) ->
            val (name, icon, color) = look(part)
            listOf(head(context, part.name, name)) + steps.map { step ->
                DataRow("step:${step.id}", step.title, icon, color, wrap = true, opens = step.note != null,
                    onTap = step.note?.let { note -> { f: Fragment -> f.read(step.title, note) } })
            } + if (part == UpdateSections.Part.DONE) fold else emptyList()
        }
    }

    private fun look(part: UpdateSections.Part): Triple<Int, String, Int> = when (part) {
        UpdateSections.Part.FAILED -> Triple(R.string.gp_failed, StatIcons.CROSS, Style.Palette.RED)
        UpdateSections.Part.WORKING -> Triple(R.string.gp_working, FolderIcons.PLAY, ProjectRegistry.T3_AMBER)
        UpdateSections.Part.TO_CHECK -> Triple(R.string.gp_to_check, StatIcons.CHECK, ProjectRegistry.T3_AMBER)
        UpdateSections.Part.NEXT -> Triple(R.string.gp_next, FolderIcons.LIST, Style.Palette.GREY)
        UpdateSections.Part.DONE -> Triple(R.string.project_done, StatIcons.CHECK, Style.Palette.GREEN)
    }

    private fun stateName(context: Context, state: String) = when (state) {
        "working" -> context.getString(R.string.gp_working)
        "waiting" -> context.getString(R.string.gp_waiting)
        "stuck" -> context.getString(R.string.gp_stuck)
        "failed" -> context.getString(R.string.gp_failed)
        "done" -> context.getString(R.string.project_done)
        else -> state
    }

    private fun progress(page: ListPageFragment, u: GoosepipeUpdates.Update, percent: String, under: String): View {
        val context = page.requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        val side = StatListFragment.ROW_SIDE_DP.dpToPx()
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val before = u.before.takeIf { u.timeline && !u.finished }
            addView(PercentBar(context, ProjectRegistry.T3_AMBER, ColorUtils.setAlphaComponent(ink, 30), u.percent, before),
                LinearLayout.LayoutParams(0, 6.dpToPx(), 1f))
            addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = percent
                textSize = Style.TEXT_BODY
                setTextColor(ink)
                setPadding(12.dpToPx(), 0, 0, 0)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(side, 0, side, 4.dpToPx())
            addView(bar)
            if (under.isNotEmpty()) addView(TextView(context, null, 0, R.style.TextSmall).apply {
                text = under
                textSize = Style.TEXT_BODY
                setTextColor(ColorUtils.setAlphaComponent(ink, 185))
                setPadding(0, 8.dpToPx(), 0, 0)
            })
        }
    }

    private fun Fragment.read(title: String?, text: String) {
        val sheet = Sheet(requireContext()).setMascot(Mascot.QUESTION).setMessage(text).setPositiveButton(R.string.close, null)
        title?.let { sheet.setTitle(it) }
        sheet.show()
    }

    private fun Fragment.confirmAct(action: String, call: (T3Api) -> Unit) {
        if (action != "cancel" && action != "stop") return act(call)
        Sheet(requireContext())
            .setMascot(Mascot.WARNING)
            .setTitle(if (action == "cancel") R.string.t3_wait_confirm_cancel else R.string.t3_wait_confirm_stop)
            .setNegativeButton(R.string.t3_keep, null)
            .setPositiveButton(if (action == "cancel") R.string.t3_wait_cancel else R.string.t3_stop) { _, _ -> act(call) }
            .setDestructive()
            .show()
    }

    private fun Fragment.act(call: (T3Api) -> Unit) {
        val app = requireContext().applicationContext
        val api = T3Api.from(app) ?: return
        thread(name = "t3-wait-act") {
            val failure = try {
                call(api)
                null
            } catch (e: T3Failure) {
                e
            }
            runCatching { GoosepipeUpdates.fetch(app, force = true) }
            view?.post {
                if (failure != null) app.showToast(if (failure.answered) app.getString(R.string.t3_wait_over) else failure.message ?: app.getString(R.string.t3_cant_reach))
                (this as? DataListPageFragment)?.reload()
            }
        }
    }
}
