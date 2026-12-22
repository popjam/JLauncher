package app.olauncher.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavController
import app.olauncher.R
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Inbox
import app.olauncher.t3.T3InboxMeta
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3OutState
import app.olauncher.t3.T3Outbox
import app.olauncher.t3.T3Outgoing
import app.olauncher.t3.T3Project
import app.olauncher.t3.T3Queue
import app.olauncher.t3.T3QueueWords
import kotlin.concurrent.thread

/**
 * The rows at the top of T3 › Inbox for updates and replies on their way: "Waiting for Mac" (its machine is offline) or "Not
 * sent" (refused). Tap = back into its draft, on its page; hold = Cancel, or Switch machine (an update whose project is on
 * another machine too).
 */
internal object T3QueueRows {

    fun rows(context: Context, meta: T3InboxMeta): List<DataRow> {
        val words = T3QueueWords(
            waitingFor = { m -> context.getString(R.string.t3p_waiting_for, m) },
            waiting = context.getString(R.string.t3p_waiting),
            notSent = context.getString(R.string.t3p_not_sent),
            sendsAfterRestart = context.getString(R.string.t3_sends_after_restart),
        )
        val restarting = app.olauncher.t3.T3Restart.holds(context)
        val projects = T3OrderList.kept(context)
        return T3Queue.rows(T3Outbox.list(context).filter { it.payload == null && !it.assistant }).map { o ->
            val icon = if (meta.icons.isEmpty()) null else T3Inbox.resolve(meta.icons, o.iconId, o.projectTitle)
            val others = T3Queue.otherMachines(o, projects)
            val actions = listOf(DataAction(context.getString(R.string.t3p_cancel_send)) { f -> T3Outbox.cancel(f.requireContext(), o.id); true }) +
                (if (others.isEmpty()) emptyList() else listOf(DataAction(context.getString(R.string.t3p_switch_machine)) { f -> switchMachine(f, o); false }))
            DataRow("out:${o.id}", T3Queue.name(o), icon?.grid ?: T3Icons.INBOX, icon?.color ?: ProjectRegistry.T3_AMBER, T3Queue.hint(o, words, restarting),
                onTap = { f -> reopen(f, o) }, actions = actions)
        }
    }

    /** Back into its draft and its page: New update for an update, the summary for a reply */
    private fun reopen(f: Fragment, o: T3Outgoing) {
        val context = f.requireContext()
        if (o.state == T3OutState.NOT_SENT) o.error?.let { context.showToast(it) }
        T3Outbox.reopen(context, o.id) ?: return
        // Sent from the quick sheet: back into the sheet
        if (o.draftKey == app.olauncher.t3.T3QuickRules.DRAFT_KEY) return app.olauncher.QuickSheetActivity.open(context)
        val kept = o.itemKey?.let { T3Drafts.keptItem(context, it) }
        val route = if (o.reply) kept?.let { T3SummaryPageFragment.route(context, it) }
            ?: T3SummaryPageFragment.route(T3Kind.DONE, o.threadId.orEmpty(), null, o.title, o.environmentId, o.itemKey.orEmpty())
        else T3NewUpdateFragment.route(o.draftKey, o.projectTitle.ifBlank { o.title })
        Nav.open(f, route)
    }

    private fun switchMachine(f: Fragment, o: T3Outgoing) {
        val context = f.requireContext()
        val machines = T3Queue.otherMachines(o, T3OrderList.kept(context))
        if (machines.isEmpty()) return
        Sheet(context).setMascot(Mascot.QUESTION).setTitle(R.string.t3p_switch_machine)
            .setItems(machines.map { if (it.online) it.machine else context.getString(R.string.t3p_machine_offline, it.machine) }.toTypedArray()) { _, i ->
                val m = machines[i]
                val now = T3Outbox.get(context, o.id) ?: return@setItems
                T3Outbox.put(context, T3Queue.switched(now, m.environmentId, m.machine, m.projectId))
                T3Outbox.drainSoon(context)
            }
            .setNegativeButton(R.string.cancel, null).show()
    }
}

/** What a share from another app holds: its files and its text (subject and text, one per line) */
internal object T3ShareIntent {

    fun isShare(intent: Intent?) = intent?.action == Intent.ACTION_SEND || intent?.action == Intent.ACTION_SEND_MULTIPLE

    fun read(intent: Intent): Pair<List<Uri>, String> {
        val text = listOfNotNull(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
            .filter { it.isNotBlank() }.distinct().joinToString("\n")
        return streams(intent) to text
    }

    @Suppress("DEPRECATION")
    private fun streams(intent: Intent): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND_MULTIPLE -> (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()
        else -> listOfNotNull(if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableExtra(Intent.EXTRA_STREAM))
    }
}

/**
 * Android's Share menu: what's shared to JLauncher opens Personal Assistant's quick sheet over the sharing app, with it added
 * (the share filters are the sheet's, [app.olauncher.QuickSheetActivity]). A share reaching the main activity (an older
 * shortcut) is handed on to the sheet.
 */
internal object T3Share {

    fun isShare(intent: Intent?) = T3ShareIntent.isShare(intent)

    /** Hands [intent] to the sheet if it's a share; true when it was */
    @Suppress("UNUSED_PARAMETER")
    fun handle(activity: FragmentActivity, nav: NavController, intent: Intent?): Boolean {
        if (!isShare(intent) || intent == null) return false
        val forward = Intent(intent).setClass(activity, app.olauncher.QuickSheetActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        intent.action = null
        runCatching { activity.startActivity(forward) }
        return true
    }
}
