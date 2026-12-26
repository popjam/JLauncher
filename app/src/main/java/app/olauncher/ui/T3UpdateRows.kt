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
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Waits
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

internal object T3UpdateRows {
    const val SOURCE = "t3.update"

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
        if (u.shortName != null && u.shortName != u.name) list += DataRow("name", context.getString(R.string.titles_name_row, u.name), StatIcons.BOOK, amber,
            wrap = true, onTap = { f -> f.read(null, u.name) })
        val percent = if (u.finished) context.getString(R.string.project_done) else context.getString(R.string.proj_hint_percent, u.percent)
        list += DataRow("progress", context.getString(R.string.gp_progress), FolderIcons.PROGRESS, amber, part = RowPart.Custom { page -> progress(page, u, percent) })
        if (u.timeline) list += steps(context, u)
        else {
            u.phase?.let { list += DataRow("phase", context.getString(R.string.gp_phase), FolderIcons.LIST, amber, it.replaceFirstChar { c -> c.titlecase() }) }
            u.step?.takeIf { !u.finished && u.waiting == null }?.let { list += wrapped("step", it, FolderIcons.PLAY) }
            u.machine?.let { list += DataRow("machine", context.getString(R.string.gp_machine), StatIcons.LAPTOP, amber, it) }
            u.updated?.let { at -> GoosepipeLists.clock(context, at)?.let { list += DataRow("updated", context.getString(R.string.gp_updated), FolderIcons.CLOCK, amber, it) } }
        }
        u.waiting?.takeIf { !u.finished }?.let { reason ->
            list += DataRow("waiting", context.getString(R.string.gp_waiting_on_you), StatIcons.WARNING, Style.WARNING)
            list += wrapped("reason", reason, FolderIcons.BUBBLES)
        }
        if (!u.finished) {
            u.wait?.let { wait ->
                val title = T3Waits.cardTitle(wait, context.getString(R.string.t3_waiting_for))
                list += wrapped("wait", title, FolderIcons.CLOCK)
                T3Waits.detail(wait, title)?.let { list += wrapped("waitDetail", it, FolderIcons.LIST) }
                GoosepipeLists.clock(context, wait.since)?.let { list += wrapped("waitSince", context.getString(R.string.t3_since, it), FolderIcons.HISTORY) }
                wait.actions.forEach { a ->
                    list += DataRow("wait:${a.action}", a.label, FolderIcons.PLAY, amber, onTap = { f ->
                        f.confirmAct(a.action) { it.waitAct(wait.id, wait.environmentId, a.action) }
                    })
                }
            }
            u.build?.takeIf { it.place >= 1 && u.wait?.kind != "build" }?.let { b ->
                val words = GoosepipeLists.waitWords(context)
                list += wrapped("build", if (b.place == 1) words.nextToBuild else words.waitingToBuild(b.place), FolderIcons.CLOCK)
                b.actions.forEach { a ->
                    list += DataRow("build:$a", T3Waits.buildActionLabel(a), FolderIcons.PLAY, amber, onTap = { f ->
                        f.confirmAct(a) { it.buildAct(b.leaseId, b.environmentId, a) }
                    })
                }
            }
        }
        u.summary?.let { list += wrapped("summary", it, StatIcons.BOOK) }
        u.total.takeIf { it > 0 && !u.timeline }?.let {
            list += DataRow("tasks", context.getString(R.string.gp_progress), FolderIcons.CHART, amber, context.resources.getQuantityString(R.plurals.lists_n_of_tasks, it, u.done, it))
        }
        if (!u.timeline) u.lanes.forEachIndexed { i, lane ->
            val who = listOfNotNull(lane.name, lane.machine).joinToString(" · ")
            val color = when (lane.state) {
                "stuck", "failed" -> Style.Palette.RED
                "done" -> Style.Palette.GREEN
                else -> null
            }
            list += DataRow("lane:$i", who, ListIcons.PERSON, amber, lane.state?.let { stateName(context, it) }, valueColor = color,
                onTap = lane.step?.let { step -> { f: Fragment -> f.read(who, step) } })
        }
        if (u.finished) u.healthText?.let { list += wrapped("health", it, StatIcons.HEART) }
        if (u.threadId != null) list += DataRow("thread", context.getString(R.string.gp_open_thread), StatIcons.CHAT, amber, onTap = { f ->
            f.context?.let { c -> GoosepipeLists.threadRoute(c, u)?.let { Nav.open(f, it) } }
        })
        return list
    }

    private fun wrapped(key: String, text: String, icon: String) =
        DataRow(key, text, icon, ProjectRegistry.T3_AMBER, wrap = true, onTap = { f -> f.read(null, text) })

    private fun steps(context: Context, u: GoosepipeUpdates.Update): List<DataRow> {
        val amber = ProjectRegistry.T3_AMBER
        val hidden = if (u.name in earlierShown) 0 else u.earlier
        val fold = if (hidden == 0) emptyList() else listOf(DataRow("earlier", context.resources.getQuantityString(R.plurals.gp_earlier, hidden, hidden),
            FolderIcons.HISTORY, amber, onTap = { f ->
                earlierShown.add(u.name)
                (f as? DataListPageFragment)?.reload()
            }))
        val activity = if (u.finished) emptyList() else u.activity.mapIndexed { i, a ->
            DataRow("activity:$i", a.machine, StatIcons.LAPTOP, amber, context.getString(when {
                a.offline -> R.string.t3_offline
                a.working -> R.string.gp_working
                else -> R.string.gp_waiting
            }), dim = a.offline)
        }
        return activity + fold + u.steps.drop(hidden).map { step ->
            val icon = when (step.state) {
                GoosepipeUpdates.StepState.DONE -> StatIcons.CHECK
                GoosepipeUpdates.StepState.WORKING -> FolderIcons.PLAY
                GoosepipeUpdates.StepState.BUILT -> StatIcons.CHECK
                GoosepipeUpdates.StepState.FAILED -> StatIcons.CROSS
                GoosepipeUpdates.StepState.OPEN -> FolderIcons.LIST
            }
            val color = when (step.state) {
                GoosepipeUpdates.StepState.DONE -> Style.Palette.GREEN
                GoosepipeUpdates.StepState.FAILED -> Style.Palette.RED
                GoosepipeUpdates.StepState.OPEN -> Style.Palette.GREY
                else -> amber
            }
            val value = when (step.state) {
                GoosepipeUpdates.StepState.BUILT -> context.getString(R.string.gp_reported)
                GoosepipeUpdates.StepState.OPEN -> null
                else -> GoosepipeLists.clock(context, step.at)
            }
            DataRow("step:${step.id}", step.title, icon, color, value, wrap = true, dim = step.state == GoosepipeUpdates.StepState.OPEN,
                onTap = step.note?.let { note -> { f: Fragment -> f.read(step.title, note) } })
        }
    }

    private fun stateName(context: Context, state: String) = when (state) {
        "working" -> context.getString(R.string.gp_working)
        "waiting" -> context.getString(R.string.gp_waiting)
        "stuck" -> context.getString(R.string.gp_stuck)
        "failed" -> context.getString(R.string.gp_failed)
        "done" -> context.getString(R.string.project_done)
        else -> state
    }

    private fun progress(page: ListPageFragment, u: GoosepipeUpdates.Update, percent: String): View {
        val context = page.requireContext()
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24.dpToPx(), 0, 24.dpToPx(), 12.dpToPx())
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
