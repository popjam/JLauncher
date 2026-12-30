package app.olauncher.ui

import android.app.Activity
import android.content.Context
import android.os.Bundle
import app.olauncher.R
import app.olauncher.helper.AssistantLockdown
import app.olauncher.helper.Lockdown
import app.olauncher.t3.T3Block
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.showToast
import app.olauncher.t3.AssistantListsRules
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3ChatRequests
import app.olauncher.t3.T3AssistantSend
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3InboxView
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3Lock
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Requests
import app.olauncher.t3.T3Sync
import app.olauncher.ui.t3quiz.QuizSession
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
        R.id.assistantFragment, R.id.assistantListsFragment, R.id.assistantItemFragment -> T3Lock.Surface.REPLY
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

    fun inboxView(context: Context, behindLock: Boolean = false): T3InboxView {
        val lock = T3Lock.current(context)
        val row = behindLock || RowGate.inboxLocked(context)
        return T3InboxView(lock != null || row, T3Lock.assistantLocked(lock), lock?.held == true || row && RowGate.assistantLocked(context))
    }

    internal fun paOf(context: Context, destination: Int, args: Bundle?): Boolean {
        if (destination == R.id.assistantFragment || lists(destination)) return true
        val item = when (destination) {
            R.id.t3QuizFragment -> args?.getString(T3QuizFragment.THREAD)?.let { t ->
                val request = args.getString(T3QuizFragment.REQUEST)
                if (QuizSession.assistants(t, request)) return true
                val same = T3Sync.everyItem(context).filter { it.threadId == t }
                same.firstOrNull { it.requestId == request } ?: same.firstOrNull()
            }
            R.id.t3SummaryFragment, R.id.t3RequestFragment -> args?.getString(T3SummaryPageFragment.KEY)?.let { k -> T3Sync.byKey(context, k) ?: T3Drafts.keptItem(context, k) }
                ?: args?.getString(T3SummaryPageFragment.THREAD)?.let { t -> T3Sync.cached(context).firstOrNull { it.threadId == t } }
            R.id.dataListFragment -> when (args?.getString(DataLists.SOURCE)) {
                T3Lists.ADDED -> {
                    val key = args.getString(DataLists.KEY)
                    if (key == T3AssistantSend.DRAFT_KEY) return true
                    T3Sync.cached(context).firstOrNull { T3Drafts.replyKey(it.threadId) == key }
                }
                else -> null
            }
            else -> null
        }
        return item?.let { assistants(context, it) } ?: false
    }

    private fun assistants(context: Context, item: T3Item): Boolean =
        T3ChatRequests.assistants(item, T3AssistantStore.chat(context)?.requests.orEmpty(),
            wide = T3Lock.current(context)?.let { it.held && !it.settings.paReplies } != true)

    fun lockedPage(context: Context, destination: Int, args: Bundle?): T3Lock.State? {
        val surface = surface(context, destination, args) ?: return null
        val state = T3Lock.current(context) ?: return null
        if (surface == T3Lock.Surface.INBOX && T3Lock.inboxOpen(context)) return null
        return state.takeIf { T3Lock.locks(it, surface, paOf(context, destination, args)) }
    }

    private fun lists(destination: Int) = destination == R.id.assistantListsFragment || destination == R.id.assistantItemFragment

    fun listsShut(context: Context): Boolean = AssistantListsRules.closed(T3Lock.assistantLocked(T3Lock.current(context)),
        T3Block.current(context) != null, cardsOnly(context), RowGate.assistantLocked(context))

    fun refusesLists(context: Context): Boolean {
        val lock = T3Lock.lockedFor(context, T3Lock.Surface.REPLY, pa = true)
        val block = T3Block.current(context)
        when {
            lock != null -> showBlock(context, lock, pa = true)
            block != null -> context.showToast(T3Block.words(context, block.until))
            assistantShut(context) -> context.showToast(context.getString(R.string.lockdown))
            AssistantLockdown.shut(context) != null -> showAssistantBlock(context)
            RowGate.assistantLocked(context) -> RowGate.refuses(context, R.id.assistantFragment, null)
            else -> return false
        }
        return true
    }

    fun refuses(context: Context, destination: Int, args: Bundle?): Boolean {
        if (lists(destination)) return refusesLists(context)
        if (destination == R.id.assistantFragment && T3Block.current(context) == null && chatShut(context)) {
            showAssistantBlock(context)
            return true
        }
        if (destination == R.id.assistantFragment && assistantShut(context) && !cardsWaiting(context)) {
            val until = T3Block.current(context)?.let { T3Block.later(it.until, Lockdown.activeUntil(context)) }
            context.showToast(if (until == null) context.getString(R.string.lockdown) else T3Block.words(context, until))
            return true
        }
        if (destination == R.id.assistantFragment && lockedPage(context, destination, args) == null && chatShut(context)) {
            showAssistantBlock(context)
            return true
        }
        lockedPage(context, destination, args)?.let {
            showBlock(context, it, pa = paOf(context, destination, args))
            return true
        }
        return false
    }

    fun chatShut(context: Context) = AssistantLockdown.shut(context) != null && !cardsWaiting(context)

    fun pageShut(context: Context, destination: Int): Boolean = when {
        lists(destination) -> listsShut(context)
        destination == R.id.assistantFragment -> cardsOnly(context) && !cardsWaiting(context)
        else -> false
    }

    fun showAssistantBlock(context: Context) {
        val until = Lockdown.activeUntil(context)?.let { context.getString(R.string.lockdown_until, LockdownGate.time(context, it)) }
        val breaks = when (AssistantLockdown.shut(context)) {
            AssistantLockdown.Shut.ON_BREAKS_OPEN -> context.getString(R.string.assistant_opens_on_breaks)
            else -> null
        }
        showBlock(context, context.getString(R.string.assistant_blocked), listOfNotNull(until, breaks))
    }

    fun assistantShut(context: Context) =
        !app.olauncher.t3.T3QuickStore.openInLockdown(context) && Lockdown.isActive(context)

    private fun cardsWaiting(context: Context) = cards(context).isNotEmpty()

    fun cards(context: Context): List<T3Item> =
        T3AssistantStore.requests(context).let { if (assistantShut(context)) T3ChatRequests.locked(it) else it }

    fun cardsOnly(context: Context): Boolean = assistantShut(context) || AssistantLockdown.shut(context) != null

    fun refusesItem(context: Context, item: T3Item): Boolean {
        val state = itemLock(context, item) ?: return false
        showBlock(context, state, T3ChatRequests.said(item), pa = assistants(context, item))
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

    fun lines(context: Context, state: T3Lock.State, pa: Boolean = false): List<String> {
        val block = if (pa) T3Block.current(context)?.until else null
        val ends = T3Block.later(block, state.until)?.let { context.getString(R.string.lockdown_until, LockdownGate.time(context, it)) }
            ?: context.getString(R.string.t3_lock_until_off)
        val store = T3Store(context)
        val total = T3Lock.agentsWorking(T3Sync.meta(context).runningTotal, !store.signedIn || app.olauncher.helper.Reach.serverAway(context) != null)
        val agents = total?.let { context.resources.getQuantityString(R.plurals.t3_agents_working, it, it) }
        return listOfNotNull(ends, agents)
    }

    fun showBlock(context: Context, state: T3Lock.State, said: String? = null, pa: Boolean = false) {
        val title = context.getString(R.string.t3_lock_title)
        showBlock(context, title, listOfNotNull(said) + lines(context, state, pa))
    }

    private fun showBlock(context: Context, title: String, lines: List<String>) {
        if (MyAccessibilityService.showT3Block(title, lines)) return
        val activity = context as? Activity
        if (activity != null && !activity.isFinishing) {
            Sheet(activity).setMascot(Mascot.RESTRICTIVE).setTitle(title).setMessage(lines.joinToString("\n"))
                .setPositiveButton(R.string.close, null).show()
        } else context.showToast((listOf(title) + lines).joinToString(" · "))
    }
}
