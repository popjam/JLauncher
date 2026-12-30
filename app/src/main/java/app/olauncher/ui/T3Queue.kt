package app.olauncher.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavController
import app.olauncher.R
import app.olauncher.helper.Reach
import app.olauncher.helper.showToast
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Files
import app.olauncher.t3.T3Held
import app.olauncher.t3.T3HeldRules
import app.olauncher.t3.T3Inbox
import app.olauncher.t3.T3InboxMeta
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3OutState
import app.olauncher.t3.T3Outbox
import app.olauncher.t3.T3Outgoing
import app.olauncher.t3.T3Project
import app.olauncher.t3.T3Queue
import app.olauncher.t3.T3QueueWords
import app.olauncher.t3.T3SendOutcome
import app.olauncher.t3.T3Sync
import kotlin.concurrent.thread

internal object T3QueueRows {

    fun words(context: Context) = T3QueueWords(
        waitingFor = { m -> if (Reach.phoneOff(context)) context.getString(R.string.t3p_waiting_internet) else context.getString(R.string.t3p_waiting_for, m) },
        waiting = context.getString(R.string.t3p_waiting),
        notSent = context.getString(R.string.t3p_not_sent),
        sendsAfterRestart = context.getString(R.string.t3_sends_after_restart),
    )

    fun hint(context: Context, o: T3Outgoing): String =
        if (o.state != T3OutState.NOT_SENT && T3Outbox.blockedUntil(context, o) != null) context.getString(R.string.t3_locked_until, LockdownGate.time(context, T3Outbox.blockedUntil(context, o)!!))
        else if (o.state != T3OutState.NOT_SENT && T3Outbox.shutOut(context, o)) context.getString(R.string.assistant_blocked)
        else if (o.state != T3OutState.NOT_SENT && T3Outbox.lockedOut(context, o)) context.getString(R.string.t3_lock_title)
        else if (o.payload != null && o.state != T3OutState.NOT_SENT) T3Held.words(context, o.environmentId)
        else T3Queue.hint(o, words(context), T3Held.holds(context, o.environmentId))

    fun waitingWords(context: Context, o: T3Outgoing): String = hint(context, o.copy(state = T3OutState.WAITING))

    fun rows(context: Context, meta: T3InboxMeta, inboxKeys: Set<String>): List<DataRow> {
        val projects = T3OrderList.kept(context)
        val chatShown = T3AssistantStore.usable(context) && T3AssistantStore.chat(context)?.enabled != false
        val shown = T3Outbox.list(context).filter { if (it.assistant) !chatShown else T3HeldRules.shown(it, inboxKeys) }
        return T3Queue.rows(shown).map { o ->
            val icon = if (meta.icons.isEmpty()) null else T3Inbox.resolve(meta.icons, o.iconId, o.projectTitle)
            val others = T3Queue.otherMachines(o, projects)
            val again = if (o.state != T3OutState.NOT_SENT) emptyList() else listOf(DataAction(context.getString(R.string.t3a_send_again)) { f ->
                T3Outbox.retry(f.requireContext(), o.id)
                false
            })
            val asReply = if (o.state != T3OutState.NOT_SENT || o.payload == null) emptyList() else T3Held.asReply(o)?.let { reply ->
                listOf(DataAction(context.getString(R.string.t3q_send_as_reply)) { f -> sendAsReply(f, o, reply); false })
            }.orEmpty()
            val actions = again + asReply + cancelAction(context, o) +
                (if (others.isEmpty()) emptyList() else listOf(DataAction(context.getString(R.string.t3p_switch_machine)) { f -> switchMachine(f, o); false }))
            DataRow("out:${o.id}", T3Queue.name(o), icon?.grid ?: T3Icons.INBOX, icon?.color ?: ProjectRegistry.T3_AMBER,
                hint(context, o), onTap = { f -> reopen(f, o) }, actions = actions)
        }
    }

    fun cancelAction(context: Context, o: T3Outgoing) = DataAction(context.getString(R.string.t3p_cancel_send)) { f ->
        confirmCancel(f.requireContext(), o.id)
        false
    }

    fun confirmCancel(context: Context, id: String, done: () -> Unit = {}) {
        val app = context.applicationContext
        Sheet(context).setMascot(Mascot.WARNING).setTitle(R.string.t3_cancel_sending)
            .setNegativeButton(R.string.t3_keep, null)
            .setPositiveButton(R.string.t3p_cancel_send) { _, _ ->
                T3Outbox.cancel(app, id)
                done()
            }.setDestructive().show()
    }

    private fun sendAsReply(f: Fragment, o: T3Outgoing, reply: T3Outgoing) {
        val app = f.requireContext().applicationContext
        T3Outbox.remove(app, o.id) ?: return
        T3Held.forget(o)
        T3Files.delete(o.draft.files.filter { it !in reply.draft.files })
        T3Outbox.send(app, reply, unreachableWaits = true) { outcome, failure ->
            app.showToast(when (outcome) {
                T3SendOutcome.SENT -> app.getString(R.string.t3p_reply_sent)
                T3SendOutcome.WAIT -> waitingWords(app, reply)
                T3SendOutcome.REFUSED -> failure?.message?.takeIf { failure.status != 0 } ?: app.getString(R.string.t3_cant_reach)
            })
        }
    }

    private fun reopen(f: Fragment, o: T3Outgoing) {
        val context = f.requireContext()
        if (o.state == T3OutState.NOT_SENT) o.error?.let { context.showToast(it) }
        if (o.assistant) return
        if (o.payload != null) {
            T3Sync.rawItems(context).firstOrNull { it.key == o.itemKey }?.let { T3Open.open(f, it) }
            return
        }
        T3Outbox.reopen(context, o.id) ?: return
        if (o.draftKey == app.olauncher.t3.T3QuickRules.DRAFT_KEY) return app.olauncher.QuickSheetActivity.open(context, card = true)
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
