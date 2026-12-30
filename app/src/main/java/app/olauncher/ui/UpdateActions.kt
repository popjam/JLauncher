package app.olauncher.ui

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import app.olauncher.R
import app.olauncher.helper.Formats
import app.olauncher.helper.GoosepipeUpdates
import app.olauncher.helper.UpdateLater
import app.olauncher.helper.UpdateSections
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Lock
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.Executors
import kotlin.concurrent.thread

internal object UpdateActions {

    class Act(val id: String, val label: Int, val hold: Int, val icon: String, val color: Int, val run: (Fragment) -> Unit)

    private val sender = Executors.newSingleThreadExecutor { Thread(it, "update-order").apply { isDaemon = true } }

    fun controls(context: Context): GoosepipeUpdates.Controls? =
        if (T3Lock.lockedFor(context, T3Lock.Surface.QUEUE) != null) null else GoosepipeUpdates.controls(context)

    fun of(context: Context, u: GoosepipeUpdates.Update, controls: GoosepipeUpdates.Controls? = controls(context)): List<Act> {
        if (controls == null) return emptyList()
        if (u.finished || u.threadId == null) return emptyList()
        val paused = UpdateSections.section(u) == GoosepipeUpdates.Section.PAUSED
        return listOfNotNull(
            if (paused) Act("resume-update", R.string.gp_resume, R.drawable.ic_hold_play, FolderIcons.PLAY, Style.Palette.GREEN) { it.send(u, "resume") }
            else Act("pause-update", R.string.gp_pause, R.drawable.ic_hold_pause, PAUSE, ProjectRegistry.T3_AMBER) { it.send(u, "pause") },
            Act("later", R.string.gp_later, R.drawable.ic_hold_clock, FolderIcons.CLOCK, Style.Palette.BLUE) { later(it, u, controls) },
            when {
                u.urgent -> Act("calm", R.string.gp_not_urgent, R.drawable.ic_hold_flag_off, FLAG, Style.Palette.GREY) { it.send(u, "calm") }
                controls.urgent && !paused -> Act("urgent", R.string.gp_make_urgent, R.drawable.ic_hold_flag, FLAG, Style.Palette.RED) { urgent(it, u) }
                else -> null
            },
            Act("stop-update", R.string.gp_stop, R.drawable.ic_hold_stop, STOP, Style.DANGER) { stop(it, u, paused) },
        )
    }

    fun moved(context: Context, shown: List<String>, key: String): List<DataRow> {
        val app = context.applicationContext
        val updates = GoosepipeUpdates.kept(app)
        val moving = updates.firstOrNull { GoosepipeLists.key(it) == key }
        val section = moving?.let(UpdateSections::group)
        val ids = shown.mapNotNull { row -> updates.firstOrNull { GoosepipeLists.key(it) == row && it.rank != null && UpdateSections.group(it) == section }?.id }
        val order = UpdateSections.order(updates)
        val now = moving?.id?.let { UpdateSections.moved(order, ids, it) } ?: order
        if (now != order && !T3Gate.refusesSurface(context, T3Lock.Surface.QUEUE)) {
            GoosepipeUpdates.pendingOrder = now
            sender.execute { sendOrder(app, now) }
        }
        return GoosepipeLists.rows(context, GoosepipeUpdates.kept(app))
    }

    private fun sendOrder(app: Context, order: List<String>) {
        if (GoosepipeUpdates.pendingOrder !== order) return
        val sent = runCatching { (T3Api.from(app) ?: throw T3Failure(0, "")).updateOrder(order) }.isSuccess
        if (sent) GoosepipeUpdates.sentOrder = order
        else if (GoosepipeUpdates.pendingOrder === order) GoosepipeUpdates.pendingOrder = emptyList()
        runCatching { GoosepipeUpdates.fetch(app, force = true) }
        if (!sent) android.os.Handler(app.mainLooper).post { app.showToast(app.getString(R.string.gp_order_failed)) }
        redraw()
    }

    private fun redraw() = listOf(GoosepipeLists.UPDATES, DataLists.FOLDER).forEach { DataLists.changed(it) }

    fun resumes(context: Context, u: GoosepipeUpdates.Update): String? {
        val at = app.olauncher.t3.T3Inbox.millis(u.resumeAt)?.let { java.time.Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDateTime() } ?: return null
        val today = LocalDate.now()
        val time = Formats.time(context, at.toLocalTime())
        return when (at.toLocalDate()) {
            today -> context.getString(R.string.gp_resumes, time)
            today.plusDays(1) -> context.getString(R.string.gp_resumes_tomorrow, time)
            else -> context.getString(R.string.gp_resumes, Formats.date(at.toLocalDate(), today) + ", " + time)
        }
    }

    private fun name(context: Context, u: GoosepipeUpdates.Update) = GoosepipeLists.shownName(u, GoosepipeLists.looks(context)(u))

    private fun stop(page: Fragment, u: GoosepipeUpdates.Update, paused: Boolean) {
        val context = page.requireContext()
        Sheet(context)
            .setMascot(Mascot.WARNING)
            .setTitle(context.getString(R.string.gp_stop_title, name(context, u)))
            .setMessage(R.string.gp_stop_text)
            .setNegativeButton(if (paused) R.string.gp_keep_it else R.string.gp_keep_going, null)
            .setPositiveButton(R.string.gp_stop) { _, _ -> page.send(u, "stop") }
            .setDestructive()
            .show()
    }

    private fun urgent(page: Fragment, u: GoosepipeUpdates.Update) {
        val context = page.requireContext()
        Sheet(context)
            .setMascot(Mascot.WARNING)
            .setTitle(context.getString(R.string.gp_urgent_title, name(context, u)))
            .setMessage(R.string.gp_urgent_text)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.gp_make_urgent) { _, _ -> page.send(u, "urgent") }
            .show()
    }

    private fun later(page: Fragment, u: GoosepipeUpdates.Update, controls: GoosepipeUpdates.Controls) {
        val context = page.requireContext()
        val title = context.getString(R.string.gp_later_title, name(context, u))
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val sheet = Sheet(context).setMascot(Mascot.SETTINGS).setTitle(title).setView(list)
        UpdateLater.choices(ZonedDateTime.now(), controls).forEach { (choice, at) ->
            list.addView(choiceRow(context, choiceName(context, choice, controls.laterMinutes), Formats.time(context, at.toLocalTime())) {
                sheet.dismiss()
                page.send(u, "later", at)
            })
        }
        list.addView(choiceRow(context, context.getString(R.string.gp_pick_time), null) {
            sheet.dismiss()
            pick(page, u, title)
        })
        sheet.show()
    }

    private fun choiceName(context: Context, choice: UpdateLater.Choice, minutes: Int) = when (choice) {
        UpdateLater.Choice.SOON -> if (minutes % 60 == 0) context.resources.getQuantityString(R.plurals.gp_in_hours, minutes / 60, minutes / 60)
            else context.resources.getQuantityString(R.plurals.gp_in_minutes, minutes, minutes)
        UpdateLater.Choice.TONIGHT -> context.getString(R.string.gp_tonight)
        UpdateLater.Choice.TOMORROW -> context.getString(R.string.gp_tomorrow)
    }

    private fun pick(page: Fragment, u: GoosepipeUpdates.Update, title: String) {
        val context = page.context ?: return
        val today = LocalDate.now()
        val first = UpdateLater.firstPick(ZonedDateTime.now())
        Sheet.pickDate(context, title, first.toLocalDate(), min = today, max = today.plusDays(LATEST_DAYS)) { date ->
            Sheet.pickTime(context, title, if (date < first.toLocalDate()) LAST_MINUTES else first.hour * 60) { minutes ->
                val now = ZonedDateTime.now()
                val at = UpdateLater.at(now, date.atTime(minutes / 60, minutes % 60))
                if (at > now) page.send(u, "later", at) else context.showToast(context.getString(R.string.gp_time_passed))
            }
        }
    }

    private fun choiceRow(context: Context, name: String, time: String?, onTap: () -> Unit): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundResource(TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId)
        setPadding(4.dpToPx(), 12.dpToPx(), 4.dpToPx(), 12.dpToPx())
        fun words(text: String, faded: Boolean) = TextView(context, null, 0, R.style.TextSmall).apply {
            this.text = text
            textSize = if (faded) Style.TEXT_BODY else Style.TEXT_TITLE
            setTextColor(context.getColorFromAttr(R.attr.primaryColor))
            setShadowLayer(0f, 0f, 0f, 0)
            if (faded) alpha = 0.55f
        }
        addView(words(name, false), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        time?.let { addView(words(it, true)) }
        setOnClickListener { onTap() }
    }

    private fun Fragment.send(u: GoosepipeUpdates.Update, action: String, at: ZonedDateTime? = null) {
        val app = context?.applicationContext ?: return
        if (T3Gate.refusesSurface(requireContext(), T3Lock.Surface.QUEUE)) return
        val threadId = u.threadId ?: return
        val api = T3Api.from(app) ?: return
        val mark = if (action == "urgent" || action == "calm") GoosepipeUpdates.mark(u, action == "urgent") else null
        if (mark != null) showMark(requireContext())
        val work = Runnable {
            val failure = try {
                api.updateControl(threadId, u.environmentId, action, at?.toInstant()?.toString())
                null
            } catch (e: T3Failure) {
                e
            }
            mark?.let { if (failure == null) it.sent = true else GoosepipeUpdates.unmark(it) }
            android.os.Handler(app.mainLooper).post {
                failure?.let { app.showToast(it.message?.takeIf { m -> m.isNotBlank() } ?: app.getString(R.string.t3_cant_reach)) }
                if (mark != null && failure != null && view != null) context?.let { showMark(it) }
            }
            runCatching { GoosepipeUpdates.fetch(app, force = true) }
            redraw()
            android.os.Handler(app.mainLooper).post {
                val own = this is GoosepipeUpdatePageFragment || (this as? DataListPageFragment)?.sourceId == T3UpdateRows.SOURCE
                if (view == null || !own) return@post
                when {
                    action == "stop" && failure == null -> if (isResumed) findNavController().popBackStack()
                    this is DataListPageFragment -> reload()
                    this is GoosepipeUpdatePageFragment -> rebuild()
                }
            }
        }
        if (mark != null) sender.execute(work) else thread(name = "update-control") { work.run() }
    }

    private fun Fragment.showMark(context: Context) {
        val rows = GoosepipeLists.rows(context, GoosepipeUpdates.kept(context))
        listOf(GoosepipeLists.UPDATES to "", DataLists.FOLDER to FOLDER).forEach { (id, key) ->
            DataLists.redo(id, key) { rows }
            DataLists.showNow(id, key) { _, _ -> rows }
        }
        DataLists.showNow(T3UpdateRows.SOURCE, rows = T3UpdateRows::rows)
        (this as? GoosepipeUpdatePageFragment)?.rebuild()
    }

    private const val FOLDER = "t3/updates"
    private const val LATEST_DAYS = 59L
    private const val LAST_MINUTES = 23 * 60 + 55

    private val PAUSE = icon("...........", "..XXX.XXX..", "..XXX.XXX..", "..XXX.XXX..", "..XXX.XXX..", "..XXX.XXX..", "..XXX.XXX..", "..XXX.XXX..", "..XXX.XXX..", "..XXX.XXX..", "...........")
    private val STOP = icon("...........", "...........", "..XXXXXXX..", "..XXXXXXX..", "..XXXXXXX..", "..XXXXXXX..", "..XXXXXXX..", "..XXXXXXX..", "..XXXXXXX..", "...........", "...........")
    private val FLAG = icon("..X........", "..XXXXXXX..", "..XXXXXXX..", "..XXXXXX...", "..XXXXXXX..", "..XXXXXXX..", "..X........", "..X........", "..X........", "..X........", "...........")

    private fun icon(vararg rows: String) = rows.joinToString("\n")
}
