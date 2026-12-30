package app.olauncher.ui

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import app.olauncher.R
import app.olauncher.data.MoodStore
import app.olauncher.data.Prefs
import app.olauncher.helper.AppLocks
import app.olauncher.helper.AutoStats
import app.olauncher.helper.LockdownSystem
import app.olauncher.helper.Lists
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.NotificationHistory
import app.olauncher.helper.RowLocks
import app.olauncher.helper.StatSettings
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Block
import app.olauncher.t3.T3ChatRequests
import app.olauncher.t3.T3Item
import app.olauncher.t3.T3Pa
import app.olauncher.t3.T3PhoneSettings
import app.olauncher.t3.T3Requests
import app.olauncher.t3.T3Sync

internal interface LockIcon {
    fun showLock(ink: Int)
}

internal object RowGate {

    sealed class Thing {
        data class Page(val key: String) : Thing()
        data class App(val pkg: String) : Thing()
    }

    private const val INBOX_PATH = "t3/inbox"
    private const val T3_PATH = "t3"

    fun thing(context: Context, route: NavRoute?): Thing? = route?.let { thing(context, it.destination, it.args) }

    fun thing(context: Context, destination: Int, args: Bundle?): Thing? {
        val page = runCatching { context.resources.getResourceEntryName(destination) }.getOrNull() ?: return null
        return when (destination) {
            R.id.dataListFragment, R.id.rowPageFragment -> {
                val source = args?.getString(DataLists.SOURCE).orEmpty()
                val key = args?.getString(DataLists.KEY).orEmpty()
                val row = args?.getString(RowPageFragment.ROW)
                if (!RowLocks.allowed(page, source, key)) return null
                val path = if (source == DataLists.FOLDER) key else if (source == T3Lists.INBOX) INBOX_PATH else folderOf(source, key)
                if (path != null && !RowLocks.allowed(page, DataLists.FOLDER, path)) return null
                if (source == WorkoutPages.EXERCISE && row != null) return Thing.Page(RowLocks.key(page, "$source/" + (WorkoutPages.lockName(context, row) ?: row)))
                Thing.Page(RowLocks.key(page, listOfNotNull(if (path != null) "folder/$path" else "$source/$key", row).joinToString("/")))
            }
            R.id.appPageFragment -> args?.getString(AppPageFragment.APP)?.let { NotificationHistory.packageOf(context, it) }
                ?.takeIf { AppLocks.canLock(context, it) }?.let { Thing.App(it) }
            R.id.journalEntryFragment -> args?.getString(JournalEntriesFragment.DATE)?.let { Thing.Page(RowLocks.key(page, it)) }
            R.id.supplementsFragment -> Thing.Page(RowLocks.key("statFragment", MoodStore.SUPPLEMENTS))
            R.id.t3SummaryFragment -> args?.getString(T3SummaryPageFragment.THREAD)?.let { Thing.Page(RowLocks.key(page, it)) }
            else -> {
                if (!RowLocks.allowed(page)) return null
                val key = Nav.keyOf(destination, args)
                if (destination == R.id.statFragment && StatSettings.isLockdown(key, AutoStats.keyed(context, AutoStats.LOCKDOWN))) return null
                Thing.Page(RowLocks.key(page, key))
            }
        }
    }

    private val folders: Map<String, String> by lazy {
        val found = HashMap<String, String>()
        fun walk(folder: Folder) {
            (folder.kind as? Folder.Kind.Data)?.let { found.putIfAbsent("${it.sourceId}/${it.key}", folder.path) }
            folder.children.forEach { walk(it) }
        }
        ProjectRegistry.upgraded.forEach { p -> ProjectFolders.find(p.id)?.let { walk(it) } }
        found
    }

    fun folderOf(source: String, key: String): String? = folders["$source/$key"]

    fun until(context: Context, thing: Thing?): Long? = when {
        thing == null || !Lists.on(context) -> null
        thing is Thing.App -> AppLocks.until(context, thing.pkg)
        thing is Thing.Page -> RowLocks.until(context, thing.key)
        else -> null
    }

    fun until(context: Context, route: NavRoute?): Long? = route?.let { until(context, it.destination, it.args) }

    fun until(context: Context, destination: Int, args: Bundle?): Long? {
        if (!Lists.on(context)) return null
        val own = if (destination != R.id.appPageFragment && !RowLocks.any(context)) return null else until(context, thing(context, destination, args))
        return listOfNotNull(own, assistantItemUntil(context, destination, args), workoutEditUntil(context, destination, args), folderGateUntil(context, destination, args)).maxOrNull()
    }

    private fun workoutEditUntil(context: Context, destination: Int, args: Bundle?): Long? {
        if (destination != R.id.workoutExerciseFragment || !RowLocks.any(context)) return null
        val (workout, exercise) = WorkoutExerciseFragment.ids(args?.getString(WorkoutExerciseFragment.ID))
        return WorkoutPages.lockedUntil(context, workout, exercise)
    }

    private fun folderGateUntil(context: Context, destination: Int, args: Bundle?): Long? {
        if (destination != R.id.dataListFragment || !RowLocks.any(context) || args?.getString(DataLists.SOURCE) != DataLists.FOLDER) return null
        return ProjectFolders.gates(args.getString(DataLists.KEY).orEmpty()).mapNotNull { until(context, it) }.maxOrNull()
    }

    private fun assistantItemUntil(context: Context, destination: Int, args: Bundle?): Long? =
        if (RowLocks.any(context) && destination != R.id.assistantFragment && destination != R.id.t3RequestFragment && T3Gate.paOf(context, destination, args)) assistantUntil(context)
        else null

    fun refusesPath(context: Context, path: String): Boolean {
        val untils = ArrayList<Long>()
        if (!RowLocks.throughLocked(path) { folder -> until(context, ProjectFolders.route(context, folder))?.let { untils += it } != null }) return false
        showBlock(context, untils.max())
        return true
    }

    fun refusesQuietly(context: Context, path: String): Boolean =
        RowLocks.throughLocked(path) { folder -> until(context, ProjectFolders.route(context, folder)) != null }

    fun <K> siblings(context: Context, list: NavRoute?, keys: List<K>, opened: K, route: (K) -> NavRoute?): List<K> =
        if (until(context, list) != null) listOf(opened) else unlocked(context, keys, opened, route)

    fun refusesSwipe(context: Context, list: NavRoute?, destination: Int, args: Bundle?): Boolean {
        val until = until(context, list) ?: return refuses(context, destination, args)
        showBlock(context, until)
        return true
    }

    fun refusesInboxReply(context: Context, item: T3Item): Boolean {
        if (T3Requests.isRequest(item) || T3Pa.isPa(item) || !inboxLocked(context)) return false
        until(context, ProjectFolders.route(context, INBOX_PATH))?.let { showBlock(context, it) }
        return true
    }

    fun assistantUntil(context: Context): Long? = until(context, thing(context, R.id.assistantFragment, null))

    fun locked(context: Context, destination: Int, args: Bundle?): Boolean {
        until(context, destination, args) ?: return false
        return !opensForRequests(context, destination, args)
    }

    fun refuses(context: Context, destination: Int, args: Bundle?): Boolean {
        val until = until(context, destination, args) ?: return false
        if (opensForRequests(context, destination, args)) return false
        showBlock(context, until)
        return true
    }

    private fun opensForRequests(context: Context, destination: Int, args: Bundle?): Boolean = when (destination) {
        R.id.assistantFragment -> T3ChatRequests.locked(T3AssistantStore.requests(context)).isNotEmpty()
        R.id.dataListFragment -> isInbox(args) && T3Gate.inboxView(context, behindLock = true).items(T3Sync.cached(context)).isNotEmpty()
        else -> false
    }

    private fun isInbox(args: Bundle?): Boolean {
        val key = args?.getString(DataLists.KEY)
        return args?.getString(DataLists.SOURCE) == T3Lists.INBOX || args?.getString(DataLists.SOURCE) == DataLists.FOLDER && (key == INBOX_PATH || key == T3_PATH)
    }

    fun inboxLocked(context: Context): Boolean = folderLocked(context, INBOX_PATH)

    fun folderLocked(context: Context, path: String): Boolean =
        until(context, R.id.dataListFragment, Bundle().apply {
            putString(DataLists.SOURCE, DataLists.FOLDER)
            putString(DataLists.KEY, path)
        }) != null

    fun assistantLocked(context: Context): Boolean = until(context, R.id.assistantFragment, null) != null

    fun lock(context: Context, thing: Thing, name: String, minutes: Int? = null, buzz: Boolean = true): Long? {
        val prefs = Prefs(context)
        val ms = (minutes ?: prefs.lockdownWidgetMinutes) * 60_000L
        return when (thing) {
            is Thing.App -> HomeFragment.lockApp(context, thing.pkg, prefs, ms)
            is Thing.Page -> {
                val until = RowLocks.lock(context, thing.key, name, ms)
                if (until != null && RowLocks.page(thing.key) == "assistantFragment") T3Block.learn(context, System.currentTimeMillis(), until)
                if (buzz) HomeFragment.buzzOnce(context)
                LockdownSystem.syncLater(context)
                until
            }
        }
    }

    fun dress(row: android.view.View, until: Long) {
        val group = row as? android.view.ViewGroup ?: return
        val context = row.context
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        row.setTag(R.id.lockedRow, true)
        group.alpha = 0.4f
        when (val icon = group.getChildAt(0)) {
            is LockIcon -> icon.showLock(ink)
            is android.widget.TextView, null -> {}
            else -> icon.background = StatIcons.drawable(StatIcons.LOCK, ink, StatListFragment.ROW_ICON_DP.dpToPx())
        }
        val value = (2 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it) as? android.widget.TextView }
            ?: StatListFragment.valueView(context).also { group.addView(it) }
        value.text = left(until)
        value.setTextColor(ink)
        value.contentDescription = context.getString(R.string.app_locked_for, left(until))
    }

    fun nextChange(context: Context): Long? {
        if (!Lists.on(context)) return null
        val live = RowLocks.live(context).associate { it.key to it.until } + AppLocks.active(context)
        return AppLocks.nextChange(live, System.currentTimeMillis())
    }

    fun left(until: Long): String = AppLocks.left(until - System.currentTimeMillis())

    fun showBlock(context: Context, until: Long) {
        val title = context.getString(R.string.lists_locked)
        val line = context.getString(R.string.lockdown_until, LockdownGate.time(context, until))
        if (MyAccessibilityService.showT3Block(title, listOf(line))) return
        val activity = context as? Activity
        if (activity != null && !activity.isFinishing) {
            Sheet(activity).setMascot(Mascot.RESTRICTIVE).setTitle(title).setMessage(line).setPositiveButton(R.string.close, null).show()
        } else context.showToast("$title · $line")
    }

    fun <K> unlocked(context: Context, keys: List<K>, opened: K?, route: (K) -> NavRoute?): List<K> {
        if (!Lists.on(context)) return keys
        return RowLocks.unlocked(keys, opened) { key -> route(key)?.let { locked(context, it.destination, it.args) } == true }
    }

    fun watch(activity: FragmentActivity, nav: NavController) {
        val main = Handler(Looper.getMainLooper())
        fun top(): Pair<Int, Bundle?>? {
            val entry = nav.currentBackStackEntry ?: return null
            val host = activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
            return entry.destination.id to (host?.childFragmentManager?.findFragmentByTag(entry.id)?.arguments ?: entry.arguments)
        }
        fun closeLocked(say: Boolean) {
            if (activity.isDestroyed) return
            var until: Long? = null
            var guard = 0
            while (guard++ < 32 && nav.currentDestination?.id != R.id.mainFragment) {
                val (destination, args) = top() ?: break
                if (!locked(activity, destination, args)) break
                until = until ?: until(activity, destination, args)
                if (!nav.popBackStack()) break
            }
            if (say) until?.let { showBlock(activity, it) }
        }
        nav.addOnDestinationChangedListener { _, _, _ -> if (Lists.on(activity)) main.post { closeLocked(say = false) } }
        val started: (String) -> Unit = { key ->
            val page = RowLocks.page(key)
            val t3 = page == "assistantFragment" || page.startsWith("t3") || key.contains("folder/t3")
            if (t3) main.postDelayed({ closeLocked(say = true) }, app.olauncher.t3.T3Lock.current(activity)?.graceMs ?: T3PhoneSettings.graceMs(activity)) else closeLocked(say = true)
        }
        RowLocks.listen(started)
        activity.lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) = RowLocks.unlisten(started)
        })
    }
}
