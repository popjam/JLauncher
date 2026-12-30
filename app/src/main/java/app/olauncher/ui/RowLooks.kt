package app.olauncher.ui

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.NavHostFragment
import app.olauncher.R
import app.olauncher.assistant.ListOps
import app.olauncher.assistant.RowLockOps
import app.olauncher.data.MoodStore
import app.olauncher.data.Prefs
import app.olauncher.helper.DefensiveCheck
import app.olauncher.helper.HomeLooks
import app.olauncher.helper.Lists
import app.olauncher.helper.Lockdown
import app.olauncher.helper.MassageSync
import app.olauncher.helper.Places
import app.olauncher.helper.RowNames
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Project
import app.olauncher.t3.T3Store
import app.olauncher.t3.T3Sync
import app.olauncher.t3.machineWords
import kotlin.concurrent.thread

internal interface PixelIcon {
    val tint: Int
    fun again(): Drawable
}

internal sealed class RowOwner {
    object Kept : RowOwner()
    data class PlaceName(val id: Int) : RowOwner()
    data class StatName(val id: String) : RowOwner()
    data class SupplementName(val id: String) : RowOwner()
    data class AppName(val name: String) : RowOwner()
    data class ClientName(val id: String) : RowOwner()
    class ProjectName(val project: T3Project) : RowOwner()
    data class ThreadName(val thread: String, val machine: String?, val machineName: String?) : RowOwner()
}

internal class RowThing(val key: String, val owner: RowOwner = RowOwner.Kept, val original: String? = null, val within: String? = null) {
    fun titled(title: String) = RowThing(key, owner, original ?: title, within)

    fun inside(text: String) = RowThing(key, owner, original ?: text, text)
}

internal class RowLook(val name: String?, val grid: String?)

internal object RowLooks {

    private val NEVER = setOf(
        R.id.mainFragment, R.id.alarmFragment, R.id.workoutExerciseFragment, R.id.dayFragment, R.id.journalEntryFragment, R.id.t3RequestFragment, R.id.t3QuizFragment, R.id.t3SummaryFragment,
        R.id.t3NewUpdateFragment, R.id.massageAppointmentFragment, R.id.massageVoucherFragment, R.id.massageNewVoucherFragment, R.id.goosepipeUpdateFragment,
        R.id.newsletterStoriesFragment, R.id.newsletterReaderFragment, R.id.placeMapFragment, R.id.mapFragment, R.id.suggestedPlaceFragment,
        R.id.assistantFragment, R.id.assistantListsFragment, R.id.assistantItemFragment, R.id.pauseFragment, R.id.lockdownSetupFragment, R.id.projectListFragment,
    )
    private val NEVER_FOLDERS = setOf("t3/assistant")
    private val OWN_NAMES = Regex("jlauncher/workout/(e\\d+|heading|none|add)")
    private const val T3_MAX = 200
    private const val CLIENT_MAX = 100
    private val main = Handler(Looper.getMainLooper())

    fun folderKey(path: String): String = "dataListFragment|folder/$path"

    fun folder(path: String): RowThing? =
        if (NEVER_FOLDERS.any { path == it || path.startsWith("$it/") } || OWN_NAMES.matches(path)) null else RowThing(folderKey(path))

    fun project(p: T3Project): RowThing = RowThing("t3Project|" + app.olauncher.t3.T3ProjectOrder.key(p), RowOwner.ProjectName(p))

    fun thread(thread: String, machine: String?, machineName: String?): RowThing? =
        if (thread.isBlank()) null else RowThing("t3Thread|${machine.orEmpty()}/$thread", RowOwner.ThreadName(thread, machine, machineName))

    fun thing(context: Context, route: NavRoute?): RowThing? = route?.let { thing(context, it.destination, it.args) }

    fun thing(context: Context, destination: Int, args: Bundle?): RowThing? {
        if (destination in NEVER) return null
        if (destination == R.id.settingsFragment && args?.getString(Routes.ITEM) == AssistantPageFragment.settingsPath()) return null
        val page = runCatching { context.resources.getResourceEntryName(destination) }.getOrNull() ?: return null
        return when (destination) {
            R.id.dataListFragment, R.id.rowPageFragment -> list(context, page, args?.getString(DataLists.SOURCE).orEmpty(), args?.getString(DataLists.KEY).orEmpty(),
                args?.getString(RowPageFragment.ROW))
            R.id.supplementsFragment -> RowThing("statFragment|${MoodStore.SUPPLEMENTS}")
            R.id.statFragment -> when (val id = Nav.keyOf(destination, args)) {
                MoodStore.MOOD -> RowThing("statFragment|$id", original = context.getString(R.string.mood))
                MoodStore.USAGE -> RowThing("statFragment|$id", original = context.getString(R.string.screen_time))
                MoodStore.SUPPLEMENTS -> RowThing("statFragment|$id")
                else -> RowThing("statFragment|$id", RowOwner.StatName(id))
            }
            else -> {
                val key = Nav.keyOf(destination, args)
                RowThing("$page|$key", when (destination) {
                    R.id.placePageFragment -> key.toIntOrNull()?.let { RowOwner.PlaceName(it) } ?: return null
                    R.id.appPageFragment -> RowOwner.AppName(key)
                    R.id.massageClientFragment -> RowOwner.ClientName(key)
                    else -> RowOwner.Kept
                })
            }
        }
    }

    private fun list(context: Context, page: String, source: String, key: String, row: String?): RowThing? {
        if (row != null) return if (RowNames.keepsRow(source, row)) RowThing("rowPageFragment|$source/$key/$row") else null
        val path = if (source == DataLists.FOLDER) key else RowGate.folderOf(source, key)
        if (path != null) return folder(path)
        if (source == SupplementRows.ONE) return RowThing("$page|$source/$key", RowOwner.SupplementName(key))
        DataLists.source(source)?.host?.let { return thing(context, it(context, key)) }
        return if (RowNames.keepsRow(source, "list")) RowThing("$page|$source/$key") else null
    }

    fun plain(page: Fragment?, row: String): RowThing? {
        val args = page?.arguments ?: return null
        if (page !is DataListPageFragment && page !is RowPageBody) return null
        val source = args.getString(DataLists.SOURCE).orEmpty()
        if (!RowNames.keepsRow(source, row)) return null
        val inside = args.getString(RowPageFragment.ROW)?.let { "/$it" }.orEmpty()
        return RowThing("row|$source/${args.getString(DataLists.KEY).orEmpty()}$inside|$row")
    }

    fun look(context: Context, thing: RowThing?): RowLook? {
        thing ?: return null
        if (!Lists.on(context)) return null
        val kept = RowNames.of(context, thing.key)
        val app = (thing.owner as? RowOwner.AppName)?.let { RowApps.pkg(context, it.name) }
        if (app != null) return RowLook(RowApps.label(context, app), RowApps.grid(context, app)).takeIf { it.name != null || it.grid != null }
        return kept?.let { RowLook(it.name, it.grid) }
    }

    fun app(name: String): RowThing = RowThing("appPageFragment|$name", RowOwner.AppName(name))

    fun shown(context: Context, thing: RowThing?, text: String): String = RowNames.shown(text, look(context, thing)?.name, thing?.within)

    fun name(context: Context, thing: RowThing?, original: String): String = look(context, thing)?.name ?: original

    fun page(page: Fragment): RowLook? = page.context?.takeIf { Lists.on(it) }?.let { look(it, pageThing(page)) }

    fun pageThing(page: Fragment): RowThing? {
        val context = page.context ?: return null
        if (page is DataListPageFragment) return list(context, "dataListFragment", page.sourceId, page.key, null)
        if (page is RowPageBody) return page.arguments?.let { thing(context, R.id.rowPageFragment, it) }
        val parent = page.parentFragment
        if (parent is DataListFragment) return page.arguments?.getString(DataLists.KEY)?.let { folder(it) }
        var f: Fragment? = page
        while (f != null && f.parentFragment !is NavHostFragment) f = f.parentFragment
        val host = f?.parentFragment as? NavHostFragment ?: return null
        val entry = runCatching { host.navController.currentBackStackEntry }.getOrNull()?.takeIf { it.id == f.tag } ?: return null
        return thing(context, entry.destination.id, page.arguments ?: f.arguments ?: entry.arguments)
    }

    fun inList(context: Context, list: String, key: String): RowThing? = when {
        list == ListOps.PROJECTS -> folder(key)
        list.startsWith("folder.") -> folder(list.removePrefix("folder.") + "/" + key)
        else -> thing(context, RowLockOps.route(context, list, key))
    }

    fun settingsPage(page: SettingsBaseFragment): RowThing? {
        val context = page.context ?: return null
        val item = page.arguments?.getString(Routes.ITEM).orEmpty()
        return (if (item.isEmpty()) null else page.pageRoute?.let { thing(context, it) }) ?: pageThing(page)
    }

    fun settingsKey(page: String, item: String = ""): String = "settingsFragment|$page/$item"

    fun setting(page: Fragment, scope: String?, row: SettingRow): RowThing? {
        val context = page.context ?: return null
        if (!Lists.on(context)) return null
        row.thing?.let { return it.titled(row.title) }
        val key = row.key
        val id = key.substringAfter('.')
        return when {
            !RowNames.keepsSetting(key) -> null
            key.startsWith("folder:") -> folder(key.removePrefix("folder:"))
            key.startsWith("project.") -> folder(id)
            key.startsWith("stat.") -> thing(context, StatLists.route(id))
            key.startsWith("part.") -> RowThing(settingsKey(SettingsFragment.HOME, key))
            key == "homeParts" -> RowThing(settingsKey(SettingsFragment.HOME, HomeSettingsPage.PARTS))
            key == "homeAppList" -> RowThing(settingsKey(SettingsFragment.HOME, HomeSettingsPage.APP_LIST))
            key.startsWith("section.") -> thing(context, R.id.lockdownFragment, Bundle().apply { putString(LockdownFragment.SECTION, id) })
            else -> (scope ?: pageThing(page)?.key)?.let { RowThing("setting|$it|$key") }
        }?.titled(row.title)
    }

    fun named(context: Context, row: SettingRow, thing: RowThing?): SettingRow {
        val look = look(context, thing)
        val value = row.value?.let { shown(context, row.valueThing, it) }
        if (look == null && value == row.value) return row
        return row.copy(title = look?.name ?: row.title, icon = if (row.icon == null) null else look?.grid ?: row.icon, value = value)
    }

    fun dress(row: View, thing: RowThing?) {
        val group = row as? ViewGroup ?: return
        val context = row.context
        if (!Lists.on(context)) return
        val icon = group.getChildAt(0)
        val look = look(context, thing)
        if (look != null) {
            if (look.name != null) (group.getChildAt(1) as? TextView)?.let { it.text = RowNames.shown(it.text.toString(), look.name, thing?.within) }
            look.grid?.let { grid ->
                if (icon is TimelineMark) icon.show(grid)
                else if (icon != null && icon !is TextView) {
                    val was = icon.background
                    row.setTag(R.id.rowOwnIcon, was)
                    icon.background = StatIcons.drawable(grid, (was as? PixelIcon)?.tint ?: context.getColorFromAttr(R.attr.primaryColor), StatListFragment.ROW_ICON_DP.dpToPx())
                }
            }
        }
    }

    fun actions(row: View, thing: RowThing?, label: String, locked: Boolean, taken: Set<String?>): List<HoldList.Action> {
        val context = row.context
        thing ?: return emptyList()
        val original = thing.original ?: label
        if (!Lists.on(context)) return emptyList()
        val owner = thing.owner
        val rename = HoldList.Action(context.getString(R.string.rename), id = "rename", enabled = !locked) { rename(row, thing, original) }
            .takeIf { "rename" !in taken && (owner !is RowOwner.ClientName || MassageSync.signedIn(context)) }
        val group = row as? ViewGroup
        val icon = HoldList.Action(context.getString(R.string.home_icon), id = "icon", enabled = !locked) {
            icon(context, thing, original, row.getTag(R.id.rowOwnIcon) as? Drawable ?: group?.getChildAt(0)?.background)
        }.takeIf { "icon" !in taken && (row.getTag(R.id.rowOwnIcon) ?: group?.getChildAt(0)?.background) is PixelIcon }
        return listOfNotNull(rename, icon)
    }

    fun icon(context: Context, thing: RowThing, original: String, own: Drawable?) {
        val pkg = (thing.owner as? RowOwner.AppName)?.let { RowApps.pkgNow(context, it.name) }
        if (pkg != null) HomeSheets.appIcon(context, pkg, android.os.Process.myUserHandle().toString(), RowApps.label(context, pkg) ?: original) { RowNames.changed() }
        else HomeSheets.rowIcon(context, thing.key, original, name(context, thing, original), own)
    }

    fun rename(row: View, thing: RowThing, original: String) {
        val context = row.context
        val app = context.applicationContext
        val now = name(context, thing, original)
        val box = "row|" + thing.key
        when (val owner = thing.owner) {
            is RowOwner.AppName -> {
                val pkg = RowApps.pkgNow(context, owner.name)
                if (pkg == null) RowRename.show(row, now, original, box) { RowNames.rename(app, thing.key, original, it) }
                else if (!LockdownGate.stopIfLocked(context, Lockdown.Lock.APP_CHANGES)) RowRename.show(row, now, original, box) { typed ->
                    if (LockdownGate.stopIfLocked(context, Lockdown.Lock.APP_CHANGES)) return@show
                    RowApps.rename(app, pkg, typed.takeIf { it != original }.orEmpty())
                }
            }
            is RowOwner.Kept -> RowRename.show(row, now, original, box) { RowNames.rename(app, thing.key, original, it) }
            is RowOwner.PlaceName, is RowOwner.StatName, is RowOwner.SupplementName ->
                RowRename.show(row, now, original, box, max = max(owner)) { typed -> if (typed.isNotBlank() && typed != now) renameOwn(app, owner, typed) }
            is RowOwner.ClientName -> RowRename.show(row, now, original, box, max = CLIENT_MAX) { typed ->
                val name = RowNames.clean(typed, CLIENT_MAX)
                if (name.isEmpty() || name == now) return@show
                if (name.length < 2) return@show app.showToast(app.getString(R.string.rename_too_short))
                Sheet(context).setMascot(Mascot.WARNING).setTitle(context.getString(R.string.rename_client_title, now, name))
                    .setMessage(context.getString(R.string.rename_client_detail))
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.rename) { _, _ -> renameClient(app, owner.id, name) }
                    .show()
            }
            is RowOwner.ProjectName -> RowRename.show(row, now, original, box, max = T3_MAX) { typed ->
                renameT3(app, typed, now, null) { api, title ->
                    api.renameProject(owner.project, title)
                    RowNames.move(app, thing.key, project(owner.project.copy(title = title)).key)
                }
            }
            is RowOwner.ThreadName -> RowRename.show(row, now, original, box, max = T3_MAX) { typed ->
                renameT3(app, typed, now, owner.machineName) { api, title -> api.renameThread(owner.thread, owner.machine, title) }
            }
        }
    }

    private fun max(owner: RowOwner) = if (owner is RowOwner.StatName) MoodStore.MAX_NAME_LENGTH else RowNames.NAME_MAX

    fun ownName(context: Context, owner: RowOwner): String? = when (owner) {
        is RowOwner.PlaceName -> Places.place(context, owner.id)?.name
        is RowOwner.StatName -> MoodStore(context).load().stat(owner.id)?.name
        is RowOwner.SupplementName -> MoodStore(context).load().supplements.firstOrNull { it.id == owner.id }?.name
        else -> null
    }

    fun renameOwn(context: Context, owner: RowOwner, typed: String): Boolean {
        val name = RowNames.clean(typed, max(owner))
        if (name.isEmpty()) return false
        when (owner) {
            is RowOwner.PlaceName -> Places.update(context, (Places.place(context, owner.id) ?: return false).copy(name = name))
            is RowOwner.StatName -> {
                val store = MoodStore(context)
                val s = store.load().stat(owner.id) ?: return false
                store.editStat(s.id, name, s.color, s.daily, s.question, s.labels, s.inverted, s.phrases, s.medicine, s.nextDay)
            }
            is RowOwner.SupplementName -> MoodStore(context).editSupplement(owner.id) { it.copy(name = name) }
            else -> return false
        }
        refresh()
        return true
    }

    private fun refresh() {
        DataLists.changed()
        RowNames.changed()
    }

    private fun renameClient(app: Context, id: String, name: String) = thread(name = "massage-rename") {
        val result = MassageSync.renameClient(app, id, name)
        main.post {
            when (result) {
                MassageSync.Renamed.OK -> refresh()
                MassageSync.Renamed.OLD_SITE -> app.showToast(app.getString(R.string.rename_client_old_site))
                MassageSync.Renamed.FAILED -> app.showToast(app.getString(R.string.massage_failed))
            }
        }
    }

    private fun renameT3(app: Context, typed: String, now: String, machine: String?, send: (T3Api, String) -> Unit) {
        val title = RowNames.clean(typed, T3_MAX)
        if (title.isEmpty() || title == now) return
        thread(name = "t3-rename") {
            val api = T3Api.from(app)
            val failure = if (api == null) T3Failure(0, "") else try {
                send(api, title)
                null
            } catch (e: T3Failure) {
                e
            }
            if (failure == null) {
                runCatching { T3Store(app).projectsJson = api!!.projectsJson() }
                runCatching { T3Sync.refresh(app, force = true) }
            }
            main.post {
                if (failure == null) refresh() else app.showToast(T3Rename.words(app, failure, machine))
            }
        }
    }
}

internal object T3Rename {

    enum class Problem { OLD_SERVER, SERVER_WORDS, MACHINE, UNREACHABLE }

    fun problem(f: T3Failure): Problem = when {
        f.status == 404 && f.message == "Not found." -> Problem.OLD_SERVER
        f.status == 503 && f.reason == null && f.message.orEmpty().startsWith("Update T3") -> Problem.SERVER_WORDS
        f.status == 503 -> Problem.MACHINE
        f.status == 0 || f.status in 502..504 -> Problem.UNREACHABLE
        else -> Problem.SERVER_WORDS
    }

    fun words(context: Context, f: T3Failure, machine: String?): String = when (problem(f)) {
        Problem.OLD_SERVER -> context.getString(R.string.rename_t3_old)
        Problem.SERVER_WORDS -> f.message.orEmpty()
        Problem.MACHINE -> f.machineWords(context, machine)
        Problem.UNREACHABLE -> context.getString(R.string.t3_cant_reach)
    }
}

internal object RowApps {

    private const val FRESH_MS = 10 * 60_000L

    @Volatile private var packages: Map<String, String>? = null
    @Volatile private var readAt = 0L
    @Volatile private var reading = false

    private fun read(context: Context): Map<String, String> =
        runCatching { DefensiveCheck.launchable(context.applicationContext) }.getOrDefault(emptyMap()).also {
            packages = it
            readAt = android.os.SystemClock.elapsedRealtime()
        }

    private fun known(context: Context): Map<String, String>? {
        val have = packages
        if (!reading && (have == null || android.os.SystemClock.elapsedRealtime() - readAt > FRESH_MS)) {
            reading = true
            val app = context.applicationContext
            thread(name = "row-apps") {
                val now = read(app)
                reading = false
                if (have == null && now.values.any { label(app, it) != null || grid(app, it) != null }) RowNames.changed()
            }
        }
        return have
    }

    fun pkg(context: Context, name: String): String? = known(context)?.get(name)

    fun pkgNow(context: Context, name: String): String? = (packages ?: read(context))[name]

    fun label(context: Context, pkg: String): String? = Prefs(context).getAppRenameLabel(pkg).trim().ifEmpty { null }

    fun grid(context: Context, pkg: String): String? =
        HomeLooks.apps(context)[HomeLooks.appKey(pkg, android.os.Process.myUserHandle().toString())]?.let { it.grid ?: AppIcons.named(it.icon)?.grid }

    fun rename(context: Context, pkg: String, name: String) {
        Prefs(context).setAppRenameLabel(pkg, RowNames.clean(name))
        RowNames.changed()
    }
}
