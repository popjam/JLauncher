package app.olauncher.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavController
import app.olauncher.R
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Files
import app.olauncher.t3.T3Inbox
import app.olauncher.t3.T3InboxMeta
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3OutState
import app.olauncher.t3.T3Outbox
import app.olauncher.t3.T3Outgoing
import app.olauncher.t3.T3Project
import app.olauncher.t3.T3ProjectOrder
import app.olauncher.t3.T3Queue
import app.olauncher.t3.T3QueueWords
import app.olauncher.t3.T3Store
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
        )
        return T3Queue.rows(T3Outbox.list(context)).map { o ->
            val icon = if (meta.icons.isEmpty()) null else T3Inbox.resolve(meta.icons, o.iconId, o.projectTitle)
            val others = if (o.reply) emptyList() else T3NewUpdateFragment.project(context, o.draftKey)?.machines.orEmpty().filter { it.environmentId != o.environmentId }
            val actions = listOf(DataAction(context.getString(R.string.t3p_cancel_send)) { f -> T3Outbox.cancel(f.requireContext(), o.id); true }) +
                (if (others.isEmpty()) emptyList() else listOf(DataAction(context.getString(R.string.t3p_switch_machine)) { f -> switchMachine(f, o); false }))
            DataRow("out:${o.id}", T3Queue.name(o), icon?.grid ?: T3Icons.INBOX, icon?.color ?: ProjectRegistry.T3_AMBER, T3Queue.hint(o, words),
                onTap = { f -> reopen(f, o) }, actions = actions)
        }
    }

    /** Back into its draft and its page: New update for an update, the summary for a reply */
    private fun reopen(f: Fragment, o: T3Outgoing) {
        val context = f.requireContext()
        if (o.state == T3OutState.NOT_SENT) o.error?.let { context.showToast(it) }
        T3Outbox.reopen(context, o.id) ?: return
        val kept = o.itemKey?.let { T3Drafts.keptItem(context, it) }
        val route = if (o.reply) kept?.let { T3SummaryPageFragment.route(context, it) }
            ?: T3SummaryPageFragment.route(T3Kind.DONE, o.threadId.orEmpty(), null, o.title, o.environmentId, o.itemKey.orEmpty())
        else T3NewUpdateFragment.route(o.draftKey, o.projectTitle.ifBlank { o.title })
        Nav.open(f, route)
    }

    private fun switchMachine(f: Fragment, o: T3Outgoing) {
        val context = f.requireContext()
        val machines = T3NewUpdateFragment.project(context, o.draftKey)?.machines.orEmpty().filter { it.environmentId != o.environmentId }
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

/**
 * Android's Share menu: images, files and text shared to JLauncher go into a T3 project's draft, picked from the projects in
 * their hand-set order, and that project's New update page opens. Signed out, signing in comes first.
 */
internal object T3Share {

    fun isShare(intent: Intent?) = intent?.action == Intent.ACTION_SEND || intent?.action == Intent.ACTION_SEND_MULTIPLE

    /** Handles [intent] if it's a share; true when it was */
    fun handle(activity: FragmentActivity, nav: NavController, intent: Intent?): Boolean {
        if (!isShare(intent) || intent == null) return false
        val uris = streams(intent)
        val text = listOfNotNull(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
            .filter { it.isNotBlank() }.distinct().joinToString("\n")
        intent.action = null
        if (uris.isEmpty() && text.isBlank()) return true
        if (nav.currentDestination?.id != R.id.mainFragment) nav.popBackStack(R.id.mainFragment, false)
        val host = page(activity) ?: return true
        if (!T3Store(activity).signedIn) host.t3SignIn { pick(activity, nav, uris, text) } else pick(activity, nav, uris, text)
        return true
    }

    @Suppress("DEPRECATION")
    private fun streams(intent: Intent): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND_MULTIPLE -> (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()
        else -> listOfNotNull(if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableExtra(Intent.EXTRA_STREAM))
    }

    private fun page(activity: FragmentActivity): Fragment? =
        activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment)?.childFragmentManager?.primaryNavigationFragment

    /** The projects (read again when none are kept), then the picker */
    private fun pick(activity: FragmentActivity, nav: NavController, uris: List<Uri>, text: String) {
        val app = activity.applicationContext
        val main = Handler(Looper.getMainLooper())
        thread(name = "t3-share-projects") {
            val projects = T3Lists.projects(app)?.let { T3ProjectOrder.apply(it, T3Drafts.projectOrder(app)) }.orEmpty()
            main.post {
                if (activity.isFinishing) return@post
                if (projects.isEmpty()) return@post app.showToast(app.getString(R.string.t3_cant_reach))
                Sheet(activity).setMascot(Mascot.QUESTION).setTitle(R.string.t3_new_update)
                    .setItems(projects.map { it.title }.toTypedArray()) { _, i -> add(activity, nav, projects[i], uris, text) }
                    .setNegativeButton(R.string.cancel, null).show()
            }
        }
    }

    /** Copies what was shared into [project]'s draft (the text into the box), then opens its New update page */
    private fun add(activity: FragmentActivity, nav: NavController, project: T3Project, uris: List<Uri>, text: String) {
        val app = activity.applicationContext
        if (text.isNotBlank()) T3Drafts.update(app, project.id) { it.withText(text) }
        val route = T3NewUpdateFragment.route(project)
        runCatching { nav.navigate(route.destination, route.args, Nav.FADE) }
        if (uris.isEmpty()) return
        thread(name = "t3-share-copy") {
            T3Pickers.report(app, uris.map { uri -> T3Files.copy(app, uri, T3Drafts.get(app, project.id)).also { T3Pickers.add(app, project.id, it) } })
        }
    }
}
