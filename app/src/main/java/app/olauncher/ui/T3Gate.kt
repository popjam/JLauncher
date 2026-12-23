package app.olauncher.ui

import android.app.Activity
import android.content.Context
import android.os.Bundle
import app.olauncher.R
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.showToast
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3ChatRequests
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3Lock
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Requests
import app.olauncher.t3.T3Sync
import app.olauncher.ui.t3quiz.T3QuizFragment

internal object T3Gate {

    private const val INBOX_PATH = "t3/inbox"
    private const val OLD_PATH = "t3/old"

    fun folderSurface(path: String?): T3Lock.Surface? = when {
        path == null -> null
        path == INBOX_PATH || path.startsWith("$INBOX_PATH/") -> T3Lock.Surface.INBOX
        path == OLD_PATH || path.startsWith("$OLD_PATH/") -> T3Lock.Surface.OLD_MAIL
        else -> null
    }

    private fun surface(context: Context, destination: Int, args: Bundle?): T3Lock.Surface? = when (destination) {
        R.id.t3QuizFragment -> T3Lock.Surface.QUIZ
        R.id.t3RequestFragment -> {
            val thread = args?.getString(T3SummaryPageFragment.THREAD)
            if (thread != null && T3Requests.pendingFor(T3Sync.cached(context), thread) != null) T3Lock.Surface.REQUEST else T3Lock.Surface.REPLY
        }
        R.id.t3SummaryFragment -> T3Lock.Surface.REPLY
        R.id.t3NewUpdateFragment -> T3Lock.Surface.NEW_UPDATE
        R.id.assistantFragment -> T3Lock.Surface.REPLY
        R.id.dataListFragment -> {
            val key = args?.getString(DataLists.KEY)
            when (args?.getString(DataLists.SOURCE)) {
                DataLists.FOLDER -> folderSurface(key)
                T3Lists.INBOX -> T3Lock.Surface.INBOX
                T3Lists.OLD -> T3Lock.Surface.OLD_MAIL
                T3Lists.PROJECTS, T3Lists.SKILLS -> T3Lock.Surface.NEW_UPDATE
                T3Lists.ADDED -> T3Lock.Surface.ADDED
                else -> null
            }
        }
        else -> null
    }

    private fun paOf(context: Context, destination: Int, args: Bundle?): Boolean {
        if (destination == R.id.assistantFragment) return true
        val item = when (destination) {
            R.id.t3QuizFragment -> args?.getString(T3QuizFragment.THREAD)?.let { t ->
                val request = args.getString(T3QuizFragment.REQUEST)
                val same = T3Sync.everyItem(context).filter { it.threadId == t }
                same.firstOrNull { it.requestId == request } ?: same.firstOrNull()
            }
            R.id.t3SummaryFragment, R.id.t3RequestFragment -> args?.getString(T3SummaryPageFragment.KEY)?.let { k -> T3Sync.byKey(context, k) ?: T3Drafts.keptItem(context, k) }
            else -> null
        }
        return item?.let { assistants(context, it) } ?: false
    }

    private fun assistants(context: Context, item: T3Item): Boolean =
        T3ChatRequests.assistants(item, T3AssistantStore.chat(context)?.requests.orEmpty())

    fun lockedPage(context: Context, destination: Int, args: Bundle?): T3Lock.State? {
        val surface = surface(context, destination, args) ?: return null
        val state = T3Lock.current(context) ?: return null
        if (destination == R.id.assistantFragment && cardsWaiting(context)) return null
        if (surface == T3Lock.Surface.INBOX && T3Lock.inboxOpen(context)) return null
        if (T3Lock.locks(state, surface)) {
            val paMatters = !state.settings.paReplies && surface in setOf(T3Lock.Surface.QUIZ, T3Lock.Surface.REPLY)
            if (!paMatters || !paOf(context, destination, args)) return state
        }
        return null
    }

    fun refuses(context: Context, destination: Int, args: Bundle?): Boolean {
        if (destination == R.id.assistantFragment && assistantShut(context) && !cardsWaiting(context)) {
            context.showToast(context.getString(R.string.lockdown))
            return true
        }
        val state = lockedPage(context, destination, args) ?: return false
        showBlock(context, state)
        return true
    }

    private fun assistantShut(context: Context) =
        !app.olauncher.t3.T3QuickStore.openInLockdown(context) && app.olauncher.helper.Lockdown.isActive(context)

    private fun cardsWaiting(context: Context) = T3ChatRequests.locked(T3AssistantStore.requests(context)).isNotEmpty()

    fun cardsOnly(context: Context): Boolean =
        assistantShut(context) || T3Lock.current(context)?.let { T3Lock.locks(it, T3Lock.Surface.REPLY) && it.settings.paReplies } == true

    fun refusesItem(context: Context, item: T3Item): Boolean {
        val state = itemLock(context, item) ?: return false
        showBlock(context, state, T3ChatRequests.said(item))
        return true
    }

    fun itemLock(context: Context, item: T3Item): T3Lock.State? {
        val surface = when (item.kind) {
            T3Kind.QUIZ -> T3Lock.Surface.QUIZ
            T3Kind.SECRET, T3Kind.YESNO, T3Kind.APPROVAL -> T3Lock.Surface.REQUEST
            T3Kind.WAITING -> T3Lock.Surface.APPROVAL
            T3Kind.STOPPED, T3Kind.DONE -> T3Lock.Surface.REPLY
        }
        return T3Lock.lockedFor(context, surface, assistants(context, item))
    }

    fun refusesSurface(context: Context, surface: T3Lock.Surface): Boolean {
        val state = T3Lock.lockedFor(context, surface) ?: return false
        showBlock(context, state)
        return true
    }

    fun lines(context: Context, state: T3Lock.State): List<String> {
        val ends = state.until?.let { context.getString(R.string.lockdown_until, LockdownGate.time(context, it)) }
            ?: context.getString(R.string.t3_lock_until_off)
        val store = T3Store(context)
        val total = T3Lock.agentsWorking(T3Sync.meta(context).runningTotal, !store.signedIn || store.online == false)
        val agents = total?.let { context.resources.getQuantityString(R.plurals.t3_agents_working, it, it) }
        return listOfNotNull(ends, agents)
    }

    fun showBlock(context: Context, state: T3Lock.State, said: String? = null) {
        val title = context.getString(R.string.t3_lock_title)
        val lines = listOfNotNull(said) + lines(context, state)
        if (MyAccessibilityService.showT3Block(title, lines)) return
        val activity = context as? Activity
        if (activity != null && !activity.isFinishing) {
            Sheet(activity).setMascot(Mascot.RESTRICTIVE).setTitle(title).setMessage(lines.joinToString("\n"))
                .setPositiveButton(R.string.close, null).show()
        } else context.showToast((listOf(title) + lines).joinToString(" · "))
    }
}
